import { errorResponse, jsonResponse } from "../helpers/response.ts";
import { Router } from "../helpers/router.ts";
import { getLyrics } from "../services/lyrics.ts";

export function registerInfoRoutes(router: Router) {
  router.get("/api/lyrics", async (_req, _params, url) => {
    const track = url.searchParams.get("track")?.trim();
    const artist = url.searchParams.get("artist")?.trim() ?? "";
    if (!track) return errorResponse("Missing query parameter 'track'", 400);
    const lyrics = await getLyrics(track, artist);
    return jsonResponse(lyrics);
  });

  router.get("/api/artist/info", async (_req, _params, url, env) => {
    const artist = url.searchParams.get("artist")?.trim();
    if (!artist) return errorResponse("Missing query parameter 'artist'", 400);
    const apiKey = env.LASTFM_API_KEY;
    if (!apiKey) {
      return errorResponse("LASTFM_API_KEY secret is not configured", 503);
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
      return errorResponse(`Last.fm error: ${res.status}`, 502);
    }
    return jsonResponse(await res.json());
  });
}
