import { NextRequest, NextResponse } from 'next/server';
import {
  getMusicDiscoveryFeed,
  isValidVideoId,
  sanitizeQueryParam,
} from '@/lib/musicApiServer';
import type { MusicSearchSource } from '@/lib/musicTypes';

export const runtime = 'nodejs';
export const dynamic = 'force-dynamic';

export async function GET(request: NextRequest) {
  const { searchParams } = new URL(request.url);
  const rawSource = (searchParams.get('source') || 'ytmusic').trim().toLowerCase();
  const source: MusicSearchSource = rawSource === 'youtube' ? 'youtube' : 'ytmusic';

  const rawPage = Number.parseInt(searchParams.get('page') || '0', 10);
  const page = Number.isFinite(rawPage) ? Math.max(0, Math.min(40, rawPage)) : 0;

  const rawSeed = (searchParams.get('seed') || '').trim();
  const seedVideoId = isValidVideoId(rawSeed) ? rawSeed : undefined;
  const seedQuery = sanitizeQueryParam(searchParams.get('seedQuery') || '', 80) || undefined;
  const mood = sanitizeQueryParam(searchParams.get('mood') || 'all', 40) || 'all';
  const bypassCache = searchParams.get('refresh') === '1';

  const rawLanguages = (searchParams.get('languages') || '').trim();
  const languages = rawLanguages
    ? rawLanguages
        .split(',')
        .map((l) => l.trim().toLowerCase())
        .filter(Boolean)
        .slice(0, 8)
    : undefined;

  try {
    const data = await getMusicDiscoveryFeed({
      source,
      page,
      seedVideoId,
      seedQuery,
      mood,
      languages,
      bypassCache,
    });
    return NextResponse.json(data, {
      status: 200,
      headers: {
        'Cache-Control': bypassCache
          ? 'no-store'
          : 'public, s-maxage=120, stale-while-revalidate=300',
      },
    });
  } catch (err) {
    const message = err instanceof Error ? err.message : 'Failed to load music discovery feed.';
    return NextResponse.json({ error: message }, { status: 502 });
  }
}
