import { errorResponse, jsonResponse } from "../helpers/response.ts";
import { detectRegion } from "../helpers/region.ts";
import { Router } from "../helpers/router.ts";
import { getCharts, getRadio, getTrending } from "../services/discovery.ts";
import { isValidVideoId } from "../services/streaming.ts";

export function registerDiscoverRoutes(router: Router) {
  router.get("/api/trending", async (req, _params, url) => {
    const gl = detectRegion(req, url);
    return jsonResponse(await getTrending(gl));
  });

  router.get("/api/charts", async (req, _params, url) => {
    const gl = detectRegion(req, url);
    return jsonResponse(await getCharts(gl));
  });

  router.get("/api/radio", async (req, _params, url) => {
    const videoId = url.searchParams.get("id")?.trim();
    if (!videoId || !isValidVideoId(videoId)) {
      return errorResponse("Missing or invalid query parameter 'id'", 400);
    }
    const gl = detectRegion(req, url);
    return jsonResponse(await getRadio(videoId, gl));
  });

  router.get("/api/feed/home", async (req, _params, url) => {
    const gl = detectRegion(req, url);
    const [trending, charts] = await Promise.all([
      getTrending(gl),
      getCharts(gl),
    ]);
    return jsonResponse({
      region: gl,
      sections: [
        { title: "Trending Now", items: trending.results },
        { title: "Top Charts", items: charts.results },
      ],
    });
  });
}
