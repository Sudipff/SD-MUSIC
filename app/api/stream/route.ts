import { NextRequest, NextResponse } from 'next/server';
import {
  getAudioStreamsForVideo,
  isValidVideoId,
  sanitizeQueryParam,
} from '@/lib/musicApiServer';

export const runtime = 'nodejs';
export const dynamic = 'force-dynamic';

export async function GET(request: NextRequest) {
  const rawId = sanitizeQueryParam(request.nextUrl.searchParams.get('id'), 32);
  const title = sanitizeQueryParam(request.nextUrl.searchParams.get('title'), 200);
  const artist = sanitizeQueryParam(request.nextUrl.searchParams.get('artist'), 200);

  if (!isValidVideoId(rawId)) {
    return NextResponse.json({ error: 'Invalid or missing id parameter.' }, { status: 400 });
  }

  try {
    const streamData = await getAudioStreamsForVideo(rawId, title, artist);
    return NextResponse.json(streamData, { status: 200 });
  } catch (err) {
    const message = err instanceof Error ? err.message : 'Failed to resolve audio stream.';
    return NextResponse.json({ error: message }, { status: 502 });
  }
}
