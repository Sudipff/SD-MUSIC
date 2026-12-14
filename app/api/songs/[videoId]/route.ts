import { NextRequest, NextResponse } from 'next/server';
import { getSongDetails, isValidVideoId } from '@/lib/musicApiServer';

export const runtime = 'nodejs';
export const dynamic = 'force-dynamic';

export async function GET(
  _request: NextRequest,
  context: { params: Promise<{ videoId: string }> }
) {
  const { videoId } = await context.params;
  const cleanId = (videoId || '').trim();

  if (!isValidVideoId(cleanId)) {
    return NextResponse.json({ error: 'Invalid videoId parameter.' }, { status: 400 });
  }

  try {
    const details = await getSongDetails(cleanId);
    return NextResponse.json(details, { status: 200 });
  } catch (err) {
    const message = err instanceof Error ? err.message : 'Failed to fetch song details.';
    return NextResponse.json({ error: message }, { status: 502 });
  }
}
