import { NextRequest, NextResponse } from 'next/server';
import {
  authenticateRequest,
  buildRateLimitHeaders,
  checkRateLimit,
  clearSessionCookie,
  getClientIp,
  verifyCsrfAndOrigin,
} from '@/lib/security';
import { logSecurityEvent } from '@/lib/auditLog';
import { sanitizeDeviceId } from '@/lib/deviceSession';
import { revokeSingleDeviceSession } from '@/lib/sessionStore';

export const dynamic = 'force-dynamic';

export async function POST(req: NextRequest) {
  const csrf = verifyCsrfAndOrigin(req);
  if (!csrf.ok) {
    return NextResponse.json({ error: 'Forbidden' }, { status: 403 });
  }

  const ip = getClientIp(req);
  const rate = checkRateLimit(`auth:logout:${ip}`, 30, 5 * 60_000);
  if (!rate.allowed) {
    return NextResponse.json(
      { error: 'Too many requests.' },
      { status: 429, headers: buildRateLimitHeaders(rate.limit, 0, rate.resetAt) }
    );
  }

  const body = await req.json().catch(() => null);
  const requestedDeviceId = sanitizeDeviceId(
    (body && typeof body === 'object' ? (body as Record<string, unknown>).deviceId : null) ||
      req.headers.get('x-device-id')
  );

  const { actor } = await authenticateRequest(req);
  const res = NextResponse.json({ success: true });
  clearSessionCookie(res, req);

  if (actor) {
    const targetDeviceId = requestedDeviceId || actor.deviceId || null;
    if (targetDeviceId || actor.sid) {
      await revokeSingleDeviceSession({
        uid: actor.uid,
        sessionId: actor.sid,
        deviceId: targetDeviceId,
        accessToken: actor.token,
      }).catch(() => {});
    }

    await logSecurityEvent({
      userUid: actor.uid,
      actorRole: actor.role,
      action: 'auth_logout',
      resource: 'api/auth/logout',
      status: 'success',
      ipAddress: getClientIp(req),
      details: targetDeviceId
        ? 'Local device session revoked and cookie cleared on sign-out'
        : 'Session cookie cleared on sign-out',
    });
  }

  return res;
}

