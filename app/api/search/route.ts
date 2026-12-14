import { NextRequest, NextResponse } from 'next/server';
import { sanitizeQueryParam, searchYouTubeMusic } from '@/lib/musicApiServer';

export const runtime = 'nodejs';
export const dynamic = 'force-dynamic';

export async function GET(request: NextRequest) {
  const q = sanitizeQueryParam(request.nextUrl.searchParams.get('q'), 200);
  const filter = sanitizeQueryParam(request.nextUrl.searchParams.get('filter'), 40);

  if (!q) {
    return NextResponse.json(
      { query: '', filter: filter || 'all', source: 'ytmusic', results: [] },
      { status: 200 }
    );
  }

  try {
    const data = await searchYouTubeMusic(q, filter);
    return NextResponse.json(data, {
      status: 200,
      headers: {
        'Cache-Control': 'public, max-age=120, stale-while-revalidate=300',
      },
    });
  } catch (err) {
    const message = err instanceof Error ? err.message : 'Failed to search YouTube Music.';
    return NextResponse.json({ error: message }, { status: 502 });
  }
}
