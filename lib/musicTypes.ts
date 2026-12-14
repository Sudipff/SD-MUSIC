export type MusicSearchSource = 'ytmusic' | 'youtube';

export const MUSIC_LANGUAGE_OPTIONS = [
  { id: 'bengali', label: 'Bengali' },
  { id: 'hindi', label: 'Hindi' },
  { id: 'english', label: 'English' },
  { id: 'punjabi', label: 'Punjabi' },
  { id: 'tamil', label: 'Tamil' },
  { id: 'telugu', label: 'Telugu' },
  { id: 'marathi', label: 'Marathi' },
  { id: 'bhojpuri', label: 'Bhojpuri' },
  { id: 'urdu', label: 'Urdu' },
  { id: 'arabic', label: 'Arabic' },
  { id: 'spanish', label: 'Spanish' },
  { id: 'korean', label: 'Korean' },
  { id: 'japanese', label: 'Japanese' },
] as const;

export type MusicLanguageId = (typeof MUSIC_LANGUAGE_OPTIONS)[number]['id'];

export type MusicItemType = 'song' | 'video' | 'album' | 'artist' | 'playlist';

export interface MusicArtistRef {
  name: string;
  browseId?: string;
}

export interface MusicAlbumRef {
  name: string;
  browseId?: string;
}

export interface MusicSearchItem {
  type: MusicItemType;
  videoId?: string;
  browseId?: string;
  playlistId?: string;
  title: string;
  subtitle: string;
  artists: MusicArtistRef[];
  album?: MusicAlbumRef;
  duration?: string;
  durationSeconds?: number;
  thumbnail: string;
  year?: string;
  trackCount?: string;
  views?: string;
  isExplicit?: boolean;
}

export interface MusicSearchResponse {
  query: string;
  filter: string;
  source: MusicSearchSource;
  results: MusicSearchItem[];
}

export interface MusicSuggestionsResponse {
  query: string;
  suggestions: string[];
}

export interface MusicSongDetails {
  videoId: string;
  title: string;
  subtitle: string;
  artists: MusicArtistRef[];
  album?: MusicAlbumRef;
  duration?: string;
  durationSeconds?: number;
  thumbnail: string;
  lyricsBrowseId?: string;
  related: MusicSearchItem[];
}

export interface MusicAlbumTrack {
  videoId: string;
  title: string;
  artists: MusicArtistRef[];
  duration?: string;
  durationSeconds?: number;
  trackNumber?: number;
  thumbnail: string;
  isExplicit?: boolean;
}

export interface MusicAlbumDetails {
  browseId: string;
  audioPlaylistId?: string;
  title: string;
  subtitle: string;
  artists: MusicArtistRef[];
  year?: string;
  trackCount?: string;
  duration?: string;
  description?: string;
  thumbnail: string;
  tracks: MusicAlbumTrack[];
}

export interface MusicArtistDetails {
  browseId: string;
  name: string;
  description?: string;
  subscribers?: string;
  thumbnail: string;
  topSongs: MusicSearchItem[];
  albums: MusicSearchItem[];
  singles: MusicSearchItem[];
  videos: MusicSearchItem[];
  playlists: MusicSearchItem[];
  relatedArtists: MusicSearchItem[];
}

export interface MusicPlaylistDetails {
  playlistId: string;
  browseId: string;
  title: string;
  author?: string;
  description?: string;
  trackCount?: string;
  duration?: string;
  thumbnail: string;
  tracks: MusicAlbumTrack[];
}

export interface MusicChainResponse {
  videoId: string;
  song: MusicSongDetails;
  artist: MusicArtistDetails | null;
  albums: MusicSearchItem[];
  singles: MusicSearchItem[];
  topSongs: MusicSearchItem[];
  currentAlbum: MusicAlbumDetails | null;
}

export interface MusicAudioStreamOption {
  url: string;
  proxyUrl: string;
  mimeType: string;
  bitrate: number;
  audioQuality: string;
  source: 'youtube' | 'saavn';
  isFullTrack: boolean;
  itag?: number;
  contentLength?: number;
}

export interface MusicStreamResponse {
  videoId: string;
  title: string;
  artist: string;
  durationSeconds?: number;
  thumbnail: string;
  playbackMode: 'direct' | 'youtube-iframe';
  bestAudioUrl: string;
  proxyAudioUrl: string;
  source: 'youtube' | 'saavn' | 'youtube-iframe';
  isFullTrack: boolean;
  streams: MusicAudioStreamOption[];
}

export interface SyncedLyricLine {
  timeMs: number;
  timeSec: number;
  text: string;
}

export interface MusicLyricsResponse {
  title: string;
  artist: string;
  synced: boolean;
  source: 'lrclib' | 'ytmusic' | 'none';
  lines: SyncedLyricLine[];
  plainLyrics: string;
}

export type MusicHomeShelfId =
  | 'speed-dial'
  | 'listen-together'
  | 'covers-remixes'
  | 'from-community';

export interface MusicHomeShelf {
  id: MusicHomeShelfId;
  title: string;
  items: MusicSearchItem[];
}

export interface MusicRecommendationsResponse {
  source: MusicSearchSource;
  page: number;
  hasMore: boolean;
  nextPage: number | null;
  categoryLabel: string;
  mood?: string;
  languages?: string[];
  songMixes?: MusicSearchItem[];
  homeSections?: MusicHomeShelf[];
  trending: MusicSearchItem[];
  recommendations: MusicSearchItem[];
}

export interface MusicDiscoverSpotlight {
  eyebrow: string;
  headline: string;
  description: string;
  track: MusicSearchItem;
  moodLabel: string;
}

export interface MusicDiscoverResponse extends MusicRecommendationsResponse {
  generatedAt: number;
  spotlight?: MusicDiscoverSpotlight | null;
  quickPicks?: MusicSearchItem[];
  featuredArtists?: MusicSearchItem[];
}

export interface MusicTrackMetadataCard {
  videoId: string;
  title: string;
  subtitle: string;
  artists: MusicArtistRef[];
  album?: MusicAlbumRef;
  duration?: string;
  durationSeconds?: number;
  thumbnail: string;
  releaseYear?: string;
  views?: string;
  lyricsAvailable: boolean;
  lyricsBrowseId?: string;
}

export interface MusicArtistMetadataCard {
  browseId: string;
  name: string;
  thumbnail: string;
  subscribers?: string;
  description?: string;
  topSongs: MusicSearchItem[];
  albums: MusicSearchItem[];
  singles: MusicSearchItem[];
  relatedArtists: MusicSearchItem[];
}

export interface MusicTrackMetadataResponse {
  videoId: string;
  fetchedAt: number;
  track: MusicTrackMetadataCard;
  artist: MusicArtistMetadataCard | null;
  album: MusicAlbumDetails | null;
  relatedTracks: MusicSearchItem[];
}

