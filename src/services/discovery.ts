import { searchYTMusic, ytmPost } from "./ytmusic.ts";

export async function getTrending(gl = "IN") {
  const results = await searchYTMusic("top trending songs", "songs", gl);
  return { region: gl, count: results.length, results };
}

export async function getCharts(gl = "IN") {
  const results = await searchYTMusic("top charts hits", "songs", gl);
  return { region: gl, count: results.length, results };
}

export async function getRadio(videoId: string, gl = "IN") {
  // deno-lint-ignore no-explicit-any
  const raw: any = await ytmPost(
    "next",
    {
      videoId,
      playlistId: `RDAMVM${videoId}`,
      isAudioOnly: true,
    },
    gl,
  );

  const tabs =
    raw?.contents?.singleColumnMusicWatchNextResultsRenderer?.tabbedRenderer
      ?.watchNextTabbedResultsRenderer?.tabs ?? [];
  const items =
    tabs[0]?.tabRenderer?.content?.musicQueueRenderer?.content
      ?.playlistPanelRenderer?.contents ?? [];

  const tracks = [];
  for (const item of items) {
    const r = item?.playlistPanelVideoRenderer;
    if (!r?.videoId) continue;
    const title: string = r?.title?.runs?.[0]?.text ?? "Unknown";
    const artist: string = r?.longBylineText?.runs?.[0]?.text ?? "Unknown Artist";
    const thumbs: Array<{ url?: string }> = r?.thumbnail?.thumbnails ?? [];
    tracks.push({
      videoId: r.videoId,
      title,
      artist,
      thumbnail: thumbs[thumbs.length - 1]?.url ?? "",
      duration: r?.lengthText?.runs?.[0]?.text,
    });
  }

  return { seedVideoId: videoId, count: tracks.length, results: tracks };
}
