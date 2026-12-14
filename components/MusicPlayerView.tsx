'use client';

import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { createPortal } from 'react-dom';
import { AnimatePresence, motion } from 'motion/react';
import {
  AlertCircle,
  ArrowLeft,
  ChevronRight,
  Disc,
  Disc3,
  FileText,
  Headphones,
  ListMusic,
  ListPlus,
  Loader2,
  MoreVertical,
  Music,
  Pause,
  Play,
  RefreshCw,
  Repeat,
  Repeat1,
  Search,
  Shuffle,
  SkipBack,
  SkipForward,
  Sparkles,
  User,
  Volume2,
  VolumeX,
  X,
} from 'lucide-react';
import {
  MUSIC_LANGUAGE_OPTIONS,
  type MusicAlbumDetails,
  type MusicAlbumTrack,
  type MusicArtistDetails,
  type MusicArtistRef,
  type MusicDiscoverResponse,
  type MusicDiscoverSpotlight,
  type MusicHomeShelf,
  type MusicPlaylistDetails,
  type MusicRecommendationsResponse,
  type MusicSearchItem,
  type MusicSearchResponse,
  type MusicSearchSource,
  type MusicSuggestionsResponse,
  type MusicTrackMetadataResponse,
} from '@/lib/musicTypes';
import type { AppMode } from '@/lib/appMode';
import { showNotification } from '@/lib/notifications';
import { useMusicPlayer, type QueueTrack } from './MusicPlayerProvider';
import MusicMetadataCards, { MetadataCardsSkeleton } from './MusicMetadataCards';

interface MusicPlayerViewProps {
  onBack: () => void;
  isActive?: boolean;
  appMode?: AppMode;
  currentUser?: any;
  onOpenSettings?: () => void;
  refreshSignal?: number;
}

type BrowseScreen =
  | { kind: 'search' }
  | { kind: 'now-playing' }
  | { kind: 'album'; browseId: string; titleHint?: string }
  | { kind: 'artist'; browseId: string; nameHint?: string }
  | { kind: 'playlist'; playlistId: string; titleHint?: string };

type NowPlayingTab = 'lyrics' | 'chain' | 'queue';

interface RecommendationBatch {
  page: number;
  label: string;
  items: MusicSearchItem[];
}

const YTMUSIC_FILTERS: Array<{ id: string; label: string }> = [
  { id: '', label: 'All' },
  { id: 'songs', label: 'Songs' },
  { id: 'videos', label: 'Videos' },
  { id: 'albums', label: 'Albums' },
  { id: 'artists', label: 'Artists' },
  { id: 'playlists', label: 'Playlists' },
];

const YOUTUBE_FILTERS: Array<{ id: string; label: string }> = [
  { id: '', label: 'All' },
  { id: 'videos', label: 'Videos' },
  { id: 'channels', label: 'Channels' },
  { id: 'playlists', label: 'Playlists' },
];

const HOME_MOOD_CHIPS: Array<{ id: string; label: string }> = [
  { id: 'all', label: 'All' },
  { id: 'podcasts', label: 'Podcasts' },
  { id: 'feel-good', label: 'Feel good' },
  { id: 'work-out', label: 'Work out' },
  { id: 'relax', label: 'Relax' },
  { id: 'focus', label: 'Focus' },
  { id: 'party', label: 'Party' },
  { id: 'commute', label: 'Commute' },
  { id: 'romance', label: 'Romance' },
];

interface ClientCacheEntry<T> {
  value: T;
  expiresAt: number;
}

const CLIENT_SEARCH_CACHE_TTL_MS = 3 * 60_000;
const CLIENT_SEARCH_CACHE_MAX = 80;
const CLIENT_SUGGESTION_CACHE_TTL_MS = 5 * 60_000;
const CLIENT_SUGGESTION_CACHE_MAX = 100;
const SUGGESTION_DEBOUNCE_MS = 280;
const LIVE_SEARCH_DEBOUNCE_MS = 420;

function readClientCache<T>(map: Map<string, ClientCacheEntry<T>>, key: string): T | null {
  const entry = map.get(key);
  if (!entry) return null;
  if (Date.now() > entry.expiresAt) {
    map.delete(key);
    return null;
  }
  map.delete(key);
  map.set(key, entry);
  return entry.value;
}

function writeClientCache<T>(
  map: Map<string, ClientCacheEntry<T>>,
  key: string,
  value: T,
  ttlMs: number,
  maxEntries: number
): void {
  if (map.has(key)) {
    map.delete(key);
  }
  map.set(key, { value, expiresAt: Date.now() + ttlMs });
  while (map.size > maxEntries) {
    const oldestKey = map.keys().next().value;
    if (oldestKey === undefined) break;
    map.delete(oldestKey);
  }
}

function formatTime(seconds: number): string {
  if (!Number.isFinite(seconds) || seconds < 0) return '0:00';
  const total = Math.floor(seconds);
  const hrs = Math.floor(total / 3600);
  const mins = Math.floor((total % 3600) / 60);
  const secs = total % 60;
  if (hrs > 0) {
    return `${hrs}:${String(mins).padStart(2, '0')}:${String(secs).padStart(2, '0')}`;
  }
  return `${mins}:${String(secs).padStart(2, '0')}`;
}

function formatBitrate(bps: number): string {
  if (!bps || !Number.isFinite(bps)) return 'Standard';
  return `${Math.round(bps / 1000)} kbps`;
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

function albumTrackToQueueTrack(
  track: MusicAlbumTrack,
  fallbackThumbnail: string,
  albumRef?: { name: string; browseId?: string }
): QueueTrack {
  return {
    videoId: track.videoId,
    title: track.title,
    artist: getArtistDisplay(track.artists, 'Unknown Artist'),
    artists: track.artists,
    album: albumRef,
    thumbnail: track.thumbnail || fallbackThumbnail,
    duration: track.duration,
    durationSeconds: track.durationSeconds,
  };
}

function ArtworkImage({
  src,
  alt,
  shape = 'rounded',
  sizeClass = 'w-12 h-12',
  iconSizeClass = 'w-5 h-5',
}: {
  src?: string;
  alt: string;
  shape?: 'rounded' | 'circle' | 'lg';
  sizeClass?: string;
  iconSizeClass?: string;
}) {
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    setFailed(false);
  }, [src]);

  const radiusClass =
    shape === 'circle'
      ? 'rounded-full'
      : shape === 'lg'
      ? 'rounded-2xl'
      : 'rounded-xl';

  if (!src || failed) {
    return (
      <div
        className={`${sizeClass} ${radiusClass} shrink-0 bg-gradient-to-br from-indigo-500/20 via-violet-500/15 to-fuchsia-500/20 dark:from-indigo-500/25 dark:via-violet-500/20 dark:to-fuchsia-500/25 border border-slate-200/80 dark:border-slate-700/70 flex items-center justify-center text-indigo-600 dark:text-indigo-300`}
        aria-hidden="true"
      >
        {shape === 'circle' ? (
          <User className={iconSizeClass} />
        ) : (
          <Music className={iconSizeClass} />
        )}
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
      className={`${sizeClass} ${radiusClass} shrink-0 object-cover bg-slate-200 dark:bg-slate-800 border border-slate-200/70 dark:border-slate-700/60`}
    />
  );
}

function CategoryTrackListSkeleton({
  rows = 6,
  showAction = true,
  compactHeader = false,
}: {
  rows?: number;
  showAction?: boolean;
  compactHeader?: boolean;
}) {
  return (
    <div aria-busy="true" aria-label="Loading tracks" className="space-y-3">
      <div className="flex items-center justify-between gap-2 px-0.5">
        <div
          className={`${
            compactHeader ? 'h-4 w-36' : 'h-6 w-40'
          } rounded-lg bg-slate-200/80 dark:bg-slate-800/80 animate-pulse`}
        />
        {showAction && !compactHeader && (
          <div className="flex items-center gap-1.5">
            <div className="w-9 h-9 rounded-full bg-slate-200/70 dark:bg-slate-800/70 animate-pulse" />
            <div className="h-9 w-24 rounded-full bg-slate-200/80 dark:bg-slate-800/80 animate-pulse" />
          </div>
        )}
      </div>
      <div
        data-glass="surface"
        className="bg-white/70 dark:bg-slate-900/75 rounded-2xl border border-white/80 dark:border-slate-700/70 divide-y divide-slate-200/60 dark:divide-slate-800/80 overflow-hidden"
      >
        {Array.from({ length: rows }).map((_, idx) => (
          <div
            key={idx}
            className="flex items-center gap-3 px-3.5 py-2.5 sm:px-4 animate-pulse"
          >
            <div className="w-12 h-12 rounded-xl bg-slate-200/85 dark:bg-slate-800/85 shrink-0" />
            <div className="min-w-0 flex-1 space-y-2">
              <div className="h-4 w-3/5 rounded-md bg-slate-200/85 dark:bg-slate-800/85" />
              <div className="h-3 w-2/5 rounded-md bg-slate-200/65 dark:bg-slate-800/65" />
            </div>
            <div className="w-9 h-9 rounded-xl bg-slate-200/65 dark:bg-slate-800/65 shrink-0" />
          </div>
        ))}
      </div>
    </div>
  );
}

function CategoryShelfSkeleton({
  cards = 5,
  showAction = true,
  titleWidthClass = 'w-36',
}: {
  cards?: number;
  showAction?: boolean;
  titleWidthClass?: string;
}) {
  return (
    <div aria-busy="true" aria-label="Loading category" className="space-y-3">
      <div className="flex items-center justify-between gap-2 px-0.5">
        <div
          className={`h-6 ${titleWidthClass} rounded-lg bg-slate-200/80 dark:bg-slate-800/80 animate-pulse`}
        />
        {showAction && (
          <div className="h-8 w-20 rounded-full bg-slate-200/75 dark:bg-slate-800/75 animate-pulse" />
        )}
      </div>
      <div className="flex gap-3.5 overflow-hidden pb-2">
        {Array.from({ length: cards }).map((_, idx) => (
          <div
            key={idx}
            className="w-[144px] sm:w-[164px] shrink-0 space-y-2 animate-pulse"
          >
            <div className="w-full aspect-square rounded-2xl bg-slate-200/85 dark:bg-slate-800/85 border border-slate-200/60 dark:border-slate-700/60" />
            <div className="h-4 w-4/5 rounded-md bg-slate-200/85 dark:bg-slate-800/85" />
            <div className="h-3 w-3/5 rounded-md bg-slate-200/65 dark:bg-slate-800/65" />
          </div>
        ))}
      </div>
    </div>
  );
}

function CategoryGridSkeleton({
  cards = 4,
  shape = 'square',
}: {
  cards?: number;
  shape?: 'square' | 'circle';
}) {
  return (
    <div aria-busy="true" aria-label="Loading section" className="space-y-2.5">
      <div className="h-5 w-32 rounded-lg bg-slate-200/80 dark:bg-slate-800/80 animate-pulse mx-1" />
      <div
        className={
          shape === 'circle'
            ? 'grid grid-cols-2 sm:grid-cols-4 gap-3'
            : 'grid grid-cols-2 sm:grid-cols-3 md:grid-cols-4 gap-3'
        }
      >
        {Array.from({ length: cards }).map((_, idx) => (
          <div
            key={idx}
            className={`p-3 rounded-2xl bg-white/75 dark:bg-slate-900/80 border border-white/80 dark:border-slate-700/70 animate-pulse ${
              shape === 'circle' ? 'flex flex-col items-center gap-2' : 'space-y-2.5'
            }`}
          >
            <div
              className={
                shape === 'circle'
                  ? 'w-16 h-16 rounded-full bg-slate-200/85 dark:bg-slate-800/85'
                  : 'w-full aspect-square rounded-xl bg-slate-200/85 dark:bg-slate-800/85'
              }
            />
            <div
              className={
                shape === 'circle'
                  ? 'h-3.5 w-20 rounded-md bg-slate-200/85 dark:bg-slate-800/85'
                  : 'space-y-1.5'
              }
            >
              {shape !== 'circle' && (
                <>
                  <div className="h-4 w-4/5 rounded-md bg-slate-200/85 dark:bg-slate-800/85" />
                  <div className="h-3 w-1/2 rounded-md bg-slate-200/65 dark:bg-slate-800/65" />
                </>
              )}
            </div>
          </div>
        ))}
      </div>
    </div>
  );
}

function SpotlightCardSkeleton() {
  return (
    <div
      aria-busy="true"
      aria-label="Loading featured spotlight"
      className="rounded-3xl bg-slate-900/90 dark:bg-slate-900 border border-slate-800 p-5 sm:p-6 flex flex-col justify-between gap-5 animate-pulse min-h-[220px]"
    >
      <div className="space-y-4">
        <div className="h-3.5 w-32 rounded bg-slate-700/80" />
        <div className="flex items-center gap-4">
          <div className="w-24 h-24 sm:w-28 sm:h-28 rounded-2xl bg-slate-800 shrink-0" />
          <div className="min-w-0 flex-1 space-y-2.5">
            <div className="h-5 w-4/5 rounded bg-slate-700/90" />
            <div className="h-4 w-3/5 rounded bg-slate-800" />
            <div className="h-3.5 w-2/3 rounded bg-slate-800/80" />
          </div>
        </div>
        <div className="h-3.5 w-11/12 rounded bg-slate-800/80" />
      </div>
      <div className="flex items-center gap-2.5">
        <div className="h-11 w-36 rounded-xl bg-slate-700/90" />
        <div className="h-11 w-28 rounded-xl bg-slate-800" />
      </div>
    </div>
  );
}

function ArtistStripSkeleton({ count = 6 }: { count?: number }) {
  return (
    <div aria-busy="true" aria-label="Loading artists" className="space-y-3">
      <div className="h-6 w-40 rounded-lg bg-slate-200/80 dark:bg-slate-800/80 animate-pulse mx-0.5" />
      <div className="flex gap-4 overflow-hidden pb-1">
        {Array.from({ length: count }).map((_, idx) => (
          <div
            key={idx}
            className="w-[108px] sm:w-[120px] shrink-0 flex flex-col items-center gap-2 animate-pulse"
          >
            <div className="w-24 h-24 sm:w-28 sm:h-28 rounded-full bg-slate-200/85 dark:bg-slate-800/85" />
            <div className="h-3.5 w-20 rounded bg-slate-200/85 dark:bg-slate-800/85" />
            <div className="h-3 w-14 rounded bg-slate-200/65 dark:bg-slate-800/65" />
          </div>
        ))}
      </div>
    </div>
  );
}

function ProgressiveCategorySection({
  eager = false,
  resetKey,
  skeleton,
  rootMargin = '220px 0px',
  children,
}: {
  eager?: boolean;
  resetKey?: string;
  skeleton: React.ReactNode;
  rootMargin?: string;
  children: React.ReactNode;
}) {
  const containerRef = useRef<HTMLDivElement | null>(null);
  const [revealed, setRevealed] = useState<boolean>(() => Boolean(eager));

  useEffect(() => {
    setRevealed(Boolean(eager));
  }, [eager, resetKey]);

  useEffect(() => {
    if (eager || revealed) return;
    const node = containerRef.current;
    if (!node) return;

    if (typeof window === 'undefined' || typeof IntersectionObserver === 'undefined') {
      setRevealed(true);
      return;
    }

    const observer = new IntersectionObserver(
      (entries) => {
        if (entries.some((entry) => entry.isIntersecting)) {
          setRevealed(true);
          observer.disconnect();
        }
      },
      { rootMargin, threshold: 0.01 }
    );

    observer.observe(node);
    return () => observer.disconnect();
  }, [eager, revealed, rootMargin]);

  if (eager || revealed) {
    return <>{children}</>;
  }

  return <div ref={containerRef}>{skeleton}</div>;
}

export default function MusicPlayerView({
  onBack,
  isActive = true,
  appMode = 'full',
  currentUser,
  onOpenSettings,
  refreshSignal = 0,
}: MusicPlayerViewProps) {
  const {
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
    playbackError,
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
    loadAndPlayTrack: startTrackPlayback,
    handleSeek,
    togglePlayPause,
    playNextTrack,
    playPreviousTrack,
    playTrackNext,
    addTrackToQueue,
    setNowPlayingVisible,
    setMusicPlayerScreenOpen,
    peekPendingOpenNowPlaying,
    consumePendingOpenMusicPlayer,
    consumePendingOpenNowPlaying,
    searchSource,
    selectedLanguages,
    prebufferTracksFirstChunk,
  } = useMusicPlayer();

  const musicContentRef = useRef<HTMLDivElement | null>(null);

  const selectedLanguageKey = useMemo(() => selectedLanguages.join(','), [selectedLanguages]);
  const selectedLanguageLabels = useMemo(
    () =>
      selectedLanguages.map(
        (id) => MUSIC_LANGUAGE_OPTIONS.find((opt) => opt.id === id)?.label || id
      ),
    [selectedLanguages]
  );

  const [navStack, setNavStack] = useState<BrowseScreen[]>(() => {
    if (peekPendingOpenNowPlaying() && activeTrack) {
      return [{ kind: 'search' }, { kind: 'now-playing' }];
    }
    return [{ kind: 'search' }];
  });
  const currentScreen = navStack[navStack.length - 1];
  const isNowPlayingScreen = Boolean(currentScreen.kind === 'now-playing' && activeTrack);

  const [searchFilter, setSearchFilter] = useState<string>('');
  const [searchQuery, setSearchQuery] = useState<string>('');
  const [submittedQuery, setSubmittedQuery] = useState<string>('');
  const [searchResults, setSearchResults] = useState<MusicSearchItem[]>([]);
  const [searchLoading, setSearchLoading] = useState<boolean>(false);
  const [searchError, setSearchError] = useState<string | null>(null);
  const [isHeaderSearchOpen, setIsHeaderSearchOpen] = useState<boolean>(false);

  const [suggestions, setSuggestions] = useState<string[]>([]);
  const [showSuggestions, setShowSuggestions] = useState<boolean>(false);
  const [activeSuggestionIdx, setActiveSuggestionIdx] = useState<number>(-1);
  const searchInputRef = useRef<HTMLInputElement | null>(null);
  const suggestionsContainerRef = useRef<HTMLDivElement | null>(null);
  const prevSearchSourceRef = useRef<MusicSearchSource>(searchSource);

  // Home Discovery, Mood Filter & Paginated Recommendations state
  const [selectedMood, setSelectedMood] = useState<string>('all');
  const [discoverSpotlight, setDiscoverSpotlight] = useState<MusicDiscoverSpotlight | null>(null);
  const [featuredArtists, setFeaturedArtists] = useState<MusicSearchItem[]>([]);
  const [songMixes, setSongMixes] = useState<MusicSearchItem[]>([]);
  const [homeSections, setHomeSections] = useState<MusicHomeShelf[]>([]);
  const [recBatches, setRecBatches] = useState<RecommendationBatch[]>([]);
  const [recNextPage, setRecNextPage] = useState<number | null>(0);
  const [recHasMore, setRecHasMore] = useState<boolean>(true);
  const [recLoadingInitial, setRecLoadingInitial] = useState<boolean>(true);
  const [recLoadingMore, setRecLoadingMore] = useState<boolean>(false);
  const [isPullRefreshingFeed, setIsPullRefreshingFeed] = useState<boolean>(false);
  const [recError, setRecError] = useState<string | null>(null);
  const [openTrackMenuId, setOpenTrackMenuId] = useState<string | null>(null);
  const [queueActionFeedback, setQueueActionFeedback] = useState<string | null>(null);
  const queueFeedbackTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const homeFeedCacheRef = useRef<Map<string, ClientCacheEntry<MusicDiscoverResponse>>>(
    new Map()
  );
  const recAbortRef = useRef<AbortController | null>(null);
  const recInFlightRef = useRef<boolean>(false);
  const pullRefreshInFlightRef = useRef<boolean>(false);
  const pullRefreshPageRef = useRef<number>(1);
  const lastHandledRefreshSignalRef = useRef<number>(refreshSignal);
  const seenRecIdsRef = useRef<Set<string>>(new Set());
  const activeTrackIdRef = useRef<string>('');

  // Hydrated Track & Artist Metadata Info Cards state
  const [hydratedMetadata, setHydratedMetadata] = useState<MusicTrackMetadataResponse | null>(null);
  const [metadataLoading, setMetadataLoading] = useState<boolean>(false);
  const [metadataError, setMetadataError] = useState<string | null>(null);
  const metadataCacheRef = useRef<Map<string, ClientCacheEntry<MusicTrackMetadataResponse>>>(
    new Map()
  );
  const metadataAbortRef = useRef<AbortController | null>(null);

  const [albumDetails, setAlbumDetails] = useState<MusicAlbumDetails | null>(null);
  const [albumLoading, setAlbumLoading] = useState<boolean>(false);
  const [albumError, setAlbumError] = useState<string | null>(null);

  const [artistDetails, setArtistDetails] = useState<MusicArtistDetails | null>(null);
  const [artistLoading, setArtistLoading] = useState<boolean>(false);
  const [artistError, setArtistError] = useState<string | null>(null);

  const [playlistDetails, setPlaylistDetails] = useState<MusicPlaylistDetails | null>(null);
  const [playlistLoading, setPlaylistLoading] = useState<boolean>(false);
  const [playlistError, setPlaylistError] = useState<string | null>(null);

  const [nowPlayingTab, setNowPlayingTab] = useState<NowPlayingTab>('lyrics');
  const [openSheetTab, setOpenSheetTab] = useState<NowPlayingTab | null>(null);

  const activeLyricRef = useRef<HTMLButtonElement | null>(null);
  const detailAbortRef = useRef<AbortController | null>(null);
  const searchAbortRef = useRef<AbortController | null>(null);
  const searchCacheRef = useRef<Map<string, ClientCacheEntry<MusicSearchItem[]>>>(new Map());
  const suggestionCacheRef = useRef<Map<string, ClientCacheEntry<string[]>>>(new Map());
  const liveSearchTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);
  const skipNextDebounceKeyRef = useRef<string | null>(null);

  const activeFilters = searchSource === 'ytmusic' ? YTMUSIC_FILTERS : YOUTUBE_FILTERS;

  useEffect(() => {
    activeTrackIdRef.current = activeTrack?.videoId || '';
  }, [activeTrack?.videoId]);

  // Keep global persistent mini-player and floating icon synchronized with Music Player & Now Playing visibility
  useEffect(() => {
    setMusicPlayerScreenOpen(Boolean(isActive));
    setNowPlayingVisible(Boolean(isActive && currentScreen.kind === 'now-playing'));
  }, [currentScreen.kind, isActive, setMusicPlayerScreenOpen, setNowPlayingVisible]);

  useEffect(() => {
    return () => {
      setNowPlayingVisible(false);
      setMusicPlayerScreenOpen(false);
    };
  }, [setMusicPlayerScreenOpen, setNowPlayingVisible]);

  // Open Now Playing immediately when user taps the persistent bottom mini-player or 2nd-taps floating icon from any screen
  useEffect(() => {
    const openNowPlayingScreen = () => {
      setNavStack((prev) => {
        const last = prev[prev.length - 1];
        if (last?.kind === 'now-playing') return prev;
        return [...prev, { kind: 'now-playing' }];
      });
    };

    consumePendingOpenMusicPlayer();
    if (consumePendingOpenNowPlaying() && activeTrack) {
      openNowPlayingScreen();
    }

    const handleGlobalOpen = (event: Event) => {
      const detail = (event as CustomEvent<{ openNowPlaying?: boolean }>).detail;
      consumePendingOpenMusicPlayer();
      if (detail?.openNowPlaying) {
        consumePendingOpenNowPlaying();
        openNowPlayingScreen();
      }
    };

    window.addEventListener('calcmax:open-music-player', handleGlobalOpen);
    return () => window.removeEventListener('calcmax:open-music-player', handleGlobalOpen);
  }, [activeTrack, consumePendingOpenMusicPlayer, consumePendingOpenNowPlaying]);

  const activeLyricIndex = useMemo(() => {
    if (!lyricsData?.synced || lyricsData.lines.length === 0) return -1;
    let idx = -1;
    for (let i = 0; i < lyricsData.lines.length; i++) {
      if (currentTime + 0.18 >= lyricsData.lines[i].timeSec) {
        idx = i;
      } else {
        break;
      }
    }
    return idx;
  }, [lyricsData, currentTime]);

  const handleToggleSheetTab = useCallback((tab: NowPlayingTab) => {
    setNowPlayingTab(tab);
    setOpenSheetTab((prev) => (prev === tab ? null : tab));
  }, []);

  useEffect(() => {
    if (currentScreen.kind === 'now-playing' && !activeTrack) {
      setNavStack([{ kind: 'search' }]);
    }
  }, [activeTrack, currentScreen.kind]);

  useEffect(() => {
    if (!isActive || !isNowPlayingScreen) return;
    const prevOverflow = document.body.style.overflow;
    document.body.style.overflow = 'hidden';
    return () => {
      document.body.style.overflow = prevOverflow;
    };
  }, [isActive, isNowPlayingScreen]);

  useEffect(() => {
    if (currentScreen.kind !== 'now-playing') {
      setOpenSheetTab(null);
    }
  }, [currentScreen.kind]);

  useEffect(() => {
    if (!openSheetTab) return;
    const handleKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        setOpenSheetTab(null);
      }
    };
    window.addEventListener('keydown', handleKeyDown);
    return () => {
      window.removeEventListener('keydown', handleKeyDown);
    };
  }, [openSheetTab]);

  useEffect(() => {
    if (openSheetTab !== 'lyrics' || currentScreen.kind !== 'now-playing') return;
    if (activeLyricIndex < 0) return;
    activeLyricRef.current?.scrollIntoView({
      behavior: 'smooth',
      block: 'center',
    });
  }, [activeLyricIndex, openSheetTab, currentScreen.kind]);

  useEffect(() => {
    const handleOutside = (e: MouseEvent) => {
      const target = e.target as Node | null;
      if (
        suggestionsContainerRef.current &&
        target &&
        !suggestionsContainerRef.current.contains(target)
      ) {
        setShowSuggestions(false);
      }
      if (
        target instanceof Element &&
        !target.closest('[data-track-menu-root="true"]')
      ) {
        setOpenTrackMenuId(null);
      }
    };
    const handleEsc = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        setOpenTrackMenuId(null);
      }
    };
    document.addEventListener('mousedown', handleOutside);
    window.addEventListener('keydown', handleEsc);
    return () => {
      document.removeEventListener('mousedown', handleOutside);
      window.removeEventListener('keydown', handleEsc);
    };
  }, []);

  useEffect(() => {
    return () => {
      if (liveSearchTimerRef.current) {
        clearTimeout(liveSearchTimerRef.current);
      }
      if (queueFeedbackTimerRef.current) {
        clearTimeout(queueFeedbackTimerRef.current);
      }
      detailAbortRef.current?.abort();
      searchAbortRef.current?.abort();
      recAbortRef.current?.abort();
      metadataAbortRef.current?.abort();
    };
  }, []);

  const showQueueNotice = useCallback((message: string) => {
    setQueueActionFeedback(message);
    if (queueFeedbackTimerRef.current) {
      clearTimeout(queueFeedbackTimerRef.current);
    }
    queueFeedbackTimerRef.current = setTimeout(() => {
      setQueueActionFeedback(null);
      queueFeedbackTimerRef.current = null;
    }, 2200);
  }, []);

  const applyHomeRecommendationsPayload = useCallback(
    (typed: MusicDiscoverResponse | MusicRecommendationsResponse) => {
      const seen = new Set<string>();
      const rawMixes =
        typed.songMixes && typed.songMixes.length > 0
          ? typed.songMixes
          : typed.recommendations || [];
      const cleanMixes = rawMixes.filter((item) => {
        if (!item.videoId || seen.has(item.videoId)) return false;
        seen.add(item.videoId);
        return true;
      });

      const cleanSections: MusicHomeShelf[] = (typed.homeSections || [])
        .map((section) => ({
          ...section,
          items: (section.items || []).filter((item) => {
            if (item.videoId) {
              if (seen.has(item.videoId)) return false;
              seen.add(item.videoId);
            }
            return Boolean(item.title);
          }),
        }))
        .filter((section) => section.items.length > 0);

      const discoverPayload = typed as Partial<MusicDiscoverResponse>;
      const resolvedSpotlight: MusicDiscoverSpotlight | null =
        discoverPayload.spotlight !== undefined
          ? discoverPayload.spotlight
          : cleanMixes[0]
          ? {
              eyebrow: typed.mood && typed.mood !== 'All' ? `${typed.mood} Spotlight` : 'Featured Spotlight',
              headline: cleanMixes[0].title,
              description:
                cleanMixes[0].artists.length > 0
                  ? `${getArtistDisplay(cleanMixes[0].artists)} · Curated rotation ready for instant playback.`
                  : 'Curated rotation ready for instant playback.',
              track: cleanMixes[0],
              moodLabel: typed.mood || 'All',
            }
          : null;

      seenRecIdsRef.current = seen;
      pullRefreshPageRef.current = 1;
      setDiscoverSpotlight(resolvedSpotlight);
      setFeaturedArtists(Array.isArray(discoverPayload.featuredArtists) ? discoverPayload.featuredArtists : []);
      setSongMixes(cleanMixes);
      setHomeSections(cleanSections);
      setRecBatches([]);
      setRecNextPage(typed.nextPage);
      setRecHasMore(typed.hasMore);
    },
    []
  );

  // Fetch mood-filtered Home Discovery Feed (Spotlight + Song Mixes + Featured Artists + Shelves)
  const fetchInitialRecommendations = useCallback(
    async (
      sourceOverride?: MusicSearchSource,
      seedOverride?: string,
      moodOverride?: string,
      bypassCache = false
    ) => {
      const targetSource = sourceOverride ?? searchSource;
      const targetMood = moodOverride ?? selectedMood;
      const seedId = seedOverride !== undefined ? seedOverride : activeTrackIdRef.current;
      const cacheKey = `${targetSource}|${targetMood}|${selectedLanguageKey}`;

      if (!bypassCache && !seedOverride) {
        const cached = readClientCache(homeFeedCacheRef.current, cacheKey);
        if (cached) {
          recAbortRef.current?.abort();
          setRecError(null);
          setRecLoadingInitial(false);
          setRecLoadingMore(false);
          applyHomeRecommendationsPayload(cached);
          return;
        }
      }

      recAbortRef.current?.abort();
      const controller = new AbortController();
      recAbortRef.current = controller;
      recInFlightRef.current = true;

      setRecLoadingInitial(true);
      setRecLoadingMore(false);
      setRecError(null);

      try {
        const params = new URLSearchParams({
          source: targetSource,
          page: '0',
          mood: targetMood,
        });
        if (selectedLanguageKey) {
          params.set('languages', selectedLanguageKey);
        }
        if (seedId && targetMood === 'all' && !selectedLanguageKey) {
          params.set('seed', seedId);
        }
        if (bypassCache) {
          params.set('refresh', '1');
        }
        let res = await fetch(`/api/music/discover?${params.toString()}`, {
          signal: controller.signal,
        });
        if (!res.ok) {
          res = await fetch(`/api/recommendations?${params.toString()}`, {
            signal: controller.signal,
          });
        }
        const data = await res.json();
        if (!res.ok) {
          throw new Error(data?.error || 'Could not load music discovery feed.');
        }
        const typed = data as MusicDiscoverResponse;
        writeClientCache(
          homeFeedCacheRef.current,
          cacheKey,
          typed,
          CLIENT_SEARCH_CACHE_TTL_MS,
          24
        );
        applyHomeRecommendationsPayload(typed);
      } catch (err) {
        if ((err as Error).name === 'AbortError') return;
        setRecError(
          err instanceof Error ? err.message : 'Unable to load music discovery feed.'
        );
      } finally {
        if (!controller.signal.aborted) {
          setRecLoadingInitial(false);
          recInFlightRef.current = false;
        }
      }
    },
    [applyHomeRecommendationsPayload, searchSource, selectedLanguageKey, selectedMood]
  );

  // Explicit pagination ("See More"): fetch and append the next page of content on user click
  const loadMoreRecommendations = useCallback(async () => {
    if (recInFlightRef.current || !recHasMore || recNextPage === null) return;

    const controller = new AbortController();
    recAbortRef.current = controller;
    recInFlightRef.current = true;
    setRecLoadingMore(true);
    setRecError(null);

    try {
      let currentPage: number | null = recNextPage;
      let attempts = 0;
      let appended = false;
      let latestNextPage: number | null = recNextPage;
      let latestHasMore: boolean = recHasMore;

      while (currentPage !== null && attempts < 2 && !appended) {
        attempts += 1;
        const params = new URLSearchParams({
          source: searchSource,
          page: String(currentPage),
          mood: selectedMood,
        });
        if (selectedLanguageKey) {
          params.set('languages', selectedLanguageKey);
        }
        const res = await fetch(`/api/music/discover?${params.toString()}`, {
          signal: controller.signal,
        });
        const data = await res.json();
        if (!res.ok) {
          throw new Error(data?.error || 'Could not load more mixes.');
        }
        const typed = data as MusicDiscoverResponse;
        const seen = seenRecIdsRef.current;
        const freshItems = (typed.recommendations || []).filter((item) => {
          if (!item.videoId || seen.has(item.videoId)) return false;
          seen.add(item.videoId);
          return true;
        });

        latestNextPage = typed.nextPage;
        latestHasMore = typed.hasMore;

        if (freshItems.length > 0) {
          const loadedPage = currentPage;
          setRecBatches((prev) => [
            ...prev,
            { page: loadedPage, label: typed.categoryLabel, items: freshItems },
          ]);
          appended = true;
        } else if (typed.hasMore && typed.nextPage !== null && typed.nextPage !== currentPage) {
          currentPage = typed.nextPage;
        } else {
          break;
        }
      }

      setRecNextPage(latestNextPage);
      setRecHasMore(latestHasMore);
    } catch (err) {
      if ((err as Error).name === 'AbortError') return;
      setRecError(
        err instanceof Error ? err.message : 'Unable to load more mixes.'
      );
    } finally {
      if (!controller.signal.aborted) {
        setRecLoadingMore(false);
        recInFlightRef.current = false;
      }
    }
  }, [recHasMore, recNextPage, searchSource, selectedLanguageKey, selectedMood]);

  // Pull-to-refresh: fetch fresh music items and prepend them directly to the top of the existing playlist, keeping previous items intact below
  const handlePullToRefreshPrepend = useCallback(async () => {
    if (pullRefreshInFlightRef.current) return;
    if (currentScreen.kind === 'now-playing') return;

    pullRefreshInFlightRef.current = true;
    setIsPullRefreshingFeed(true);
    setRecError(null);

    try {
      const fetchRecommendationBatch = async (
        pageNum: number,
        existingIds: Set<string>,
        seedQueryOverride?: string
      ): Promise<MusicSearchItem[]> => {
        const params = new URLSearchParams({
          source: searchSource,
          page: String(pageNum),
          mood: selectedMood,
        });
        if (selectedLanguageKey) {
          params.set('languages', selectedLanguageKey);
        }
        if (seedQueryOverride) {
          params.set('seedQuery', seedQueryOverride);
        }
        const res = await fetch(`/api/music/discover?${params.toString()}`, {
          cache: 'no-store',
        });
        if (!res.ok) {
          throw new Error('Could not fetch new music items.');
        }
        const typed = (await res.json()) as MusicDiscoverResponse;
        const pool =
          typed.recommendations && typed.recommendations.length > 0
            ? typed.recommendations
            : typed.songMixes || [];

        const uniqueBatch: MusicSearchItem[] = [];
        const batchSeen = new Set<string>();
        for (const item of pool) {
          if (!item?.videoId) continue;
          if (existingIds.has(item.videoId) || batchSeen.has(item.videoId)) continue;
          batchSeen.add(item.videoId);
          uniqueBatch.push(item);
        }
        return uniqueBatch;
      };

      // Case 1: Playlist detail screen — prepend newly fetched tracks to the top of playlistDetails.tracks
      if (currentScreen.kind === 'playlist' && playlistDetails) {
        const existingIds = new Set(
          playlistDetails.tracks.map((t) => t.videoId).filter(Boolean)
        );
        let newTracks: MusicAlbumTrack[] = [];

        try {
          const playlistRes = await fetch(
            `/api/playlists/${encodeURIComponent(currentScreen.playlistId)}`,
            { cache: 'no-store' }
          );
          if (playlistRes.ok) {
            const latestPlaylist = (await playlistRes.json()) as MusicPlaylistDetails;
            if (Array.isArray(latestPlaylist.tracks)) {
              newTracks = latestPlaylist.tracks.filter(
                (t) => Boolean(t.videoId) && !existingIds.has(t.videoId)
              );
            }
          }
        } catch {
          // Fall back to fresh discovery tracks below
        }

        if (newTracks.length === 0) {
          const pageToFetch = pullRefreshPageRef.current;
          pullRefreshPageRef.current = pageToFetch >= 40 ? 1 : pageToFetch + 1;
          const freshItems = await fetchRecommendationBatch(
            pageToFetch,
            existingIds,
            playlistDetails.title
          );
          newTracks = freshItems.slice(0, 8).map((item) => ({
            videoId: item.videoId!,
            title: item.title,
            artists: item.artists,
            duration: item.duration,
            durationSeconds: item.durationSeconds,
            thumbnail: item.thumbnail,
            isExplicit: item.isExplicit,
          }));
        }

        if (newTracks.length > 0) {
          setPlaylistDetails((prev) => {
            if (!prev) return prev;
            const prevIds = new Set(prev.tracks.map((t) => t.videoId));
            const dedupedNew = newTracks.filter((t) => !prevIds.has(t.videoId));
            if (dedupedNew.length === 0) return prev;
            const combined = [...dedupedNew, ...prev.tracks];
            return {
              ...prev,
              tracks: combined,
              trackCount: `${combined.length} tracks`,
            };
          });
          const msg = `Added ${newTracks.length} new track${newTracks.length === 1 ? '' : 's'} to top`;
          showQueueNotice(msg);
          showNotification({
            id: 'view-refresh',
            message: msg,
            type: 'success',
            duration: 2400,
          });
        } else {
          showNotification({
            id: 'view-refresh',
            message: 'Playlist is up to date',
            type: 'info',
            duration: 2000,
          });
        }
        return;
      }

      // Case 2: Home / Discovery playlist ("Song mixes") — fetch fresh tracks and prepend to top of songMixes
      if (currentScreen.kind === 'search' && !submittedQuery) {
        const existingIds = new Set<string>(
          songMixes.map((item) => item.videoId).filter((id): id is string => Boolean(id))
        );

        let pageToFetch = Math.max(pullRefreshPageRef.current, recNextPage ?? 1);
        if (pageToFetch > 40) pageToFetch = 1;
        pullRefreshPageRef.current = pageToFetch >= 40 ? 1 : pageToFetch + 1;

        let freshItems = await fetchRecommendationBatch(pageToFetch, existingIds);

        // If every item on that page was already in the list, try the next page once
        if (freshItems.length === 0) {
          const fallbackPage = pageToFetch >= 40 ? 1 : pageToFetch + 1;
          pullRefreshPageRef.current = fallbackPage >= 40 ? 1 : fallbackPage + 1;
          freshItems = await fetchRecommendationBatch(fallbackPage, existingIds);
          pageToFetch = fallbackPage;
        }

        const toPrepend = freshItems.slice(0, 8);
        if (toPrepend.length > 0) {
          setSongMixes((prev) => {
            const currentIds = new Set(
              prev.map((item) => item.videoId).filter((id): id is string => Boolean(id))
            );
            const dedupedNew = toPrepend.filter(
              (item) => item.videoId && !currentIds.has(item.videoId)
            );
            if (dedupedNew.length === 0) return prev;
            dedupedNew.forEach((item) => {
              if (item.videoId) seenRecIdsRef.current.add(item.videoId);
            });
            return [...dedupedNew, ...prev];
          });

          setRecNextPage((prev) => {
            if (prev === null) return null;
            const nextCandidate = pageToFetch + 1;
            if (nextCandidate > 40) return null;
            return Math.max(prev, nextCandidate);
          });

          const msg = `Added ${toPrepend.length} new track${toPrepend.length === 1 ? '' : 's'} to top`;
          showQueueNotice(msg);
          showNotification({
            id: 'view-refresh',
            message: msg,
            type: 'success',
            duration: 2400,
          });
        } else {
          showNotification({
            id: 'view-refresh',
            message: 'Music feed is up to date',
            type: 'info',
            duration: 2000,
          });
        }
      }
    } catch (err) {
      const errMsg = err instanceof Error ? err.message : 'Unable to fetch new music items.';
      showNotification({
        id: 'view-refresh',
        message: errMsg,
        type: 'error',
        duration: 2500,
      });
    } finally {
      pullRefreshInFlightRef.current = false;
      setIsPullRefreshingFeed(false);
    }
  }, [
    currentScreen,
    playlistDetails,
    recNextPage,
    searchSource,
    selectedLanguageKey,
    selectedMood,
    showQueueNotice,
    songMixes,
    submittedQuery,
  ]);

  // Trigger prepend refresh whenever the view-scoped Pull-to-Refresh gesture fires
  useEffect(() => {
    if (!isActive || refreshSignal <= lastHandledRefreshSignalRef.current) return;
    lastHandledRefreshSignalRef.current = refreshSignal;
    void handlePullToRefreshPrepend();
  }, [handlePullToRefreshPrepend, isActive, refreshSignal]);

  useEffect(() => {
    void fetchInitialRecommendations(searchSource, undefined, selectedMood);
  }, [fetchInitialRecommendations, searchSource, selectedLanguageKey, selectedMood]);

  // Pagination model: automatic loading stops after the initial dataset; additional pages are fetched explicitly via "See More".

  const discoveryFeedKey = `${searchSource}|${selectedMood}|${selectedLanguageKey}`;

  // Eagerly pre-buffer the first audio chunk for every track currently visible in the viewport
  useEffect(() => {
    if (!isActive || currentScreen.kind === 'now-playing') return;
    const container = musicContentRef.current;
    if (!container || typeof IntersectionObserver === 'undefined') return;

    const observedNodes = new WeakSet<Element>();
    const io = new IntersectionObserver(
      (entries) => {
        const visibleBatch: Array<{ videoId: string; title?: string; artist?: string }> = [];
        for (const entry of entries) {
          if (!entry.isIntersecting) continue;
          const el = entry.target as HTMLElement;
          const videoId = el.dataset.prebufferVid;
          if (videoId) {
            visibleBatch.push({
              videoId,
              title: el.dataset.prebufferTitle || undefined,
              artist: el.dataset.prebufferArtist || undefined,
            });
          }
          io.unobserve(el);
        }
        if (visibleBatch.length > 0) {
          prebufferTracksFirstChunk(visibleBatch);
        }
      },
      { rootMargin: '120px 0px', threshold: 0.05 }
    );

    const observeTrackElements = () => {
      const nodes = container.querySelectorAll<HTMLElement>('[data-prebuffer-vid]');
      nodes.forEach((node) => {
        if (!observedNodes.has(node)) {
          observedNodes.add(node);
          io.observe(node);
        }
      });
    };

    observeTrackElements();

    const mo =
      typeof MutationObserver !== 'undefined'
        ? new MutationObserver(() => {
            observeTrackElements();
          })
        : null;
    mo?.observe(container, { childList: true, subtree: true });

    return () => {
      mo?.disconnect();
      io.disconnect();
    };
  }, [currentScreen.kind, isActive, prebufferTracksFirstChunk]);



  const songMixesQueue = useMemo(
    () =>
      songMixes
        .map(searchItemToQueueTrack)
        .filter((t): t is QueueTrack => t !== null),
    [songMixes]
  );

  const recommendedQueue = useMemo(
    () =>
      recBatches
        .flatMap((batch) => batch.items)
        .map(searchItemToQueueTrack)
        .filter((t): t is QueueTrack => t !== null),
    [recBatches]
  );

  const selectedMoodLabel = useMemo(
    () => HOME_MOOD_CHIPS.find((m) => m.id === selectedMood)?.label || 'All',
    [selectedMood]
  );

  useEffect(() => {
    const trimmed = searchQuery.trim();
    if (trimmed.length < 2) {
      setSuggestions([]);
      setActiveSuggestionIdx(-1);
      return;
    }

    const cacheKey = trimmed.toLowerCase();
    const cached = readClientCache(suggestionCacheRef.current, cacheKey);
    if (cached) {
      setSuggestions(cached);
      setActiveSuggestionIdx(-1);
      return;
    }

    const controller = new AbortController();
    const timer = setTimeout(async () => {
      try {
        const res = await fetch(
          `/api/search/suggestions?q=${encodeURIComponent(trimmed)}`,
          { signal: controller.signal }
        );
        if (!res.ok) return;
        const data: MusicSuggestionsResponse = await res.json();
        const nextSuggestions = Array.isArray(data.suggestions) ? data.suggestions : [];
        writeClientCache(
          suggestionCacheRef.current,
          cacheKey,
          nextSuggestions,
          CLIENT_SUGGESTION_CACHE_TTL_MS,
          CLIENT_SUGGESTION_CACHE_MAX
        );
        setSuggestions(nextSuggestions);
        setActiveSuggestionIdx(-1);
      } catch {
        // Ignore transient or aborted suggestion requests
      }
    }, SUGGESTION_DEBOUNCE_MS);

    return () => {
      clearTimeout(timer);
      controller.abort();
    };
  }, [searchQuery]);

  const executeSearch = useCallback(
    async (
      queryToRun: string,
      sourceOverride?: MusicSearchSource,
      filterOverride?: string,
      options?: { keepSuggestionsOpen?: boolean; bypassCache?: boolean }
    ) => {
      const cleanQ = queryToRun.trim();
      const targetSource = sourceOverride ?? searchSource;
      const targetFilter = filterOverride !== undefined ? filterOverride : searchFilter;

      if (liveSearchTimerRef.current) {
        clearTimeout(liveSearchTimerRef.current);
        liveSearchTimerRef.current = null;
      }

      if (!options?.keepSuggestionsOpen) {
        setShowSuggestions(false);
      }

      if (!cleanQ) {
        searchAbortRef.current?.abort();
        skipNextDebounceKeyRef.current = null;
        setSearchLoading(false);
        setSearchResults([]);
        setSubmittedQuery('');
        setSearchError(null);
        return;
      }

      const cacheKey = `${targetSource}|${targetFilter}|${cleanQ.toLowerCase()}`;
      skipNextDebounceKeyRef.current = cacheKey;

      if (!options?.bypassCache) {
        const cached = readClientCache(searchCacheRef.current, cacheKey);
        if (cached) {
          searchAbortRef.current?.abort();
          setSearchLoading(false);
          setSearchError(null);
          setSubmittedQuery(cleanQ);
          setSearchResults(cached);
          setNavStack([{ kind: 'search' }]);
          return;
        }
      }

      searchAbortRef.current?.abort();
      const controller = new AbortController();
      searchAbortRef.current = controller;

      setSearchLoading(true);
      setSearchError(null);
      setSubmittedQuery(cleanQ);
      setNavStack([{ kind: 'search' }]);

      try {
        const endpoint = targetSource === 'ytmusic' ? '/api/search' : '/api/yt_search';
        const params = new URLSearchParams({ q: cleanQ });
        if (targetFilter) {
          params.set('filter', targetFilter);
        }
        const res = await fetch(`${endpoint}?${params.toString()}`, {
          signal: controller.signal,
        });
        const contentType = res.headers.get('content-type') || '';
        const data = contentType.includes('application/json') ? await res.json() : null;
        if (!res.ok || !data) {
          throw new Error(data?.error || 'Search failed.');
        }
        const typed = data as MusicSearchResponse;
        const items = Array.isArray(typed.results) ? typed.results : [];
        writeClientCache(
          searchCacheRef.current,
          cacheKey,
          items,
          CLIENT_SEARCH_CACHE_TTL_MS,
          CLIENT_SEARCH_CACHE_MAX
        );
        setSearchResults(items);
      } catch (err) {
        if ((err as Error).name === 'AbortError') return;
        setSearchError(err instanceof Error ? err.message : 'Unable to fetch search results.');
        setSearchResults([]);
      } finally {
        if (!controller.signal.aborted) {
          setSearchLoading(false);
        }
      }
    },
    [searchFilter, searchSource]
  );

  // Debounced live search on the Search screen (with fast cache hits)
  useEffect(() => {
    if (currentScreen.kind !== 'search') return;

    const trimmed = searchQuery.trim();
    if (!trimmed) {
      if (liveSearchTimerRef.current) {
        clearTimeout(liveSearchTimerRef.current);
        liveSearchTimerRef.current = null;
      }
      if (submittedQuery) {
        searchAbortRef.current?.abort();
        setSearchLoading(false);
        setSubmittedQuery('');
        setSearchResults([]);
        setSearchError(null);
      }
      return;
    }

    if (trimmed.length < 2) return;

    const cacheKey = `${searchSource}|${searchFilter}|${trimmed.toLowerCase()}`;
    if (skipNextDebounceKeyRef.current === cacheKey) {
      skipNextDebounceKeyRef.current = null;
      return;
    }

    if (liveSearchTimerRef.current) {
      clearTimeout(liveSearchTimerRef.current);
    }

    const isCached = readClientCache(searchCacheRef.current, cacheKey) !== null;
    liveSearchTimerRef.current = setTimeout(() => {
      liveSearchTimerRef.current = null;
      void executeSearch(trimmed, searchSource, searchFilter, {
        keepSuggestionsOpen: true,
      });
    }, isCached ? 100 : LIVE_SEARCH_DEBOUNCE_MS);

    return () => {
      if (liveSearchTimerRef.current) {
        clearTimeout(liveSearchTimerRef.current);
        liveSearchTimerRef.current = null;
      }
    };
  }, [currentScreen.kind, executeSearch, searchFilter, searchQuery, searchSource, submittedQuery]);

  useEffect(() => {
    if (prevSearchSourceRef.current === searchSource) return;
    prevSearchSourceRef.current = searchSource;
    setSearchFilter('');
    if (submittedQuery) {
      void executeSearch(submittedQuery, searchSource, '');
    }
  }, [executeSearch, searchSource, submittedQuery]);

  const handleOpenHeaderSearch = useCallback(() => {
    setIsHeaderSearchOpen(true);
    window.requestAnimationFrame(() => {
      searchInputRef.current?.focus({ preventScroll: true });
    });
  }, []);

  const handleCloseHeaderSearch = useCallback(() => {
    searchAbortRef.current?.abort();
    setSearchLoading(false);
    setSearchQuery('');
    setSubmittedQuery('');
    setSearchResults([]);
    setSearchError(null);
    setSuggestions([]);
    setShowSuggestions(false);
    setActiveSuggestionIdx(-1);
    setIsHeaderSearchOpen(false);
    searchInputRef.current?.blur();
  }, []);

  const handleFilterChange = useCallback(
    (nextFilter: string) => {
      setSearchFilter(nextFilter);
      if (submittedQuery) {
        void executeSearch(submittedQuery, searchSource, nextFilter);
      }
    },
    [executeSearch, searchSource, submittedQuery]
  );

  const openAlbum = useCallback(async (browseId: string, titleHint?: string) => {
    if (!browseId) return;
    detailAbortRef.current?.abort();
    const controller = new AbortController();
    detailAbortRef.current = controller;

    setNavStack((prev) => [...prev, { kind: 'album', browseId, titleHint }]);
    setAlbumLoading(true);
    setAlbumError(null);
    setAlbumDetails(null);

    try {
      const res = await fetch(`/api/albums/${encodeURIComponent(browseId)}`, {
        signal: controller.signal,
      });
      const data = await res.json();
      if (!res.ok) {
        throw new Error(data?.error || 'Could not load album.');
      }
      setAlbumDetails(data as MusicAlbumDetails);
    } catch (err) {
      if ((err as Error).name === 'AbortError') return;
      setAlbumError(err instanceof Error ? err.message : 'Could not load album.');
    } finally {
      if (!controller.signal.aborted) {
        setAlbumLoading(false);
      }
    }
  }, []);

  const openArtist = useCallback(async (browseId: string, nameHint?: string) => {
    if (!browseId) return;
    detailAbortRef.current?.abort();
    const controller = new AbortController();
    detailAbortRef.current = controller;

    setNavStack((prev) => [...prev, { kind: 'artist', browseId, nameHint }]);
    setArtistLoading(true);
    setArtistError(null);
    setArtistDetails(null);

    try {
      const res = await fetch(`/api/artists/${encodeURIComponent(browseId)}`, {
        signal: controller.signal,
      });
      const data = await res.json();
      if (!res.ok) {
        throw new Error(data?.error || 'Could not load artist.');
      }
      setArtistDetails(data as MusicArtistDetails);
    } catch (err) {
      if ((err as Error).name === 'AbortError') return;
      setArtistError(err instanceof Error ? err.message : 'Could not load artist.');
    } finally {
      if (!controller.signal.aborted) {
        setArtistLoading(false);
      }
    }
  }, []);

  const openPlaylist = useCallback(async (playlistId: string, titleHint?: string) => {
    if (!playlistId) return;
    detailAbortRef.current?.abort();
    const controller = new AbortController();
    detailAbortRef.current = controller;

    setNavStack((prev) => [...prev, { kind: 'playlist', playlistId, titleHint }]);
    setPlaylistLoading(true);
    setPlaylistError(null);
    setPlaylistDetails(null);

    try {
      const res = await fetch(`/api/playlists/${encodeURIComponent(playlistId)}`, {
        signal: controller.signal,
      });
      const data = await res.json();
      if (!res.ok) {
        throw new Error(data?.error || 'Could not load playlist.');
      }
      setPlaylistDetails(data as MusicPlaylistDetails);
    } catch (err) {
      if ((err as Error).name === 'AbortError') return;
      setPlaylistError(err instanceof Error ? err.message : 'Could not load playlist.');
    } finally {
      if (!controller.signal.aborted) {
        setPlaylistLoading(false);
      }
    }
  }, []);

  const loadAndPlayTrack = useCallback(
    async (
      track: QueueTrack,
      nextQueue?: QueueTrack[],
      indexInQueue?: number,
      openPlayerView = true
    ) => {
      if (openPlayerView) {
        setNavStack((prev) => {
          const last = prev[prev.length - 1];
          if (last?.kind === 'now-playing') return prev;
          return [...prev, { kind: 'now-playing' }];
        });
      }
      await startTrackPlayback(track, nextQueue, indexInQueue);
    },
    [startTrackPlayback]
  );

  const handlePlayDiscoveryItem = useCallback(
    (item: MusicSearchItem, sourceQueue: QueueTrack[], openPlayerView: boolean) => {
      const track = searchItemToQueueTrack(item);
      if (!track) return;

      if (activeTrack?.videoId === track.videoId) {
        if (openPlayerView) {
          setNavStack((prev) => {
            const last = prev[prev.length - 1];
            if (last?.kind === 'now-playing') return prev;
            return [...prev, { kind: 'now-playing' }];
          });
        } else {
          togglePlayPause();
        }
        return;
      }

      const idx = sourceQueue.findIndex((q) => q.videoId === track.videoId);
      void loadAndPlayTrack(
        track,
        sourceQueue.length > 0 ? sourceQueue : undefined,
        idx >= 0 ? idx : 0,
        openPlayerView
      );
    },
    [activeTrack?.videoId, loadAndPlayTrack, togglePlayPause]
  );

  // Determine which track powers the hydrated Track & Artist Info cards (active track takes priority; Spotlight track on Home otherwise)
  const metadataTarget = useMemo(() => {
    if (activeTrack?.videoId) {
      return {
        videoId: activeTrack.videoId,
        title: activeTrack.title,
        artist: activeTrack.artist,
        isActiveTrack: true,
      };
    }
    const spot = discoverSpotlight?.track;
    if (spot?.videoId) {
      return {
        videoId: spot.videoId,
        title: spot.title,
        artist:
          spot.artists.length > 0 ? getArtistDisplay(spot.artists) : spot.subtitle || '',
        isActiveTrack: false,
      };
    }
    return null;
  }, [activeTrack?.artist, activeTrack?.title, activeTrack?.videoId, discoverSpotlight?.track]);

  const metadataTargetVideoId = metadataTarget?.videoId || '';
  const metadataTargetTitle = metadataTarget?.title || '';
  const metadataTargetArtist = metadataTarget?.artist || '';

  useEffect(() => {
    if (!isActive || !metadataTargetVideoId) {
      return;
    }

    const cacheKey = metadataTargetVideoId;
    const cached = readClientCache(metadataCacheRef.current, cacheKey);
    if (cached) {
      metadataAbortRef.current?.abort();
      setHydratedMetadata(cached);
      setMetadataLoading(false);
      setMetadataError(null);
      return;
    }

    metadataAbortRef.current?.abort();
    const controller = new AbortController();
    metadataAbortRef.current = controller;
    setMetadataLoading(true);
    setMetadataError(null);

    const params = new URLSearchParams({ videoId: metadataTargetVideoId });
    if (metadataTargetTitle) params.set('title', metadataTargetTitle);
    if (metadataTargetArtist) params.set('artist', metadataTargetArtist);

    fetch(`/api/music/metadata?${params.toString()}`, {
      signal: controller.signal,
    })
      .then(async (res) => {
        const json = await res.json();
        if (!res.ok) {
          throw new Error(json?.error || 'Could not load track metadata.');
        }
        const typed = json as MusicTrackMetadataResponse;
        writeClientCache(
          metadataCacheRef.current,
          cacheKey,
          typed,
          10 * 60_000,
          48
        );
        if (!controller.signal.aborted) {
          setHydratedMetadata(typed);
        }
      })
      .catch((err) => {
        if ((err as Error).name === 'AbortError') return;
        if (!controller.signal.aborted) {
          setMetadataError(
            err instanceof Error ? err.message : 'Unable to load track and artist details.'
          );
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) {
          setMetadataLoading(false);
        }
      });

    return () => {
      controller.abort();
    };
  }, [isActive, metadataTargetArtist, metadataTargetTitle, metadataTargetVideoId]);

  const resolvedMetadata = useMemo<MusicTrackMetadataResponse | null>(() => {
    if (hydratedMetadata && hydratedMetadata.videoId === metadataTargetVideoId) {
      return hydratedMetadata;
    }
    if (
      activeTrack?.videoId &&
      activeTrack.videoId === metadataTargetVideoId &&
      chainData &&
      chainData.videoId === activeTrack.videoId
    ) {
      return {
        videoId: chainData.videoId,
        fetchedAt: Date.now(),
        track: {
          videoId: chainData.song.videoId,
          title: chainData.song.title || activeTrack.title,
          subtitle: chainData.song.subtitle || activeTrack.artist,
          artists:
            chainData.song.artists.length > 0 ? chainData.song.artists : activeTrack.artists,
          album: chainData.song.album || activeTrack.album,
          duration: chainData.song.duration || activeTrack.duration,
          durationSeconds: chainData.song.durationSeconds || activeTrack.durationSeconds,
          thumbnail: chainData.song.thumbnail || activeTrack.thumbnail,
          releaseYear: chainData.currentAlbum?.year,
          lyricsAvailable: Boolean(chainData.song.lyricsBrowseId),
          lyricsBrowseId: chainData.song.lyricsBrowseId,
        },
        artist: chainData.artist
          ? {
              browseId: chainData.artist.browseId,
              name: chainData.artist.name,
              thumbnail: chainData.artist.thumbnail,
              subscribers: chainData.artist.subscribers,
              description: chainData.artist.description,
              topSongs: chainData.topSongs,
              albums: chainData.albums,
              singles: chainData.singles,
              relatedArtists: chainData.artist.relatedArtists || [],
            }
          : null,
        album: chainData.currentAlbum,
        relatedTracks: chainData.song.related || [],
      };
    }
    return null;
  }, [activeTrack, chainData, hydratedMetadata, metadataTargetVideoId]);

  const activeStreamQualityLabel = useMemo(() => {
    if (!activeTrack || activeTrack.videoId !== metadataTargetVideoId) return undefined;
    if (activeEngine === 'audio' && streamData?.streams?.[selectedStreamIdx]) {
      const opt = streamData.streams[selectedStreamIdx];
      return opt.bitrate ? formatBitrate(opt.bitrate) : opt.audioQuality;
    }
    return undefined;
  }, [activeEngine, activeTrack, metadataTargetVideoId, selectedStreamIdx, streamData]);

  const handlePlayMetadataTrack = useCallback(
    (item: MusicSearchItem, sourceItems?: MusicSearchItem[]) => {
      const queuePool = (sourceItems || [item])
        .map(searchItemToQueueTrack)
        .filter((t): t is QueueTrack => t !== null);
      handlePlayDiscoveryItem(item, queuePool, true);
    },
    [handlePlayDiscoveryItem]
  );

  const handleQueueMetadataTrack = useCallback(
    (item: MusicSearchItem) => {
      const track = searchItemToQueueTrack(item);
      if (!track) return;
      addTrackToQueue(track);
      showQueueNotice(`Added "${item.title}" to queue`);
    },
    [addTrackToQueue, showQueueNotice]
  );

  const handleSelectSearchItem = useCallback(
    (item: MusicSearchItem) => {
      if ((item.type === 'song' || item.type === 'video') && item.videoId) {
        const track = searchItemToQueueTrack(item);
        if (track) {
          void loadAndPlayTrack(track, undefined, undefined, true);
        }
        return;
      }
      if (item.type === 'album' && item.browseId) {
        void openAlbum(item.browseId, item.title);
        return;
      }
      if (item.type === 'artist' && item.browseId) {
        void openArtist(item.browseId, item.title);
        return;
      }
      if (item.type === 'playlist') {
        const pid = item.playlistId || item.browseId;
        if (pid) {
          void openPlaylist(pid, item.title);
        }
      }
    },
    [loadAndPlayTrack, openAlbum, openArtist, openPlaylist]
  );

  const handleHeaderBack = useCallback(() => {
    if (navStack.length > 1) {
      setNavStack((prev) => prev.slice(0, -1));
      return;
    }
    onBack();
  }, [navStack.length, onBack]);

  const headerTitle = useMemo(() => {
    switch (currentScreen.kind) {
      case 'now-playing':
        return 'Now Playing';
      case 'album':
        return albumDetails?.title || currentScreen.titleHint || 'Album';
      case 'artist':
        return artistDetails?.name || currentScreen.nameHint || 'Artist';
      case 'playlist':
        return playlistDetails?.title || currentScreen.titleHint || 'Playlist';
      default:
        return 'SD MUSIC';
    }
  }, [albumDetails?.title, artistDetails?.name, currentScreen, playlistDetails?.title]);

  return (
    <div
      className={
        isNowPlayingScreen
          ? 'w-full'
          : 'w-full pb-28 space-y-5 overflow-visible calcmax-view-enter-slide-next'
      }
    >

      {/* Sticky Top Header (Hidden on full-screen Now Playing; matches Home screen expandable search + persistent profile icon) */}
      {!isNowPlayingScreen && (
        <header
          data-sticky-secondary-header="music-player"
          data-glass="header"
          className="sticky top-0 z-40 w-full bg-white/70 dark:bg-slate-950/70 backdrop-blur-[10px] py-1 transition-colors"
        >
          <div className="relative w-full max-w-5xl mx-auto h-14 px-3 sm:px-5 lg:px-8 flex items-center justify-between gap-2.5 min-w-0">
            {/* Expandable Header Zone (stops strictly before Profile Avatar so avatar stays visible) */}
            <div
              ref={suggestionsContainerRef}
              className="relative flex-1 min-w-0 h-full flex items-center justify-between gap-2"
            >
              <AnimatePresence initial={false}>
                {!isHeaderSearchOpen ? (
                  <motion.div
                    key="music-header-title-row"
                    initial={{ opacity: 0, x: -8 }}
                    animate={{ opacity: 1, x: 0 }}
                    exit={{ opacity: 0, transition: { duration: 0.08 } }}
                    transition={{ duration: 0.16, ease: [0.22, 1, 0.36, 1] }}
                    className="absolute inset-0 z-10 flex items-center justify-between gap-2 min-w-0"
                  >
                    <div className="flex items-center gap-2.5 min-w-0 flex-1">
                      {!(appMode === 'music' && navStack.length <= 1) && (
                        <button
                          type="button"
                          data-glass="back-btn"
                          onClick={handleHeaderBack}
                          aria-label={navStack.length > 1 ? 'Go Back' : 'Back to Home'}
                          title={navStack.length > 1 ? 'Go Back' : 'Back to Home'}
                          className="min-w-[44px] min-h-[44px] rounded-2xl text-slate-800 dark:text-slate-100 flex items-center justify-center transition-colors cursor-pointer shrink-0 active:scale-95"
                        >
                          <ArrowLeft className="w-5 h-5" />
                        </button>
                      )}
                      {currentScreen.kind === 'search' ? (
                        <div className="flex items-center gap-2.5 min-w-0">
                          <img
                            src="/sd-music-logo.png"
                            alt="SD MUSIC"
                            className="w-9 h-9 rounded-xl object-cover shadow-sm shrink-0"
                          />
                          <div className="text-left min-w-0">
                            <h2 className="font-black text-base sm:text-lg tracking-tight text-slate-900 dark:text-white leading-tight truncate">
                              SD <span className="text-indigo-600 dark:text-indigo-400">MUSIC</span>
                            </h2>
                            <span className="block text-[10px] font-bold uppercase tracking-widest text-slate-500 dark:text-slate-400 leading-tight truncate">
                              Stream &amp; Discover
                            </span>
                          </div>
                        </div>
                      ) : (
                        <div className="min-w-0">
                          <h2 className="text-[20px] sm:text-2xl font-black text-slate-900 dark:text-slate-100 tracking-tight truncate leading-tight">
                            {headerTitle}
                          </h2>
                          {navStack.length > 1 && (
                            <button
                              type="button"
                              onClick={() => setNavStack([{ kind: 'search' }])}
                              className="text-xs font-semibold text-indigo-600 dark:text-indigo-400 hover:underline cursor-pointer"
                            >
                              Back to Search
                            </button>
                          )}
                        </div>
                      )}
                    </div>

                    <div className="flex items-center gap-1.5 shrink-0">
                      {activeTrack && currentScreen.kind !== 'now-playing' && (
                        <button
                          type="button"
                          data-glass="control"
                          onClick={() => setNavStack((prev) => [...prev, { kind: 'now-playing' }])}
                          className="min-h-[40px] px-3 py-1.5 rounded-xl bg-indigo-600 hover:bg-indigo-700 text-white text-xs sm:text-sm font-bold flex items-center gap-1.5 shadow-sm transition-colors cursor-pointer"
                        >
                          <Headphones className="w-4 h-4 shrink-0" />
                          <span className="hidden sm:inline">Player</span>
                        </button>
                      )}
                      {navStack.length > 1 && (
                        <button
                          type="button"
                          data-glass="control"
                          onClick={() => {
                            if (appMode === 'music') {
                              setNavStack([{ kind: 'search' }]);
                            } else {
                              onBack();
                            }
                          }}
                          aria-label="Close Music Player"
                          title="Close Music Player"
                          className="min-w-[40px] min-h-[40px] rounded-xl bg-white/75 dark:bg-slate-800/85 border border-slate-200 dark:border-slate-700 text-slate-600 dark:text-slate-300 flex items-center justify-center cursor-pointer"
                        >
                          <X className="w-4 h-4" />
                        </button>
                      )}
                      <button
                        type="button"
                        data-glass="profile-icon"
                        data-testid="music-header-search-open-btn"
                        onClick={handleOpenHeaderSearch}
                        className="w-[42px] h-[42px] min-w-[42px] min-h-[42px] flex items-center justify-center rounded-full transition-transform duration-150 hover:scale-105 active:scale-92 cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-blue-500 shrink-0"
                        aria-label={
                          searchSource === 'ytmusic'
                            ? 'Search songs, artists, albums, playlists'
                            : 'Search YouTube videos, channels, playlists'
                        }
                        title="Search"
                      >
                        <Search className="w-[18px] h-[18px] stroke-[2.25]" />
                      </button>
                    </div>
                  </motion.div>
                ) : (
                  <motion.div
                    key="music-header-expanding-search-bar"
                    initial={{ opacity: 0, scaleX: 0.92 }}
                    animate={{ opacity: 1, scaleX: 1 }}
                    exit={{ opacity: 0, scaleX: 0.94, transition: { duration: 0.12 } }}
                    transition={{ duration: 0.18, ease: [0.22, 1, 0.36, 1] }}
                    style={{ transformOrigin: 'right center' }}
                    data-testid="music-header-expanding-search-bar"
                    className="relative w-full z-20 flex items-center"
                  >
                    <form
                      onSubmit={(e) => {
                        e.preventDefault();
                        if (currentScreen.kind !== 'search') {
                          setNavStack([{ kind: 'search' }]);
                        }
                        void executeSearch(searchQuery);
                      }}
                      className="relative w-full"
                    >
                      <Search className="w-[18px] h-[18px] stroke-[2.2] text-slate-600 dark:text-slate-300 absolute left-3.5 top-1/2 -translate-y-1/2 pointer-events-none" />
                      <input
                        ref={searchInputRef}
                        type="text"
                        inputMode="search"
                        enterKeyHint="search"
                        autoComplete="off"
                        autoFocus
                        data-glass="search"
                        value={searchQuery}
                        onFocus={() => {
                          if (suggestions.length > 0) setShowSuggestions(true);
                        }}
                        onChange={(e) => {
                          setSearchQuery(e.target.value);
                          setShowSuggestions(true);
                        }}
                        onKeyDown={(e) => {
                          if (showSuggestions && suggestions.length > 0) {
                            if (e.key === 'ArrowDown') {
                              e.preventDefault();
                              setActiveSuggestionIdx((prev) =>
                                prev < suggestions.length - 1 ? prev + 1 : 0
                              );
                              return;
                            }
                            if (e.key === 'ArrowUp') {
                              e.preventDefault();
                              setActiveSuggestionIdx((prev) =>
                                prev > 0 ? prev - 1 : suggestions.length - 1
                              );
                              return;
                            }
                            if (e.key === 'Enter' && activeSuggestionIdx >= 0) {
                              e.preventDefault();
                              const chosen = suggestions[activeSuggestionIdx];
                              setSearchQuery(chosen);
                              if (currentScreen.kind !== 'search') {
                                setNavStack([{ kind: 'search' }]);
                              }
                              void executeSearch(chosen);
                              return;
                            }
                          }
                          if (e.key === 'Escape') {
                            e.preventDefault();
                            if (showSuggestions) {
                              setShowSuggestions(false);
                            } else {
                              handleCloseHeaderSearch();
                            }
                          }
                        }}
                        placeholder={
                          searchSource === 'ytmusic'
                            ? 'Search songs, artists, albums...'
                            : 'Search YouTube videos, channels...'
                        }
                        aria-label="Search music"
                        className="w-full h-[44px] min-h-[44px] bg-white dark:bg-slate-900 border border-slate-400 dark:border-slate-700 rounded-2xl pl-10 pr-11 py-2 text-base font-medium text-slate-950 dark:text-white placeholder:text-slate-600 dark:placeholder:text-slate-400 focus:outline-none focus:border-blue-600 focus:ring-2 focus:ring-blue-100 transition-colors"
                      />
                      <div className="absolute inset-y-0 right-1 flex items-center">
                        <button
                          type="button"
                          data-testid="music-header-search-close-btn"
                          onMouseDown={(e) => e.preventDefault()}
                          onClick={handleCloseHeaderSearch}
                          className="w-9 h-9 flex items-center justify-center rounded-xl text-slate-600 dark:text-slate-300 hover:text-slate-900 dark:hover:text-white hover:bg-slate-200/70 dark:hover:bg-slate-700/70 transition-colors cursor-pointer touch-manipulation"
                          aria-label="Close search"
                        >
                          <X className="w-[18px] h-[18px] stroke-[2.25]" />
                        </button>
                      </div>
                    </form>

                    {showSuggestions && suggestions.length > 0 && (
                      <div
                        role="listbox"
                        aria-label="Search suggestions"
                        className="absolute left-0 right-0 top-full mt-1.5 z-50 rounded-2xl bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-700 shadow-xl overflow-hidden py-1"
                      >
                        {suggestions.map((suggestion, idx) => (
                          <button
                            key={`${suggestion}-${idx}`}
                            type="button"
                            role="option"
                            aria-selected={idx === activeSuggestionIdx}
                            onMouseDown={(e) => {
                              e.preventDefault();
                              setSearchQuery(suggestion);
                              if (currentScreen.kind !== 'search') {
                                setNavStack([{ kind: 'search' }]);
                              }
                              void executeSearch(suggestion);
                            }}
                            className={`w-full min-h-[42px] px-3.5 py-2 text-left text-sm flex items-center gap-2.5 transition-colors cursor-pointer ${
                              idx === activeSuggestionIdx
                                ? 'bg-indigo-50 dark:bg-indigo-950/60 text-indigo-700 dark:text-indigo-300 font-semibold'
                                : 'text-slate-700 dark:text-slate-200 hover:bg-slate-50 dark:hover:bg-slate-800/70'
                            }`}
                          >
                            <Search className="w-3.5 h-3.5 text-slate-400 shrink-0" />
                            <span className="truncate">{suggestion}</span>
                          </button>
                        ))}
                      </div>
                    )}
                  </motion.div>
                )}
              </AnimatePresence>
            </div>

            {/* Persistent Right Profile Avatar (remains visible and accessible while search bar expands) */}
            {onOpenSettings && (
              <button
                type="button"
                data-glass="profile-icon"
                data-testid="music-header-profile-avatar-btn"
                onClick={onOpenSettings}
                aria-label="Open Profile & Account Settings"
                title={
                  currentUser
                    ? `Profile: ${currentUser.user_metadata?.full_name || currentUser.email}`
                    : 'Profile & Account Settings'
                }
                className="relative z-30 w-[42px] h-[42px] min-w-[42px] min-h-[42px] flex items-center justify-center rounded-full transition-transform duration-150 hover:scale-105 active:scale-92 cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-blue-500 shrink-0"
              >
                {currentUser?.user_metadata?.avatar_url ? (
                  <img
                    src={currentUser.user_metadata.avatar_url}
                    alt={currentUser.user_metadata?.full_name || 'Profile'}
                    className="w-8 h-8 rounded-full object-cover"
                    referrerPolicy="no-referrer"
                  />
                ) : currentUser ? (
                  <span className="font-extrabold text-sm leading-none">
                    {(
                      (currentUser.user_metadata?.full_name || currentUser.email || 'U')[0] ||
                      'U'
                    ).toUpperCase()}
                  </span>
                ) : (
                  <User className="w-[18px] h-[18px] stroke-[2.2]" />
                )}
              </button>
            )}
          </div>
        </header>
      )}

      {/* Main Content */}
      <div
        ref={musicContentRef}
        className={isNowPlayingScreen ? 'w-full' : 'w-full max-w-6xl mx-auto px-3 sm:px-5 lg:px-8 space-y-6'}
      >
        {/* SCREEN 1: SEARCH RESULTS & HOME */}
        {currentScreen.kind === 'search' && (
          <div className="space-y-4">
            {(searchQuery.trim().length > 0 || Boolean(submittedQuery)) && (
              <div className="flex flex-wrap items-center justify-between gap-2">
                <div className="flex items-center gap-1.5 overflow-x-auto pb-0.5 no-scrollbar min-w-0 flex-1">
                  {activeFilters.map((f) => {
                    const selected = searchFilter === f.id;
                    return (
                      <button
                        key={f.id || 'all'}
                        type="button"
                        onClick={() => handleFilterChange(f.id)}
                        className={`min-h-[34px] px-3 py-1 rounded-lg text-xs font-bold whitespace-nowrap transition-colors cursor-pointer shrink-0 ${
                          selected
                            ? 'bg-slate-900 dark:bg-slate-100 text-white dark:text-slate-900'
                            : 'bg-white/80 dark:bg-slate-900/80 border border-slate-200/80 dark:border-slate-700/80 text-slate-600 dark:text-slate-300 hover:bg-slate-100 dark:hover:bg-slate-800'
                        }`}
                      >
                        {f.label}
                      </button>
                    );
                  })}
                </div>
                {submittedQuery && (
                  <div className="flex items-center gap-2.5 shrink-0">
                    <span className="text-xs font-medium text-slate-500 dark:text-slate-400 tabular-nums">
                      {searchLoading
                        ? 'Searching...'
                        : `${searchResults.length} result${searchResults.length === 1 ? '' : 's'}`}
                    </span>
                    <button
                      type="button"
                      onClick={handleCloseHeaderSearch}
                      className="text-xs font-bold text-indigo-600 dark:text-indigo-400 hover:underline cursor-pointer whitespace-nowrap"
                    >
                      Discover
                    </button>
                  </div>
                )}
              </div>
            )}

            {searchError && (
              <div className="rounded-2xl bg-rose-50 dark:bg-rose-950/50 border border-rose-200 dark:border-rose-800/60 p-4 flex items-center gap-3 text-rose-700 dark:text-rose-300 text-sm">
                <AlertCircle className="w-5 h-5 shrink-0" />
                <span className="flex-1">{searchError}</span>
                <button
                  type="button"
                  onClick={() =>
                    void executeSearch(submittedQuery || searchQuery, undefined, undefined, {
                      bypassCache: true,
                    })
                  }
                  className="px-3 py-1.5 rounded-lg bg-rose-600 text-white text-xs font-bold cursor-pointer"
                >
                  Retry
                </button>
              </div>
            )}

            {!submittedQuery && !searchLoading && (
              <div className="space-y-6">
                {/* Top Navigation: Horizontally Scrollable Mood & Activity Chips */}
                <nav aria-label="Mood and activity filters" className="-mx-1 px-1">
                  <div className="flex items-center gap-2 overflow-x-auto pb-1 no-scrollbar">
                    {HOME_MOOD_CHIPS.map((chip) => {
                      const active = selectedMood === chip.id;
                      return (
                        <button
                          key={chip.id}
                          type="button"
                          aria-pressed={active}
                          onClick={() => {
                            setOpenTrackMenuId(null);
                            setSelectedMood(chip.id);
                          }}
                          className={`min-h-[38px] px-3.5 py-1.5 rounded-xl text-xs sm:text-sm font-bold whitespace-nowrap shrink-0 transition-colors cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-indigo-500 ${
                            active
                              ? 'bg-slate-900 dark:bg-white text-white dark:text-slate-900 shadow-sm'
                              : 'bg-white/80 dark:bg-slate-900/80 border border-slate-200/80 dark:border-slate-700/80 text-slate-700 dark:text-slate-200 hover:bg-slate-100 dark:hover:bg-slate-800'
                          }`}
                        >
                          {chip.label}
                        </button>
                      );
                    })}
                  </div>
                </nav>

                {queueActionFeedback && (
                  <div
                    role="status"
                    className="rounded-xl bg-slate-900 dark:bg-slate-100 text-white dark:text-slate-900 px-3.5 py-2 text-xs font-bold flex items-center justify-between gap-2 shadow-sm"
                  >
                    <span className="truncate">{queueActionFeedback}</span>
                  </div>
                )}

                {recError && songMixes.length === 0 && homeSections.length === 0 && (
                  <div className="rounded-2xl bg-rose-50 dark:bg-rose-950/50 border border-rose-200 dark:border-rose-800/60 p-4 flex items-center gap-3 text-rose-700 dark:text-rose-300 text-sm">
                    <AlertCircle className="w-5 h-5 shrink-0" />
                    <span className="flex-1">{recError}</span>
                    <button
                      type="button"
                      onClick={() =>
                        void fetchInitialRecommendations(
                          searchSource,
                          activeTrack?.videoId || '',
                          selectedMood,
                          true
                        )
                      }
                      className="px-3 py-1.5 rounded-lg bg-rose-600 text-white text-xs font-bold cursor-pointer"
                    >
                      Retry
                    </button>
                  </div>
                )}

                {recLoadingInitial ? (
                  <div className="space-y-8" aria-live="polite">
                    <MetadataCardsSkeleton section="track" />
                    <div className="pt-7 border-t border-slate-200/80 dark:border-slate-800/80">
                      <SpotlightCardSkeleton />
                    </div>
                    <div className="pt-7 border-t border-slate-200/80 dark:border-slate-800/80">
                      <MetadataCardsSkeleton section="artist" />
                    </div>
                    <div className="pt-7 border-t border-slate-200/80 dark:border-slate-800/80 space-y-8">
                      <CategoryTrackListSkeleton rows={6} showAction />
                      <ArtistStripSkeleton count={6} />
                      <CategoryShelfSkeleton cards={5} showAction titleWidthClass="w-36" />
                    </div>
                  </div>
                ) : (
                  <div className="space-y-8">
                    {/* 1. Prominent Spotlight & Track Artist Section */}
                    {metadataTargetVideoId && (
                      <section
                        aria-label="Spotlight and Track Artist"
                        className="space-y-3"
                      >
                        <div className="flex items-center justify-between gap-2 px-0.5">
                          <h3 className="text-lg sm:text-xl font-black text-slate-900 dark:text-slate-100 tracking-tight truncate">
                            {metadataTarget?.isActiveTrack
                              ? 'Now Playing · Track & Artist'
                              : 'Spotlight & Track Artist'}
                          </h3>
                          {activeTrack && (
                            <button
                              type="button"
                              onClick={() =>
                                setNavStack((prev) => {
                                  const last = prev[prev.length - 1];
                                  if (last?.kind === 'now-playing') return prev;
                                  return [...prev, { kind: 'now-playing' }];
                                })
                              }
                              className="text-xs font-bold text-indigo-600 dark:text-indigo-400 hover:underline cursor-pointer whitespace-nowrap shrink-0"
                            >
                              Open player
                            </button>
                          )}
                        </div>

                        <MusicMetadataCards
                          metadata={resolvedMetadata}
                          loading={metadataLoading}
                          error={metadataError}
                          section="track"
                          contextLabel={
                            metadataTarget?.isActiveTrack ? 'Now Playing' : 'Spotlight Track'
                          }
                          activeVideoId={activeTrack?.videoId}
                          isPlaying={isPlaying}
                          streamQualityLabel={activeStreamQualityLabel}
                          onPlayTrack={handlePlayMetadataTrack}
                          onQueueTrack={handleQueueMetadataTrack}
                          onOpenArtist={(browseId, name) => void openArtist(browseId, name)}
                          onOpenAlbum={(browseId, title) => void openAlbum(browseId, title)}
                        />
                      </section>
                    )}

                    {/* 2. Featured Spotlight (Immediately below Spotlight & Track Artist, with distinct visual separation) */}
                    {discoverSpotlight && (
                      <section
                        aria-label={discoverSpotlight.eyebrow || 'Featured Spotlight'}
                        className={`space-y-3 ${
                          metadataTargetVideoId
                            ? 'pt-7 border-t border-slate-200/80 dark:border-slate-800/80'
                            : ''
                        }`}
                      >
                        <div className="flex items-center justify-between gap-2 px-0.5">
                          <h3 className="text-lg sm:text-xl font-black text-slate-900 dark:text-slate-100 tracking-tight truncate">
                            Featured Spotlight
                          </h3>
                          {discoverSpotlight.moodLabel &&
                            discoverSpotlight.moodLabel !== 'All' && (
                              <span className="text-xs font-semibold text-slate-500 dark:text-slate-400 shrink-0">
                                {discoverSpotlight.moodLabel}
                              </span>
                            )}
                        </div>

                        <div
                          data-prebuffer-vid={discoverSpotlight.track.videoId || undefined}
                          data-prebuffer-title={discoverSpotlight.track.title}
                          data-prebuffer-artist={
                            discoverSpotlight.track.artists.length > 0
                              ? getArtistDisplay(discoverSpotlight.track.artists)
                              : discoverSpotlight.track.subtitle || undefined
                          }
                          className="relative overflow-hidden rounded-3xl bg-slate-900 text-white border border-slate-800/90 shadow-lg p-5 sm:p-6 flex flex-col justify-between gap-5"
                        >
                          {discoverSpotlight.track.thumbnail && (
                            <img
                              src={discoverSpotlight.track.thumbnail}
                              alt=""
                              aria-hidden="true"
                              referrerPolicy="no-referrer"
                              className="pointer-events-none absolute inset-0 w-full h-full object-cover opacity-20 blur-2xl scale-110"
                            />
                          )}
                          <div
                            aria-hidden="true"
                            className="pointer-events-none absolute inset-0 bg-gradient-to-br from-slate-950/90 via-slate-900/80 to-indigo-950/85"
                          />

                          <div className="relative z-10 space-y-4">
                            <div className="flex items-center justify-between gap-2">
                              <p className="text-[11px] font-bold uppercase tracking-[0.14em] text-indigo-300 truncate">
                                {discoverSpotlight.eyebrow}
                              </p>
                              {discoverSpotlight.track.duration && (
                                <span className="text-[11px] font-semibold text-slate-300 tabular-nums shrink-0">
                                  {discoverSpotlight.track.duration}
                                </span>
                              )}
                            </div>

                            <div className="flex items-start gap-4">
                              <button
                                type="button"
                                onClick={() => {
                                  setOpenTrackMenuId(null);
                                  handlePlayDiscoveryItem(
                                    discoverSpotlight.track,
                                    songMixesQueue,
                                    true
                                  );
                                }}
                                aria-label={`Play ${discoverSpotlight.headline}`}
                                className="relative shrink-0 group cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-indigo-400 rounded-2xl"
                              >
                                <ArtworkImage
                                  src={discoverSpotlight.track.thumbnail}
                                  alt={discoverSpotlight.headline}
                                  shape="lg"
                                  sizeClass="w-24 h-24 sm:w-28 sm:h-28 shadow-xl"
                                  iconSizeClass="w-9 h-9"
                                />
                                <span className="absolute inset-0 rounded-2xl bg-slate-950/40 opacity-0 group-hover:opacity-100 transition-opacity flex items-center justify-center">
                                  {activeTrack?.videoId === discoverSpotlight.track.videoId &&
                                  isPlaying ? (
                                    <Pause className="w-7 h-7 text-white fill-current" />
                                  ) : (
                                    <Play className="w-7 h-7 text-white fill-current ml-0.5" />
                                  )}
                                </span>
                              </button>

                              <div className="min-w-0 flex-1 space-y-1.5">
                                <h4 className="text-xl sm:text-2xl font-black tracking-tight text-white leading-tight line-clamp-2 text-balance">
                                  {discoverSpotlight.headline}
                                </h4>

                                <div className="flex flex-wrap items-center gap-x-1.5 gap-y-0.5 text-xs sm:text-sm text-slate-200">
                                  {discoverSpotlight.track.artists.length > 0 ? (
                                    discoverSpotlight.track.artists.map((art, i, arr) => (
                                      <React.Fragment key={`${art.name}-${i}`}>
                                        {art.browseId ? (
                                          <button
                                            type="button"
                                            onClick={() =>
                                              void openArtist(art.browseId!, art.name)
                                            }
                                            className="font-semibold text-indigo-300 hover:text-indigo-200 hover:underline cursor-pointer"
                                          >
                                            {art.name}
                                          </button>
                                        ) : (
                                          <span className="font-semibold">{art.name}</span>
                                        )}
                                        {i < arr.length - 1 && <span>,</span>}
                                      </React.Fragment>
                                    ))
                                  ) : (
                                    <span className="font-semibold">
                                      {discoverSpotlight.track.subtitle || 'Featured mix'}
                                    </span>
                                  )}
                                </div>

                                {discoverSpotlight.track.album?.name && (
                                  <p className="text-xs text-slate-300/90 truncate">
                                    {discoverSpotlight.track.album.browseId ? (
                                      <button
                                        type="button"
                                        onClick={() =>
                                          void openAlbum(
                                            discoverSpotlight.track.album!.browseId!,
                                            discoverSpotlight.track.album!.name
                                          )
                                        }
                                        className="hover:underline cursor-pointer"
                                      >
                                        {discoverSpotlight.track.album.name}
                                      </button>
                                    ) : (
                                      discoverSpotlight.track.album.name
                                    )}
                                  </p>
                                )}
                              </div>
                            </div>

                            <p className="text-xs sm:text-[13px] leading-relaxed text-slate-300 line-clamp-2">
                              {discoverSpotlight.description}
                            </p>
                          </div>

                          <div className="relative z-10 flex flex-wrap items-center gap-2.5 pt-1">
                            <button
                              type="button"
                              onClick={() => {
                                setOpenTrackMenuId(null);
                                handlePlayDiscoveryItem(
                                  discoverSpotlight.track,
                                  songMixesQueue,
                                  true
                                );
                              }}
                              className="min-h-[44px] px-4 py-2 rounded-xl bg-white text-slate-950 hover:bg-slate-100 text-xs sm:text-sm font-extrabold inline-flex items-center gap-2 shadow-sm transition-all active:scale-95 cursor-pointer whitespace-nowrap"
                            >
                              {activeTrack?.videoId === discoverSpotlight.track.videoId &&
                              isPlaying ? (
                                <>
                                  <Pause className="w-4 h-4 fill-current" />
                                  <span>Pause</span>
                                </>
                              ) : (
                                <>
                                  <Play className="w-4 h-4 fill-current" />
                                  <span>Play Spotlight</span>
                                </>
                              )}
                            </button>

                            <button
                              type="button"
                              onClick={() => {
                                const track = searchItemToQueueTrack(discoverSpotlight.track);
                                if (track) {
                                  playTrackNext(track);
                                  showQueueNotice(
                                    `Playing "${discoverSpotlight.track.title}" next`
                                  );
                                }
                              }}
                              className="min-h-[44px] px-3.5 py-2 rounded-xl bg-white/10 hover:bg-white/15 border border-white/15 text-white text-xs sm:text-sm font-bold inline-flex items-center gap-1.5 transition-colors cursor-pointer whitespace-nowrap"
                            >
                              <ListPlus className="w-4 h-4 shrink-0" />
                              <span>Play next</span>
                            </button>
                          </div>
                        </div>
                      </section>
                    )}

                    {/* 3. Artist Information Card (Directly underneath Featured Spotlight, with distinct visual separation) */}
                    {metadataTargetVideoId && (
                      <section
                        aria-label="Artist Information"
                        className="space-y-3 pt-7 border-t border-slate-200/80 dark:border-slate-800/80"
                      >
                        <div className="flex items-center justify-between gap-2 px-0.5">
                          <h3 className="text-lg sm:text-xl font-black text-slate-900 dark:text-slate-100 tracking-tight truncate">
                            Artist Information
                          </h3>
                        </div>

                        <MusicMetadataCards
                          metadata={resolvedMetadata}
                          loading={metadataLoading}
                          error={metadataError}
                          section="artist"
                          activeVideoId={activeTrack?.videoId}
                          isPlaying={isPlaying}
                          streamQualityLabel={activeStreamQualityLabel}
                          onPlayTrack={handlePlayMetadataTrack}
                          onQueueTrack={handleQueueMetadataTrack}
                          onOpenArtist={(browseId, name) => void openArtist(browseId, name)}
                          onOpenAlbum={(browseId, title) => void openAlbum(browseId, title)}
                        />
                      </section>
                    )}

                    {/* 4. Initial Discovery Content (Song mixes, Artists to explore, and Category shelves) */}
                    {songMixes.length > 0 && (
                      <section
                        aria-label="Song mixes"
                        className="flex flex-col gap-3 pt-7 border-t border-slate-200/80 dark:border-slate-800/80"
                      >
                            <div className="flex items-center justify-between gap-2 px-0.5">
                              <div className="min-w-0">
                                <h3 className="text-lg sm:text-xl font-black text-slate-900 dark:text-slate-100 tracking-tight truncate">
                                  {selectedMood === 'all'
                                    ? 'Song mixes'
                                    : `${selectedMoodLabel} mixes`}
                                </h3>
                                {selectedLanguageLabels.length > 0 && (
                                  <p className="text-xs font-semibold text-indigo-600 dark:text-indigo-400 truncate">
                                    Prioritized: {selectedLanguageLabels.join(', ')}
                                  </p>
                                )}
                              </div>
                              <div className="flex items-center gap-1.5 shrink-0">
                                <button
                                  type="button"
                                  onClick={() => void handlePullToRefreshPrepend()}
                                  disabled={isPullRefreshingFeed}
                                  aria-label="Fetch new tracks to top"
                                  title="Fetch new tracks"
                                  className="min-w-[40px] min-h-[40px] rounded-xl text-slate-500 dark:text-slate-400 hover:bg-slate-200/70 dark:hover:bg-slate-800 disabled:opacity-60 flex items-center justify-center transition-colors cursor-pointer"
                                >
                                  <RefreshCw
                                    className={`w-4 h-4 ${isPullRefreshingFeed ? 'animate-spin text-indigo-600 dark:text-indigo-400' : ''}`}
                                  />
                                </button>
                                {songMixesQueue.length > 0 && (
                                  <button
                                    type="button"
                                    onClick={() => {
                                      setOpenTrackMenuId(null);
                                      void loadAndPlayTrack(
                                        songMixesQueue[0],
                                        songMixesQueue,
                                        0,
                                        true
                                      );
                                    }}
                                    className="min-h-[40px] px-3.5 py-1.5 rounded-xl bg-slate-900 dark:bg-white text-white dark:text-slate-900 hover:opacity-90 text-xs font-bold inline-flex items-center gap-1.5 shadow-sm transition-all active:scale-95 cursor-pointer whitespace-nowrap shrink-0"
                                  >
                                    <Play className="w-3.5 h-3.5 fill-current" />
                                    <span>Play all</span>
                                  </button>
                                )}
                              </div>
                            </div>

                            <div
                              data-glass="surface"
                              className="flex-1 bg-white/80 dark:bg-slate-900/80 rounded-2xl border border-slate-200/80 dark:border-slate-800 divide-y divide-slate-200/60 dark:divide-slate-800/80 shadow-sm"
                            >
                              {songMixes.map((item, idx) => {
                                const menuKey = item.videoId
                                  ? `mix-${item.videoId}`
                                  : `mix-fallback-${idx}`;
                                const isMenuOpen = openTrackMenuId === menuKey;
                                const isCurrent = Boolean(
                                  item.videoId && activeTrack?.videoId === item.videoId
                                );
                                const artistText =
                                  item.artists.length > 0
                                    ? getArtistDisplay(item.artists)
                                    : item.subtitle || 'Music';
                                const streamMeta = [
                                  artistText,
                                  item.album?.name,
                                  item.views || item.duration,
                                ]
                                  .filter((p, i, arr) => Boolean(p) && arr.indexOf(p) === i)
                                  .join(' · ');
                                const rowRadiusClass =
                                  idx === 0 && songMixes.length === 1
                                    ? 'rounded-2xl'
                                    : idx === 0
                                      ? 'rounded-t-2xl'
                                      : idx === songMixes.length - 1
                                        ? 'rounded-b-2xl'
                                        : '';

                                return (
                                  <div
                                    key={menuKey}
                                    data-prebuffer-vid={item.videoId || undefined}
                                    data-prebuffer-title={item.title}
                                    data-prebuffer-artist={artistText}
                                    className={`relative flex items-center gap-3 px-3.5 py-2.5 sm:px-4 transition-colors ${rowRadiusClass} ${
                                      isCurrent
                                        ? 'bg-indigo-50/80 dark:bg-indigo-950/40'
                                        : 'hover:bg-slate-50/90 dark:hover:bg-slate-800/50'
                                    }`}
                                  >
                                    <button
                                      type="button"
                                      onClick={() => {
                                        setOpenTrackMenuId(null);
                                        handlePlayDiscoveryItem(item, songMixesQueue, true);
                                      }}
                                      className="flex items-center gap-3 min-w-0 flex-1 text-left cursor-pointer"
                                    >
                                      <div className="relative shrink-0">
                                        <ArtworkImage
                                          src={item.thumbnail}
                                          alt={item.title}
                                          sizeClass="w-12 h-12"
                                        />
                                        <span
                                          className={`absolute inset-0 rounded-xl flex items-center justify-center transition-opacity ${
                                            isCurrent
                                              ? 'bg-indigo-600/75 opacity-100 text-white'
                                              : 'bg-slate-950/45 opacity-0 hover:opacity-100 text-white'
                                          }`}
                                        >
                                          {isCurrent && isPlaying ? (
                                            <Pause className="w-4 h-4" />
                                          ) : (
                                            <Play className="w-4 h-4 fill-current" />
                                          )}
                                        </span>
                                      </div>

                                      <div className="min-w-0 flex-1">
                                        <p
                                          className={`text-sm sm:text-[15px] font-bold truncate ${
                                            isCurrent
                                              ? 'text-indigo-700 dark:text-indigo-300'
                                              : 'text-slate-900 dark:text-slate-100'
                                          }`}
                                        >
                                          {item.title}
                                        </p>
                                        <p className="text-xs sm:text-[13px] text-slate-500 dark:text-slate-400 truncate mt-0.5">
                                          {streamMeta}
                                        </p>
                                      </div>
                                    </button>

                                    <div
                                      className="relative shrink-0"
                                      data-track-menu-root="true"
                                    >
                                      <button
                                        type="button"
                                        aria-haspopup="menu"
                                        aria-expanded={isMenuOpen}
                                        aria-label={`More options for ${item.title}`}
                                        onClick={(e) => {
                                          e.stopPropagation();
                                          setOpenTrackMenuId((prev) =>
                                            prev === menuKey ? null : menuKey
                                          );
                                        }}
                                        className="min-w-[44px] min-h-[44px] rounded-xl flex items-center justify-center text-slate-500 dark:text-slate-400 hover:text-slate-900 dark:hover:text-slate-100 hover:bg-slate-200/70 dark:hover:bg-slate-800 transition-colors cursor-pointer"
                                      >
                                        <MoreVertical className="w-4 h-4" />
                                      </button>

                                      {isMenuOpen && (
                                        <div
                                          role="menu"
                                          aria-label={`Track actions for ${item.title}`}
                                          className={`absolute right-0 z-50 w-48 rounded-2xl bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-700 shadow-2xl py-1.5 ${
                                            idx >= songMixes.length - 2 && songMixes.length > 2
                                              ? 'bottom-full mb-1.5'
                                              : 'top-full mt-1.5'
                                          }`}
                                        >
                                          <button
                                            type="button"
                                            role="menuitem"
                                            onClick={() => {
                                              setOpenTrackMenuId(null);
                                              handlePlayDiscoveryItem(item, songMixesQueue, true);
                                            }}
                                            className="w-full min-h-[40px] px-3.5 py-2 text-left text-xs sm:text-sm font-semibold text-slate-800 dark:text-slate-100 hover:bg-slate-100 dark:hover:bg-slate-800 flex items-center gap-2.5 cursor-pointer"
                                          >
                                            <Play className="w-4 h-4 text-indigo-600 dark:text-indigo-400 shrink-0" />
                                            <span>Play now</span>
                                          </button>
                                          <button
                                            type="button"
                                            role="menuitem"
                                            onClick={() => {
                                              const track = searchItemToQueueTrack(item);
                                              setOpenTrackMenuId(null);
                                              if (track) {
                                                playTrackNext(track);
                                                showQueueNotice(`Playing "${item.title}" next`);
                                              }
                                            }}
                                            className="w-full min-h-[40px] px-3.5 py-2 text-left text-xs sm:text-sm font-semibold text-slate-800 dark:text-slate-100 hover:bg-slate-100 dark:hover:bg-slate-800 flex items-center gap-2.5 cursor-pointer"
                                          >
                                            <ListMusic className="w-4 h-4 text-slate-500 shrink-0" />
                                            <span>Play next</span>
                                          </button>
                                          <button
                                            type="button"
                                            role="menuitem"
                                            onClick={() => {
                                              const track = searchItemToQueueTrack(item);
                                              setOpenTrackMenuId(null);
                                              if (track) {
                                                addTrackToQueue(track);
                                                showQueueNotice(`Added "${item.title}" to queue`);
                                              }
                                            }}
                                            className="w-full min-h-[40px] px-3.5 py-2 text-left text-xs sm:text-sm font-semibold text-slate-800 dark:text-slate-100 hover:bg-slate-100 dark:hover:bg-slate-800 flex items-center gap-2.5 cursor-pointer"
                                          >
                                            <ListPlus className="w-4 h-4 text-slate-500 shrink-0" />
                                            <span>Add to queue</span>
                                          </button>
                                          {item.artists[0]?.browseId && (
                                            <button
                                              type="button"
                                              role="menuitem"
                                              onClick={() => {
                                                setOpenTrackMenuId(null);
                                                void openArtist(
                                                  item.artists[0].browseId!,
                                                  item.artists[0].name
                                                );
                                              }}
                                              className="w-full min-h-[40px] px-3.5 py-2 text-left text-xs sm:text-sm font-semibold text-slate-800 dark:text-slate-100 hover:bg-slate-100 dark:hover:bg-slate-800 flex items-center gap-2.5 cursor-pointer"
                                            >
                                              <User className="w-4 h-4 text-slate-500 shrink-0" />
                                              <span>Go to artist</span>
                                            </button>
                                          )}
                                          {item.album?.browseId && (
                                            <button
                                              type="button"
                                              role="menuitem"
                                              onClick={() => {
                                                setOpenTrackMenuId(null);
                                                void openAlbum(
                                                  item.album!.browseId!,
                                                  item.album!.name
                                                );
                                              }}
                                              className="w-full min-h-[40px] px-3.5 py-2 text-left text-xs sm:text-sm font-semibold text-slate-800 dark:text-slate-100 hover:bg-slate-100 dark:hover:bg-slate-800 flex items-center gap-2.5 cursor-pointer"
                                            >
                                              <Disc className="w-4 h-4 text-slate-500 shrink-0" />
                                              <span>Go to album</span>
                                            </button>
                                          )}
                                        </div>
                                      )}
                                    </div>
                                  </div>
                                );
                              })}
                            </div>
                      </section>
                    )}

                    {/* 5. Artists to Explore (Circular Editorial Strip) */}
                    {featuredArtists.length > 0 && (
                      <ProgressiveCategorySection
                        eager={false}
                        resetKey={`${discoveryFeedKey}|featured-artists`}
                        skeleton={<ArtistStripSkeleton count={6} />}
                      >
                        <section aria-label="Artists to explore" className="space-y-3">
                          <div className="flex items-center justify-between gap-2 px-0.5">
                            <h3 className="text-lg sm:text-xl font-black text-slate-900 dark:text-slate-100 tracking-tight truncate">
                              Artists to explore
                            </h3>
                          </div>
                          <div className="flex gap-4 overflow-x-auto pb-2 snap-x snap-mandatory no-scrollbar">
                            {featuredArtists.map((artist, idx) => (
                              <button
                                key={`${artist.browseId || artist.title}-${idx}`}
                                type="button"
                                onClick={() => {
                                  if (artist.browseId) {
                                    void openArtist(artist.browseId, artist.title);
                                  }
                                }}
                                className="snap-start w-[112px] sm:w-[126px] shrink-0 flex flex-col items-center text-center group cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-indigo-500 rounded-2xl p-1"
                              >
                                <ArtworkImage
                                  src={artist.thumbnail}
                                  alt={artist.title}
                                  shape="circle"
                                  sizeClass="w-24 h-24 sm:w-28 sm:h-28 shadow-sm transition-transform duration-200 group-hover:scale-[1.03]"
                                  iconSizeClass="w-8 h-8"
                                />
                                <p className="mt-2.5 text-xs sm:text-[13px] font-bold text-slate-900 dark:text-slate-100 truncate w-full group-hover:text-indigo-600 dark:group-hover:text-indigo-400 transition-colors">
                                  {artist.title}
                                </p>
                                {artist.subtitle && (
                                  <p className="text-[11px] text-slate-500 dark:text-slate-400 truncate w-full mt-0.5">
                                    {artist.subtitle}
                                  </p>
                                )}
                              </button>
                            ))}
                          </div>
                        </section>
                      </ProgressiveCategorySection>
                    )}

                    {/* 6. Initial Horizontal Card Sections */}
                    {homeSections.map((section, sectionIdx) => {
                      const shelfQueue = section.items
                        .map(searchItemToQueueTrack)
                        .filter((t): t is QueueTrack => t !== null);
                      const isEagerShelf = sectionIdx === 0;

                      return (
                        <ProgressiveCategorySection
                          key={section.id}
                          eager={isEagerShelf}
                          resetKey={`${discoveryFeedKey}|${section.id}`}
                          skeleton={
                            <CategoryShelfSkeleton
                              cards={Math.min(5, Math.max(4, section.items.length))}
                              showAction={section.id !== 'from-community'}
                              titleWidthClass={sectionIdx % 2 === 0 ? 'w-36' : 'w-44'}
                            />
                          }
                        >
                          <section
                            aria-label={section.title}
                            className="space-y-3"
                          >
                            <div className="flex items-center justify-between gap-2 px-0.5">
                              <h3 className="text-lg sm:text-xl font-black text-slate-900 dark:text-slate-100 tracking-tight truncate">
                                {section.title}
                              </h3>
                              {shelfQueue.length > 0 && section.id !== 'from-community' && (
                                <button
                                  type="button"
                                  onClick={() =>
                                    void loadAndPlayTrack(shelfQueue[0], shelfQueue, 0, true)
                                  }
                                  className="min-h-[34px] px-3 py-1 rounded-full border border-slate-200/90 dark:border-slate-700/80 bg-white/70 dark:bg-slate-900/75 hover:bg-slate-100 dark:hover:bg-slate-800 text-xs font-bold text-slate-700 dark:text-slate-200 transition-colors cursor-pointer whitespace-nowrap shrink-0"
                                >
                                  Play all
                                </button>
                              )}
                            </div>

                            <div className="flex gap-3.5 overflow-x-auto pb-2 snap-x snap-mandatory no-scrollbar">
                              {section.items.map((item, idx) => {
                                const isPlaylistCard =
                                  item.type === 'playlist' &&
                                  Boolean(item.playlistId || item.browseId);
                                const isAlbumCard =
                                  item.type === 'album' && Boolean(item.browseId);
                                const isCurrent = Boolean(
                                  !isPlaylistCard &&
                                    !isAlbumCard &&
                                    item.videoId &&
                                    activeTrack?.videoId === item.videoId
                                );
                                const subline =
                                  item.artists.length > 0
                                    ? getArtistDisplay(item.artists)
                                    : item.subtitle || item.trackCount || '';

                                return (
                                  <button
                                    key={`${section.id}-${item.videoId || item.playlistId || item.browseId || idx}-${idx}`}
                                    type="button"
                                    data-prebuffer-vid={
                                      !isPlaylistCard && !isAlbumCard && item.videoId
                                        ? item.videoId
                                        : undefined
                                    }
                                    data-prebuffer-title={item.title}
                                    data-prebuffer-artist={subline || undefined}
                                    onClick={() => {
                                      setOpenTrackMenuId(null);
                                      if (isPlaylistCard) {
                                        const pid = item.playlistId || item.browseId!;
                                        void openPlaylist(pid, item.title);
                                        return;
                                      }
                                      if (isAlbumCard) {
                                        void openAlbum(item.browseId!, item.title);
                                        return;
                                      }
                                      handlePlayDiscoveryItem(item, shelfQueue, true);
                                    }}
                                    className="snap-start w-[144px] sm:w-[164px] shrink-0 text-left group cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-indigo-500 rounded-2xl"
                                  >
                                    <div className="relative w-full aspect-square rounded-2xl overflow-hidden bg-slate-200 dark:bg-slate-800 border border-slate-200/70 dark:border-slate-700/60 shadow-sm">
                                      <ArtworkImage
                                        src={item.thumbnail}
                                        alt={item.title}
                                        shape="lg"
                                        sizeClass="w-full h-full"
                                        iconSizeClass="w-8 h-8"
                                      />
                                      <span
                                        className={`absolute bottom-2 right-2 w-9 h-9 rounded-full shadow-md flex items-center justify-center transition-all ${
                                          isCurrent
                                            ? 'bg-indigo-600 text-white opacity-100 scale-100'
                                            : 'bg-slate-900/85 text-white opacity-0 group-hover:opacity-100 group-focus-visible:opacity-100 scale-95 group-hover:scale-100'
                                        }`}
                                        aria-hidden="true"
                                      >
                                        {isPlaylistCard || isAlbumCard ? (
                                          <ChevronRight className="w-4 h-4" />
                                        ) : isCurrent && isPlaying ? (
                                          <Pause className="w-4 h-4 fill-current" />
                                        ) : (
                                          <Play className="w-4 h-4 fill-current ml-0.5" />
                                        )}
                                      </span>
                                    </div>

                                    <p
                                      className={`mt-2 text-[13.5px] sm:text-sm font-bold leading-snug line-clamp-2 ${
                                        isCurrent
                                          ? 'text-indigo-700 dark:text-indigo-300'
                                          : 'text-slate-900 dark:text-slate-100'
                                      }`}
                                    >
                                      {item.title}
                                    </p>
                                    {subline && (
                                      <p className="text-xs text-slate-500 dark:text-slate-400 truncate mt-0.5">
                                        {subline}
                                      </p>
                                    )}
                                  </button>
                                );
                              })}
                            </div>
                          </section>
                        </ProgressiveCategorySection>
                      );
                    })}

                    {/* 7. Paginated Mix Batches (appended only when user clicks "See More") */}
                    {recBatches.length > 0 && (
                      <section
                        aria-label="More mixes"
                        className="space-y-5 pt-7 border-t border-slate-200/80 dark:border-slate-800/80"
                      >
                        {recBatches.map((batch) => (
                          <div key={`rec-batch-${batch.page}`} className="space-y-2.5">
                            <p className="text-xs font-bold text-slate-500 dark:text-slate-400 px-1">
                              {batch.label}
                            </p>
                            <div
                              data-glass="surface"
                              className="bg-white/75 dark:bg-slate-900/80 rounded-2xl border border-white/80 dark:border-slate-700/70 divide-y divide-slate-200/60 dark:divide-slate-800/80 overflow-hidden"
                            >
                              {batch.items.map((item, idx) => {
                                const isCurrent = Boolean(
                                  item.videoId && activeTrack?.videoId === item.videoId
                                );
                                const metaParts = [
                                  item.artists.length > 0
                                    ? getArtistDisplay(item.artists)
                                    : item.subtitle,
                                  item.album?.name,
                                  item.views || item.duration,
                                ].filter((p, i, arr) => Boolean(p) && arr.indexOf(p) === i);

                                return (
                                  <div
                                    key={`rec-${batch.page}-${item.videoId || idx}`}
                                    data-prebuffer-vid={item.videoId || undefined}
                                    data-prebuffer-title={item.title}
                                    data-prebuffer-artist={
                                      item.artists.length > 0
                                        ? getArtistDisplay(item.artists)
                                        : item.subtitle || undefined
                                    }
                                    className={`flex items-center gap-3 px-3.5 py-2.5 sm:px-4 transition-colors ${
                                      isCurrent
                                        ? 'bg-indigo-50/80 dark:bg-indigo-950/40'
                                        : 'hover:bg-slate-50/90 dark:hover:bg-slate-800/50'
                                    }`}
                                  >
                                    <button
                                      type="button"
                                      onClick={() =>
                                        handlePlayDiscoveryItem(item, recommendedQueue, true)
                                      }
                                      className="flex items-center gap-3 min-w-0 flex-1 text-left cursor-pointer"
                                    >
                                      <ArtworkImage
                                        src={item.thumbnail}
                                        alt={item.title}
                                        sizeClass="w-12 h-12"
                                      />
                                      <div className="min-w-0 flex-1">
                                        <p
                                          className={`text-sm sm:text-[15px] font-bold truncate ${
                                            isCurrent
                                              ? 'text-indigo-700 dark:text-indigo-300'
                                              : 'text-slate-900 dark:text-slate-100'
                                          }`}
                                        >
                                          {item.title}
                                        </p>
                                        <p className="text-xs sm:text-[13px] text-slate-500 dark:text-slate-400 truncate mt-0.5">
                                          {metaParts.join(' · ')}
                                        </p>
                                      </div>
                                    </button>

                                    <button
                                      type="button"
                                      onClick={() =>
                                        handlePlayDiscoveryItem(item, recommendedQueue, false)
                                      }
                                      aria-label={
                                        isCurrent && isPlaying
                                          ? `Pause ${item.title}`
                                          : `Play ${item.title}`
                                      }
                                      className="min-w-[44px] min-h-[44px] rounded-xl flex items-center justify-center text-slate-500 dark:text-slate-400 hover:text-indigo-600 dark:hover:text-indigo-300 hover:bg-indigo-50/70 dark:hover:bg-indigo-950/50 transition-colors cursor-pointer shrink-0"
                                    >
                                      {isCurrent && isPlaying ? (
                                        <Pause className="w-4 h-4" />
                                      ) : (
                                        <Play className="w-4 h-4 fill-current" />
                                      )}
                                    </button>
                                  </div>
                                );
                              })}
                            </div>
                          </div>
                        ))}
                      </section>
                    )}

                    {/* 8. Explicit Pagination Controls ("See More" replaces infinite scroll) */}
                    <div className="pt-4 pb-2 space-y-4">
                      {recLoadingMore && (
                        <CategoryTrackListSkeleton rows={4} showAction={false} compactHeader />
                      )}

                      {recError &&
                        (songMixes.length > 0 || recBatches.length > 0 || Boolean(discoverSpotlight)) &&
                        !recLoadingMore && (
                          <div className="flex items-center justify-center gap-2.5 text-xs text-rose-600 dark:text-rose-400">
                            <span>{recError}</span>
                            <button
                              type="button"
                              onClick={() => void loadMoreRecommendations()}
                              className="min-h-[36px] px-3 py-1.5 rounded-xl bg-rose-600 hover:bg-rose-700 text-white font-bold cursor-pointer transition-colors"
                            >
                              Retry
                            </button>
                          </div>
                        )}

                      {recHasMore && !recError && (
                        <div className="flex justify-center pt-1">
                          <button
                            type="button"
                            disabled={recLoadingMore}
                            onClick={() => void loadMoreRecommendations()}
                            className="min-h-[44px] px-7 py-2.5 rounded-xl bg-slate-900 dark:bg-white text-white dark:text-slate-900 hover:opacity-90 disabled:opacity-60 text-sm font-bold inline-flex items-center justify-center gap-2 shadow-sm transition-all active:scale-[0.98] cursor-pointer whitespace-nowrap focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-indigo-500"
                          >
                            {recLoadingMore ? (
                              <>
                                <Loader2 className="w-4 h-4 animate-spin shrink-0" />
                                <span>Loading...</span>
                              </>
                            ) : (
                              <span>See More</span>
                            )}
                          </button>
                        </div>
                      )}

                      {!recHasMore && recBatches.length > 0 && !recLoadingMore && (
                        <p className="text-center text-xs font-medium text-slate-400 dark:text-slate-500">
                          No more mixes to load
                        </p>
                      )}
                    </div>
                  </div>
                )}
              </div>
            )}

            {searchLoading && (
              <div className="space-y-2.5">
                {Array.from({ length: 6 }).map((_, idx) => (
                  <div
                    key={idx}
                    className="h-[68px] rounded-2xl bg-white/60 dark:bg-slate-900/60 border border-slate-200/60 dark:border-slate-800 animate-pulse"
                  />
                ))}
              </div>
            )}

            {!searchLoading && submittedQuery && searchResults.length === 0 && !searchError && (
              <div
                data-glass="surface"
                className="bg-white/70 dark:bg-slate-900/75 rounded-2xl border border-white/80 dark:border-slate-700/70 p-8 text-center space-y-2"
              >
                <p className="text-base font-bold text-slate-800 dark:text-slate-200">
                  No results found for &ldquo;{submittedQuery}&rdquo;
                </p>
                <p className="text-sm text-slate-500 dark:text-slate-400">
                  Try another search term, clear the filter, or switch between YouTube Music and YouTube.
                </p>
              </div>
            )}

            {!searchLoading && searchResults.length > 0 && (
              <div
                data-glass="surface"
                className="bg-white/75 dark:bg-slate-900/80 rounded-2xl border border-white/80 dark:border-slate-700/70 divide-y divide-slate-200/60 dark:divide-slate-800/80 overflow-hidden"
              >
                {searchResults.map((item, idx) => {
                  const isPlayable = Boolean(
                    (item.type === 'song' || item.type === 'video') && item.videoId
                  );
                  const isCurrent = isPlayable && activeTrack?.videoId === item.videoId;
                  const metaParts = [
                    item.type.charAt(0).toUpperCase() + item.type.slice(1),
                    item.artists.length > 0 ? getArtistDisplay(item.artists) : item.subtitle,
                    item.album?.name,
                    item.year,
                    item.trackCount,
                    item.views,
                  ].filter((p, i, arr) => Boolean(p) && arr.indexOf(p) === i);

                  return (
                    <div
                      key={`${item.type}-${item.videoId || item.browseId || item.playlistId || idx}-${idx}`}
                      data-prebuffer-vid={isPlayable ? item.videoId : undefined}
                      data-prebuffer-title={isPlayable ? item.title : undefined}
                      data-prebuffer-artist={
                        isPlayable
                          ? item.artists.length > 0
                            ? getArtistDisplay(item.artists)
                            : item.subtitle || undefined
                          : undefined
                      }
                      className={`flex items-center gap-3 px-3.5 py-3 sm:px-4 transition-colors ${
                        isCurrent
                          ? 'bg-indigo-50/80 dark:bg-indigo-950/40'
                          : 'hover:bg-slate-50/90 dark:hover:bg-slate-800/50'
                      }`}
                    >
                      <button
                        type="button"
                        onClick={() => handleSelectSearchItem(item)}
                        className="flex items-center gap-3 min-w-0 flex-1 text-left cursor-pointer"
                      >
                        <div className="relative shrink-0">
                          <ArtworkImage
                            src={item.thumbnail}
                            alt={item.title}
                            shape={item.type === 'artist' ? 'circle' : 'rounded'}
                            sizeClass="w-12 h-12"
                          />
                          {isPlayable && (
                            <span
                              className={`absolute inset-0 rounded-xl flex items-center justify-center transition-opacity ${
                                isCurrent
                                  ? 'bg-indigo-600/70 opacity-100 text-white'
                                  : 'bg-slate-950/45 opacity-0 hover:opacity-100 text-white'
                              }`}
                            >
                              {isCurrent && isPlaying ? (
                                <Pause className="w-5 h-5" />
                              ) : (
                                <Play className="w-5 h-5 fill-current" />
                              )}
                            </span>
                          )}
                        </div>

                        <div className="min-w-0 flex-1">
                          <p
                            className={`text-sm sm:text-[15px] font-bold truncate ${
                              isCurrent
                                ? 'text-indigo-700 dark:text-indigo-300'
                                : 'text-slate-900 dark:text-slate-100'
                            }`}
                          >
                            {item.title}
                          </p>
                          <p className="text-xs sm:text-[13px] text-slate-500 dark:text-slate-400 truncate mt-0.5">
                            {metaParts.join(' · ')}
                          </p>
                        </div>
                      </button>

                      <div className="flex items-center gap-1.5 shrink-0">
                        {item.duration && (
                          <span className="text-xs font-medium text-slate-500 dark:text-slate-400 tabular-nums hidden sm:inline pr-1">
                            {item.duration}
                          </span>
                        )}
                        {isPlayable && item.artists[0]?.browseId && (
                          <button
                            type="button"
                            onClick={() =>
                              void openArtist(item.artists[0].browseId!, item.artists[0].name)
                            }
                            title={`Open artist: ${item.artists[0].name}`}
                            className="hidden md:inline-flex min-h-[34px] px-2.5 rounded-lg text-xs font-semibold text-slate-600 dark:text-slate-300 hover:bg-slate-200/70 dark:hover:bg-slate-700/70 transition-colors cursor-pointer"
                          >
                            Artist
                          </button>
                        )}
                        {isPlayable && item.album?.browseId && (
                          <button
                            type="button"
                            onClick={() => void openAlbum(item.album!.browseId!, item.album!.name)}
                            title={`Open album: ${item.album.name}`}
                            className="hidden md:inline-flex min-h-[34px] px-2.5 rounded-lg text-xs font-semibold text-slate-600 dark:text-slate-300 hover:bg-slate-200/70 dark:hover:bg-slate-700/70 transition-colors cursor-pointer"
                          >
                            Album
                          </button>
                        )}
                        <button
                          type="button"
                          onClick={() => handleSelectSearchItem(item)}
                          aria-label={isPlayable ? `Play ${item.title}` : `Open ${item.title}`}
                          className="min-w-[40px] min-h-[40px] rounded-xl flex items-center justify-center text-slate-500 dark:text-slate-400 hover:text-indigo-600 dark:hover:text-indigo-300 hover:bg-indigo-50/70 dark:hover:bg-indigo-950/50 transition-colors cursor-pointer"
                        >
                          {isPlayable ? (
                            isCurrent && isPlaying ? (
                              <Pause className="w-4 h-4" />
                            ) : (
                              <Play className="w-4 h-4 fill-current" />
                            )
                          ) : (
                            <ChevronRight className="w-5 h-5" />
                          )}
                        </button>
                      </div>
                    </div>
                  );
                })}
              </div>
            )}
          </div>
        )}

        {/* SCREEN 2: FIXED FULL-SCREEN NOW PLAYING + SLIDE-UP PANELS (LYRICS / ARTIST & ALBUMS / UP NEXT) */}
        {isNowPlayingScreen &&
          activeTrack &&
          isActive &&
          typeof document !== 'undefined' &&
          createPortal(
            <>
              <div
                role="region"
                aria-label="Now Playing"
                className="fixed inset-0 z-50 h-[100dvh] w-screen overflow-hidden flex flex-col bg-gradient-to-b from-slate-50 via-white to-slate-100 dark:from-slate-950 dark:via-slate-950 dark:to-slate-900 text-slate-900 dark:text-slate-100"
              >
                {/* Compact Full-Screen Player Top Row (Back + Title + Top-Right Audio Quality Selector) */}
                <div className="shrink-0 w-full max-w-2xl mx-auto px-4 sm:px-6 pt-[max(0.75rem,env(safe-area-inset-top))] pb-1 flex items-center justify-between gap-3">
                  <button
                    type="button"
                    onClick={handleHeaderBack}
                    aria-label="Back from Now Playing"
                    title="Back"
                    className="min-w-[44px] min-h-[44px] rounded-2xl bg-slate-100/90 dark:bg-slate-800/80 hover:bg-slate-200/80 dark:hover:bg-slate-800 text-slate-800 dark:text-slate-100 flex items-center justify-center transition-colors cursor-pointer shrink-0 active:scale-95 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-indigo-500"
                  >
                    <ArrowLeft className="w-5 h-5" />
                  </button>

                  <h2 className="text-sm sm:text-base font-extrabold tracking-tight text-slate-800 dark:text-slate-100 truncate">
                    Now Playing
                  </h2>

                  {activeEngine === 'audio' && streamData && streamData.streams.length > 1 ? (
                    <select
                      aria-label="Audio quality"
                      value={selectedStreamIdx}
                      onChange={(e) => selectStreamIndex(Number(e.target.value))}
                      className="h-8 max-w-[104px] px-2 py-0.5 rounded-lg bg-slate-100/90 dark:bg-slate-800/90 border border-slate-200/80 dark:border-slate-700/80 text-[11px] font-bold text-slate-700 dark:text-slate-200 cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-indigo-500 transition-colors shrink-0"
                    >
                      {streamData.streams.map((opt, idx) => (
                        <option key={`${opt.url}-${idx}`} value={idx}>
                          {opt.bitrate ? formatBitrate(opt.bitrate) : opt.audioQuality}
                        </option>
                      ))}
                    </select>
                  ) : (
                    <div className="w-11 shrink-0" aria-hidden="true" />
                  )}
                </div>

                {/* Full-Screen Main Player Body */}
                <div className="flex-1 min-h-0 w-full max-w-xl mx-auto px-5 sm:px-8 pt-2 pb-[max(1.25rem,env(safe-area-inset-bottom))] flex flex-col justify-between gap-4">
                  {/* Center Hero: Artwork + Track Metadata + Playback Error Banner */}
                  <div className="flex-1 min-h-0 flex flex-col items-center justify-center text-center gap-4 sm:gap-5">
                    <ArtworkImage
                      src={songDetails?.thumbnail || activeTrack.thumbnail}
                      alt={activeTrack.title}
                      shape="lg"
                      sizeClass="w-[min(60vw,248px)] h-[min(60vw,248px)] sm:w-64 sm:h-64 md:w-72 md:h-72 shadow-xl"
                      iconSizeClass="w-16 h-16"
                    />

                    <div className="w-full space-y-1.5">
                      <h3 className="text-xl sm:text-2xl font-black text-slate-900 dark:text-slate-100 leading-tight line-clamp-2 text-balance">
                        {songDetails?.title || activeTrack.title}
                      </h3>

                      <div className="flex flex-wrap items-center justify-center gap-x-1.5 gap-y-1 text-sm text-slate-600 dark:text-slate-300">
                        {(songDetails?.artists?.length ? songDetails.artists : activeTrack.artists)
                          .length > 0 ? (
                          (songDetails?.artists?.length
                            ? songDetails.artists
                            : activeTrack.artists
                          ).map((art, i, arr) => (
                            <React.Fragment key={`${art.name}-${i}`}>
                              {art.browseId ? (
                                <button
                                  type="button"
                                  onClick={() => void openArtist(art.browseId!, art.name)}
                                  className="font-semibold text-indigo-600 dark:text-indigo-400 hover:underline cursor-pointer"
                                >
                                  {art.name}
                                </button>
                              ) : (
                                <span className="font-semibold">{art.name}</span>
                              )}
                              {i < arr.length - 1 && <span>,</span>}
                            </React.Fragment>
                          ))
                        ) : (
                          <span className="font-semibold">{activeTrack.artist}</span>
                        )}
                      </div>

                      {(songDetails?.album || activeTrack.album) && (
                        <div className="text-xs text-slate-500 dark:text-slate-400 flex items-center justify-center gap-1.5">
                          <Disc3 className="w-3.5 h-3.5 shrink-0" />
                          {songDetails?.album?.browseId || activeTrack.album?.browseId ? (
                            <button
                              type="button"
                              onClick={() =>
                                void openAlbum(
                                  (songDetails?.album?.browseId || activeTrack.album?.browseId)!,
                                  songDetails?.album?.name || activeTrack.album?.name
                                )
                              }
                              className="hover:underline font-medium text-slate-700 dark:text-slate-300 cursor-pointer truncate max-w-[260px]"
                            >
                              {songDetails?.album?.name || activeTrack.album?.name}
                            </button>
                          ) : (
                            <span className="truncate max-w-[260px]">
                              {songDetails?.album?.name || activeTrack.album?.name}
                            </span>
                          )}
                        </div>
                      )}
                    </div>

                    {playbackError && (
                      <div
                        role="alert"
                        className={`w-full rounded-xl border p-3 flex flex-wrap items-center gap-2.5 text-xs text-left ${
                          playbackError.code === 'AUTOPLAY_BLOCKED'
                            ? 'bg-amber-50 dark:bg-amber-950/40 border-amber-200 dark:border-amber-800/60 text-amber-800 dark:text-amber-200'
                            : 'bg-rose-50 dark:bg-rose-950/50 border-rose-200 dark:border-rose-800/60 text-rose-700 dark:text-rose-300'
                        }`}
                      >
                        <AlertCircle className="w-4 h-4 shrink-0" />
                        <span className="flex-1 min-w-[150px] font-medium">
                          {playbackError.message}
                        </span>
                        <div className="flex items-center gap-1.5 shrink-0">
                          {playbackError.code === 'AUTOPLAY_BLOCKED' ? (
                            <button
                              type="button"
                              onClick={retryCurrentTrack}
                              className="px-2.5 py-1.5 rounded-lg bg-amber-600 hover:bg-amber-700 text-white font-bold flex items-center gap-1 cursor-pointer transition-colors"
                            >
                              <Play className="w-3 h-3 fill-current" />
                              Play
                            </button>
                          ) : playbackError.recoverable ? (
                            <button
                              type="button"
                              onClick={retryCurrentTrack}
                              className="px-2.5 py-1.5 rounded-lg bg-rose-600 hover:bg-rose-700 text-white font-bold flex items-center gap-1 cursor-pointer transition-colors"
                            >
                              <RefreshCw className="w-3 h-3" />
                              Retry
                            </button>
                          ) : null}
                          {queue.length > 1 &&
                            (!playbackError.recoverable ||
                              playbackError.code === 'UNAVAILABLE' ||
                              playbackError.code === 'EMBED_BLOCKED') && (
                              <button
                                type="button"
                                onClick={playNextTrack}
                                className="px-2.5 py-1.5 rounded-lg bg-slate-900 dark:bg-slate-100 text-white dark:text-slate-900 font-bold flex items-center gap-1 cursor-pointer transition-colors"
                              >
                                <SkipForward className="w-3 h-3 fill-current" />
                                Skip
                              </button>
                            )}
                        </div>
                      </div>
                    )}
                  </div>

                  {/* Bottom Controls: Seek + Transport + Synced Volume + Slide-Up Panel Triggers */}
                  <div className="shrink-0 w-full space-y-4">
                    <div className="space-y-2">
                      <div className="relative h-5 flex items-center">
                        <div className="relative w-full h-2 rounded-full bg-slate-200 dark:bg-slate-700/80 overflow-hidden">
                          <div
                            aria-hidden="true"
                            className="absolute inset-y-0 left-0 rounded-full bg-indigo-300/80 dark:bg-indigo-400/35 transition-all duration-200"
                            style={{
                              width: `${Math.min(100, Math.max(progressPercent, bufferedPercent))}%`,
                            }}
                          />
                          <div
                            aria-hidden="true"
                            className="relative h-full rounded-full bg-indigo-600 dark:bg-indigo-500 transition-all duration-100"
                            style={{ width: `${progressPercent}%` }}
                          />
                        </div>
                        <span
                          aria-hidden="true"
                          className="pointer-events-none absolute top-1/2 -translate-y-1/2 -translate-x-1/2 w-3.5 h-3.5 rounded-full bg-indigo-600 dark:bg-indigo-400 border-2 border-white dark:border-slate-900 shadow-sm transition-all duration-100"
                          style={{ left: `${progressPercent}%` }}
                        />
                        <input
                          type="range"
                          min={0}
                          max={duration > 0 ? duration : 100}
                          step={0.1}
                          value={Math.min(currentTime, duration > 0 ? duration : 100)}
                          onChange={(e) => handleSeek(Number(e.target.value))}
                          disabled={!isPlayableReady || duration <= 0}
                          aria-label="Seek audio position"
                          className="absolute inset-0 w-full h-full opacity-0 cursor-pointer disabled:cursor-not-allowed"
                        />
                      </div>
                      <div className="flex items-center justify-between gap-2 text-xs font-semibold text-slate-500 dark:text-slate-400 tabular-nums">
                        <span>{formatTime(currentTime)}</span>
                        <span>
                          {streamLoading ? 'Loading...' : formatTime(duration)}
                        </span>
                      </div>
                    </div>

                    <div className="flex items-center justify-between gap-2">
                      <button
                        type="button"
                        onClick={() => setShuffleEnabled((v) => !v)}
                        aria-label="Toggle shuffle"
                        aria-pressed={shuffleEnabled}
                        className={`min-w-[44px] min-h-[44px] rounded-xl flex items-center justify-center transition-colors cursor-pointer ${
                          shuffleEnabled
                            ? 'text-indigo-600 dark:text-indigo-400 bg-indigo-50 dark:bg-indigo-950/60'
                            : 'text-slate-500 dark:text-slate-400 hover:bg-slate-100 dark:hover:bg-slate-800'
                        }`}
                      >
                        <Shuffle className="w-4 h-4" />
                      </button>

                      <button
                        type="button"
                        onClick={playPreviousTrack}
                        aria-label="Previous track"
                        className="min-w-[44px] min-h-[44px] rounded-xl flex items-center justify-center text-slate-800 dark:text-slate-100 hover:bg-slate-100 dark:hover:bg-slate-800 transition-colors cursor-pointer"
                      >
                        <SkipBack className="w-5 h-5 fill-current" />
                      </button>

                      <button
                        type="button"
                        onClick={togglePlayPause}
                        disabled={streamLoading || !isPlayableReady}
                        aria-label={isPlaying ? 'Pause' : 'Play'}
                        className="w-16 h-16 rounded-2xl bg-indigo-600 hover:bg-indigo-700 disabled:opacity-60 text-white shadow-lg shadow-indigo-500/30 flex items-center justify-center transition-transform active:scale-95 cursor-pointer"
                      >
                        {streamLoading || isBuffering ? (
                          <Loader2 className="w-7 h-7 animate-spin" />
                        ) : isPlaying ? (
                          <Pause className="w-7 h-7 fill-current" />
                        ) : (
                          <Play className="w-7 h-7 fill-current ml-0.5" />
                        )}
                      </button>

                      <button
                        type="button"
                        onClick={playNextTrack}
                        aria-label="Next track"
                        className="min-w-[44px] min-h-[44px] rounded-xl flex items-center justify-center text-slate-800 dark:text-slate-100 hover:bg-slate-100 dark:hover:bg-slate-800 transition-colors cursor-pointer"
                      >
                        <SkipForward className="w-5 h-5 fill-current" />
                      </button>

                      <button
                        type="button"
                        onClick={cycleRepeatMode}
                        aria-label={`Repeat mode: ${repeatMode}`}
                        className={`min-w-[44px] min-h-[44px] rounded-xl flex items-center justify-center transition-colors cursor-pointer ${
                          repeatMode !== 'off'
                            ? 'text-indigo-600 dark:text-indigo-400 bg-indigo-50 dark:bg-indigo-950/60'
                            : 'text-slate-500 dark:text-slate-400 hover:bg-slate-100 dark:hover:bg-slate-800'
                        }`}
                      >
                        {repeatMode === 'one' ? (
                          <Repeat1 className="w-4 h-4" />
                        ) : (
                          <Repeat className="w-4 h-4" />
                        )}
                      </button>
                    </div>

                    {/* Volume Bar (Synced with HTML5 Audio & Media Session API) + Horizontal Slide-Up Panel Triggers */}
                    <div className="pt-3 border-t border-slate-200/70 dark:border-slate-800 space-y-3">
                      <div className="flex items-center gap-2.5 w-full">
                        <button
                          type="button"
                          onClick={() => setIsMuted((m) => !m)}
                          aria-label={isMuted || volume === 0 ? 'Unmute' : 'Mute'}
                          aria-pressed={isMuted || volume === 0}
                          className="min-w-[36px] min-h-[36px] rounded-xl flex items-center justify-center text-slate-600 dark:text-slate-300 hover:bg-slate-100 dark:hover:bg-slate-800 cursor-pointer shrink-0 transition-colors"
                        >
                          {isMuted || volume === 0 ? (
                            <VolumeX className="w-4 h-4" />
                          ) : (
                            <Volume2 className="w-4 h-4" />
                          )}
                        </button>
                        <input
                          type="range"
                          min={0}
                          max={1}
                          step={0.01}
                          value={isMuted ? 0 : volume}
                          onChange={(e) => {
                            const next = Number(e.target.value);
                            setVolume(next);
                          }}
                          aria-label="Volume"
                          aria-valuetext={
                            isMuted || volume === 0
                              ? 'Muted'
                              : `${Math.round(volume * 100)}%`
                          }
                          className="w-full h-1.5 rounded-lg appearance-none bg-slate-200 dark:bg-slate-700 accent-indigo-600 cursor-pointer"
                        />
                        <span className="w-9 text-right text-[11px] font-semibold text-slate-500 dark:text-slate-400 tabular-nums shrink-0">
                          {Math.round((isMuted ? 0 : volume) * 100)}%
                        </span>
                      </div>

                      <div
                        role="tablist"
                        aria-label="Track panels"
                        className="grid grid-cols-3 gap-1.5"
                      >
                        <button
                          type="button"
                          role="tab"
                          aria-selected={openSheetTab === 'lyrics'}
                          aria-controls="music-slideup-panel"
                          onClick={() => handleToggleSheetTab('lyrics')}
                          className={`min-h-[44px] px-2 sm:px-3 py-2 rounded-xl text-xs sm:text-[13px] font-bold flex items-center justify-center gap-1.5 whitespace-nowrap transition-colors cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-indigo-500 ${
                            openSheetTab === 'lyrics'
                              ? 'bg-indigo-600 text-white shadow-sm'
                              : 'bg-slate-100/90 dark:bg-slate-800/80 text-slate-700 dark:text-slate-200 hover:bg-indigo-50 dark:hover:bg-indigo-950/60 hover:text-indigo-700 dark:hover:text-indigo-300'
                          }`}
                        >
                          <FileText className="w-3.5 h-3.5 sm:w-4 sm:h-4 shrink-0" />
                          <span className="truncate">Lyrics</span>
                        </button>
                        <button
                          type="button"
                          role="tab"
                          aria-selected={openSheetTab === 'chain'}
                          aria-controls="music-slideup-panel"
                          onClick={() => handleToggleSheetTab('chain')}
                          className={`min-h-[44px] px-2 sm:px-3 py-2 rounded-xl text-xs sm:text-[13px] font-bold flex items-center justify-center gap-1.5 whitespace-nowrap transition-colors cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-indigo-500 ${
                            openSheetTab === 'chain'
                              ? 'bg-indigo-600 text-white shadow-sm'
                              : 'bg-slate-100/90 dark:bg-slate-800/80 text-slate-700 dark:text-slate-200 hover:bg-indigo-50 dark:hover:bg-indigo-950/60 hover:text-indigo-700 dark:hover:text-indigo-300'
                          }`}
                        >
                          <Sparkles className="w-3.5 h-3.5 sm:w-4 sm:h-4 shrink-0" />
                          <span className="truncate">Artist & Albums</span>
                        </button>
                        <button
                          type="button"
                          role="tab"
                          aria-selected={openSheetTab === 'queue'}
                          aria-controls="music-slideup-panel"
                          onClick={() => handleToggleSheetTab('queue')}
                          className={`min-h-[44px] px-2 sm:px-3 py-2 rounded-xl text-xs sm:text-[13px] font-bold flex items-center justify-center gap-1.5 whitespace-nowrap transition-colors cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-indigo-500 ${
                            openSheetTab === 'queue'
                              ? 'bg-indigo-600 text-white shadow-sm'
                              : 'bg-slate-100/90 dark:bg-slate-800/80 text-slate-700 dark:text-slate-200 hover:bg-indigo-50 dark:hover:bg-indigo-950/60 hover:text-indigo-700 dark:hover:text-indigo-300'
                          }`}
                        >
                          <ListMusic className="w-3.5 h-3.5 sm:w-4 sm:h-4 shrink-0" />
                          <span className="truncate">Up Next ({queue.length})</span>
                        </button>
                      </div>
                    </div>
                  </div>
                </div>
              </div>

              {/* Slide-Up Bottom Sheet Panel */}
              <div
                aria-hidden={!openSheetTab}
                className={`fixed inset-0 z-[60] flex items-end justify-center transition-[opacity,visibility] duration-200 ${
                  openSheetTab
                    ? 'opacity-100 visible pointer-events-auto'
                    : 'opacity-0 invisible pointer-events-none'
                }`}
              >
              <div
                data-glass="backdrop"
                onClick={() => setOpenSheetTab(null)}
                className="absolute inset-0 bg-slate-950/45 backdrop-blur-sm"
              />

              <div
                id="music-slideup-panel"
                role="dialog"
                aria-modal="true"
                aria-label={
                  nowPlayingTab === 'lyrics'
                    ? 'Lyrics'
                    : nowPlayingTab === 'chain'
                    ? 'Artist & Albums'
                    : 'Up Next'
                }
                data-glass="modal"
                className={`relative w-full max-w-2xl max-h-[78vh] rounded-t-3xl bg-white/95 dark:bg-slate-900/95 backdrop-blur-xl border-t border-x border-white/80 dark:border-slate-700/80 shadow-2xl flex flex-col overflow-hidden transform transition-transform duration-200 ease-out ${
                  openSheetTab ? 'translate-y-0' : 'translate-y-full'
                }`}
              >
                <div className="shrink-0 pt-2.5 pb-1 flex flex-col items-center border-b border-slate-200/70 dark:border-slate-800">
                  <button
                    type="button"
                    onClick={() => setOpenSheetTab(null)}
                    aria-label="Close panel"
                    className="w-12 h-4 flex items-center justify-center cursor-pointer"
                  >
                    <span className="w-10 h-1.5 rounded-full bg-slate-300 dark:bg-slate-700" />
                  </button>

                  <div className="w-full px-3 sm:px-4 pt-1 pb-2 flex items-center gap-2">
                    <div
                      role="tablist"
                      aria-label="Slide-up panel tabs"
                      className="grid grid-cols-3 gap-1 flex-1"
                    >
                      <button
                        type="button"
                        role="tab"
                        aria-selected={nowPlayingTab === 'lyrics'}
                        onClick={() => {
                          setNowPlayingTab('lyrics');
                          setOpenSheetTab('lyrics');
                        }}
                        className={`min-h-[40px] px-2 py-1.5 rounded-xl text-xs sm:text-sm font-bold flex items-center justify-center gap-1.5 whitespace-nowrap transition-colors cursor-pointer ${
                          nowPlayingTab === 'lyrics'
                            ? 'bg-indigo-50 dark:bg-indigo-950/70 text-indigo-700 dark:text-indigo-300'
                            : 'text-slate-500 dark:text-slate-400 hover:text-slate-800 dark:hover:text-slate-200'
                        }`}
                      >
                        <FileText className="w-3.5 h-3.5 sm:w-4 sm:h-4 shrink-0" />
                        <span className="truncate">Lyrics</span>
                      </button>
                      <button
                        type="button"
                        role="tab"
                        aria-selected={nowPlayingTab === 'chain'}
                        onClick={() => {
                          setNowPlayingTab('chain');
                          setOpenSheetTab('chain');
                        }}
                        className={`min-h-[40px] px-2 py-1.5 rounded-xl text-xs sm:text-sm font-bold flex items-center justify-center gap-1.5 whitespace-nowrap transition-colors cursor-pointer ${
                          nowPlayingTab === 'chain'
                            ? 'bg-indigo-50 dark:bg-indigo-950/70 text-indigo-700 dark:text-indigo-300'
                            : 'text-slate-500 dark:text-slate-400 hover:text-slate-800 dark:hover:text-slate-200'
                        }`}
                      >
                        <Sparkles className="w-3.5 h-3.5 sm:w-4 sm:h-4 shrink-0" />
                        <span className="truncate">Artist & Albums</span>
                      </button>
                      <button
                        type="button"
                        role="tab"
                        aria-selected={nowPlayingTab === 'queue'}
                        onClick={() => {
                          setNowPlayingTab('queue');
                          setOpenSheetTab('queue');
                        }}
                        className={`min-h-[40px] px-2 py-1.5 rounded-xl text-xs sm:text-sm font-bold flex items-center justify-center gap-1.5 whitespace-nowrap transition-colors cursor-pointer ${
                          nowPlayingTab === 'queue'
                            ? 'bg-indigo-50 dark:bg-indigo-950/70 text-indigo-700 dark:text-indigo-300'
                            : 'text-slate-500 dark:text-slate-400 hover:text-slate-800 dark:hover:text-slate-200'
                        }`}
                      >
                        <ListMusic className="w-3.5 h-3.5 sm:w-4 sm:h-4 shrink-0" />
                        <span className="truncate">Up Next ({queue.length})</span>
                      </button>
                    </div>

                    <button
                      type="button"
                      onClick={() => setOpenSheetTab(null)}
                      aria-label="Close slide-up panel"
                      className="min-w-[40px] min-h-[40px] rounded-xl flex items-center justify-center text-slate-500 dark:text-slate-400 hover:bg-slate-100 dark:hover:bg-slate-800 hover:text-slate-800 dark:hover:text-slate-100 transition-colors cursor-pointer shrink-0"
                    >
                      <X className="w-4 h-4" />
                    </button>
                  </div>
                </div>

                {nowPlayingTab === 'lyrics' && (
                  <div className="flex-1 p-4 sm:p-5 overflow-y-auto overscroll-contain space-y-2">
                    {lyricsLoading ? (
                      <div className="py-12 flex flex-col items-center justify-center gap-2 text-slate-500 dark:text-slate-400 text-sm">
                        <Loader2 className="w-5 h-5 animate-spin text-indigo-600" />
                        <span>Loading synced lyrics...</span>
                      </div>
                    ) : lyricsData?.synced && lyricsData.lines.length > 0 ? (
                      <div className="space-y-1.5">
                        <p className="text-[11px] font-semibold uppercase tracking-wider text-slate-400 dark:text-slate-500 pb-2">
                          Synced Lyrics · Tap any line to seek
                        </p>
                        {lyricsData.lines.map((line, idx) => {
                          const active = idx === activeLyricIndex;
                          return (
                            <button
                              key={`${line.timeMs}-${idx}`}
                              ref={active ? activeLyricRef : null}
                              type="button"
                              onClick={() => handleSeek(line.timeSec)}
                              className={`w-full text-left px-3 py-2 rounded-xl transition-all cursor-pointer flex items-baseline gap-3 ${
                                active
                                  ? 'bg-indigo-50 dark:bg-indigo-950/60 text-indigo-700 dark:text-indigo-300 font-extrabold text-base sm:text-[17px]'
                                  : 'text-slate-600 dark:text-slate-400 hover:bg-slate-100/80 dark:hover:bg-slate-800/60 text-sm sm:text-[15px] font-medium'
                              }`}
                            >
                              <span className="text-[11px] font-mono tabular-nums text-slate-400 dark:text-slate-500 shrink-0 w-10">
                                {formatTime(line.timeSec)}
                              </span>
                              <span className="leading-snug">{line.text}</span>
                            </button>
                          );
                        })}
                      </div>
                    ) : lyricsData?.plainLyrics ? (
                      <div className="space-y-2">
                        <p className="text-[11px] font-semibold uppercase tracking-wider text-slate-400 dark:text-slate-500">
                          Lyrics
                        </p>
                        <pre className="whitespace-pre-wrap font-sans text-sm sm:text-[15px] leading-relaxed text-slate-700 dark:text-slate-300">
                          {lyricsData.plainLyrics}
                        </pre>
                      </div>
                    ) : (
                      <div className="py-12 text-center space-y-1.5">
                        <p className="text-sm font-bold text-slate-700 dark:text-slate-300">
                          No lyrics available for this track
                        </p>
                        <p className="text-xs text-slate-500 dark:text-slate-400">
                          Try another song or open the Artist & Albums tab to explore the discography.
                        </p>
                      </div>
                    )}
                  </div>
                )}

                {nowPlayingTab === 'chain' && (
                  <div className="flex-1 p-4 sm:p-5 overflow-y-auto overscroll-contain space-y-5">
                    <MusicMetadataCards
                      metadata={resolvedMetadata}
                      loading={metadataLoading || chainLoading || songLoading}
                      error={metadataError}
                      layout="stacked"
                      contextLabel="Now Playing · Track Info"
                      activeVideoId={activeTrack?.videoId}
                      isPlaying={isPlaying}
                      streamQualityLabel={activeStreamQualityLabel}
                      onPlayTrack={(item, sourceItems) => {
                        setOpenSheetTab(null);
                        handlePlayMetadataTrack(item, sourceItems);
                      }}
                      onQueueTrack={handleQueueMetadataTrack}
                      onOpenArtist={(browseId, name) => {
                        setOpenSheetTab(null);
                        void openArtist(browseId, name);
                      }}
                      onOpenAlbum={(browseId, title) => {
                        setOpenSheetTab(null);
                        void openAlbum(browseId, title);
                      }}
                      onOpenLyrics={() => {
                        setNowPlayingTab('lyrics');
                        setOpenSheetTab('lyrics');
                      }}
                    />

                    {resolvedMetadata?.artist?.relatedArtists &&
                      resolvedMetadata.artist.relatedArtists.length > 0 && (
                        <div className="space-y-2.5">
                          <p className="text-xs font-bold uppercase tracking-wider text-slate-400 dark:text-slate-500">
                            Similar Artists
                          </p>
                          <div className="flex gap-3 overflow-x-auto pb-1 no-scrollbar">
                            {resolvedMetadata.artist.relatedArtists.map((sim, idx) => (
                              <button
                                key={`${sim.browseId || sim.title}-${idx}`}
                                type="button"
                                disabled={!sim.browseId}
                                onClick={() => {
                                  if (sim.browseId) {
                                    setOpenSheetTab(null);
                                    void openArtist(sim.browseId, sim.title);
                                  }
                                }}
                                className="w-24 shrink-0 flex flex-col items-center text-center gap-1.5 cursor-pointer disabled:opacity-60 group"
                              >
                                <ArtworkImage
                                  src={sim.thumbnail}
                                  alt={sim.title}
                                  shape="circle"
                                  sizeClass="w-16 h-16"
                                />
                                <p className="text-xs font-bold text-slate-800 dark:text-slate-100 truncate w-full group-hover:text-indigo-600 dark:group-hover:text-indigo-400">
                                  {sim.title}
                                </p>
                              </button>
                            ))}
                          </div>
                        </div>
                      )}
                  </div>
                )}

                {nowPlayingTab === 'queue' && (
                  <div className="flex-1 overflow-y-auto overscroll-contain divide-y divide-slate-200/60 dark:divide-slate-800/80">
                    {queue.length === 0 ? (
                      <div className="py-12 text-center text-sm text-slate-500 dark:text-slate-400">
                        Queue is empty.
                      </div>
                    ) : (
                      queue.map((qTrack, idx) => {
                        const isCurrent = idx === currentTrackIndex;
                        return (
                          <button
                            key={`${qTrack.videoId}-${idx}`}
                            type="button"
                            onClick={() => void loadAndPlayTrack(qTrack, queue, idx, true)}
                            className={`w-full px-4 py-2.5 flex items-center gap-3 text-left transition-colors cursor-pointer ${
                              isCurrent
                                ? 'bg-indigo-50/85 dark:bg-indigo-950/45'
                                : 'hover:bg-slate-50 dark:hover:bg-slate-800/60'
                            }`}
                          >
                            <span className="text-xs font-bold tabular-nums text-slate-400 w-5 text-center shrink-0">
                              {idx + 1}
                            </span>
                            <ArtworkImage
                              src={qTrack.thumbnail}
                              alt={qTrack.title}
                              sizeClass="w-10 h-10"
                            />
                            <div className="min-w-0 flex-1">
                              <p
                                className={`text-sm font-bold truncate ${
                                  isCurrent
                                    ? 'text-indigo-700 dark:text-indigo-300'
                                    : 'text-slate-900 dark:text-slate-100'
                                }`}
                              >
                                {qTrack.title}
                              </p>
                              <p className="text-xs text-slate-500 dark:text-slate-400 truncate">
                                {qTrack.artist}
                              </p>
                            </div>
                            {qTrack.duration && (
                              <span className="text-xs text-slate-400 tabular-nums shrink-0">
                                {qTrack.duration}
                              </span>
                            )}
                          </button>
                        );
                      })
                    )}
                  </div>
                )}
              </div>
            </div>
            </>,
            document.body
          )}

        {/* SCREEN 3: ALBUM DETAILS */}
        {currentScreen.kind === 'album' && (
          <div className="space-y-4">
            {albumLoading && (
              <div className="py-16 flex flex-col items-center justify-center gap-2 text-slate-500 dark:text-slate-400 text-sm">
                <Loader2 className="w-6 h-6 animate-spin text-indigo-600" />
                <span>Loading album...</span>
              </div>
            )}

            {albumError && (
              <div className="rounded-2xl bg-rose-50 dark:bg-rose-950/50 border border-rose-200 dark:border-rose-800/60 p-4 text-sm text-rose-700 dark:text-rose-300 flex items-center gap-2.5">
                <AlertCircle className="w-5 h-5 shrink-0" />
                <span>{albumError}</span>
              </div>
            )}

            {!albumLoading && albumDetails && (
              <>
                <div
                  data-glass="surface"
                  className="bg-white/80 dark:bg-slate-900/85 rounded-2xl border border-white/80 dark:border-slate-700/70 p-5 flex flex-col sm:flex-row items-center sm:items-end gap-5"
                >
                  <ArtworkImage
                    src={albumDetails.thumbnail}
                    alt={albumDetails.title}
                    shape="lg"
                    sizeClass="w-36 h-36 sm:w-44 sm:h-44 shadow-md"
                    iconSizeClass="w-12 h-12"
                  />
                  <div className="flex-1 min-w-0 text-center sm:text-left space-y-2">
                    <p className="text-xs font-extrabold uppercase tracking-wider text-indigo-600 dark:text-indigo-400">
                      Album
                    </p>
                    <h3 className="text-xl sm:text-2xl font-black text-slate-900 dark:text-slate-100 leading-tight">
                      {albumDetails.title}
                    </h3>
                    <div className="flex flex-wrap items-center justify-center sm:justify-start gap-x-2 gap-y-1 text-sm text-slate-600 dark:text-slate-300">
                      {albumDetails.artists.map((art, i) => (
                        <React.Fragment key={`${art.name}-${i}`}>
                          {art.browseId ? (
                            <button
                              type="button"
                              onClick={() => void openArtist(art.browseId!, art.name)}
                              className="font-bold text-indigo-600 dark:text-indigo-400 hover:underline cursor-pointer"
                            >
                              {art.name}
                            </button>
                          ) : (
                            <span className="font-bold">{art.name}</span>
                          )}
                          {i < albumDetails.artists.length - 1 && <span>·</span>}
                        </React.Fragment>
                      ))}
                      {albumDetails.year && <span>· {albumDetails.year}</span>}
                      {albumDetails.trackCount && <span>· {albumDetails.trackCount}</span>}
                      {albumDetails.duration && <span>· {albumDetails.duration}</span>}
                    </div>

                    {albumDetails.tracks.length > 0 && (
                      <div className="pt-2 flex flex-wrap items-center justify-center sm:justify-start gap-2.5">
                        <button
                          type="button"
                          onClick={() => {
                            const albumRef = {
                              name: albumDetails.title,
                              browseId: albumDetails.browseId,
                            };
                            const tracks = albumDetails.tracks.map((t) =>
                              albumTrackToQueueTrack(t, albumDetails.thumbnail, albumRef)
                            );
                            if (tracks.length > 0) {
                              void loadAndPlayTrack(tracks[0], tracks, 0, true);
                            }
                          }}
                          className="min-h-[42px] px-5 rounded-xl bg-indigo-600 hover:bg-indigo-700 text-white text-sm font-bold flex items-center gap-2 shadow-sm cursor-pointer"
                        >
                          <Play className="w-4 h-4 fill-current" />
                          <span>Play Album</span>
                        </button>
                      </div>
                    )}
                  </div>
                </div>

                <div
                  data-glass="surface"
                  className="bg-white/80 dark:bg-slate-900/85 rounded-2xl border border-white/80 dark:border-slate-700/70 divide-y divide-slate-200/60 dark:divide-slate-800/80 overflow-hidden"
                >
                  {albumDetails.tracks.map((track, idx) => {
                    const isCurrent = activeTrack?.videoId === track.videoId;
                    const albumRef = {
                      name: albumDetails.title,
                      browseId: albumDetails.browseId,
                    };
                    return (
                      <button
                        key={`${track.videoId}-${idx}`}
                        type="button"
                        data-prebuffer-vid={track.videoId || undefined}
                        data-prebuffer-title={track.title}
                        data-prebuffer-artist={getArtistDisplay(
                          track.artists.length ? track.artists : albumDetails.artists
                        )}
                        onClick={() => {
                          const tracks = albumDetails.tracks.map((t) =>
                            albumTrackToQueueTrack(t, albumDetails.thumbnail, albumRef)
                          );
                          void loadAndPlayTrack(tracks[idx], tracks, idx, true);
                        }}
                        className={`w-full px-4 py-3 flex items-center gap-3 text-left transition-colors cursor-pointer ${
                          isCurrent
                            ? 'bg-indigo-50/85 dark:bg-indigo-950/45'
                            : 'hover:bg-slate-50 dark:hover:bg-slate-800/60'
                        }`}
                      >
                        <span className="w-6 text-center text-xs font-bold tabular-nums text-slate-400 shrink-0">
                          {track.trackNumber || idx + 1}
                        </span>
                        <div className="min-w-0 flex-1">
                          <p
                            className={`text-sm font-bold truncate ${
                              isCurrent
                                ? 'text-indigo-700 dark:text-indigo-300'
                                : 'text-slate-900 dark:text-slate-100'
                            }`}
                          >
                            {track.title}
                          </p>
                          <p className="text-xs text-slate-500 dark:text-slate-400 truncate">
                            {getArtistDisplay(
                              track.artists.length ? track.artists : albumDetails.artists
                            )}
                          </p>
                        </div>
                        {track.duration && (
                          <span className="text-xs text-slate-400 tabular-nums shrink-0">
                            {track.duration}
                          </span>
                        )}
                      </button>
                    );
                  })}
                </div>
              </>
            )}
          </div>
        )}

        {/* SCREEN 4: ARTIST DISCOGRAPHY */}
        {currentScreen.kind === 'artist' && (
          <div className="space-y-5">
            {artistLoading && (
              <div className="space-y-6" aria-busy="true" aria-label="Loading artist discography">
                <div
                  data-glass="surface"
                  className="bg-white/75 dark:bg-slate-900/80 rounded-2xl border border-white/80 dark:border-slate-700/70 p-5 flex flex-col sm:flex-row items-center sm:items-end gap-5 animate-pulse"
                >
                  <div className="w-32 h-32 sm:w-40 sm:h-40 rounded-full bg-slate-200/85 dark:bg-slate-800/85 shrink-0" />
                  <div className="flex-1 w-full space-y-2.5">
                    <div className="h-3 w-16 rounded bg-slate-200/75 dark:bg-slate-800/75 mx-auto sm:mx-0" />
                    <div className="h-7 w-48 rounded-lg bg-slate-200/85 dark:bg-slate-800/85 mx-auto sm:mx-0" />
                    <div className="h-3.5 w-32 rounded bg-slate-200/70 dark:bg-slate-800/70 mx-auto sm:mx-0" />
                    <div className="h-10 w-36 rounded-xl bg-slate-200/85 dark:bg-slate-800/85 mx-auto sm:mx-0 mt-2" />
                  </div>
                </div>
                <CategoryTrackListSkeleton rows={5} showAction={false} />
                <CategoryGridSkeleton cards={4} shape="square" />
                <CategoryGridSkeleton cards={4} shape="circle" />
              </div>
            )}

            {artistError && (
              <div className="rounded-2xl bg-rose-50 dark:bg-rose-950/50 border border-rose-200 dark:border-rose-800/60 p-4 text-sm text-rose-700 dark:text-rose-300 flex items-center gap-2.5">
                <AlertCircle className="w-5 h-5 shrink-0" />
                <span>{artistError}</span>
              </div>
            )}

            {!artistLoading && artistDetails && (
              <>
                <div
                  data-glass="surface"
                  className="bg-white/80 dark:bg-slate-900/85 rounded-2xl border border-white/80 dark:border-slate-700/70 p-5 flex flex-col sm:flex-row items-center sm:items-end gap-5"
                >
                  <ArtworkImage
                    src={artistDetails.thumbnail}
                    alt={artistDetails.name}
                    shape="circle"
                    sizeClass="w-32 h-32 sm:w-40 sm:h-40 shadow-md"
                    iconSizeClass="w-12 h-12"
                  />
                  <div className="flex-1 min-w-0 text-center sm:text-left space-y-2">
                    <p className="text-xs font-extrabold uppercase tracking-wider text-indigo-600 dark:text-indigo-400">
                      Artist
                    </p>
                    <h3 className="text-2xl font-black text-slate-900 dark:text-slate-100">
                      {artistDetails.name}
                    </h3>
                    {artistDetails.subscribers && (
                      <p className="text-xs font-semibold text-slate-500 dark:text-slate-400">
                        {artistDetails.subscribers}
                      </p>
                    )}
                    {artistDetails.description && (
                      <p className="text-xs sm:text-sm text-slate-600 dark:text-slate-300 line-clamp-3">
                        {artistDetails.description}
                      </p>
                    )}
                    {artistDetails.topSongs.length > 0 && (
                      <div className="pt-1">
                        <button
                          type="button"
                          onClick={() => {
                            const tracks = artistDetails.topSongs
                              .map(searchItemToQueueTrack)
                              .filter((t): t is QueueTrack => t !== null);
                            if (tracks.length > 0) {
                              void loadAndPlayTrack(tracks[0], tracks, 0, true);
                            }
                          }}
                          className="min-h-[42px] px-5 rounded-xl bg-indigo-600 hover:bg-indigo-700 text-white text-sm font-bold inline-flex items-center gap-2 shadow-sm cursor-pointer"
                        >
                          <Play className="w-4 h-4 fill-current" />
                          <span>Play Top Songs</span>
                        </button>
                      </div>
                    )}
                  </div>
                </div>

                {artistDetails.topSongs.length > 0 && (
                  <div className="space-y-2.5">
                    <h4 className="text-base font-black text-slate-900 dark:text-slate-100 px-1">
                      Top Songs
                    </h4>
                    <div
                      data-glass="surface"
                      className="bg-white/80 dark:bg-slate-900/85 rounded-2xl border border-white/80 dark:border-slate-700/70 divide-y divide-slate-200/60 dark:divide-slate-800/80 overflow-hidden"
                    >
                      {artistDetails.topSongs.map((song, idx) => {
                        const isCurrent = activeTrack?.videoId === song.videoId;
                        return (
                          <button
                            key={`${song.videoId || song.title}-${idx}`}
                            type="button"
                            data-prebuffer-vid={song.videoId || undefined}
                            data-prebuffer-title={song.title}
                            data-prebuffer-artist={artistDetails.name}
                            onClick={() => {
                              const tracks = artistDetails.topSongs
                                .map(searchItemToQueueTrack)
                                .filter((t): t is QueueTrack => t !== null);
                              const targetIdx = tracks.findIndex(
                                (t) => t.videoId === song.videoId
                              );
                              if (targetIdx >= 0) {
                                void loadAndPlayTrack(
                                  tracks[targetIdx],
                                  tracks,
                                  targetIdx,
                                  true
                                );
                              }
                            }}
                            className={`w-full px-4 py-3 flex items-center gap-3 text-left transition-colors cursor-pointer ${
                              isCurrent
                                ? 'bg-indigo-50/85 dark:bg-indigo-950/45'
                                : 'hover:bg-slate-50 dark:hover:bg-slate-800/60'
                            }`}
                          >
                            <ArtworkImage
                              src={song.thumbnail}
                              alt={song.title}
                              sizeClass="w-11 h-11"
                            />
                            <div className="min-w-0 flex-1">
                              <p
                                className={`text-sm font-bold truncate ${
                                  isCurrent
                                    ? 'text-indigo-700 dark:text-indigo-300'
                                    : 'text-slate-900 dark:text-slate-100'
                                }`}
                              >
                                {song.title}
                              </p>
                              <p className="text-xs text-slate-500 dark:text-slate-400 truncate">
                                {[song.album?.name, song.subtitle].filter(Boolean).join(' · ')}
                              </p>
                            </div>
                            {song.duration && (
                              <span className="text-xs text-slate-400 tabular-nums shrink-0">
                                {song.duration}
                              </span>
                            )}
                          </button>
                        );
                      })}
                    </div>
                  </div>
                )}

                {artistDetails.albums.length > 0 && (
                  <ProgressiveCategorySection
                    eager={false}
                    resetKey={`artist-albums|${currentScreen.browseId}`}
                    skeleton={<CategoryGridSkeleton cards={Math.min(4, artistDetails.albums.length)} shape="square" />}
                  >
                    <div className="space-y-2.5">
                      <h4 className="text-base font-black text-slate-900 dark:text-slate-100 px-1">
                        Albums
                      </h4>
                      <div className="grid grid-cols-2 sm:grid-cols-3 md:grid-cols-4 gap-3">
                        {artistDetails.albums.map((alb, idx) => (
                          <button
                            key={`${alb.browseId || alb.title}-${idx}`}
                            type="button"
                            onClick={() =>
                              alb.browseId && void openAlbum(alb.browseId, alb.title)
                            }
                            className="p-3 rounded-2xl bg-white/80 dark:bg-slate-900/85 hover:bg-indigo-50/60 dark:hover:bg-indigo-950/40 border border-white/80 dark:border-slate-700/70 text-left space-y-2.5 transition-colors cursor-pointer"
                          >
                            <ArtworkImage
                              src={alb.thumbnail}
                              alt={alb.title}
                              sizeClass="w-full aspect-square"
                              iconSizeClass="w-8 h-8"
                            />
                            <div>
                              <p className="text-sm font-bold text-slate-900 dark:text-slate-100 truncate">
                                {alb.title}
                              </p>
                              <p className="text-xs text-slate-500 dark:text-slate-400 truncate">
                                {alb.year || alb.subtitle}
                              </p>
                            </div>
                          </button>
                        ))}
                      </div>
                    </div>
                  </ProgressiveCategorySection>
                )}

                {artistDetails.singles.length > 0 && (
                  <ProgressiveCategorySection
                    eager={false}
                    resetKey={`artist-singles|${currentScreen.browseId}`}
                    skeleton={<CategoryGridSkeleton cards={Math.min(4, artistDetails.singles.length)} shape="square" />}
                  >
                    <div className="space-y-2.5">
                      <h4 className="text-base font-black text-slate-900 dark:text-slate-100 px-1">
                        Singles & EPs
                      </h4>
                      <div className="grid grid-cols-2 sm:grid-cols-3 md:grid-cols-4 gap-3">
                        {artistDetails.singles.map((single, idx) => (
                          <button
                            key={`${single.browseId || single.title}-${idx}`}
                            type="button"
                            onClick={() =>
                              single.browseId && void openAlbum(single.browseId, single.title)
                            }
                            className="p-3 rounded-2xl bg-white/80 dark:bg-slate-900/85 hover:bg-indigo-50/60 dark:hover:bg-indigo-950/40 border border-white/80 dark:border-slate-700/70 text-left space-y-2.5 transition-colors cursor-pointer"
                          >
                            <ArtworkImage
                              src={single.thumbnail}
                              alt={single.title}
                              sizeClass="w-full aspect-square"
                              iconSizeClass="w-8 h-8"
                            />
                            <div>
                              <p className="text-sm font-bold text-slate-900 dark:text-slate-100 truncate">
                                {single.title}
                              </p>
                              <p className="text-xs text-slate-500 dark:text-slate-400 truncate">
                                {single.year || single.subtitle}
                              </p>
                            </div>
                          </button>
                        ))}
                      </div>
                    </div>
                  </ProgressiveCategorySection>
                )}

                {artistDetails.relatedArtists.length > 0 && (
                  <ProgressiveCategorySection
                    eager={false}
                    resetKey={`artist-related|${currentScreen.browseId}`}
                    skeleton={<CategoryGridSkeleton cards={Math.min(4, artistDetails.relatedArtists.length)} shape="circle" />}
                  >
                    <div className="space-y-2.5">
                      <h4 className="text-base font-black text-slate-900 dark:text-slate-100 px-1">
                        Similar Artists
                      </h4>
                      <div className="grid grid-cols-2 sm:grid-cols-4 gap-3">
                        {artistDetails.relatedArtists.slice(0, 8).map((rel, idx) => (
                          <button
                            key={`${rel.browseId || rel.title}-${idx}`}
                            type="button"
                            onClick={() =>
                              rel.browseId && void openArtist(rel.browseId, rel.title)
                            }
                            className="p-3 rounded-2xl bg-white/80 dark:bg-slate-900/85 hover:bg-indigo-50/60 dark:hover:bg-indigo-950/40 border border-white/80 dark:border-slate-700/70 flex flex-col items-center text-center gap-2 transition-colors cursor-pointer"
                          >
                            <ArtworkImage
                              src={rel.thumbnail}
                              alt={rel.title}
                              shape="circle"
                              sizeClass="w-16 h-16"
                            />
                            <p className="text-xs sm:text-sm font-bold text-slate-900 dark:text-slate-100 truncate w-full">
                              {rel.title}
                            </p>
                          </button>
                        ))}
                      </div>
                    </div>
                  </ProgressiveCategorySection>
                )}
              </>
            )}
          </div>
        )}

        {/* SCREEN 5: PLAYLIST TRACKS */}
        {currentScreen.kind === 'playlist' && (
          <div className="space-y-4">
            {playlistLoading && (
              <div className="py-16 flex flex-col items-center justify-center gap-2 text-slate-500 dark:text-slate-400 text-sm">
                <Loader2 className="w-6 h-6 animate-spin text-indigo-600" />
                <span>Loading playlist...</span>
              </div>
            )}

            {playlistError && (
              <div className="rounded-2xl bg-rose-50 dark:bg-rose-950/50 border border-rose-200 dark:border-rose-800/60 p-4 text-sm text-rose-700 dark:text-rose-300 flex items-center gap-2.5">
                <AlertCircle className="w-5 h-5 shrink-0" />
                <span>{playlistError}</span>
              </div>
            )}

            {!playlistLoading && playlistDetails && (
              <>
                <div
                  data-glass="surface"
                  className="bg-white/80 dark:bg-slate-900/85 rounded-2xl border border-white/80 dark:border-slate-700/70 p-5 flex flex-col sm:flex-row items-center sm:items-end gap-5"
                >
                  <ArtworkImage
                    src={playlistDetails.thumbnail}
                    alt={playlistDetails.title}
                    shape="lg"
                    sizeClass="w-36 h-36 sm:w-44 sm:h-44 shadow-md"
                    iconSizeClass="w-12 h-12"
                  />
                  <div className="flex-1 min-w-0 text-center sm:text-left space-y-2">
                    <p className="text-xs font-extrabold uppercase tracking-wider text-indigo-600 dark:text-indigo-400">
                      Playlist
                    </p>
                    <h3 className="text-xl sm:text-2xl font-black text-slate-900 dark:text-slate-100 leading-tight">
                      {playlistDetails.title}
                    </h3>
                    <p className="text-xs sm:text-sm text-slate-500 dark:text-slate-400">
                      {[
                        playlistDetails.author,
                        playlistDetails.trackCount || `${playlistDetails.tracks.length} tracks`,
                        playlistDetails.duration,
                      ]
                        .filter(Boolean)
                        .join(' · ')}
                    </p>
                    {playlistDetails.tracks.length > 0 && (
                      <div className="pt-1">
                        <button
                          type="button"
                          onClick={() => {
                            const tracks = playlistDetails.tracks.map((t) =>
                              albumTrackToQueueTrack(t, playlistDetails.thumbnail)
                            );
                            if (tracks.length > 0) {
                              void loadAndPlayTrack(tracks[0], tracks, 0, true);
                            }
                          }}
                          className="min-h-[42px] px-5 rounded-xl bg-indigo-600 hover:bg-indigo-700 text-white text-sm font-bold inline-flex items-center gap-2 shadow-sm cursor-pointer"
                        >
                          <Play className="w-4 h-4 fill-current" />
                          <span>Play Playlist</span>
                        </button>
                      </div>
                    )}
                  </div>
                </div>

                <div
                  data-glass="surface"
                  className="bg-white/80 dark:bg-slate-900/85 rounded-2xl border border-white/80 dark:border-slate-700/70 divide-y divide-slate-200/60 dark:divide-slate-800/80 overflow-hidden"
                >
                  {playlistDetails.tracks.map((track, idx) => {
                    const isCurrent = activeTrack?.videoId === track.videoId;
                    return (
                      <button
                        key={track.videoId || `playlist-track-${idx}`}
                        type="button"
                        data-prebuffer-vid={track.videoId || undefined}
                        data-prebuffer-title={track.title}
                        data-prebuffer-artist={getArtistDisplay(track.artists)}
                        onClick={() => {
                          const tracks = playlistDetails.tracks.map((t) =>
                            albumTrackToQueueTrack(t, playlistDetails.thumbnail)
                          );
                          void loadAndPlayTrack(tracks[idx], tracks, idx, true);
                        }}
                        className={`w-full px-4 py-3 flex items-center gap-3 text-left transition-colors cursor-pointer ${
                          isCurrent
                            ? 'bg-indigo-50/85 dark:bg-indigo-950/45'
                            : 'hover:bg-slate-50 dark:hover:bg-slate-800/60'
                        }`}
                      >
                        <ArtworkImage
                          src={track.thumbnail || playlistDetails.thumbnail}
                          alt={track.title}
                          sizeClass="w-11 h-11"
                        />
                        <div className="min-w-0 flex-1">
                          <p
                            className={`text-sm font-bold truncate ${
                              isCurrent
                                ? 'text-indigo-700 dark:text-indigo-300'
                                : 'text-slate-900 dark:text-slate-100'
                            }`}
                          >
                            {track.title}
                          </p>
                          <p className="text-xs text-slate-500 dark:text-slate-400 truncate">
                            {getArtistDisplay(track.artists)}
                          </p>
                        </div>
                        {track.duration && (
                          <span className="text-xs text-slate-400 tabular-nums shrink-0">
                            {track.duration}
                          </span>
                        )}
                      </button>
                    );
                  })}
                </div>
              </>
            )}
          </div>
        )}
      </div>
    </div>
  );
}
