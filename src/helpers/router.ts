import { errorResponse } from "./response.ts";

export interface WorkerEnv {
  LASTFM_API_KEY?: string;
  APP_VERSION_CODE?: string;
  APP_VERSION_NAME?: string;
  APP_MIN_SUPPORTED_VERSION_CODE?: string;
  APP_UPDATE_URL?: string;
  APP_RELEASE_NOTES?: string;
  APP_UPDATE_MANDATORY?: string;
  GAANA_API_BASE_URL?: string;
}

export type RouteHandler = (
  req: Request,
  params: Record<string, string>,
  url: URL,
  env: WorkerEnv,
) => Promise<Response> | Response;

interface Route {
  method: string;
  pattern: URLPattern;
  handler: RouteHandler;
}

export class Router {
  private routes: Route[] = [];

  get(pathname: string, handler: RouteHandler) {
    this.routes.push({
      method: "GET",
      pattern: new URLPattern({ pathname }),
      handler,
    });
  }

  async handle(req: Request, env: WorkerEnv): Promise<Response | null> {
    const url = new URL(req.url);
    for (const route of this.routes) {
      if (route.method !== req.method) continue;
      const match = route.pattern.exec(url);
      if (match) {
        const params: Record<string, string> = {};
        for (const [k, v] of Object.entries(match.pathname.groups)) {
          if (v !== undefined) {
            try {
              params[k] = decodeURIComponent(v);
            } catch {
              return errorResponse("Malformed URL parameter", 400);
            }
          }
        }
        return await route.handler(req, params, url, env);
      }
    }
    return null;
  }
}
