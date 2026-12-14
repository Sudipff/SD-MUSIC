import { NextResponse } from 'next/server';
import type { EmailOtpType } from '@supabase/supabase-js';
import { createClient } from '@/utils/supabase/server';

const ALLOWED_OTP_TYPES = new Set<EmailOtpType>([
  'recovery',
  'signup',
  'email',
  'magiclink',
  'invite',
  'email_change',
]);

function resolvePublicOrigin(request: Request): string {
  const url = new URL(request.url);
  const forwardedHostRaw = request.headers.get('x-forwarded-host')?.split(',')[0]?.trim() || '';
  const forwardedProtoRaw = request.headers.get('x-forwarded-proto')?.split(',')[0]?.trim().toLowerCase() || '';

  if (forwardedHostRaw && /^[a-zA-Z0-9.-]+(?::\d+)?$/.test(forwardedHostRaw)) {
    const isLocalHost =
      forwardedHostRaw.startsWith('localhost') ||
      forwardedHostRaw.startsWith('127.0.0.1') ||
      forwardedHostRaw.startsWith('0.0.0.0');
    const proto =
      forwardedProtoRaw === 'http' || forwardedProtoRaw === 'https'
        ? forwardedProtoRaw
        : isLocalHost
        ? 'http'
        : 'https';
    return `${proto}://${forwardedHostRaw}`;
  }

  return url.origin;
}

function sanitizeNextPath(rawNext: string | null, fallback: string): string {
  if (!rawNext) return fallback;
  const trimmed = rawNext.trim();
  // Strictly allow same-origin relative paths only (block protocol-relative //evil.com or backslashes)
  if (!trimmed.startsWith('/') || trimmed.startsWith('//') || trimmed.includes('\\') || /[\r\n]/.test(trimmed)) {
    return fallback;
  }
  return trimmed;
}

export async function GET(request: Request) {
  const { searchParams } = new URL(request.url);
  const publicOrigin = resolvePublicOrigin(request);

  const code = searchParams.get('code');
  const tokenHash = searchParams.get('token_hash');
  const rawType = (searchParams.get('type') || '').trim().toLowerCase();
  const isRecovery = rawType === 'recovery' || searchParams.get('next') === '/reset-password';
  const defaultNext = isRecovery ? '/reset-password' : '/';
  const next = sanitizeNextPath(searchParams.get('next'), defaultNext);

  const incomingError = searchParams.get('error') || searchParams.get('error_code');
  const incomingErrorDesc = searchParams.get('error_description');

  if (incomingError) {
    const errorTarget = isRecovery ? '/reset-password' : '/login';
    const params = new URLSearchParams();
    params.set('error', incomingError);
    if (incomingErrorDesc) {
      params.set('error_description', incomingErrorDesc);
    }
    return NextResponse.redirect(`${publicOrigin}${errorTarget}?${params.toString()}`);
  }

  // 1. Handle Token Hash verification (works reliably across different devices/browsers without PKCE verifier cookies)
  if (tokenHash && ALLOWED_OTP_TYPES.has(rawType as EmailOtpType)) {
    try {
      const supabase = await createClient();
      const { error } = await supabase.auth.verifyOtp({
        token_hash: tokenHash,
        type: rawType as EmailOtpType,
      });

      if (!error) {
        if (rawType === 'recovery') {
          return NextResponse.redirect(`${publicOrigin}/reset-password?verified=1`);
        }
        if (rawType === 'signup' || rawType === 'email') {
          const target = next === '/' ? '/login?confirmed=1' : next;
          return NextResponse.redirect(`${publicOrigin}${target}`);
        }
        return NextResponse.redirect(`${publicOrigin}${next}`);
      }

      const errorTarget = isRecovery ? '/reset-password' : '/login';
      const params = new URLSearchParams({
        error: error.code || 'otp_verification_failed',
        error_description: error.message || 'This email link is invalid or has expired. Please request a new one.',
      });
      return NextResponse.redirect(`${publicOrigin}${errorTarget}?${params.toString()}`);
    } catch (err: any) {
      console.error('Auth callback token_hash verification error:', err);
      const errorTarget = isRecovery ? '/reset-password' : '/login';
      const params = new URLSearchParams({
        error: 'otp_verification_failed',
        error_description: 'Could not verify the email link. Please request a new link and try again.',
      });
      return NextResponse.redirect(`${publicOrigin}${errorTarget}?${params.toString()}`);
    }
  }

  // 2. Handle PKCE Authorization Code exchange
  if (code) {
    try {
      const supabase = await createClient();
      const { error } = await supabase.auth.exchangeCodeForSession(code);
      if (!error) {
        const destination = isRecovery ? '/reset-password?verified=1' : next;
        return NextResponse.redirect(`${publicOrigin}${destination}`);
      }

      const errorTarget = isRecovery ? '/reset-password' : '/login';
      const isPkceVerifierMissing =
        (error.message || '').toLowerCase().includes('code verifier') ||
        (error.message || '').toLowerCase().includes('non-empty');
      const friendlyMessage = isPkceVerifierMissing
        ? 'Please open the email link in the same browser where you requested it, or request a new reset link.'
        : error.message || 'This authentication link is invalid or has expired. Please request a new one.';

      const params = new URLSearchParams({
        error: isPkceVerifierMissing ? 'pkce_verifier_missing' : error.code || 'code_exchange_failed',
        error_description: friendlyMessage,
      });
      return NextResponse.redirect(`${publicOrigin}${errorTarget}?${params.toString()}`);
    } catch (err) {
      console.error('Auth callback code exchange error:', err);
      const errorTarget = isRecovery ? '/reset-password' : '/login';
      const params = new URLSearchParams({
        error: 'code_exchange_failed',
        error_description: 'Could not complete authentication. Please request a new link and try again.',
      });
      return NextResponse.redirect(`${publicOrigin}${errorTarget}?${params.toString()}`);
    }
  }

  // 3. Fallback if recovery path was requested without query tokens (e.g., hash fragment preserved on client)
  if (isRecovery) {
    return NextResponse.redirect(`${publicOrigin}/reset-password`);
  }

  return NextResponse.redirect(`${publicOrigin}${next}`);
}
