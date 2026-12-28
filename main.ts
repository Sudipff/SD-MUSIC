import { CORS_HEADERS, errorResponse, jsonResponse } from "./src/helpers/response.ts";
import { Router, type WorkerEnv } from "./src/helpers/router.ts";
import { registerConfigRoutes } from "./src/routes/config.ts";
import { registerContentRoutes } from "./src/routes/content.ts";
import { registerDiscoverRoutes } from "./src/routes/discover.ts";
import { registerInfoRoutes } from "./src/routes/info.ts";
import { registerSearchRoutes } from "./src/routes/search.ts";
import { registerStreamRoutes } from "./src/routes/stream.ts";

const router = new Router();

router.get("/", () =>
  jsonResponse({
    status: "ok",
    service: "SD Music API",
    endpoints: [
      "/api/config",
      "/api/search?q=<query>&filter=songs|videos|albums|artists|playlists",
      "/api/yt_search?q=<query>",
      "/api/songs/:id",
      "/api/albums/:id",
      "/api/artists/:id",
      "/api/browse/:id",
      "/api/trending",
      "/api/charts",
      "/api/radio?id=<videoId>",
      "/api/feed/home",
      "/api/stream?id=<videoId>",
      "/api/proxy?url=<encodedMediaUrl>",
      "/api/lyrics?track=<title>&artist=<artist>",
      "/api/artist/info?artist=<artist>",
    ],
  })
);

registerConfigRoutes(router);
registerSearchRoutes(router);
registerContentRoutes(router);
registerDiscoverRoutes(router);
registerStreamRoutes(router);
registerInfoRoutes(router);

export default {
  async fetch(req: Request, env: WorkerEnv): Promise<Response> {
    if (req.method === "OPTIONS") {
      return new Response(null, { status: 204, headers: CORS_HEADERS });
    }

    const pathname = new URL(req.url).pathname;
    try {
      const res = await router.handle(req, env);
      const finalRes = res ?? errorResponse("Route not found", 404);
      if (finalRes.status === 403) {
        console.warn(JSON.stringify({
          event: "worker_http_403",
          method: req.method,
          pathname,
          cfRay: req.headers.get("cf-ray") ?? undefined,
        }));
      }
      return finalRes;
    } catch (err) {
      const message = err instanceof Error ? err.message : "Internal Server Error";
      console.error(JSON.stringify({
        event: "worker_unhandled_error",
        method: req.method,
        pathname,
        error: message,
      }));
      return errorResponse("Internal server error", 500);
    }
  },
};
