import { errorResponse, jsonResponse } from "../helpers/response.ts";
import { detectRegion } from "../helpers/region.ts";
import { Router } from "../helpers/router.ts";
import { searchYouTube, searchYTMusic, YTM_FILTER_PARAMS } from "../services/ytmusic.ts";

const MAX_QUERY_LENGTH = 200;

function sanitizeQuery(raw: string | null): string | null {
  if (!raw) return null;
  const cleaned = raw.replace(/[\u0000-\u001F\u007F]/g, " ").trim();
  if (!cleaned || cleaned.length > MAX_QUERY_LENGTH) return null;
  return cleaned;
}

export function registerSearchRoutes(router: Router) {
  router.get("/api/search", async (req, _params, url) => {
    const q = sanitizeQuery(url.searchParams.get("q"));
    if (!q) return errorResponse("Missing or invalid query parameter 'q'", 400);
    const rawFilter = url.searchParams.get("filter")?.trim().toLowerCase() || undefined;
    if (rawFilter && !(rawFilter in YTM_FILTER_PARAMS)) {
      return errorResponse("Invalid query parameter 'filter'", 400);
    }
    const gl = detectRegion(req, url);
    const results = await searchYTMusic(q, rawFilter, gl);
    return jsonResponse({ query: q, filter: rawFilter ?? "all", region: gl, count: results.length, results });
  });

  router.get("/api/yt_search", async (req, _params, url) => {
    const q = sanitizeQuery(url.searchParams.get("q"));
    if (!q) return errorResponse("Missing or invalid query parameter 'q'", 400);
    const gl = detectRegion(req, url);
    const results = await searchYouTube(q, gl);
    return jsonResponse({ query: q, region: gl, count: results.length, results });
  });
}
