const YTM_API = "https://music.youtube.com/youtubei/v1";
const YT_API = "https://www.youtube.com/youtubei/v1";

const WEB_REMIX_CONTEXT = {
  client: {
    clientName: "WEB_REMIX",
    clientVersion: "1.20250101.01.00",
    hl: "en",
    gl: "IN",
  },
};

const WEB_CONTEXT = {
  client: {
    clientName: "WEB",
    clientVersion: "2.20250101.00.00",
    hl: "en",
    gl: "IN",
  },
};

export const YTM_FILTER_PARAMS: Record<string, string> = {
  songs: "EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D",
  videos: "EgWKAQIQAWoKEAkQChAFEAMQBA%3D%3D",
  albums: "EgWKAQIYAWoKEAkQChAFEAMQBA%3D%3D",
  artists: "EgWKAQIgAWoKEAkQChAFEAMQBA%3D%3D",
  playlists: "EgWKAQIoAWoKEAkQChAFEAMQBA%3D%3D",
};

export interface TrackSummary {
  videoId: string;
  title: string;
  artist: string;
  thumbnail: string;
  duration?: string;
}

export async function ytmPost(
  endpoint: string,
  body: Record<string, unknown>,
  gl = "IN",
): Promise<Record<string, unknown>> {
  const res = await fetch(`${YTM_API}/${endpoint}?prettyPrint=false`, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      "User-Agent":
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36",
      "Origin": "https://music.youtube.com",
    },
    body: JSON.stringify({
      context: {
        client: {
          ...WEB_REMIX_CONTEXT.client,
          gl,
        },
      },
      ...body,
    }),
    signal: AbortSignal.timeout(10_000),
  });

  if (!res.ok) {
    throw new Error(`YTMusic API error: ${res.status}`);
  }
  return (await res.json()) as Record<string, unknown>;
}

export async function ytPost(
  endpoint: string,
  body: Record<string, unknown>,
  gl = "IN",
): Promise<Record<string, unknown>> {
  const res = await fetch(`${YT_API}/${endpoint}?prettyPrint=false`, {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      "User-Agent":
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36",
      "Origin": "https://www.youtube.com",
    },
    body: JSON.stringify({
      context: {
        client: {
          ...WEB_CONTEXT.client,
          gl,
        },
      },
      ...body,
    }),
    signal: AbortSignal.timeout(10_000),
  });

  if (!res.ok) {
    throw new Error(`YouTube API error: ${res.status}`);
  }
  return (await res.json()) as Record<string, unknown>;
}

export async function searchYTMusic(
  query: string,
  filter?: string,
  gl = "IN",
): Promise<TrackSummary[]> {
  const params = filter ? YTM_FILTER_PARAMS[filter.toLowerCase()] : undefined;
  const raw = await ytmPost(
    "search",
    {
      query,
      ...(params ? { params } : {}),
    },
    gl,
  ) as Record<string, any>;

  const tracks: TrackSummary[] = [];
  const tabs = raw?.contents?.tabbedSearchResultsRenderer?.tabs ?? [];
  const sections =
    tabs[0]?.tabRenderer?.content?.sectionListRenderer?.contents ?? [];

  for (const section of sections) {
    const shelf = section?.musicShelfRenderer;
    if (!shelf?.contents) continue;

    for (const item of shelf.contents) {
      const r = item?.musicResponsiveListItemRenderer;
      const videoId: string | undefined = r?.playlistItemData?.videoId ??
        r?.overlay?.musicItemThumbnailOverlayRenderer?.content
          ?.musicPlayButtonRenderer?.playNavigationEndpoint?.watchEndpoint
          ?.videoId;

      if (!videoId) continue;

      const flex = r?.flexColumns ?? [];
      const title: string =
        flex[0]?.musicResponsiveListItemFlexColumnRenderer?.text?.runs?.[0]
          ?.text ?? "Unknown";
      const subtitleRuns: Array<{ text?: string }> =
        flex[1]?.musicResponsiveListItemFlexColumnRenderer?.text?.runs ?? [];
      const artist = subtitleRuns[0]?.text ?? "Unknown Artist";
      const lastRun = subtitleRuns[subtitleRuns.length - 1]?.text;
      const duration = lastRun && /^\d{1,2}:\d{2}(:\d{2})?$/.test(lastRun)
        ? lastRun
        : undefined;
      const thumbs: Array<{ url?: string }> =
        r?.thumbnail?.musicThumbnailRenderer?.thumbnail?.thumbnails ?? [];
      const thumbnail = thumbs[thumbs.length - 1]?.url ?? "";

      tracks.push({ videoId, title, artist, thumbnail, duration });
    }
  }

  return tracks;
}

export async function searchYouTube(
  query: string,
  gl = "IN",
): Promise<TrackSummary[]> {
  const raw = (await ytPost("search", { query }, gl)) as Record<string, any>;
  const tracks: TrackSummary[] = [];
  const sections =
    raw?.contents?.twoColumnSearchResultsRenderer?.primaryContents
      ?.sectionListRenderer?.contents ?? [];

  for (const section of sections) {
    const items = section?.itemSectionRenderer?.contents ?? [];
    for (const item of items) {
      const v = item?.videoRenderer;
      if (!v?.videoId) continue;
      const title: string = v?.title?.runs?.[0]?.text ?? "Unknown";
      const artist: string = v?.ownerText?.runs?.[0]?.text ?? "Unknown Artist";
      const thumbs: Array<{ url?: string }> = v?.thumbnail?.thumbnails ?? [];
      const thumbnail = thumbs[thumbs.length - 1]?.url ?? "";
      const duration: string | undefined = v?.lengthText?.simpleText;
      tracks.push({
        videoId: v.videoId,
        title,
        artist,
        thumbnail,
        duration,
      });
    }
  }

  return tracks;
}
