import fs from 'fs';
import path from 'path';
import {
  APP_DISPLAY_NAME,
  CACHE_PREFIX,
  CLIENT_APP_VERSION,
  DEFAULT_CHANGELOG,
  DEFAULT_PREVIOUS_VERSION,
  DEFAULT_RELEASE_NOTES,
  formatVersionTag,
  normalizeVersion,
  parseSemver,
  sanitizeChangelogEntries,
  sanitizeReleaseNotes,
  type ChangelogEntry,
  type ServerAppVersionConfig,
} from '@/lib/appVersion';
import {
  createServerAdminSupabaseClient,
  createUserScopedSupabaseClient,
} from '@/lib/supabaseServer';

if (typeof window !== 'undefined') {
  throw new Error('lib/serverVersionConfig must never be imported in client-side code.');
}

const TRACKED_VERSION_FILES = [
  'public/sw.js',
  'app/layout.tsx',
  'app/page.tsx',
  'app/globals.css',
  'components/MusicPlayerView.tsx',
  'components/MusicSettingsView.tsx',
  'lib/appVersion.ts',
];

export function getServerDeploymentBuildVersion(): string {
  const gitCommitSha = (
    process.env.VERCEL_GIT_COMMIT_SHA ||
    process.env.GITHUB_SHA ||
    process.env.COMMIT_REF ||
    ''
  ).trim();
  if (gitCommitSha) {
    return `git-${gitCommitSha.slice(0, 12)}`;
  }

  const deployId = (
    process.env.VERCEL_DEPLOYMENT_ID ||
    process.env.NEXT_DEPLOYMENT_ID ||
    process.env.BUILD_ID ||
    ''
  ).trim();
  if (deployId) {
    return `deploy-${deployId.slice(0, 16)}`;
  }

  let buildIdToken = '';
  for (const dir of ['.next', 'build']) {
    try {
      const buildIdPath = path.join(process.cwd(), dir, 'BUILD_ID');
      if (fs.existsSync(buildIdPath)) {
        const id = fs.readFileSync(buildIdPath, 'utf8').trim();
        if (id) {
          buildIdToken = id.slice(0, 16);
          break;
        }
      }
    } catch {
      // Ignore filesystem read errors in edge/restricted runtimes
    }
  }

  if (buildIdToken) {
    return `v12-${buildIdToken}`;
  }

  let latestMtimeSec = 0;
  for (const relPath of TRACKED_VERSION_FILES) {
    try {
      const fullPath = path.join(process.cwd(), relPath);
      if (fs.existsSync(fullPath)) {
        const stat = fs.statSync(fullPath);
        const sec = Math.floor(stat.mtimeMs / 1000);
        if (sec > latestMtimeSec) {
          latestMtimeSec = sec;
        }
      }
    } catch {
      // Ignore stat errors
    }
  }

  const baseId = process.env.NODE_ENV || 'prod';
  const mtimeTag = latestMtimeSec > 0 ? `-${latestMtimeSec.toString(36)}` : '';
  return `v12-${baseId}${mtimeTag}`;
}

interface SupabaseVersionRow {
  id?: string;
  app_name?: string | null;
  latest_version?: string | null;
  previous_version?: string | null;
  minimum_supported_version?: string | null;
  release_title?: string | null;
  changelog_summary?: string | null;
  release_notes?: unknown;
  changelog?: unknown;
  force_update?: boolean | null;
  published_at?: string | null;
  updated_at?: string | null;
}

function parseJsonArrayEnv(raw: string | undefined): unknown[] | null {
  if (!raw || !raw.trim()) return null;
  try {
    const parsed = JSON.parse(raw);
    return Array.isArray(parsed) ? parsed : null;
  } catch {
    return null;
  }
}

async function readSupabaseVersionConfig(): Promise<SupabaseVersionRow | null> {
  try {
    const supabase = createServerAdminSupabaseClient() || createUserScopedSupabaseClient();
    if (!supabase) return null;

    const { data, error } = await supabase
      .from('app_version_config')
      .select(
        'id, app_name, latest_version, previous_version, minimum_supported_version, release_title, changelog_summary, release_notes, changelog, force_update, published_at, updated_at'
      )
      .eq('is_active', true)
      .order('published_at', { ascending: false })
      .limit(5);

    if (error || !Array.isArray(data) || data.length === 0) {
      return null;
    }

    const prodRow = data.find((row) => row.id === 'production') || data[0];
    return prodRow as SupabaseVersionRow;
  } catch {
    return null;
  }
}

function readPackageJsonVersion(): string {
  try {
    const pkgPath = path.join(process.cwd(), 'package.json');
    if (fs.existsSync(pkgPath)) {
      const parsed = JSON.parse(fs.readFileSync(pkgPath, 'utf8')) as { version?: unknown };
      if (typeof parsed?.version === 'string' && parseSemver(parsed.version)) {
        return normalizeVersion(parsed.version);
      }
    }
  } catch {
    // Ignore filesystem read errors in restricted runtimes
  }
  return CLIENT_APP_VERSION;
}

export async function getServerVersionConfig(): Promise<ServerAppVersionConfig> {
  const serverBuildVersion = getServerDeploymentBuildVersion();
  const timestamp = Date.now();
  const dynamicPackageVersion = readPackageJsonVersion();

  const defaultNotes = [...DEFAULT_RELEASE_NOTES];
  const defaultChangelog: ChangelogEntry[] = DEFAULT_CHANGELOG.map((entry) => ({ ...entry }));

  // 1. Check Supabase dynamic config first (if configured & row exists)
  const dbRow = await readSupabaseVersionConfig();
  if (dbRow && typeof dbRow.latest_version === 'string' && parseSemver(dbRow.latest_version)) {
    const latestVersion = normalizeVersion(dbRow.latest_version);
    const previousVersion =
      dbRow.previous_version && parseSemver(dbRow.previous_version)
        ? normalizeVersion(dbRow.previous_version)
        : DEFAULT_PREVIOUS_VERSION;
    const minSupported =
      dbRow.minimum_supported_version && parseSemver(dbRow.minimum_supported_version)
        ? normalizeVersion(dbRow.minimum_supported_version)
        : null;

    const parsedChangelog = sanitizeChangelogEntries(dbRow.changelog);
    const parsedNotes = sanitizeReleaseNotes(dbRow.release_notes);

    const releaseNotes =
      parsedNotes.length > 0
        ? parsedNotes
        : parsedChangelog.length > 0
        ? parsedChangelog.map((c) => (c.title ? `${c.title}: ${c.description}` : c.description))
        : defaultNotes;

    const changelog =
      parsedChangelog.length > 0
        ? parsedChangelog
        : releaseNotes.map((line) => ({ description: line }));

    return {
      appName: (dbRow.app_name || APP_DISPLAY_NAME).trim() || APP_DISPLAY_NAME,
      latestVersion,
      latestVersionTag: formatVersionTag(latestVersion),
      previousVersion,
      minimumSupportedVersion: minSupported,
      releaseTitle:
        (dbRow.release_title || '').trim() || `${APP_DISPLAY_NAME} ${formatVersionTag(latestVersion)}`,
      changelogSummary:
        typeof dbRow.changelog_summary === 'string' && dbRow.changelog_summary.trim()
          ? dbRow.changelog_summary.trim()
          : null,
      releaseNotes,
      changelog,
      forceUpdate: Boolean(dbRow.force_update),
      publishedAt: dbRow.updated_at || dbRow.published_at || null,
      serverBuildVersion,
      cachePrefix: CACHE_PREFIX,
      source: 'supabase',
      timestamp,
    };
  }

  // 2. Check server environment overrides next
  const envLatest = process.env.APP_LATEST_VERSION;
  if (envLatest && parseSemver(envLatest)) {
    const latestVersion = normalizeVersion(envLatest);
    const envNotesRaw = parseJsonArrayEnv(process.env.APP_RELEASE_NOTES_JSON);
    const envChangelogRaw = parseJsonArrayEnv(process.env.APP_CHANGELOG_JSON);

    const parsedChangelog = sanitizeChangelogEntries(envChangelogRaw);
    const parsedNotes = sanitizeReleaseNotes(envNotesRaw);

    const releaseNotes =
      parsedNotes.length > 0
        ? parsedNotes
        : parsedChangelog.length > 0
        ? parsedChangelog.map((c) => (c.title ? `${c.title}: ${c.description}` : c.description))
        : defaultNotes;

    const changelog =
      parsedChangelog.length > 0
        ? parsedChangelog
        : releaseNotes.map((line) => ({ description: line }));

    const minSupported =
      process.env.APP_MIN_SUPPORTED_VERSION && parseSemver(process.env.APP_MIN_SUPPORTED_VERSION)
        ? normalizeVersion(process.env.APP_MIN_SUPPORTED_VERSION)
        : null;

    return {
      appName: APP_DISPLAY_NAME,
      latestVersion,
      latestVersionTag: formatVersionTag(latestVersion),
      previousVersion: dynamicPackageVersion,
      minimumSupportedVersion: minSupported,
      releaseTitle:
        (process.env.APP_RELEASE_TITLE || '').trim() ||
        `${APP_DISPLAY_NAME} ${formatVersionTag(latestVersion)}`,
      changelogSummary:
        (process.env.APP_CHANGELOG_SUMMARY || '').trim() || null,
      releaseNotes,
      changelog,
      forceUpdate: process.env.APP_FORCE_UPDATE === 'true',
      publishedAt: null,
      serverBuildVersion,
      cachePrefix: CACHE_PREFIX,
      source: 'env',
      timestamp,
    };
  }

  // 3. Built-in default dynamically reading package.json version (no hardcoded drift)
  return {
    appName: APP_DISPLAY_NAME,
    latestVersion: dynamicPackageVersion,
    latestVersionTag: formatVersionTag(dynamicPackageVersion),
    previousVersion: DEFAULT_PREVIOUS_VERSION,
    minimumSupportedVersion: DEFAULT_PREVIOUS_VERSION,
    releaseTitle: `${APP_DISPLAY_NAME} ${formatVersionTag(dynamicPackageVersion)}`,
    changelogSummary:
      'Streamlined SD MUSIC experience with faster audio caching, synced lyrics, and secure account sign-in.',
    releaseNotes: defaultNotes,
    changelog: defaultChangelog,
    forceUpdate: false,
    publishedAt: null,
    serverBuildVersion,
    cachePrefix: CACHE_PREFIX,
    source: 'default',
    timestamp,
  };
}
