import crypto from 'crypto';
import fs from 'fs';
import {
  ActiveDeviceSession,
  DeviceCategory,
  parseUserAgentSummary,
  sanitizeDeviceId,
} from './deviceSession';
import { createServerAdminSupabaseClient, createUserScopedSupabaseClient } from './supabaseServer';

if (typeof window !== 'undefined') {
  throw new Error('lib/sessionStore must never be imported in client-side code.');
}

const FALLBACK_FILE_PATH = '/tmp/retail_calc_active_sessions.json';
const MAX_REVOKED_CACHE = 4000;
const REVOKED_TTL_MS = 7 * 24 * 60 * 60 * 1000; // 7 days (matches cm_session TTL)
const HEARTBEAT_WRITE_MIN_INTERVAL_MS = 2 * 60 * 1000; // Skip redundant DB writes within 2 minutes

interface StoredSessionRecord {
  id: string;
  userId: string;
  deviceId: string;
  deviceName: string;
  deviceType: DeviceCategory;
  browser: string;
  os: string;
  ipAddress: string;
  userAgent: string;
  createdAt: string;
  lastActiveAt: string;
  revokedAt: string | null;
}

declare global {
  var _calcmaxLocalSessions: Map<string, StoredSessionRecord> | undefined;
  var _calcmaxRevokedSessionKeys: Map<string, number> | undefined;
  var _calcmaxSessionsLoadedFromDisk: boolean | undefined;
}

function getLocalSessionMap(): Map<string, StoredSessionRecord> {
  if (!global._calcmaxLocalSessions) {
    global._calcmaxLocalSessions = new Map();
  }
  if (!global._calcmaxSessionsLoadedFromDisk) {
    global._calcmaxSessionsLoadedFromDisk = true;
    try {
      if (fs.existsSync(FALLBACK_FILE_PATH)) {
        const raw = fs.readFileSync(FALLBACK_FILE_PATH, 'utf8');
        const parsed = JSON.parse(raw);
        if (Array.isArray(parsed)) {
          for (const rec of parsed) {
            if (rec?.userId && rec?.deviceId && rec?.id) {
              global._calcmaxLocalSessions.set(`${rec.userId}:${rec.deviceId}`, rec);
            }
          }
        }
      }
    } catch {
      // Ignore unreadable fallback cache
    }
  }
  return global._calcmaxLocalSessions;
}

function persistLocalSessionMap(): void {
  try {
    const map = getLocalSessionMap();
    const list = Array.from(map.values()).slice(-1000);
    fs.writeFileSync(FALLBACK_FILE_PATH, JSON.stringify(list), { encoding: 'utf8', mode: 0o600 });
  } catch {
    // Best-effort local persistence
  }
}

function getRevokedMap(): Map<string, number> {
  if (!global._calcmaxRevokedSessionKeys) {
    global._calcmaxRevokedSessionKeys = new Map();
  }
  const now = Date.now();
  if (global._calcmaxRevokedSessionKeys.size > MAX_REVOKED_CACHE) {
    global._calcmaxRevokedSessionKeys.forEach((expiresAt, key) => {
      if (expiresAt <= now) {
        global._calcmaxRevokedSessionKeys?.delete(key);
      }
    });
  }
  return global._calcmaxRevokedSessionKeys;
}

export function markSessionRevokedInMemory(uid: string, deviceId?: string | null, sid?: string | null): void {
  const revoked = getRevokedMap();
  const expiresAt = Date.now() + REVOKED_TTL_MS;
  if (sid) {
    revoked.set(`sid:${sid}`, expiresAt);
  }
  if (uid && deviceId) {
    revoked.set(`dev:${uid}:${deviceId}`, expiresAt);
  }
}

export function clearDeviceRevocationInMemory(uid: string, deviceId?: string | null): void {
  if (!uid || !deviceId) return;
  const revoked = getRevokedMap();
  revoked.delete(`dev:${uid}:${deviceId}`);
}

export function isSessionRevokedInMemory(
  uid?: string | null,
  deviceId?: string | null,
  sid?: string | null
): boolean {
  const revoked = getRevokedMap();
  const now = Date.now();

  if (sid) {
    const exp = revoked.get(`sid:${sid}`);
    if (exp && exp > now) return true;
    if (exp && exp <= now) revoked.delete(`sid:${sid}`);
  }

  if (uid && deviceId) {
    const exp = revoked.get(`dev:${uid}:${deviceId}`);
    if (exp && exp > now) return true;
    if (exp && exp <= now) revoked.delete(`dev:${uid}:${deviceId}`);
  }

  return false;
}

function isMissingTableError(error: any): boolean {
  if (!error) return false;
  const code = String(error.code || '');
  const msg = String(error.message || '').toLowerCase();
  return (
    code === '42P01' ||
    code === 'PGRST205' ||
    msg.includes('does not exist') ||
    msg.includes('could not find the table')
  );
}

function mapSupabaseRow(row: any, currentDeviceId?: string | null): ActiveDeviceSession {
  const deviceType: DeviceCategory =
    row.device_type === 'mobile' || row.device_type === 'tablet' ? row.device_type : 'desktop';
  return {
    id: String(row.id),
    userId: String(row.user_id),
    deviceId: String(row.device_id),
    deviceName: String(row.device_name || 'Web Browser'),
    deviceType,
    browser: String(row.browser || 'Web Browser'),
    os: String(row.os || 'Unknown OS'),
    ipAddress: String(row.ip_address || ''),
    userAgent: String(row.user_agent || ''),
    createdAt: String(row.created_at || new Date().toISOString()),
    lastActiveAt: String(row.last_active_at || row.created_at || new Date().toISOString()),
    revokedAt: row.revoked_at ? String(row.revoked_at) : null,
    isCurrent: Boolean(currentDeviceId && String(row.device_id) === currentDeviceId),
  };
}

function getSupabaseClientForSession(accessToken?: string) {
  // Prefer user-scoped client so RLS `auth.uid() = user_id` is always evaluated.
  if (accessToken) {
    return createUserScopedSupabaseClient(accessToken);
  }
  // Fall back to server admin client only when configured (always paired with `.eq('user_id', uid)`).
  return createServerAdminSupabaseClient();
}

export async function registerOrHeartbeatDeviceSession(params: {
  uid: string;
  deviceId: string;
  mode: 'login' | 'heartbeat';
  userAgent?: string | null;
  ipAddress?: string | null;
  accessToken?: string;
}): Promise<{
  session: ActiveDeviceSession | null;
  revoked: boolean;
  storageMode: 'supabase' | 'local_fallback';
}> {
  const cleanDeviceId = sanitizeDeviceId(params.deviceId);
  if (!params.uid || !cleanDeviceId) {
    return { session: null, revoked: false, storageMode: 'local_fallback' };
  }

  const ua = parseUserAgentSummary(params.userAgent);
  const ipAddress = String(params.ipAddress || 'unknown').slice(0, 64);
  const nowIso = new Date().toISOString();

  // Check Supabase first when available
  const supabase = getSupabaseClientForSession(params.accessToken);
  if (supabase) {
    try {
      const { data: existing, error: fetchErr } = await supabase
        .from('user_active_sessions')
        .select('*')
        .eq('user_id', params.uid)
        .eq('device_id', cleanDeviceId)
        .maybeSingle();

      if (!fetchErr) {
        if (params.mode === 'heartbeat' && existing?.revoked_at) {
          markSessionRevokedInMemory(params.uid, cleanDeviceId, existing.id);
          return {
            session: mapSupabaseRow(existing, cleanDeviceId),
            revoked: true,
            storageMode: 'supabase',
          };
        }

        if (params.mode === 'login') {
          clearDeviceRevocationInMemory(params.uid, cleanDeviceId);
        }

        if (existing) {
          // Avoid redundant DB writes (and Realtime UPDATE storms) on frequent heartbeats
          const lastActiveMs = Date.parse(String(existing.last_active_at || ''));
          const recentlyUpdated =
            !Number.isNaN(lastActiveMs) &&
            Date.now() - lastActiveMs < HEARTBEAT_WRITE_MIN_INTERVAL_MS;
          const metadataUnchanged =
            String(existing.device_name || '') === ua.deviceName &&
            String(existing.ip_address || '') === ipAddress;

          if (params.mode === 'heartbeat' && recentlyUpdated && metadataUnchanged) {
            return {
              session: mapSupabaseRow(existing, cleanDeviceId),
              revoked: false,
              storageMode: 'supabase',
            };
          }

          const updatePayload: Record<string, unknown> = {
            device_name: ua.deviceName,
            device_type: ua.deviceType,
            browser: ua.browser,
            os: ua.os,
            ip_address: ipAddress,
            user_agent: ua.sanitizedUa,
            last_active_at: nowIso,
          };
          if (params.mode === 'login') {
            updatePayload.revoked_at = null;
            updatePayload.created_at = nowIso;
          }

          const { data: updated, error: updateErr } = await supabase
            .from('user_active_sessions')
            .update(updatePayload)
            .eq('id', existing.id)
            .eq('user_id', params.uid)
            .select('*')
            .single();

          if (!updateErr && updated) {
            return {
              session: mapSupabaseRow(updated, cleanDeviceId),
              revoked: false,
              storageMode: 'supabase',
            };
          }
        } else {
          const { data: inserted, error: insertErr } = await supabase
            .from('user_active_sessions')
            .upsert(
              {
                user_id: params.uid,
                device_id: cleanDeviceId,
                device_name: ua.deviceName,
                device_type: ua.deviceType,
                browser: ua.browser,
                os: ua.os,
                ip_address: ipAddress,
                user_agent: ua.sanitizedUa,
                created_at: nowIso,
                last_active_at: nowIso,
                revoked_at: null,
              },
              { onConflict: 'user_id,device_id' }
            )
            .select('*')
            .single();

          if (!insertErr && inserted) {
            return {
              session: mapSupabaseRow(inserted, cleanDeviceId),
              revoked: false,
              storageMode: 'supabase',
            };
          }
        }
      } else if (!isMissingTableError(fetchErr)) {
        // Non-missing-table error: fall through gracefully to local fallback
      }
    } catch {
      // Fall through to local fallback
    }
  }

  // Local server fallback (used when user_active_sessions table hasn't been created yet or cookie-only auth)
  const localMap = getLocalSessionMap();
  const key = `${params.uid}:${cleanDeviceId}`;
  const existingLocal = localMap.get(key);

  if (params.mode === 'heartbeat' && existingLocal?.revokedAt) {
    markSessionRevokedInMemory(params.uid, cleanDeviceId, existingLocal.id);
    return {
      session: { ...existingLocal, isCurrent: true },
      revoked: true,
      storageMode: 'local_fallback',
    };
  }

  if (params.mode === 'login') {
    clearDeviceRevocationInMemory(params.uid, cleanDeviceId);
  }

  if (params.mode === 'heartbeat' && existingLocal && !existingLocal.revokedAt) {
    const localLastMs = Date.parse(existingLocal.lastActiveAt);
    if (
      !Number.isNaN(localLastMs) &&
      Date.now() - localLastMs < HEARTBEAT_WRITE_MIN_INTERVAL_MS &&
      existingLocal.deviceName === ua.deviceName &&
      existingLocal.ipAddress === ipAddress
    ) {
      return {
        session: { ...existingLocal, isCurrent: true },
        revoked: false,
        storageMode: 'local_fallback',
      };
    }
  }

  const record: StoredSessionRecord = {
    id: existingLocal?.id || crypto.randomUUID(),
    userId: params.uid,
    deviceId: cleanDeviceId,
    deviceName: ua.deviceName,
    deviceType: ua.deviceType,
    browser: ua.browser,
    os: ua.os,
    ipAddress,
    userAgent: ua.sanitizedUa,
    createdAt: params.mode === 'login' || !existingLocal ? nowIso : existingLocal.createdAt,
    lastActiveAt: nowIso,
    revokedAt: null,
  };

  localMap.set(key, record);
  persistLocalSessionMap();

  return {
    session: { ...record, isCurrent: true },
    revoked: false,
    storageMode: 'local_fallback',
  };
}

export async function listActiveDeviceSessions(params: {
  uid: string;
  currentDeviceId?: string | null;
  accessToken?: string;
}): Promise<{
  sessions: ActiveDeviceSession[];
  storageMode: 'supabase' | 'local_fallback';
  tableMissing?: boolean;
}> {
  const cleanCurrentDeviceId = sanitizeDeviceId(params.currentDeviceId);
  const supabase = getSupabaseClientForSession(params.accessToken);
  let tableMissing = false;

  if (supabase) {
    try {
      const { data, error } = await supabase
        .from('user_active_sessions')
        .select('*')
        .eq('user_id', params.uid)
        .is('revoked_at', null)
        .order('last_active_at', { ascending: false })
        .limit(50);

      if (!error && Array.isArray(data)) {
        const sessions = data.map((row) => mapSupabaseRow(row, cleanCurrentDeviceId));
        // Always sort current device first, then most recently active
        sessions.sort((a, b) => {
          if (a.isCurrent !== b.isCurrent) return a.isCurrent ? -1 : 1;
          return Date.parse(b.lastActiveAt) - Date.parse(a.lastActiveAt);
        });
        return { sessions, storageMode: 'supabase' };
      }
      if (isMissingTableError(error)) {
        tableMissing = true;
      }
    } catch {
      // Fall through to local fallback
    }
  }

  const localMap = getLocalSessionMap();
  const sessions: ActiveDeviceSession[] = [];
  localMap.forEach((rec) => {
    if (rec.userId === params.uid && !rec.revokedAt) {
      sessions.push({
        ...rec,
        isCurrent: Boolean(cleanCurrentDeviceId && rec.deviceId === cleanCurrentDeviceId),
      });
    }
  });

  sessions.sort((a, b) => {
    if (a.isCurrent !== b.isCurrent) return a.isCurrent ? -1 : 1;
    return Date.parse(b.lastActiveAt) - Date.parse(a.lastActiveAt);
  });

  return { sessions: sessions.slice(0, 50), storageMode: 'local_fallback', tableMissing };
}

export async function revokeSingleDeviceSession(params: {
  uid: string;
  sessionId?: string | null;
  deviceId?: string | null;
  accessToken?: string;
}): Promise<{ revoked: boolean; targetDeviceId?: string; storageMode: 'supabase' | 'local_fallback' }> {
  const nowIso = new Date().toISOString();
  const cleanDeviceId = sanitizeDeviceId(params.deviceId);
  const cleanSessionId =
    typeof params.sessionId === 'string' && params.sessionId.trim().length > 0
      ? params.sessionId.trim().slice(0, 128)
      : null;

  if (!cleanSessionId && !cleanDeviceId) {
    return { revoked: false, storageMode: 'local_fallback' };
  }

  // Always update local fallback store too so cookie-based checks reflect revocation immediately
  const localMap = getLocalSessionMap();
  let localMatchedDeviceId: string | undefined;
  localMap.forEach((rec) => {
    if (rec.userId !== params.uid) return;
    if ((cleanSessionId && rec.id === cleanSessionId) || (cleanDeviceId && rec.deviceId === cleanDeviceId)) {
      rec.revokedAt = nowIso;
      localMatchedDeviceId = rec.deviceId;
      markSessionRevokedInMemory(params.uid, rec.deviceId, rec.id);
    }
  });
  if (localMatchedDeviceId) {
    persistLocalSessionMap();
  }

  const supabase = getSupabaseClientForSession(params.accessToken);
  if (supabase) {
    try {
      let query = supabase
        .from('user_active_sessions')
        .update({ revoked_at: nowIso })
        .eq('user_id', params.uid);

      if (cleanSessionId) {
        query = query.eq('id', cleanSessionId);
      } else if (cleanDeviceId) {
        query = query.eq('device_id', cleanDeviceId);
      }

      const { data, error } = await query.select('id, device_id');
      if (!error && Array.isArray(data) && data.length > 0) {
        for (const row of data) {
          markSessionRevokedInMemory(params.uid, String(row.device_id), String(row.id));
        }
        return {
          revoked: true,
          targetDeviceId: String(data[0].device_id),
          storageMode: 'supabase',
        };
      }
      if (!error) {
        return {
          revoked: Boolean(localMatchedDeviceId),
          targetDeviceId: localMatchedDeviceId,
          storageMode: 'supabase',
        };
      }
    } catch {
      // Fall through
    }
  }

  if (cleanDeviceId) {
    markSessionRevokedInMemory(params.uid, cleanDeviceId, cleanSessionId);
  }

  return {
    revoked: Boolean(localMatchedDeviceId || cleanDeviceId),
    targetDeviceId: localMatchedDeviceId || cleanDeviceId || undefined,
    storageMode: 'local_fallback',
  };
}

export async function revokeOtherDeviceSessions(params: {
  uid: string;
  currentDeviceId: string;
  accessToken?: string;
}): Promise<{ revokedCount: number; storageMode: 'supabase' | 'local_fallback' }> {
  const cleanCurrentDeviceId = sanitizeDeviceId(params.currentDeviceId);
  if (!cleanCurrentDeviceId) {
    return { revokedCount: 0, storageMode: 'local_fallback' };
  }

  const nowIso = new Date().toISOString();
  const localMap = getLocalSessionMap();
  let localCount = 0;
  localMap.forEach((rec) => {
    if (rec.userId === params.uid && rec.deviceId !== cleanCurrentDeviceId && !rec.revokedAt) {
      rec.revokedAt = nowIso;
      localCount += 1;
      markSessionRevokedInMemory(params.uid, rec.deviceId, rec.id);
    }
  });
  if (localCount > 0) {
    persistLocalSessionMap();
  }

  const supabase = getSupabaseClientForSession(params.accessToken);
  if (supabase) {
    try {
      const { data, error } = await supabase
        .from('user_active_sessions')
        .update({ revoked_at: nowIso })
        .eq('user_id', params.uid)
        .neq('device_id', cleanCurrentDeviceId)
        .is('revoked_at', null)
        .select('id, device_id');

      if (!error && Array.isArray(data)) {
        for (const row of data) {
          markSessionRevokedInMemory(params.uid, String(row.device_id), String(row.id));
        }
        return { revokedCount: data.length, storageMode: 'supabase' };
      }
    } catch {
      // Fall through
    }
  }

  return { revokedCount: localCount, storageMode: 'local_fallback' };
}
