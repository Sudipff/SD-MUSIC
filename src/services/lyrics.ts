export async function getLyrics(track: string, artist = "") {
  const qs = new URLSearchParams({ track_name: track });
  if (artist) qs.set("artist_name", artist);

  const res = await fetch(`https://lrclib.net/api/get?${qs.toString()}`, {
    headers: { "User-Agent": "SDMusicWorker/1.0" },
  });

  if (!res.ok) {
    return { syncedLyrics: null, plainLyrics: null };
  }

  // deno-lint-ignore no-explicit-any
  const data: any = await res.json();
  return {
    id: data.id ?? null,
    trackName: data.trackName ?? track,
    artistName: data.artistName ?? artist,
    syncedLyrics: data.syncedLyrics ?? null,
    plainLyrics: data.plainLyrics ?? null,
  };
}
