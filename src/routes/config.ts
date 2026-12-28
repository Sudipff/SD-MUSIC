import { jsonResponse } from "../helpers/response.ts";
import { type Router } from "../helpers/router.ts";

const DEFAULT_GAANA_API_BASE_URL = "https://gaana-api.sudipdebnathgff1.workers.dev/api";
const DEFAULT_UPDATE_URL = "https://api.github.com/repos/Sudipff/SD-MUSIC/releases/latest";

function parseSafeHttpsConfigUrl(raw: string | undefined, fallback: string): string {
  const candidate = (raw ?? "").trim();
  if (!candidate) return fallback;
  try {
    const parsed = new URL(candidate);
    if (parsed.protocol !== "https:" || parsed.username || parsed.password) {
      return fallback;
    }
    return parsed.toString().replace(/\/+$/, "");
  } catch {
    return fallback;
  }
}

export function registerConfigRoutes(router: Router) {
  router.get("/api/config", (_req, _params, _url, env) => {
    const minVersionRaw = Number.parseInt((env.APP_MIN_SUPPORTED_VERSION_CODE ?? "1").trim(), 10);
    const latestVersionRaw = Number.parseInt((env.APP_VERSION_CODE ?? "0").trim(), 10);
    return jsonResponse(
      {
        minSupportedVersionCode: Number.isFinite(minVersionRaw) && minVersionRaw > 0 ? minVersionRaw : 1,
        latestVersionCode: Number.isFinite(latestVersionRaw) && latestVersionRaw > 0 ? latestVersionRaw : 0,
        latestVersionName: (env.APP_VERSION_NAME ?? "").trim(),
        updateUrl: parseSafeHttpsConfigUrl(env.APP_UPDATE_URL, DEFAULT_UPDATE_URL),
        gaanaApiBaseUrl: parseSafeHttpsConfigUrl(env.GAANA_API_BASE_URL, DEFAULT_GAANA_API_BASE_URL),
        mandatoryUpdate: (env.APP_UPDATE_MANDATORY ?? "").trim().toLowerCase() === "true",
        enforceSecurityGate: true,
        lastFmConfigured: Boolean(env.LASTFM_API_KEY && env.LASTFM_API_KEY.trim().length > 0),
      },
      200,
      "no-store",
    );
  });
}
