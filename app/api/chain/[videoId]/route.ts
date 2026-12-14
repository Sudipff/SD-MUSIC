import { NextRequest, NextResponse } from 'next/server';
import { getSongArtistAlbumChain, isValidVideoId } from '@/lib/musicApiServer';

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
    const chain = await getSongArtistAlbumChain(cleanId);
    return NextResponse.json(chain, { status: 200 });
  } catch (err) {
    const message = err instanceof Error ? err.message : 'Failed to fetch song artist album chain.';
    return NextResponse.json({ error: message }, { status: 502 });
  }
}
