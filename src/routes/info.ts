import { CORS_HEADERS, errorResponse, jsonResponse } from "../helpers/response.ts";
import { Router, type WorkerEnv } from "../helpers/router.ts";
import { getLyrics } from "../services/lyrics.ts";

function buildVersionResponse(env: WorkerEnv): Response {
  const parsedCode = Number.parseInt(env.APP_VERSION_CODE ?? "1", 10);
  const versionCode = Number.isFinite(parsedCode) && parsedCode > 0 ? parsedCode : 1;
  const versionName = (env.APP_VERSION_NAME ?? "1.0.0").trim() || "1.0.0";
  const updateUrl = (env.APP_UPDATE_URL ?? "").trim();
  const releaseNotes = (env.APP_RELEASE_NOTES ?? "").trim();
  const mandatory = (env.APP_UPDATE_MANDATORY ?? "").trim().toLowerCase() === "true";

  return new Response(
    JSON.stringify({
      versionCode,
      versionName,
      updateUrl,
      releaseNotes,
      mandatory,
    }),
    {
      status: 200,
      headers: {
        "Content-Type": "application/json; charset=utf-8",
        "Cache-Control": "no-store, max-age=0",
        ...CORS_HEADERS,
      },
    }
  );
}

const MAX_PARAM_LENGTH = 200;

function sanitizeParam(raw: string | null): string | null {
  if (!raw) return null;
  const cleaned = raw.replace(/[\u0000-\u001F\u007F]/g, " ").trim();
  if (!cleaned || cleaned.length > MAX_PARAM_LENGTH) return null;
  return cleaned;
}

export function registerInfoRoutes(router: Router) {
  router.get("/version.json", (_req, _params, _url, env) => buildVersionResponse(env));
  router.get("/api/version", (_req, _params, _url, env) => buildVersionResponse(env));

  router.get("/api/lyrics", async (_req, _params, url) => {
    const track = sanitizeParam(url.searchParams.get("track"));
    const rawArtist = url.searchParams.get("artist");
    const artist = rawArtist ? (sanitizeParam(rawArtist) ?? "") : "";
    if (!track) return errorResponse("Missing or invalid query parameter 'track'", 400);
    const lyrics = await getLyrics(track, artist);
    return jsonResponse(lyrics);
  });

  router.get("/api/artist/info", async (_req, _params, url, env) => {
    const artist = sanitizeParam(url.searchParams.get("artist"));
    if (!artist) return errorResponse("Missing or invalid query parameter 'artist'", 400);
    const apiKey = env.LASTFM_API_KEY;
    if (!apiKey) {
      return errorResponse("Artist info service is temporarily unavailable", 503);
    }

    const qs = new URLSearchParams({
      method: "artist.getinfo",
      artist,
      api_key: apiKey,
      format: "json",
    });

    const res = await fetch(`https://ws.audioscrobbler.com/2.0/?${qs.toString()}`, {
      signal: AbortSignal.timeout(8_000),
    });
    if (!res.ok) {
      return errorResponse("Upstream artist info service unavailable", 502);
    }
    return jsonResponse(await res.json());
  });
}
