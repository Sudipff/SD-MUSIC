import { errorResponse, jsonResponse } from "../helpers/response.ts";
import { detectRegion } from "../helpers/region.ts";
import { Router } from "../helpers/router.ts";
import { isValidVideoId } from "../services/streaming.ts";
import { ytmPost } from "../services/ytmusic.ts";

const BROWSE_ID_REGEX = /^[a-zA-Z0-9_-]{4,80}$/;

export function registerContentRoutes(router: Router) {
  router.get("/api/songs/:id", async (req, params, url) => {
    const id = params.id?.trim();
    if (!id || !isValidVideoId(id)) {
      return errorResponse("Invalid song videoId", 400);
    }
    const gl = detectRegion(req, url);
    const data = await ytmPost("player", { videoId: id }, gl);
    return jsonResponse(data);
  });

  router.get("/api/albums/:id", async (req, params, url) => {
    const id = params.id?.trim();
    if (!id || !BROWSE_ID_REGEX.test(id)) {
      return errorResponse("Invalid album browseId", 400);
    }
    const gl = detectRegion(req, url);
    const data = await ytmPost("browse", { browseId: id }, gl);
    return jsonResponse(data);
  });

  router.get("/api/artists/:id", async (req, params, url) => {
    const id = params.id?.trim();
    if (!id || !BROWSE_ID_REGEX.test(id)) {
      return errorResponse("Invalid artist browseId", 400);
    }
    const gl = detectRegion(req, url);
    const data = await ytmPost("browse", { browseId: id }, gl);
    return jsonResponse(data);
  });

  router.get("/api/browse/:id", async (req, params, url) => {
    const id = params.id?.trim();
    if (!id || !BROWSE_ID_REGEX.test(id)) {
      return errorResponse("Invalid browseId", 400);
    }
    const gl = detectRegion(req, url);
    const data = await ytmPost("browse", { browseId: id }, gl);
    return jsonResponse(data);
  });
}
