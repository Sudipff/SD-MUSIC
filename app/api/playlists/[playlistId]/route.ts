import { NextRequest, NextResponse } from 'next/server';
import { getPlaylistDetails, isValidPlaylistId } from '@/lib/musicApiServer';

export const runtime = 'nodejs';
export const dynamic = 'force-dynamic';

export async function GET(
  _request: NextRequest,
  context: { params: Promise<{ playlistId: string }> }
) {
  const { playlistId } = await context.params;
  const cleanId = (playlistId || '').trim();

  if (!isValidPlaylistId(cleanId)) {
    return NextResponse.json({ error: 'Invalid playlistId parameter.' }, { status: 400 });
  }

  try {
    const playlist = await getPlaylistDetails(cleanId);
    return NextResponse.json(playlist, { status: 200 });
  } catch (err) {
    const message = err instanceof Error ? err.message : 'Failed to fetch playlist details.';
    return NextResponse.json({ error: message }, { status: 502 });
  }
}
