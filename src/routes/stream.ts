import { CORS_HEADERS, errorResponse, jsonResponse } from "../helpers/response.ts";
import { Router } from "../helpers/router.ts";
import {
  buildUpstreamMediaHeaders,
  getAudioStream,
  isAllowedProxyUrl,
  isValidVideoId,
  safeLogHost,
} from "../services/streaming.ts";

const MAX_PROXY_REDIRECTS = 3;

type ProxyFetchResult =
  | { ok: true; response: Response; finalHost: string }
  | { ok: false; reason: string; blockedHost: string };

async function fetchAllowlistedWithRedirects(
  initialUrl: string,
  range: string | null,
): Promise<ProxyFetchResult> {
  let currentUrl = initialUrl;
  for (let hop = 0; hop <= MAX_PROXY_REDIRECTS; hop++) {
    if (!isAllowedProxyUrl(currentUrl)) {
      return {
        ok: false,
        reason: "allowlist_blocked",
        blockedHost: safeLogHost(currentUrl),
      };
    }
    const controller = new AbortController();
    const timeoutId = setTimeout(() => controller.abort(), 15_000);
    let res: Response;
    try {
      res = await fetch(currentUrl, {
        headers: buildUpstreamMediaHeaders(currentUrl, range),
        redirect: "manual",
        signal: controller.signal,
      });
    } finally {
      clearTimeout(timeoutId);
    }
    if (res.status >= 300 && res.status < 400) {
      const location = res.headers.get("location");
      if (!location) {
        return { ok: true, response: res, finalHost: safeLogHost(currentUrl) };
      }
      let nextUrl: string;
      try {
        nextUrl = new URL(location, currentUrl).toString();
      } catch {
        return {
          ok: false,
          reason: "invalid_redirect_url",
          blockedHost: safeLogHost(currentUrl),
        };
      }
      if (!isAllowedProxyUrl(nextUrl)) {
        return {
          ok: false,
          reason: "redirect_host_blocked",
          blockedHost: safeLogHost(nextUrl),
        };
      }
      currentUrl = nextUrl;
      continue;
    }
    return { ok: true, response: res, finalHost: safeLogHost(currentUrl) };
  }
  return {
    ok: false,
    reason: "too_many_redirects",
    blockedHost: safeLogHost(currentUrl),
  };
}

export function registerStreamRoutes(router: Router) {
  router.get("/api/stream", async (_req, _params, url) => {
    const id = url.searchParams.get("id")?.trim();
    if (!id || !isValidVideoId(id)) {
      return errorResponse("Missing or invalid query parameter 'id'", 400);
    }
    try {
      const stream = await getAudioStream(id);
      return jsonResponse(stream);
    } catch (err) {
      const message = err instanceof Error ? err.message : "Stream lookup failed";
      console.error(JSON.stringify({
        event: "api_stream_failed",
        videoId: id,
        error: message,
      }));
      return errorResponse("Failed to resolve audio stream", 502);
    }
  });

  router.get("/api/proxy", async (req, _params, url) => {
    const target = url.searchParams.get("url")?.trim();
    if (!target || !isAllowedProxyUrl(target)) {
      console.warn(JSON.stringify({
        event: "proxy_403_allowlist_blocked",
        targetHost: target ? safeLogHost(target) : "missing",
      }));
      return errorResponse("URL host is not permitted by proxy allowlist", 403);
    }

    const range = req.headers.get("range");
    const result = await fetchAllowlistedWithRedirects(target, range);
    if (!result.ok) {
      console.warn(JSON.stringify({
        event: "proxy_403_redirect_blocked",
        reason: result.reason,
        blockedHost: result.blockedHost,
      }));
      return errorResponse("Redirect target is not permitted by proxy allowlist", 403);
    }

    const { response: upstream, finalHost } = result;
    if (upstream.status >= 400) {
      console.warn(JSON.stringify({
        event: upstream.status === 403 ? "proxy_upstream_403" : "proxy_upstream_error",
        upstreamStatus: upstream.status,
        upstreamHost: finalHost,
        hasRange: Boolean(range),
        cfRay: req.headers.get("cf-ray") ?? undefined,
      }));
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
