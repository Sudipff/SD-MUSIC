const REGION_REGEX = /^[A-Z]{2}$/;

export function detectRegion(req: Request, url: URL): string {
  const queryRegion = url.searchParams.get("gl")?.trim().toUpperCase();
  if (queryRegion && REGION_REGEX.test(queryRegion)) {
    return queryRegion;
  }

  const cfCountry = req.headers.get("cf-ipcountry")?.trim().toUpperCase();
  if (cfCountry && REGION_REGEX.test(cfCountry)) {
    return cfCountry;
  }

  return "IN";
}
