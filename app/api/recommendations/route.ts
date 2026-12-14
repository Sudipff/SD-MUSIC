import { NextRequest, NextResponse } from 'next/server';
import {
  getMusicRecommendations,
  isValidVideoId,
  sanitizeQueryParam,
} from '@/lib/musicApiServer';
import type { MusicSearchSource } from '@/lib/musicTypes';

export const runtime = 'nodejs';
export const dynamic = 'force-dynamic';

export async function GET(request: NextRequest) {
  const { searchParams } = new URL(request.url);
  const rawSource = sanitizeQueryParam(searchParams.get('source'), 20).toLowerCase();
  const source: MusicSearchSource = rawSource === 'youtube' ? 'youtube' : 'ytmusic';

  const rawPage = searchParams.get('page');
  let page = 0;
  if (rawPage !== null && rawPage.trim() !== '') {
    if (!/^\d{1,3}$/.test(rawPage.trim())) {
      return NextResponse.json(
        { error: 'Query parameter "page" must be a non-negative integer.' },
        { status: 400 }
      );
    }
    page = Math.min(40, Number.parseInt(rawPage.trim(), 10));
  }

  const rawSeed = sanitizeQueryParam(searchParams.get('seed'), 32);
  const seedVideoId = rawSeed && isValidVideoId(rawSeed) ? rawSeed : undefined;
  const seedQuery = sanitizeQueryParam(searchParams.get('seedQuery'), 80) || undefined;
  const mood = sanitizeQueryParam(searchParams.get('mood'), 40) || undefined;
  const rawLanguages = sanitizeQueryParam(searchParams.get('languages'), 160);
  const languages = rawLanguages
    ? rawLanguages
        .split(',')
        .map((l) => l.trim().toLowerCase())
        .filter(Boolean)
        .slice(0, 8)
    : undefined;

  try {
    const data = await getMusicRecommendations({
      source,
      page,
      seedVideoId,
      seedQuery,
      mood,
      languages,
    });
    return NextResponse.json(data, {
      status: 200,
      headers: {
        'Cache-Control': 'public, max-age=120, stale-while-revalidate=300',
      },
    });
  } catch (error) {
    return NextResponse.json(
      {
        error:
          error instanceof Error ? error.message : 'Unable to fetch music recommendations.',
      },
      { status: 502 }
    );
  }
}
