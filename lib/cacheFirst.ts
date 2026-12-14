'use client';

/**
 * Unified lightweight Cache-First & Stale-While-Revalidate (SWR) background sync coordinator.
 * Keeps cold-start overhead near zero while preventing redundant network fetches
 * and ensuring non-blocking background revalidation after UI transitions paint.
 */

const lastSyncedAtMap = new Map<string, number>();
const inFlightSyncMap = new Map<string, Promise<unknown>>();

export const DEFAULT_STALE_MS = 25_000;

export function isCacheFresh(key: string, staleMs: number = DEFAULT_STALE_MS): boolean {
  const last = lastSyncedAtMap.get(key);
  if (typeof last !== 'number') return false;
  return Date.now() - last < staleMs;
}

export function markCacheSynced(key: string): void {
  lastSyncedAtMap.set(key, Date.now());
}

export function invalidateCacheKey(key: string): void {
  lastSyncedAtMap.delete(key);
}

export function invalidateCachePrefix(prefix: string): void {
  for (const key of Array.from(lastSyncedAtMap.keys())) {
    if (key.startsWith(prefix)) {
      lastSyncedAtMap.delete(key);
    }
  }
}

export interface DedupedSyncOptions<T> {
  force?: boolean;
  staleMs?: number;
  fallback?: () => T;
}

/**
 * Executes a background cloud sync with:
 * 1) Freshness window (SWR) to skip redundant fetches during rapid tab switches
 * 2) In-flight promise deduplication so concurrent mounts share one request
 */
export function runDedupedSync<T>(
  key: string,
  task: () => Promise<T>,
  options?: DedupedSyncOptions<T>
): Promise<T> {
  const force = Boolean(options?.force);
  const staleMs = options?.staleMs ?? DEFAULT_STALE_MS;

  if (!force && options?.fallback && isCacheFresh(key, staleMs)) {
    return Promise.resolve(options.fallback());
  }

  const existing = inFlightSyncMap.get(key) as Promise<T> | undefined;
  if (existing) {
    return existing;
  }

  const promise = (async () => {
    const result = await task();
    markCacheSynced(key);
    return result;
  })();

  const tracked = promise.finally(() => {
    if (inFlightSyncMap.get(key) === tracked) {
      inFlightSyncMap.delete(key);
    }
  });

  inFlightSyncMap.set(key, tracked);
  return tracked;
}

/**
 * Defers background revalidation until after the current frame paints & the browser is idle,
 * ensuring tab transitions and cold-start rendering remain 100% jank-free.
 */
export function scheduleBackgroundSync(fn: () => void, timeoutMs = 400): () => void {
  if (typeof window === 'undefined') return () => {};
  let cancelled = false;
  const run = () => {
    if (!cancelled) fn();
  };

  const ric = (
    window as unknown as {
      requestIdleCallback?: (cb: () => void, opts?: { timeout: number }) => number;
      cancelIdleCallback?: (id: number) => void;
    }
  ).requestIdleCallback;
  const cic = (
    window as unknown as {
      cancelIdleCallback?: (id: number) => void;
    }
  ).cancelIdleCallback;

  if (typeof ric === 'function') {
    const id = ric(run, { timeout: timeoutMs });
    return () => {
      cancelled = true;
      if (typeof cic === 'function') cic(id);
    };
  }

  const timer = window.setTimeout(run, Math.min(timeoutMs, 80));
  return () => {
    cancelled = true;
    window.clearTimeout(timer);
  };
}

/**
 * Checks whether the current environment and network connection allow low-priority idle chunk prefetching.
 * Disabled in development so speculative imports do not saturate the single-threaded Next.js dev compiler,
 * and respects Data Saver mode and slow 2G connections in production.
 */
export function shouldPrefetchIdleChunks(): boolean {
  if (process.env.NODE_ENV !== 'production') return false;
  if (typeof navigator === 'undefined') return false;
  if (navigator.onLine === false) return false;
  const conn = (
    navigator as unknown as {
      connection?: { saveData?: boolean; effectiveType?: string };
    }
  ).connection;
  if (conn?.saveData) return false;
  if (conn?.effectiveType === 'slow-2g' || conn?.effectiveType === '2g') return false;
  return true;
}
