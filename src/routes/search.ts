import { errorResponse, jsonResponse } from "../helpers/response.ts";
import { detectRegion } from "../helpers/region.ts";
import { Router } from "../helpers/router.ts";
import { searchYouTube, searchYTMusic } from "../services/ytmusic.ts";

export function registerSearchRoutes(router: Router) {
  router.get("/api/search", async (req, _params, url) => {
    const q = url.searchParams.get("q")?.trim();
    if (!q) return errorResponse("Missing query parameter 'q'", 400);
    const filter = url.searchParams.get("filter")?.trim() || undefined;
    const gl = detectRegion(req, url);
    const results = await searchYTMusic(q, filter, gl);
    return jsonResponse({ query: q, filter: filter ?? "all", region: gl, count: results.length, results });
  });

  router.get("/api/yt_search", async (req, _params, url) => {
    const q = url.searchParams.get("q")?.trim();
    if (!q) return errorResponse("Missing query parameter 'q'", 400);
    const gl = detectRegion(req, url);
    const results = await searchYouTube(q, gl);
    return jsonResponse({ query: q, region: gl, count: results.length, results });
  });
}
