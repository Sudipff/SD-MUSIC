import { NextRequest, NextResponse } from 'next/server';
import { getAlbumDetails, isValidBrowseId } from '@/lib/musicApiServer';

export const runtime = 'nodejs';
export const dynamic = 'force-dynamic';

export async function GET(
  _request: NextRequest,
  context: { params: Promise<{ browseId: string }> }
) {
  const { browseId } = await context.params;
  const cleanId = (browseId || '').trim();

  if (!isValidBrowseId(cleanId)) {
    return NextResponse.json({ error: 'Invalid album browseId parameter.' }, { status: 400 });
  }

  try {
    const album = await getAlbumDetails(cleanId);
    return NextResponse.json(album, { status: 200 });
  } catch (err) {
    const message = err instanceof Error ? err.message : 'Failed to fetch album details.';
    return NextResponse.json({ error: message }, { status: 502 });
  }
}
