'use client';

import React, {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useRef,
  useState,
} from 'react';
import { AnimatePresence, motion } from 'motion/react';
import {
  AlertCircle,
  Loader2,
  Music,
  Pause,
  Play,
  RotateCcw,
  SkipBack,
  SkipForward,
  Volume2,
  VolumeX,
  X,
} from 'lucide-react';
import {
  MUSIC_LANGUAGE_OPTIONS,
  type MusicArtistRef,
  type MusicAudioStreamOption,
  type MusicChainResponse,
  type MusicLyricsResponse,
  type MusicSearchItem,
  type MusicSearchSource,
  type MusicSongDetails,
  type MusicStreamResponse,
} from '@/lib/musicTypes';
import { getBottomNavVisible, subscribeBottomNavVisibility } from '@/lib/notifications';

export interface QueueTrack {
  videoId: string;
  title: string;
  artist: string;
  artists: MusicArtistRef[];
  album?: { name: string; browseId?: string };
  thumbnail: string;
  duration?: string;
  durationSeconds?: number;
}

export type PlaybackEngine = 'none' | 'audio' | 'youtube';
export type BufferingPhase = 'idle' | 'initial' | 'background' | 'complete';

export type PlaybackErrorCode =
  | 'NETWORK'
  | 'AUTOPLAY_BLOCKED'
  | 'MEDIA_DECODE'
  | 'UNAVAILABLE'
  | 'EMBED_BLOCKED'
  | 'TIMEOUT'
  | 'INVALID_TRACK'
  | 'UNKNOWN';

export interface PlaybackError {
  code: PlaybackErrorCode;
  message: string;
  recoverable: boolean;
}

const STREAM_FETCH_TIMEOUT_MS = 10_000;
const STREAM_FETCH_MAX_RETRIES = 2;
const STREAM_RETRY_BASE_DELAY_MS = 320;
const PLAYBACK_WATCHDOG_MS = 16_000;
const MAX_BACKGROUND_RESUME_ATTEMPTS = 3;
const MAX_AUDIO_STALL_RECOVERIES = 2;
const AUDIO_STALL_RECOVERY_DELAY_MS = 5_500;
const RETRYABLE_STREAM_HTTP_STATUSES = new Set([408, 425, 429, 500, 502, 503, 504]);

function isNavigatorOffline(): boolean {
  return typeof navigator !== 'undefined' && navigator.onLine === false;
}

function ensurePlaybackAudioSession(): void {
  if (typeof navigator === 'undefined') return;
  const nav = navigator as Navigator & {
    audioSession?: { type: string };
  };
  if (nav.audioSession && nav.audioSession.type !== 'playback') {
    try {
      nav.audioSession.type = 'playback';
    } catch {
      // ignore browsers where audioSession.type is read-only or unsupported
    }
  }
}

function createSilentKeepAliveWavUrl(): string | null {
  if (typeof window === 'undefined' || typeof Blob === 'undefined' || typeof URL === 'undefined') {
    return null;
  }
  try {
    const sampleRate = 8000;
    const numSamples = sampleRate; // 1 second of pure silence (8-bit mono PCM)
    const buffer = new ArrayBuffer(44 + numSamples);
    const view = new DataView(buffer);
    const writeStr = (offset: number, str: string) => {
      for (let i = 0; i < str.length; i += 1) {
        view.setUint8(offset + i, str.charCodeAt(i));
      }
    };
    writeStr(0, 'RIFF');
    view.setUint32(4, 36 + numSamples, true);
    writeStr(8, 'WAVE');
    writeStr(12, 'fmt ');
    view.setUint32(16, 16, true); // PCM chunk size
    view.setUint16(20, 1, true); // AudioFormat = PCM
    view.setUint16(22, 1, true); // Mono
    view.setUint32(24, sampleRate, true);
    view.setUint32(28, sampleRate, true); // ByteRate
    view.setUint16(32, 1, true); // BlockAlign
    view.setUint16(34, 8, true); // BitsPerSample
    writeStr(36, 'data');
    view.setUint32(40, numSamples, true);
    new Uint8Array(buffer, 44).fill(0x80); // 0x80 = silence for unsigned 8-bit PCM
    const blob = new Blob([buffer], { type: 'audio/wav' });
    return URL.createObjectURL(blob);
  } catch {
    return null;
  }
}

function buildMediaSessionArtwork(artworkUrl?: string): MediaImage[] {
  const origin = typeof window !== 'undefined' ? window.location.origin : '';
  const resolvedUrl =
    artworkUrl && artworkUrl.startsWith('https://')
      ? artworkUrl
      : artworkUrl && artworkUrl.startsWith('/') && origin
        ? `${origin}${artworkUrl}`
        : '';

  if (resolvedUrl) {
    const mimeType = resolvedUrl.toLowerCase().includes('.png')
      ? 'image/png'
      : resolvedUrl.toLowerCase().includes('.webp')
        ? 'image/webp'
        : 'image/jpeg';
    return [
      { src: resolvedUrl, sizes: '96x96', type: mimeType },
      { src: resolvedUrl, sizes: '128x128', type: mimeType },
      { src: resolvedUrl, sizes: '192x192', type: mimeType },
      { src: resolvedUrl, sizes: '256x256', type: mimeType },
      { src: resolvedUrl, sizes: '384x384', type: mimeType },
      { src: resolvedUrl, sizes: '512x512', type: mimeType },
    ];
  }

  if (origin) {
    return [
      { src: `${origin}/pwa-192x192.png`, sizes: '192x192', type: 'image/png' },
      { src: `${origin}/pwa-512x512.png`, sizes: '512x512', type: 'image/png' },
    ];
  }

  return [];
}

const PREFETCHED_STREAM_TTL_MS = 40 * 60 * 1000;
const PREFETCHED_STREAM_MAX_ENTRIES = 48;
const FIRST_CHUNK_PREBUFFER_BYTES = 262_144; // 256 KB first audio chunk for instant playback start
const FIRST_CHUNK_PREBUFFER_CONCURRENCY = 2;

export interface PrebufferTrackCandidate {
  videoId: string;
  title?: string;
  artist?: string;
}

function updateMediaSessionExplicitly(
  track: QueueTrack | null | undefined,
  playbackState: MediaSessionPlaybackState,
  positionOverride?: { position?: number; duration?: number; playbackRate?: number }
): void {
  if (typeof navigator === 'undefined' || !('mediaSession' in navigator)) return;
  const mediaSession = navigator.mediaSession;
  try {
    if (track && typeof MediaMetadata !== 'undefined') {
      mediaSession.metadata = new MediaMetadata({
        title: track.title,
        artist: track.artist,
        album: track.album?.name || '',
        artwork: buildMediaSessionArtwork(track.thumbnail),
      });
    }
    mediaSession.playbackState = playbackState;
    if (
      positionOverride &&
      typeof mediaSession.setPositionState === 'function' &&
      typeof positionOverride.duration === 'number' &&
      Number.isFinite(positionOverride.duration) &&
      positionOverride.duration > 0
    ) {
      const dur = positionOverride.duration;
      const pos =
        typeof positionOverride.position === 'number' && Number.isFinite(positionOverride.position)
          ? Math.min(Math.max(0, positionOverride.position), dur)
          : 0;
      const rate =
        typeof positionOverride.playbackRate === 'number' &&
        Number.isFinite(positionOverride.playbackRate) &&
        positionOverride.playbackRate > 0
          ? positionOverride.playbackRate
          : 1;
      mediaSession.setPositionState({
        duration: dur,
        playbackRate: rate,
        position: pos,
      });
    }
  } catch {
    // ignore partial MediaSession implementations
  }
}

function sleepAbortable(ms: number, signal?: AbortSignal): Promise<void> {
  if (!Number.isFinite(ms) || ms <= 0) return Promise.resolve();
  if (signal?.aborted) {
    return Promise.reject(new DOMException('Aborted', 'AbortError'));
  }
  return new Promise<void>((resolve, reject) => {
    const timer = window.setTimeout(() => {
      signal?.removeEventListener('abort', onAbort);
      resolve();
    }, ms);
    const onAbort = () => {
      window.clearTimeout(timer);
      reject(new DOMException('Aborted', 'AbortError'));
    };
    signal?.addEventListener('abort', onAbort, { once: true });
  });
}

async function fetchStreamJsonWithRetry(
  url: string,
  parentSignal?: AbortSignal,
  maxRetries = STREAM_FETCH_MAX_RETRIES
): Promise<MusicStreamResponse> {
  let lastError: unknown = null;

  for (let attempt = 0; attempt <= maxRetries; attempt += 1) {
    if (parentSignal?.aborted) {
      throw new DOMException('Aborted', 'AbortError');
    }

    const attemptController = new AbortController();
    const onParentAbort = () => attemptController.abort();
    parentSignal?.addEventListener('abort', onParentAbort, { once: true });
    const timeoutId = window.setTimeout(
      () => attemptController.abort(),
      STREAM_FETCH_TIMEOUT_MS
    );

    try {
      const res = await fetch(url, {
        signal: attemptController.signal,
        cache: attempt > 0 ? 'no-store' : 'default',
      });
      window.clearTimeout(timeoutId);
      parentSignal?.removeEventListener('abort', onParentAbort);

      const json = await safeReadJson<MusicStreamResponse & { error?: string }>(res);
      if (res.ok && json) {
        return json as MusicStreamResponse;
      }

      lastError = new Error(json?.error || `Stream lookup failed (${res.status}).`);
      if (!RETRYABLE_STREAM_HTTP_STATUSES.has(res.status) || attempt === maxRetries) {
        throw lastError;
      }
    } catch (err) {
      window.clearTimeout(timeoutId);
      parentSignal?.removeEventListener('abort', onParentAbort);

      if (parentSignal?.aborted) {
        throw err;
      }
      lastError = err;
      if (attempt === maxRetries) {
        throw err;
      }
    }

    const backoffMs = STREAM_RETRY_BASE_DELAY_MS * Math.pow(2, attempt);
    const jitterMs = Math.floor(Math.random() * 140);
    await sleepAbortable(backoffMs + jitterMs, parentSignal);
  }

  throw lastError instanceof Error ? lastError : new Error('Stream lookup failed after retries.');
}

interface PreStartedAudioHandoff {
  sessionId: number;
  streamRes: MusicStreamResponse;
  streamIdx: number;
  audioSrc: string;
}

function resolveStreamAudioSelection(
  streamRes: MusicStreamResponse | null | undefined,
  preferredQualityKbps: number
): { streamIdx: number; audioSrc: string } | null {
  if (!streamRes || streamRes.playbackMode !== 'direct') return null;

  if (Array.isArray(streamRes.streams) && streamRes.streams.length > 0) {
    let bestIdx = 0;
    let minDiff = Number.POSITIVE_INFINITY;
    const targetBitrateBps = (preferredQualityKbps || 64) * 1000;
    streamRes.streams.forEach((s, idx) => {
      const diff = Math.abs((s.bitrate || targetBitrateBps) - targetBitrateBps);
      if (diff < minDiff) {
        minDiff = diff;
        bestIdx = idx;
      }
    });
    const chosen = streamRes.streams[bestIdx] || streamRes.streams[0];
    const audioSrc =
      chosen?.proxyUrl ||
      (chosen?.url ? `/api/proxy?url=${encodeURIComponent(chosen.url)}` : '');
    if (audioSrc) {
      return { streamIdx: bestIdx, audioSrc };
    }
  }

  const fallbackSrc =
    streamRes.proxyAudioUrl ||
    (streamRes.bestAudioUrl
      ? `/api/proxy?url=${encodeURIComponent(streamRes.bestAudioUrl)}`
      : '');
  if (fallbackSrc) {
    return { streamIdx: 0, audioSrc: fallbackSrc };
  }

  return null;
}

async function safeReadJson<T>(res: Response): Promise<T | null> {
  const contentType = res.headers.get('content-type') || '';
  if (!contentType.includes('application/json')) {
    return null;
  }
  try {
    return (await res.json()) as T;
  } catch {
    return null;
  }
}

function mapYouTubeErrorCode(code: number): PlaybackError {
  switch (code) {
    case 2:
      return {
        code: 'INVALID_TRACK',
        message: 'Invalid track identifier. Choose another track.',
        recoverable: false,
      };
    case 5:
      return {
        code: 'MEDIA_DECODE',
        message: 'Audio playback encountered a decoder error. Tap Retry to reload.',
        recoverable: true,
      };
    case 100:
      return {
        code: 'UNAVAILABLE',
        message: 'This track is unavailable or has been removed.',
        recoverable: false,
      };
    case 101:
    case 150:
      return {
        code: 'EMBED_BLOCKED',
        message: 'The rights holder restricted embedded playback for this track.',
        recoverable: false,
      };
    default:
      return {
        code: 'UNKNOWN',
        message: 'Unable to play this track right now. Tap Retry or skip to the next track.',
        recoverable: true,
      };
  }
}

function mapMediaErrorCode(code?: number): PlaybackError {
  if (isNavigatorOffline()) {
    return {
      code: 'NETWORK',
      message: 'You appear to be offline. Reconnect to the internet and tap Retry.',
      recoverable: true,
    };
  }
  switch (code) {
    case 2:
      return {
        code: 'NETWORK',
        message: 'Network error interrupted the audio stream. Tap Retry to resume.',
        recoverable: true,
      };
    case 3:
    case 4:
      return {
        code: 'MEDIA_DECODE',
        message: 'This audio stream could not be decoded. Tap Retry or choose another quality.',
        recoverable: true,
      };
    default:
      return {
        code: 'UNKNOWN',
        message: 'Audio stream failed to play. Tap Retry or try another track.',
        recoverable: true,
      };
  }
}

interface YTPlayerInstance {
  loadVideoById: (videoId: string) => void;
  playVideo: () => void;
  pauseVideo: () => void;
  stopVideo: () => void;
  seekTo: (seconds: number, allowSeekAhead?: boolean) => void;
  setVolume: (volume: number) => void;
  getVolume?: () => number;
  mute: () => void;
  unMute: () => void;
  isMuted?: () => boolean;
  getCurrentTime: () => number;
  getDuration: () => number;
  getVideoLoadedFraction?: () => number;
  getPlayerState: () => number;
  destroy: () => void;
}

interface YTNamespace {
  Player: new (
    element: HTMLElement,
    options: {
      height?: string | number;
      width?: string | number;
      videoId?: string;
      playerVars?: Record<string, string | number>;
      events?: {
        onReady?: (event: { target: YTPlayerInstance }) => void;
        onStateChange?: (event: { data: number; target: YTPlayerInstance }) => void;
        onError?: (event: { data: number }) => void;
      };
    }
  ) => YTPlayerInstance;
  PlayerState?: {
    ENDED: number;
    PLAYING: number;
    PAUSED: number;
    BUFFERING: number;
    CUED: number;
  };
}

declare global {
  interface Window {
    YT?: YTNamespace;
    onYouTubeIframeAPIReady?: () => void;
  }
}

const VALID_VIDEO_ID_RE = /^[a-zA-Z0-9_-]{8,16}$/;
let ytApiLoadPromise: Promise<YTNamespace> | null = null;

function loadYouTubeIframeApi(): Promise<YTNamespace> {
  if (typeof window === 'undefined') {
    return Promise.reject(new Error('YouTube player requires a browser environment.'));
  }
  if (window.YT && typeof window.YT.Player === 'function') {
    return Promise.resolve(window.YT);
  }
  if (ytApiLoadPromise) {
    return ytApiLoadPromise;
  }

  ytApiLoadPromise = new Promise<YTNamespace>((resolve, reject) => {
    const timeout = window.setTimeout(() => {
      ytApiLoadPromise = null;
      reject(new Error('Timed out loading YouTube player.'));
    }, 15000);

    const prevReady = window.onYouTubeIframeAPIReady;
    window.onYouTubeIframeAPIReady = () => {
      window.clearTimeout(timeout);
      if (typeof prevReady === 'function') {
        try {
          prevReady();
        } catch {
          // ignore external handler error
        }
      }
      if (window.YT && typeof window.YT.Player === 'function') {
        resolve(window.YT);
      } else {
        ytApiLoadPromise = null;
        reject(new Error('YouTube player API did not initialize.'));
      }
    };

    const existing = document.querySelector<HTMLScriptElement>(
      'script[src="https://www.youtube.com/iframe_api"]'
    );
    if (!existing) {
      const script = document.createElement('script');
      script.src = 'https://www.youtube.com/iframe_api';
      script.async = true;
      script.onerror = () => {
        window.clearTimeout(timeout);
        ytApiLoadPromise = null;
        reject(new Error('Failed to load YouTube player script.'));
      };
      document.head.appendChild(script);
    }
  });

  return ytApiLoadPromise;
}

function getArtistDisplay(artists: MusicArtistRef[], fallback = 'Unknown Artist'): string {
  const names = artists.map((a) => a.name.trim()).filter(Boolean);
  return names.length > 0 ? names.join(', ') : fallback;
}

function searchItemToQueueTrack(item: MusicSearchItem): QueueTrack | null {
  if (!item.videoId) return null;
  return {
    videoId: item.videoId,
    title: item.title,
    artist: getArtistDisplay(item.artists, item.subtitle || 'Unknown Artist'),
    artists: item.artists,
    album: item.album,
    thumbnail: item.thumbnail,
    duration: item.duration,
    durationSeconds: item.durationSeconds,
  };
}

interface MusicPlayerContextValue {
  queue: QueueTrack[];
  currentTrackIndex: number;
  activeTrack: QueueTrack | null;
  songDetails: MusicSongDetails | null;
  songLoading: boolean;
  chainData: MusicChainResponse | null;
  chainLoading: boolean;
  streamData: MusicStreamResponse | null;
  selectedStreamIdx: number;
  selectStreamIndex: (idx: number) => void;
  streamLoading: boolean;
  streamError: string | null;
  playbackError: PlaybackError | null;
  clearPlaybackError: () => void;
  retryCurrentTrack: () => void;
  lyricsData: MusicLyricsResponse | null;
  lyricsLoading: boolean;
  activeEngine: PlaybackEngine;
  isPlaying: boolean;
  isBuffering: boolean;
  isPlayableReady: boolean;
  currentTime: number;
  duration: number;
  progressPercent: number;
  bufferedTime: number;
  bufferedPercent: number;
  bufferingPhase: BufferingPhase;
  volume: number;
  setVolume: React.Dispatch<React.SetStateAction<number>>;
  isMuted: boolean;
  setIsMuted: React.Dispatch<React.SetStateAction<boolean>>;
  shuffleEnabled: boolean;
  setShuffleEnabled: React.Dispatch<React.SetStateAction<boolean>>;
  repeatMode: 'off' | 'all' | 'one';
  cycleRepeatMode: () => void;
  loadAndPlayTrack: (
    track: QueueTrack,
    nextQueue?: QueueTrack[],
    indexInQueue?: number
  ) => Promise<void>;
  handleSeek: (nextSec: number) => void;
  togglePlayPause: () => void;
  playNextTrack: () => void;
  playPreviousTrack: () => void;
  playTrackNext: (track: QueueTrack) => void;
  addTrackToQueue: (track: QueueTrack) => void;
  stopAndDismissPlayer: () => void;
  setNowPlayingVisible: (visible: boolean) => void;
  setMusicPlayerScreenOpen: (open: boolean) => void;
  requestOpenMusicPlayer: () => void;
  peekPendingOpenMusicPlayer: () => boolean;
  consumePendingOpenMusicPlayer: () => boolean;
  requestOpenNowPlaying: () => void;
  peekPendingOpenNowPlaying: () => boolean;
  consumePendingOpenNowPlaying: () => boolean;
  searchSource: MusicSearchSource;
  setSearchSource: (source: MusicSearchSource) => void;
  selectedLanguages: string[];
  setSelectedLanguages: (languages: string[]) => void;
  preferredAudioQuality: number;
  setPreferredAudioQuality: (quality: number) => void;
  prebufferTracksFirstChunk: (tracks: PrebufferTrackCandidate[]) => void;
}

const MusicPlayerContext = createContext<MusicPlayerContextValue | null>(null);

export function useMusicPlayer(): MusicPlayerContextValue {
  const ctx = useContext(MusicPlayerContext);
  if (!ctx) {
    throw new Error('useMusicPlayer must be used within a MusicPlayerProvider.');
  }
  return ctx;
}

function MiniPlayerArtwork({ src, alt }: { src?: string; alt: string }) {
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    setFailed(false);
  }, [src]);

  if (!src || failed) {
    return (
      <div
        className="w-11 h-11 rounded-xl shrink-0 bg-gradient-to-br from-indigo-500/20 via-violet-500/15 to-fuchsia-500/20 dark:from-indigo-500/25 dark:via-violet-500/20 dark:to-fuchsia-500/25 border border-slate-200/80 dark:border-slate-700/70 flex items-center justify-center text-indigo-600 dark:text-indigo-300"
        aria-hidden="true"
      >
        <Music className="w-5 h-5" />
      </div>
    );
  }

  return (
    <img
      src={src}
      alt={alt}
      loading="lazy"
      referrerPolicy="no-referrer"
      onError={() => setFailed(true)}
      className="w-11 h-11 rounded-xl shrink-0 object-cover bg-slate-200 dark:bg-slate-800 border border-slate-200/70 dark:border-slate-700/60"
    />
  );
}

export function MusicPlayerProvider({ children }: { children: React.ReactNode }) {
  const [queue, setQueue] = useState<QueueTrack[]>([]);
  const [currentTrackIndex, setCurrentTrackIndex] = useState<number>(-1);
  const [activeTrack, setActiveTrack] = useState<QueueTrack | null>(null);

  const [songDetails, setSongDetails] = useState<MusicSongDetails | null>(null);
  const [songLoading, setSongLoading] = useState<boolean>(false);

  const [chainData, setChainData] = useState<MusicChainResponse | null>(null);
  const [chainLoading, setChainLoading] = useState<boolean>(false);

  const [streamData, setStreamData] = useState<MusicStreamResponse | null>(null);
  const [selectedStreamIdx, setSelectedStreamIdx] = useState<number>(0);
  const [streamLoading, setStreamLoading] = useState<boolean>(false);
  const [playbackError, setPlaybackError] = useState<PlaybackError | null>(null);

  const [lyricsData, setLyricsData] = useState<MusicLyricsResponse | null>(null);
  const [lyricsLoading, setLyricsLoading] = useState<boolean>(false);

  const [isNowPlayingVisible, setIsNowPlayingVisible] = useState<boolean>(false);
  const [isMusicPlayerScreenOpen, setIsMusicPlayerScreenOpenState] = useState<boolean>(false);
  const [isMiniPlayerExpanded, setIsMiniPlayerExpanded] = useState<boolean>(false);
  const [bottomNavVisible, setBottomNavVisible] = useState<boolean>(() => getBottomNavVisible());
  const [searchSource, setSearchSourceState] = useState<MusicSearchSource>('ytmusic');
  const [selectedLanguages, setSelectedLanguagesState] = useState<string[]>([]);
  const pendingOpenMusicPlayerRef = useRef<boolean>(false);
  const pendingOpenNowPlayingRef = useRef<boolean>(false);

  useEffect(() => {
    if (typeof window === 'undefined') return;
    try {
      const saved = window.localStorage.getItem('calcmax_music_search_source_v1');
      if (saved === 'youtube' || saved === 'ytmusic') {
        setSearchSourceState(saved);
      }
      const savedLangsRaw = window.localStorage.getItem('calcmax_music_languages_v1');
      if (savedLangsRaw) {
        const parsed = JSON.parse(savedLangsRaw);
        if (Array.isArray(parsed)) {
          const validIds = new Set<string>(MUSIC_LANGUAGE_OPTIONS.map((opt) => opt.id));
          const clean = parsed
            .filter((item): item is string => typeof item === 'string' && validIds.has(item))
            .slice(0, 8);
          setSelectedLanguagesState(clean);
        }
      }
      const savedQuality = window.localStorage.getItem('calcmax_preferred_audio_quality_v1');
      if (savedQuality) {
        const qNum = Number.parseInt(savedQuality, 10);
        if ([64, 96, 160, 256, 320].includes(qNum)) {
          setPreferredAudioQualityState(qNum);
        }
      }
    } catch {
      // ignore storage read errors
    }
  }, []);

  const [preferredAudioQuality, setPreferredAudioQualityState] = useState<number>(64);

  const setPreferredAudioQuality = useCallback((nextQuality: number) => {
    const q = [64, 96, 160, 256, 320].includes(nextQuality) ? nextQuality : 64;
    setPreferredAudioQualityState(q);
    if (typeof window !== 'undefined') {
      try {
        window.localStorage.setItem('calcmax_preferred_audio_quality_v1', String(q));
      } catch {
        // ignore
      }
    }
  }, []);

  useEffect(() => {
    if (!streamData || streamData.streams.length === 0) return;
    let bestIdx = 0;
    let minDiff = Number.POSITIVE_INFINITY;
    const targetBitrateBps = preferredAudioQuality * 1000;
    streamData.streams.forEach((s, idx) => {
      const diff = Math.abs((s.bitrate || targetBitrateBps) - targetBitrateBps);
      if (diff < minDiff) {
        minDiff = diff;
        bestIdx = idx;
      }
    });
    setSelectedStreamIdx(bestIdx);
  }, [preferredAudioQuality, streamData]);

  const setSearchSource = useCallback((nextSource: MusicSearchSource) => {
    setSearchSourceState(nextSource);
    if (typeof window !== 'undefined') {
      try {
        window.localStorage.setItem('calcmax_music_search_source_v1', nextSource);
      } catch {
        // ignore storage write errors
      }
    }
  }, []);

  const setSelectedLanguages = useCallback((nextLanguages: string[]) => {
    const validIds = new Set<string>(MUSIC_LANGUAGE_OPTIONS.map((opt) => opt.id));
    const normalized = Array.from(
      new Set(nextLanguages.map((id) => id.trim().toLowerCase()).filter((id) => validIds.has(id)))
    ).slice(0, 8);
    setSelectedLanguagesState(normalized);
    if (typeof window !== 'undefined') {
      try {
        window.localStorage.setItem('calcmax_music_languages_v1', JSON.stringify(normalized));
      } catch {
        // ignore storage write errors
      }
    }
  }, []);

  const audioRef = useRef<HTMLAudioElement | null>(null);
  const keepAliveAudioRef = useRef<HTMLAudioElement | null>(null);
  const keepAliveWavUrlRef = useRef<string | null>(null);
  const ytMountRef = useRef<HTMLDivElement | null>(null);
  const ytPlayerRef = useRef<YTPlayerInstance | null>(null);
  const ytReadyRef = useRef<boolean>(false);
  const pendingYtVideoRef = useRef<string | null>(null);
  const resumeAudioTimeRef = useRef<number | null>(null);
  const playNextTrackRef = useRef<() => void>(() => {});
  const trackLoadAbortRef = useRef<AbortController | null>(null);
  const playbackSessionIdRef = useRef<number>(0);
  const ytFallbackAttemptedRef = useRef<boolean>(false);
  const userWantsPlaybackRef = useRef<boolean>(false);
  const explicitPauseRef = useRef<boolean>(false);
  const backgroundResumeAttemptsRef = useRef<number>(0);
  const backgroundResumeTimersRef = useRef<number[]>([]);

  const [activeEngine, setActiveEngine] = useState<PlaybackEngine>('none');
  const activeEngineRef = useRef<PlaybackEngine>('none');
  const [isPlaying, setIsPlaying] = useState<boolean>(false);
  const [isBuffering, setIsBuffering] = useState<boolean>(false);
  const isPlayingRef = useRef<boolean>(false);
  const isBufferingRef = useRef<boolean>(false);
  const streamLoadingRef = useRef<boolean>(false);
  const [currentTime, setCurrentTime] = useState<number>(0);
  const [duration, setDuration] = useState<number>(0);
  const [bufferedTime, setBufferedTime] = useState<number>(0);
  const [bufferedPercent, setBufferedPercent] = useState<number>(0);
  const [bufferingPhase, setBufferingPhase] = useState<BufferingPhase>('idle');
  const currentTimeRef = useRef<number>(0);
  const durationRef = useRef<number>(0);
  const backgroundBufferAbortRef = useRef<AbortController | null>(null);
  const backgroundBufferedPercentRef = useRef<number>(0);
  const phase2StartedForSessionRef = useRef<string>('');
  const lastMediaSessionPosSyncRef = useRef<number>(0);
  const [volume, setVolumeState] = useState<number>(0.9);
  const [isMuted, setIsMutedState] = useState<boolean>(false);
  const volumeRef = useRef<number>(0.9);
  const isMutedRef = useRef<boolean>(false);
  const lastNonZeroVolumeRef = useRef<number>(0.9);
  const lastLocalVolumeWriteAtRef = useRef<number>(0);
  const [shuffleEnabled, setShuffleEnabled] = useState<boolean>(false);
  const [repeatMode, setRepeatMode] = useState<'off' | 'all' | 'one'>('off');

  const queueRef = useRef<QueueTrack[]>([]);
  const currentTrackIndexRef = useRef<number>(-1);
  const activeTrackRef = useRef<QueueTrack | null>(null);
  const repeatModeRef = useRef<'off' | 'all' | 'one'>('off');
  const shuffleEnabledRef = useRef<boolean>(false);
  const preferredAudioQualityRef = useRef<number>(64);
  const prefetchedStreamsMapRef = useRef<
    Map<string, { streamRes: MusicStreamResponse; fetchedAt: number }>
  >(new Map());
  const prefetchedStreamsInFlightRef = useRef<Set<string>>(new Set());
  const prebufferedFirstChunksRef = useRef<Set<string>>(new Set());
  const prebufferQueuedIdsRef = useRef<Set<string>>(new Set());
  const prebufferQueueRef = useRef<PrebufferTrackCandidate[]>([]);
  const prebufferActiveWorkersRef = useRef<number>(0);
  const synchronousAudioSwitchRef = useRef<{
    sessionId: number;
    videoId: string;
    audioSrc: string;
  } | null>(null);
  const pendingTransitionRef = useRef<{
    sessionId: number;
    trackId: string;
    trackIndex: number;
  } | null>(null);
  const transitioningSessionIdRef = useRef<number | null>(null);
  const audioStallRecoveryAttemptsRef = useRef<number>(0);
  const audioStallRecoveryTimerRef = useRef<number | null>(null);

  useEffect(() => {
    queueRef.current = queue;
  }, [queue]);

  useEffect(() => {
    const pending = pendingTransitionRef.current;
    if (pending && pending.trackIndex !== currentTrackIndex) {
      return;
    }
    currentTrackIndexRef.current = currentTrackIndex;
    if (
      pending &&
      pending.trackIndex === currentTrackIndex &&
      activeTrack?.videoId === pending.trackId
    ) {
      pendingTransitionRef.current = null;
    }
  }, [activeTrack?.videoId, currentTrackIndex]);

  useEffect(() => {
    const pending = pendingTransitionRef.current;
    if (pending && activeTrack?.videoId !== pending.trackId) {
      return;
    }
    activeTrackRef.current = activeTrack;
    if (
      pending &&
      activeTrack?.videoId === pending.trackId &&
      currentTrackIndex === pending.trackIndex
    ) {
      pendingTransitionRef.current = null;
    }
  }, [activeTrack, currentTrackIndex]);

  useEffect(() => {
    repeatModeRef.current = repeatMode;
  }, [repeatMode]);

  useEffect(() => {
    shuffleEnabledRef.current = shuffleEnabled;
  }, [shuffleEnabled]);

  useEffect(() => {
    preferredAudioQualityRef.current = preferredAudioQuality;
  }, [preferredAudioQuality]);

  const cacheResolvedStream = useCallback((videoId: string, streamRes: MusicStreamResponse) => {
    if (!videoId || !VALID_VIDEO_ID_RE.test(videoId)) return;
    if (!resolveStreamAudioSelection(streamRes, preferredAudioQualityRef.current)) return;
    const cache = prefetchedStreamsMapRef.current;
    if (cache.has(videoId)) {
      cache.delete(videoId);
    }
    cache.set(videoId, { streamRes, fetchedAt: Date.now() });
    while (cache.size > PREFETCHED_STREAM_MAX_ENTRIES) {
      const oldestKey = cache.keys().next().value;
      if (oldestKey === undefined) break;
      cache.delete(oldestKey);
    }
  }, []);

  const getCachedResolvedStream = useCallback((videoId: string): MusicStreamResponse | null => {
    if (!videoId) return null;
    const cache = prefetchedStreamsMapRef.current;
    const entry = cache.get(videoId);
    if (!entry) return null;
    if (Date.now() - entry.fetchedAt > PREFETCHED_STREAM_TTL_MS) {
      cache.delete(videoId);
      return null;
    }
    return entry.streamRes;
  }, []);

  const preResolveQueueNeighbors = useCallback(
    (
      targetQueue: QueueTrack[],
      targetIndex: number,
      targetRepeatMode: 'off' | 'all' | 'one'
    ) => {
      if (
        typeof window === 'undefined' ||
        isNavigatorOffline() ||
        targetQueue.length <= 1 ||
        targetIndex < 0
      ) {
        return;
      }

      const offsets = [1, 2, 3, -1];
      const seenIds = new Set<string>();
      const swTargets: Array<{ videoId: string; streamApiUrl?: string; audioProxyUrl?: string }> = [];

      for (const offset of offsets) {
        let idx = targetIndex + offset;
        if (idx >= targetQueue.length) {
          if (targetRepeatMode === 'all') {
            idx = idx % targetQueue.length;
          } else {
            continue;
          }
        } else if (idx < 0) {
          if (targetRepeatMode === 'all') {
            idx = ((idx % targetQueue.length) + targetQueue.length) % targetQueue.length;
          } else {
            continue;
          }
        }

        const candidate = targetQueue[idx];
        if (
          !candidate ||
          !candidate.videoId ||
          !VALID_VIDEO_ID_RE.test(candidate.videoId) ||
          seenIds.has(candidate.videoId)
        ) {
          continue;
        }
        seenIds.add(candidate.videoId);

        const cached = getCachedResolvedStream(candidate.videoId);
        if (cached) {
          const resolved = resolveStreamAudioSelection(cached, preferredAudioQualityRef.current);
          if (resolved?.audioSrc) {
            swTargets.push({ videoId: candidate.videoId, audioProxyUrl: resolved.audioSrc });
          }
          continue;
        }

        if (prefetchedStreamsInFlightRef.current.has(candidate.videoId)) {
          continue;
        }

        const params = new URLSearchParams({ id: candidate.videoId });
        if (candidate.title) params.set('title', candidate.title);
        if (candidate.artist && candidate.artist !== 'Unknown Artist') {
          params.set('artist', candidate.artist);
        }
        const streamApiUrl = `/api/stream?${params.toString()}`;
        prefetchedStreamsInFlightRef.current.add(candidate.videoId);

        void fetchStreamJsonWithRetry(streamApiUrl, undefined, 1)
          .then((streamRes) => {
            cacheResolvedStream(candidate.videoId, streamRes);
            const resolved = resolveStreamAudioSelection(
              streamRes,
              preferredAudioQualityRef.current
            );
            if (
              resolved?.audioSrc &&
              typeof navigator !== 'undefined' &&
              'serviceWorker' in navigator
            ) {
              void navigator.serviceWorker
                .getRegistration('/')
                .then((reg) => {
                  const targetWorker = navigator.serviceWorker.controller || reg?.active;
                  targetWorker?.postMessage({
                    type: 'PREBUFFER_AUDIO_CHUNKS',
                    tracks: [{ videoId: candidate.videoId, audioProxyUrl: resolved.audioSrc }],
                    byteLength: FIRST_CHUNK_PREBUFFER_BYTES,
                  });
                })
                .catch(() => {
                  // Ignore if SW unavailable
                });
            }
          })
          .catch(() => {
            // Best-effort neighbor pre-resolution
          })
          .finally(() => {
            prefetchedStreamsInFlightRef.current.delete(candidate.videoId);
          });
      }

      if (
        swTargets.length > 0 &&
        typeof navigator !== 'undefined' &&
        'serviceWorker' in navigator
      ) {
        void navigator.serviceWorker
          .getRegistration('/')
          .then((reg) => {
            const targetWorker = navigator.serviceWorker.controller || reg?.active;
            targetWorker?.postMessage({
              type: 'PREBUFFER_AUDIO_CHUNKS',
              tracks: swTargets,
              byteLength: FIRST_CHUNK_PREBUFFER_BYTES,
            });
          })
          .catch(() => {
            // Ignore if SW unavailable
          });
      }
    },
    [cacheResolvedStream, getCachedResolvedStream]
  );

  // Reset first-chunk markers when preferred audio quality changes so visible tracks pre-buffer at the selected bitrate
  useEffect(() => {
    prebufferedFirstChunksRef.current.clear();
  }, [preferredAudioQuality]);

  const drainFirstChunkPrebufferQueue = useCallback(() => {
    if (typeof window === 'undefined' || isNavigatorOffline()) return;

    const runWorker = async () => {
      prebufferActiveWorkersRef.current += 1;
      try {
        while (prebufferQueueRef.current.length > 0 && !isNavigatorOffline()) {
          const item = prebufferQueueRef.current.shift();
          if (!item) break;
          const vid = item.videoId;
          prebufferQueuedIdsRef.current.delete(vid);

          if (!vid || !VALID_VIDEO_ID_RE.test(vid) || prebufferedFirstChunksRef.current.has(vid)) {
            continue;
          }

          try {
            let streamRes = getCachedResolvedStream(vid);
            if (!streamRes) {
              if (prefetchedStreamsInFlightRef.current.has(vid)) {
                continue;
              }
              prefetchedStreamsInFlightRef.current.add(vid);
              try {
                const params = new URLSearchParams({ id: vid });
                if (item.title) params.set('title', item.title);
                if (item.artist && item.artist !== 'Unknown Artist') {
                  params.set('artist', item.artist);
                }
                const res = await fetch(`/api/stream?${params.toString()}`);
                if (res.ok) {
                  const parsed = await safeReadJson<MusicStreamResponse>(res);
                  if (parsed) {
                    streamRes = parsed;
                    cacheResolvedStream(vid, parsed);
                  }
                }
              } finally {
                prefetchedStreamsInFlightRef.current.delete(vid);
              }
            }

            const resolved = streamRes
              ? resolveStreamAudioSelection(streamRes, preferredAudioQualityRef.current)
              : null;
            if (!resolved?.audioSrc) continue;

            // Eagerly fetch the first audio chunk (256 KB) to warm browser HTTP cache & Service Worker first-chunk cache
            const chunkRes = await fetch(resolved.audioSrc, {
              method: 'GET',
              headers: { Range: `bytes=0-${FIRST_CHUNK_PREBUFFER_BYTES - 1}` },
            });
            if (chunkRes.ok || chunkRes.status === 206) {
              await chunkRes.arrayBuffer();
              prebufferedFirstChunksRef.current.add(vid);
              if (prebufferedFirstChunksRef.current.size > PREFETCHED_STREAM_MAX_ENTRIES * 2) {
                const oldest = prebufferedFirstChunksRef.current.values().next().value;
                if (oldest) prebufferedFirstChunksRef.current.delete(oldest);
              }

              if (typeof navigator !== 'undefined' && 'serviceWorker' in navigator) {
                void navigator.serviceWorker
                  .getRegistration('/')
                  .then((reg) => {
                    const targetWorker = navigator.serviceWorker.controller || reg?.active;
                    targetWorker?.postMessage({
                      type: 'PREBUFFER_AUDIO_CHUNKS',
                      tracks: [{ videoId: vid, audioProxyUrl: resolved.audioSrc }],
                      byteLength: FIRST_CHUNK_PREBUFFER_BYTES,
                    });
                  })
                  .catch(() => {
                    // Ignore when SW is unavailable
                  });
              }
            }
          } catch {
            // Best-effort eager pre-buffering — never block UI or active playback
          }
        }
      } finally {
        prebufferActiveWorkersRef.current = Math.max(0, prebufferActiveWorkersRef.current - 1);
        if (prebufferQueueRef.current.length > 0 && prebufferActiveWorkersRef.current === 0 && !isNavigatorOffline()) {
          void runWorker();
        }
      }
    };

    while (
      prebufferActiveWorkersRef.current < FIRST_CHUNK_PREBUFFER_CONCURRENCY &&
      prebufferQueueRef.current.length > 0
    ) {
      void runWorker();
    }
  }, [cacheResolvedStream, getCachedResolvedStream]);

  const prebufferTracksFirstChunk = useCallback(
    (tracks: PrebufferTrackCandidate[]) => {
      if (typeof window === 'undefined' || !Array.isArray(tracks) || tracks.length === 0 || isNavigatorOffline()) {
        return;
      }
      let added = false;
      for (const track of tracks) {
        const vid = track?.videoId;
        if (
          !vid ||
          !VALID_VIDEO_ID_RE.test(vid) ||
          prebufferedFirstChunksRef.current.has(vid) ||
          prebufferQueuedIdsRef.current.has(vid)
        ) {
          continue;
        }
        prebufferQueuedIdsRef.current.add(vid);
        prebufferQueueRef.current.push(track);
        added = true;
      }

      // Cap backlog to most recent visible tracks so scrolling rapidly stays responsive
      while (prebufferQueueRef.current.length > 36) {
        const dropped = prebufferQueueRef.current.shift();
        if (dropped) {
          prebufferQueuedIdsRef.current.delete(dropped.videoId);
        }
      }

      if (added) {
        drainFirstChunkPrebufferQueue();
      }
    },
    [drainFirstChunkPrebufferQueue]
  );

  const streamError = playbackError?.message ?? null;

  const clearPlaybackError = useCallback(() => {
    setPlaybackError(null);
  }, []);

  const clearAudioStallRecoveryTimer = useCallback(() => {
    if (audioStallRecoveryTimerRef.current !== null) {
      window.clearTimeout(audioStallRecoveryTimerRef.current);
      audioStallRecoveryTimerRef.current = null;
    }
  }, []);

  const clearBackgroundResumeTimers = useCallback(() => {
    if (backgroundResumeTimersRef.current.length === 0) return;
    backgroundResumeTimersRef.current.forEach((id) => window.clearTimeout(id));
    backgroundResumeTimersRef.current = [];
  }, []);

  const startKeepAliveAnchor = useCallback(() => {
    ensurePlaybackAudioSession();
    const el = keepAliveAudioRef.current;
    if (!el) return;
    if (!keepAliveWavUrlRef.current) {
      keepAliveWavUrlRef.current = createSilentKeepAliveWavUrl();
    }
    const wavUrl = keepAliveWavUrlRef.current;
    if (!wavUrl) return;
    if (el.src !== wavUrl) {
      el.src = wavUrl;
    }
    el.loop = true;
    el.muted = false;
    el.volume = 0.01;
    if (el.paused) {
      void el.play().catch(() => {
        // Ignore if autoplay gate has not yet been unlocked
      });
    }
  }, []);

  const stopKeepAliveAnchor = useCallback(() => {
    const el = keepAliveAudioRef.current;
    if (!el) return;
    if (!el.paused) {
      el.pause();
    }
  }, []);

  const syncMediaSessionPosition = useCallback((force = false) => {
    if (
      typeof navigator === 'undefined' ||
      !('mediaSession' in navigator) ||
      typeof navigator.mediaSession.setPositionState !== 'function'
    ) {
      return;
    }

    let pos = currentTimeRef.current;
    let dur = durationRef.current;
    let rate = 1;

    if (activeEngineRef.current === 'audio' && audioRef.current) {
      if (Number.isFinite(audioRef.current.currentTime)) {
        pos = audioRef.current.currentTime;
      }
      if (Number.isFinite(audioRef.current.duration) && audioRef.current.duration > 0) {
        dur = audioRef.current.duration;
      }
      if (Number.isFinite(audioRef.current.playbackRate) && audioRef.current.playbackRate > 0) {
        rate = audioRef.current.playbackRate;
      }
    } else if (activeEngineRef.current === 'youtube' && ytPlayerRef.current && ytReadyRef.current) {
      try {
        const ytTime = ytPlayerRef.current.getCurrentTime();
        const ytDur = ytPlayerRef.current.getDuration();
        if (Number.isFinite(ytTime) && ytTime >= 0) pos = ytTime;
        if (Number.isFinite(ytDur) && ytDur > 0) dur = ytDur;
      } catch {
        // use latest refs
      }
    }

    if (!Number.isFinite(dur) || dur <= 0) return;

    const now = Date.now();
    if (!force && isPlayingRef.current && now - lastMediaSessionPosSyncRef.current < 900) {
      return;
    }
    lastMediaSessionPosSyncRef.current = now;

    try {
      navigator.mediaSession.setPositionState({
        duration: dur,
        playbackRate: rate,
        position: Math.min(Math.max(0, Number.isFinite(pos) ? pos : 0), dur),
      });
    } catch {
      // ignore position state errors when duration/position are transient
    }
  }, []);

  const setEngineSynced = useCallback((next: PlaybackEngine) => {
    activeEngineRef.current = next;
    setActiveEngine(next);
  }, []);

  const stopAudioElement = useCallback((isTrackTransition = false) => {
    const audio = audioRef.current;
    if (!audio) return;
    if (!isTrackTransition) {
      explicitPauseRef.current = true;
      audio.pause();
      audio.removeAttribute('src');
      audio.load();
      return;
    }
    // During track transitions, pause without stripping src/calling load() so the OS Media Session is not reset
    audio.pause();
  }, []);

  const stopYouTubePlayer = useCallback((isTrackTransition = false) => {
    pendingYtVideoRef.current = null;
    if (ytPlayerRef.current && ytReadyRef.current) {
      if (!isTrackTransition) {
        explicitPauseRef.current = true;
      }
      try {
        ytPlayerRef.current.stopVideo();
      } catch {
        // ignore stop error
      }
    }
  }, []);

  const applyYouTubeVolume = useCallback((player: YTPlayerInstance) => {
    try {
      player.setVolume(Math.round(volumeRef.current * 100));
      if (isMutedRef.current) {
        player.mute();
      } else {
        player.unMute();
      }
    } catch {
      // ignore volume sync error
    }
  }, []);

  const startYouTubePlayback = useCallback(
    async (videoId: string, expectedSessionId?: number) => {
      const sessionId =
        typeof expectedSessionId === 'number'
          ? expectedSessionId
          : playbackSessionIdRef.current;

      if (sessionId !== playbackSessionIdRef.current) return;

      if (isNavigatorOffline()) {
        stopAudioElement();
        stopYouTubePlayer();
        setIsPlaying(false);
        setIsBuffering(false);
        setPlaybackError({
          code: 'NETWORK',
          message: 'You appear to be offline. Reconnect to the internet and tap Retry.',
          recoverable: true,
        });
        return;
      }

      if (!VALID_VIDEO_ID_RE.test(videoId)) {
        stopAudioElement();
        stopYouTubePlayer();
        setIsPlaying(false);
        setIsBuffering(false);
        setPlaybackError({
          code: 'INVALID_TRACK',
          message: 'Invalid track ID for full playback.',
          recoverable: false,
        });
        return;
      }

      ytFallbackAttemptedRef.current = true;
      userWantsPlaybackRef.current = true;
      explicitPauseRef.current = false;
      ensurePlaybackAudioSession();
      startKeepAliveAnchor();
      stopAudioElement(true);
      setEngineSynced('youtube');
      setPlaybackError(null);
      setIsBuffering(true);
      pendingYtVideoRef.current = videoId;

      if (ytPlayerRef.current && ytReadyRef.current) {
        try {
          applyYouTubeVolume(ytPlayerRef.current);
          explicitPauseRef.current = false;
          ytPlayerRef.current.loadVideoById(videoId);
          ytPlayerRef.current.playVideo();
          return;
        } catch {
          try {
            ytPlayerRef.current.destroy();
          } catch {
            // ignore
          }
          ytPlayerRef.current = null;
          ytReadyRef.current = false;
        }
      }

      try {
        const YT = await loadYouTubeIframeApi();
        if (
          sessionId !== playbackSessionIdRef.current ||
          activeEngineRef.current !== 'youtube' ||
          pendingYtVideoRef.current !== videoId
        ) {
          return;
        }
        if (!ytMountRef.current) {
          setIsPlaying(false);
          setIsBuffering(false);
          setPlaybackError({
            code: 'UNKNOWN',
            message: 'Audio player surface was unavailable. Tap Retry to reload.',
            recoverable: true,
          });
          return;
        }

        ytMountRef.current.replaceChildren();
        const hostEl = document.createElement('div');
        ytMountRef.current.appendChild(hostEl);

        ytPlayerRef.current = new YT.Player(hostEl, {
          height: '1',
          width: '1',
          videoId,
          playerVars: {
            autoplay: 1,
            controls: 0,
            disablekb: 1,
            fs: 0,
            modestbranding: 1,
            playsinline: 1,
            rel: 0,
            origin: window.location.origin,
          },
          events: {
            onReady: (event) => {
              ytReadyRef.current = true;
              applyYouTubeVolume(event.target);
              if (activeEngineRef.current !== 'youtube') {
                try {
                  event.target.stopVideo();
                } catch {
                  // ignore
                }
                return;
              }
              const pendingId = pendingYtVideoRef.current;
              if (pendingId && pendingId !== videoId) {
                event.target.loadVideoById(pendingId);
              }
              explicitPauseRef.current = false;
              event.target.playVideo();
            },
            onStateChange: (event) => {
              if (activeEngineRef.current !== 'youtube') return;
              const state = event.data;
              if (state === 1) {
                explicitPauseRef.current = false;
                backgroundResumeAttemptsRef.current = 0;
                setIsPlaying(true);
                setIsBuffering(false);
                setPlaybackError(null);
                const d = event.target.getDuration?.();
                if (Number.isFinite(d) && d > 0) setDuration(d);
                if (userWantsPlaybackRef.current) {
                  startKeepAliveAnchor();
                }
                syncMediaSessionPosition(true);
              } else if (state === 2) {
                if (
                  typeof document !== 'undefined' &&
                  document.hidden &&
                  userWantsPlaybackRef.current &&
                  !explicitPauseRef.current &&
                  backgroundResumeAttemptsRef.current < MAX_BACKGROUND_RESUME_ATTEMPTS
                ) {
                  backgroundResumeAttemptsRef.current += 1;
                  startKeepAliveAnchor();
                  const timer = window.setTimeout(() => {
                    if (
                      activeEngineRef.current === 'youtube' &&
                      userWantsPlaybackRef.current &&
                      !explicitPauseRef.current &&
                      ytPlayerRef.current &&
                      ytReadyRef.current
                    ) {
                      try {
                        ytPlayerRef.current.playVideo();
                      } catch {
                        // ignore transient background play error
                      }
                    }
                  }, 160);
                  backgroundResumeTimersRef.current.push(timer);
                  return;
                }
                setIsPlaying(false);
                setIsBuffering(false);
                if (explicitPauseRef.current || !userWantsPlaybackRef.current) {
                  stopKeepAliveAnchor();
                }
                syncMediaSessionPosition(true);
              } else if (state === 3) {
                setIsBuffering(true);
                if (userWantsPlaybackRef.current) {
                  startKeepAliveAnchor();
                }
              } else if (state === 0) {
                setIsPlaying(false);
                setIsBuffering(false);
                if (userWantsPlaybackRef.current) {
                  startKeepAliveAnchor();
                }
                playNextTrackRef.current();
              }
            },
            onError: (event) => {
              if (activeEngineRef.current !== 'youtube') return;
              setIsPlaying(false);
              setIsBuffering(false);
              stopKeepAliveAnchor();
              setPlaybackError(mapYouTubeErrorCode(event.data));
            },
          },
        });
      } catch (err) {
        if (
          sessionId !== playbackSessionIdRef.current ||
          activeEngineRef.current !== 'youtube'
        ) {
          return;
        }
        setIsPlaying(false);
        setIsBuffering(false);
        const rawMsg = err instanceof Error ? err.message : '';
        if (isNavigatorOffline()) {
          setPlaybackError({
            code: 'NETWORK',
            message: 'You appear to be offline. Reconnect to the internet and tap Retry.',
            recoverable: true,
          });
        } else if (rawMsg.toLowerCase().includes('timed out')) {
          setPlaybackError({
            code: 'TIMEOUT',
            message: 'Player took too long to initialize. Tap Retry to try again.',
            recoverable: true,
          });
        } else {
          setPlaybackError({
            code: 'NETWORK',
            message: 'Unable to initialize the full-track player. Check your connection and tap Retry.',
            recoverable: true,
          });
        }
      }
    },
    [
      applyYouTubeVolume,
      setEngineSynced,
      startKeepAliveAnchor,
      stopAudioElement,
      stopKeepAliveAnchor,
      stopYouTubePlayer,
      syncMediaSessionPosition,
    ]
  );

  const activeAudioOption: MusicAudioStreamOption | null = useMemo(() => {
    if (!streamData || streamData.streams.length === 0) return null;
    return streamData.streams[selectedStreamIdx] || streamData.streams[0] || null;
  }, [streamData, selectedStreamIdx]);

  const activeAudioSrc = useMemo(() => {
    if (activeEngine !== 'audio') return '';
    if (activeAudioOption) {
      return (
        activeAudioOption.proxyUrl ||
        `/api/proxy?url=${encodeURIComponent(activeAudioOption.url)}`
      );
    }
    if (streamData?.proxyAudioUrl) return streamData.proxyAudioUrl;
    if (streamData?.bestAudioUrl) {
      return `/api/proxy?url=${encodeURIComponent(streamData.bestAudioUrl)}`;
    }
    return '';
  }, [activeAudioOption, activeEngine, streamData]);

  const isPlayableReady = Boolean(
    (activeEngine === 'audio' && activeAudioSrc) ||
      (activeEngine === 'youtube' && activeTrack?.videoId)
  );

  const stopBackgroundBuffering = useCallback(() => {
    backgroundBufferAbortRef.current?.abort();
    backgroundBufferAbortRef.current = null;
  }, []);

  const syncNativeAudioBufferMetrics = useCallback((audio: HTMLAudioElement) => {
    const dur =
      Number.isFinite(audio.duration) && audio.duration > 0
        ? audio.duration
        : durationRef.current;
    let bufferedEnd = 0;
    try {
      const ranges = audio.buffered;
      if (ranges && ranges.length > 0) {
        const cur = Number.isFinite(audio.currentTime) ? audio.currentTime : 0;
        for (let i = 0; i < ranges.length; i += 1) {
          const start = ranges.start(i);
          const end = ranges.end(i);
          if (cur >= start - 0.5 && cur <= end + 0.5) {
            bufferedEnd = Math.max(bufferedEnd, end);
          }
        }
        if (bufferedEnd === 0) {
          bufferedEnd = ranges.end(ranges.length - 1);
        }
      }
    } catch {
      // ignore TimeRanges access errors
    }

    const nativePct = dur > 0 ? Math.min(100, Math.max(0, (bufferedEnd / dur) * 100)) : 0;
    const effectivePct = Math.min(100, Math.max(nativePct, backgroundBufferedPercentRef.current));
    const effectiveTime = dur > 0 ? (effectivePct / 100) * dur : bufferedEnd;

    setBufferedPercent(effectivePct);
    setBufferedTime(effectiveTime);

    return { bufferedEnd, dur, effectivePct };
  }, []);

  const startBackgroundTrackBuffering = useCallback(
    async (
      srcUrl: string,
      sessionId: number,
      audioOption: MusicAudioStreamOption | null
    ) => {
      if (!srcUrl || typeof window === 'undefined' || isNavigatorOffline()) return;
      const runKey = `${sessionId}|${srcUrl}`;
      if (phase2StartedForSessionRef.current === runKey) return;
      phase2StartedForSessionRef.current = runKey;

      backgroundBufferAbortRef.current?.abort();
      const controller = new AbortController();
      backgroundBufferAbortRef.current = controller;

      const bitrateBps =
        audioOption?.bitrate && audioOption.bitrate > 0 ? audioOption.bitrate : 128_000;
      // Phase 1 targets the first 4-5 seconds (~5s + container header bytes)
      const phase1Bytes = Math.min(
        524_288,
        Math.max(98_304, Math.ceil((bitrateBps / 8) * 5 + 32_768))
      );

      let totalBytes =
        audioOption?.contentLength && audioOption.contentLength > 0
          ? audioOption.contentLength
          : 0;

      try {
        if (!totalBytes) {
          const headRes = await fetch(srcUrl, {
            method: 'GET',
            headers: { Range: 'bytes=0-1' },
            signal: controller.signal,
          });
          const contentRange = headRes.headers.get('content-range') || '';
          const match = /\/(\d+)$/.exec(contentRange);
          if (match) {
            totalBytes = Number.parseInt(match[1], 10);
          } else {
            const cl = Number.parseInt(headRes.headers.get('content-length') || '0', 10);
            if (headRes.status === 200 && Number.isFinite(cl) && cl > 1) {
              totalBytes = cl;
            }
          }
          try {
            await headRes.arrayBuffer();
          } catch {
            // ignore probe body read errors
          }
        }

        if (
          controller.signal.aborted ||
          sessionId !== playbackSessionIdRef.current ||
          activeEngineRef.current !== 'audio'
        ) {
          return;
        }

        if (!totalBytes || totalBytes <= phase1Bytes) {
          backgroundBufferedPercentRef.current = 100;
          setBufferedPercent(100);
          if (durationRef.current > 0) setBufferedTime(durationRef.current);
          setBufferingPhase('complete');
          return;
        }

        setBufferingPhase((prev) => (prev === 'complete' ? prev : 'background'));

        const audio = audioRef.current;
        let currentNativeRatio = 0;
        if (audio) {
          const { bufferedEnd, dur } = syncNativeAudioBufferMetrics(audio);
          if (dur > 0 && bufferedEnd >= dur - 0.5) {
            backgroundBufferedPercentRef.current = 100;
            setBufferedPercent(100);
            setBufferedTime(dur);
            setBufferingPhase('complete');
            return;
          }
          if (dur > 0 && bufferedEnd > 0) {
            currentNativeRatio = Math.min(0.98, Math.max(0, bufferedEnd / dur));
          }
        }

        let cursor = Math.max(
          phase1Bytes,
          Math.floor(currentNativeRatio * totalBytes)
        );
        const chunkSize = 262_144; // 256 KB polite background chunks

        while (cursor < totalBytes) {
          if (
            controller.signal.aborted ||
            sessionId !== playbackSessionIdRef.current ||
            activeEngineRef.current !== 'audio' ||
            isNavigatorOffline()
          ) {
            return;
          }

          const end = Math.min(totalBytes - 1, cursor + chunkSize - 1);
          const chunkRes = await fetch(srcUrl, {
            method: 'GET',
            headers: { Range: `bytes=${cursor}-${end}` },
            signal: controller.signal,
          });
          if (!chunkRes.ok && chunkRes.status !== 206) {
            return;
          }
          await chunkRes.arrayBuffer();

          if (
            controller.signal.aborted ||
            sessionId !== playbackSessionIdRef.current ||
            activeEngineRef.current !== 'audio'
          ) {
            return;
          }

          cursor = end + 1;
          const pct = Math.min(100, (cursor / totalBytes) * 100);
          backgroundBufferedPercentRef.current = Math.max(
            backgroundBufferedPercentRef.current,
            pct
          );
          if (audioRef.current) {
            syncNativeAudioBufferMetrics(audioRef.current);
          } else {
            setBufferedPercent(backgroundBufferedPercentRef.current);
            if (durationRef.current > 0) {
              setBufferedTime((backgroundBufferedPercentRef.current / 100) * durationRef.current);
            }
          }

          if (cursor < totalBytes) {
            await new Promise<void>((resolve) => {
              const t = window.setTimeout(resolve, 80);
              controller.signal.addEventListener(
                'abort',
                () => {
                  window.clearTimeout(t);
                  resolve();
                },
                { once: true }
              );
            });
          }
        }

        if (!controller.signal.aborted && sessionId === playbackSessionIdRef.current) {
          backgroundBufferedPercentRef.current = 100;
          setBufferedPercent(100);
          if (durationRef.current > 0) setBufferedTime(durationRef.current);
          setBufferingPhase('complete');
        }
      } catch {
        // Ignore aborted/transient background buffering failures; audio element handles active stream
      }
    },
    [syncNativeAudioBufferMetrics]
  );

  useEffect(() => {
    return () => {
      playbackSessionIdRef.current += 1;
      transitioningSessionIdRef.current = null;
      pendingTransitionRef.current = null;
      trackLoadAbortRef.current?.abort();
      stopBackgroundBuffering();
      clearAudioStallRecoveryTimer();
      clearBackgroundResumeTimers();
      if (audioRef.current) {
        audioRef.current.pause();
        audioRef.current.removeAttribute('src');
        audioRef.current.load();
      }
      if (keepAliveAudioRef.current) {
        keepAliveAudioRef.current.pause();
        keepAliveAudioRef.current.removeAttribute('src');
        keepAliveAudioRef.current.load();
      }
      if (keepAliveWavUrlRef.current) {
        URL.revokeObjectURL(keepAliveWavUrlRef.current);
        keepAliveWavUrlRef.current = null;
      }
      if (ytPlayerRef.current) {
        try {
          ytPlayerRef.current.stopVideo();
          ytPlayerRef.current.destroy();
        } catch {
          // ignore cleanup error
        }
        ytPlayerRef.current = null;
        ytReadyRef.current = false;
      }
    };
  }, [clearAudioStallRecoveryTimer, clearBackgroundResumeTimers]);

  useEffect(() => {
    if (typeof window === 'undefined') return;
    const handleOffline = () => {
      if (!activeTrack) return;
      if (isBuffering || streamLoading) {
        setIsPlaying(false);
        setIsBuffering(false);
        setPlaybackError({
          code: 'NETWORK',
          message: 'Internet connection lost. Reconnect and tap Retry.',
          recoverable: true,
        });
      }
    };
    const handleOnline = () => {
      setPlaybackError((prev) =>
        prev?.code === 'NETWORK'
          ? {
              code: 'NETWORK',
              message: 'Connection restored. Tap Retry to resume playback.',
              recoverable: true,
            }
          : prev
      );
    };
    window.addEventListener('offline', handleOffline);
    window.addEventListener('online', handleOnline);
    return () => {
      window.removeEventListener('offline', handleOffline);
      window.removeEventListener('online', handleOnline);
    };
  }, [activeTrack, isBuffering, streamLoading]);

  useEffect(() => {
    if (!activeTrack || playbackError || (!isBuffering && !streamLoading)) return;
    const sessionId = playbackSessionIdRef.current;
    const watchdog = window.setTimeout(() => {
      if (sessionId !== playbackSessionIdRef.current) return;

      if (isNavigatorOffline()) {
        setIsPlaying(false);
        setIsBuffering(false);
        setPlaybackError({
          code: 'NETWORK',
          message: 'You appear to be offline. Reconnect to the internet and tap Retry.',
          recoverable: true,
        });
        return;
      }

      if (activeEngineRef.current === 'audio') {
        if (streamData && selectedStreamIdx + 1 < streamData.streams.length) {
          setSelectedStreamIdx((idx) => idx + 1);
          return;
        }
        if (!ytFallbackAttemptedRef.current && activeTrack.videoId) {
          void startYouTubePlayback(activeTrack.videoId, sessionId);
          return;
        }
      }

      setIsPlaying(false);
      setIsBuffering(false);
      setPlaybackError({
        code: 'TIMEOUT',
        message: 'Playback timed out while loading. Check your connection and tap Retry.',
        recoverable: true,
      });
    }, PLAYBACK_WATCHDOG_MS);

    return () => window.clearTimeout(watchdog);
  }, [
    activeEngine,
    activeTrack,
    isBuffering,
    playbackError,
    selectedStreamIdx,
    startYouTubePlayback,
    streamData,
    streamLoading,
  ]);

  const syncUnderlyingAudioAndYouTube = useCallback(
    (nextVolume: number, nextMuted: boolean) => {
      volumeRef.current = nextVolume;
      isMutedRef.current = nextMuted;
      if (nextVolume > 0) {
        lastNonZeroVolumeRef.current = nextVolume;
      }
      lastLocalVolumeWriteAtRef.current = Date.now();

      const audio = audioRef.current;
      if (audio) {
        if (Math.abs(audio.volume - nextVolume) > 0.001) {
          audio.volume = nextVolume;
        }
        if (audio.muted !== nextMuted) {
          audio.muted = nextMuted;
        }
      }

      if (ytPlayerRef.current && ytReadyRef.current) {
        applyYouTubeVolume(ytPlayerRef.current);
      }
    },
    [applyYouTubeVolume]
  );

  const setVolume: React.Dispatch<React.SetStateAction<number>> = useCallback(
    (action) => {
      const raw = typeof action === 'function' ? action(volumeRef.current) : action;
      const clamped = Number.isFinite(raw)
        ? Math.min(1, Math.max(0, raw))
        : volumeRef.current;
      const nextMuted = clamped === 0;
      setVolumeState(clamped);
      setIsMutedState(nextMuted);
      syncUnderlyingAudioAndYouTube(clamped, nextMuted);
    },
    [syncUnderlyingAudioAndYouTube]
  );

  const setIsMuted: React.Dispatch<React.SetStateAction<boolean>> = useCallback(
    (action) => {
      const nextMuted = typeof action === 'function' ? action(isMutedRef.current) : action;
      let nextVolume = volumeRef.current;
      if (!nextMuted && nextVolume === 0) {
        nextVolume = lastNonZeroVolumeRef.current > 0 ? lastNonZeroVolumeRef.current : 0.9;
        setVolumeState(nextVolume);
      }
      setIsMutedState(nextMuted);
      syncUnderlyingAudioAndYouTube(nextVolume, nextMuted);
    },
    [syncUnderlyingAudioAndYouTube]
  );

  useEffect(() => {
    isPlayingRef.current = isPlaying;
  }, [isPlaying]);

  useEffect(() => {
    isBufferingRef.current = isBuffering;
  }, [isBuffering]);

  useEffect(() => {
    streamLoadingRef.current = streamLoading;
  }, [streamLoading]);

  useEffect(() => {
    currentTimeRef.current = currentTime;
  }, [currentTime]);

  useEffect(() => {
    durationRef.current = duration;
  }, [duration]);

  const syncVolumeFromAudioElement = useCallback(
    (audio: HTMLAudioElement) => {
      const nextVol = Number.isFinite(audio.volume)
        ? Math.min(1, Math.max(0, audio.volume))
        : volumeRef.current;
      const nextMuted = Boolean(audio.muted) || nextVol === 0;

      if (nextVol > 0) {
        lastNonZeroVolumeRef.current = nextVol;
      }

      if (Math.abs(nextVol - volumeRef.current) > 0.001) {
        volumeRef.current = nextVol;
        setVolumeState(nextVol);
      }

      if (nextMuted !== isMutedRef.current) {
        isMutedRef.current = nextMuted;
        setIsMutedState(nextMuted);
      }

      if (ytPlayerRef.current && ytReadyRef.current) {
        applyYouTubeVolume(ytPlayerRef.current);
      }
    },
    [applyYouTubeVolume]
  );

  useEffect(() => {
    const audio = audioRef.current;
    if (audio) {
      if (Math.abs(audio.volume - volume) > 0.001) {
        audio.volume = volume;
      }
      if (audio.muted !== isMuted) {
        audio.muted = isMuted;
      }
    }
    if (ytPlayerRef.current && ytReadyRef.current) {
      applyYouTubeVolume(ytPlayerRef.current);
    }
  }, [applyYouTubeVolume, volume, isMuted]);

  useEffect(() => {
    const audio = audioRef.current;
    if (!audio) return;
    if (Math.abs(audio.volume - volumeRef.current) > 0.001) {
      audio.volume = volumeRef.current;
    }
    if (audio.muted !== isMutedRef.current) {
      audio.muted = isMutedRef.current;
    }
    const handleAudioVolumeChange = () => {
      syncVolumeFromAudioElement(audio);
    };
    audio.onvolumechange = handleAudioVolumeChange;
    return () => {
      if (audio.onvolumechange === handleAudioVolumeChange) {
        audio.onvolumechange = null;
      }
    };
  }, [syncVolumeFromAudioElement]);

  useEffect(() => {
    if (activeEngine !== 'youtube') return;
    const interval = window.setInterval(() => {
      const player = ytPlayerRef.current;
      if (!player || !ytReadyRef.current) return;
      try {
        const t = player.getCurrentTime();
        const d = player.getDuration();
        if (Number.isFinite(t) && t >= 0) {
          setCurrentTime(t);
        }
        if (Number.isFinite(d) && d > 0) {
          setDuration(d);
        }
        if (Date.now() - lastLocalVolumeWriteAtRef.current > 1200) {
          const ytVolRaw = player.getVolume?.();
          const ytMutedRaw = player.isMuted?.();
          if (typeof ytVolRaw === 'number' && Number.isFinite(ytVolRaw)) {
            const normalizedVol = Math.min(1, Math.max(0, ytVolRaw / 100));
            if (Math.abs(normalizedVol - volumeRef.current) > 0.015) {
              volumeRef.current = normalizedVol;
              if (normalizedVol > 0) {
                lastNonZeroVolumeRef.current = normalizedVol;
              }
              setVolumeState(normalizedVol);
              if (audioRef.current) {
                audioRef.current.volume = normalizedVol;
              }
            }
          }
          if (typeof ytMutedRaw === 'boolean' && ytMutedRaw !== isMutedRef.current) {
            isMutedRef.current = ytMutedRaw;
            setIsMutedState(ytMutedRaw);
            if (audioRef.current) {
              audioRef.current.muted = ytMutedRaw;
            }
          }
        }
        const loadedFraction = player.getVideoLoadedFraction?.();
        if (typeof loadedFraction === 'number' && Number.isFinite(loadedFraction)) {
          const clampedFrac = Math.min(1, Math.max(0, loadedFraction));
          const dur = Number.isFinite(d) && d > 0 ? d : durationRef.current;
          const pct = clampedFrac * 100;
          const bTime = dur > 0 ? clampedFrac * dur : 0;
          setBufferedPercent(pct);
          setBufferedTime(bTime);
          if (pct >= 99) {
            setBufferingPhase('complete');
          } else if (dur > 0 && bTime >= Math.min(4.5, dur)) {
            setBufferingPhase('background');
          } else {
            setBufferingPhase('initial');
          }
        }
      } catch {
        // ignore transient polling error
      }
    }, 120);
    return () => window.clearInterval(interval);
  }, [activeEngine]);

  useEffect(() => {
    const audio = audioRef.current;
    if (!audio) return;
    if (activeEngine !== 'audio' || !activeAudioSrc) {
      if (activeEngine !== 'audio') {
        explicitPauseRef.current = true;
        audio.pause();
      }
      stopBackgroundBuffering();
      return;
    }

    const sessionId = playbackSessionIdRef.current;
    const syncSwitch = synchronousAudioSwitchRef.current;
    if (
      syncSwitch &&
      syncSwitch.sessionId === sessionId &&
      syncSwitch.audioSrc === activeAudioSrc
    ) {
      synchronousAudioSwitchRef.current = null;
      stopYouTubePlayer(true);
      stopBackgroundBuffering();
      backgroundBufferedPercentRef.current = 0;
      phase2StartedForSessionRef.current = '';
      setBufferedTime(0);
      setBufferedPercent(0);
      setBufferingPhase('initial');
      setDuration(activeTrack?.durationSeconds || streamData?.durationSeconds || 0);
      setPlaybackError(null);
      if (!audio.paused && audio.readyState >= 3) {
        setIsPlaying(true);
        setIsBuffering(false);
        void startBackgroundTrackBuffering(activeAudioSrc, sessionId, activeAudioOption);
      }
      return;
    }

    stopYouTubePlayer(true);
    stopBackgroundBuffering();
    backgroundBufferedPercentRef.current = 0;
    phase2StartedForSessionRef.current = '';
    setBufferedTime(0);
    setBufferedPercent(0);
    setBufferingPhase('initial');
    ensurePlaybackAudioSession();
    explicitPauseRef.current = false;
    const resumeAt = resumeAudioTimeRef.current;
    if (resumeAt === null) {
      setCurrentTime(0);
    }
    setDuration(activeTrack?.durationSeconds || streamData?.durationSeconds || 0);
    setPlaybackError(null);
    setIsBuffering(true);
    // Phase 1: prioritize immediate small buffer (4-5s) for near-instant playback start
    audio.preload = 'auto';
    audio.src = activeAudioSrc;
    audio.load();
    const playPromise = audio.play();
    if (playPromise && typeof playPromise.catch === 'function') {
      playPromise.catch((err: unknown) => {
        if (
          sessionId !== playbackSessionIdRef.current ||
          activeEngineRef.current !== 'audio'
        ) {
          return;
        }
        const errName =
          err && typeof err === 'object' && 'name' in err
            ? String((err as { name?: unknown }).name)
            : '';
        if (errName === 'AbortError') return;

        setIsPlaying(false);
        setIsBuffering(false);

        if (errName === 'NotAllowedError') {
          userWantsPlaybackRef.current = false;
          stopKeepAliveAnchor();
          setPlaybackError({
            code: 'AUTOPLAY_BLOCKED',
            message: 'Browser paused autoplay. Tap Play to start audio.',
            recoverable: true,
          });
          return;
        }

        if (streamData && selectedStreamIdx + 1 < streamData.streams.length) {
          setSelectedStreamIdx((idx) => idx + 1);
        } else if (!ytFallbackAttemptedRef.current && activeTrack?.videoId) {
          void startYouTubePlayback(activeTrack.videoId, sessionId);
        } else {
          userWantsPlaybackRef.current = false;
          stopKeepAliveAnchor();
          setPlaybackError(mapMediaErrorCode(audio.error?.code));
        }
      });
    }
  }, [
    activeAudioOption,
    activeAudioSrc,
    activeEngine,
    activeTrack?.durationSeconds,
    activeTrack?.videoId,
    selectedStreamIdx,
    startBackgroundTrackBuffering,
    startYouTubePlayback,
    stopBackgroundBuffering,
    stopKeepAliveAnchor,
    stopYouTubePlayer,
    streamData,
  ]);

  const loadAndPlayTrackInternal = useCallback(
    async (
      track: QueueTrack,
      nextQueue?: QueueTrack[],
      indexInQueue?: number,
      preStarted?: PreStartedAudioHandoff,
      overrideSessionId?: number
    ) => {
      trackLoadAbortRef.current?.abort();
      const controller = new AbortController();
      trackLoadAbortRef.current = controller;

      const isPreStarted = Boolean(preStarted);
      const sessionId = preStarted
        ? preStarted.sessionId
        : typeof overrideSessionId === 'number'
        ? overrideSessionId
        : playbackSessionIdRef.current + 1;
      playbackSessionIdRef.current = sessionId;
      transitioningSessionIdRef.current = sessionId;
      ytFallbackAttemptedRef.current = false;
      audioStallRecoveryAttemptsRef.current = 0;
      clearAudioStallRecoveryTimer();
      if (!isPreStarted) {
        synchronousAudioSwitchRef.current = null;
      }

      activeTrackRef.current = track;
      setActiveTrack(track);
      let resolvedQueueForPrefetch = nextQueue && nextQueue.length > 0 ? nextQueue : queueRef.current;
      let resolvedIndexForPrefetch =
        typeof indexInQueue === 'number' && indexInQueue >= 0
          ? indexInQueue
          : currentTrackIndexRef.current;

      if (nextQueue && nextQueue.length > 0) {
        const resolvedIdx =
          typeof indexInQueue === 'number' && indexInQueue >= 0 ? indexInQueue : 0;
        queueRef.current = nextQueue;
        currentTrackIndexRef.current = resolvedIdx;
        pendingTransitionRef.current = {
          sessionId,
          trackId: track.videoId,
          trackIndex: resolvedIdx,
        };
        resolvedQueueForPrefetch = nextQueue;
        resolvedIndexForPrefetch = resolvedIdx;
        setQueue(nextQueue);
        setCurrentTrackIndex(resolvedIdx);
      } else {
        setQueue((prev) => {
          const existingIdx = prev.findIndex((t) => t.videoId === track.videoId);
          if (existingIdx >= 0) {
            currentTrackIndexRef.current = existingIdx;
            pendingTransitionRef.current = {
              sessionId,
              trackId: track.videoId,
              trackIndex: existingIdx,
            };
            setCurrentTrackIndex(existingIdx);
            return prev;
          }
          const updated = [track, ...prev];
          queueRef.current = updated;
          currentTrackIndexRef.current = 0;
          pendingTransitionRef.current = {
            sessionId,
            trackId: track.videoId,
            trackIndex: 0,
          };
          setCurrentTrackIndex(0);
          return updated;
        });
      }

      // Anchor OS audio session BEFORE tearing down the previous track so background/lock-screen transitions never suspend
      userWantsPlaybackRef.current = true;
      explicitPauseRef.current = false;
      backgroundResumeAttemptsRef.current = 0;
      clearBackgroundResumeTimers();
      ensurePlaybackAudioSession();
      updateMediaSessionExplicitly(track, 'playing', {
        position: 0,
        duration: preStarted?.streamRes.durationSeconds || track.durationSeconds,
      });

      stopBackgroundBuffering();
      backgroundBufferedPercentRef.current = 0;
      phase2StartedForSessionRef.current = '';
      stopYouTubePlayer(true);
      resumeAudioTimeRef.current = null;
      currentTimeRef.current = 0;
      setCurrentTime(0);
      setBufferedTime(0);
      setBufferedPercent(0);
      setBufferingPhase('initial');
      setSongDetails(null);
      setChainData(null);
      setLyricsData(null);
      setPlaybackError(null);

      if (resolvedQueueForPrefetch.length > 1 && resolvedIndexForPrefetch >= 0) {
        preResolveQueueNeighbors(
          resolvedQueueForPrefetch,
          resolvedIndexForPrefetch,
          repeatModeRef.current
        );
      }

      if (isPreStarted && preStarted) {
        // Audio element was already synchronously assigned `src` and `.play()` was called in the event handler
        setEngineSynced('audio');
        setStreamData(preStarted.streamRes);
        setSelectedStreamIdx(preStarted.streamIdx);
        setStreamLoading(false);
        const resolvedDur = preStarted.streamRes.durationSeconds || track.durationSeconds || 0;
        durationRef.current = resolvedDur;
        setDuration(resolvedDur);
        setIsBuffering(Boolean(audioRef.current && audioRef.current.readyState < 3));
        setIsPlaying(true);
      } else {
        startKeepAliveAnchor();
        stopAudioElement(true);
        explicitPauseRef.current = false;
        setEngineSynced('none');
        const fallbackDur = track.durationSeconds || 0;
        durationRef.current = fallbackDur;
        setDuration(fallbackDur);
        setStreamData(null);
        setSelectedStreamIdx(0);
      }

      if (!track.videoId || !VALID_VIDEO_ID_RE.test(track.videoId)) {
        userWantsPlaybackRef.current = false;
        transitioningSessionIdRef.current = null;
        stopKeepAliveAnchor();
        setIsPlaying(false);
        setIsBuffering(false);
        setSongLoading(false);
        setChainLoading(false);
        setStreamLoading(false);
        setLyricsLoading(false);
        setPlaybackError({
          code: 'INVALID_TRACK',
          message: 'This track has an invalid ID and cannot be played.',
          recoverable: false,
        });
        return;
      }

      const hasSwController =
        typeof navigator !== 'undefined' &&
        'serviceWorker' in navigator &&
        Boolean(navigator.serviceWorker.controller);

      if (!isPreStarted && isNavigatorOffline() && !hasSwController) {
        userWantsPlaybackRef.current = false;
        transitioningSessionIdRef.current = null;
        stopKeepAliveAnchor();
        setIsPlaying(false);
        setIsBuffering(false);
        setSongLoading(false);
        setChainLoading(false);
        setStreamLoading(false);
        setLyricsLoading(false);
        setPlaybackError({
          code: 'NETWORK',
          message: 'You appear to be offline. Reconnect to the internet and tap Retry.',
          recoverable: true,
        });
        return;
      }

      if (!isPreStarted) {
        setIsBuffering(true);
        setStreamLoading(true);
      }
      setSongLoading(true);
      setChainLoading(true);
      setLyricsLoading(true);

      const streamParams = new URLSearchParams({ id: track.videoId });
      if (track.title) streamParams.set('title', track.title);
      if (track.artist && track.artist !== 'Unknown Artist') {
        streamParams.set('artist', track.artist);
      }

      const lyricsParams = new URLSearchParams({
        title: track.title,
        artist: track.artist !== 'Unknown Artist' ? track.artist : '',
        videoId: track.videoId,
      });

      const songPromise = fetch(`/api/songs/${encodeURIComponent(track.videoId)}`, {
        signal: controller.signal,
      })
        .then(async (r) => (r.ok ? await safeReadJson<MusicSongDetails>(r) : null))
        .catch(() => null);

      let secondaryMetadataStarted = false;
      const startSecondaryMetadata = () => {
        if (
          secondaryMetadataStarted ||
          controller.signal.aborted ||
          sessionId !== playbackSessionIdRef.current
        ) {
          return;
        }
        secondaryMetadataStarted = true;

        fetch(`/api/chain/${encodeURIComponent(track.videoId)}`, {
          signal: controller.signal,
        })
          .then(async (r) => (r.ok ? await safeReadJson<MusicChainResponse>(r) : null))
          .catch(() => null)
          .then((chain) => {
            if (controller.signal.aborted || sessionId !== playbackSessionIdRef.current) return;
            if (chain) setChainData(chain);
          })
          .finally(() => {
            if (!controller.signal.aborted && sessionId === playbackSessionIdRef.current) {
              setChainLoading(false);
            }
          });

        fetch(`/api/lyrics?${lyricsParams.toString()}`, {
          signal: controller.signal,
        })
          .then(async (r) => (r.ok ? await safeReadJson<MusicLyricsResponse>(r) : null))
          .catch(() => null)
          .then((lyrics) => {
            if (controller.signal.aborted || sessionId !== playbackSessionIdRef.current) return;
            if (lyrics) setLyricsData(lyrics);
          })
          .finally(() => {
            if (!controller.signal.aborted && sessionId === playbackSessionIdRef.current) {
              setLyricsLoading(false);
            }
          });
      };

      if (isPreStarted) {
        startSecondaryMetadata();
      } else {
        const cachedStream = getCachedResolvedStream(track.videoId);
        const cachedResolved = cachedStream
          ? resolveStreamAudioSelection(cachedStream, preferredAudioQualityRef.current)
          : null;

        if (cachedStream && cachedResolved) {
          setStreamData(cachedStream);
          setSelectedStreamIdx(cachedResolved.streamIdx);
          setPlaybackError(null);
          if (cachedStream.durationSeconds && cachedStream.durationSeconds > 0) {
            durationRef.current = cachedStream.durationSeconds;
            setDuration(cachedStream.durationSeconds);
          }
          stopYouTubePlayer(true);
          setEngineSynced('audio');
          setStreamLoading(false);
          startSecondaryMetadata();
        } else {
          fetchStreamJsonWithRetry(
            `/api/stream?${streamParams.toString()}`,
            controller.signal,
            STREAM_FETCH_MAX_RETRIES
          )
            .then((streamRes) => {
              if (controller.signal.aborted || sessionId !== playbackSessionIdRef.current) return;
              cacheResolvedStream(track.videoId, streamRes);
              setStreamData(streamRes);
              const selection = resolveStreamAudioSelection(
                streamRes,
                preferredAudioQualityRef.current
              );
              setSelectedStreamIdx(selection ? selection.streamIdx : 0);
              setPlaybackError(null);
              if (streamRes.durationSeconds && streamRes.durationSeconds > 0) {
                durationRef.current = streamRes.durationSeconds;
                setDuration(streamRes.durationSeconds);
                updateMediaSessionExplicitly(track, 'playing', {
                  position: 0,
                  duration: streamRes.durationSeconds,
                });
              }

              if (streamRes.playbackMode === 'direct' && streamRes.streams.length > 0) {
                stopYouTubePlayer(true);
                setEngineSynced('audio');
              } else {
                void startYouTubePlayback(track.videoId, sessionId);
              }
              startSecondaryMetadata();
            })
            .catch(() => {
              if (controller.signal.aborted || sessionId !== playbackSessionIdRef.current) return;
              if (isNavigatorOffline()) {
                transitioningSessionIdRef.current = null;
                stopKeepAliveAnchor();
                setIsPlaying(false);
                setIsBuffering(false);
                setChainLoading(false);
                setLyricsLoading(false);
                setPlaybackError({
                  code: 'NETWORK',
                  message: 'You appear to be offline. Reconnect to the internet and tap Retry.',
                  recoverable: true,
                });
                return;
              }
              void startYouTubePlayback(track.videoId, sessionId);
              startSecondaryMetadata();
            })
            .finally(() => {
              if (!controller.signal.aborted && sessionId === playbackSessionIdRef.current) {
                setStreamLoading(false);
              }
            });
        }
      }

      songPromise
        .then((details) => {
          if (controller.signal.aborted || sessionId !== playbackSessionIdRef.current) return;
          if (details) {
            setSongDetails(details);
            setActiveTrack((prev) =>
              prev && prev.videoId === track.videoId
                ? {
                    ...prev,
                    title: details.title || prev.title,
                    artists: details.artists.length > 0 ? details.artists : prev.artists,
                    artist:
                      details.artists.length > 0
                        ? getArtistDisplay(details.artists, prev.artist)
                        : prev.artist,
                    album: details.album || prev.album,
                    thumbnail: details.thumbnail || prev.thumbnail,
                    duration: details.duration || prev.duration,
                    durationSeconds: details.durationSeconds || prev.durationSeconds,
                  }
                : prev
            );

            if ((!nextQueue || nextQueue.length <= 1) && details.related.length > 0) {
              const relatedQueue = details.related
                .map(searchItemToQueueTrack)
                .filter((t): t is QueueTrack => t !== null && t.videoId !== track.videoId);
              if (relatedQueue.length > 0) {
                const updatedQueue = [
                  {
                    ...track,
                    title: details.title || track.title,
                    artists: details.artists.length > 0 ? details.artists : track.artists,
                    artist:
                      details.artists.length > 0
                        ? getArtistDisplay(details.artists, track.artist)
                        : track.artist,
                    album: details.album || track.album,
                    thumbnail: details.thumbnail || track.thumbnail,
                  },
                  ...relatedQueue,
                ];
                queueRef.current = updatedQueue;
                currentTrackIndexRef.current = 0;
                pendingTransitionRef.current = {
                  sessionId,
                  trackId: track.videoId,
                  trackIndex: 0,
                };
                setQueue(updatedQueue);
                setCurrentTrackIndex(0);
                preResolveQueueNeighbors(updatedQueue, 0, repeatModeRef.current);
              }
            }
          }
        })
        .finally(() => {
          if (!controller.signal.aborted && sessionId === playbackSessionIdRef.current) {
            setSongLoading(false);
          }
        });
    },
    [
      cacheResolvedStream,
      clearAudioStallRecoveryTimer,
      clearBackgroundResumeTimers,
      getCachedResolvedStream,
      preResolveQueueNeighbors,
      setEngineSynced,
      startKeepAliveAnchor,
      startYouTubePlayback,
      stopAudioElement,
      stopBackgroundBuffering,
      stopKeepAliveAnchor,
      stopYouTubePlayer,
    ]
  );

  const transitionToTrackSequentially = useCallback(
    (targetTrack: QueueTrack, targetQueue: QueueTrack[], targetIndex: number) => {
      const audio = audioRef.current;
      const nextSessionId = playbackSessionIdRef.current + 1;

      // Synchronously advance session & queue refs so rapid consecutive next/previous skips
      // always step sequentially (idx -> idx+1 -> idx+2) without waiting for React state commits.
      playbackSessionIdRef.current = nextSessionId;
      transitioningSessionIdRef.current = nextSessionId;
      trackLoadAbortRef.current?.abort();
      clearAudioStallRecoveryTimer();
      audioStallRecoveryAttemptsRef.current = 0;
      ytFallbackAttemptedRef.current = false;
      userWantsPlaybackRef.current = true;
      explicitPauseRef.current = false;
      backgroundResumeAttemptsRef.current = 0;

      queueRef.current = targetQueue;
      currentTrackIndexRef.current = targetIndex;
      activeTrackRef.current = targetTrack;
      currentTimeRef.current = 0;
      durationRef.current = targetTrack.durationSeconds || 0;
      pendingTransitionRef.current = {
        sessionId: nextSessionId,
        trackId: targetTrack.videoId,
        trackIndex: targetIndex,
      };

      ensurePlaybackAudioSession();
      // Keep OS audio focus anchored across back-to-back sequential transitions;
      // released cleanly in `onPlaying` once the target audio element outputs sound.
      startKeepAliveAnchor();

      const cachedStream = getCachedResolvedStream(targetTrack.videoId);
      const resolved = cachedStream
        ? resolveStreamAudioSelection(cachedStream, preferredAudioQualityRef.current)
        : null;

      updateMediaSessionExplicitly(targetTrack, 'playing', {
        position: 0,
        duration: cachedStream?.durationSeconds || targetTrack.durationSeconds,
      });

      // Immediately pre-resolve neighbors around the new index so subsequent skips stay synchronous
      preResolveQueueNeighbors(targetQueue, targetIndex, repeatModeRef.current);

      if (audio && cachedStream && resolved?.audioSrc) {
        activeEngineRef.current = 'audio';
        synchronousAudioSwitchRef.current = {
          sessionId: nextSessionId,
          videoId: targetTrack.videoId,
          audioSrc: resolved.audioSrc,
        };
        stopYouTubePlayer(true);

        audio.preload = 'auto';
        audio.src = resolved.audioSrc;
        const playPromise = audio.play();
        if (playPromise && typeof playPromise.catch === 'function') {
          playPromise.catch((err: unknown) => {
            if (
              nextSessionId !== playbackSessionIdRef.current ||
              activeEngineRef.current !== 'audio'
            ) {
              return;
            }
            const errName =
              err && typeof err === 'object' && 'name' in err
                ? String((err as { name?: unknown }).name)
                : '';
            if (errName === 'AbortError') return;
            if (!ytFallbackAttemptedRef.current && targetTrack.videoId) {
              void startYouTubePlayback(targetTrack.videoId, nextSessionId);
            }
          });
        }

        void loadAndPlayTrackInternal(targetTrack, targetQueue, targetIndex, {
          sessionId: nextSessionId,
          streamRes: cachedStream,
          streamIdx: resolved.streamIdx,
          audioSrc: resolved.audioSrc,
        });
        return;
      }

      void loadAndPlayTrackInternal(
        targetTrack,
        targetQueue,
        targetIndex,
        undefined,
        nextSessionId
      );
    },
    [
      clearAudioStallRecoveryTimer,
      getCachedResolvedStream,
      loadAndPlayTrackInternal,
      preResolveQueueNeighbors,
      startKeepAliveAnchor,
      startYouTubePlayback,
      stopYouTubePlayer,
    ]
  );

  const loadAndPlayTrack = useCallback(
    async (track: QueueTrack, nextQueue?: QueueTrack[], indexInQueue?: number) => {
      const effectiveQueue =
        nextQueue && nextQueue.length > 0
          ? nextQueue
          : queueRef.current.length > 0
          ? queueRef.current
          : [track];
      let effectiveIndex =
        typeof indexInQueue === 'number' && indexInQueue >= 0
          ? indexInQueue
          : effectiveQueue.findIndex((item) => item.videoId === track.videoId);
      let finalQueue = effectiveQueue;
      if (effectiveIndex < 0) {
        finalQueue = [track, ...effectiveQueue];
        effectiveIndex = 0;
      }
      transitionToTrackSequentially(track, finalQueue, effectiveIndex);
    },
    [transitionToTrackSequentially]
  );

  const handleSeek = useCallback(
    (nextSec: number) => {
      if (!Number.isFinite(nextSec)) return;
      const clamped = Math.max(0, nextSec);
      if (activeEngineRef.current === 'youtube') {
        if (ytPlayerRef.current && ytReadyRef.current) {
          try {
            ytPlayerRef.current.seekTo(clamped, true);
          } catch {
            // ignore seek error
          }
        }
        currentTimeRef.current = clamped;
        setCurrentTime(clamped);
        syncMediaSessionPosition(true);
        return;
      }
      const audio = audioRef.current;
      if (!audio) return;
      audio.currentTime = clamped;
      currentTimeRef.current = clamped;
      setCurrentTime(clamped);
      syncMediaSessionPosition(true);
    },
    [syncMediaSessionPosition]
  );

  const selectStreamIndex = useCallback(
    (idx: number) => {
      resumeAudioTimeRef.current = currentTimeRef.current;
      setPlaybackError(null);
      if (userWantsPlaybackRef.current) {
        startKeepAliveAnchor();
      }
      setSelectedStreamIdx(idx);
    },
    [startKeepAliveAnchor]
  );

  const playNextTrack = useCallback(() => {
    const currentQueue = queueRef.current;
    const currentIdx = currentTrackIndexRef.current;
    const currentRepeat = repeatModeRef.current;
    const isShuffle = shuffleEnabledRef.current;
    const currentActive = activeTrackRef.current;

    if (currentQueue.length === 0) return;

    if (currentRepeat === 'one' && currentActive) {
      updateMediaSessionExplicitly(currentActive, 'playing', {
        position: 0,
        duration: durationRef.current || currentActive.durationSeconds,
      });
      handleSeek(0);
      setPlaybackError(null);
      userWantsPlaybackRef.current = true;
      explicitPauseRef.current = false;
      ensurePlaybackAudioSession();
      if (activeEngineRef.current === 'youtube') {
        startKeepAliveAnchor();
        if (ytPlayerRef.current && ytReadyRef.current) {
          try {
            ytPlayerRef.current.playVideo();
          } catch {
            // ignore
          }
        }
      } else if (audioRef.current) {
        void audioRef.current.play().catch((err: unknown) => {
          const errName =
            err && typeof err === 'object' && 'name' in err
              ? String((err as { name?: unknown }).name)
              : '';
          if (errName === 'NotAllowedError') {
            setPlaybackError({
              code: 'AUTOPLAY_BLOCKED',
              message: 'Browser paused autoplay. Tap Play to start audio.',
              recoverable: true,
            });
          }
        });
      }
      return;
    }

    let nextIdx = currentIdx + 1;
    if (isShuffle && currentQueue.length > 1) {
      let randIdx = currentIdx;
      while (randIdx === currentIdx) {
        randIdx = Math.floor(Math.random() * currentQueue.length);
      }
      nextIdx = randIdx;
    } else if (nextIdx >= currentQueue.length) {
      if (currentRepeat === 'all') {
        nextIdx = 0;
      } else {
        userWantsPlaybackRef.current = false;
        explicitPauseRef.current = true;
        transitioningSessionIdRef.current = null;
        stopKeepAliveAnchor();
        audioRef.current?.pause();
        setIsPlaying(false);
        updateMediaSessionExplicitly(currentActive, 'paused');
        syncMediaSessionPosition(true);
        return;
      }
    }

    const nextTrack = currentQueue[nextIdx];
    if (nextTrack) {
      transitionToTrackSequentially(nextTrack, currentQueue, nextIdx);
    }
  }, [
    handleSeek,
    startKeepAliveAnchor,
    stopKeepAliveAnchor,
    syncMediaSessionPosition,
    transitionToTrackSequentially,
  ]);

  useEffect(() => {
    playNextTrackRef.current = playNextTrack;
  }, [playNextTrack]);

  const playPreviousTrack = useCallback(() => {
    const currentQueue = queueRef.current;
    const currentIdx = currentTrackIndexRef.current;
    const currentRepeat = repeatModeRef.current;
    const currentActive = activeTrackRef.current;

    if (currentTimeRef.current > 3) {
      currentTimeRef.current = 0;
      updateMediaSessionExplicitly(currentActive, 'playing', {
        position: 0,
        duration: durationRef.current || currentActive?.durationSeconds,
      });
      handleSeek(0);
      if (userWantsPlaybackRef.current) {
        explicitPauseRef.current = false;
        ensurePlaybackAudioSession();
        if (activeEngineRef.current === 'youtube' && ytPlayerRef.current && ytReadyRef.current) {
          try {
            ytPlayerRef.current.playVideo();
          } catch {
            // ignore
          }
        } else if (activeEngineRef.current === 'audio' && audioRef.current?.paused) {
          void audioRef.current.play().catch(() => {});
        }
      }
      return;
    }
    if (currentQueue.length === 0) return;
    const prevIdx =
      currentIdx > 0
        ? currentIdx - 1
        : currentRepeat === 'all'
        ? currentQueue.length - 1
        : 0;
    const prevTrack = currentQueue[prevIdx];
    if (prevTrack) {
      transitionToTrackSequentially(prevTrack, currentQueue, prevIdx);
    }
  }, [handleSeek, transitionToTrackSequentially]);

  const playTrackNext = useCallback(
    (track: QueueTrack) => {
      if (!track?.videoId) return;
      if (!activeTrack || queue.length === 0) {
        void loadAndPlayTrack(track, [track], 0);
        return;
      }
      if (activeTrack.videoId === track.videoId) return;
      const insertBase = currentTrackIndex >= 0 ? currentTrackIndex + 1 : queue.length;
      const before = queue
        .slice(0, insertBase)
        .filter((item) => item.videoId !== track.videoId);
      const after = queue
        .slice(insertBase)
        .filter((item) => item.videoId !== track.videoId);
      const updatedQueue = [...before, track, ...after];
      const nextCurrentIdx = updatedQueue.findIndex(
        (item) => item.videoId === activeTrack.videoId
      );
      setQueue(updatedQueue);
      if (nextCurrentIdx >= 0) {
        setCurrentTrackIndex(nextCurrentIdx);
      }
    },
    [activeTrack, currentTrackIndex, loadAndPlayTrack, queue]
  );

  const addTrackToQueue = useCallback(
    (track: QueueTrack) => {
      if (!track?.videoId) return;
      if (!activeTrack || queue.length === 0) {
        void loadAndPlayTrack(track, [track], 0);
        return;
      }
      setQueue((prev) => {
        if (prev.some((item) => item.videoId === track.videoId)) return prev;
        return [...prev, track];
      });
    },
    [activeTrack, loadAndPlayTrack, queue.length]
  );

  const togglePlayPause = useCallback(() => {
    if (activeEngineRef.current === 'youtube') {
      const player = ytPlayerRef.current;
      if (!player || !ytReadyRef.current) {
        if (activeTrack?.videoId) {
          void startYouTubePlayback(activeTrack.videoId, playbackSessionIdRef.current);
        }
        return;
      }
      try {
        const state = player.getPlayerState();
        if (state === 1) {
          userWantsPlaybackRef.current = false;
          explicitPauseRef.current = true;
          clearBackgroundResumeTimers();
          stopKeepAliveAnchor();
          player.pauseVideo();
        } else {
          if (isNavigatorOffline()) {
            setPlaybackError({
              code: 'NETWORK',
              message: 'You appear to be offline. Reconnect to the internet and tap Retry.',
              recoverable: true,
            });
            return;
          }
          userWantsPlaybackRef.current = true;
          explicitPauseRef.current = false;
          backgroundResumeAttemptsRef.current = 0;
          ensurePlaybackAudioSession();
          startKeepAliveAnchor();
          setPlaybackError(null);
          player.playVideo();
        }
      } catch {
        setPlaybackError({
          code: 'UNKNOWN',
          message: 'Could not toggle playback. Tap Retry to reload the track.',
          recoverable: true,
        });
      }
      return;
    }
    const audio = audioRef.current;
    if (!audio || !activeAudioSrc) return;
    if (audio.paused) {
      const hasBufferedOrSw =
        audio.readyState >= 2 ||
        (typeof navigator !== 'undefined' &&
          'serviceWorker' in navigator &&
          Boolean(navigator.serviceWorker.controller));
      if (isNavigatorOffline() && !hasBufferedOrSw) {
        setPlaybackError({
          code: 'NETWORK',
          message: 'You appear to be offline. Reconnect to the internet and tap Retry.',
          recoverable: true,
        });
        return;
      }
      userWantsPlaybackRef.current = true;
      explicitPauseRef.current = false;
      backgroundResumeAttemptsRef.current = 0;
      ensurePlaybackAudioSession();
      setPlaybackError(null);
      void audio.play().catch((err: unknown) => {
        userWantsPlaybackRef.current = false;
        stopKeepAliveAnchor();
        setIsPlaying(false);
        const errName =
          err && typeof err === 'object' && 'name' in err
            ? String((err as { name?: unknown }).name)
            : '';
        if (errName === 'AbortError') return;
        if (errName === 'NotAllowedError') {
          setPlaybackError({
            code: 'AUTOPLAY_BLOCKED',
            message: 'Browser paused autoplay. Tap Play again to start audio.',
            recoverable: true,
          });
        } else {
          setPlaybackError(mapMediaErrorCode(audio.error?.code));
        }
      });
    } else {
      userWantsPlaybackRef.current = false;
      explicitPauseRef.current = true;
      transitioningSessionIdRef.current = null;
      clearAudioStallRecoveryTimer();
      clearBackgroundResumeTimers();
      stopKeepAliveAnchor();
      audio.pause();
    }
  }, [
    activeAudioSrc,
    activeTrack?.videoId,
    clearAudioStallRecoveryTimer,
    clearBackgroundResumeTimers,
    startKeepAliveAnchor,
    startYouTubePlayback,
    stopKeepAliveAnchor,
  ]);

  const retryCurrentTrack = useCallback(() => {
    if (!activeTrack) return;
    if (playbackError?.code === 'AUTOPLAY_BLOCKED' && isPlayableReady) {
      togglePlayPause();
      return;
    }
    void loadAndPlayTrack(
      activeTrack,
      queue.length > 0 ? queue : undefined,
      currentTrackIndex >= 0 ? currentTrackIndex : undefined
    );
  }, [
    activeTrack,
    currentTrackIndex,
    isPlayableReady,
    loadAndPlayTrack,
    playbackError?.code,
    queue,
    togglePlayPause,
  ]);

  const cycleRepeatMode = useCallback(() => {
    setRepeatMode((prev) => (prev === 'off' ? 'all' : prev === 'all' ? 'one' : 'off'));
  }, []);

  useEffect(() => {
    setBottomNavVisible(getBottomNavVisible());
    return subscribeBottomNavVisibility((visible) => {
      setBottomNavVisible(visible);
    });
  }, []);

  const setMusicPlayerScreenOpen = useCallback((open: boolean) => {
    if (open) {
      setIsMusicPlayerScreenOpenState(true);
      return;
    }
    setIsMusicPlayerScreenOpenState(false);
    setIsMiniPlayerExpanded(false);
  }, []);

  const recoverStalledAudioSession = useCallback(
    async (sessionId: number, forceFreshStream = false) => {
      if (
        sessionId !== playbackSessionIdRef.current ||
        activeEngineRef.current !== 'audio' ||
        !userWantsPlaybackRef.current ||
        explicitPauseRef.current ||
        isNavigatorOffline()
      ) {
        return false;
      }

      const track = activeTrackRef.current;
      const audio = audioRef.current;
      if (!track || !audio) return false;

      if (audioStallRecoveryAttemptsRef.current >= MAX_AUDIO_STALL_RECOVERIES) {
        return false;
      }
      audioStallRecoveryAttemptsRef.current += 1;

      ensurePlaybackAudioSession();
      startKeepAliveAnchor();
      setIsBuffering(true);
      updateMediaSessionExplicitly(track, 'playing');

      const resumePosition = Number.isFinite(audio.currentTime) && audio.currentTime > 0
        ? audio.currentTime
        : currentTimeRef.current;

      // Attempt 1 (unless forced): re-issue load/play on current audio source (Service Worker retry handles transient timeouts)
      if (!forceFreshStream && audioStallRecoveryAttemptsRef.current === 1 && audio.src) {
        resumeAudioTimeRef.current = resumePosition > 0 ? resumePosition : null;
        transitioningSessionIdRef.current = sessionId;
        try {
          audio.load();
          const retryPlay = audio.play();
          if (retryPlay && typeof retryPlay.catch === 'function') {
            retryPlay.catch(() => {
              // Handled by audio lifecycle / next recovery step
            });
          }
          return true;
        } catch {
          // Fall through to fresh stream lookup
        }
      }

      // Attempt 2 (or forced): refresh signed stream URL via /api/stream with timeout+retry so long sessions recover from expired URLs
      const streamParams = new URLSearchParams({ id: track.videoId });
      if (track.title) streamParams.set('title', track.title);
      if (track.artist && track.artist !== 'Unknown Artist') {
        streamParams.set('artist', track.artist);
      }

      try {
        prefetchedStreamsMapRef.current.delete(track.videoId);
        const freshStream = await fetchStreamJsonWithRetry(
          `/api/stream?${streamParams.toString()}`,
          trackLoadAbortRef.current?.signal,
          STREAM_FETCH_MAX_RETRIES
        );
        if (
          sessionId !== playbackSessionIdRef.current ||
          !userWantsPlaybackRef.current ||
          explicitPauseRef.current
        ) {
          return false;
        }
        const resolved = resolveStreamAudioSelection(
          freshStream,
          preferredAudioQualityRef.current
        );
        if (resolved?.audioSrc) {
          cacheResolvedStream(track.videoId, freshStream);
          resumeAudioTimeRef.current = resumePosition > 0 ? resumePosition : null;
          transitioningSessionIdRef.current = sessionId;
          synchronousAudioSwitchRef.current = {
            sessionId,
            videoId: track.videoId,
            audioSrc: resolved.audioSrc,
          };
          setStreamData(freshStream);
          setSelectedStreamIdx(resolved.streamIdx);
          setPlaybackError(null);
          audio.preload = 'auto';
          audio.src = resolved.audioSrc;
          void audio.play().catch(() => {
            // Handled by audio lifecycle
          });
          return true;
        }
      } catch {
        // Fall through to normal error/YouTube fallback path
      }

      return false;
    },
    [cacheResolvedStream, startKeepAliveAnchor]
  );

  const scheduleAudioStallRecovery = useCallback(
    (sessionId: number) => {
      clearAudioStallRecoveryTimer();
      if (
        typeof window === 'undefined' ||
        sessionId !== playbackSessionIdRef.current ||
        activeEngineRef.current !== 'audio' ||
        !userWantsPlaybackRef.current ||
        explicitPauseRef.current ||
        isNavigatorOffline() ||
        audioStallRecoveryAttemptsRef.current >= MAX_AUDIO_STALL_RECOVERIES
      ) {
        return;
      }

      audioStallRecoveryTimerRef.current = window.setTimeout(() => {
        audioStallRecoveryTimerRef.current = null;
        const audio = audioRef.current;
        if (
          sessionId !== playbackSessionIdRef.current ||
          activeEngineRef.current !== 'audio' ||
          !userWantsPlaybackRef.current ||
          explicitPauseRef.current ||
          !audio ||
          audio.ended
        ) {
          return;
        }
        if (!audio.paused && audio.readyState >= 3) {
          return;
        }
        void recoverStalledAudioSession(sessionId, false);
      }, AUDIO_STALL_RECOVERY_DELAY_MS);
    },
    [clearAudioStallRecoveryTimer, recoverStalledAudioSession]
  );

  const stopAndDismissPlayer = useCallback(() => {
    playbackSessionIdRef.current += 1;
    transitioningSessionIdRef.current = null;
    pendingTransitionRef.current = null;
    synchronousAudioSwitchRef.current = null;
    trackLoadAbortRef.current?.abort();
    clearAudioStallRecoveryTimer();
    audioStallRecoveryAttemptsRef.current = 0;
    stopBackgroundBuffering();
    backgroundBufferedPercentRef.current = 0;
    phase2StartedForSessionRef.current = '';
    userWantsPlaybackRef.current = false;
    explicitPauseRef.current = true;
    clearBackgroundResumeTimers();
    stopKeepAliveAnchor();
    stopAudioElement();
    stopYouTubePlayer();
    setEngineSynced('none');
    setIsPlaying(false);
    setIsBuffering(false);
    setCurrentTime(0);
    setBufferedTime(0);
    setBufferedPercent(0);
    setBufferingPhase('idle');
    setDuration(0);
    setActiveTrack(null);
    setStreamData(null);
    setPlaybackError(null);
    setIsMiniPlayerExpanded(false);
  }, [
    clearAudioStallRecoveryTimer,
    clearBackgroundResumeTimers,
    setEngineSynced,
    stopAudioElement,
    stopBackgroundBuffering,
    stopKeepAliveAnchor,
    stopYouTubePlayer,
  ]);

  const requestOpenMusicPlayer = useCallback(() => {
    pendingOpenMusicPlayerRef.current = true;
    pendingOpenNowPlayingRef.current = false;
    setIsMiniPlayerExpanded(false);
    if (typeof window !== 'undefined') {
      window.dispatchEvent(
        new CustomEvent('calcmax:open-music-player', { detail: { openNowPlaying: false } })
      );
    }
  }, []);

  const peekPendingOpenMusicPlayer = useCallback(() => {
    return pendingOpenMusicPlayerRef.current || pendingOpenNowPlayingRef.current;
  }, []);

  const consumePendingOpenMusicPlayer = useCallback(() => {
    const val = pendingOpenMusicPlayerRef.current;
    pendingOpenMusicPlayerRef.current = false;
    return val;
  }, []);

  const requestOpenNowPlaying = useCallback(() => {
    pendingOpenMusicPlayerRef.current = true;
    pendingOpenNowPlayingRef.current = true;
    setIsMiniPlayerExpanded(false);
    if (typeof window !== 'undefined') {
      window.dispatchEvent(
        new CustomEvent('calcmax:open-music-player', { detail: { openNowPlaying: true } })
      );
    }
  }, []);

  const peekPendingOpenNowPlaying = useCallback(() => {
    return pendingOpenNowPlayingRef.current;
  }, []);

  const consumePendingOpenNowPlaying = useCallback(() => {
    const val = pendingOpenNowPlayingRef.current;
    pendingOpenNowPlayingRef.current = false;
    return val;
  }, []);

  const handleFloatingMusicIconClick = useCallback(() => {
    if (!activeTrack) {
      requestOpenMusicPlayer();
      return;
    }
    if (!isMiniPlayerExpanded) {
      setIsMiniPlayerExpanded(true);
      return;
    }
    setIsMiniPlayerExpanded(false);
    requestOpenNowPlaying();
  }, [activeTrack, isMiniPlayerExpanded, requestOpenMusicPlayer, requestOpenNowPlaying]);

  const mediaActionHandlersRef = useRef({
    handleSeek,
    loadAndPlayTrackInternal,
    transitionToTrackSequentially,
    playNextTrack,
    playPreviousTrack,
    retryCurrentTrack,
    setIsMuted,
    stopAndDismissPlayer,
    startKeepAliveAnchor,
    stopKeepAliveAnchor,
    startYouTubePlayback,
    stopYouTubePlayer,
    clearAudioStallRecoveryTimer,
    clearBackgroundResumeTimers,
    syncMediaSessionPosition,
  });

  useEffect(() => {
    mediaActionHandlersRef.current = {
      handleSeek,
      loadAndPlayTrackInternal,
      transitionToTrackSequentially,
      playNextTrack,
      playPreviousTrack,
      retryCurrentTrack,
      setIsMuted,
      stopAndDismissPlayer,
      startKeepAliveAnchor,
      stopKeepAliveAnchor,
      startYouTubePlayback,
      stopYouTubePlayer,
      clearAudioStallRecoveryTimer,
      clearBackgroundResumeTimers,
      syncMediaSessionPosition,
    };
  }, [
    handleSeek,
    loadAndPlayTrackInternal,
    transitionToTrackSequentially,
    playNextTrack,
    playPreviousTrack,
    retryCurrentTrack,
    setIsMuted,
    stopAndDismissPlayer,
    startKeepAliveAnchor,
    stopKeepAliveAnchor,
    startYouTubePlayback,
    stopYouTubePlayer,
    clearAudioStallRecoveryTimer,
    clearBackgroundResumeTimers,
    syncMediaSessionPosition,
  ]);

  // Pre-resolve upcoming queue stream URLs in memory (for synchronous gapless MediaSession nexttrack switching)
  // and dispatch to Service Worker FIFO cache for uninterruptible long-session playback
  const lastPrefetchSignatureRef = useRef<string>('');
  useEffect(() => {
    if (typeof window === 'undefined' || !activeTrack || isNavigatorOffline()) {
      return;
    }

    const upcomingCandidates: Array<{
      videoId: string;
      streamApiUrl?: string;
      audioProxyUrl?: string;
    }> = [];
    const seenIds = new Set<string>();

    if (activeEngine === 'audio' && activeAudioSrc && activeAudioSrc.startsWith('/')) {
      upcomingCandidates.push({
        videoId: activeTrack.videoId,
        audioProxyUrl: activeAudioSrc,
      });
      seenIds.add(activeTrack.videoId);
    }

    if (queue.length > 1 && currentTrackIndex >= 0) {
      const candidateOffsets = [1, 2, 3, -1];
      for (const offset of candidateOffsets) {
        let targetIdx = currentTrackIndex + offset;
        if (targetIdx >= queue.length) {
          if (repeatMode === 'all') {
            targetIdx = targetIdx % queue.length;
          } else {
            continue;
          }
        } else if (targetIdx < 0) {
          if (repeatMode === 'all') {
            targetIdx = queue.length - 1;
          } else {
            continue;
          }
        }
        const candidate = queue[targetIdx];
        if (
          !candidate ||
          !candidate.videoId ||
          !VALID_VIDEO_ID_RE.test(candidate.videoId) ||
          seenIds.has(candidate.videoId)
        ) {
          continue;
        }
        seenIds.add(candidate.videoId);
        const cached = getCachedResolvedStream(candidate.videoId);
        const resolved = cached
          ? resolveStreamAudioSelection(cached, preferredAudioQuality)
          : null;
        const params = new URLSearchParams({ id: candidate.videoId });
        if (candidate.title) params.set('title', candidate.title);
        if (candidate.artist && candidate.artist !== 'Unknown Artist') {
          params.set('artist', candidate.artist);
        }
        upcomingCandidates.push({
          videoId: candidate.videoId,
          streamApiUrl: `/api/stream?${params.toString()}`,
          audioProxyUrl: resolved?.audioSrc,
        });
      }
    }

    if (upcomingCandidates.length === 0) return;

    let cancelled = false;

    // 1. Eagerly pre-resolve upcoming /api/stream metadata into prefetchedStreamsMapRef so nexttrack can assign audio.src & call .play() synchronously
    const resolveTimer = window.setTimeout(() => {
      if (cancelled || isNavigatorOffline()) return;
      upcomingCandidates.forEach((candidate) => {
        if (!candidate.streamApiUrl) return;
        if (
          getCachedResolvedStream(candidate.videoId) ||
          prefetchedStreamsInFlightRef.current.has(candidate.videoId)
        ) {
          return;
        }
        prefetchedStreamsInFlightRef.current.add(candidate.videoId);
        void fetchStreamJsonWithRetry(candidate.streamApiUrl, undefined, 1)
          .then((streamRes) => {
            if (!streamRes) return;
            cacheResolvedStream(candidate.videoId, streamRes);
            const resolved = resolveStreamAudioSelection(
              streamRes,
              preferredAudioQualityRef.current
            );
            if (
              !cancelled &&
              resolved?.audioSrc &&
              typeof navigator !== 'undefined' &&
              'serviceWorker' in navigator
            ) {
              void navigator.serviceWorker
                .getRegistration('/')
                .then((reg) => {
                  const targetWorker = navigator.serviceWorker.controller || reg?.active;
                  targetWorker?.postMessage({
                    type: 'PREFETCH_AUDIO_TRACKS',
                    tracks: [{ videoId: candidate.videoId, audioProxyUrl: resolved.audioSrc }],
                    preferredQuality: preferredAudioQualityRef.current,
                  });
                })
                .catch(() => {
                  // Ignore if service worker is unavailable
                });
            }
          })
          .catch(() => {
            // Best-effort pre-resolution
          })
          .finally(() => {
            prefetchedStreamsInFlightRef.current.delete(candidate.videoId);
          });
      });
    }, 220);

    // 2. Dispatch full audio binary FIFO prefetch to Service Worker once active track is playing/buffering steadily
    let swTimer: number | null = null;
    if (
      typeof navigator !== 'undefined' &&
      'serviceWorker' in navigator &&
      (isPlaying || bufferingPhase === 'background' || bufferingPhase === 'complete')
    ) {
      const signature = `${preferredAudioQuality}|${upcomingCandidates
        .map((item) => item.audioProxyUrl || item.streamApiUrl || item.videoId)
        .join('|')}`;
      if (lastPrefetchSignatureRef.current !== signature) {
        swTimer = window.setTimeout(() => {
          if (cancelled || isNavigatorOffline()) return;
          lastPrefetchSignatureRef.current = signature;

          const dispatchPrefetch = async () => {
            try {
              const reg = await navigator.serviceWorker.getRegistration('/');
              const targetWorker = navigator.serviceWorker.controller || reg?.active;
              targetWorker?.postMessage({
                type: 'PREFETCH_AUDIO_TRACKS',
                tracks: upcomingCandidates,
                preferredQuality: preferredAudioQuality,
              });
            } catch {
              // Ignore if service worker is unavailable
            }
          };

          void dispatchPrefetch();
        }, 1000);
      }
    }

    return () => {
      cancelled = true;
      window.clearTimeout(resolveTimer);
      if (swTimer !== null) {
        window.clearTimeout(swTimer);
      }
    };
  }, [
    activeAudioSrc,
    activeEngine,
    activeTrack,
    bufferingPhase,
    cacheResolvedStream,
    currentTrackIndex,
    getCachedResolvedStream,
    isPlaying,
    preferredAudioQuality,
    queue,
    repeatMode,
  ]);

  // Browser Media Session API: sync metadata & artwork (multi-size + PWA fallback)
  useEffect(() => {
    if (typeof navigator === 'undefined' || !('mediaSession' in navigator)) return;
    const mediaSession = navigator.mediaSession;

    if (!activeTrack) {
      try {
        mediaSession.metadata = null;
        mediaSession.playbackState = 'none';
      } catch {
        // ignore unsupported mediaSession mutations
      }
      return;
    }

    ensurePlaybackAudioSession();

    if (typeof MediaMetadata !== 'undefined') {
      const artworkUrl = songDetails?.thumbnail || activeTrack.thumbnail;
      const artwork = buildMediaSessionArtwork(artworkUrl);
      try {
        mediaSession.metadata = new MediaMetadata({
          title: songDetails?.title || activeTrack.title,
          artist: activeTrack.artist,
          album: songDetails?.album?.name || activeTrack.album?.name || '',
          artwork,
        });
      } catch {
        // ignore MediaMetadata errors on partial implementations
      }
    }

    syncMediaSessionPosition(true);
  }, [activeTrack, songDetails, syncMediaSessionPosition]);

  // Browser Media Session API: sync playback state (keep 'playing' across buffering & sequential track transitions without glitching to 'paused')
  useEffect(() => {
    if (typeof navigator === 'undefined' || !('mediaSession' in navigator)) return;
    const isTransitioning =
      userWantsPlaybackRef.current &&
      !explicitPauseRef.current &&
      !playbackError &&
      (isBuffering ||
        streamLoading ||
        activeEngineRef.current === 'none' ||
        transitioningSessionIdRef.current === playbackSessionIdRef.current);
    try {
      navigator.mediaSession.playbackState = !activeTrack
        ? 'none'
        : isPlaying || isTransitioning
        ? 'playing'
        : 'paused';
    } catch {
      // ignore unsupported playbackState update
    }
    if (activeTrack) {
      syncMediaSessionPosition(true);
    }
  }, [
    activeTrack,
    isPlaying,
    isBuffering,
    streamLoading,
    playbackError,
    isMuted,
    volume,
    syncMediaSessionPosition,
  ]);

  // Browser Media Session API: sync position state continuously during playback
  useEffect(() => {
    if (!activeTrack || !Number.isFinite(duration) || duration <= 0) return;
    syncMediaSessionPosition(false);
  }, [activeTrack, currentTime, duration, isPlaying, syncMediaSessionPosition]);

  // Browser Media Session API: stably bind transport, seek, stop, and mute action handlers (no per-tick rebinding)
  const hasActiveTrack = Boolean(activeTrack);
  useEffect(() => {
    if (
      typeof navigator === 'undefined' ||
      !('mediaSession' in navigator) ||
      typeof navigator.mediaSession.setActionHandler !== 'function'
    ) {
      return;
    }

    const mediaSession = navigator.mediaSession;
    const safeBind = (
      action: string,
      handler: ((details: MediaSessionActionDetails) => void) | null
    ) => {
      try {
        mediaSession.setActionHandler(action as MediaSessionAction, handler);
      } catch {
        // Ignore actions unsupported by the current browser
      }
    };

    const actions = [
      'play',
      'pause',
      'previoustrack',
      'nexttrack',
      'seekbackward',
      'seekforward',
      'seekto',
      'stop',
      'mute',
      'unmute',
      'togglemute',
    ];

    if (!hasActiveTrack) {
      actions.forEach((action) => safeBind(action, null));
      return;
    }

    safeBind('play', () => {
      userWantsPlaybackRef.current = true;
      explicitPauseRef.current = false;
      backgroundResumeAttemptsRef.current = 0;
      ensurePlaybackAudioSession();
      try {
        mediaSession.playbackState = 'playing';
      } catch {
        // ignore
      }
      if (activeEngineRef.current === 'youtube') {
        mediaActionHandlersRef.current.startKeepAliveAnchor();
        try {
          setPlaybackError(null);
          ytPlayerRef.current?.playVideo();
        } catch {
          mediaActionHandlersRef.current.retryCurrentTrack();
        }
      } else if (activeEngineRef.current === 'audio' && audioRef.current?.src) {
        setPlaybackError(null);
        void audioRef.current.play().catch((err: unknown) => {
          const errName =
            err && typeof err === 'object' && 'name' in err
              ? String((err as { name?: unknown }).name)
              : '';
          if (errName === 'AbortError') return;
          userWantsPlaybackRef.current = false;
          setIsPlaying(false);
          try {
            mediaSession.playbackState = 'paused';
          } catch {
            // ignore
          }
        });
      } else {
        mediaActionHandlersRef.current.retryCurrentTrack();
      }
      mediaActionHandlersRef.current.syncMediaSessionPosition(true);
    });

    safeBind('pause', () => {
      userWantsPlaybackRef.current = false;
      explicitPauseRef.current = true;
      transitioningSessionIdRef.current = null;
      mediaActionHandlersRef.current.clearAudioStallRecoveryTimer();
      mediaActionHandlersRef.current.clearBackgroundResumeTimers();
      mediaActionHandlersRef.current.stopKeepAliveAnchor();
      if (activeEngineRef.current === 'youtube') {
        try {
          ytPlayerRef.current?.pauseVideo();
        } catch {
          // ignore
        }
      } else if (audioRef.current) {
        audioRef.current.pause();
      }
      setIsPlaying(false);
      try {
        mediaSession.playbackState = 'paused';
      } catch {
        // ignore
      }
      mediaActionHandlersRef.current.syncMediaSessionPosition(true);
    });

    safeBind('previoustrack', () => {
      userWantsPlaybackRef.current = true;
      explicitPauseRef.current = false;
      backgroundResumeAttemptsRef.current = 0;
      ensurePlaybackAudioSession();

      const audio = audioRef.current;
      const currentQueue = queueRef.current;
      const currentIdx = currentTrackIndexRef.current;
      const currentRepeat = repeatModeRef.current;
      const currentActive = activeTrackRef.current;

      // Case 1: Past 3 seconds — rewind current track synchronously (resetting currentTimeRef immediately so a quick 2nd press jumps to previous track)
      if (currentTimeRef.current > 3) {
        currentTimeRef.current = 0;
        updateMediaSessionExplicitly(currentActive, 'playing', {
          position: 0,
          duration: durationRef.current || currentActive?.durationSeconds,
        });
        if (activeEngineRef.current === 'audio' && audio?.src) {
          audio.currentTime = 0;
          setCurrentTime(0);
          setPlaybackError(null);
          void audio.play().catch(() => {
            // handled by audio lifecycle
          });
          mediaActionHandlersRef.current.syncMediaSessionPosition(true);
          return;
        }
        mediaActionHandlersRef.current.handleSeek(0);
        if (activeEngineRef.current === 'youtube') {
          try {
            ytPlayerRef.current?.playVideo();
          } catch {
            // ignore
          }
        }
        mediaActionHandlersRef.current.syncMediaSessionPosition(true);
        return;
      }

      // Case 2: Seamless sequential jump to previous track (synchronously advances refs, updates MediaSession, assigns audio.src + .play(), and warms neighbors)
      if (currentQueue.length > 0) {
        const prevIdx =
          currentIdx > 0
            ? currentIdx - 1
            : currentRepeat === 'all'
            ? currentQueue.length - 1
            : 0;
        const prevTrack = currentQueue[prevIdx];
        if (prevTrack) {
          mediaActionHandlersRef.current.transitionToTrackSequentially(
            prevTrack,
            currentQueue,
            prevIdx
          );
          return;
        }
      }

      updateMediaSessionExplicitly(currentActive, 'playing');
      mediaActionHandlersRef.current.startKeepAliveAnchor();
      mediaActionHandlersRef.current.playPreviousTrack();
    });

    safeBind('nexttrack', () => {
      userWantsPlaybackRef.current = true;
      explicitPauseRef.current = false;
      backgroundResumeAttemptsRef.current = 0;
      ensurePlaybackAudioSession();

      const audio = audioRef.current;
      const currentQueue = queueRef.current;
      const currentIdx = currentTrackIndexRef.current;
      const currentRepeat = repeatModeRef.current;
      const isShuffle = shuffleEnabledRef.current;
      const currentActive = activeTrackRef.current;

      // Case 1: Repeat-one on direct audio — explicitly update metadata & playbackState, rewind & play synchronously
      if (currentRepeat === 'one' && activeEngineRef.current === 'audio' && audio?.src) {
        currentTimeRef.current = 0;
        updateMediaSessionExplicitly(currentActive, 'playing', {
          position: 0,
          duration: durationRef.current || currentActive?.durationSeconds,
        });
        audio.currentTime = 0;
        setCurrentTime(0);
        setPlaybackError(null);
        void audio.play().catch(() => {
          // handled by audio lifecycle
        });
        mediaActionHandlersRef.current.syncMediaSessionPosition(true);
        return;
      }

      // Case 2: Seamless sequential jump to next track across multiple consecutive presses without losing session persistence
      if (currentRepeat !== 'one' && currentQueue.length > 0) {
        let nextIdx = currentIdx + 1;
        if (isShuffle && currentQueue.length > 1) {
          let randIdx = currentIdx;
          while (randIdx === currentIdx) {
            randIdx = Math.floor(Math.random() * currentQueue.length);
          }
          nextIdx = randIdx;
        } else if (nextIdx >= currentQueue.length) {
          if (currentRepeat === 'all') {
            nextIdx = 0;
          } else {
            nextIdx = -1;
          }
        }

        const nextTrack = nextIdx >= 0 ? currentQueue[nextIdx] : null;
        if (!nextTrack) {
          // End of queue with repeat off: keep current metadata intact and transition playbackState to paused without resetting session
          userWantsPlaybackRef.current = false;
          explicitPauseRef.current = true;
          transitioningSessionIdRef.current = null;
          mediaActionHandlersRef.current.clearAudioStallRecoveryTimer();
          mediaActionHandlersRef.current.stopKeepAliveAnchor();
          audio?.pause();
          setIsPlaying(false);
          updateMediaSessionExplicitly(currentActive, 'paused');
          mediaActionHandlersRef.current.syncMediaSessionPosition(true);
          return;
        }

        mediaActionHandlersRef.current.transitionToTrackSequentially(
          nextTrack,
          currentQueue,
          nextIdx
        );
        return;
      }

      // Repeat-one on YouTube or empty queue fallback
      updateMediaSessionExplicitly(currentActive, 'playing');
      mediaActionHandlersRef.current.startKeepAliveAnchor();
      mediaActionHandlersRef.current.playNextTrack();
    });

    safeBind('seekbackward', (details) => {
      const offset = typeof details?.seekOffset === 'number' ? details.seekOffset : 10;
      mediaActionHandlersRef.current.handleSeek(Math.max(0, currentTimeRef.current - offset));
    });

    safeBind('seekforward', (details) => {
      const offset = typeof details?.seekOffset === 'number' ? details.seekOffset : 10;
      const maxDur = durationRef.current > 0 ? durationRef.current : Infinity;
      mediaActionHandlersRef.current.handleSeek(Math.min(maxDur, currentTimeRef.current + offset));
    });

    safeBind('seekto', (details) => {
      if (typeof details?.seekTime === 'number' && Number.isFinite(details.seekTime)) {
        mediaActionHandlersRef.current.handleSeek(details.seekTime);
      }
    });

    safeBind('stop', () => {
      mediaActionHandlersRef.current.stopAndDismissPlayer();
    });

    safeBind('mute', () => {
      mediaActionHandlersRef.current.setIsMuted(true);
    });

    safeBind('unmute', () => {
      mediaActionHandlersRef.current.setIsMuted(false);
    });

    safeBind('togglemute', () => {
      mediaActionHandlersRef.current.setIsMuted((prev) => !prev);
    });

    return () => {
      actions.forEach((action) => safeBind(action, null));
    };
  }, [getCachedResolvedStream, hasActiveTrack]);

  // Background / Screen-Off Playback Stability: re-assert MediaSession & recover from OS lock-screen auto-pause
  useEffect(() => {
    if (typeof document === 'undefined' || typeof window === 'undefined') return;

    const resumeIfSuspended = () => {
      if (!userWantsPlaybackRef.current || explicitPauseRef.current) return;
      ensurePlaybackAudioSession();

      if (activeEngineRef.current === 'audio') {
        const audio = audioRef.current;
        if (
          audio &&
          audio.src &&
          audio.paused &&
          !audio.ended &&
          backgroundResumeAttemptsRef.current < MAX_BACKGROUND_RESUME_ATTEMPTS
        ) {
          backgroundResumeAttemptsRef.current += 1;
          void audio.play().catch(() => {
            // Do not force if OS intentionally claimed audio focus (e.g., phone call)
          });
        }
      } else if (activeEngineRef.current === 'youtube') {
        startKeepAliveAnchor();
        const player = ytPlayerRef.current;
        if (
          player &&
          ytReadyRef.current &&
          backgroundResumeAttemptsRef.current < MAX_BACKGROUND_RESUME_ATTEMPTS
        ) {
          try {
            const state = player.getPlayerState();
            if (state === 2) {
              backgroundResumeAttemptsRef.current += 1;
              player.playVideo();
            }
          } catch {
            // ignore transient YouTube player read error
          }
        }
      } else if (streamLoadingRef.current || isBufferingRef.current) {
        startKeepAliveAnchor();
      }
    };

    const handleVisibilityChange = () => {
      if (document.visibilityState === 'hidden') {
        if (!userWantsPlaybackRef.current) return;
        ensurePlaybackAudioSession();
        if ('mediaSession' in navigator) {
          try {
            navigator.mediaSession.playbackState = 'playing';
          } catch {
            // ignore
          }
        }
        syncMediaSessionPosition(true);
        if (
          activeEngineRef.current === 'youtube' ||
          streamLoadingRef.current ||
          isBufferingRef.current
        ) {
          startKeepAliveAnchor();
        }
        clearBackgroundResumeTimers();
        const t1 = window.setTimeout(resumeIfSuspended, 200);
        const t2 = window.setTimeout(resumeIfSuspended, 800);
        backgroundResumeTimersRef.current.push(t1, t2);
      } else {
        clearBackgroundResumeTimers();
        backgroundResumeAttemptsRef.current = 0;
        syncMediaSessionPosition(true);
        if (userWantsPlaybackRef.current && !explicitPauseRef.current) {
          resumeIfSuspended();
        }
      }
    };

    const handlePageRestore = () => {
      backgroundResumeAttemptsRef.current = 0;
      syncMediaSessionPosition(true);
      if (userWantsPlaybackRef.current && !explicitPauseRef.current) {
        resumeIfSuspended();
      }
    };

    document.addEventListener('visibilitychange', handleVisibilityChange);
    window.addEventListener('pageshow', handlePageRestore);
    window.addEventListener('focus', handlePageRestore);
    return () => {
      document.removeEventListener('visibilitychange', handleVisibilityChange);
      window.removeEventListener('pageshow', handlePageRestore);
      window.removeEventListener('focus', handlePageRestore);
      clearBackgroundResumeTimers();
    };
  }, [clearBackgroundResumeTimers, startKeepAliveAnchor, syncMediaSessionPosition]);

  const progressPercent =
    duration > 0 ? Math.min(100, Math.max(0, (currentTime / duration) * 100)) : 0;

  const value = useMemo<MusicPlayerContextValue>(
    () => ({
      queue,
      currentTrackIndex,
      activeTrack,
      songDetails,
      songLoading,
      chainData,
      chainLoading,
      streamData,
      selectedStreamIdx,
      selectStreamIndex,
      streamLoading,
      streamError,
      playbackError,
      clearPlaybackError,
      retryCurrentTrack,
      lyricsData,
      lyricsLoading,
      activeEngine,
      isPlaying,
      isBuffering,
      isPlayableReady,
      currentTime,
      duration,
      progressPercent,
      bufferedTime,
      bufferedPercent,
      bufferingPhase,
      volume,
      setVolume,
      isMuted,
      setIsMuted,
      shuffleEnabled,
      setShuffleEnabled,
      repeatMode,
      cycleRepeatMode,
      loadAndPlayTrack,
      handleSeek,
      togglePlayPause,
      playNextTrack,
      playPreviousTrack,
      playTrackNext,
      addTrackToQueue,
      stopAndDismissPlayer,
      setNowPlayingVisible: setIsNowPlayingVisible,
      setMusicPlayerScreenOpen,
      requestOpenMusicPlayer,
      peekPendingOpenMusicPlayer,
      consumePendingOpenMusicPlayer,
      requestOpenNowPlaying,
      peekPendingOpenNowPlaying,
      consumePendingOpenNowPlaying,
      searchSource,
      setSearchSource,
      selectedLanguages,
      setSelectedLanguages,
      preferredAudioQuality,
      setPreferredAudioQuality,
      prebufferTracksFirstChunk,
    }),
    [
      queue,
      currentTrackIndex,
      activeTrack,
      songDetails,
      songLoading,
      chainData,
      chainLoading,
      streamData,
      selectedStreamIdx,
      selectStreamIndex,
      streamLoading,
      streamError,
      playbackError,
      clearPlaybackError,
      retryCurrentTrack,
      lyricsData,
      lyricsLoading,
      activeEngine,
      isPlaying,
      isBuffering,
      isPlayableReady,
      currentTime,
      duration,
      progressPercent,
      bufferedTime,
      bufferedPercent,
      bufferingPhase,
      volume,
      setVolume,
      isMuted,
      setIsMuted,
      shuffleEnabled,
      repeatMode,
      cycleRepeatMode,
      loadAndPlayTrack,
      handleSeek,
      togglePlayPause,
      playNextTrack,
      playPreviousTrack,
      playTrackNext,
      addTrackToQueue,
      stopAndDismissPlayer,
      setMusicPlayerScreenOpen,
      requestOpenMusicPlayer,
      peekPendingOpenMusicPlayer,
      consumePendingOpenMusicPlayer,
      requestOpenNowPlaying,
      peekPendingOpenNowPlaying,
      consumePendingOpenNowPlaying,
      searchSource,
      setSearchSource,
      selectedLanguages,
      setSelectedLanguages,
      preferredAudioQuality,
      setPreferredAudioQuality,
      prebufferTracksFirstChunk,
    ]
  );

  const showMiniPlayerBar =
    Boolean(activeTrack) && !isNowPlayingVisible && (isMusicPlayerScreenOpen || isMiniPlayerExpanded);
  const showFloatingMusicIcon =
    !isMusicPlayerScreenOpen &&
    !isNowPlayingVisible &&
    !isMiniPlayerExpanded &&
    Boolean(activeTrack) &&
    isPlaying;
  const miniPlayerBottomClass = bottomNavVisible
    ? 'bottom-[calc(env(safe-area-inset-bottom,0px)+78px)]'
    : 'bottom-[calc(env(safe-area-inset-bottom,0px)+12px)]';
  const floatingIconBottomClass = bottomNavVisible
    ? 'bottom-[calc(env(safe-area-inset-bottom,0px)+78px)]'
    : 'bottom-[calc(env(safe-area-inset-bottom,0px)+20px)]';

  useEffect(() => {
    if (typeof document === 'undefined') return;
    if (showMiniPlayerBar) {
      document.documentElement.dataset.miniPlayerExpanded = 'true';
    } else {
      delete document.documentElement.dataset.miniPlayerExpanded;
    }
    return () => {
      delete document.documentElement.dataset.miniPlayerExpanded;
    };
  }, [showMiniPlayerBar]);

  return (
    <MusicPlayerContext.Provider value={value}>
      {children}

      {/* Visually Hidden Official YouTube Full-Track Player Mount (Persistent across screens) */}
      <div
        ref={ytMountRef}
        aria-hidden="true"
        className="fixed -left-[9999px] bottom-0 w-px h-px opacity-[0.001] pointer-events-none overflow-hidden"
      />

      {/* Silent Audio Session Anchor (Maintains MediaSession & OS audio focus during YouTube fallback and locked-screen track transitions) */}
      <audio
        ref={keepAliveAudioRef}
        loop
        playsInline
        preload="auto"
        aria-hidden="true"
        className="sr-only"
      />

      {/* Persistent HTMLAudio Element (Continuous playback across all app screens and locked screen) */}
      <audio
        ref={audioRef}
        preload="auto"
        playsInline
        onPlay={() => {
          if (activeEngineRef.current !== 'audio') return;
          explicitPauseRef.current = false;
          backgroundResumeAttemptsRef.current = 0;
          ensurePlaybackAudioSession();
          setIsPlaying(true);
          setIsBuffering(false);
          setPlaybackError(null);
          syncMediaSessionPosition(true);
        }}
        onPause={(e) => {
          if (activeEngineRef.current !== 'audio') return;
          const isActiveTrackTransition =
            (transitioningSessionIdRef.current === playbackSessionIdRef.current ||
              (synchronousAudioSwitchRef.current &&
                synchronousAudioSwitchRef.current.sessionId === playbackSessionIdRef.current)) &&
            userWantsPlaybackRef.current &&
            !explicitPauseRef.current;
          if (isActiveTrackTransition) {
            return;
          }
          const el = e.currentTarget;
          if (
            typeof document !== 'undefined' &&
            document.hidden &&
            userWantsPlaybackRef.current &&
            !explicitPauseRef.current &&
            !el.ended &&
            el.src &&
            backgroundResumeAttemptsRef.current < MAX_BACKGROUND_RESUME_ATTEMPTS
          ) {
            backgroundResumeAttemptsRef.current += 1;
            ensurePlaybackAudioSession();
            const timer = window.setTimeout(() => {
              if (
                activeEngineRef.current === 'audio' &&
                userWantsPlaybackRef.current &&
                !explicitPauseRef.current &&
                audioRef.current &&
                audioRef.current.paused &&
                !audioRef.current.ended
              ) {
                void audioRef.current.play().catch(() => {
                  setIsPlaying(false);
                });
              }
            }, 140);
            backgroundResumeTimersRef.current.push(timer);
            return;
          }
          setIsPlaying(false);
          syncMediaSessionPosition(true);
        }}
        onWaiting={() => {
          if (activeEngineRef.current !== 'audio') return;
          setIsBuffering(true);
          if (userWantsPlaybackRef.current) {
            startKeepAliveAnchor();
            scheduleAudioStallRecovery(playbackSessionIdRef.current);
          }
        }}
        onStalled={() => {
          if (activeEngineRef.current !== 'audio') return;
          if (isNavigatorOffline()) {
            transitioningSessionIdRef.current = null;
            clearAudioStallRecoveryTimer();
            setIsPlaying(false);
            setIsBuffering(false);
            stopKeepAliveAnchor();
            setPlaybackError({
              code: 'NETWORK',
              message: 'Internet connection lost. Reconnect and tap Retry.',
              recoverable: true,
            });
            return;
          }
          setIsBuffering(true);
          if (userWantsPlaybackRef.current) {
            startKeepAliveAnchor();
            scheduleAudioStallRecovery(playbackSessionIdRef.current);
          }
        }}
        onPlaying={(e) => {
          if (activeEngineRef.current !== 'audio') return;
          transitioningSessionIdRef.current = null;
          clearAudioStallRecoveryTimer();
          audioStallRecoveryAttemptsRef.current = 0;
          explicitPauseRef.current = false;
          backgroundResumeAttemptsRef.current = 0;
          setIsPlaying(true);
          setIsBuffering(false);
          setPlaybackError(null);
          updateMediaSessionExplicitly(activeTrackRef.current, 'playing');
          stopKeepAliveAnchor();
          syncMediaSessionPosition(true);
          syncNativeAudioBufferMetrics(e.currentTarget);
          void startBackgroundTrackBuffering(
            activeAudioSrc,
            playbackSessionIdRef.current,
            activeAudioOption
          );
        }}
        onProgress={(e) => {
          if (activeEngineRef.current !== 'audio') return;
          const { bufferedEnd, dur, effectivePct } = syncNativeAudioBufferMetrics(e.currentTarget);
          const phase1TargetSec = dur > 0 ? Math.min(4.5, dur) : 4.5;
          if (effectivePct >= 99.5) {
            setBufferingPhase('complete');
          } else if (bufferedEnd >= phase1TargetSec) {
            void startBackgroundTrackBuffering(
              activeAudioSrc,
              playbackSessionIdRef.current,
              activeAudioOption
            );
          }
        }}
        onLoadedData={(e) => {
          if (activeEngineRef.current !== 'audio') return;
          syncNativeAudioBufferMetrics(e.currentTarget);
        }}
        onCanPlay={(e) => {
          if (activeEngineRef.current !== 'audio') return;
          setIsBuffering(false);
          syncNativeAudioBufferMetrics(e.currentTarget);
          void startBackgroundTrackBuffering(
            activeAudioSrc,
            playbackSessionIdRef.current,
            activeAudioOption
          );
        }}
        onLoadedMetadata={(e) => {
          if (activeEngineRef.current !== 'audio') return;
          const el = e.currentTarget;
          if (Number.isFinite(el.duration) && el.duration > 0) {
            durationRef.current = el.duration;
            setDuration(el.duration);
          }
          if (resumeAudioTimeRef.current !== null) {
            const targetTime = resumeAudioTimeRef.current;
            resumeAudioTimeRef.current = null;
            if (Number.isFinite(targetTime) && targetTime > 0) {
              el.currentTime = Math.min(targetTime, el.duration || targetTime);
              currentTimeRef.current = el.currentTime;
              setCurrentTime(el.currentTime);
            }
          }
          syncNativeAudioBufferMetrics(el);
          syncMediaSessionPosition(true);
        }}
        onDurationChange={(e) => {
          if (activeEngineRef.current !== 'audio') return;
          const el = e.currentTarget;
          if (Number.isFinite(el.duration) && el.duration > 0) {
            durationRef.current = el.duration;
            setDuration(el.duration);
            syncNativeAudioBufferMetrics(el);
            syncMediaSessionPosition(true);
          }
        }}
        onSeeked={(e) => {
          if (activeEngineRef.current !== 'audio') return;
          currentTimeRef.current = e.currentTarget.currentTime;
          syncNativeAudioBufferMetrics(e.currentTarget);
          syncMediaSessionPosition(true);
        }}
        onTimeUpdate={(e) => {
          if (activeEngineRef.current !== 'audio') return;
          const el = e.currentTarget;
          setCurrentTime(el.currentTime);
          if (Number.isFinite(el.duration) && el.duration > 0 && duration === 0) {
            setDuration(el.duration);
          }
          syncNativeAudioBufferMetrics(el);
        }}
        onVolumeChange={(e) => {
          syncVolumeFromAudioElement(e.currentTarget);
        }}
        onEnded={() => {
          if (activeEngineRef.current !== 'audio') return;
          if (userWantsPlaybackRef.current) {
            startKeepAliveAnchor();
          }
          playNextTrack();
        }}
        onError={(e) => {
          if (activeEngineRef.current !== 'audio') return;
          const mediaErrorCode = e.currentTarget.error?.code;
          const sessionId = playbackSessionIdRef.current;

          // Ignore transient abort errors triggered while rapidly swapping audio.src across sequential skips
          if (
            mediaErrorCode === 1 &&
            (!activeAudioSrc ||
              transitioningSessionIdRef.current === sessionId ||
              synchronousAudioSwitchRef.current?.sessionId === sessionId)
          ) {
            return;
          }

          clearAudioStallRecoveryTimer();

          if (isNavigatorOffline()) {
            transitioningSessionIdRef.current = null;
            setIsPlaying(false);
            setIsBuffering(false);
            stopKeepAliveAnchor();
            setPlaybackError({
              code: 'NETWORK',
              message: 'You appear to be offline. Reconnect to the internet and tap Retry.',
              recoverable: true,
            });
            return;
          }

          // Automatically recover from transient network timeouts / expired signed stream URLs during long sessions
          if (
            (mediaErrorCode === 2 || mediaErrorCode === 4) &&
            userWantsPlaybackRef.current &&
            !explicitPauseRef.current &&
            audioStallRecoveryAttemptsRef.current < MAX_AUDIO_STALL_RECOVERIES
          ) {
            void recoverStalledAudioSession(sessionId, mediaErrorCode === 4).then((recovered) => {
              if (recovered || sessionId !== playbackSessionIdRef.current) return;
              if (streamData && selectedStreamIdx + 1 < streamData.streams.length) {
                setSelectedStreamIdx((idx) => idx + 1);
              } else if (!ytFallbackAttemptedRef.current && activeTrackRef.current?.videoId) {
                void startYouTubePlayback(activeTrackRef.current.videoId, sessionId);
              } else {
                transitioningSessionIdRef.current = null;
                userWantsPlaybackRef.current = false;
                stopKeepAliveAnchor();
                setIsPlaying(false);
                setIsBuffering(false);
                setPlaybackError(mapMediaErrorCode(mediaErrorCode));
              }
            });
            return;
          }

          transitioningSessionIdRef.current = null;
          setIsPlaying(false);
          setIsBuffering(false);

          if (streamData && selectedStreamIdx + 1 < streamData.streams.length) {
            if (userWantsPlaybackRef.current) {
              startKeepAliveAnchor();
            }
            setSelectedStreamIdx((idx) => idx + 1);
          } else if (!ytFallbackAttemptedRef.current && activeTrack?.videoId) {
            void startYouTubePlayback(activeTrack.videoId, sessionId);
          } else if (activeAudioSrc) {
            userWantsPlaybackRef.current = false;
            stopKeepAliveAnchor();
            setPlaybackError(mapMediaErrorCode(mediaErrorCode));
          }
        }}
      />

      {/* Persistent Global Bottom Mini-Player Bar (Expands smoothly from underneath inside Music Player or on floating music icon tap) */}
      <AnimatePresence>
        {showMiniPlayerBar && activeTrack && (
          <motion.div
            key="global-mini-player"
            role="region"
            aria-label="Persistent music mini-player"
            initial={{ opacity: 0, y: 24, scale: 0.92 }}
            animate={{ opacity: 1, y: 0, scale: 1 }}
            exit={{ opacity: 0, y: 20, scale: 0.92 }}
            transition={{ duration: 0.24, ease: [0.22, 1, 0.36, 1] }}
            style={{ transformOrigin: 'bottom right' }}
            className={`fixed ${miniPlayerBottomClass} left-3 right-3 sm:left-6 sm:right-6 z-[91] pointer-events-none`}
          >
            <div
              onClick={requestOpenNowPlaying}
              className="max-w-3xl mx-auto pointer-events-auto rounded-2xl bg-white/95 dark:bg-slate-900/95 backdrop-blur-xl border border-slate-200/90 dark:border-slate-700/80 shadow-2xl overflow-hidden cursor-pointer transition-transform active:scale-[0.995]"
            >
            <div className="relative h-1.5 w-full bg-slate-200 dark:bg-slate-800 overflow-hidden">
              <div
                aria-hidden="true"
                className="absolute inset-y-0 left-0 bg-indigo-300/80 dark:bg-indigo-400/35 transition-all duration-200"
                style={{ width: `${Math.min(100, Math.max(progressPercent, bufferedPercent))}%` }}
              />
              <div
                className={`relative h-full transition-all duration-150 ${
                  playbackError ? 'bg-rose-500' : 'bg-indigo-600'
                }`}
                style={{ width: `${progressPercent}%` }}
              />
            </div>

            <div className="px-3 py-2 flex items-center gap-2.5 sm:gap-3">
              <button
                type="button"
                onClick={(e) => {
                  e.stopPropagation();
                  requestOpenNowPlaying();
                }}
                aria-label={`Open full-screen player for ${songDetails?.title || activeTrack.title}`}
                className="flex items-center gap-3 min-w-0 flex-1 text-left cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-indigo-500 rounded-xl"
              >
                <MiniPlayerArtwork
                  src={songDetails?.thumbnail || activeTrack.thumbnail}
                  alt={activeTrack.title}
                />
                <div className="min-w-0 flex-1">
                  <p className="text-sm font-bold text-slate-900 dark:text-slate-100 truncate">
                    {songDetails?.title || activeTrack.title}
                  </p>
                  {playbackError ? (
                    <p
                      role="status"
                      className="text-xs font-medium text-rose-600 dark:text-rose-400 truncate flex items-center gap-1"
                    >
                      <AlertCircle className="w-3.5 h-3.5 shrink-0" />
                      <span className="truncate">{playbackError.message}</span>
                    </p>
                  ) : (
                    <p className="text-xs text-slate-500 dark:text-slate-400 truncate">
                      {activeTrack.artist}
                    </p>
                  )}
                </div>
              </button>

              <div className="flex items-center gap-1 shrink-0">
                <button
                  type="button"
                  onClick={(e) => {
                    e.stopPropagation();
                    playPreviousTrack();
                  }}
                  aria-label="Previous track"
                  className="hidden sm:flex min-w-[38px] min-h-[38px] rounded-xl text-slate-700 dark:text-slate-200 hover:bg-slate-100 dark:hover:bg-slate-800 items-center justify-center transition-colors cursor-pointer"
                >
                  <SkipBack className="w-4 h-4 fill-current" />
                </button>

                {playbackError &&
                playbackError.recoverable &&
                playbackError.code !== 'AUTOPLAY_BLOCKED' ? (
                  <button
                    type="button"
                    onClick={(e) => {
                      e.stopPropagation();
                      retryCurrentTrack();
                    }}
                    aria-label="Retry playback"
                    title="Retry playback"
                    className="min-w-[40px] min-h-[40px] px-2.5 rounded-xl bg-rose-600 hover:bg-rose-700 text-white text-xs font-semibold flex items-center justify-center gap-1.5 transition-colors cursor-pointer"
                  >
                    <RotateCcw className="w-3.5 h-3.5" />
                    <span className="hidden xs:inline">Retry</span>
                  </button>
                ) : (
                  <button
                    type="button"
                    onClick={(e) => {
                      e.stopPropagation();
                      togglePlayPause();
                    }}
                    disabled={streamLoading || !isPlayableReady}
                    aria-label={isPlaying ? 'Pause' : 'Play'}
                    className="min-w-[40px] min-h-[40px] rounded-xl bg-indigo-600 hover:bg-indigo-700 disabled:opacity-60 text-white flex items-center justify-center transition-colors cursor-pointer"
                  >
                    {streamLoading || isBuffering ? (
                      <Loader2 className="w-4 h-4 animate-spin" />
                    ) : isPlaying ? (
                      <Pause className="w-4 h-4 fill-current" />
                    ) : (
                      <Play className="w-4 h-4 fill-current ml-0.5" />
                    )}
                  </button>
                )}

                <button
                  type="button"
                  onClick={(e) => {
                    e.stopPropagation();
                    playNextTrack();
                  }}
                  aria-label="Next track"
                  className="min-w-[40px] min-h-[40px] rounded-xl text-slate-700 dark:text-slate-200 hover:bg-slate-100 dark:hover:bg-slate-800 flex items-center justify-center transition-colors cursor-pointer"
                >
                  <SkipForward className="w-4 h-4 fill-current" />
                </button>
                <button
                  type="button"
                  onClick={(e) => {
                    e.stopPropagation();
                    if (!isMusicPlayerScreenOpen) {
                      setIsMiniPlayerExpanded(false);
                      return;
                    }
                    stopAndDismissPlayer();
                  }}
                  aria-label={
                    !isMusicPlayerScreenOpen
                      ? 'Collapse mini-player'
                      : 'Stop and close mini-player'
                  }
                  title={!isMusicPlayerScreenOpen ? 'Collapse player' : 'Stop playback'}
                  className="min-w-[36px] min-h-[36px] rounded-xl text-slate-400 hover:text-slate-700 dark:hover:text-slate-200 hover:bg-slate-100 dark:hover:bg-slate-800 flex items-center justify-center transition-colors cursor-pointer"
                >
                  <X className="w-4 h-4" />
                </button>
              </div>
            </div>

            {/* Synchronized Volume Slider (Real-time sync with Now Playing view) */}
            <div
              onClick={(e) => e.stopPropagation()}
              onPointerDown={(e) => e.stopPropagation()}
              className="px-3 pb-2 pt-1 border-t border-slate-200/60 dark:border-slate-800/70 flex items-center gap-2"
            >
              <button
                type="button"
                onClick={(e) => {
                  e.stopPropagation();
                  setIsMuted((m) => !m);
                }}
                aria-label={isMuted || volume === 0 ? 'Unmute' : 'Mute'}
                aria-pressed={isMuted || volume === 0}
                className="min-w-[28px] min-h-[28px] rounded-lg flex items-center justify-center text-slate-600 dark:text-slate-300 hover:bg-slate-100 dark:hover:bg-slate-800 cursor-pointer shrink-0 transition-colors"
              >
                {isMuted || volume === 0 ? (
                  <VolumeX className="w-3.5 h-3.5" />
                ) : (
                  <Volume2 className="w-3.5 h-3.5" />
                )}
              </button>
              <input
                type="range"
                min={0}
                max={1}
                step={0.01}
                value={isMuted ? 0 : volume}
                onChange={(e) => {
                  e.stopPropagation();
                  setVolume(Number(e.target.value));
                }}
                aria-label="Mini-player volume"
                aria-valuetext={
                  isMuted || volume === 0
                    ? 'Muted'
                    : `${Math.round(volume * 100)}%`
                }
                className="w-full h-1.5 rounded-lg appearance-none bg-slate-200 dark:bg-slate-700 accent-indigo-600 cursor-pointer"
              />
              <span className="w-8 text-right text-[11px] font-semibold text-slate-500 dark:text-slate-400 tabular-nums shrink-0">
                {Math.round((isMuted ? 0 : volume) * 100)}%
              </span>
            </div>
            </div>
          </motion.div>
        )}
      </AnimatePresence>

      {/* Floating Music Icon (visible only while music is actively playing outside the Music Player screen) */}
      <AnimatePresence>
        {showFloatingMusicIcon && (
          <motion.div
            key="floating-music-icon"
            initial={{ opacity: 0, scale: 0.72, y: 12 }}
            animate={{ opacity: 1, scale: 1, y: 0 }}
            exit={{ opacity: 0, scale: 0.72, y: 12 }}
            transition={{ duration: 0.2, ease: [0.22, 1, 0.36, 1] }}
            className={`fixed inset-x-0 ${floatingIconBottomClass} z-[92] pointer-events-none flex justify-center px-2 sm:px-4`}
          >
            <div className="w-full max-w-[540px] sm:max-w-[580px] px-1.5 sm:px-2.5 grid grid-cols-5">
              <div className="col-start-5 flex justify-center">
                <button
                  type="button"
                  onClick={handleFloatingMusicIconClick}
                  aria-expanded={showMiniPlayerBar}
                  aria-label="Expand music player"
                  title="Expand music player"
                  className="pointer-events-auto w-12 h-12 sm:w-[52px] sm:h-[52px] min-w-[44px] min-h-[44px] rounded-full flex items-center justify-center transition-all duration-200 active:scale-95 cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-indigo-500 focus-visible:ring-offset-2 bg-indigo-600 hover:bg-indigo-700 text-white border border-indigo-400/50 shadow-lg shadow-indigo-600/30"
                >
                  <Music className="w-5 h-5" aria-hidden="true" />
                </button>
              </div>
            </div>
          </motion.div>
        )}
      </AnimatePresence>
    </MusicPlayerContext.Provider>
  );
}
