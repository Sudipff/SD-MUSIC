import { CORS_HEADERS, errorResponse, jsonResponse } from "../helpers/response.ts";
import { Router } from "../helpers/router.ts";
import { getAudioStream, isAllowedProxyUrl, isValidVideoId } from "../services/streaming.ts";

export function registerStreamRoutes(router: Router) {
  router.get("/api/stream", async (_req, _params, url) => {
    const id = url.searchParams.get("id")?.trim();
    if (!id || !isValidVideoId(id)) {
      return errorResponse("Missing or invalid query parameter 'id'", 400);
    }
    const stream = await getAudioStream(id);
    return jsonResponse(stream);
  });

  router.get("/api/proxy", async (req, _params, url) => {
    const target = url.searchParams.get("url")?.trim();
    if (!target || !isAllowedProxyUrl(target)) {
      return errorResponse("URL host is not permitted by proxy allowlist", 403);
    }

    const range = req.headers.get("range");
    const upstream = await fetch(target, {
      headers: range ? { Range: range } : undefined,
    });

    const headers = new Headers(CORS_HEADERS);
    for (const h of ["content-type", "content-length", "content-range", "accept-ranges"]) {
      const val = upstream.headers.get(h);
      if (val) headers.set(h, val);
    }

    return new Response(upstream.body, {
      status: upstream.status,
      headers,
    });
  });
}
