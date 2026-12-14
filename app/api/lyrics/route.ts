import { NextRequest, NextResponse } from 'next/server';
import {
  getSyncedLyrics,
  isValidVideoId,
  sanitizeQueryParam,
} from '@/lib/musicApiServer';

export const runtime = 'nodejs';
export const dynamic = 'force-dynamic';

export async function GET(request: NextRequest) {
  const title = sanitizeQueryParam(request.nextUrl.searchParams.get('title'), 200);
  const artist = sanitizeQueryParam(request.nextUrl.searchParams.get('artist'), 200);
  const rawVideoId = sanitizeQueryParam(request.nextUrl.searchParams.get('videoId'), 32);
  const videoId = isValidVideoId(rawVideoId) ? rawVideoId : '';

  if (!title && !videoId) {
    return NextResponse.json(
      { error: 'Provide a title or valid videoId parameter.' },
      { status: 400 }
    );
  }

  try {
    const lyrics = await getSyncedLyrics(title, artist, videoId);
    return NextResponse.json(lyrics, { status: 200 });
  } catch (err) {
    const message = err instanceof Error ? err.message : 'Failed to load lyrics.';
    return NextResponse.json({ error: message }, { status: 502 });
  }
}
