import { CORS_HEADERS, errorResponse, jsonResponse } from "./src/helpers/response.ts";
import { Router } from "./src/helpers/router.ts";
import { searchYTMusic, ytmPost } from "./src/services/ytmusic.ts";
import { getAudioStream } from "./src/services/streaming.ts";
import { getLyrics } from "./src/services/lyrics.ts";

const router = new Router();

// Health check
router.get("/", () =>
  jsonResponse({ status: "ok", service: "SD Music Deno API" })
);

// Search tracks: GET /api/search?q=arijit+singh
router.get("/api/search", async (_req, _params, url) => {
  const q = url.searchParams.get("q")?.trim();
  if (!q) return errorResponse("Missing query parameter 'q'", 400);
  const results = await searchYTMusic(q);
  return jsonResponse({ query: q, count: results.length, results });
});

// Audio stream: GET /api/stream?id=<videoId>
router.get("/api/stream", async (_req, _params, url) => {
  const id = url.searchParams.get("id")?.trim();
  if (!id) return errorResponse("Missing query parameter 'id'", 400);
  const stream = await getAudioStream(id);
  return jsonResponse(stream);
});

// Audio proxy (with Range support for seeking): GET /api/proxy?url=<encodedUrl>
router.get("/api/proxy", async (req, _params, url) => {
  const target = url.searchParams.get("url");
  if (!target || !target.startsWith("https://")) {
    return errorResponse("Invalid stream URL", 400);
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
  return new Response(upstream.body, { status: upstream.status, headers });
});

// Synced & plain lyrics: GET /api/lyrics?track=Kesariya&artist=Arijit+Singh
router.get("/api/lyrics", async (_req, _params, url) => {
  const track = url.searchParams.get("track")?.trim();
  const artist = url.searchParams.get("artist")?.trim() ?? "";
  if (!track) return errorResponse("Missing query parameter 'track'", 400);
  const lyrics = await getLyrics(track, artist);
  return jsonResponse(lyrics);
});

// Album / Artist browse: GET /api/browse/:id
router.get("/api/browse/:id", async (_req, params) => {
  const data = await ytmPost("browse", { browseId: params.id });
  return jsonResponse(data);
});

// Trending / Home feed: GET /api/trending
router.get("/api/trending", async () => {
  const results = await searchYTMusic("top trending songs");
  return jsonResponse({ results });
});

const port = Number(Deno.env.get("PORT") ?? 8000);

Deno.serve({ port }, async (req) => {
  if (req.method === "OPTIONS") {
    return new Response(null, { status: 204, headers: CORS_HEADERS });
  }

  try {
    const res = await router.handle(req);
    return res ?? errorResponse("Route not found", 404);
  } catch (err) {
    const message = err instanceof Error ? err.message : "Internal Server Error";
    return errorResponse(message, 500);
  }
});
