'use client';

import React, { useEffect, useState } from 'react';
import {
  ChevronRight,
  Clock,
  Disc,
  Disc3,
  FileText,
  ListPlus,
  Music,
  Pause,
  Play,
  Radio,
  User,
  Users,
} from 'lucide-react';
import type {
  MusicArtistRef,
  MusicSearchItem,
  MusicTrackMetadataResponse,
} from '@/lib/musicTypes';

function getArtistsLine(artists: MusicArtistRef[], fallback = 'Unknown Artist'): string {
  const names = artists.map((a) => a.name.trim()).filter(Boolean);
  return names.length > 0 ? names.join(', ') : fallback;
}

function CardArtwork({
  src,
  alt,
  shape = 'rounded',
  sizeClass = 'w-14 h-14',
}: {
  src?: string;
  alt: string;
  shape?: 'rounded' | 'circle';
  sizeClass?: string;
}) {
  const [failed, setFailed] = useState(false);

  useEffect(() => {
    setFailed(false);
  }, [src]);

  const radius = shape === 'circle' ? 'rounded-full' : 'rounded-xl';

  if (!src || failed) {
    return (
      <div
        className={`${sizeClass} ${radius} shrink-0 bg-slate-100 dark:bg-slate-800 border border-slate-200/80 dark:border-slate-700/70 flex items-center justify-center text-indigo-600 dark:text-indigo-400`}
        aria-hidden="true"
      >
        {shape === 'circle' ? <User className="w-5 h-5" /> : <Music className="w-5 h-5" />}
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
      className={`${sizeClass} ${radius} shrink-0 object-cover bg-slate-200 dark:bg-slate-800 border border-slate-200/70 dark:border-slate-700/60`}
    />
  );
}

export function MetadataCardsSkeleton({
  compact = false,
  section = 'both',
}: {
  compact?: boolean;
  section?: 'both' | 'track' | 'artist';
}) {
  const indices = section === 'track' ? [0] : section === 'artist' ? [1] : [0, 1];
  const wrapperClass =
    section !== 'both' || compact ? 'space-y-4' : 'grid grid-cols-1 lg:grid-cols-2 gap-4';

  return (
    <div
      aria-busy="true"
      aria-label={
        section === 'track'
          ? 'Loading spotlight track information'
          : section === 'artist'
            ? 'Loading artist information'
            : 'Loading track and artist information'
      }
      className={wrapperClass}
    >
      {indices.map((idx) => (
        <div
          key={idx}
          data-glass="surface"
          className="rounded-2xl bg-white/80 dark:bg-slate-900/80 border border-slate-200/70 dark:border-slate-800 p-4 sm:p-5 space-y-4 animate-pulse"
        >
          <div className="flex items-center justify-between gap-2">
            <div className="h-3.5 w-24 rounded bg-slate-200/85 dark:bg-slate-800/85" />
            <div className="h-3.5 w-16 rounded bg-slate-200/65 dark:bg-slate-800/65" />
          </div>
          <div className="flex items-center gap-3.5">
            <div
              className={`w-16 h-16 shrink-0 bg-slate-200/85 dark:bg-slate-800/85 ${
                idx === 1 ? 'rounded-full' : 'rounded-xl'
              }`}
            />
            <div className="min-w-0 flex-1 space-y-2">
              <div className="h-4 w-3/4 rounded bg-slate-200/85 dark:bg-slate-800/85" />
              <div className="h-3.5 w-1/2 rounded bg-slate-200/65 dark:bg-slate-800/65" />
              <div className="h-3 w-2/5 rounded bg-slate-200/55 dark:bg-slate-800/55" />
            </div>
          </div>
          <div className="grid grid-cols-3 gap-2 pt-2 border-t border-slate-200/60 dark:border-slate-800/80">
            {[0, 1, 2].map((cell) => (
              <div key={cell} className="space-y-1.5">
                <div className="h-2.5 w-12 rounded bg-slate-200/65 dark:bg-slate-800/65" />
                <div className="h-3.5 w-16 rounded bg-slate-200/85 dark:bg-slate-800/85" />
              </div>
            ))}
          </div>
        </div>
      ))}
    </div>
  );
}

interface MusicMetadataCardsProps {
  metadata: MusicTrackMetadataResponse | null;
  loading: boolean;
  error?: string | null;
  layout?: 'grid' | 'stacked';
  section?: 'both' | 'track' | 'artist';
  contextLabel?: string;
  activeVideoId?: string;
  isPlaying?: boolean;
  streamQualityLabel?: string;
  onPlayTrack: (item: MusicSearchItem, queueSource?: MusicSearchItem[]) => void;
  onQueueTrack?: (item: MusicSearchItem) => void;
  onOpenArtist: (browseId: string, nameHint?: string) => void;
  onOpenAlbum: (browseId: string, titleHint?: string) => void;
  onOpenLyrics?: () => void;
}

export default function MusicMetadataCards({
  metadata,
  loading,
  error,
  layout = 'grid',
  section = 'both',
  contextLabel,
  activeVideoId,
  isPlaying = false,
  streamQualityLabel,
  onPlayTrack,
  onQueueTrack,
  onOpenArtist,
  onOpenAlbum,
  onOpenLyrics,
}: MusicMetadataCardsProps) {
  const [bioExpanded, setBioExpanded] = useState(false);

  useEffect(() => {
    setBioExpanded(false);
  }, [metadata?.videoId]);

  if (loading && !metadata) {
    return <MetadataCardsSkeleton compact={layout === 'stacked'} section={section} />;
  }

  if (!metadata) {
    if (error) {
      return (
        <div className="rounded-2xl border border-slate-200/80 dark:border-slate-800 bg-white/75 dark:bg-slate-900/75 p-4 text-xs text-slate-500 dark:text-slate-400">
          {error}
        </div>
      );
    }
    return null;
  }

  const { track, artist, album, relatedTracks } = metadata;
  const isTrackCurrent = Boolean(activeVideoId && activeVideoId === track.videoId);
  const trackAsItem: MusicSearchItem = {
    type: 'song',
    videoId: track.videoId,
    title: track.title,
    subtitle: track.subtitle,
    artists: track.artists,
    album: track.album,
    duration: track.duration,
    durationSeconds: track.durationSeconds,
    thumbnail: track.thumbnail,
    year: track.releaseYear,
    views: track.views,
  };

  const trackMetaItems = [
    {
      label: 'Duration',
      value: track.duration || 'Full track',
    },
    {
      label: 'Release',
      value: track.releaseYear || album?.year || 'Single',
    },
    {
      label: streamQualityLabel ? 'Audio' : 'Plays',
      value: streamQualityLabel || track.views || (track.lyricsAvailable ? 'Lyrics ready' : 'Verified'),
    },
  ];

  const artistBio = artist?.description?.trim() || '';
  const hasLongBio = artistBio.length > 155;
  const displayedBio =
    !bioExpanded && hasLongBio ? `${artistBio.slice(0, 152).trimEnd()}...` : artistBio;

  const discographyItems = artist
    ? [...artist.albums, ...artist.singles].slice(0, layout === 'stacked' ? 6 : 4)
    : [];

  const showTrackCard = section === 'both' || section === 'track';
  const showArtistCard = section === 'both' || section === 'artist';

  return (
    <div
      className={
        section === 'both' && layout === 'grid'
          ? 'grid grid-cols-1 lg:grid-cols-2 gap-4 items-stretch'
          : 'space-y-4'
      }
    >
      {/* CARD 1: HYDRATED TRACK INFO CARD */}
      {showTrackCard && (
      <article
        aria-label="Track information"
        data-glass="surface"
        data-prebuffer-vid={track.videoId}
        data-prebuffer-title={track.title}
        data-prebuffer-artist={getArtistsLine(track.artists, track.subtitle)}
        className="rounded-2xl bg-white/85 dark:bg-slate-900/85 border border-slate-200/80 dark:border-slate-800 p-4 sm:p-5 flex flex-col justify-between gap-4 shadow-sm"
      >
        <div className="space-y-4">
          <div className="flex items-center justify-between gap-2">
            <div className="flex items-center gap-1.5 text-[11px] font-bold uppercase tracking-wider text-slate-500 dark:text-slate-400">
              <Radio className="w-3.5 h-3.5 text-indigo-600 dark:text-indigo-400 shrink-0" />
              <span>{contextLabel || 'Track Info'}</span>
            </div>
            {track.lyricsAvailable && onOpenLyrics && (
              <button
                type="button"
                onClick={onOpenLyrics}
                className="text-xs font-bold text-indigo-600 dark:text-indigo-400 hover:underline inline-flex items-center gap-1 cursor-pointer whitespace-nowrap"
              >
                <FileText className="w-3.5 h-3.5 shrink-0" />
                <span>Lyrics</span>
              </button>
            )}
          </div>

          <div className="flex items-start gap-3.5">
            <div className="relative shrink-0">
              <CardArtwork src={track.thumbnail} alt={track.title} sizeClass="w-16 h-16 sm:w-[72px] sm:h-[72px]" />
              <button
                type="button"
                onClick={() => onPlayTrack(trackAsItem, [trackAsItem, ...relatedTracks])}
                aria-label={isTrackCurrent && isPlaying ? `Pause ${track.title}` : `Play ${track.title}`}
                className={`absolute inset-0 rounded-xl flex items-center justify-center transition-opacity cursor-pointer ${
                  isTrackCurrent
                    ? 'bg-indigo-600/75 text-white opacity-100'
                    : 'bg-slate-950/45 text-white opacity-0 hover:opacity-100 focus-visible:opacity-100'
                }`}
              >
                {isTrackCurrent && isPlaying ? (
                  <Pause className="w-5 h-5 fill-current" />
                ) : (
                  <Play className="w-5 h-5 fill-current ml-0.5" />
                )}
              </button>
            </div>

            <div className="min-w-0 flex-1 space-y-1">
              <h4 className="text-base sm:text-[17px] font-extrabold text-slate-900 dark:text-slate-100 leading-snug line-clamp-2">
                {track.title}
              </h4>

              <div className="flex flex-wrap items-center gap-x-1 gap-y-0.5 text-xs sm:text-[13px] text-slate-600 dark:text-slate-300">
                {track.artists.length > 0 ? (
                  track.artists.map((art, idx) => (
                    <React.Fragment key={`${art.name}-${idx}`}>
                      {art.browseId ? (
                        <button
                          type="button"
                          onClick={() => onOpenArtist(art.browseId!, art.name)}
                          className="font-semibold text-indigo-600 dark:text-indigo-400 hover:underline cursor-pointer"
                        >
                          {art.name}
                        </button>
                      ) : (
                        <span className="font-semibold">{art.name}</span>
                      )}
                      {idx < track.artists.length - 1 && <span>,</span>}
                    </React.Fragment>
                  ))
                ) : (
                  <span className="font-semibold">{track.subtitle || 'Music track'}</span>
                )}
              </div>

              {(track.album || album) && (
                <div className="flex items-center gap-1.5 text-xs text-slate-500 dark:text-slate-400 pt-0.5">
                  <Disc3 className="w-3.5 h-3.5 shrink-0 text-slate-400" />
                  {track.album?.browseId || album?.browseId ? (
                    <button
                      type="button"
                      onClick={() =>
                        onOpenAlbum(
                          (track.album?.browseId || album?.browseId)!,
                          track.album?.name || album?.title
                        )
                      }
                      className="truncate hover:underline font-medium text-slate-700 dark:text-slate-300 cursor-pointer"
                    >
                      {track.album?.name || album?.title}
                    </button>
                  ) : (
                    <span className="truncate">{track.album?.name || album?.title}</span>
                  )}
                </div>
              )}
            </div>
          </div>

          {/* Unboxed Metadata Metrics Row */}
          <dl className="grid grid-cols-3 gap-3 pt-3 border-t border-slate-200/70 dark:border-slate-800/80">
            {trackMetaItems.map((metric) => (
              <div key={metric.label} className="min-w-0">
                <dt className="text-[11px] font-medium text-slate-500 dark:text-slate-400">
                  {metric.label}
                </dt>
                <dd className="text-xs sm:text-[13px] font-bold text-slate-900 dark:text-slate-100 truncate tabular-nums mt-0.5">
                  {metric.value}
                </dd>
              </div>
            ))}
          </dl>

          {/* Related Tracks Quick List */}
          {relatedTracks.length > 0 && (
            <div className="space-y-2 pt-1">
              <p className="text-[11px] font-bold uppercase tracking-wider text-slate-500 dark:text-slate-400">
                Up Next Radio
              </p>
              <div className="divide-y divide-slate-200/60 dark:divide-slate-800/80 rounded-xl border border-slate-200/70 dark:border-slate-800/80 bg-slate-50/70 dark:bg-slate-950/40 overflow-hidden">
                {relatedTracks.slice(0, layout === 'stacked' ? 4 : 3).map((rel, idx) => {
                  const isRelCurrent = Boolean(rel.videoId && activeVideoId === rel.videoId);
                  const relArtist = getArtistsLine(rel.artists, rel.subtitle);
                  return (
                    <button
                      key={`${rel.videoId || rel.title}-${idx}`}
                      type="button"
                      data-prebuffer-vid={rel.videoId || undefined}
                      data-prebuffer-title={rel.title}
                      data-prebuffer-artist={relArtist}
                      onClick={() => onPlayTrack(rel, relatedTracks)}
                      className={`w-full min-h-[48px] px-3 py-2 flex items-center gap-2.5 text-left transition-colors cursor-pointer ${
                        isRelCurrent
                          ? 'bg-indigo-50/80 dark:bg-indigo-950/40'
                          : 'hover:bg-white/90 dark:hover:bg-slate-800/60'
                      }`}
                    >
                      <CardArtwork src={rel.thumbnail} alt={rel.title} sizeClass="w-9 h-9" />
                      <div className="min-w-0 flex-1">
                        <p
                          className={`text-xs sm:text-[13px] font-bold truncate ${
                            isRelCurrent
                              ? 'text-indigo-700 dark:text-indigo-300'
                              : 'text-slate-900 dark:text-slate-100'
                          }`}
                        >
                          {rel.title}
                        </p>
                        <p className="text-[11px] text-slate-500 dark:text-slate-400 truncate">
                          {[relArtist, rel.duration].filter(Boolean).join(' · ')}
                        </p>
                      </div>
                      <Play className="w-3.5 h-3.5 text-slate-400 shrink-0 fill-current" />
                    </button>
                  );
                })}
              </div>
            </div>
          )}
        </div>

        <div className="flex flex-wrap items-center gap-2 pt-1">
          <button
            type="button"
            onClick={() => onPlayTrack(trackAsItem, [trackAsItem, ...relatedTracks])}
            className="min-h-[40px] px-3.5 py-2 rounded-xl bg-slate-900 dark:bg-white text-white dark:text-slate-900 hover:opacity-90 text-xs font-bold inline-flex items-center gap-1.5 transition-all active:scale-95 cursor-pointer whitespace-nowrap"
          >
            {isTrackCurrent && isPlaying ? (
              <>
                <Pause className="w-3.5 h-3.5 fill-current" />
                <span>Pause track</span>
              </>
            ) : (
              <>
                <Play className="w-3.5 h-3.5 fill-current" />
                <span>Play track</span>
              </>
            )}
          </button>

          {onQueueTrack && (
            <button
              type="button"
              onClick={() => onQueueTrack(trackAsItem)}
              className="min-h-[40px] px-3 py-2 rounded-xl border border-slate-200 dark:border-slate-700 bg-white dark:bg-slate-900 hover:bg-slate-50 dark:hover:bg-slate-800 text-xs font-bold text-slate-700 dark:text-slate-200 inline-flex items-center gap-1.5 transition-colors cursor-pointer whitespace-nowrap"
            >
              <ListPlus className="w-3.5 h-3.5 shrink-0" />
              <span>Add to queue</span>
            </button>
          )}

          {album?.browseId && (
            <button
              type="button"
              onClick={() => onOpenAlbum(album.browseId, album.title)}
              className="min-h-[40px] px-3 py-2 rounded-xl text-xs font-bold text-indigo-600 dark:text-indigo-400 hover:bg-indigo-50/80 dark:hover:bg-indigo-950/50 inline-flex items-center gap-1 transition-colors cursor-pointer whitespace-nowrap ml-auto"
            >
              <Disc className="w-3.5 h-3.5 shrink-0" />
              <span>Open album</span>
            </button>
          )}
        </div>
      </article>
      )}

      {/* CARD 2: HYDRATED ARTIST INFO CARD */}
      {showArtistCard && (
      <article
        aria-label="Artist information"
        data-glass="surface"
        className="rounded-2xl bg-white/85 dark:bg-slate-900/85 border border-slate-200/80 dark:border-slate-800 p-4 sm:p-5 flex flex-col justify-between gap-4 shadow-sm"
      >
        {artist ? (
          <>
            <div className="space-y-4">
              <div className="flex items-center justify-between gap-2">
                <div className="flex items-center gap-1.5 text-[11px] font-bold uppercase tracking-wider text-slate-500 dark:text-slate-400">
                  <Users className="w-3.5 h-3.5 text-indigo-600 dark:text-indigo-400 shrink-0" />
                  <span>Artist Info</span>
                </div>
                <button
                  type="button"
                  onClick={() => onOpenArtist(artist.browseId, artist.name)}
                  className="text-xs font-bold text-indigo-600 dark:text-indigo-400 hover:underline inline-flex items-center gap-0.5 cursor-pointer whitespace-nowrap"
                >
                  <span>Full profile</span>
                  <ChevronRight className="w-3.5 h-3.5 shrink-0" />
                </button>
              </div>

              <div className="flex items-center gap-3.5">
                <button
                  type="button"
                  onClick={() => onOpenArtist(artist.browseId, artist.name)}
                  className="shrink-0 cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-indigo-500 rounded-full"
                  aria-label={`Open ${artist.name}`}
                >
                  <CardArtwork
                    src={artist.thumbnail}
                    alt={artist.name}
                    shape="circle"
                    sizeClass="w-16 h-16 sm:w-[72px] sm:h-[72px]"
                  />
                </button>
                <div className="min-w-0 flex-1 space-y-1">
                  <button
                    type="button"
                    onClick={() => onOpenArtist(artist.browseId, artist.name)}
                    className="text-left text-base sm:text-[17px] font-extrabold text-slate-900 dark:text-slate-100 hover:text-indigo-600 dark:hover:text-indigo-400 transition-colors truncate block max-w-full cursor-pointer"
                  >
                    {artist.name}
                  </button>
                  <p className="text-xs text-slate-500 dark:text-slate-400 truncate">
                    {[
                      artist.subscribers,
                      artist.albums.length > 0
                        ? `${artist.albums.length} album${artist.albums.length === 1 ? '' : 's'}`
                        : null,
                      artist.singles.length > 0
                        ? `${artist.singles.length} single${artist.singles.length === 1 ? '' : 's'}`
                        : null,
                    ]
                      .filter(Boolean)
                      .join(' · ') || 'Verified Artist'}
                  </p>
                </div>
              </div>

              {displayedBio && (
                <div className="text-xs sm:text-[13px] leading-relaxed text-slate-600 dark:text-slate-300">
                  <p>{displayedBio}</p>
                  {hasLongBio && (
                    <button
                      type="button"
                      onClick={() => setBioExpanded((prev) => !prev)}
                      className="mt-1 text-xs font-bold text-indigo-600 dark:text-indigo-400 hover:underline cursor-pointer"
                    >
                      {bioExpanded ? 'Show less' : 'Read more'}
                    </button>
                  )}
                </div>
              )}

              {/* Artist Top Tracks Preview */}
              {artist.topSongs.length > 0 && (
                <div className="space-y-2">
                  <p className="text-[11px] font-bold uppercase tracking-wider text-slate-500 dark:text-slate-400">
                    Popular by {artist.name}
                  </p>
                  <div className="divide-y divide-slate-200/60 dark:divide-slate-800/80 rounded-xl border border-slate-200/70 dark:border-slate-800/80 bg-slate-50/70 dark:bg-slate-950/40 overflow-hidden">
                    {artist.topSongs.slice(0, layout === 'stacked' ? 4 : 3).map((song, idx) => {
                      const isSongCurrent = Boolean(song.videoId && activeVideoId === song.videoId);
                      return (
                        <button
                          key={`${song.videoId || song.title}-${idx}`}
                          type="button"
                          data-prebuffer-vid={song.videoId || undefined}
                          data-prebuffer-title={song.title}
                          data-prebuffer-artist={artist.name}
                          onClick={() => onPlayTrack(song, artist.topSongs)}
                          className={`w-full min-h-[48px] px-3 py-2 flex items-center gap-2.5 text-left transition-colors cursor-pointer ${
                            isSongCurrent
                              ? 'bg-indigo-50/80 dark:bg-indigo-950/40'
                              : 'hover:bg-white/90 dark:hover:bg-slate-800/60'
                          }`}
                        >
                          <span className="w-4 text-[11px] font-bold text-slate-400 tabular-nums shrink-0 text-center">
                            {idx + 1}
                          </span>
                          <CardArtwork src={song.thumbnail} alt={song.title} sizeClass="w-9 h-9" />
                          <div className="min-w-0 flex-1">
                            <p
                              className={`text-xs sm:text-[13px] font-bold truncate ${
                                isSongCurrent
                                  ? 'text-indigo-700 dark:text-indigo-300'
                                  : 'text-slate-900 dark:text-slate-100'
                              }`}
                            >
                              {song.title}
                            </p>
                            <p className="text-[11px] text-slate-500 dark:text-slate-400 truncate">
                              {[song.album?.name, song.views || song.duration]
                                .filter(Boolean)
                                .join(' · ') || artist.name}
                            </p>
                          </div>
                          {song.duration && (
                            <span className="text-[11px] font-medium text-slate-400 tabular-nums shrink-0 hidden sm:inline-flex items-center gap-1">
                              <Clock className="w-3 h-3" />
                              {song.duration}
                            </span>
                          )}
                        </button>
                      );
                    })}
                  </div>
                </div>
              )}

              {/* Compact Discography Preview */}
              {discographyItems.length > 0 && (
                <div className="space-y-2">
                  <p className="text-[11px] font-bold uppercase tracking-wider text-slate-500 dark:text-slate-400">
                    Releases
                  </p>
                  <div className="grid grid-cols-2 sm:grid-cols-4 lg:grid-cols-2 xl:grid-cols-4 gap-2.5">
                    {discographyItems.slice(0, 4).map((rel, idx) => (
                      <button
                        key={`${rel.browseId || rel.title}-${idx}`}
                        type="button"
                        disabled={!rel.browseId}
                        onClick={() => rel.browseId && onOpenAlbum(rel.browseId, rel.title)}
                        className="text-left group cursor-pointer disabled:opacity-60 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-indigo-500 rounded-xl"
                      >
                        <CardArtwork
                          src={rel.thumbnail}
                          alt={rel.title}
                          sizeClass="w-full aspect-square"
                        />
                        <p className="mt-1.5 text-xs font-bold text-slate-900 dark:text-slate-100 truncate group-hover:text-indigo-600 dark:group-hover:text-indigo-400 transition-colors">
                          {rel.title}
                        </p>
                        <p className="text-[11px] text-slate-500 dark:text-slate-400 truncate">
                          {rel.year || rel.subtitle || 'Release'}
                        </p>
                      </button>
                    ))}
                  </div>
                </div>
              )}
            </div>

            <div className="flex flex-wrap items-center gap-2 pt-1">
              {artist.topSongs.length > 0 && (
                <button
                  type="button"
                  onClick={() => onPlayTrack(artist.topSongs[0], artist.topSongs)}
                  className="min-h-[40px] px-3.5 py-2 rounded-xl bg-indigo-600 hover:bg-indigo-700 text-white text-xs font-bold inline-flex items-center gap-1.5 transition-all active:scale-95 cursor-pointer whitespace-nowrap"
                >
                  <Play className="w-3.5 h-3.5 fill-current" />
                  <span>Play top songs</span>
                </button>
              )}
              <button
                type="button"
                onClick={() => onOpenArtist(artist.browseId, artist.name)}
                className="min-h-[40px] px-3 py-2 rounded-xl border border-slate-200 dark:border-slate-700 bg-white dark:bg-slate-900 hover:bg-slate-50 dark:hover:bg-slate-800 text-xs font-bold text-slate-700 dark:text-slate-200 inline-flex items-center gap-1.5 transition-colors cursor-pointer whitespace-nowrap"
              >
                <User className="w-3.5 h-3.5 shrink-0" />
                <span>Explore artist</span>
              </button>
            </div>
          </>
        ) : (
          <div className="flex-1 flex flex-col justify-between gap-4">
            <div className="space-y-3">
              <div className="flex items-center gap-1.5 text-[11px] font-bold uppercase tracking-wider text-slate-500 dark:text-slate-400">
                <Users className="w-3.5 h-3.5 text-indigo-600 dark:text-indigo-400 shrink-0" />
                <span>Artist Info</span>
              </div>
              <div className="flex items-center gap-3.5">
                <CardArtwork
                  src={track.thumbnail}
                  alt={getArtistsLine(track.artists)}
                  shape="circle"
                  sizeClass="w-14 h-14"
                />
                <div className="min-w-0 flex-1">
                  <p className="text-base font-extrabold text-slate-900 dark:text-slate-100 truncate">
                    {getArtistsLine(track.artists, track.subtitle)}
                  </p>
                  <p className="text-xs text-slate-500 dark:text-slate-400 mt-0.5">
                    Full artist discography is unavailable for this upload.
                  </p>
                </div>
              </div>
            </div>
            {track.artists[0]?.browseId && (
              <button
                type="button"
                onClick={() => onOpenArtist(track.artists[0].browseId!, track.artists[0].name)}
                className="min-h-[40px] px-3.5 py-2 rounded-xl border border-slate-200 dark:border-slate-700 bg-white dark:bg-slate-900 hover:bg-slate-50 dark:hover:bg-slate-800 text-xs font-bold text-slate-700 dark:text-slate-200 inline-flex items-center gap-1.5 self-start cursor-pointer"
              >
                <User className="w-3.5 h-3.5 shrink-0" />
                <span>View channel</span>
              </button>
            )}
          </div>
        )}
      </article>
      )}
    </div>
  );
}
