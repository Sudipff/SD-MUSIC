export const APP_DISPLAY_NAME = 'Calculator Max';
export const CACHE_PREFIX = 'calculator-max-pwa-v12';

export interface ChangelogEntry {
  category?: string;
  title?: string;
  description: string;
}

export interface ServerAppVersionConfig {
  appName: string;
  latestVersion: string;
  latestVersionTag: string;
  previousVersion: string;
  minimumSupportedVersion: string | null;
  releaseTitle: string;
  changelogSummary: string | null;
  releaseNotes: string[];
  changelog: ChangelogEntry[];
  forceUpdate: boolean;
  publishedAt: string | null;
  serverBuildVersion: string;
  cachePrefix: string;
  source: 'supabase' | 'env' | 'default';
  timestamp: number;
}

export interface StrictVersionCheckResult {
  hasUpdate: boolean;
  isGenuineMismatch: boolean;
  isMandatory: boolean;
  reason:
    | 'up_to_date'
    | 'newer_release'
    | 'new_deployment'
    | 'below_minimum'
    | 'waiting_worker'
    | 'invalid_server_version';
  clientVersion: string;
  clientVersionTag: string;
  latestVersion: string;
  latestVersionTag: string;
  releaseTitle: string;
  changelogSummary: string | null;
  releaseNotes: string[];
  changelog: ChangelogEntry[];
  publishedAt: string | null;
  serverBuildVersion: string;
  versionKey: string;
}

export const DEFAULT_PREVIOUS_VERSION = '2.4.0';

export const DEFAULT_RELEASE_NOTES: string[] = [
  'Configured Stale-While-Revalidate caching for instant offline-ready navigation and background API updates.',
  'Immediate interactive Home launch with background preloading for History, Bill, Notes, Tasks, and Settings.',
  'Clickable inline links and phone numbers across Notes, Tasks, and Invoices with deep-link support.',
  'Refined Note view overflow menu and focused floating action buttons inside Notes and Tasks.',
];

export const DEFAULT_CHANGELOG: ChangelogEntry[] = [
  {
    category: 'Performance',
    title: 'Instant Launch & SWR Caching',
    description:
      'Immediate Home interactivity with background preloading and Stale-While-Revalidate route caching.',
  },
  {
    category: 'Productivity',
    title: 'Inline Links & Smart Deep Links',
    description: 'Tap URLs and phone numbers directly inside Notes, Tasks, and Invoices.',
  },
  {
    category: 'Polish',
    title: 'Focused Actions & Compact Menus',
    description:
      'Streamlined Notes/Tasks floating action buttons and unified three-dot overflow menus.',
  },
];

export function normalizeVersion(raw: string | null | undefined): string {
  if (typeof raw !== 'string') return '';
  return raw.trim().replace(/^v/i, '').trim();
}

export function formatVersionTag(raw: string | null | undefined): string {
  const normalized = normalizeVersion(raw);
  if (!normalized) return 'v0.0.0';
  return `v${normalized}`;
}

export const CLIENT_APP_VERSION: string = normalizeVersion(
  process.env.NEXT_PUBLIC_APP_VERSION || '2.5.0'
);

export const CLIENT_APP_VERSION_TAG: string = formatVersionTag(CLIENT_APP_VERSION);

export const CLIENT_BUILD_ID: string = (
  process.env.NEXT_PUBLIC_APP_BUILD_ID ||
  (process.env.NEXT_PUBLIC_VERCEL_GIT_COMMIT_SHA
    ? `git-${process.env.NEXT_PUBLIC_VERCEL_GIT_COMMIT_SHA.trim().slice(0, 12)}`
    : '')
).trim();

export interface ParsedSemver {
  major: number;
  minor: number;
  patch: number;
  prerelease: string[];
}

export function parseSemver(raw: string | null | undefined): ParsedSemver | null {
  const cleaned = normalizeVersion(raw);
  if (!cleaned) return null;

  const [withoutBuild] = cleaned.split('+');
  const dashIdx = withoutBuild.indexOf('-');
  const corePart = dashIdx >= 0 ? withoutBuild.slice(0, dashIdx) : withoutBuild;
  const prePart = dashIdx >= 0 ? withoutBuild.slice(dashIdx + 1) : '';

  const segments = corePart.split('.');
  if (segments.length < 2 || segments.length > 3) return null;

  const nums = segments.map((seg) => {
    if (!/^\d+$/.test(seg)) return Number.NaN;
    return Number.parseInt(seg, 10);
  });

  if (nums.some((n) => !Number.isFinite(n) || n < 0)) return null;

  return {
    major: nums[0],
    minor: nums[1],
    patch: nums.length === 3 ? nums[2] : 0,
    prerelease: prePart ? prePart.split('.').filter(Boolean) : [],
  };
}

/**
 * Strict SemVer comparison:
 * Returns 1 if a > b, -1 if a < b, 0 if equal, or null if either version is invalid.
 */
export function compareSemver(aRaw: string | null | undefined, bRaw: string | null | undefined): -1 | 0 | 1 | null {
  const a = parseSemver(aRaw);
  const b = parseSemver(bRaw);
  if (!a || !b) return null;

  if (a.major !== b.major) return a.major > b.major ? 1 : -1;
  if (a.minor !== b.minor) return a.minor > b.minor ? 1 : -1;
  if (a.patch !== b.patch) return a.patch > b.patch ? 1 : -1;

  // Stable version (no prerelease) is greater than prerelease version
  if (a.prerelease.length === 0 && b.prerelease.length === 0) return 0;
  if (a.prerelease.length === 0) return 1;
  if (b.prerelease.length === 0) return -1;

  const len = Math.max(a.prerelease.length, b.prerelease.length);
  for (let i = 0; i < len; i += 1) {
    const segA = a.prerelease[i];
    const segB = b.prerelease[i];
    if (segA === undefined) return -1;
    if (segB === undefined) return 1;
    const isNumA = /^\d+$/.test(segA);
    const isNumB = /^\d+$/.test(segB);
    if (isNumA && isNumB) {
      const nA = Number.parseInt(segA, 10);
      const nB = Number.parseInt(segB, 10);
      if (nA !== nB) return nA > nB ? 1 : -1;
    } else if (isNumA !== isNumB) {
      return isNumA ? -1 : 1;
    } else if (segA !== segB) {
      return segA > segB ? 1 : -1;
    }
  }

  return 0;
}

export function sanitizeReleaseNotes(input: unknown): string[] {
  if (!Array.isArray(input)) return [];
  return input
    .map((entry) => {
      if (typeof entry === 'string') return entry.trim();
      if (entry && typeof entry === 'object') {
        const obj = entry as Record<string, unknown>;
        const title = typeof obj.title === 'string' ? obj.title.trim() : '';
        const desc = typeof obj.description === 'string' ? obj.description.trim() : '';
        if (title && desc) return `${title}: ${desc}`;
        return title || desc;
      }
      return '';
    })
    .filter((line) => line.length > 0)
    .slice(0, 20);
}

export function sanitizeChangelogEntries(input: unknown): ChangelogEntry[] {
  if (!Array.isArray(input)) return [];
  const entries: ChangelogEntry[] = [];
  for (const item of input) {
    if (typeof item === 'string') {
      const trimmed = item.trim();
      if (trimmed) {
        entries.push({ description: trimmed });
      }
      continue;
    }
    if (item && typeof item === 'object') {
      const obj = item as Record<string, unknown>;
      const description =
        typeof obj.description === 'string'
          ? obj.description.trim()
          : typeof obj.note === 'string'
          ? obj.note.trim()
          : '';
      const title = typeof obj.title === 'string' ? obj.title.trim() : undefined;
      const category = typeof obj.category === 'string' ? obj.category.trim() : undefined;
      if (description || title) {
        entries.push({
          ...(category ? { category } : {}),
          ...(title ? { title } : {}),
          description: description || title || '',
        });
      }
    }
    if (entries.length >= 20) break;
  }
  return entries;
}

export function formatShortBuildTag(rawBuild: string | null | undefined): string | null {
  if (!rawBuild || typeof rawBuild !== 'string') return null;
  const trimmed = rawBuild.trim();
  if (!trimmed) return null;
  if (trimmed.startsWith('git-')) {
    const sha = trimmed.slice(4).trim();
    return sha ? sha.slice(0, 7) : null;
  }
  if (trimmed.startsWith('deploy-')) {
    const token = trimmed.slice(7).trim();
    return token ? token.slice(0, 7) : null;
  }
  const parts = trimmed.split('-').filter(Boolean);
  const last = parts[parts.length - 1];
  if (!last || last === 'prod' || last === 'development' || last === 'production') {
    return null;
  }
  return last.slice(0, 8);
}

export function formatDynamicUpdateVersionLabel(result: StrictVersionCheckResult): string {
  const currentTag = result.clientVersionTag || formatVersionTag(result.clientVersion);
  const latestTag = result.latestVersionTag || formatVersionTag(result.latestVersion);
  if (currentTag && latestTag && currentTag !== latestTag) {
    return `${currentTag} → ${latestTag}`;
  }
  if (result.reason === 'new_deployment' || result.reason === 'waiting_worker') {
    const shortBuild = formatShortBuildTag(result.serverBuildVersion);
    if (shortBuild) {
      return `${latestTag} (${shortBuild})`;
    }
  }
  return latestTag;
}

export function evaluateStrictVersionCheck(params: {
  clientVersion?: string;
  installedReleaseVersion?: string | null;
  serverConfig: ServerAppVersionConfig;
  hasWaitingSwWorker?: boolean;
  confirmedTargetKey?: string | null;
  installedBuildVersion?: string | null;
  clientBuildId?: string | null;
}): StrictVersionCheckResult {
  const baseClientVersion = normalizeVersion(params.clientVersion || CLIENT_APP_VERSION);
  const storedReleaseVersion = normalizeVersion(params.installedReleaseVersion);
  const storedVsBase = storedReleaseVersion
    ? compareSemver(storedReleaseVersion, baseClientVersion)
    : null;
  const clientVersion =
    storedVsBase !== null && storedVsBase > 0 ? storedReleaseVersion : baseClientVersion;
  const clientVersionTag = formatVersionTag(clientVersion);
  const {
    serverConfig,
    hasWaitingSwWorker = false,
    confirmedTargetKey = null,
    installedBuildVersion = null,
    clientBuildId = CLIENT_BUILD_ID || null,
  } = params;

  const latestVersion = normalizeVersion(serverConfig.latestVersion);
  const latestVersionTag = formatVersionTag(latestVersion || clientVersion);

  const notes =
    serverConfig.releaseNotes.length > 0
      ? serverConfig.releaseNotes
      : serverConfig.changelog.length > 0
      ? serverConfig.changelog.map((c) => (c.title ? `${c.title}: ${c.description}` : c.description))
      : DEFAULT_RELEASE_NOTES;

  const changelog =
    serverConfig.changelog.length > 0
      ? serverConfig.changelog
      : notes.map((line) => ({ description: line }));

  const serverBuildToken = (serverConfig.serverBuildVersion || '').trim();
  const versionKey = `${latestVersionTag}:${serverBuildToken || serverConfig.publishedAt || latestVersion}`;

  const latestCmp = compareSemver(latestVersion, clientVersion);
  if (latestCmp === null) {
    return {
      hasUpdate: false,
      isGenuineMismatch: false,
      isMandatory: false,
      reason: 'invalid_server_version',
      clientVersion,
      clientVersionTag,
      latestVersion: clientVersion,
      latestVersionTag: clientVersionTag,
      releaseTitle: serverConfig.releaseTitle || APP_DISPLAY_NAME,
      changelogSummary: serverConfig.changelogSummary || null,
      releaseNotes: notes,
      changelog,
      publishedAt: serverConfig.publishedAt || null,
      serverBuildVersion: serverConfig.serverBuildVersion,
      versionKey,
    };
  }

  const minCmp = serverConfig.minimumSupportedVersion
    ? compareSemver(serverConfig.minimumSupportedVersion, clientVersion)
    : null;
  const isBelowMinimum = minCmp !== null && minCmp > 0;
  const isNewerRelease = latestCmp > 0;
  const isMandatory = isBelowMinimum || (Boolean(serverConfig.forceUpdate) && isNewerRelease);

  const normalizedInstalledBuild = (installedBuildVersion || '').trim();
  const normalizedClientBuild = (clientBuildId || '').trim();

  // Detect any newly pushed GitHub commit / deployment build compared to the user's installed build
  const hasBuildMismatchFromStored = Boolean(
    serverBuildToken &&
      normalizedInstalledBuild &&
      normalizedInstalledBuild !== serverBuildToken
  );
  const hasBuildMismatchFromBundle = Boolean(
    serverBuildToken &&
      normalizedClientBuild &&
      normalizedClientBuild !== serverBuildToken
  );
  const isNewDeploymentBuild = hasBuildMismatchFromStored || hasBuildMismatchFromBundle;

  // Once the user has explicitly applied and confirmed this exact server version + build
  // (and no new waiting SW worker has arrived), do not re-trigger the update prompt or option.
  const alreadyConfirmedExactTarget =
    !hasWaitingSwWorker &&
    Boolean(
      (confirmedTargetKey && confirmedTargetKey === versionKey) ||
        (latestCmp <= 0 &&
          !isBelowMinimum &&
          serverBuildToken &&
          normalizedInstalledBuild === serverBuildToken)
    );

  const isGenuineMismatch =
    (isBelowMinimum && !alreadyConfirmedExactTarget) ||
    (isNewerRelease && !alreadyConfirmedExactTarget) ||
    (isNewDeploymentBuild && !alreadyConfirmedExactTarget) ||
    Boolean(hasWaitingSwWorker);

  const reason: StrictVersionCheckResult['reason'] =
    isBelowMinimum && isGenuineMismatch
      ? 'below_minimum'
      : isNewerRelease && isGenuineMismatch
      ? 'newer_release'
      : isNewDeploymentBuild && isGenuineMismatch
      ? 'new_deployment'
      : hasWaitingSwWorker
      ? 'waiting_worker'
      : 'up_to_date';

  return {
    hasUpdate: isGenuineMismatch,
    isGenuineMismatch,
    isMandatory: isMandatory && isGenuineMismatch,
    reason,
    clientVersion,
    clientVersionTag,
    latestVersion,
    latestVersionTag,
    releaseTitle: serverConfig.releaseTitle || `${APP_DISPLAY_NAME} ${latestVersionTag}`,
    changelogSummary: serverConfig.changelogSummary || null,
    releaseNotes: notes,
    changelog,
    publishedAt: serverConfig.publishedAt || null,
    serverBuildVersion: serverConfig.serverBuildVersion,
    versionKey,
  };
}
