import { NextRequest, NextResponse } from 'next/server';
import {
  assertOwnerMatch,
  buildRateLimitHeaders,
  checkRateLimit,
  clearSessionCookie,
  getClientIp,
  requireAuth,
} from '@/lib/security';
import { deleteAllUserAccountData } from '@/lib/db/users';
import { getSecurityAuditLogs, logSecurityEvent } from '@/lib/auditLog';
import { listActiveDeviceSessions } from '@/lib/sessionStore';

export const dynamic = 'force-dynamic';

/**
 * GDPR / Data Privacy Export (Right of Access / Portability)
 */
export async function GET(req: NextRequest) {
  const ip = getClientIp(req);
  const auth = await requireAuth(req, 'api/privacy');
  if (!auth.ok) return auth.response;

  const ownerErr = await assertOwnerMatch(
    req,
    auth.actor,
    req.nextUrl.searchParams.get('userId') ?? req.nextUrl.searchParams.get('user_id'),
    'api/privacy'
  );
  if (ownerErr) return ownerErr;

  const rate = checkRateLimit(`privacy:export:${auth.actor.uid}`, 10, 15 * 60_000);
  if (!rate.allowed) {
    return NextResponse.json(
      { error: 'Too many export requests. Please try again later.' },
      { status: 429, headers: buildRateLimitHeaders(rate.limit, 0, rate.resetAt) }
    );
  }

  const [auditLogs, sessionsData] = await Promise.all([
    getSecurityAuditLogs({
      userUid: auth.actor.uid,
      isAdmin: false,
      limit: 100,
    }),
    listActiveDeviceSessions({
      uid: auth.actor.uid,
      accessToken: auth.actor.token,
    }).catch(() => ({ sessions: [] })),
  ]);

  await logSecurityEvent({
    userUid: auth.actor.uid,
    actorRole: auth.actor.role,
    action: 'privacy_data_export',
    resource: 'api/privacy',
    status: 'success',
    ipAddress: ip,
    details: 'User exported SD MUSIC account privacy archive',
  });

  return NextResponse.json(
    {
      exportedAt: new Date().toISOString(),
      account: {
        uid: auth.actor.uid,
        email: auth.actor.email,
        role: auth.actor.role,
      },
      data: {
        activeDeviceSessions: sessionsData.sessions,
        securityAuditLogs: auditLogs,
      },
    },
    {
      headers: {
        'Content-Disposition': 'attachment; filename="sd-music-privacy-export.json"',
        'Cache-Control': 'no-store',
      },
    }
  );
}

/**
 * GDPR / Data Privacy Erasure (Right to be Forgotten)
 */
export async function DELETE(req: NextRequest) {
  const ip = getClientIp(req);
  const auth = await requireAuth(req, 'api/privacy');
  if (!auth.ok) return auth.response;

  const ownerErr = await assertOwnerMatch(
    req,
    auth.actor,
    req.nextUrl.searchParams.get('userId') ?? req.nextUrl.searchParams.get('user_id'),
    'api/privacy'
  );
  if (ownerErr) return ownerErr;

  const rate = checkRateLimit(`privacy:delete:${auth.actor.uid}`, 5, 15 * 60_000);
  if (!rate.allowed) {
    return NextResponse.json(
      { error: 'Too many account erasure requests. Please wait and try again.' },
      { status: 429, headers: buildRateLimitHeaders(rate.limit, 0, rate.resetAt) }
    );
  }

  await logSecurityEvent({
    userUid: auth.actor.uid,
    actorRole: auth.actor.role,
    action: 'privacy_account_erased',
    resource: 'api/privacy',
    status: 'success',
    ipAddress: ip,
    details: 'User requested permanent account & data deletion',
  });

  const deleted = await deleteAllUserAccountData(
    auth.actor.uid,
    auth.actor.email,
    auth.actor.token
  );

  const res = NextResponse.json({
    success: deleted,
    message: deleted
      ? 'All server-side user account data and sessions have been permanently erased.'
      : 'Data erasure completed with warnings.',
  });
  clearSessionCookie(res, req);
  return res;
}
