import { NextResponse } from 'next/server';
import { formatVersionTag } from '@/lib/appVersion';
import { getServerVersionConfig } from '@/lib/serverVersionConfig';

export const dynamic = 'force-dynamic';
export const revalidate = 0;

export async function GET() {
  const config = await getServerVersionConfig();

  return NextResponse.json(
    {
      cachePrefix: config.cachePrefix,
      version: config.serverBuildVersion,
      currentVersion: formatVersionTag(config.previousVersion),
      releaseVersion: config.latestVersionTag,
      latestVersion: config.latestVersion,
      latestVersionTag: config.latestVersionTag,
      minimumSupportedVersion: config.minimumSupportedVersion,
      releaseTitle: config.releaseTitle,
      changelogSummary: config.changelogSummary,
      releaseNotes: config.releaseNotes,
      changelog: config.changelog,
      forceUpdate: config.forceUpdate,
      publishedAt: config.publishedAt,
      source: config.source,
      timestamp: config.timestamp,
    },
    {
      headers: {
        'Cache-Control': 'no-store, no-cache, must-revalidate, proxy-revalidate',
        Pragma: 'no-cache',
        Expires: '0',
        'X-Content-Type-Options': 'nosniff',
      },
    }
  );
}
