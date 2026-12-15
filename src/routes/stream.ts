import { CORS_HEADERS, errorResponse, jsonResponse } from "../helpers/response.ts";
import { Router } from "../helpers/router.ts";
import { getAudioStream, isAllowedProxyUrl, isValidVideoId } from "../services/streaming.ts";

const MAX_PROXY_REDIRECTS = 3;

async function fetchAllowlistedWithRedirects(
  initialUrl: string,
  range: string | null,
): Promise<Response | null> {
  let currentUrl = initialUrl;
  for (let hop = 0; hop <= MAX_PROXY_REDIRECTS; hop++) {
    if (!isAllowedProxyUrl(currentUrl)) return null;
    const res = await fetch(currentUrl, {
      headers: range ? { Range: range } : undefined,
      redirect: "manual",
      signal: AbortSignal.timeout(15_000),
    });
    if (res.status >= 300 && res.status < 400) {
      const location = res.headers.get("location");
      if (!location) return res;
      let nextUrl: string;
      try {
        nextUrl = new URL(location, currentUrl).toString();
      } catch {
        return null;
      }
      if (!isAllowedProxyUrl(nextUrl)) return null;
      currentUrl = nextUrl;
      continue;
    }
    return res;
  }
  return null;
}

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
    const upstream = await fetchAllowlistedWithRedirects(target, range);
    if (!upstream) {
      return errorResponse("Redirect target is not permitted by proxy allowlist", 403);
    }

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
