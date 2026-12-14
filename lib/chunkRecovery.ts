'use client';

const CHUNK_RECOVERY_STORAGE_KEY = 'calcmax_chunk_recovery_ts';
const CHUNK_RECOVERY_COOLDOWN_MS = 15000;

/**
 * Identifies local development and AI Studio preview hosts where Service Worker
 * caching must stay disabled so rebuilt/restarted chunks never collide with stale HTML.
 */
export function isDevOrPreviewHost(hostname?: string): boolean {
  const host =
    typeof hostname === 'string'
      ? hostname.toLowerCase()
      : typeof window !== 'undefined' && window.location?.hostname
        ? window.location.hostname.toLowerCase()
        : '';

  if (!host) return false;

  return (
    host === 'localhost' ||
    host === '127.0.0.1' ||
    host === '::1' ||
    host === '0.0.0.0' ||
    host.startsWith('ais-dev-') ||
    host.startsWith('ais-pre-') ||
    host.endsWith('.local')
  );
}

/**
 * Matches stale JS bundle parse failures (e.g. HTML 404 served for a script causing
 * `Unexpected token '<'`) as well as Next.js / Webpack dynamic chunk load rejections.
 */
export function isStaleChunkOrScriptError(input: unknown): boolean {
  const message =
    typeof input === 'string'
      ? input
      : input && typeof input === 'object' && 'message' in input && typeof (input as { message?: unknown }).message === 'string'
        ? (input as { message: string }).message
        : '';

  const name =
    input && typeof input === 'object' && 'name' in input && typeof (input as { name?: unknown }).name === 'string'
      ? (input as { name: string }).name
      : '';

  const combined = `${name} ${message}`.toLowerCase();
  if (!combined.trim()) return false;

  return (
    combined.includes("unexpected token '<'") ||
    combined.includes('unexpected token <') ||
    combined.includes('invalid or unexpected token') ||
    combined.includes('unexpected end of input') ||
    combined.includes('chunkloaderror') ||
    combined.includes('loading chunk') ||
    combined.includes('loading css chunk') ||
    combined.includes('failed to fetch dynamically imported module') ||
    combined.includes('importing a module script failed') ||
    combined.includes('error loading dynamically imported module')
  );
}

/**
 * Deletes browser Cache Storage entries and optionally unregisters Service Workers.
 * Safe to invoke on any host and degrades gracefully when APIs are unavailable.
 */
export async function clearAllBrowserCachesAndDevWorkers(unregisterWorkers = false): Promise<void> {
  if (typeof window === 'undefined') return;

  const tasks: Promise<unknown>[] = [];

  if ('caches' in window) {
    tasks.push(
      window.caches
        .keys()
        .then((keys) => Promise.all(keys.map((key) => window.caches.delete(key))))
        .catch(() => {})
    );
  }

  if ((unregisterWorkers || isDevOrPreviewHost()) && 'serviceWorker' in navigator) {
    tasks.push(
      navigator.serviceWorker
        .getRegistrations()
        .then((regs) => Promise.all(regs.map((reg) => reg.unregister().catch(() => false))))
        .catch(() => {})
    );
  }

  await Promise.allSettled(tasks);
}

/**
 * Attempts a single silent cache-clearing reload guarded by a 15-second sessionStorage
 * cooldown so stale bundle errors self-heal once without ever causing an infinite reload loop.
 * Returns `true` if a silent reload was initiated, or `false` if cooldown was already used.
 */
export async function triggerSilentChunkRecovery(): Promise<boolean> {
  if (typeof window === 'undefined') return false;

  try {
    const now = Date.now();
    const lastTs = Number(window.sessionStorage.getItem(CHUNK_RECOVERY_STORAGE_KEY) || '0');
    if (Number.isFinite(lastTs) && lastTs > 0 && now - lastTs < CHUNK_RECOVERY_COOLDOWN_MS) {
      return false;
    }
    window.sessionStorage.setItem(CHUNK_RECOVERY_STORAGE_KEY, String(now));
  } catch {
    // If sessionStorage is blocked, avoid unbounded reload loops
    return false;
  }

  await clearAllBrowserCachesAndDevWorkers(isDevOrPreviewHost());
  window.location.reload();
  return true;
}
