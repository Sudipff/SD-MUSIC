const PIPED_INSTANCES = [
  "https://pipedapi.kavin.rocks",
  "https://pipedapi.adminforge.de",
  "https://pipedapi.leptons.xyz",
];

const VIDEO_ID_REGEX = /^[a-zA-Z0-9_-]{8,16}$/;
const IPV4_OR_IPV6_REGEX = /^(\d{1,3}(\.\d{1,3}){3}|\[?[0-9a-fA-F:]+\]?)$/;
const SAFE_RANGE_REGEX = /^bytes=\d*-\d*(?:,\s*\d*-\d*)*$/;

const DEFAULT_MEDIA_USER_AGENT =
  "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";

const ALLOWED_PROXY_HOST_SUFFIXES = [
  ".googlevideo.com",
  "googlevideo.com",
  ".piped.kavin.rocks",
  ".pipedproxy.kavin.rocks",
  "pipedproxy.kavin.rocks",
  ".piped.adminforge.de",
  ".pipedproxy.adminforge.de",
  "pipedproxy.adminforge.de",
  ".piped.leptons.xyz",
  ".pipedproxy.leptons.xyz",
  "pipedproxy.leptons.xyz",
  ".saavncdn.com",
  "saavncdn.com",
  ".cdnsrv.jio.com",
  "cdnsrv.jio.com",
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

export function safeLogHost(rawUrl: string): string {
  try {
    return new URL(rawUrl).hostname.toLowerCase();
  } catch {
    return "invalid-url";
  }
}

export function isAllowedProxyUrl(rawUrl: string): boolean {
  try {
    const parsed = new URL(rawUrl);
    if (parsed.protocol !== "https:") return false;
    if (parsed.username !== "" || parsed.password !== "") return false;
    if (parsed.port !== "" && parsed.port !== "443") return false;
    const host = parsed.hostname.toLowerCase();
    if (!host || host === "localhost" || host.endsWith(".local")) return false;
    if (IPV4_OR_IPV6_REGEX.test(host)) return false;
    return ALLOWED_PROXY_HOST_SUFFIXES.some((suffix) =>
      suffix.startsWith(".") ? host.endsWith(suffix) : host === suffix
    );
  } catch {
    return false;
  }
}

export function buildUpstreamMediaHeaders(
  rawUrl: string,
  range?: string | null,
): Record<string, string> {
  const headers: Record<string, string> = {
    "User-Agent": DEFAULT_MEDIA_USER_AGENT,
    "Accept": "*/*",
  };

  try {
    const parsed = new URL(rawUrl);
    const host = parsed.hostname.toLowerCase();
    if (host === "googlevideo.com" || host.endsWith(".googlevideo.com")) {
      const pathClientMatch = /(?:^|\/)c\/([^/]+)/i.exec(parsed.pathname);
      const client = (parsed.searchParams.get("c") ?? pathClientMatch?.[1])?.toUpperCase();
      switch (client) {
        case "IOS":
          headers["User-Agent"] =
            "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)";
          break;
        case "ANDROID":
          headers["User-Agent"] =
            "com.google.android.youtube/20.10.38 (Linux; U; Android 11) gzip";
          break;
        case "ANDROID_VR":
          headers["User-Agent"] =
            "com.google.android.apps.youtube.vr.oculus/1.61.48 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip";
          break;
        case "ANDROID_MUSIC":
          headers["User-Agent"] =
            "com.google.android.apps.youtube.music/7.29.52 (Linux; U; Android 11) gzip";
          break;
        case "MWEB":
          headers["User-Agent"] =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36";
          headers["Origin"] = "https://www.youtube.com";
          headers["Referer"] = "https://www.youtube.com/";
          break;
        case "WEB_REMIX":
          headers["Origin"] = "https://music.youtube.com";
          headers["Referer"] = "https://music.youtube.com/";
          break;
        case "WEB":
        case "WEB_EMBEDDED_PLAYER":
          headers["Origin"] = "https://www.youtube.com";
          headers["Referer"] = "https://www.youtube.com/";
          break;
        case "TVHTML5":
        case "TVHTML5_SIMPLY_EMBEDDED_PLAYER":
          headers["User-Agent"] =
            "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version";
          headers["Origin"] = "https://www.youtube.com";
          headers["Referer"] = "https://www.youtube.com/";
          break;
        default:
          break;
      }
    }
  } catch {
    // Keep default headers
  }

  const trimmedRange = range?.trim();
  if (trimmedRange && SAFE_RANGE_REGEX.test(trimmedRange)) {
    headers["Range"] = trimmedRange;
  }

  return headers;
}

async function probeStreamCandidate(rawUrl: string): Promise<{ ok: boolean; status: number }> {
  let currentUrl = rawUrl;
  try {
    for (let hop = 0; hop <= 3; hop++) {
      if (!isAllowedProxyUrl(currentUrl)) {
        return { ok: false, status: 403 };
      }
      const res = await fetch(currentUrl, {
        method: "GET",
        headers: buildUpstreamMediaHeaders(currentUrl, "bytes=0-0"),
        redirect: "manual",
        signal: AbortSignal.timeout(3_500),
      });
      res.body?.cancel().catch(() => {});
      if (res.status >= 300 && res.status < 400) {
        const location = res.headers.get("location");
        if (!location) return { ok: false, status: res.status };
        currentUrl = new URL(location, currentUrl).toString();
        continue;
      }
      return { ok: res.ok, status: res.status };
    }
    return { ok: false, status: 0 };
  } catch {
    return { ok: false, status: 0 };
  }
}

export async function getAudioStream(videoId: string) {
  if (!isValidVideoId(videoId)) {
    throw new Error("Invalid videoId format");
  }

  const failureReasons: string[] = [];

  for (const base of PIPED_INSTANCES) {
    const instanceHost = safeLogHost(base);
    try {
      const res = await fetch(`${base}/streams/${encodeURIComponent(videoId)}`, {
        headers: {
          "User-Agent": DEFAULT_MEDIA_USER_AGENT,
          "Accept": "application/json",
        },
        signal: AbortSignal.timeout(6_000),
      });
      if (!res.ok) {
        const reason = `${instanceHost}:HTTP_${res.status}`;
        failureReasons.push(reason);
        console.warn(JSON.stringify({
          event: "stream_piped_upstream_error",
          videoId,
          instanceHost,
          status: res.status,
        }));
        continue;
      }
      const data = (await res.json()) as PipedStreamsResponse;
      const audioStreams = (data.audioStreams ?? []).filter(
        (s) => typeof s?.url === "string" && isAllowedProxyUrl(s.url),
      );

      if (audioStreams.length === 0) {
        failureReasons.push(`${instanceHost}:NO_ALLOWED_STREAMS`);
        console.warn(JSON.stringify({
          event: "stream_piped_empty",
          videoId,
          instanceHost,
          rawCount: data.audioStreams?.length ?? 0,
        }));
        continue;
      }

      const sorted = [...audioStreams].sort((a, b) => (b.bitrate ?? 0) - (a.bitrate ?? 0));
      const isBlockedStatus = (status: number) => status === 403 || status === 410 || status === 404;
      const topProbe = await probeStreamCandidate(sorted[0].url);
      let usableStreams = sorted;

      if (isBlockedStatus(topProbe.status)) {
        const remaining = sorted.slice(1);
        const topMime = sorted[0].mimeType.split(";")[0]?.toLowerCase() ?? "";
        const alternateCandidates = [
          ...remaining.filter((s) => (s.mimeType.split(";")[0]?.toLowerCase() ?? "") !== topMime),
          ...remaining.filter((s) => (s.mimeType.split(";")[0]?.toLowerCase() ?? "") === topMime),
        ].slice(0, 3);

        const extraProbes = await Promise.all(
          alternateCandidates.map(async (candidate) => ({
            candidate,
            probe: await probeStreamCandidate(candidate.url),
          })),
        );
        const blockedUrls = new Set<string>([sorted[0].url]);
        const verifiedExtras: PipedAudioStream[] = [];
        for (const { candidate, probe } of extraProbes) {
          if (isBlockedStatus(probe.status)) {
            blockedUrls.add(candidate.url);
          } else if (probe.ok) {
            verifiedExtras.push(candidate);
          }
        }
        const nonBlocked = sorted.filter((s) => !blockedUrls.has(s.url));
        if (nonBlocked.length === 0) {
          const reason = `${instanceHost}:STREAM_HTTP_${topProbe.status}`;
          failureReasons.push(reason);
          console.warn(JSON.stringify({
            event: "stream_candidate_rejected",
            videoId,
            instanceHost,
            streamHost: safeLogHost(sorted[0].url),
            status: topProbe.status,
          }));
          continue;
        }
        const verifiedSet = new Set(verifiedExtras.map((s) => s.url));
        usableStreams = [
          ...verifiedExtras,
          ...nonBlocked.filter((s) => !verifiedSet.has(s.url)),
        ];
      }

      return {
        videoId,
        title: data.title ?? "",
        artist: data.uploader ?? "",
        duration: data.duration ?? 0,
        thumbnail: data.thumbnailUrl ?? "",
        streamUrl: usableStreams[0].url,
        mimeType: usableStreams[0].mimeType,
        bitrate: usableStreams[0].bitrate,
        streams: usableStreams.map((s) => ({
          url: s.url,
          mimeType: s.mimeType,
          bitrate: s.bitrate,
        })),
      };
    } catch (err) {
      const errMsg = err instanceof Error ? err.message : "unknown";
      failureReasons.push(`${instanceHost}:${errMsg}`);
      console.warn(JSON.stringify({
        event: "stream_piped_exception",
        videoId,
        instanceHost,
        error: errMsg,
      }));
    }
  }

  console.error(JSON.stringify({
    event: "stream_all_instances_failed",
    videoId,
    reasons: failureReasons,
  }));
  throw new Error("No audio stream available for this videoId");
}
