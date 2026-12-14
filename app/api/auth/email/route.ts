import { NextRequest, NextResponse } from 'next/server';
import {
  findStoredUserByEmail,
  upsertStoredUser,
  verifyPasswordScrypt,
  StoredEmailUser,
} from '@/lib/emailAuthStore';
import {
  attachSessionCookie,
  buildRateLimitHeaders,
  checkLoginLockout,
  checkRateLimit,
  clearFailedLoginAttempts,
  getClientIp,
  recordFailedLoginAttempt,
  verifyCsrfAndOrigin,
} from '@/lib/security';
import { sanitizeEmail, sanitizePlainText, validatePasswordInput } from '@/lib/validation';
import { verifyOrDecodeToken } from '@/lib/auth-helper';
import { logSecurityEvent } from '@/lib/auditLog';
import { sanitizeDeviceId } from '@/lib/deviceSession';
import { registerOrHeartbeatDeviceSession } from '@/lib/sessionStore';

export const dynamic = 'force-dynamic';

const LOGIN_IP_MAX_ATTEMPTS = 10;
const LOGIN_IP_WINDOW_MS = 15 * 60_000; // 15 minutes

function toClientUser(u: StoredEmailUser) {
  return {
    id: u.uid,
    email: u.email,
    role: u.role,
    user_metadata: {
      full_name: u.displayName || u.email.split('@')[0],
      avatar_url: u.photoURL || '',
      role: u.role,
    },
    app_metadata: { provider: 'email', role: u.role },
    is_anonymous: false,
    aud: 'authenticated',
    created_at: u.createdAt,
  };
}

export async function POST(req: NextRequest) {
  const ip = getClientIp(req);

  try {
    const csrf = verifyCsrfAndOrigin(req);
    if (!csrf.ok) {
      await logSecurityEvent({
        userUid: null,
        actorRole: 'anonymous',
        action: 'auth_csrf_blocked',
        resource: 'api/auth/email',
        status: 'denied',
        ipAddress: ip,
        details: csrf.reason,
      });
      return NextResponse.json({ error: 'Forbidden: Cross-origin request rejected.' }, { status: 403 });
    }

    const body = await req.json().catch(() => null);
    if (!body || typeof body !== 'object') {
      return NextResponse.json({ error: 'Invalid JSON body.' }, { status: 400 });
    }

    const {
      action,
      email,
      password,
      displayName,
      supabaseAccessToken,
      forceSync,
      deviceId: rawDeviceId,
    } = body as Record<string, unknown>;

    const cleanEmail = sanitizeEmail(email);
    const cleanDeviceId = sanitizeDeviceId(rawDeviceId || req.headers.get('x-device-id'));
    const userAgent = req.headers.get('user-agent');
    const supabaseTokenStr =
      typeof supabaseAccessToken === 'string' && supabaseAccessToken.trim()
        ? supabaseAccessToken.trim()
        : undefined;

    const bindDeviceSession = async (
      res: NextResponse,
      actor: { uid: string; email: string; role: 'user' | 'admin'; name?: string }
    ) => {
      let sid: string | undefined;
      if (cleanDeviceId) {
        const reg = await registerOrHeartbeatDeviceSession({
          uid: actor.uid,
          deviceId: cleanDeviceId,
          mode: 'login',
          userAgent,
          ipAddress: ip,
          accessToken: supabaseTokenStr,
        }).catch(() => null);
        sid = reg?.session?.id;
      }
      attachSessionCookie(res, req, {
        ...actor,
        sid,
        deviceId: cleanDeviceId || undefined,
      });
    };

    // Pre-verify Supabase JWT if caller is syncing an already-authenticated Supabase session
    // so successful post-login cookie syncs do not double-charge the brute-force rate limiter.
    let preVerifiedSupabaseUid: string | undefined;
    const isVerifiedSyncAttempt =
      Boolean(forceSync) &&
      (action === 'signin' || action === 'signup') &&
      typeof supabaseAccessToken === 'string' &&
      supabaseAccessToken.trim().length > 0 &&
      Boolean(cleanEmail);

    if (isVerifiedSyncAttempt) {
      const verified = await verifyOrDecodeToken((supabaseAccessToken as string).trim());
      if (verified && verified.email?.toLowerCase() === cleanEmail) {
        preVerifiedSupabaseUid = verified.uid;
      }
    }

    // 1. Check existing brute-force lockout for IP / account before processing
    const lockout = checkLoginLockout(ip, cleanEmail || undefined);
    if (lockout.locked && !preVerifiedSupabaseUid) {
      await logSecurityEvent({
        userUid: null,
        actorRole: 'anonymous',
        action: 'auth_brute_force_locked',
        resource: 'api/auth/email',
        status: 'denied',
        ipAddress: ip,
        details: `Login temporarily locked (${lockout.retryAfterSeconds}s remaining)`,
      });
      return NextResponse.json(
        {
          error: `Too many failed login attempts. Please wait ${Math.ceil(
            lockout.retryAfterSeconds / 60
          )} minute(s) before trying again.`,
          retryAfterSeconds: lockout.retryAfterSeconds,
        },
        {
          status: 429,
          headers: buildRateLimitHeaders(LOGIN_IP_MAX_ATTEMPTS, 0, lockout.resetAt),
        }
      );
    }

    // 2. Enforce strict IP-based sliding window rate limit on auth actions
    let rateHeaders: Record<string, string> = {};
    if (!preVerifiedSupabaseUid) {
      const rate = checkRateLimit(`auth:ip:${ip}`, LOGIN_IP_MAX_ATTEMPTS, LOGIN_IP_WINDOW_MS);
      rateHeaders = buildRateLimitHeaders(rate.limit, rate.remaining, rate.resetAt);
      if (!rate.allowed) {
        await logSecurityEvent({
          userUid: null,
          actorRole: 'anonymous',
          action: 'auth_rate_limited',
          resource: 'api/auth/email',
          status: 'denied',
          ipAddress: ip,
          details: 'Too many authentication attempts from IP',
        });
        return NextResponse.json(
          { error: 'Too many authentication attempts. Please wait a few minutes and try again.' },
          { status: 429, headers: rateHeaders }
        );
      }
    }

    if (!cleanEmail) {
      return NextResponse.json(
        { error: 'Please enter a valid email address.' },
        { status: 400, headers: rateHeaders }
      );
    }

    // 3. Per-email rate limit to prevent distributed credential stuffing across multiple IPs
    if (!preVerifiedSupabaseUid) {
      const emailRate = checkRateLimit(
        `auth:email:${cleanEmail}`,
        LOGIN_IP_MAX_ATTEMPTS,
        LOGIN_IP_WINDOW_MS
      );
      if (!emailRate.allowed) {
        await logSecurityEvent({
          userUid: null,
          actorRole: 'anonymous',
          action: 'auth_email_rate_limited',
          resource: 'api/auth/email',
          status: 'denied',
          ipAddress: ip,
          details: 'Too many login attempts for account',
        });
        return NextResponse.json(
          { error: 'Too many login attempts for this account. Please try again later.' },
          {
            status: 429,
            headers: buildRateLimitHeaders(emailRate.limit, 0, emailRate.resetAt),
          }
        );
      }
    }

    // Lightweight pre-login rate-limit check for client-initiated Supabase sign-in
    if (action === 'login_gate') {
      return NextResponse.json({ allowed: true }, { headers: rateHeaders });
    }

    const cleanDisplayName = sanitizePlainText(displayName, 80);
    const existing = await findStoredUserByEmail(cleanEmail);

    if (action === 'forgot_password') {
      await logSecurityEvent({
        userUid: existing?.uid || null,
        actorRole: existing?.role || 'anonymous',
        action: 'auth_forgot_password_requested',
        resource: 'api/auth/email',
        status: 'success',
        ipAddress: ip,
        details: 'Password reset requested via email flow',
      });
      return NextResponse.json(
        {
          success: true,
          message: 'If an account matches this email, recovery instructions have been initialized.',
        },
        { headers: rateHeaders }
      );
    }

    const pwCheck = validatePasswordInput(password);
    if (!pwCheck.valid) {
      return NextResponse.json({ error: pwCheck.error }, { status: 400, headers: rateHeaders });
    }
    const rawPassword = password as string;

    // Cryptographically verify Supabase JWT if caller claims an authenticated Supabase session sync.
    // NEVER trust an unverified client-supplied supabaseUid.
    let verifiedSupabaseUid: string | undefined = preVerifiedSupabaseUid;
    if (!verifiedSupabaseUid && typeof supabaseAccessToken === 'string' && supabaseAccessToken.trim()) {
      const verified = await verifyOrDecodeToken(supabaseAccessToken.trim());
      if (verified && verified.email?.toLowerCase() === cleanEmail) {
        verifiedSupabaseUid = verified.uid;
      }
    }

    if (action === 'signup') {
      if (existing && existing.passwordHash && !(forceSync && verifiedSupabaseUid)) {
        if (verifyPasswordScrypt(rawPassword, existing.passwordHash)) {
          clearFailedLoginAttempts(ip, cleanEmail);
          const res = NextResponse.json(
            {
              success: true,
              signedIn: true,
              user: toClientUser(existing),
            },
            { headers: rateHeaders }
          );
          await bindDeviceSession(res, {
            uid: existing.uid,
            email: existing.email,
            role: existing.role,
            name: existing.displayName,
          });
          await logSecurityEvent({
            userUid: existing.uid,
            actorRole: existing.role,
            action: 'auth_signin',
            resource: 'api/auth/email',
            status: 'success',
            ipAddress: ip,
            details: 'Signed in with matching credentials on signup',
          });
          return res;
        }

        const failStatus = recordFailedLoginAttempt(ip, cleanEmail);
        await logSecurityEvent({
          userUid: existing.uid,
          actorRole: existing.role,
          action: 'auth_signup_conflict',
          resource: 'api/auth/email',
          status: 'denied',
          ipAddress: ip,
          details: 'Duplicate email signup with non-matching password',
        });
        return NextResponse.json(
          {
            success: false,
            alreadyExists: true,
            error:
              'An account with this email already exists. Please sign in with your password, or use "Forgot Password?" to reset it.',
          },
          {
            status: failStatus.locked ? 429 : 409,
            headers: failStatus.locked
              ? buildRateLimitHeaders(LOGIN_IP_MAX_ATTEMPTS, 0, failStatus.resetAt)
              : rateHeaders,
          }
        );
      }

      const saved = await upsertStoredUser({
        email: cleanEmail,
        password: rawPassword,
        displayName: cleanDisplayName || undefined,
        uid: verifiedSupabaseUid,
      });

      clearFailedLoginAttempts(ip, cleanEmail);
      const res = NextResponse.json(
        {
          success: true,
          signedIn: true,
          user: toClientUser(saved),
        },
        { headers: rateHeaders }
      );
      await bindDeviceSession(res, {
        uid: saved.uid,
        email: saved.email,
        role: saved.role,
        name: saved.displayName,
      });
      await logSecurityEvent({
        userUid: saved.uid,
        actorRole: saved.role,
        action: 'auth_signup',
        resource: 'api/auth/email',
        status: 'success',
        ipAddress: ip,
        details: 'Account registered with scrypt hash & signed HttpOnly session',
      });
      return res;
    }

    if (action === 'signin') {
      if (existing && existing.passwordHash) {
        if (forceSync && verifiedSupabaseUid) {
          clearFailedLoginAttempts(ip, cleanEmail);
          const updated = await upsertStoredUser({
            email: cleanEmail,
            password: rawPassword,
            displayName: cleanDisplayName || undefined,
            uid: verifiedSupabaseUid,
          });
          const res = NextResponse.json(
            {
              success: true,
              user: toClientUser(updated),
            },
            { headers: rateHeaders }
          );
          await bindDeviceSession(res, {
            uid: updated.uid,
            email: updated.email,
            role: updated.role,
            name: updated.displayName,
          });
          await logSecurityEvent({
            userUid: updated.uid,
            actorRole: updated.role,
            action: 'auth_signin_supabase_sync',
            resource: 'api/auth/email',
            status: 'success',
            ipAddress: ip,
            details: 'Verified Supabase session synced to signed cookie',
          });
          return res;
        }

        const isValid = verifyPasswordScrypt(rawPassword, existing.passwordHash);
        if (!isValid) {
          const failStatus = recordFailedLoginAttempt(ip, cleanEmail);
          await logSecurityEvent({
            userUid: existing.uid,
            actorRole: existing.role,
            action: failStatus.locked ? 'auth_brute_force_locked' : 'auth_signin_failed',
            resource: 'api/auth/email',
            status: 'denied',
            ipAddress: ip,
            details: failStatus.locked
              ? `Account locked after ${failStatus.failures} failed attempts`
              : 'Invalid password attempt',
          });
          if (failStatus.locked) {
            return NextResponse.json(
              {
                success: false,
                error: `Too many failed login attempts. Please wait ${Math.ceil(
                  failStatus.retryAfterSeconds / 60
                )} minute(s) before trying again.`,
                retryAfterSeconds: failStatus.retryAfterSeconds,
              },
              {
                status: 429,
                headers: buildRateLimitHeaders(LOGIN_IP_MAX_ATTEMPTS, 0, failStatus.resetAt),
              }
            );
          }
          return NextResponse.json(
            {
              success: false,
              error:
                'Invalid email or password. Please check your credentials or use "Forgot Password?" to reset it.',
            },
            { status: 401, headers: rateHeaders }
          );
        }

        clearFailedLoginAttempts(ip, cleanEmail);
        const res = NextResponse.json(
          {
            success: true,
            user: toClientUser(existing),
          },
          { headers: rateHeaders }
        );
        await bindDeviceSession(res, {
          uid: existing.uid,
          email: existing.email,
          role: existing.role,
          name: existing.displayName,
        });
        await logSecurityEvent({
          userUid: existing.uid,
          actorRole: existing.role,
          action: 'auth_signin',
          resource: 'api/auth/email',
          status: 'success',
          ipAddress: ip,
          details: 'Email login succeeded with signed HttpOnly session',
        });
        return res;
      }

      // Only initialize a missing local record if caller proved authentication via Supabase JWT
      if (verifiedSupabaseUid) {
        clearFailedLoginAttempts(ip, cleanEmail);
        const initialized = await upsertStoredUser({
          email: cleanEmail,
          password: rawPassword,
          displayName: cleanDisplayName || undefined,
          uid: verifiedSupabaseUid,
        });
        const res = NextResponse.json(
          {
            success: true,
            user: toClientUser(initialized),
          },
          { headers: rateHeaders }
        );
        await bindDeviceSession(res, {
          uid: initialized.uid,
          email: initialized.email,
          role: initialized.role,
          name: initialized.displayName,
        });
        await logSecurityEvent({
          userUid: initialized.uid,
          actorRole: initialized.role,
          action: 'auth_signin_supabase_init',
          resource: 'api/auth/email',
          status: 'success',
          ipAddress: ip,
          details: 'Verified Supabase user initialized in local store',
        });
        return res;
      }

      const failStatus = recordFailedLoginAttempt(ip, cleanEmail);
      await logSecurityEvent({
        userUid: null,
        actorRole: 'anonymous',
        action: failStatus.locked ? 'auth_brute_force_locked' : 'auth_signin_failed',
        resource: 'api/auth/email',
        status: 'denied',
        ipAddress: ip,
        details: 'Unknown account sign-in attempt',
      });

      if (failStatus.locked) {
        return NextResponse.json(
          {
            success: false,
            error: `Too many failed login attempts. Please wait ${Math.ceil(
              failStatus.retryAfterSeconds / 60
            )} minute(s) before trying again.`,
            retryAfterSeconds: failStatus.retryAfterSeconds,
          },
          {
            status: 429,
            headers: buildRateLimitHeaders(LOGIN_IP_MAX_ATTEMPTS, 0, failStatus.resetAt),
          }
        );
      }

      return NextResponse.json(
        {
          success: false,
          error: 'Invalid email or password. Please check your credentials or sign up first.',
        },
        { status: 401, headers: rateHeaders }
      );
    }

    return NextResponse.json({ error: 'Invalid auth action.' }, { status: 400, headers: rateHeaders });
  } catch {
    return NextResponse.json(
      { error: 'Authentication service failed. Please try again.' },
      { status: 500 }
    );
  }
}
