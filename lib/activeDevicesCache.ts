'use client';

import { createClient } from '@/utils/supabase/client';
import {
  ActiveDeviceSession,
  getOrCreateClientDeviceId,
} from '@/lib/deviceSession';

export interface CachedActiveDevices {
  sessions: ActiveDeviceSession[];
  updatedAt: string;
}

const CACHE_KEY_PREFIX = 'calcmax_active_devices_cache_v1:';

// L1 in-memory cache guarantees zero-flicker, 0ms opening for Security & Password
const memorySessionsCache = new Map<string, CachedActiveDevices>();
const inFlightPreloadMap = new Map<string, Promise<CachedActiveDevices | null>>();

function normalizeCachedSessions(sessions: ActiveDeviceSession[]): ActiveDeviceSession[] {
  return [...sessions]
    .map((session) => ({
      ...session,
      ipAddress: '',
    }))
    .sort((a, b) => {
      if (a.isCurrent !== b.isCurrent) return a.isCurrent ? -1 : 1;
      const aTime = Date.parse(a.lastActiveAt || a.createdAt || '') || 0;
      const bTime = Date.parse(b.lastActiveAt || b.createdAt || '') || 0;
      return bTime - aTime;
    });
}

export function readCachedSessions(uid?: string | null): CachedActiveDevices | null {
  if (!uid || uid === 'demo-user-pro') return null;

  const mem = memorySessionsCache.get(uid);
  if (mem) return mem;

  if (typeof window === 'undefined') return null;
  try {
    const raw = window.localStorage.getItem(`${CACHE_KEY_PREFIX}${uid}`);
    if (!raw) return null;
    const parsed = JSON.parse(raw) as Partial<CachedActiveDevices>;
    if (!Array.isArray(parsed?.sessions)) return null;
    const entry: CachedActiveDevices = {
      sessions: normalizeCachedSessions(parsed.sessions),
      updatedAt:
        typeof parsed.updatedAt === 'string' ? parsed.updatedAt : new Date().toISOString(),
    };
    memorySessionsCache.set(uid, entry);
    return entry;
  } catch {
    return null;
  }
}

export function writeCachedSessions(
  uid: string | null | undefined,
  sessions: ActiveDeviceSession[]
): string {
  const updatedAt = new Date().toISOString();
  if (!uid || uid === 'demo-user-pro') return updatedAt;

  const normalized = normalizeCachedSessions(sessions);
  const entry: CachedActiveDevices = { sessions: normalized, updatedAt };
  memorySessionsCache.set(uid, entry);

  if (typeof window !== 'undefined') {
    try {
      window.localStorage.setItem(`${CACHE_KEY_PREFIX}${uid}`, JSON.stringify(entry));
    } catch {
      // Ignore storage quota or private mode restrictions
    }
  }
  return updatedAt;
}

export function clearCachedSessions(uid?: string | null): void {
  if (!uid) return;
  memorySessionsCache.delete(uid);
  if (typeof window !== 'undefined') {
    try {
      window.localStorage.removeItem(`${CACHE_KEY_PREFIX}${uid}`);
    } catch {
      // Ignore storage errors
    }
  }
}

/**
 * Warms the Active Devices cache in RAM & localStorage in the background.
 * If already cached locally, returns the cached entry immediately without network requests
 * (respecting manual-refresh-only behavior once cached).
 */
export function preloadActiveDevicesCache(
  uid?: string | null
): Promise<CachedActiveDevices | null> {
  if (typeof window === 'undefined' || !uid || uid === 'demo-user-pro') {
    return Promise.resolve(null);
  }

  const cached = readCachedSessions(uid);
  if (cached) {
    return Promise.resolve(cached);
  }

  if (typeof navigator !== 'undefined' && navigator.onLine === false) {
    return Promise.resolve(null);
  }

  const existing = inFlightPreloadMap.get(uid);
  if (existing) return existing;

  const job = (async (): Promise<CachedActiveDevices | null> => {
    try {
      const deviceId = getOrCreateClientDeviceId();
      const headers: Record<string, string> = {
        'Content-Type': 'application/json',
        'x-device-id': deviceId,
      };
      try {
        const supabase = createClient();
        const {
          data: { session },
        } = await supabase.auth.getSession();
        if (session?.access_token) {
          headers.Authorization = `Bearer ${session.access_token}`;
        }
      } catch {
        // Fall back to HttpOnly cookie authentication
      }

      const res = await fetch('/api/auth/sessions', {
        method: 'GET',
        headers,
        cache: 'no-store',
      });
      if (!res.ok) return null;
      const data = await res.json().catch(() => null);
      if (!data || !Array.isArray(data.sessions)) return null;

      const normalized = normalizeCachedSessions(data.sessions);
      const updatedAt = writeCachedSessions(uid, normalized);
      return { sessions: normalized, updatedAt };
    } catch {
      return null;
    } finally {
      inFlightPreloadMap.delete(uid);
    }
  })();

  inFlightPreloadMap.set(uid, job);
  return job;
}
