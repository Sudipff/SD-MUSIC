import crypto from 'crypto';
import { cookies } from 'next/headers';
import { NextRequest, NextResponse } from 'next/server';
import { createServerClient } from '@supabase/ssr';
import { eq } from 'drizzle-orm';
import { getSupabaseConfig } from '@/utils/supabase/config';
import { db, safeDbQuery } from './db/index';
import { users } from './db/schema';
import { logSecurityEvent } from './auditLog';
import { isSessionRevokedInMemory } from './sessionStore';

export type AppRole = 'user' | 'admin';

export interface AuthenticatedActor {
  uid: string;
  email: string;
  role: AppRole;
  name?: string;
  picture?: string;
  token?: string;
  sid?: string;
  deviceId?: string;
  authMethod: 'supabase_jwt' | 'signed_cookie';
}

export const SESSION_COOKIE_NAME = 'cm_session';
const SESSION_TTL_SECONDS = 60 * 60 * 24 * 7; // 7 days

declare global {
  var _calcmaxEphemeralSessionSecret: Buffer | undefined;
}

let cachedSessionSecret: Buffer | null = null;
let secretWarningLogged = false;

function getSessionSecret(): Buffer {
  if (cachedSessionSecret) return cachedSessionSecret;

  const raw = (
    process.env.AUTH_SESSION_SECRET ||
    process.env.DATA_ENCRYPTION_KEY ||
    process.env.SUPABASE_SERVICE_ROLE_KEY ||
    process.env.DATABASE_URL ||
    ''
  ).trim();

  if (!raw) {
    if (!secretWarningLogged) {
      secretWarningLogged = true;
      console.warn(
        '[Security] AUTH_SESSION_SECRET is not set; using ephemeral random in-memory signing key. Configure AUTH_SESSION_SECRET in production.'
      );
    }
    if (!global._calcmaxEphemeralSessionSecret) {
      global._calcmaxEphemeralSessionSecret = crypto.randomBytes(32);
    }
    cachedSessionSecret = global._calcmaxEphemeralSessionSecret;
    return cachedSessionSecret;
  }

  cachedSessionSecret = crypto.createHash('sha256').update(raw).digest();
  return cachedSessionSecret;
}

interface SignedSessionPayload {
  uid: string;
  email: string;
  role: AppRole;
  name?: string;
  sid?: string;
  deviceId?: string;
  exp: number;
}

export function createSessionToken(payload: Omit<SignedSessionPayload, 'exp'>): string {
  const fullPayload: SignedSessionPayload = {
    ...payload,
    sid: payload.sid || crypto.randomUUID(),
    exp: Math.floor(Date.now() / 1000) + SESSION_TTL_SECONDS,
  };
  const encoded = Buffer.from(JSON.stringify(fullPayload), 'utf8').toString('base64url');
  const sig = crypto
    .createHmac('sha256', getSessionSecret())
    .update(encoded)
    .digest('base64url');
  return `${encoded}.${sig}`;
}

export function verifySessionToken(token: string | undefined | null): SignedSessionPayload | null {
  if (!token || typeof token !== 'string') return null;
  const dotIdx = token.indexOf('.');
  if (dotIdx <= 0) return null;

  const encoded = token.slice(0, dotIdx);
  const sig = token.slice(dotIdx + 1);
  if (!encoded || !sig) return null;

  const expectedSig = crypto
    .createHmac('sha256', getSessionSecret())
    .update(encoded)
    .digest('base64url');

  const sigBuf = Buffer.from(sig);
  const expectedBuf = Buffer.from(expectedSig);
  if (sigBuf.length !== expectedBuf.length) return null;
  if (!crypto.timingSafeEqual(sigBuf, expectedBuf)) return null;

  try {
    const decoded = JSON.parse(Buffer.from(encoded, 'base64url').toString('utf8')) as SignedSessionPayload;
    if (!decoded?.uid || typeof decoded.exp !== 'number') return null;
    if (decoded.exp < Math.floor(Date.now() / 1000)) return null;
    if (isSessionRevokedInMemory(decoded.uid, decoded.deviceId, decoded.sid)) {
      return null;
    }
    return {
      uid: decoded.uid,
      email: decoded.email || '',
      role: decoded.role === 'admin' ? 'admin' : 'user',
      name: decoded.name || '',
      sid: decoded.sid,
      deviceId: decoded.deviceId,
      exp: decoded.exp,
    };
  } catch {
    return null;
  }
}

export function isHttpsRequest(req: NextRequest): boolean {
  const proto = req.headers.get('x-forwarded-proto') || '';
  if (proto.includes('https')) return true;
  return req.nextUrl.protocol === 'https:';
}

export function attachSessionCookie(
  res: NextResponse,
  req: NextRequest,
  actor: { uid: string; email: string; role?: AppRole; name?: string; sid?: string; deviceId?: string }
): void {
  const token = createSessionToken({
    uid: actor.uid,
    email: actor.email,
    role: actor.role === 'admin' ? 'admin' : 'user',
    name: actor.name,
    sid: actor.sid,
    deviceId: actor.deviceId,
  });

  const secure = isHttpsRequest(req);
  res.cookies.set(SESSION_COOKIE_NAME, token, {
    httpOnly: true,
    sameSite: secure ? 'none' : 'lax',
    secure,
    partitioned: secure,
    path: '/',
    maxAge: SESSION_TTL_SECONDS,
  });
}

export function clearSessionCookie(res: NextResponse, req: NextRequest): void {
  const secure = isHttpsRequest(req);
  res.cookies.set(SESSION_COOKIE_NAME, '', {
    httpOnly: true,
    sameSite: secure ? 'none' : 'lax',
    secure,
    partitioned: secure,
    path: '/',
    maxAge: 0,
  });
}

export function getClientIp(req: NextRequest): string {
  const forwarded = req.headers.get('x-forwarded-for');
  if (forwarded) {
    return forwarded.split(',')[0].trim().slice(0, 64);
  }
  return req.headers.get('x-real-ip')?.trim().slice(0, 64) || 'unknown';
}

/**
 * CSRF protection via strict Origin/Referer validation & Fetch Metadata checks
 * on all state-mutating API endpoints (POST, PUT, PATCH, DELETE).
 */
export function verifyCsrfAndOrigin(req: NextRequest): { ok: true } | { ok: false; reason: string } {
  const method = req.method.toUpperCase();
  if (method === 'GET' || method === 'HEAD' || method === 'OPTIONS') {
    return { ok: true };
  }

  const fetchSite = req.headers.get('sec-fetch-site');
  if (fetchSite && !['same-origin', 'same-site', 'none'].includes(fetchSite.toLowerCase())) {
    return { ok: false, reason: `Cross-site fetch rejected (${fetchSite})` };
  }

  const host = (req.headers.get('x-forwarded-host') || req.headers.get('host') || '').toLowerCase();
  const origin = req.headers.get('origin');
  const referer = req.headers.get('referer');

  if (origin) {
    try {
      const originHost = new URL(origin).host.toLowerCase();
      if (host && originHost !== host) {
        return { ok: false, reason: 'Origin mismatch' };
      }
    } catch {
      return { ok: false, reason: 'Malformed Origin header' };
    }
  } else if (referer) {
    try {
      const refererHost = new URL(referer).host.toLowerCase();
      if (host && refererHost !== host) {
        return { ok: false, reason: 'Referer mismatch' };
      }
    } catch {
      return { ok: false, reason: 'Malformed Referer header' };
    }
  }

  return { ok: true };
}

// Memory-bounded sliding window rate limiter & login brute-force tracker
interface LoginFailureBucket {
  failures: number;
  lockedUntil: number;
  resetAt: number;
}

declare global {
  var _rateLimitBuckets: Map<string, { count: number; resetAt: number }> | undefined;
  var _loginFailureBuckets: Map<string, LoginFailureBucket> | undefined;
}

export function buildRateLimitHeaders(
  limit: number,
  remaining: number,
  resetAt: number
): Record<string, string> {
  const retryAfterSec = Math.max(1, Math.ceil((resetAt - Date.now()) / 1000));
  return {
    'X-RateLimit-Limit': String(limit),
    'X-RateLimit-Remaining': String(Math.max(0, remaining)),
    'X-RateLimit-Reset': String(Math.ceil(resetAt / 1000)),
    ...(remaining <= 0 ? { 'Retry-After': String(retryAfterSec) } : {}),
  };
}

export function checkRateLimit(
  key: string,
  maxRequests = 60,
  windowMs = 60_000
): { allowed: boolean; remaining: number; resetAt: number; limit: number } {
  if (!global._rateLimitBuckets) {
    global._rateLimitBuckets = new Map();
  }
  const buckets = global._rateLimitBuckets;
  const now = Date.now();

  // Prune expired buckets when map grows large
  if (buckets.size > 2000) {
    buckets.forEach((v, k) => {
      if (v.resetAt <= now) {
        buckets.delete(k);
      }
    });
  }

  const existing = buckets.get(key);
  if (!existing || existing.resetAt <= now) {
    const next = { count: 1, resetAt: now + windowMs };
    buckets.set(key, next);
    return { allowed: true, remaining: maxRequests - 1, resetAt: next.resetAt, limit: maxRequests };
  }

  existing.count += 1;
  if (existing.count > maxRequests) {
    return { allowed: false, remaining: 0, resetAt: existing.resetAt, limit: maxRequests };
  }

  return {
    allowed: true,
    remaining: Math.max(0, maxRequests - existing.count),
    resetAt: existing.resetAt,
    limit: maxRequests,
  };
}

const LOGIN_MAX_FAILED_ATTEMPTS = 5;
const LOGIN_LOCKOUT_WINDOW_MS = 15 * 60_000; // 15 minutes

function getLoginFailureBuckets(): Map<string, LoginFailureBucket> {
  if (!global._loginFailureBuckets) {
    global._loginFailureBuckets = new Map();
  }
  const now = Date.now();
  if (global._loginFailureBuckets.size > 2000) {
    global._loginFailureBuckets.forEach((v, k) => {
      if (v.resetAt <= now && v.lockedUntil <= now) {
        global._loginFailureBuckets?.delete(k);
      }
    });
  }
  return global._loginFailureBuckets;
}

export function checkLoginLockout(
  ip: string,
  email?: string
): { locked: boolean; retryAfterSeconds: number; resetAt: number } {
  const buckets = getLoginFailureBuckets();
  const now = Date.now();
  const keys = [`ip:${ip}`];
  if (email) {
    const normEmail = email.trim().toLowerCase();
    keys.push(`acct:${normEmail}`);
    keys.push(`pair:${ip}:${normEmail}`);
  }

  let latestLockUntil = 0;
  for (const key of keys) {
    const entry = buckets.get(key);
    if (entry && entry.lockedUntil > now && entry.lockedUntil > latestLockUntil) {
      latestLockUntil = entry.lockedUntil;
    }
  }

  if (latestLockUntil > now) {
    return {
      locked: true,
      retryAfterSeconds: Math.max(1, Math.ceil((latestLockUntil - now) / 1000)),
      resetAt: latestLockUntil,
    };
  }

  return { locked: false, retryAfterSeconds: 0, resetAt: now };
}

export function recordFailedLoginAttempt(
  ip: string,
  email?: string
): { locked: boolean; failures: number; retryAfterSeconds: number; resetAt: number } {
  const buckets = getLoginFailureBuckets();
  const now = Date.now();
  const keys = [`ip:${ip}`];
  if (email) {
    const normEmail = email.trim().toLowerCase();
    keys.push(`acct:${normEmail}`);
    keys.push(`pair:${ip}:${normEmail}`);
  }

  let maxFailures = 0;
  let latestLockUntil = 0;

  for (const key of keys) {
    // Allow higher threshold for shared NAT IPs (10 failures) vs specific account/pair (5 failures)
    const threshold = key.startsWith('ip:') ? LOGIN_MAX_FAILED_ATTEMPTS * 2 : LOGIN_MAX_FAILED_ATTEMPTS;
    const prev = buckets.get(key);
    if (!prev || prev.resetAt <= now) {
      const next: LoginFailureBucket = {
        failures: 1,
        lockedUntil: 0,
        resetAt: now + LOGIN_LOCKOUT_WINDOW_MS,
      };
      buckets.set(key, next);
      maxFailures = Math.max(maxFailures, 1);
    } else {
      prev.failures += 1;
      prev.resetAt = now + LOGIN_LOCKOUT_WINDOW_MS;
      if (prev.failures >= threshold) {
        // Progressive lockout: 15m -> 30m -> 60m max
        const multiplier = Math.min(4, Math.pow(2, Math.floor((prev.failures - threshold) / 3)));
        prev.lockedUntil = now + LOGIN_LOCKOUT_WINDOW_MS * multiplier;
      }
      maxFailures = Math.max(maxFailures, prev.failures);
      if (prev.lockedUntil > latestLockUntil) {
        latestLockUntil = prev.lockedUntil;
      }
    }
  }

  if (latestLockUntil > now) {
    return {
      locked: true,
      failures: maxFailures,
      retryAfterSeconds: Math.max(1, Math.ceil((latestLockUntil - now) / 1000)),
      resetAt: latestLockUntil,
    };
  }

  return { locked: false, failures: maxFailures, retryAfterSeconds: 0, resetAt: now };
}

export function clearFailedLoginAttempts(ip: string, email?: string): void {
  const buckets = getLoginFailureBuckets();
  if (email) {
    const normEmail = email.trim().toLowerCase();
    buckets.delete(`acct:${normEmail}`);
    buckets.delete(`pair:${ip}:${normEmail}`);
  }
}

/**
 * Ownership guard: rejects any request where the client attempts to target a different user's ID
 * in query params or JSON body (prevents IDOR / horizontal privilege escalation).
 */
export async function assertOwnerMatch(
  req: NextRequest,
  actor: AuthenticatedActor,
  claimedOwnerId: unknown,
  resource: string
): Promise<NextResponse | null> {
  if (claimedOwnerId === undefined || claimedOwnerId === null || claimedOwnerId === '') {
    return null;
  }
  const normalized = String(claimedOwnerId).trim();
  if (!normalized || normalized === actor.uid) {
    return null;
  }

  await logSecurityEvent({
    userUid: actor.uid,
    actorRole: actor.role,
    action: 'ownership_violation_blocked',
    resource,
    status: 'denied',
    ipAddress: getClientIp(req),
    details: 'Blocked cross-user resource access attempt',
  });

  return NextResponse.json(
    { error: 'Forbidden: You can only view or modify your own data.' },
    { status: 403 }
  );
}

async function resolveUserRole(uid: string): Promise<AppRole> {
  const adminEmails = (process.env.ADMIN_EMAILS || '')
    .split(',')
    .map((e) => e.trim().toLowerCase())
    .filter(Boolean);

  const dbRole = await safeDbQuery(async () => {
    const rows = await db
      .select({ role: users.role, email: users.email })
      .from(users)
      .where(eq(users.uid, uid))
      .limit(1);
    const row = rows[0];
    if (!row) return null;
    if (row.email && adminEmails.includes(row.email.toLowerCase())) {
      return 'admin' as AppRole;
    }
    return row.role === 'admin' ? ('admin' as AppRole) : ('user' as AppRole);
  }, null);

  return dbRole || 'user';
}

export async function authenticateRequest(req: NextRequest): Promise<{
  actor: AuthenticatedActor | null;
  forbiddenMismatch?: boolean;
}> {
  const claimedUidHeader = req.headers.get('x-user-id')?.trim();
  const authHeader = req.headers.get('authorization');

  // 1. Verify Bearer JWT cryptographically via Supabase Auth
  if (authHeader && authHeader.startsWith('Bearer ')) {
    const token = authHeader.slice('Bearer '.length).trim();
    if (token) {
      try {
        const { url, key } = getSupabaseConfig();
        if (url && key) {
          const cookieStore = await cookies();
          const supabase = createServerClient(url, key, {
            cookies: {
              getAll() {
                return cookieStore.getAll();
              },
              setAll() {},
            },
          });
          const {
            data: { user },
          } = await supabase.auth.getUser(token);
          if (user?.id) {
            if (claimedUidHeader && claimedUidHeader !== user.id) {
              return { actor: null, forbiddenMismatch: true };
            }
            const role = await resolveUserRole(user.id);
            return {
              actor: {
                uid: user.id,
                email: user.email || '',
                role,
                name: user.user_metadata?.full_name || '',
                picture: user.user_metadata?.avatar_url || '',
                token,
                authMethod: 'supabase_jwt',
              },
            };
          }
        }
      } catch {
        // Fall through to signed cookie verification
      }
    }
  }

  // 2. Verify signed HttpOnly session cookie (cm_session)
  const sessionCookie = req.cookies.get(SESSION_COOKIE_NAME)?.value;
  const verifiedSession = verifySessionToken(sessionCookie);
  if (verifiedSession) {
    if (claimedUidHeader && claimedUidHeader !== verifiedSession.uid) {
      return { actor: null, forbiddenMismatch: true };
    }
    const dbRole = await resolveUserRole(verifiedSession.uid);
    const effectiveRole: AppRole =
      dbRole === 'admin' || verifiedSession.role === 'admin' ? 'admin' : 'user';
    return {
      actor: {
        uid: verifiedSession.uid,
        email: verifiedSession.email,
        role: effectiveRole,
        name: verifiedSession.name,
        sid: verifiedSession.sid,
        deviceId: verifiedSession.deviceId,
        authMethod: 'signed_cookie',
      },
    };
  }

  // 3. Verify Supabase SSR cookie session (if present)
  try {
    const { url, key } = getSupabaseConfig();
    if (url && key) {
      const supabase = createServerClient(url, key, {
        cookies: {
          getAll() {
            return req.cookies.getAll();
          },
          setAll() {},
        },
      });
      const {
        data: { user },
      } = await supabase.auth.getUser();
      if (user?.id) {
        if (claimedUidHeader && claimedUidHeader !== user.id) {
          return { actor: null, forbiddenMismatch: true };
        }
        const role = await resolveUserRole(user.id);
        return {
          actor: {
            uid: user.id,
            email: user.email || '',
            role,
            name: user.user_metadata?.full_name || '',
            picture: user.user_metadata?.avatar_url || '',
            authMethod: 'supabase_jwt',
          },
        };
      }
    }
  } catch {
    // Ignore cookie verification failure
  }

  return { actor: null };
}

export async function requireAuth(
  req: NextRequest,
  resource: string
): Promise<{ ok: true; actor: AuthenticatedActor } | { ok: false; response: NextResponse }> {
  const csrf = verifyCsrfAndOrigin(req);
  if (!csrf.ok) {
    await logSecurityEvent({
      userUid: null,
      actorRole: 'anonymous',
      action: `csrf_blocked:${req.method}`,
      resource,
      status: 'denied',
      ipAddress: getClientIp(req),
      details: csrf.reason,
    });
    return {
      ok: false,
      response: NextResponse.json({ error: 'Forbidden: Cross-origin request blocked.' }, { status: 403 }),
    };
  }

  const { actor, forbiddenMismatch } = await authenticateRequest(req);
  if (forbiddenMismatch) {
    await logSecurityEvent({
      userUid: null,
      actorRole: 'anonymous',
      action: 'uid_spoof_attempt',
      resource,
      status: 'denied',
      ipAddress: getClientIp(req),
      details: 'x-user-id header mismatch with verified session',
    });
    return {
      ok: false,
      response: NextResponse.json({ error: 'Forbidden: Account identity mismatch.' }, { status: 403 }),
    };
  }

  if (!actor) {
    return {
      ok: false,
      response: NextResponse.json({ error: 'Unauthorized: Valid authentication required.' }, { status: 401 }),
    };
  }

  return { ok: true, actor };
}

export async function requireRole(
  req: NextRequest,
  allowedRoles: AppRole[],
  resource: string
): Promise<{ ok: true; actor: AuthenticatedActor } | { ok: false; response: NextResponse }> {
  const auth = await requireAuth(req, resource);
  if (!auth.ok) return auth;

  if (!allowedRoles.includes(auth.actor.role)) {
    await logSecurityEvent({
      userUid: auth.actor.uid,
      actorRole: auth.actor.role,
      action: 'rbac_denied',
      resource,
      status: 'denied',
      ipAddress: getClientIp(req),
      details: `Required role: ${allowedRoles.join(',')}`,
    });
    return {
      ok: false,
      response: NextResponse.json({ error: 'Forbidden: Insufficient role permissions.' }, { status: 403 }),
    };
  }

  return auth;
}
