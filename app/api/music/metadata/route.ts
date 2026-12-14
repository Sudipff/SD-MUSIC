import { NextRequest, NextResponse } from 'next/server';
import {
  getTrackAndArtistMetadata,
  isValidVideoId,
  sanitizeQueryParam,
} from '@/lib/musicApiServer';

export const runtime = 'nodejs';
export const dynamic = 'force-dynamic';

export async function GET(request: NextRequest) {
  const { searchParams } = new URL(request.url);
  const videoId = (searchParams.get('videoId') || '').trim();

  if (!isValidVideoId(videoId)) {
    return NextResponse.json(
      { error: 'Invalid or missing videoId parameter.' },
      { status: 400 }
    );
  }

  const titleHint = sanitizeQueryParam(searchParams.get('title') || '', 120);
  const artistHint = sanitizeQueryParam(searchParams.get('artist') || '', 100);

  try {
    const metadata = await getTrackAndArtistMetadata(videoId, titleHint, artistHint);
    return NextResponse.json(metadata, {
      status: 200,
      headers: {
        'Cache-Control': 'public, s-maxage=300, stale-while-revalidate=600',
      },
    });
  } catch (err) {
    const message =
      err instanceof Error ? err.message : 'Failed to load track and artist metadata.';
    return NextResponse.json({ error: message }, { status: 502 });
  }
}
