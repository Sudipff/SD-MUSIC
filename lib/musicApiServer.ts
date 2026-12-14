import {
  MUSIC_LANGUAGE_OPTIONS,
  type MusicAlbumDetails,
  type MusicAlbumRef,
  type MusicAlbumTrack,
  type MusicArtistDetails,
  type MusicArtistMetadataCard,
  type MusicArtistRef,
  type MusicAudioStreamOption,
  type MusicChainResponse,
  type MusicDiscoverResponse,
  type MusicDiscoverSpotlight,
  type MusicHomeShelf,
  type MusicItemType,
  type MusicLyricsResponse,
  type MusicPlaylistDetails,
  type MusicRecommendationsResponse,
  type MusicSearchItem,
  type MusicSearchResponse,
  type MusicSearchSource,
  type MusicSongDetails,
  type MusicStreamResponse,
  type MusicTrackMetadataResponse,
  type SyncedLyricLine,
} from './musicTypes';

const YTM_BASE = 'https://music.youtube.com/youtubei/v1';
const YT_BASE = 'https://www.youtube.com/youtubei/v1';
const USER_AGENT =
  'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36';

const YTM_CLIENT = {
  clientName: 'WEB_REMIX',
  clientVersion: '1.20241120.01.00',
  hl: 'en',
  gl: 'US',
};

const YT_WEB_CLIENT = {
  clientName: 'WEB',
  clientVersion: '2.20241120.01.00',
  hl: 'en',
  gl: 'US',
};

const YTM_FILTER_PARAMS: Record<string, string> = {
  songs: 'EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D',
  videos: 'EgWKAQIQAWoKEAkQChAFEAMQBA%3D%3D',
  albums: 'EgWKAQIYAWoKEAkQChAFEAMQBA%3D%3D',
  artists: 'EgWKAQIgAWoKEAkQChAFEAMQBA%3D%3D',
  playlists: 'EgWKAQIoAWoKEAkQChAFEAMQBA%3D%3D',
  community_playlists: 'EgeKAQQoAEABagoQAxAEEAoQCRAF',
  featured_playlists: 'EgeKAQQoADgBagwQDhAKEAMQBRAJEAQ%3D',
};

const YT_FILTER_PARAMS: Record<string, string> = {
  videos: 'EgIQAQ%3D%3D',
  channels: 'EgIQAg%3D%3D',
  playlists: 'EgIQAw%3D%3D',
  movies: 'EgIQBA%3D%3D',
  live: 'EgJAAQ%3D%3D',
};

const ALLOWED_PROXY_HOST_SUFFIXES = [
  '.googlevideo.com',
  'googlevideo.com',
  '.saavncdn.com',
  'saavncdn.com',
];

export function sanitizeQueryParam(raw: string | null, maxLen = 200): string {
  if (!raw) return '';
  return raw.replace(/[\u0000-\u001F\u007F]/g, '').trim().slice(0, maxLen);
}

export function isValidVideoId(id: string): boolean {
  return /^[a-zA-Z0-9_-]{8,16}$/.test(id);
}

export function isValidBrowseId(id: string): boolean {
  return /^[a-zA-Z0-9_-]{4,80}$/.test(id);
}

export function isValidPlaylistId(id: string): boolean {
  return /^[a-zA-Z0-9_-]{4,100}$/.test(id);
}

function isIpLiteral(hostname: string): boolean {
  const clean = hostname.replace(/^\[|\]$/g, '');
  if (/^\d{1,3}(\.\d{1,3}){3}$/.test(clean)) return true;
  if (clean.includes(':')) return true;
  return false;
}

export function isSafeMediaProxyUrl(rawUrl: string): URL | null {
  if (!rawUrl || rawUrl.length > 4000) return null;
  let parsed: URL;
  try {
    parsed = new URL(rawUrl);
  } catch {
    return null;
  }
  if (parsed.protocol !== 'https:') return null;
  if (parsed.username || parsed.password) return null;

  const host = parsed.hostname.toLowerCase();
  if (!host || host === 'localhost' || host.endsWith('.local') || isIpLiteral(host)) {
    return null;
  }

  const allowed = ALLOWED_PROXY_HOST_SUFFIXES.some((suffix) =>
    suffix.startsWith('.') ? host.endsWith(suffix) : host === suffix
  );
  return allowed ? parsed : null;
}

export function buildProxyAudioUrl(rawUrl: string): string {
  return `/api/proxy?url=${encodeURIComponent(rawUrl)}`;
}

async function fetchJsonWithTimeout(
  url: string,
  init: RequestInit = {},
  timeoutMs = 12000
): Promise<any> {
  const controller = new AbortController();
  const timer = setTimeout(() => controller.abort(), timeoutMs);
  try {
    const res = await fetch(url, { ...init, signal: controller.signal });
    if (!res.ok) {
      throw new Error(`Upstream HTTP ${res.status}`);
    }
    return await res.json();
  } finally {
    clearTimeout(timer);
  }
}

async function postYtmInnertube(endpoint: string, body: Record<string, any>): Promise<any> {
  return fetchJsonWithTimeout(
    `${YTM_BASE}/${endpoint}?prettyPrint=false`,
    {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'User-Agent': USER_AGENT,
        Origin: 'https://music.youtube.com',
        Referer: 'https://music.youtube.com/',
        'Accept-Language': 'en-US,en;q=0.9',
      },
      body: JSON.stringify({
        context: { client: YTM_CLIENT },
        ...body,
      }),
    },
    12000
  );
}

async function postYtInnertube(
  endpoint: string,
  body: Record<string, any>,
  clientOverride?: Record<string, any>,
  extraHeaders?: Record<string, string>
): Promise<any> {
  const client = clientOverride || YT_WEB_CLIENT;
  return fetchJsonWithTimeout(
    `${YT_BASE}/${endpoint}?prettyPrint=false`,
    {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'User-Agent': extraHeaders?.['User-Agent'] || USER_AGENT,
        Origin: 'https://www.youtube.com',
        Referer: 'https://www.youtube.com/',
        'Accept-Language': 'en-US,en;q=0.9',
        ...(extraHeaders || {}),
      },
      body: JSON.stringify({
        context: { client },
        ...body,
      }),
    },
    12000
  );
}

function getRunsText(node: any): string {
  if (!node) return '';
  if (typeof node === 'string') return node;
  if (typeof node.simpleText === 'string') return node.simpleText;
  if (Array.isArray(node.runs)) {
    return node.runs.map((r: any) => (typeof r?.text === 'string' ? r.text : '')).join('');
  }
  return '';
}

function getBestThumbnail(thumbContainer: any, fallbackVideoId?: string): string {
  const list: any[] =
    thumbContainer?.musicThumbnailRenderer?.thumbnail?.thumbnails ||
    thumbContainer?.croppedSquareThumbnailRenderer?.thumbnail?.thumbnails ||
    thumbContainer?.thumbnail?.thumbnails ||
    thumbContainer?.thumbnails ||
    (Array.isArray(thumbContainer) ? thumbContainer : []);

  if (Array.isArray(list) && list.length > 0) {
    const sorted = [...list]
      .filter((t) => typeof t?.url === 'string' && t.url.length > 0)
      .sort((a, b) => (b.width || 0) - (a.width || 0));
    if (sorted[0]?.url) {
      const url: string = sorted[0].url;
      return url.startsWith('//') ? `https:${url}` : url;
    }
  }
  if (fallbackVideoId && isValidVideoId(fallbackVideoId)) {
    return `https://i.ytimg.com/vi/${fallbackVideoId}/hqdefault.jpg`;
  }
  return '';
}

export function parseDurationToSeconds(duration?: string): number | undefined {
  if (!duration) return undefined;
  const cleaned = duration.trim();
  if (!/^\d{1,2}(:\d{2}){1,2}$/.test(cleaned)) return undefined;
  const parts = cleaned.split(':').map((p) => Number.parseInt(p, 10));
  if (parts.some((n) => Number.isNaN(n))) return undefined;
  if (parts.length === 2) return parts[0] * 60 + parts[1];
  if (parts.length === 3) return parts[0] * 3600 + parts[1] * 60 + parts[2];
  return undefined;
}

export function formatSecondsToDuration(totalSeconds?: number): string {
  if (!totalSeconds || !Number.isFinite(totalSeconds) || totalSeconds <= 0) return '';
  const rounded = Math.round(totalSeconds);
  const hrs = Math.floor(rounded / 3600);
  const mins = Math.floor((rounded % 3600) / 60);
  const secs = rounded % 60;
  if (hrs > 0) {
    return `${hrs}:${String(mins).padStart(2, '0')}:${String(secs).padStart(2, '0')}`;
  }
  return `${mins}:${String(secs).padStart(2, '0')}`;
}

function isDurationString(text: string): boolean {
  return /^\d{1,2}(:\d{2}){1,2}$/.test(text.trim());
}

function isYearString(text: string): boolean {
  return /^(19|20)\d{2}$/.test(text.trim());
}

function isIgnoredSeparator(text: string): boolean {
  const t = text.trim();
  return !t || t === '•' || t === '·' || t === ',' || t === '&' || t === '-';
}

function extractBrowseId(nav: any): string | undefined {
  const id = nav?.browseEndpoint?.browseId;
  return typeof id === 'string' && id.trim() ? id.trim() : undefined;
}

function extractPageType(nav: any): string {
  return (
    nav?.browseEndpoint?.browseEndpointContextSupportedConfigs
      ?.browseEndpointContextMusicConfig?.pageType || ''
  );
}

function extractVideoId(node: any): string | undefined {
  const candidates = [
    node?.playlistItemData?.videoId,
    node?.overlay?.musicItemThumbnailOverlayRenderer?.content?.musicPlayButtonRenderer
      ?.playNavigationEndpoint?.watchEndpoint?.videoId,
    node?.navigationEndpoint?.watchEndpoint?.videoId,
    node?.watchEndpoint?.videoId,
  ];
  for (const c of candidates) {
    if (typeof c === 'string' && isValidVideoId(c)) return c;
  }
  return undefined;
}

function extractPlaylistId(node: any): string | undefined {
  const candidates = [
    node?.navigationEndpoint?.watchPlaylistEndpoint?.playlistId,
    node?.overlay?.musicItemThumbnailOverlayRenderer?.content?.musicPlayButtonRenderer
      ?.playNavigationEndpoint?.watchPlaylistEndpoint?.playlistId,
    node?.navigationEndpoint?.watchEndpoint?.playlistId,
  ];
  for (const c of candidates) {
    if (typeof c === 'string' && c.trim()) return c.trim();
  }
  const browseId = extractBrowseId(node?.navigationEndpoint);
  if (browseId && browseId.startsWith('VL')) {
    return browseId.slice(2);
  }
  return undefined;
}

function hasExplicitBadge(badges: any): boolean {
  if (!Array.isArray(badges)) return false;
  return badges.some(
    (b) =>
      b?.musicInlineBadgeRenderer?.icon?.iconType === 'MUSIC_EXPLICIT_BADGE' ||
      b?.musicInlineBadgeRenderer?.accessibilityData?.accessibilityData?.label === 'Explicit'
  );
}

function parseMetaRuns(runs: any[]): {
  artists: MusicArtistRef[];
  album?: MusicAlbumRef;
  duration?: string;
  year?: string;
  views?: string;
  trackCount?: string;
  typeHint?: MusicItemType;
} {
  const artists: MusicArtistRef[] = [];
  let album: MusicAlbumRef | undefined;
  let duration: string | undefined;
  let year: string | undefined;
  let views: string | undefined;
  let trackCount: string | undefined;
  let typeHint: MusicItemType | undefined;

  for (const run of runs) {
    const text = typeof run?.text === 'string' ? run.text.trim() : '';
    if (isIgnoredSeparator(text)) continue;

    const lower = text.toLowerCase();
    const browseId = extractBrowseId(run?.navigationEndpoint);
    const pageType = extractPageType(run?.navigationEndpoint);

    if (lower === 'song') {
      typeHint = 'song';
      continue;
    }
    if (lower === 'video') {
      typeHint = 'video';
      continue;
    }
    if (lower === 'album' || lower === 'ep' || lower === 'single') {
      typeHint = 'album';
      continue;
    }
    if (lower === 'artist') {
      typeHint = 'artist';
      continue;
    }
    if (lower === 'playlist' || lower === 'community playlist') {
      typeHint = 'playlist';
      continue;
    }

    if (isDurationString(text)) {
      duration = text;
      continue;
    }
    if (isYearString(text)) {
      year = text;
      continue;
    }
    if (/views?|plays?|listeners?|subscribers?/i.test(text)) {
      views = text;
      continue;
    }
    if (/\d+\s*(songs?|tracks?|videos?)/i.test(text)) {
      trackCount = text;
      continue;
    }

    if (pageType === 'MUSIC_PAGE_TYPE_ALBUM' || (browseId && browseId.startsWith('MPREb_'))) {
      album = { name: text, browseId };
      continue;
    }

    if (
      pageType === 'MUSIC_PAGE_TYPE_ARTIST' ||
      pageType === 'MUSIC_PAGE_TYPE_USER_CHANNEL' ||
      (browseId && browseId.startsWith('UC'))
    ) {
      if (!artists.some((a) => a.name === text)) {
        artists.push({ name: text, browseId });
      }
      continue;
    }

    // Fallback plain artist text
    if (!browseId && artists.length === 0 && !/^\d/.test(text)) {
      artists.push({ name: text });
    }
  }

  return { artists, album, duration, year, views, trackCount, typeHint };
}

function parseYtmResponsiveListItem(
  renderer: any,
  shelfTitle = ''
): MusicSearchItem | null {
  if (!renderer) return null;
  const flexColumns: any[] = Array.isArray(renderer.flexColumns) ? renderer.flexColumns : [];
  const fixedColumns: any[] = Array.isArray(renderer.fixedColumns) ? renderer.fixedColumns : [];

  const titleCol = flexColumns[0]?.musicResponsiveListItemFlexColumnRenderer?.text;
  const title = getRunsText(titleCol).trim();
  if (!title) return null;

  const titleRunNav = titleCol?.runs?.[0]?.navigationEndpoint;
  const videoId = extractVideoId(renderer) || titleRunNav?.watchEndpoint?.videoId;
  const browseId = extractBrowseId(renderer.navigationEndpoint) || extractBrowseId(titleRunNav);
  const pageType =
    extractPageType(renderer.navigationEndpoint) || extractPageType(titleRunNav);
  const playlistId = extractPlaylistId(renderer);

  const metaRuns: any[] = [];
  for (let i = 1; i < flexColumns.length; i++) {
    const r = flexColumns[i]?.musicResponsiveListItemFlexColumnRenderer?.text?.runs;
    if (Array.isArray(r)) metaRuns.push(...r);
  }
  const parsedMeta = parseMetaRuns(metaRuns);

  let duration = parsedMeta.duration;
  if (!duration && fixedColumns.length > 0) {
    for (const fc of fixedColumns) {
      const t = getRunsText(fc?.musicResponsiveListItemFixedColumnRenderer?.text).trim();
      if (isDurationString(t)) {
        duration = t;
        break;
      }
    }
  }

  const shelfLower = shelfTitle.toLowerCase();
  let type: MusicItemType = parsedMeta.typeHint || 'song';
  if (pageType === 'MUSIC_PAGE_TYPE_ALBUM' || (browseId && browseId.startsWith('MPREb_'))) {
    type = 'album';
  } else if (
    pageType === 'MUSIC_PAGE_TYPE_ARTIST' ||
    (browseId && browseId.startsWith('UC') && !videoId)
  ) {
    type = 'artist';
  } else if (
    pageType === 'MUSIC_PAGE_TYPE_PLAYLIST' ||
    (browseId && browseId.startsWith('VL')) ||
    (playlistId && !videoId)
  ) {
    type = 'playlist';
  } else if (shelfLower.includes('video')) {
    type = 'video';
  } else if (shelfLower.includes('album') || shelfLower.includes('single')) {
    type = 'album';
  } else if (shelfLower.includes('artist')) {
    type = 'artist';
  } else if (shelfLower.includes('playlist')) {
    type = 'playlist';
  } else if (videoId) {
    type = parsedMeta.typeHint === 'video' ? 'video' : 'song';
  }

  const subtitle = flexColumns
    .slice(1)
    .map((fc) => getRunsText(fc?.musicResponsiveListItemFlexColumnRenderer?.text).trim())
    .filter(Boolean)
    .join(' · ');

  return {
    type,
    videoId,
    browseId,
    playlistId,
    title,
    subtitle: subtitle || parsedMeta.artists.map((a) => a.name).join(', '),
    artists: parsedMeta.artists,
    album: parsedMeta.album,
    duration,
    durationSeconds: parseDurationToSeconds(duration),
    thumbnail: getBestThumbnail(renderer.thumbnail, videoId),
    year: parsedMeta.year,
    trackCount: parsedMeta.trackCount,
    views: parsedMeta.views,
    isExplicit: hasExplicitBadge(renderer.badges),
  };
}

function parseYtmTwoRowItem(renderer: any, shelfTitle = ''): MusicSearchItem | null {
  if (!renderer) return null;
  const title = getRunsText(renderer.title).trim();
  if (!title) return null;

  const nav = renderer.navigationEndpoint;
  const browseId = extractBrowseId(nav);
  const pageType = extractPageType(nav);
  const videoId = extractVideoId(renderer);
  const playlistId = extractPlaylistId(renderer);
  const subtitleRuns = Array.isArray(renderer.subtitle?.runs) ? renderer.subtitle.runs : [];
  const parsedMeta = parseMetaRuns(subtitleRuns);
  const shelfLower = shelfTitle.toLowerCase();

  let type: MusicItemType = parsedMeta.typeHint || 'album';
  if (pageType === 'MUSIC_PAGE_TYPE_ALBUM' || (browseId && browseId.startsWith('MPREb_'))) {
    type = 'album';
  } else if (pageType === 'MUSIC_PAGE_TYPE_ARTIST' || (browseId && browseId.startsWith('UC'))) {
    type = 'artist';
  } else if (
    pageType === 'MUSIC_PAGE_TYPE_PLAYLIST' ||
    (browseId && browseId.startsWith('VL')) ||
    (playlistId && !videoId)
  ) {
    type = 'playlist';
  } else if (videoId) {
    type = shelfLower.includes('video') ? 'video' : 'song';
  }

  return {
    type,
    videoId,
    browseId,
    playlistId,
    title,
    subtitle: getRunsText(renderer.subtitle).trim(),
    artists: parsedMeta.artists,
    album: parsedMeta.album,
    duration: parsedMeta.duration,
    durationSeconds: parseDurationToSeconds(parsedMeta.duration),
    thumbnail: getBestThumbnail(renderer.thumbnailRenderer, videoId),
    year: parsedMeta.year,
    trackCount: parsedMeta.trackCount,
    views: parsedMeta.views,
    isExplicit: hasExplicitBadge(renderer.subtitleBadges),
  };
}

interface TtlCacheEntry<T> {
  expiresAt: number;
  value: T;
}

const SEARCH_CACHE_TTL_MS = 3 * 60 * 1000;
const SEARCH_CACHE_MAX_ENTRIES = 150;
const SUGGESTION_CACHE_TTL_MS = 5 * 60 * 1000;
const SUGGESTION_CACHE_MAX_ENTRIES = 250;

const ytmSearchCache = new Map<string, TtlCacheEntry<MusicSearchResponse>>();
const ytmSearchInFlight = new Map<string, Promise<MusicSearchResponse>>();

const ytSearchCache = new Map<string, TtlCacheEntry<MusicSearchResponse>>();
const ytSearchInFlight = new Map<string, Promise<MusicSearchResponse>>();

const suggestionCache = new Map<string, TtlCacheEntry<string[]>>();
const suggestionInFlight = new Map<string, Promise<string[]>>();

function readTtlCache<T>(cache: Map<string, TtlCacheEntry<T>>, key: string): T | null {
  const hit = cache.get(key);
  if (!hit) return null;
  if (hit.expiresAt <= Date.now()) {
    cache.delete(key);
    return null;
  }
  // Refresh LRU recency
  cache.delete(key);
  cache.set(key, hit);
  return hit.value;
}

function writeTtlCache<T>(
  cache: Map<string, TtlCacheEntry<T>>,
  key: string,
  value: T,
  ttlMs: number,
  maxEntries: number
): void {
  if (cache.has(key)) {
    cache.delete(key);
  } else if (cache.size >= maxEntries) {
    const oldestKey = cache.keys().next().value;
    if (oldestKey !== undefined) cache.delete(oldestKey);
  }
  cache.set(key, { expiresAt: Date.now() + ttlMs, value });
}

/**
 * 1. Search YouTube Music (/api/search?q=&filter=)
 */
export async function searchYouTubeMusic(
  query: string,
  filter = ''
): Promise<MusicSearchResponse> {
  const cleanQuery = query.trim();
  const cleanFilter = filter.trim().toLowerCase();
  const cacheKey = `${cleanQuery.toLowerCase()}|${cleanFilter}`;

  const cached = readTtlCache(ytmSearchCache, cacheKey);
  if (cached) {
    return { ...cached, query: cleanQuery };
  }

  const pending = ytmSearchInFlight.get(cacheKey);
  if (pending) {
    const shared = await pending;
    return { ...shared, query: cleanQuery };
  }

  const promise = (async (): Promise<MusicSearchResponse> => {
    const params = YTM_FILTER_PARAMS[cleanFilter];

    const payload: Record<string, any> = { query: cleanQuery };
    if (params) payload.params = params;

    const data = await postYtmInnertube('search', payload);
  const results: MusicSearchItem[] = [];
  const seen = new Set<string>();

  const pushUnique = (item: MusicSearchItem | null) => {
    if (!item) return;
    const key = `${item.type}:${item.videoId || item.browseId || item.playlistId || item.title}`;
    if (seen.has(key)) return;
    seen.add(key);
    results.push(item);
  };

  const tabs = data?.contents?.tabbedSearchResultsRenderer?.tabs || [];
  for (const tab of tabs) {
    const sections = tab?.tabRenderer?.content?.sectionListRenderer?.contents || [];
    for (const section of sections) {
      const cardShelf = section?.musicCardShelfRenderer;
      if (cardShelf) {
        const cardTitle = getRunsText(cardShelf.title).trim();
        const nav = cardShelf.title?.runs?.[0]?.navigationEndpoint;
        const vid =
          nav?.watchEndpoint?.videoId ||
          cardShelf.onTap?.watchEndpoint?.videoId ||
          cardShelf.buttons?.[0]?.buttonRenderer?.command?.watchEndpoint?.videoId;
        const bid = extractBrowseId(nav) || extractBrowseId(cardShelf.onTap);
        const pageType = extractPageType(nav) || extractPageType(cardShelf.onTap);
        const subRuns = Array.isArray(cardShelf.subtitle?.runs) ? cardShelf.subtitle.runs : [];
        const meta = parseMetaRuns(subRuns);

        if (cardTitle && (vid || bid)) {
          let type: MusicItemType = meta.typeHint || 'song';
          if (pageType === 'MUSIC_PAGE_TYPE_ALBUM' || bid?.startsWith('MPREb_')) type = 'album';
          else if (pageType === 'MUSIC_PAGE_TYPE_ARTIST' || (bid?.startsWith('UC') && !vid)) {
            type = 'artist';
          } else if (pageType === 'MUSIC_PAGE_TYPE_PLAYLIST' || bid?.startsWith('VL')) {
            type = 'playlist';
          }

          pushUnique({
            type,
            videoId: vid,
            browseId: bid,
            playlistId: bid?.startsWith('VL') ? bid.slice(2) : undefined,
            title: cardTitle,
            subtitle: getRunsText(cardShelf.subtitle).trim(),
            artists: meta.artists,
            album: meta.album,
            duration: meta.duration,
            durationSeconds: parseDurationToSeconds(meta.duration),
            thumbnail: getBestThumbnail(cardShelf.thumbnail, vid),
            year: meta.year,
          });
        }

        const nested = Array.isArray(cardShelf.contents) ? cardShelf.contents : [];
        for (const item of nested) {
          if (item?.musicResponsiveListItemRenderer) {
            pushUnique(parseYtmResponsiveListItem(item.musicResponsiveListItemRenderer, 'Top result'));
          }
        }
      }

      const shelf = section?.musicShelfRenderer;
      if (shelf) {
        const shelfTitle = getRunsText(shelf.title);
        const items = Array.isArray(shelf.contents) ? shelf.contents : [];
        for (const entry of items) {
          if (entry?.musicResponsiveListItemRenderer) {
            pushUnique(parseYtmResponsiveListItem(entry.musicResponsiveListItemRenderer, shelfTitle));
          }
        }
      }
    }
  }

  const response: MusicSearchResponse = {
    query: cleanQuery,
    filter: cleanFilter || 'all',
    source: 'ytmusic',
    results: results.slice(0, 40),
  };
  writeTtlCache(ytmSearchCache, cacheKey, response, SEARCH_CACHE_TTL_MS, SEARCH_CACHE_MAX_ENTRIES);
  return response;
  })();

  ytmSearchInFlight.set(cacheKey, promise);
  try {
    return await promise;
  } finally {
    ytmSearchInFlight.delete(cacheKey);
  }
}

/**
 * 2. Search YouTube (/api/yt_search?q=&filter=)
 */
export async function searchYouTube(
  query: string,
  filter = ''
): Promise<MusicSearchResponse> {
  const cleanQuery = query.trim();
  const cleanFilter = filter.trim().toLowerCase();
  const cacheKey = `${cleanQuery.toLowerCase()}|${cleanFilter}`;

  const cached = readTtlCache(ytSearchCache, cacheKey);
  if (cached) {
    return { ...cached, query: cleanQuery };
  }

  const pending = ytSearchInFlight.get(cacheKey);
  if (pending) {
    const shared = await pending;
    return { ...shared, query: cleanQuery };
  }

  const promise = (async (): Promise<MusicSearchResponse> => {
    const params = YT_FILTER_PARAMS[cleanFilter];

    const payload: Record<string, any> = { query: cleanQuery };
    if (params) payload.params = params;

    const data = await postYtInnertube('search', payload);
  const results: MusicSearchItem[] = [];
  const seen = new Set<string>();

  const sections =
    data?.contents?.twoColumnSearchResultsRenderer?.primaryContents?.sectionListRenderer
      ?.contents || [];

  for (const section of sections) {
    const items = section?.itemSectionRenderer?.contents || [];
    for (const entry of items) {
      if (entry?.videoRenderer) {
        const v = entry.videoRenderer;
        const videoId = typeof v.videoId === 'string' ? v.videoId : '';
        if (!isValidVideoId(videoId) || seen.has(`v:${videoId}`)) continue;
        seen.add(`v:${videoId}`);

        const title = getRunsText(v.title).trim();
        const channelName = getRunsText(v.ownerText || v.longBylineText).trim();
        const channelBrowseId =
          v.ownerText?.runs?.[0]?.navigationEndpoint?.browseEndpoint?.browseId ||
          v.longBylineText?.runs?.[0]?.navigationEndpoint?.browseEndpoint?.browseId;
        const duration = getRunsText(v.lengthText).trim() || undefined;
        const views = getRunsText(v.shortViewCountText || v.viewCountText).trim() || undefined;
        const published = getRunsText(v.publishedTimeText).trim() || undefined;

        results.push({
          type: 'video',
          videoId,
          title,
          subtitle: [channelName, views, published].filter(Boolean).join(' · '),
          artists: channelName ? [{ name: channelName, browseId: channelBrowseId }] : [],
          duration,
          durationSeconds: parseDurationToSeconds(duration),
          thumbnail: getBestThumbnail(v.thumbnail, videoId),
          views,
        });
      } else if (entry?.channelRenderer) {
        const c = entry.channelRenderer;
        const browseId = typeof c.channelId === 'string' ? c.channelId : '';
        if (!browseId || seen.has(`c:${browseId}`)) continue;
        seen.add(`c:${browseId}`);

        const title = getRunsText(c.title).trim();
        const subs = getRunsText(c.videoCountText || c.subscriberCountText).trim();
        results.push({
          type: 'artist',
          browseId,
          title,
          subtitle: subs || 'Channel',
          artists: [{ name: title, browseId }],
          thumbnail: getBestThumbnail(c.thumbnail),
          views: subs || undefined,
        });
      } else if (entry?.playlistRenderer) {
        const p = entry.playlistRenderer;
        const playlistId = typeof p.playlistId === 'string' ? p.playlistId : '';
        if (!playlistId || seen.has(`p:${playlistId}`)) continue;
        seen.add(`p:${playlistId}`);

        const title = getRunsText(p.title).trim();
        const author = getRunsText(p.shortBylineText || p.longBylineText).trim();
        const count = p.videoCount ? `${p.videoCount} videos` : undefined;

        results.push({
          type: 'playlist',
          playlistId,
          browseId: `VL${playlistId}`,
          title,
          subtitle: [author, count].filter(Boolean).join(' · '),
          artists: author ? [{ name: author }] : [],
          thumbnail: getBestThumbnail(p.thumbnails?.[0] || p.thumbnail),
          trackCount: count,
        });
      }
    }
  }

  const response: MusicSearchResponse = {
    query: cleanQuery,
    filter: cleanFilter || 'all',
    source: 'youtube',
    results: results.slice(0, 40),
  };
  writeTtlCache(ytSearchCache, cacheKey, response, SEARCH_CACHE_TTL_MS, SEARCH_CACHE_MAX_ENTRIES);
  return response;
  })();

  ytSearchInFlight.set(cacheKey, promise);
  try {
    return await promise;
  } finally {
    ytSearchInFlight.delete(cacheKey);
  }
}

/**
 * 3. Search Suggestions / Autocomplete (/api/search/suggestions?q=)
 */
export async function getSearchSuggestions(query: string): Promise<string[]> {
  const cleanQuery = query.trim();
  if (!cleanQuery) return [];

  const cacheKey = cleanQuery.toLowerCase();
  const cached = readTtlCache(suggestionCache, cacheKey);
  if (cached) return cached;

  const pending = suggestionInFlight.get(cacheKey);
  if (pending) return pending;

  const promise = (async (): Promise<string[]> => {
    try {
      const data = await postYtmInnertube('music/get_search_suggestions', { input: cleanQuery });
      const suggestions: string[] = [];
      const seen = new Set<string>();
      const sections = data?.contents || [];

      for (const section of sections) {
        const items = section?.searchSuggestionsSectionRenderer?.contents || [];
        for (const item of items) {
          const text =
            item?.searchSuggestionRenderer?.navigationEndpoint?.searchEndpoint?.query ||
            getRunsText(item?.searchSuggestionRenderer?.suggestion) ||
            getRunsText(item?.historySuggestionRenderer?.suggestion);
          const clean = typeof text === 'string' ? text.trim() : '';
          if (clean && !seen.has(clean.toLowerCase())) {
            seen.add(clean.toLowerCase());
            suggestions.push(clean);
          }
        }
      }

      if (suggestions.length > 0) {
        const trimmed = suggestions.slice(0, 10);
        writeTtlCache(
          suggestionCache,
          cacheKey,
          trimmed,
          SUGGESTION_CACHE_TTL_MS,
          SUGGESTION_CACHE_MAX_ENTRIES
        );
        return trimmed;
      }
    } catch {
      // Fallback to Google YouTube Suggest API
    }

    try {
      const url = `https://suggestqueries-clients6.youtube.com/complete/search?client=youtube&ds=yt&q=${encodeURIComponent(cleanQuery)}`;
      const controller = new AbortController();
      const timer = setTimeout(() => controller.abort(), 5000);
      try {
        const res = await fetch(url, {
          headers: { 'User-Agent': USER_AGENT },
          signal: controller.signal,
        });
        const text = await res.text();
        const match = text.match(/\((\[[\s\S]*\])\)/);
        if (match) {
          const parsed = JSON.parse(match[1]);
          const list = Array.isArray(parsed?.[1]) ? parsed[1] : [];
          const trimmed = list
            .map((entry: any) =>
              Array.isArray(entry) && typeof entry[0] === 'string' ? entry[0] : ''
            )
            .filter(Boolean)
            .slice(0, 10);
          if (trimmed.length > 0) {
            writeTtlCache(
              suggestionCache,
              cacheKey,
              trimmed,
              SUGGESTION_CACHE_TTL_MS,
              SUGGESTION_CACHE_MAX_ENTRIES
            );
          }
          return trimmed;
        }
      } finally {
        clearTimeout(timer);
      }
    } catch {
      // ignore fallback failure
    }

    return [];
  })();

  suggestionInFlight.set(cacheKey, promise);
  try {
    return await promise;
  } finally {
    suggestionInFlight.delete(cacheKey);
  }
}

/**
 * 4. Song details + artist/album links + related queue (/api/songs/:videoId)
 */
export async function getSongDetails(videoId: string): Promise<MusicSongDetails> {
  let title = '';
  let artists: MusicArtistRef[] = [];
  let album: MusicAlbumRef | undefined;
  let duration: string | undefined;
  let thumbnail = `https://i.ytimg.com/vi/${videoId}/hqdefault.jpg`;
  let lyricsBrowseId: string | undefined;
  const related: MusicSearchItem[] = [];

  try {
    const data = await postYtmInnertube('next', {
      videoId,
      playlistId: `RDAMVM${videoId}`,
      isAudioOnly: true,
    });

    const tabs =
      data?.contents?.singleColumnMusicWatchNextResultsRenderer?.tabbedRenderer
        ?.watchNextTabbedResultsRenderer?.tabs || [];

    for (const tab of tabs) {
      const renderer = tab?.tabRenderer;
      const tabTitle = String(renderer?.title || '').toLowerCase();
      if (tabTitle === 'lyrics') {
        const lid = renderer?.endpoint?.browseEndpoint?.browseId;
        if (typeof lid === 'string' && lid.trim()) lyricsBrowseId = lid.trim();
      }

      const playlistPanel =
        renderer?.content?.musicQueueRenderer?.content?.playlistPanelRenderer;
      if (playlistPanel && Array.isArray(playlistPanel.contents)) {
        for (const item of playlistPanel.contents) {
          const v = item?.playlistPanelVideoRenderer;
          if (!v) continue;
          const vid = typeof v.videoId === 'string' ? v.videoId : '';
          const vTitle = getRunsText(v.title).trim();
          const bylineRuns = Array.isArray(v.longBylineText?.runs)
            ? v.longBylineText.runs
            : Array.isArray(v.shortBylineText?.runs)
            ? v.shortBylineText.runs
            : [];
          const meta = parseMetaRuns(bylineRuns);
          const vDuration = getRunsText(v.lengthText).trim() || meta.duration;
          const vThumb = getBestThumbnail(v.thumbnail, vid);

          if (vid === videoId || (!title && v.selected)) {
            title = vTitle || title;
            if (meta.artists.length > 0) artists = meta.artists;
            if (meta.album) album = meta.album;
            if (vDuration) duration = vDuration;
            if (vThumb) thumbnail = vThumb;
          } else if (isValidVideoId(vid) && vTitle) {
            related.push({
              type: 'song',
              videoId: vid,
              title: vTitle,
              subtitle: meta.artists.map((a) => a.name).join(', '),
              artists: meta.artists,
              album: meta.album,
              duration: vDuration,
              durationSeconds: parseDurationToSeconds(vDuration),
              thumbnail: vThumb,
            });
          }
        }
      }
    }
  } catch {
    // Fall back to oEmbed below
  }

  if (!title) {
    try {
      const oembed = await fetchJsonWithTimeout(
        `https://www.youtube.com/oembed?url=${encodeURIComponent(
          `https://www.youtube.com/watch?v=${videoId}`
        )}&format=json`,
        { headers: { 'User-Agent': USER_AGENT } },
        6000
      );
      if (typeof oembed?.title === 'string') title = oembed.title;
      if (typeof oembed?.author_name === 'string' && artists.length === 0) {
        artists = [{ name: oembed.author_name.replace(/\s*-\s*Topic$/i, '') }];
      }
      if (typeof oembed?.thumbnail_url === 'string') thumbnail = oembed.thumbnail_url;
    } catch {
      title = 'Unknown Track';
    }
  }

  return {
    videoId,
    title: title || 'Unknown Track',
    subtitle: [artists.map((a) => a.name).join(', '), album?.name].filter(Boolean).join(' · '),
    artists,
    album,
    duration,
    durationSeconds: parseDurationToSeconds(duration),
    thumbnail,
    lyricsBrowseId,
    related: related.slice(0, 20),
  };
}

/**
 * 5. Album details + tracks (/api/albums/:browseId)
 */
export async function getAlbumDetails(browseId: string): Promise<MusicAlbumDetails> {
  const data = await postYtmInnertube('browse', { browseId });

  const header =
    data?.header?.musicDetailHeaderRenderer ||
    data?.contents?.twoColumnBrowseResultsRenderer?.tabs?.[0]?.tabRenderer?.content
      ?.sectionListRenderer?.contents?.[0]?.musicResponsiveHeaderRenderer ||
    data?.header?.musicResponsiveHeaderRenderer;

  const title = getRunsText(header?.title).trim() || 'Album';
  const subtitleRuns = [
    ...(Array.isArray(header?.subtitle?.runs) ? header.subtitle.runs : []),
    ...(Array.isArray(header?.straplineTextOne?.runs) ? header.straplineTextOne.runs : []),
  ];
  const secondSubtitleRuns = Array.isArray(header?.secondSubtitle?.runs)
    ? header.secondSubtitle.runs
    : [];
  const meta = parseMetaRuns([...subtitleRuns, ...secondSubtitleRuns]);
  const thumbnail = getBestThumbnail(header?.thumbnail);
  const description = getRunsText(
    header?.description?.musicDescriptionShelfRenderer?.description || header?.description
  ).trim();

  const tracks: MusicAlbumTrack[] = [];
  const shelfSections =
    data?.contents?.twoColumnBrowseResultsRenderer?.secondaryContents?.sectionListRenderer
      ?.contents ||
    data?.contents?.singleColumnBrowseResultsRenderer?.tabs?.[0]?.tabRenderer?.content
      ?.sectionListRenderer?.contents ||
    [];

  let audioPlaylistId: string | undefined;

  for (const section of shelfSections) {
    const shelf = section?.musicShelfRenderer;
    if (!shelf || !Array.isArray(shelf.contents)) continue;
    for (let i = 0; i < shelf.contents.length; i++) {
      const r = shelf.contents[i]?.musicResponsiveListItemRenderer;
      if (!r) continue;
      const item = parseYtmResponsiveListItem(r, 'Songs');
      if (!item?.videoId) continue;
      if (!audioPlaylistId && item.playlistId) audioPlaylistId = item.playlistId;

      tracks.push({
        videoId: item.videoId,
        title: item.title,
        artists: item.artists.length > 0 ? item.artists : meta.artists,
        duration: item.duration,
        durationSeconds: item.durationSeconds,
        trackNumber: tracks.length + 1,
        thumbnail: item.thumbnail || thumbnail,
        isExplicit: item.isExplicit,
      });
    }
  }

  return {
    browseId,
    audioPlaylistId,
    title,
    subtitle: getRunsText(header?.subtitle).trim(),
    artists: meta.artists,
    year: meta.year,
    trackCount: meta.trackCount || (tracks.length > 0 ? `${tracks.length} songs` : undefined),
    duration: meta.duration,
    description: description || undefined,
    thumbnail,
    tracks,
  };
}

/**
 * 6. Artist profile + discography (/api/artists/:browseId)
 */
export async function getArtistDetails(browseId: string): Promise<MusicArtistDetails> {
  const data = await postYtmInnertube('browse', { browseId });

  const header =
    data?.header?.musicImmersiveHeaderRenderer ||
    data?.header?.musicVisualHeaderRenderer ||
    data?.header?.musicDetailHeaderRenderer;

  const name = getRunsText(header?.title).trim() || 'Artist';
  const description = getRunsText(header?.description).trim() || undefined;
  const subscribers =
    getRunsText(
      header?.subscriptionButton?.subscribeButtonRenderer?.longSubscriberCountText ||
        header?.subscriptionButton?.subscribeButtonRenderer?.subscriberCountText
    ).trim() || undefined;
  const thumbnail = getBestThumbnail(header?.thumbnail || header?.foregroundThumbnail);

  const topSongs: MusicSearchItem[] = [];
  const albums: MusicSearchItem[] = [];
  const singles: MusicSearchItem[] = [];
  const videos: MusicSearchItem[] = [];
  const playlists: MusicSearchItem[] = [];
  const relatedArtists: MusicSearchItem[] = [];

  const sections =
    data?.contents?.singleColumnBrowseResultsRenderer?.tabs?.[0]?.tabRenderer?.content
      ?.sectionListRenderer?.contents || [];

  for (const section of sections) {
    const shelf = section?.musicShelfRenderer;
    if (shelf) {
      const shelfTitle = getRunsText(shelf.title).trim();
      const shelfLower = shelfTitle.toLowerCase();
      const contents = Array.isArray(shelf.contents) ? shelf.contents : [];
      for (const entry of contents) {
        const parsed = parseYtmResponsiveListItem(
          entry?.musicResponsiveListItemRenderer,
          shelfTitle
        );
        if (!parsed) continue;
        if (shelfLower.includes('video')) {
          videos.push(parsed);
        } else {
          topSongs.push(parsed);
        }
      }
    }

    const carousel = section?.musicCarouselShelfRenderer;
    if (carousel) {
      const carouselTitle = getRunsText(
        carousel?.header?.musicCarouselShelfBasicHeaderRenderer?.title
      ).trim();
      const lower = carouselTitle.toLowerCase();
      const contents = Array.isArray(carousel.contents) ? carousel.contents : [];

      for (const entry of contents) {
        const parsed = entry?.musicTwoRowItemRenderer
          ? parseYtmTwoRowItem(entry.musicTwoRowItemRenderer, carouselTitle)
          : entry?.musicResponsiveListItemRenderer
          ? parseYtmResponsiveListItem(entry.musicResponsiveListItemRenderer, carouselTitle)
          : null;
        if (!parsed) continue;

        if (lower.includes('album')) {
          albums.push({ ...parsed, type: 'album' });
        } else if (lower.includes('single') || lower.includes('ep')) {
          singles.push({ ...parsed, type: 'album' });
        } else if (lower.includes('video')) {
          videos.push({ ...parsed, type: 'video' });
        } else if (lower.includes('playlist') || lower.includes('featured')) {
          playlists.push({ ...parsed, type: 'playlist' });
        } else if (lower.includes('fan') || lower.includes('similar') || lower.includes('artist')) {
          relatedArtists.push({ ...parsed, type: 'artist' });
        } else if (parsed.type === 'album') {
          albums.push(parsed);
        }
      }
    }
  }

  return {
    browseId,
    name,
    description,
    subscribers,
    thumbnail,
    topSongs: topSongs.slice(0, 15),
    albums: albums.slice(0, 20),
    singles: singles.slice(0, 20),
    videos: videos.slice(0, 15),
    playlists: playlists.slice(0, 15),
    relatedArtists: relatedArtists.slice(0, 15),
  };
}

/**
 * 7. Playlist tracks (/api/playlists/:playlistId)
 */
export async function getPlaylistDetails(playlistId: string): Promise<MusicPlaylistDetails> {
  const cleanId = playlistId.startsWith('VL') ? playlistId.slice(2) : playlistId;
  const browseId = `VL${cleanId}`;
  const data = await postYtmInnertube('browse', { browseId });

  const header =
    data?.header?.musicDetailHeaderRenderer ||
    data?.header?.musicEditablePlaylistDetailHeaderRenderer?.header?.musicDetailHeaderRenderer ||
    data?.contents?.twoColumnBrowseResultsRenderer?.tabs?.[0]?.tabRenderer?.content
      ?.sectionListRenderer?.contents?.[0]?.musicResponsiveHeaderRenderer;

  const title = getRunsText(header?.title).trim() || 'Playlist';
  const subtitleText = getRunsText(header?.subtitle).trim();
  const secondSubText = getRunsText(header?.secondSubtitle).trim();
  const author =
    getRunsText(header?.straplineTextOne).trim() ||
    subtitleText.split('•')[1]?.trim() ||
    undefined;
  const description =
    getRunsText(
      header?.description?.musicDescriptionShelfRenderer?.description || header?.description
    ).trim() || undefined;
  const thumbnail = getBestThumbnail(header?.thumbnail);

  const tracks: MusicAlbumTrack[] = [];
  const sections =
    data?.contents?.twoColumnBrowseResultsRenderer?.secondaryContents?.sectionListRenderer
      ?.contents ||
    data?.contents?.singleColumnBrowseResultsRenderer?.tabs?.[0]?.tabRenderer?.content
      ?.sectionListRenderer?.contents ||
    [];

  for (const section of sections) {
    const shelf = section?.musicPlaylistShelfRenderer || section?.musicShelfRenderer;
    if (!shelf || !Array.isArray(shelf.contents)) continue;
    for (const entry of shelf.contents) {
      const item = parseYtmResponsiveListItem(entry?.musicResponsiveListItemRenderer, 'Playlist');
      if (!item?.videoId) continue;
      tracks.push({
        videoId: item.videoId,
        title: item.title,
        artists: item.artists,
        duration: item.duration,
        durationSeconds: item.durationSeconds,
        trackNumber: tracks.length + 1,
        thumbnail: item.thumbnail || thumbnail,
        isExplicit: item.isExplicit,
      });
    }
  }

  return {
    playlistId: cleanId,
    browseId,
    title,
    author,
    description,
    trackCount: secondSubText.split('•')[0]?.trim() || `${tracks.length} tracks`,
    duration: secondSubText.split('•')[1]?.trim() || undefined,
    thumbnail,
    tracks: tracks.slice(0, 100),
  };
}

/**
 * 8. Song -> Artist -> Albums Chain (/api/chain/:videoId)
 */
export async function getSongArtistAlbumChain(videoId: string): Promise<MusicChainResponse> {
  const song = await getSongDetails(videoId);

  let primaryArtistBrowseId = song.artists.find((a) => a.browseId)?.browseId;
  if (!primaryArtistBrowseId && song.artists[0]?.name) {
    try {
      const artistSearch = await searchYouTubeMusic(song.artists[0].name, 'artists');
      primaryArtistBrowseId = artistSearch.results.find((r) => r.browseId)?.browseId;
    } catch {
      // ignore
    }
  }

  const [artist, currentAlbum] = await Promise.all([
    primaryArtistBrowseId
      ? getArtistDetails(primaryArtistBrowseId).catch(() => null)
      : Promise.resolve(null),
    song.album?.browseId
      ? getAlbumDetails(song.album.browseId).catch(() => null)
      : Promise.resolve(null),
  ]);

  return {
    videoId,
    song,
    artist,
    albums: artist?.albums || [],
    singles: artist?.singles || [],
    topSongs: artist?.topSongs || [],
    currentAlbum,
  };
}

// =============================================================================
// Full-Track Audio Stream Resolution Pipeline
// Tier 1: Direct YouTube Innertube Audio (with visitorData, sorted highest bitrate first)
// Tier 2: Multi-Pass Full-Track Catalog Match (320k -> 160k -> 96k, verified full length)
// Tier 3: Seamless Full-Track YouTube IFrame Player Fallback (zero 30s previews)
// =============================================================================

let cachedVisitorData: { value: string; expiresAt: number } | null = null;

async function getYouTubeVisitorData(): Promise<string> {
  const now = Date.now();
  if (cachedVisitorData && cachedVisitorData.expiresAt > now) {
    return cachedVisitorData.value;
  }
  try {
    const guide = await postYtInnertube('visitor_id', {}, {
      clientName: 'ANDROID_VR',
      clientVersion: '1.60.19',
      hl: 'en',
      gl: 'US',
    });
    const vd =
      typeof guide?.responseContext?.visitorData === 'string'
        ? guide.responseContext.visitorData
        : '';
    if (vd) {
      cachedVisitorData = { value: vd, expiresAt: now + 15 * 60 * 1000 };
      return vd;
    }
  } catch {
    // Proceed without visitorData
  }
  return '';
}

async function resolveDirectYouTubeStreams(videoId: string): Promise<{
  title?: string;
  author?: string;
  durationSeconds?: number;
  streams: MusicAudioStreamOption[];
}> {
  const visitorData = await getYouTubeVisitorData();

  const clients = [
    {
      client: {
        clientName: 'ANDROID_VR',
        clientVersion: '1.60.19',
        deviceMake: 'Oculus',
        deviceModel: 'Quest 3',
        osName: 'Android',
        osVersion: '12L',
        hl: 'en',
        gl: 'US',
        ...(visitorData ? { visitorData } : {}),
      },
      headers: {
        'User-Agent':
          'com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip',
        'X-YouTube-Client-Name': '28',
        'X-YouTube-Client-Version': '1.60.19',
        ...(visitorData ? { 'X-Goog-Visitor-Id': visitorData } : {}),
      },
    },
    {
      client: {
        clientName: 'IOS',
        clientVersion: '19.45.4',
        deviceMake: 'Apple',
        deviceModel: 'iPhone16,2',
        osName: 'iPhone',
        osVersion: '18.1.0.22B83',
        hl: 'en',
        gl: 'US',
        ...(visitorData ? { visitorData } : {}),
      },
      headers: {
        'User-Agent':
          'com.google.ios.youtube/19.45.4 (iPhone16,2; U; CPU iOS 18_1_0 like Mac OS X;)',
        'X-YouTube-Client-Name': '5',
        'X-YouTube-Client-Version': '19.45.4',
        ...(visitorData ? { 'X-Goog-Visitor-Id': visitorData } : {}),
      },
    },
    {
      client: {
        clientName: 'TVHTML5_SIMPLY_EMBEDDED_PLAYER',
        clientVersion: '2.0',
        hl: 'en',
        gl: 'US',
        ...(visitorData ? { visitorData } : {}),
      },
      headers: {
        'User-Agent': USER_AGENT,
        'X-YouTube-Client-Name': '85',
        'X-YouTube-Client-Version': '2.0',
        ...(visitorData ? { 'X-Goog-Visitor-Id': visitorData } : {}),
      },
    },
  ];

  for (const cfg of clients) {
    try {
      const data = await postYtInnertube(
        'player',
        { videoId, contentCheckOk: true, racyCheckOk: true },
        cfg.client,
        cfg.headers
      );
      if (data?.playabilityStatus?.status !== 'OK') continue;

      const adaptive = Array.isArray(data?.streamingData?.adaptiveFormats)
        ? data.streamingData.adaptiveFormats
        : [];
      const audioFormats = adaptive
        .filter(
          (f: any) =>
            typeof f?.url === 'string' &&
            typeof f?.mimeType === 'string' &&
            f.mimeType.startsWith('audio/') &&
            isSafeMediaProxyUrl(f.url) !== null
        )
        .sort((a: any, b: any) => (Number(b.bitrate) || 0) - (Number(a.bitrate) || 0));

      if (audioFormats.length > 0) {
        const streams: MusicAudioStreamOption[] = audioFormats.slice(0, 5).map((f: any) => {
          const bps = Number(f.bitrate) || 128000;
          return {
            url: f.url,
            proxyUrl: buildProxyAudioUrl(f.url),
            mimeType: String(f.mimeType).split(';')[0] || 'audio/mp4',
            bitrate: bps,
            audioQuality:
              bps >= 250000
                ? 'High (256k)'
                : bps >= 150000
                ? 'Standard (160k)'
                : bps >= 90000
                ? 'Economy (96k)'
                : 'Saver (64k)',
            source: 'youtube',
            isFullTrack: true,
            itag: typeof f.itag === 'number' ? f.itag : undefined,
            contentLength: f.contentLength ? Number(f.contentLength) : undefined,
          };
        });

        return {
          title: data?.videoDetails?.title,
          author: data?.videoDetails?.author,
          durationSeconds: data?.videoDetails?.lengthSeconds
            ? Number(data.videoDetails.lengthSeconds)
            : undefined,
          streams,
        };
      }
    } catch {
      // Try next client
    }
  }

  return { streams: [] };
}

function normalizeForMatch(s: string): string {
  return s
    .toLowerCase()
    .replace(/\([^)]*\)|\[[^\]]*\]/g, ' ')
    .replace(/[^a-z0-9\s]/g, ' ')
    .replace(/\s+/g, ' ')
    .trim();
}

function decodeHtmlEntities(str: string): string {
  return str
    .replace(/&quot;/g, '"')
    .replace(/&#039;/g, "'")
    .replace(/&amp;/g, '&')
    .replace(/&lt;/g, '<')
    .replace(/&gt;/g, '>');
}

function extractCleanTitleAndArtist(
  rawTitle: string,
  rawArtist: string
): { cleanTitle: string; cleanArtist: string; queries: string[] } {
  const strippedTitle = rawTitle
    .replace(
      /\([^)]*(?:official|video|audio|lyrics?|hd|4k|visualizer|remaster|full\s*song|music\s*video|lyric\s*video|status|slowed|reverb)[^)]*\)/gi,
      ''
    )
    .replace(/\[[^\]]*\]/g, '')
    .replace(/\s*\|\s*.*$/, '')
    .replace(/\s+/g, ' ')
    .trim();

  let cleanTitle = strippedTitle;
  let cleanArtist = rawArtist
    .replace(/\s*-\s*Topic$/i, '')
    .replace(/\bVEVO\b/gi, '')
    .replace(/\bOfficial\b/gi, '')
    .trim();

  // Parse "Artist - Song Title" YouTube format when artist hint is generic/channel-like
  const dashSplit = strippedTitle.split(/\s+[-–—]\s+/);
  if (dashSplit.length >= 2) {
    const left = dashSplit[0].trim();
    const right = dashSplit.slice(1).join(' ').trim();
    if (right.length >= 2) {
      if (!cleanArtist || cleanArtist.toLowerCase().includes('records') || cleanArtist.toLowerCase().includes('music')) {
        cleanArtist = left;
      }
      cleanTitle = right;
    }
  }

  const queries: string[] = [];
  const addQuery = (q: string) => {
    const trimmed = q.trim();
    if (trimmed.length >= 2 && !queries.includes(trimmed)) {
      queries.push(trimmed);
    }
  };

  addQuery([cleanTitle, cleanArtist].filter(Boolean).join(' '));
  addQuery(cleanTitle);
  if (strippedTitle !== cleanTitle) {
    addQuery(strippedTitle);
  }

  return { cleanTitle, cleanArtist, queries };
}

async function resolveSaavnFullStreams(
  title: string,
  artist: string,
  targetDurationSec?: number
): Promise<MusicAudioStreamOption[]> {
  const { cleanTitle, cleanArtist, queries } = extractCleanTitleAndArtist(title, artist);
  if (queries.length === 0) return [];

  const normTitle = normalizeForMatch(cleanTitle);
  const normArtist = normalizeForMatch(cleanArtist);

  try {
    let bestItem: any = null;
    let bestScore = -1;

    for (const q of queries.slice(0, 2)) {
      const searchUrl = `https://www.jiosaavn.com/api.php?__call=search.getResults&_format=json&_marker=0&api_version=4&ctx=web6dot0&n=10&p=1&q=${encodeURIComponent(q)}`;
      const json = await fetchJsonWithTimeout(
        searchUrl,
        { headers: { 'User-Agent': USER_AGENT } },
        7000
      ).catch(() => null);
      const results: any[] = Array.isArray(json?.results) ? json.results : [];

      for (const item of results) {
        const encUrl = item?.more_info?.encrypted_media_url;
        if (typeof encUrl !== 'string' || !encUrl) continue;

        const itemDur = Number(item?.more_info?.duration) || 0;
        // Never treat short clips (< 45s) as full tracks when the target track is > 60s
        if (targetDurationSec && targetDurationSec > 60 && itemDur > 0 && itemDur < 45) {
          continue;
        }
        // Reject extreme duration mismatches (> 45s off) so remixes/extended videos fall back to exact YouTube playback
        if (targetDurationSec && itemDur > 0 && Math.abs(targetDurationSec - itemDur) > 45) {
          continue;
        }

        const rawItemTitle = decodeHtmlEntities(String(item.title || ''));
        const itemTitle = normalizeForMatch(rawItemTitle);
        const itemArtists = normalizeForMatch(
          decodeHtmlEntities(
            String(
              item?.more_info?.artistMap?.primary_artists?.map((a: any) => a.name).join(' ') ||
                item?.more_info?.artistMap?.artists?.map((a: any) => a.name).join(' ') ||
                item?.subtitle ||
                ''
            )
          )
        );

        // Skip karaoke/cover/nightcore/lofi knockoffs unless explicitly requested in the title
        const lowerRawItem = rawItemTitle.toLowerCase();
        const lowerReqTitle = title.toLowerCase();
        const suspiciousVariants = ['nightcore', 'karaoke', 'instrumental', '8d audio', 'sped up', 'slowed'];
        if (
          suspiciousVariants.some(
            (v) => lowerRawItem.includes(v) && !lowerReqTitle.includes(v)
          )
        ) {
          continue;
        }

        let artistHits = 0;
        if (normArtist && itemArtists) {
          const artistWords = normArtist.split(' ').filter((w) => w.length > 1);
          artistHits = artistWords.filter((w) => itemArtists.includes(w)).length;
          // When artist is known, require at least one artist token match so we never play a cover by someone else
          if (artistWords.length > 0 && artistHits === 0) {
            continue;
          }
        }

        let score = 0;
        if (itemTitle === normTitle) score += 60;
        else if (normTitle && (itemTitle.includes(normTitle) || normTitle.includes(itemTitle))) {
          score += 38;
        } else {
          const titleWords = normTitle.split(' ').filter((w) => w.length > 2);
          const hits = titleWords.filter((w) => itemTitle.includes(w)).length;
          if (titleWords.length > 0 && hits === titleWords.length) score += 34;
          else score += Math.min(24, hits * 8);
        }

        if (artistHits > 0) {
          score += Math.min(35, artistHits * 15);
        }

        if (targetDurationSec && itemDur > 0) {
          const diff = Math.abs(targetDurationSec - itemDur);
          if (diff <= 5) score += 22;
          else if (diff <= 15) score += 12;
        }

        if (score > bestScore) {
          bestScore = score;
          bestItem = item;
        }
      }

      // Stop early if we already found a high-confidence match
      if (bestScore >= 75) break;
    }

    if (!bestItem || bestScore < 55) return [];

    const encryptedUrl: string = bestItem.more_info.encrypted_media_url;
    const bitratesToTry = [320, 256, 160, 96, 64];

    const tokenResults = await Promise.all(
      bitratesToTry.map(async (kbps) => {
        try {
          const authUrl = `https://www.jiosaavn.com/api.php?__call=song.generateAuthToken&url=${encodeURIComponent(
            encryptedUrl
          )}&bitrate=${kbps}&api_version=4&_format=json&ctx=web6dot0&_marker=0`;
          const tokenJson = await fetchJsonWithTimeout(
            authUrl,
            { headers: { 'User-Agent': USER_AGENT } },
            6000
          );
          const rawAuthUrl = typeof tokenJson?.auth_url === 'string' ? tokenJson.auth_url : '';
          if (!rawAuthUrl) return null;

          const parsedAuth = new URL(rawAuthUrl);
          const directAacUrl = `https://aac.saavncdn.com${parsedAuth.pathname}`;
          const safeDirect = isSafeMediaProxyUrl(directAacUrl);
          const chosenUrl = safeDirect ? safeDirect.toString() : rawAuthUrl;
          if (!isSafeMediaProxyUrl(chosenUrl)) return null;

          return {
            url: chosenUrl,
            proxyUrl: buildProxyAudioUrl(chosenUrl),
            mimeType: 'audio/mp4',
            bitrate: kbps * 1000,
            audioQuality:
              kbps >= 320
                ? 'High (320k)'
                : kbps >= 250
                ? 'High (256k)'
                : kbps >= 150
                ? 'Standard (160k)'
                : kbps >= 90
                ? 'Economy (96k)'
                : 'Saver (64k)',
            source: 'saavn' as const,
            isFullTrack: true,
          };
        } catch {
          return null;
        }
      })
    );

    const valid: MusicAudioStreamOption[] = [];
    const seenUrls = new Set<string>();
    for (const opt of tokenResults) {
      if (opt && !seenUrls.has(opt.url)) {
        seenUrls.add(opt.url);
        valid.push(opt);
      }
    }
    valid.sort((a, b) => b.bitrate - a.bitrate);
    return valid;
  } catch {
    return [];
  }
}

/**
 * 9. Full-Track Audio Stream URLs (/api/stream?id=)
 * Never returns 30-second previews: prioritizes highest-bitrate full audio streams,
 * and signals seamless hidden YouTube IFrame full-track playback otherwise.
 */
export async function getAudioStreamsForVideo(
  videoId: string,
  hintTitle = '',
  hintArtist = ''
): Promise<MusicStreamResponse> {
  const [ytDirect, songMeta] = await Promise.all([
    resolveDirectYouTubeStreams(videoId),
    getSongDetails(videoId).catch(() => null),
  ]);

  const title = hintTitle || ytDirect.title || songMeta?.title || 'Unknown Track';
  const artist =
    hintArtist ||
    songMeta?.artists?.[0]?.name ||
    ytDirect.author?.replace(/\s*-\s*Topic$/i, '') ||
    '';
  const durationSeconds = ytDirect.durationSeconds || songMeta?.durationSeconds;
  const thumbnail =
    songMeta?.thumbnail || `https://i.ytimg.com/vi/${videoId}/hqdefault.jpg`;

  const allStreams: MusicAudioStreamOption[] = [...ytDirect.streams];

  if (allStreams.length === 0) {
    const saavnStreams = await resolveSaavnFullStreams(title, artist, durationSeconds);
    allStreams.push(...saavnStreams);
  }

  // Strictly sort highest bitrate first so index 0 is always the best available full stream
  allStreams.sort((a, b) => b.bitrate - a.bitrate);

  const best = allStreams[0];
  if (best) {
    return {
      videoId,
      title,
      artist,
      durationSeconds,
      thumbnail,
      playbackMode: 'direct',
      bestAudioUrl: best.url,
      proxyAudioUrl: best.proxyUrl,
      source: best.source,
      isFullTrack: true,
      streams: allStreams,
    };
  }

  // Tier 3: Seamless full-track playback via hidden official YouTube IFrame Player
  return {
    videoId,
    title,
    artist,
    durationSeconds,
    thumbnail,
    playbackMode: 'youtube-iframe',
    bestAudioUrl: '',
    proxyAudioUrl: '',
    source: 'youtube-iframe',
    isFullTrack: true,
    streams: [],
  };
}

/**
 * Parse standard LRC `[mm:ss.xx] line` synced lyrics
 */
export function parseLrcLyrics(lrc: string): SyncedLyricLine[] {
  const lines: SyncedLyricLine[] = [];
  const rawLines = lrc.split(/\r?\n/);

  for (const raw of rawLines) {
    const timestamps: number[] = [];
    const regex = /\[(\d{1,2}):(\d{2})(?:\.(\d{1,3}))?\]/g;
    let match: RegExpExecArray | null;
    while ((match = regex.exec(raw)) !== null) {
      const mins = Number.parseInt(match[1], 10);
      const secs = Number.parseInt(match[2], 10);
      const fracRaw = match[3] || '0';
      const ms =
        fracRaw.length === 1
          ? Number.parseInt(fracRaw, 10) * 100
          : fracRaw.length === 2
          ? Number.parseInt(fracRaw, 10) * 10
          : Number.parseInt(fracRaw.slice(0, 3), 10);
      timestamps.push((mins * 60 + secs) * 1000 + ms);
    }

    const text = raw.replace(/\[(\d{1,2}):(\d{2})(?:\.(\d{1,3}))?\]/g, '').trim();
    if (timestamps.length === 0) continue;

    for (const timeMs of timestamps) {
      lines.push({
        timeMs,
        timeSec: timeMs / 1000,
        text: text || '♪',
      });
    }
  }

  lines.sort((a, b) => a.timeMs - b.timeMs);
  return lines;
}

/**
 * 11. Synced lyrics (/api/lyrics?title=&artist=&videoId=)
 */
export async function getSyncedLyrics(
  title: string,
  artist = '',
  videoId = ''
): Promise<MusicLyricsResponse> {
  const cleanTitle = title
    .replace(/\([^)]*(?:official|video|audio|lyrics?|hd|4k|visualizer|remaster)[^)]*\)/gi, '')
    .replace(/\[[^\]]*\]/g, '')
    .trim();
  const cleanArtist = artist.replace(/\s*-\s*Topic$/i, '').trim();

  // 1. Exact LRCLIB lookup
  if (cleanTitle && cleanArtist) {
    try {
      const url = `https://lrclib.net/api/get?track_name=${encodeURIComponent(cleanTitle)}&artist_name=${encodeURIComponent(cleanArtist)}`;
      const json = await fetchJsonWithTimeout(
        url,
        { headers: { 'User-Agent': 'CalculatorMaxMusic/1.0' } },
        6000
      );
      if (typeof json.syncedLyrics === 'string' && json.syncedLyrics.trim()) {
        return {
          title: cleanTitle,
          artist: cleanArtist,
          synced: true,
          source: 'lrclib',
          lines: parseLrcLyrics(json.syncedLyrics),
          plainLyrics: typeof json.plainLyrics === 'string' ? json.plainLyrics : '',
        };
      }
      if (typeof json.plainLyrics === 'string' && json.plainLyrics.trim()) {
        return {
          title: cleanTitle,
          artist: cleanArtist,
          synced: false,
          source: 'lrclib',
          lines: [],
          plainLyrics: json.plainLyrics.trim(),
        };
      }
    } catch {
      // Fall through to LRCLIB fuzzy search
    }
  }

  // 2. Fuzzy LRCLIB search
  const query = [cleanTitle, cleanArtist].filter(Boolean).join(' ').trim();
  if (query) {
    try {
      const url = `https://lrclib.net/api/search?q=${encodeURIComponent(query)}`;
      const list = await fetchJsonWithTimeout(
        url,
        { headers: { 'User-Agent': 'CalculatorMaxMusic/1.0' } },
        6000
      );
      if (Array.isArray(list) && list.length > 0) {
        const withSynced = list.find(
          (item: any) => typeof item?.syncedLyrics === 'string' && item.syncedLyrics.trim()
        );
        if (withSynced) {
          return {
            title: cleanTitle || withSynced.trackName || '',
            artist: cleanArtist || withSynced.artistName || '',
            synced: true,
            source: 'lrclib',
            lines: parseLrcLyrics(withSynced.syncedLyrics),
            plainLyrics: typeof withSynced.plainLyrics === 'string' ? withSynced.plainLyrics : '',
          };
        }
        const withPlain = list.find(
          (item: any) => typeof item?.plainLyrics === 'string' && item.plainLyrics.trim()
        );
        if (withPlain) {
          return {
            title: cleanTitle || withPlain.trackName || '',
            artist: cleanArtist || withPlain.artistName || '',
            synced: false,
            source: 'lrclib',
            lines: [],
            plainLyrics: withPlain.plainLyrics.trim(),
          };
        }
      }
    } catch {
      // Fall through to YTMusic plain lyrics
    }
  }

  // 3. YTMusic plain lyrics fallback via song lyricsBrowseId
  if (videoId && isValidVideoId(videoId)) {
    try {
      const song = await getSongDetails(videoId);
      if (song.lyricsBrowseId) {
        const browse = await postYtmInnertube('browse', { browseId: song.lyricsBrowseId });
        const sections =
          browse?.contents?.sectionListRenderer?.contents || [];
        for (const section of sections) {
          const desc = getRunsText(
            section?.musicDescriptionShelfRenderer?.description
          ).trim();
          if (desc) {
            return {
              title: cleanTitle || song.title,
              artist: cleanArtist || song.artists[0]?.name || '',
              synced: false,
              source: 'ytmusic',
              lines: [],
              plainLyrics: desc,
            };
          }
        }
      }
    } catch {
      // ignore
    }
  }

  return {
    title: cleanTitle,
    artist: cleanArtist,
    synced: false,
    source: 'none',
    lines: [],
    plainLyrics: '',
  };
}

const MAX_RECOMMENDATION_PAGES = 40;
const RECOMMENDATION_CACHE_TTL_MS = 5 * 60 * 1000;
const RECOMMENDATION_CACHE_MAX_ENTRIES = 120;

const recommendationCache = new Map<
  string,
  { expiresAt: number; payload: MusicRecommendationsResponse }
>();

const RECOMMENDATION_DISCOVERY_FEEDS: Array<{ label: string; ytmQuery: string; ytQuery: string }> = [
  { label: 'Popular Right Now', ytmQuery: 'top global hits songs', ytQuery: 'top hits official audio' },
  { label: 'Chill & Lo-Fi Vibes', ytmQuery: 'chill lofi beats study music', ytQuery: 'chill lofi music mix' },
  { label: 'Bollywood & South Asian Hits', ytmQuery: 'top bollywood hindi songs', ytQuery: 'latest bollywood hit songs' },
  { label: 'Indie & Alternative Gems', ytmQuery: 'indie alternative pop songs', ytQuery: 'indie alternative music audio' },
  { label: 'Electronic & Synthwave', ytmQuery: 'electronic synthwave dance tracks', ytQuery: 'synthwave electronic music' },
  { label: 'Hip-Hop & R&B Rotation', ytmQuery: 'trending hip hop rnb songs', ytQuery: 'hip hop r&b official audio' },
  { label: 'Acoustic & Unplugged', ytmQuery: 'acoustic unplugged cover songs', ytQuery: 'acoustic guitar vocal sessions' },
  { label: 'Late Night Drives', ytmQuery: 'midnight drive chill synth pop', ytQuery: 'late night drive music playlist' },
  { label: 'Workout & High Energy', ytmQuery: 'workout gym motivation hits', ytQuery: 'high energy workout music' },
  { label: 'Classic Rock & Anthems', ytmQuery: 'classic rock greatest hits', ytQuery: 'classic rock anthems remastered' },
  { label: 'Cinematic & Focus Scores', ytmQuery: 'hans zimmer epic cinematic soundtrack', ytQuery: 'cinematic instrumental soundtrack' },
  { label: 'K-Pop & Global Dance', ytmQuery: 'kpop hit songs dance', ytQuery: 'kpop hits official audio' },
  { label: 'Latin & Afrobeats Grooves', ytmQuery: 'afrobeats latin pop hits', ytQuery: 'afrobeats latin hits music' },
  { label: 'Soul, Jazz & Warm Vocals', ytmQuery: 'modern soul jazz vocals', ytQuery: 'neo soul jazz chill music' },
];

const RECOMMENDATION_CYCLE_MODIFIERS = ['', 'latest', 'viral hits', 'live session'];

function dedupePlayableTracks(
  items: MusicSearchItem[],
  excludeVideoIds?: Set<string>
): MusicSearchItem[] {
  const seen = new Set<string>(excludeVideoIds ? Array.from(excludeVideoIds) : []);
  const out: MusicSearchItem[] = [];
  for (const item of items) {
    if (!item.videoId || !isValidVideoId(item.videoId)) continue;
    if (item.type !== 'song' && item.type !== 'video') continue;
    if (seen.has(item.videoId)) continue;
    seen.add(item.videoId);
    out.push(item);
  }
  return out;
}

const HOME_MOOD_CONFIGS: Record<
  string,
  {
    label: string;
    mixesQuery: string;
    speedDialQuery: string;
    listenTogetherQuery: string;
    coversQuery: string;
    communityQuery: string;
  }
> = {
  all: {
    label: 'All',
    mixesQuery: 'top trending songs mix 2026',
    speedDialQuery: 'popular global hit songs audio',
    listenTogetherQuery: 'best duet hits collaborative songs',
    coversQuery: 'acoustic cover remix hit songs',
    communityQuery: 'top music hits playlist',
  },
  podcasts: {
    label: 'Podcasts',
    mixesQuery: 'popular music podcast episode audio',
    speedDialQuery: 'trending podcast interview episode',
    listenTogetherQuery: 'storytelling conversation podcast audio',
    coversQuery: 'live studio session acoustic podcast',
    communityQuery: 'best podcasts playlist',
  },
  'feel-good': {
    label: 'Feel good',
    mixesQuery: 'feel good upbeat happy pop songs',
    speedDialQuery: 'happy sunny pop hit songs',
    listenTogetherQuery: 'feel good sing along party hits',
    coversQuery: 'upbeat acoustic feel good cover',
    communityQuery: 'feel good vibes playlist',
  },
  'work-out': {
    label: 'Work out',
    mixesQuery: 'high energy workout gym music hits',
    speedDialQuery: 'workout motivation pump up songs',
    listenTogetherQuery: 'running cardio dance fitness hits',
    coversQuery: 'workout gym edm remix hits',
    communityQuery: 'workout gym motivation playlist',
  },
  relax: {
    label: 'Relax',
    mixesQuery: 'chill acoustic relax evening songs',
    speedDialQuery: 'calm indie chill soft music',
    listenTogetherQuery: 'warm acoustic evening chill songs',
    coversQuery: 'chill lofi acoustic cover songs',
    communityQuery: 'chill relax unwind playlist',
  },
  focus: {
    label: 'Focus',
    mixesQuery: 'lofi focus instrumental study beats',
    speedDialQuery: 'ambient instrumental concentration music',
    listenTogetherQuery: 'chillhop instrumental study beats',
    coversQuery: 'piano instrumental cover hits',
    communityQuery: 'deep focus study beats playlist',
  },
  party: {
    label: 'Party',
    mixesQuery: 'dance party club hits songs',
    speedDialQuery: 'weekend dance pop party hits',
    listenTogetherQuery: 'throwback party dance anthems',
    coversQuery: 'dj dance remix hit songs',
    communityQuery: 'dance party anthems playlist',
  },
  commute: {
    label: 'Commute',
    mixesQuery: 'road trip driving songs mix',
    speedDialQuery: 'indie pop driving hit songs',
    listenTogetherQuery: 'late night drive synth pop',
    coversQuery: 'chill road trip remix songs',
    communityQuery: 'road trip driving vibes playlist',
  },
  romance: {
    label: 'Romance',
    mixesQuery: 'romantic love songs acoustic',
    speedDialQuery: 'slow romantic pop love ballads',
    listenTogetherQuery: 'romantic duet love songs',
    coversQuery: 'romantic acoustic guitar cover',
    communityQuery: 'romantic love songs playlist',
  },
};

function normalizeMoodKey(rawMood?: string): string {
  const clean = (rawMood || '')
    .trim()
    .toLowerCase()
    .replace(/\s+/g, '-');
  if (clean && HOME_MOOD_CONFIGS[clean]) {
    return clean;
  }
  return 'all';
}

function dedupeCommunityItems(items: MusicSearchItem[], max = 12): MusicSearchItem[] {
  const seen = new Set<string>();
  const out: MusicSearchItem[] = [];
  for (const item of items) {
    const key = item.playlistId || item.browseId || item.videoId || '';
    if (!key || !item.title || seen.has(key)) continue;
    seen.add(key);
    out.push(item);
    if (out.length >= max) break;
  }
  return out;
}

interface NormalizedLanguage {
  id: string;
  label: string;
}

const LANGUAGE_MAP = new Map<string, NormalizedLanguage>(
  MUSIC_LANGUAGE_OPTIONS.map((opt) => [opt.id, { id: opt.id, label: opt.label }])
);

const LANGUAGE_SCRIPT_TESTS: Record<string, RegExp> = {
  bengali: /[\u0980-\u09FF]|\bbengali\b|\bbangla\b|\btollywood\b|\brakib\b|\brabindra\b/i,
  hindi: /[\u0900-\u097F]|\bhindi\b|\bbollywood\b|\bdes[iy]\b/i,
  punjabi: /[\u0A00-\u0A7F]|\bpunjabi\b|\bpollywood\b|\bbhangra\b/i,
  tamil: /[\u0B80-\u0BFF]|\btamil\b|\bkollywood\b/i,
  telugu: /[\u0C00-\u0C7F]|\btelugu\b|\btollywood\b/i,
  marathi: /[\u0900-\u097F]|\bmarathi\b/i,
  bhojpuri: /[\u0900-\u097F]|\bbhojpuri\b/i,
  urdu: /[\u0600-\u06FF]|\burdu\b|\bghazal\b|\bqawwali\b/i,
  arabic: /[\u0600-\u06FF]|\barabic\b|\bhabibi\b|\bkhaleeji\b/i,
  spanish: /\bspanish\b|\bespa[nñ]ol\b|\blatino\b|\breggaeton\b/i,
  korean: /[\uAC00-\uD7AF\u1100-\u11FF]|\bkorean\b|\bk-pop\b|\bkpop\b/i,
  japanese: /[\u3040-\u30FF\u4E00-\u9FAF]|\bjapanese\b|\bj-pop\b|\banime\b/i,
  english: /\benglish\b/i,
};

function normalizeSelectedLanguages(rawLanguages?: string[]): NormalizedLanguage[] {
  if (!Array.isArray(rawLanguages) || rawLanguages.length === 0) return [];
  const seen = new Set<string>();
  const out: NormalizedLanguage[] = [];
  for (const raw of rawLanguages) {
    const clean = (raw || '').trim().toLowerCase();
    const matched = LANGUAGE_MAP.get(clean);
    if (matched && !seen.has(matched.id)) {
      seen.add(matched.id);
      out.push(matched);
      if (out.length >= 8) break;
    }
  }
  return out;
}

function itemMatchesLanguage(item: MusicSearchItem, langs: NormalizedLanguage[]): boolean {
  if (langs.length === 0) return false;
  const text = [
    item.title,
    item.subtitle,
    item.album?.name || '',
    ...item.artists.map((a) => a.name),
  ].join(' ');
  return langs.some((lang) => {
    const pattern = LANGUAGE_SCRIPT_TESTS[lang.id];
    if (pattern && pattern.test(text)) return true;
    return text.toLowerCase().includes(lang.label.toLowerCase());
  });
}

function interleaveGroups(groups: MusicSearchItem[][]): MusicSearchItem[] {
  const out: MusicSearchItem[] = [];
  const maxLen = groups.reduce((max, g) => Math.max(max, g.length), 0);
  for (let i = 0; i < maxLen; i += 1) {
    for (const group of groups) {
      if (i < group.length) {
        out.push(group[i]);
      }
    }
  }
  return out;
}

function prioritizeItemsByLanguage(
  items: MusicSearchItem[],
  langs: NormalizedLanguage[]
): MusicSearchItem[] {
  if (langs.length === 0 || items.length <= 1) return items;
  const matched: MusicSearchItem[] = [];
  const rest: MusicSearchItem[] = [];
  for (const item of items) {
    if (itemMatchesLanguage(item, langs)) {
      matched.push(item);
    } else {
      rest.push(item);
    }
  }
  return [...matched, ...rest];
}

/**
 * 11. Dynamic Recommendations & Trending Tracks (/api/recommendations)
 * Supports mood filtering, selected language prioritization, structured Home shelves, and infinite-scroll pagination (pages 0..40).
 */
export async function getMusicRecommendations(options: {
  source: MusicSearchSource;
  page: number;
  seedVideoId?: string;
  seedQuery?: string;
  mood?: string;
  languages?: string[];
}): Promise<MusicRecommendationsResponse> {
  const source: MusicSearchSource = options.source === 'youtube' ? 'youtube' : 'ytmusic';
  const page = Math.max(0, Math.min(MAX_RECOMMENDATION_PAGES, Math.floor(options.page || 0)));
  const seedVideoId =
    options.seedVideoId && isValidVideoId(options.seedVideoId) ? options.seedVideoId : '';
  const seedQuery = sanitizeQueryParam(options.seedQuery || '', 80);
  const moodKey = normalizeMoodKey(options.mood);
  const moodCfg = HOME_MOOD_CONFIGS[moodKey] || HOME_MOOD_CONFIGS.all;
  const selectedLangs = normalizeSelectedLanguages(options.languages);
  const langKey = selectedLangs.map((l) => l.id).join(',');

  const cacheKey = `${source}|${moodKey}|${langKey}|${page}|${page === 0 ? seedVideoId : ''}|${page === 0 ? seedQuery.toLowerCase() : ''}`;
  const cached = recommendationCache.get(cacheKey);
  if (cached && cached.expiresAt > Date.now()) {
    return cached.payload;
  }

  const runSearch = async (query: string, filterOverride?: string): Promise<MusicSearchItem[]> => {
    try {
      const res =
        source === 'youtube'
          ? await searchYouTube(query, filterOverride || 'videos')
          : await searchYouTubeMusic(query, filterOverride || 'songs');
      return res.results;
    } catch {
      return [];
    }
  };

  let trending: MusicSearchItem[] = [];
  let recommendations: MusicSearchItem[] = [];
  let songMixes: MusicSearchItem[] = [];
  let homeSections: MusicHomeShelf[] | undefined;
  let categoryLabel = 'Recommended for You';

  if (page === 0) {
    const primaryLangNames = selectedLangs
      .slice(0, 2)
      .map((l) => l.label)
      .join(' ');
    const mixesSearchQuery = seedQuery
      ? `${primaryLangNames ? `${primaryLangNames} ` : ''}${seedQuery} mix songs`
      : primaryLangNames
      ? `${primaryLangNames} ${moodKey !== 'all' ? `${moodCfg.label} ` : 'top trending '}songs mix`
      : moodCfg.mixesQuery;

    const speedDialQuery = primaryLangNames
      ? `${primaryLangNames} ${moodCfg.speedDialQuery}`
      : moodCfg.speedDialQuery;
    const listenTogetherQuery = primaryLangNames
      ? `${primaryLangNames} ${moodCfg.listenTogetherQuery}`
      : moodCfg.listenTogetherQuery;
    const coversQuery = primaryLangNames
      ? `${primaryLangNames} ${moodCfg.coversQuery}`
      : moodCfg.coversQuery;
    const communityQuery = primaryLangNames
      ? `${primaryLangNames} ${moodCfg.communityQuery}`
      : moodCfg.communityQuery;

    const perLanguagePromises = selectedLangs.slice(0, 4).map((lang) => {
      const q =
        moodKey !== 'all'
          ? `${lang.label} ${moodCfg.label} hit songs audio`
          : `${lang.label} trending hit songs audio`;
      return runSearch(q);
    });

    const [
      languageSpecificBatches,
      mixesRaw,
      seedRelatedRaw,
      speedDialRaw,
      listenTogetherRaw,
      coversRaw,
      communityPlaylistsRaw,
    ] = await Promise.all([
      Promise.all(perLanguagePromises),
      runSearch(mixesSearchQuery),
      seedVideoId && moodKey === 'all' && selectedLangs.length === 0
        ? getSongDetails(seedVideoId)
            .then((d) => d.related || [])
            .catch(() => [])
        : Promise.resolve([]),
      runSearch(speedDialQuery),
      runSearch(listenTogetherQuery),
      runSearch(coversQuery),
      runSearch(communityQuery, 'playlists'),
    ]);

    const usedVideoIds = new Set<string>();
    const interleavedLangSongs = interleaveGroups(languageSpecificBatches);
    const orderedSeedAndMix = prioritizeItemsByLanguage(
      [...seedRelatedRaw, ...mixesRaw],
      selectedLangs
    );

    songMixes = dedupePlayableTracks(
      [...interleavedLangSongs, ...orderedSeedAndMix],
      usedVideoIds
    ).slice(0, selectedLangs.length > 0 ? 10 : 8);
    songMixes.forEach((t) => {
      if (t.videoId) usedVideoIds.add(t.videoId);
    });

    const speedDialPool = prioritizeItemsByLanguage(
      [...speedDialRaw, ...interleavedLangSongs],
      selectedLangs
    );
    const speedDial = dedupePlayableTracks(speedDialPool, usedVideoIds).slice(0, 12);
    speedDial.forEach((t) => {
      if (t.videoId) usedVideoIds.add(t.videoId);
    });

    const listenTogether = dedupePlayableTracks(
      prioritizeItemsByLanguage(listenTogetherRaw, selectedLangs),
      usedVideoIds
    ).slice(0, 12);
    listenTogether.forEach((t) => {
      if (t.videoId) usedVideoIds.add(t.videoId);
    });

    const coversAndRemixes = dedupePlayableTracks(
      prioritizeItemsByLanguage(coversRaw, selectedLangs),
      usedVideoIds
    ).slice(0, 12);
    coversAndRemixes.forEach((t) => {
      if (t.videoId) usedVideoIds.add(t.videoId);
    });

    let fromCommunity = dedupeCommunityItems(
      prioritizeItemsByLanguage(communityPlaylistsRaw, selectedLangs),
      12
    );
    if (fromCommunity.length === 0) {
      fromCommunity = dedupePlayableTracks(
        prioritizeItemsByLanguage([...listenTogetherRaw, ...mixesRaw], selectedLangs),
        usedVideoIds
      ).slice(0, 10);
    }

    homeSections = [
      { id: 'speed-dial', title: 'Speed dial', items: speedDial },
      { id: 'listen-together', title: 'Listen together', items: listenTogether },
      { id: 'covers-remixes', title: 'Covers and remixes', items: coversAndRemixes },
      { id: 'from-community', title: 'From the community', items: fromCommunity },
    ];

    trending = speedDial;
    recommendations = songMixes;
    categoryLabel =
      selectedLangs.length > 0
        ? `Top ${selectedLangs.map((l) => l.label).join(' & ')} mixes`
        : moodKey !== 'all'
        ? `${moodCfg.label} mixes`
        : seedVideoId && seedRelatedRaw.length > 0
        ? 'Inspired by Your Listening'
        : seedQuery
        ? `Because You Explored "${seedQuery}"`
        : 'Song mixes';
  } else {
    const feedIdx = page % RECOMMENDATION_DISCOVERY_FEEDS.length;
    const cycleIdx = Math.floor(page / RECOMMENDATION_DISCOVERY_FEEDS.length);
    const modifier =
      RECOMMENDATION_CYCLE_MODIFIERS[cycleIdx % RECOMMENDATION_CYCLE_MODIFIERS.length] || '';
    const feed = RECOMMENDATION_DISCOVERY_FEEDS[feedIdx];
    const langPrefix =
      selectedLangs.length > 0
        ? selectedLangs[page % selectedLangs.length].label
        : '';
    const baseQuery =
      moodKey !== 'all'
        ? `${langPrefix ? `${langPrefix} ` : ''}${moodCfg.mixesQuery} ${feed.ytmQuery.split(' ')[0]}`
        : source === 'youtube'
        ? `${langPrefix ? `${langPrefix} ` : ''}${feed.ytQuery}`
        : `${langPrefix ? `${langPrefix} ` : ''}${feed.ytmQuery}`;
    const query = modifier ? `${baseQuery} ${modifier}` : baseQuery;

    const raw = await runSearch(query);
    recommendations = dedupePlayableTracks(
      prioritizeItemsByLanguage(raw, selectedLangs)
    ).slice(0, 18);
    categoryLabel = langPrefix
      ? `${langPrefix} · ${feed.label}`
      : modifier
      ? `${feed.label} · ${modifier.charAt(0).toUpperCase()}${modifier.slice(1)}`
      : feed.label;
  }

  const hasMore = page < MAX_RECOMMENDATION_PAGES;
  const payload: MusicRecommendationsResponse = {
    source,
    page,
    hasMore,
    nextPage: hasMore ? page + 1 : null,
    categoryLabel,
    mood: moodCfg.label,
    languages: selectedLangs.length > 0 ? selectedLangs.map((l) => l.id) : undefined,
    songMixes: page === 0 ? songMixes : undefined,
    homeSections: page === 0 ? homeSections : undefined,
    trending,
    recommendations,
  };

  if (recommendationCache.size >= RECOMMENDATION_CACHE_MAX_ENTRIES) {
    const firstKey = recommendationCache.keys().next().value;
    if (firstKey) recommendationCache.delete(firstKey);
  }
  recommendationCache.set(cacheKey, {
    expiresAt: Date.now() + RECOMMENDATION_CACHE_TTL_MS,
    payload,
  });

  return payload;
}

const DISCOVER_CACHE_TTL_MS = 5 * 60 * 1000;
const DISCOVER_CACHE_MAX_ENTRIES = 120;
const discoverFeedCache = new Map<
  string,
  { expiresAt: number; payload: MusicDiscoverResponse }
>();

const METADATA_CACHE_TTL_MS = 10 * 60 * 1000;
const METADATA_CACHE_MAX_ENTRIES = 160;
const trackMetadataCache = new Map<
  string,
  { expiresAt: number; payload: MusicTrackMetadataResponse }
>();
const trackMetadataInFlight = new Map<string, Promise<MusicTrackMetadataResponse>>();

const SPOTLIGHT_DESCRIPTIONS: Record<string, string> = {
  all: 'Curated rotation blending trending tracks, fresh singles, and instant-play mixes.',
  podcasts: 'Standout conversations, artist interviews, and studio sessions ready to queue.',
  'feel-good': 'Bright hooks, sunny choruses, and upbeat rhythms built to lift the room.',
  'work-out': 'High-tempo anthems and driving beats paced for peak energy.',
  relax: 'Warm acoustic cuts and unhurried melodies for winding down.',
  focus: 'Steady instrumental textures and low-distraction beats for deep work.',
  party: 'Crowd-ready hooks, club remixes, and nonstop dancefloor momentum.',
  commute: 'Smooth driving tracks and indie staples tailored for the road.',
  romance: 'Intimate vocals, timeless duets, and late-night ballads.',
};

function dedupeFeaturedArtists(items: MusicSearchItem[], max = 10): MusicSearchItem[] {
  const seen = new Set<string>();
  const out: MusicSearchItem[] = [];
  for (const item of items) {
    if (item.type !== 'artist') continue;
    const key = (item.browseId || item.title || '').trim().toLowerCase();
    if (!key || !item.browseId || !item.title || seen.has(key)) continue;
    seen.add(key);
    out.push(item);
    if (out.length >= max) break;
  }
  return out;
}

/**
 * 12. Rich Home Discovery Feed (/api/music/discover)
 * Combines curated spotlight, quick picks, featured artists, song mixes, and mood-aware category shelves.
 */
export async function getMusicDiscoveryFeed(options: {
  source: MusicSearchSource;
  page: number;
  seedVideoId?: string;
  seedQuery?: string;
  mood?: string;
  languages?: string[];
  bypassCache?: boolean;
}): Promise<MusicDiscoverResponse> {
  const source: MusicSearchSource = options.source === 'youtube' ? 'youtube' : 'ytmusic';
  const page = Math.max(0, Math.min(MAX_RECOMMENDATION_PAGES, Math.floor(options.page || 0)));
  const seedVideoId =
    options.seedVideoId && isValidVideoId(options.seedVideoId) ? options.seedVideoId : '';
  const seedQuery = sanitizeQueryParam(options.seedQuery || '', 80);
  const moodKey = normalizeMoodKey(options.mood);
  const moodCfg = HOME_MOOD_CONFIGS[moodKey] || HOME_MOOD_CONFIGS.all;
  const selectedLangs = normalizeSelectedLanguages(options.languages);
  const langKey = selectedLangs.map((l) => l.id).join(',');

  const cacheKey = `${source}|${moodKey}|${langKey}|${page}|${page === 0 ? seedVideoId : ''}|${page === 0 ? seedQuery.toLowerCase() : ''}`;
  if (!options.bypassCache) {
    const cached = discoverFeedCache.get(cacheKey);
    if (cached && cached.expiresAt > Date.now()) {
      return cached.payload;
    }
  }

  const primaryLangNames = selectedLangs
    .slice(0, 2)
    .map((l) => l.label)
    .join(' ');
  const artistSearchQuery =
    primaryLangNames
      ? `${primaryLangNames} ${moodKey !== 'all' ? moodCfg.label : 'popular'} music artists`
      : moodKey !== 'all'
      ? `${moodCfg.label} music artists`
      : 'popular music artists singers';

  const [baseRecs, artistSearchRes] = await Promise.all([
    getMusicRecommendations({
      source,
      page,
      seedVideoId,
      seedQuery,
      mood: moodKey,
      languages: options.languages,
    }),
    page === 0
      ? searchYouTubeMusic(artistSearchQuery, 'artists').catch(() => ({
          query: artistSearchQuery,
          filter: 'artists',
          source: 'ytmusic' as const,
          results: [] as MusicSearchItem[],
        }))
      : Promise.resolve(null),
  ]);

  let spotlight: MusicDiscoverSpotlight | null | undefined;
  let quickPicks: MusicSearchItem[] | undefined;
  let featuredArtists: MusicSearchItem[] | undefined;

  if (page === 0) {
    const mixPool = baseRecs.songMixes || baseRecs.recommendations || [];
    const speedDialItems =
      baseRecs.homeSections?.find((s) => s.id === 'speed-dial')?.items || baseRecs.trending || [];

    const spotlightPool = [...mixPool, ...speedDialItems];
    const isCleanSingleTrack = (item: MusicSearchItem): boolean => {
      const secs = item.durationSeconds || 0;
      const reasonableLength = secs === 0 || (secs >= 90 && secs <= 600);
      const notCompilation = !/\b(nonstop|jukebox|mashup|1 hour|2 hour|bass boosted|car music|full album)\b/i.test(
        item.title
      );
      return Boolean(item.videoId) && reasonableLength && notCompilation;
    };
    const spotlightCandidate =
      spotlightPool.find((item) => isCleanSingleTrack(item) && Boolean(item.artists[0]?.browseId)) ||
      spotlightPool.find((item) => isCleanSingleTrack(item)) ||
      mixPool[0] ||
      speedDialItems[0] ||
      null;
    if (spotlightCandidate) {
      const artistLine =
        spotlightCandidate.artists.length > 0
          ? spotlightCandidate.artists.map((a) => a.name).join(', ')
          : spotlightCandidate.subtitle || 'Featured mix';
      spotlight = {
        eyebrow:
          selectedLangs.length > 0
            ? `${selectedLangs.map((l) => l.label).join(' · ')} Spotlight`
            : moodKey !== 'all'
            ? `${moodCfg.label} Spotlight`
            : 'Featured Spotlight',
        headline: spotlightCandidate.title,
        description:
          `${artistLine} · ${SPOTLIGHT_DESCRIPTIONS[moodKey] || SPOTLIGHT_DESCRIPTIONS.all}`,
        track: spotlightCandidate,
        moodLabel: moodCfg.label,
      };
    } else {
      spotlight = null;
    }

    const qpSeen = new Set<string>();
    const qpOut: MusicSearchItem[] = [];
    for (const item of [...mixPool, ...speedDialItems]) {
      if (!item.videoId || qpSeen.has(item.videoId)) continue;
      qpSeen.add(item.videoId);
      qpOut.push(item);
      if (qpOut.length >= 6) break;
    }
    quickPicks = qpOut;

    const artistCandidates: MusicSearchItem[] = [...(artistSearchRes?.results || [])];
    // Supplement with artist references found in mixes/shelves if search returned few
    const existingBrowseIds = new Set(
      artistCandidates.map((a) => (a.browseId || '').toLowerCase()).filter(Boolean)
    );
    for (const item of [...mixPool, ...speedDialItems]) {
      for (const art of item.artists || []) {
        if (!art.browseId || !art.name) continue;
        const lower = art.browseId.toLowerCase();
        if (existingBrowseIds.has(lower)) continue;
        existingBrowseIds.add(lower);
        artistCandidates.push({
          type: 'artist',
          browseId: art.browseId,
          title: art.name,
          subtitle: 'Artist',
          artists: [{ name: art.name, browseId: art.browseId }],
          thumbnail: item.thumbnail,
        });
      }
    }
    featuredArtists = dedupeFeaturedArtists(artistCandidates, 10);
  }

  const payload: MusicDiscoverResponse = {
    ...baseRecs,
    generatedAt: Date.now(),
    spotlight,
    quickPicks,
    featuredArtists,
  };

  if (discoverFeedCache.size >= DISCOVER_CACHE_MAX_ENTRIES) {
    const firstKey = discoverFeedCache.keys().next().value;
    if (firstKey) discoverFeedCache.delete(firstKey);
  }
  discoverFeedCache.set(cacheKey, {
    expiresAt: Date.now() + DISCOVER_CACHE_TTL_MS,
    payload,
  });

  return payload;
}

/**
 * 13. Hydrated Track & Artist Metadata (/api/music/metadata?videoId=&title=&artist=)
 * Resolves full track details (album, year, views, duration, lyrics availability) +
 * artist profile card (avatar, subscribers, bio, top songs, albums, singles, similar artists) in one cached call.
 */
export async function getTrackAndArtistMetadata(
  videoId: string,
  hintTitle = '',
  hintArtist = ''
): Promise<MusicTrackMetadataResponse> {
  const cleanId = (videoId || '').trim();
  const cleanHintTitle = sanitizeQueryParam(hintTitle, 120);
  const cleanHintArtist = sanitizeQueryParam(hintArtist, 100);
  const cacheKey = `${cleanId}|${cleanHintArtist.toLowerCase()}`;

  const cached = trackMetadataCache.get(cacheKey);
  if (cached && cached.expiresAt > Date.now()) {
    return cached.payload;
  }

  const inFlight = trackMetadataInFlight.get(cacheKey);
  if (inFlight) return inFlight;

  const task = (async (): Promise<MusicTrackMetadataResponse> => {
    const chain = await getSongArtistAlbumChain(cleanId);
    const song = chain.song;
    let artistDetails = chain.artist;

    // Fallback artist lookup using hintArtist if Innertube next didn't link an artist channel
    if (!artistDetails && cleanHintArtist) {
      const primaryHintArtist = cleanHintArtist
        .split(/,|&|\bfeat\.?\b|\bft\.?\b/i)[0]
        ?.trim();
      if (primaryHintArtist) {
        try {
          const searchRes = await searchYouTubeMusic(primaryHintArtist, 'artists');
          const matchedBrowseId = searchRes.results.find((r) => r.browseId)?.browseId;
          if (matchedBrowseId) {
            artistDetails = await getArtistDetails(matchedBrowseId).catch(() => null);
          }
        } catch {
          // ignore fallback failure
        }
      }
    }

    // Optional lightweight search enrichment to capture releaseYear / views if absent
    let releaseYear = chain.currentAlbum?.year;
    let views: string | undefined;
    const lookupTitle = song.title && song.title !== 'Unknown Track' ? song.title : cleanHintTitle;
    const lookupArtist =
      song.artists[0]?.name || artistDetails?.name || cleanHintArtist || '';

    if (lookupTitle && (!releaseYear || !views)) {
      try {
        const searchQ = [lookupTitle, lookupArtist].filter(Boolean).join(' ').slice(0, 100);
        const searchRes = await searchYouTubeMusic(searchQ, 'songs');
        const exactMatch =
          searchRes.results.find((r) => r.videoId === cleanId) ||
          searchRes.results.find(
            (r) => r.title.toLowerCase() === lookupTitle.toLowerCase()
          );
        if (exactMatch) {
          if (!releaseYear && exactMatch.year) releaseYear = exactMatch.year;
          if (!views && exactMatch.views) views = exactMatch.views;
        }
      } catch {
        // enrichment is best-effort
      }
    }

    const resolvedArtists: MusicArtistRef[] =
      song.artists.length > 0
        ? song.artists
        : artistDetails
        ? [{ name: artistDetails.name, browseId: artistDetails.browseId }]
        : cleanHintArtist
        ? [{ name: cleanHintArtist }]
        : [];

    const resolvedAlbum =
      song.album ||
      (chain.currentAlbum
        ? { name: chain.currentAlbum.title, browseId: chain.currentAlbum.browseId }
        : undefined);

    const artistCard: MusicArtistMetadataCard | null = artistDetails
      ? {
          browseId: artistDetails.browseId,
          name: artistDetails.name,
          thumbnail: artistDetails.thumbnail,
          subscribers: artistDetails.subscribers,
          description: artistDetails.description,
          topSongs: artistDetails.topSongs.slice(0, 8),
          albums: artistDetails.albums.slice(0, 10),
          singles: artistDetails.singles.slice(0, 10),
          relatedArtists: artistDetails.relatedArtists.slice(0, 8),
        }
      : null;

    const payload: MusicTrackMetadataResponse = {
      videoId: cleanId,
      fetchedAt: Date.now(),
      track: {
        videoId: cleanId,
        title:
          song.title && song.title !== 'Unknown Track'
            ? song.title
            : cleanHintTitle || 'Unknown Track',
        subtitle:
          song.subtitle ||
          [resolvedArtists.map((a) => a.name).join(', '), resolvedAlbum?.name]
            .filter(Boolean)
            .join(' · '),
        artists: resolvedArtists,
        album: resolvedAlbum,
        duration: song.duration,
        durationSeconds: song.durationSeconds,
        thumbnail: song.thumbnail || `https://i.ytimg.com/vi/${cleanId}/hqdefault.jpg`,
        releaseYear,
        views,
        lyricsAvailable: Boolean(song.lyricsBrowseId),
        lyricsBrowseId: song.lyricsBrowseId,
      },
      artist: artistCard,
      album: chain.currentAlbum,
      relatedTracks: (song.related || []).slice(0, 14),
    };

    if (trackMetadataCache.size >= METADATA_CACHE_MAX_ENTRIES) {
      const firstKey = trackMetadataCache.keys().next().value;
      if (firstKey) trackMetadataCache.delete(firstKey);
    }
    trackMetadataCache.set(cacheKey, {
      expiresAt: Date.now() + METADATA_CACHE_TTL_MS,
      payload,
    });

    return payload;
  })();

  trackMetadataInFlight.set(cacheKey, task);
  try {
    return await task;
  } finally {
    trackMetadataInFlight.delete(cacheKey);
  }
}

