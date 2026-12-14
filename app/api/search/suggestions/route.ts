import { NextRequest, NextResponse } from 'next/server';
import { getSearchSuggestions, sanitizeQueryParam } from '@/lib/musicApiServer';

export const runtime = 'nodejs';
export const dynamic = 'force-dynamic';

export async function GET(request: NextRequest) {
  const q = sanitizeQueryParam(request.nextUrl.searchParams.get('q'), 160);

  if (!q) {
    return NextResponse.json({ query: '', suggestions: [] }, { status: 200 });
  }

  try {
    const suggestions = await getSearchSuggestions(q);
    return NextResponse.json(
      { query: q, suggestions },
      {
        status: 200,
        headers: {
          'Cache-Control': 'public, max-age=180, stale-while-revalidate=600',
        },
      }
    );
  } catch (err) {
    const message = err instanceof Error ? err.message : 'Failed to fetch suggestions.';
    return NextResponse.json({ error: message }, { status: 502 });
  }
}
