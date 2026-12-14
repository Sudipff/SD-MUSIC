import { NextRequest, NextResponse } from 'next/server';
import { isSafeMediaProxyUrl } from '@/lib/musicApiServer';

export const runtime = 'nodejs';
export const dynamic = 'force-dynamic';

const MAX_REDIRECTS = 3;
const UPSTREAM_TIMEOUT_MS = 20000;
const ALLOWED_RANGE_PATTERN = /^bytes=\d*-\d*(,\s*\d*-\d*)*$/;

function isAllowedMediaContentType(contentType: string | null): boolean {
  if (!contentType) return true;
  const normalized = contentType.split(';')[0].trim().toLowerCase();
  return (
    normalized.startsWith('audio/') ||
    normalized === 'video/mp4' ||
    normalized === 'video/webm' ||
    normalized === 'application/octet-stream' ||
    normalized === 'binary/octet-stream'
  );
}

async function fetchValidatedAudioStream(
  initialUrl: URL,
  rangeHeader: string | null
): Promise<Response> {
  let currentUrl = initialUrl;

  for (let hop = 0; hop <= MAX_REDIRECTS; hop++) {
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), UPSTREAM_TIMEOUT_MS);

    const headers: Record<string, string> = {
      'User-Agent':
        'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36',
      Accept: '*/*',
    };

    if (rangeHeader) {
      headers.Range = rangeHeader;
    }

    let upstream: Response;
    try {
      upstream = await fetch(currentUrl.toString(), {
        method: 'GET',
        headers,
        redirect: 'manual',
        signal: controller.signal,
      });
    } finally {
      clearTimeout(timer);
    }

    if (
      upstream.status === 301 ||
      upstream.status === 302 ||
      upstream.status === 303 ||
      upstream.status === 307 ||
      upstream.status === 308
    ) {
      const location = upstream.headers.get('location');
      if (!location || hop === MAX_REDIRECTS) {
        throw new Error('Blocked unsafe or excessive upstream redirect.');
      }
      let resolvedNext: string;
      try {
        resolvedNext = new URL(location, currentUrl).toString();
      } catch {
        throw new Error('Invalid redirect target.');
      }
      const safeNext = isSafeMediaProxyUrl(resolvedNext);
      if (!safeNext) {
        throw new Error('Redirect target host is not permitted.');
      }
      currentUrl = safeNext;
      continue;
    }

    return upstream;
  }

  throw new Error('Upstream audio request exceeded redirect limit.');
}

async function handleProxyRequest(request: NextRequest, method: 'GET' | 'HEAD') {
  const rawUrl = request.nextUrl.searchParams.get('url') || '';
  const safeUrl = isSafeMediaProxyUrl(rawUrl);

  if (!safeUrl) {
    return NextResponse.json(
      { error: 'Invalid or disallowed audio proxy URL.' },
      { status: 400 }
    );
  }

  const incomingRange = request.headers.get('range');
  const validatedRange =
    incomingRange && ALLOWED_RANGE_PATTERN.test(incomingRange.trim())
      ? incomingRange.trim()
      : null;

  try {
    const effectiveRange =
      method === 'HEAD' && !validatedRange ? 'bytes=0-1' : validatedRange;
    const upstream = await fetchValidatedAudioStream(safeUrl, effectiveRange);

    if (!upstream.ok && upstream.status !== 206) {
      return NextResponse.json(
        { error: `Upstream audio server returned HTTP ${upstream.status}.` },
        { status: upstream.status === 404 ? 404 : 502 }
      );
    }

    const upstreamContentType = upstream.headers.get('content-type');
    if (!isAllowedMediaContentType(upstreamContentType)) {
      try {
        await upstream.body?.cancel();
      } catch {
        // ignore
      }
      return NextResponse.json(
        { error: 'Upstream resource is not a supported audio stream.' },
        { status: 415 }
      );
    }

    const responseHeaders = new Headers();
    responseHeaders.set('Content-Type', upstreamContentType || 'audio/mp4');
    responseHeaders.set('Accept-Ranges', 'bytes');
    responseHeaders.set('X-Content-Type-Options', 'nosniff');
    responseHeaders.set('Cache-Control', 'private, max-age=1800');
    responseHeaders.set('Access-Control-Allow-Origin', request.nextUrl.origin);
    responseHeaders.set('Access-Control-Allow-Methods', 'GET, HEAD, OPTIONS');
    responseHeaders.set('Access-Control-Allow-Headers', 'Range');
    responseHeaders.set(
      'Access-Control-Expose-Headers',
      'Content-Length, Content-Range, Accept-Ranges, Content-Type'
    );

    const contentLength = upstream.headers.get('content-length');
    const contentRange = upstream.headers.get('content-range');
    if (contentLength) responseHeaders.set('Content-Length', contentLength);
    if (contentRange) responseHeaders.set('Content-Range', contentRange);

    if (method === 'HEAD') {
      try {
        await upstream.body?.cancel();
      } catch {
        // ignore
      }
      return new NextResponse(null, {
        status: upstream.status === 206 ? 200 : upstream.status,
        headers: responseHeaders,
      });
    }

    return new NextResponse(upstream.body, {
      status: upstream.status === 206 ? 206 : 200,
      headers: responseHeaders,
    });
  } catch (err) {
    const message = err instanceof Error ? err.message : 'Failed to proxy audio stream.';
    return NextResponse.json({ error: message }, { status: 502 });
  }
}

export async function GET(request: NextRequest) {
  return handleProxyRequest(request, 'GET');
}

export async function HEAD(request: NextRequest) {
  return handleProxyRequest(request, 'HEAD');
}

export async function OPTIONS(request: NextRequest) {
  return new NextResponse(null, {
    status: 204,
    headers: {
      'Access-Control-Allow-Origin': request.nextUrl.origin,
      'Access-Control-Allow-Methods': 'GET, HEAD, OPTIONS',
      'Access-Control-Allow-Headers': 'Range',
      'Access-Control-Max-Age': '86400',
    },
  });
}
