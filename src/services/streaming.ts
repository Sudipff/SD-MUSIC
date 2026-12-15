const PIPED_INSTANCES = [
  "https://pipedapi.kavin.rocks",
  "https://pipedapi.adminforge.de",
  "https://pipedapi.leptons.xyz",
];

const VIDEO_ID_REGEX = /^[a-zA-Z0-9_-]{8,16}$/;
const IPV4_OR_IPV6_REGEX = /^(\d{1,3}(\.\d{1,3}){3}|\[?[0-9a-fA-F:]+\]?)$/;

const ALLOWED_PROXY_HOST_SUFFIXES = [
  ".googlevideo.com",
  "googlevideo.com",
  ".piped.kavin.rocks",
  ".pipedproxy.kavin.rocks",
  ".saavncdn.com",
  "saavncdn.com",
  ".jiosaavn.com",
  "jiosaavn.com",
  ".audius.co",
  "audius.co",
  ".ytimg.com",
  "lh3.googleusercontent.com",
];

interface PipedAudioStream {
  url: string;
  mimeType: string;
  bitrate: number;
}

interface PipedStreamsResponse {
  title?: string;
  uploader?: string;
  duration?: number;
  thumbnailUrl?: string;
  audioStreams?: PipedAudioStream[];
}

export function isValidVideoId(id: string): boolean {
  return VIDEO_ID_REGEX.test(id);
}

export function isAllowedProxyUrl(rawUrl: string): boolean {
  try {
    const parsed = new URL(rawUrl);
    if (parsed.protocol !== "https:") return false;
    if (parsed.username !== "" || parsed.password !== "") return false;
    if (parsed.port !== "" && parsed.port !== "443") return false;
    const host = parsed.hostname.toLowerCase();
    if (!host || IPV4_OR_IPV6_REGEX.test(host)) return false;
    return ALLOWED_PROXY_HOST_SUFFIXES.some((suffix) =>
      suffix.startsWith(".") ? host.endsWith(suffix) : host === suffix
    );
  } catch {
    return false;
  }
}

export async function getAudioStream(videoId: string) {
  if (!isValidVideoId(videoId)) {
    throw new Error("Invalid videoId format");
  }

  for (const base of PIPED_INSTANCES) {
    try {
      const res = await fetch(`${base}/streams/${encodeURIComponent(videoId)}`, {
        signal: AbortSignal.timeout(6_000),
      });
      if (!res.ok) continue;
      const data = (await res.json()) as PipedStreamsResponse;
      const audioStreams = (data.audioStreams ?? []).filter(
        (s) => typeof s?.url === "string" && s.url.startsWith("https://"),
      );

      if (audioStreams.length === 0) continue;

      const sorted = [...audioStreams].sort((a, b) => (b.bitrate ?? 0) - (a.bitrate ?? 0));
      return {
        videoId,
        title: data.title ?? "",
        artist: data.uploader ?? "",
        duration: data.duration ?? 0,
        thumbnail: data.thumbnailUrl ?? "",
        streamUrl: sorted[0].url,
        mimeType: sorted[0].mimeType,
        bitrate: sorted[0].bitrate,
        streams: sorted.map((s) => ({
          url: s.url,
          mimeType: s.mimeType,
          bitrate: s.bitrate,
        })),
      };
    } catch {
      // Try next Piped instance
    }
  }

  throw new Error("No audio stream available for this videoId");
}
