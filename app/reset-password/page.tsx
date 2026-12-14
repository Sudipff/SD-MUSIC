'use client';

import React, { useState, useEffect, useMemo, useRef, Suspense } from 'react';
import Link from 'next/link';
import { useRouter, useSearchParams } from 'next/navigation';
import {
  Lock,
  Eye,
  EyeOff,
  CheckCircle2,
  AlertCircle,
  KeyRound,
  ArrowLeft,
  Check,
  ShieldCheck,
  RefreshCw,
} from 'lucide-react';
import styles from './ResetPassword.module.css';
import { createClient } from '@/utils/supabase/client';
import { UI_INPUT_LIMITS, clampChars, handleClampedPaste } from '@/lib/inputLimits';
import { showNotification } from '@/lib/notifications';

function ResetPasswordFormContent() {
  const router = useRouter();
  const searchParams = useSearchParams();

  // Form input states
  const [newPassword, setNewPassword] = useState('');
  const [confirmPassword, setConfirmPassword] = useState('');
  const [showNewPassword, setShowNewPassword] = useState(false);
  const [showConfirmPassword, setShowConfirmPassword] = useState(false);

  // Interaction states
  const [isSubmitted, setIsSubmitted] = useState(false);
  const [loading, setLoading] = useState(false);
  const [verifyingLink, setVerifyingLink] = useState(true);
  const [apiError, setApiError] = useState<string | null>(null);
  const [linkError, setLinkError] = useState<string | null>(null);
  const [successMessage, setSuccessMessage] = useState<string | null>(null);
  const [countdown, setCountdown] = useState(5);

  // Recovery link token / session detection
  const [recoveryToken, setRecoveryToken] = useState<string>('');
  const [userEmail, setUserEmail] = useState<string>('');
  const [hasValidSession, setHasValidSession] = useState(false);

  const supabase = useMemo(() => createClient(), []);
  const processedRecoveryRef = useRef(false);

  useEffect(() => {
    if (!apiError) return;
    showNotification({
      id: 'reset-pw-error',
      message: apiError,
      type: 'error',
    });
  }, [apiError]);

  // Safely resolve recovery token / PKCE code / token_hash / hash fragment ONCE without double-exchange loops
  useEffect(() => {
    let isMounted = true;

    const cleanUrlBar = () => {
      if (typeof window === 'undefined') return;
      try {
        window.history.replaceState({}, document.title, '/reset-password');
      } catch {
        // Ignore history restrictions in embedded sandboxes
      }
    };

    const resolveRecoverySession = async () => {
      if (processedRecoveryRef.current) return;
      processedRecoveryRef.current = true;

      try {
        const hashStr = typeof window !== 'undefined' ? window.location.hash || '' : '';
        const hashParams = new URLSearchParams(hashStr.replace(/^#/, ''));

        const queryError = searchParams.get('error') || searchParams.get('error_code') || hashParams.get('error') || hashParams.get('error_code');
        const queryErrorDesc = searchParams.get('error_description') || hashParams.get('error_description');

        if (queryError) {
          if (isMounted) {
            const friendly =
              queryError === 'otp_expired' || (queryErrorDesc || '').toLowerCase().includes('expired')
                ? 'This password reset link has expired or has already been used. Please request a new reset link.'
                : queryErrorDesc || 'This password reset link is invalid. Please request a new reset link.';
            setLinkError(friendly);
            setVerifyingLink(false);
          }
          cleanUrlBar();
          return;
        }

        const queryEmail = searchParams.get('email') || '';
        if (queryEmail && isMounted) {
          setUserEmail(queryEmail);
        }

        const tokenHash = searchParams.get('token_hash') || '';
        const queryType = (searchParams.get('type') || 'recovery').toLowerCase();
        const queryCode = searchParams.get('code') || '';
        const hashAccessToken = hashParams.get('access_token') || '';
        const hashRefreshToken = hashParams.get('refresh_token') || '';

        // 1. Token Hash flow (cross-device / cross-browser safe)
        if (tokenHash) {
          const { data, error } = await supabase.auth.verifyOtp({
            token_hash: tokenHash,
            type: queryType === 'email' ? 'email' : 'recovery',
          });
          cleanUrlBar();
          if (!isMounted) return;
          if (!error && data?.session) {
            setHasValidSession(true);
            setRecoveryToken(data.session.access_token);
            if (data.session.user?.email) setUserEmail(data.session.user.email);
            setVerifyingLink(false);
            return;
          }
          setLinkError(
            error?.message ||
              'This password reset link is invalid or has expired. Please request a new reset link.'
          );
          setVerifyingLink(false);
          return;
        }

        // 2. Implicit hash fragment flow (#access_token=...&refresh_token=...)
        if (hashAccessToken) {
          const { data, error } = await supabase.auth.setSession({
            access_token: hashAccessToken,
            refresh_token: hashRefreshToken,
          });
          cleanUrlBar();
          if (!isMounted) return;
          if (!error && data?.session) {
            setHasValidSession(true);
            setRecoveryToken(data.session.access_token);
            if (data.session.user?.email) setUserEmail(data.session.user.email);
            setVerifyingLink(false);
            return;
          }
          setLinkError(
            error?.message ||
              'Could not verify your recovery session. Please request a new password reset link.'
          );
          setVerifyingLink(false);
          return;
        }

        // 3. Check if SSR callback (/auth/callback) or createBrowserClient already established a valid session
        const { data: initialSessionData } = await supabase.auth.getSession();
        if (initialSessionData?.session) {
          if (queryCode || searchParams.get('verified')) {
            cleanUrlBar();
          }
          if (!isMounted) return;
          setHasValidSession(true);
          setRecoveryToken(initialSessionData.session.access_token);
          if (initialSessionData.session.user?.email) {
            setUserEmail(initialSessionData.session.user.email);
          }
          setVerifyingLink(false);
          return;
        }

        // 4. PKCE authorization code exchange (only if no session was already established above)
        if (queryCode) {
          const { data, error } = await supabase.auth.exchangeCodeForSession(queryCode);
          cleanUrlBar();
          if (!isMounted) return;
          if (!error && data?.session) {
            setHasValidSession(true);
            setRecoveryToken(data.session.access_token);
            if (data.session.user?.email) setUserEmail(data.session.user.email);
            setVerifyingLink(false);
            return;
          }

          // Re-check session once in case createBrowserClient finished auto-exchanging the same code concurrently
          const { data: retrySession } = await supabase.auth.getSession();
          if (!isMounted) return;
          if (retrySession?.session) {
            setHasValidSession(true);
            setRecoveryToken(retrySession.session.access_token);
            if (retrySession.session.user?.email) setUserEmail(retrySession.session.user.email);
            setVerifyingLink(false);
            return;
          }

          const isVerifierMissing =
            (error?.message || '').toLowerCase().includes('code verifier') ||
            (error?.message || '').toLowerCase().includes('non-empty');
          setLinkError(
            isVerifierMissing
              ? 'Please open the password reset link in the same browser where you requested it, or request a new reset link.'
              : error?.message ||
                  'This password reset link is invalid or has expired. Please request a new reset link.'
          );
          setVerifyingLink(false);
          return;
        }

        // 5. No tokens in URL and no active session
        if (isMounted) {
          setLinkError(
            'No active password recovery session was found. Please open the link from your reset email or request a new reset link.'
          );
          setVerifyingLink(false);
        }
      } catch (err: any) {
        if (isMounted) {
          setLinkError(
            err?.message || 'Could not verify your recovery link. Please request a new reset link.'
          );
          setVerifyingLink(false);
        }
      }
    };

    const {
      data: { subscription },
    } = supabase.auth.onAuthStateChange((event, session) => {
      if (!isMounted) return;
      if ((event === 'PASSWORD_RECOVERY' || event === 'SIGNED_IN') && session?.access_token) {
        setHasValidSession(true);
        setLinkError(null);
        setRecoveryToken(session.access_token);
        if (session.user?.email) {
          setUserEmail(session.user.email);
        }
        setVerifyingLink(false);
      }
    });

    void resolveRecoverySession();

    return () => {
      isMounted = false;
      subscription.unsubscribe();
    };
  }, [searchParams, supabase]);

  // Validation rules
  const validation = useMemo(() => {
    const minLength = newPassword.length >= 8;
    const hasUpper = /[A-Z]/.test(newPassword);
    const hasLower = /[a-z]/.test(newPassword);
    const hasNumber = /[0-9]/.test(newPassword);
    const hasSpecial = /[!@#$%^&*(),.?":{}|<>]/.test(newPassword);
    const passwordsMatch = newPassword.length > 0 && newPassword === confirmPassword;

    let score = 0;
    if (newPassword.length >= 8) score += 1;
    if (hasUpper && hasLower) score += 1;
    if (hasNumber) score += 1;
    if (hasSpecial) score += 1;

    let strengthLabel = 'Too Weak';
    let strengthColor = '#ef4444';

    if (score === 1) {
      strengthLabel = 'Weak';
      strengthColor = '#f97316';
    } else if (score === 2) {
      strengthLabel = 'Fair';
      strengthColor = '#eab308';
    } else if (score === 3) {
      strengthLabel = 'Good';
      strengthColor = '#3b82f6';
    } else if (score === 4) {
      strengthLabel = 'Strong';
      strengthColor = '#10b981';
    }

    const isValid = minLength && hasUpper && hasLower && (hasNumber || hasSpecial) && passwordsMatch;

    return {
      minLength,
      hasUpper,
      hasLower,
      hasNumber,
      hasSpecial,
      passwordsMatch,
      score,
      strengthLabel,
      strengthColor,
      isValid,
    };
  }, [newPassword, confirmPassword]);

  const navigateToLoginAfterReset = async () => {
    try {
      if (typeof window !== 'undefined') {
        localStorage.removeItem('retail_calc_auth_user');
      }
      await Promise.allSettled([
        fetch('/api/auth/logout', { method: 'POST' }),
        supabase.auth.signOut({ scope: 'local' }),
      ]);
    } catch {
      // Ignore signout cleanup errors
    }
    router.push('/login?reset=success');
  };

  // Handle countdown redirection on success
  useEffect(() => {
    if (!successMessage) return;

    const timer = setInterval(() => {
      setCountdown((prev) => {
        if (prev <= 1) {
          clearInterval(timer);
          void navigateToLoginAfterReset();
          return 0;
        }
        return prev - 1;
      });
    }, 1000);

    return () => clearInterval(timer);
  }, [successMessage]); // eslint-disable-line react-hooks/exhaustive-deps

  // Form submission
  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setIsSubmitted(true);
    setApiError(null);

    if (!hasValidSession) {
      setApiError('Your password recovery session is missing or expired. Please request a new reset link.');
      return;
    }

    if (!validation.isValid) {
      return;
    }

    setLoading(true);

    try {
      let supabaseUpdated = false;
      let updateErrMsg = '';

      // 1. Update password directly in Supabase Auth using the verified recovery session
      try {
        const { data: updatedData, error: supabaseError } = await supabase.auth.updateUser({
          password: newPassword,
        });
        if (!supabaseError && updatedData?.user) {
          supabaseUpdated = true;
        } else if (supabaseError) {
          updateErrMsg = supabaseError.message;
        }
      } catch (authErr: any) {
        updateErrMsg = authErr?.message || '';
      }

      // 2. Sync password hash & audit event in backend API (and attempt admin update if configured)
      let activeToken = recoveryToken;
      try {
        const { data: { session } } = await supabase.auth.getSession();
        if (session?.access_token) {
          activeToken = session.access_token;
        }
      } catch {
        // Use existing recoveryToken
      }

      let serverAdminUpdated = false;
      try {
        const response = await fetch('/api/auth/reset-password', {
          method: 'POST',
          headers: {
            'Content-Type': 'application/json',
            ...(activeToken ? { Authorization: `Bearer ${activeToken}` } : {}),
          },
          body: JSON.stringify({
            newPassword,
            confirmPassword,
            token: activeToken,
            email: userEmail,
          }),
        });

        const data = await response.json().catch(() => ({}));
        if (response.ok && data?.supabaseAdminUpdated) {
          serverAdminUpdated = true;
        } else if (!response.ok && !supabaseUpdated) {
          throw new Error(data?.error || updateErrMsg || 'Failed to reset password. Please try again.');
        }
      } catch (backendErr: any) {
        if (!supabaseUpdated) {
          throw backendErr;
        }
      }

      // Do NOT report false success if Supabase Auth rejected the password update
      if (!supabaseUpdated && !serverAdminUpdated) {
        throw new Error(
          updateErrMsg ||
            'Could not update your password in Supabase Auth. Your recovery link may have expired — please request a new link.'
        );
      }

      setSuccessMessage(
        'Your password has been changed successfully! Redirecting to login...'
      );
    } catch (err: any) {
      setApiError(err?.message || 'An unexpected error occurred while resetting your password.');
    } finally {
      setLoading(false);
    }
  };

  return (
    <div className={styles.pageContainer}>
      <div className={styles.card}>
        {verifyingLink ? (
          <div className="flex flex-col items-center justify-center p-8 space-y-3 text-slate-600 text-center">
            <RefreshCw className="w-7 h-7 animate-spin text-blue-600" />
            <h1 className="text-lg font-bold text-slate-800">Verifying Recovery Link</h1>
            <p className="text-xs text-slate-500 max-w-xs">
              Please wait while we securely verify your password reset session...
            </p>
          </div>
        ) : successMessage ? (
          <div className={styles.successCard}>
            <div className={styles.successIconWrapper}>
              <CheckCircle2 className="w-8 h-8 text-emerald-500" />
            </div>
            <h1 className={styles.title}>Password Changed!</h1>
            <p className={styles.subtitle}>{successMessage}</p>
            <p className={styles.countdownText}>
              Redirecting to login in <strong>{countdown}</strong> seconds...
            </p>
            <button
              type="button"
              onClick={() => void navigateToLoginAfterReset()}
              className={styles.submitButton}
            >
              <span>Go to Login Now</span>
            </button>
          </div>
        ) : linkError && !hasValidSession ? (
          <div className={styles.successCard}>
            <div className="w-14 h-14 rounded-2xl bg-red-50 border border-red-200 flex items-center justify-center mx-auto mb-3 text-red-600">
              <AlertCircle className="w-7 h-7" />
            </div>
            <h1 className={styles.title}>Reset Link Unavailable</h1>
            <p className={styles.subtitle}>{linkError}</p>
            <div className="flex flex-col gap-2.5 w-full mt-4">
              <Link
                href="/login?tab=forgot_password"
                className={`${styles.submitButton} no-underline text-center`}
              >
                <span>Request New Reset Link</span>
              </Link>
              <Link
                href="/login"
                className={`${styles.backLink} inline-flex items-center justify-center gap-1.5 px-3.5 py-2.5 rounded-xl`}
              >
                <ArrowLeft className="w-3.5 h-3.5" />
                <span>Back to Login</span>
              </Link>
            </div>
          </div>
        ) : (
          <>
            <div className={styles.header}>
              <div className={styles.iconWrapper}>
                <KeyRound className="w-6 h-6" />
              </div>
              <h1 className={styles.title}>Set New Password</h1>
              {userEmail && (
                <p className={`${styles.subtitle} truncate max-w-full`}>
                  {userEmail}
                </p>
              )}
            </div>

            <form onSubmit={handleSubmit} className={styles.form} noValidate>
              {/* New Password Field */}
              <div className={styles.inputGroup}>
                <label htmlFor="new-password" className={styles.label}>
                  <span>New Password</span>
                  {isSubmitted && !validation.minLength && (
                    <span className={styles.errorMessage}>Min 8 characters</span>
                  )}
                </label>
                <div className={styles.inputWrapper}>
                  <Lock className={`w-4 h-4 ${styles.fieldIcon}`} />
                  <input
                    id="new-password"
                    name="newPassword"
                    type={showNewPassword ? 'text' : 'password'}
                    maxLength={UI_INPUT_LIMITS.passwordChars}
                    value={newPassword}
                    onChange={(e) => {
                      setNewPassword(clampChars(e.target.value, UI_INPUT_LIMITS.passwordChars));
                      if (apiError) setApiError(null);
                    }}
                    onPaste={(e) =>
                      handleClampedPaste(
                        e,
                        newPassword,
                        (raw) => clampChars(raw, UI_INPUT_LIMITS.passwordChars),
                        (next) => {
                          setNewPassword(next);
                          if (apiError) setApiError(null);
                        }
                      )
                    }
                    placeholder="Enter new password"
                    autoComplete="new-password"
                    disabled={loading}
                    className={`${styles.input} ${
                      isSubmitted && (!validation.minLength || !validation.hasUpper || !validation.hasLower)
                        ? styles.inputError
                        : ''
                    } ${newPassword.length >= 8 && validation.score >= 3 ? styles.inputSuccess : ''}`}
                  />
                  <button
                    type="button"
                    onClick={() => setShowNewPassword((prev) => !prev)}
                    className={styles.toggleButton}
                    aria-label={showNewPassword ? 'Hide password' : 'Show password'}
                  >
                    {showNewPassword ? <EyeOff className="w-4 h-4" /> : <Eye className="w-4 h-4" />}
                  </button>
                </div>

                {/* Real-time Strength Meter */}
                {newPassword.length > 0 && (
                  <div className={styles.strengthSection}>
                    <div className={styles.strengthHeader}>
                      <span>Password Strength</span>
                      <span
                        className={styles.strengthStatus}
                        style={{ color: validation.strengthColor }}
                      >
                        {validation.strengthLabel}
                      </span>
                    </div>
                    <div className={styles.meterBars}>
                      {[1, 2, 3, 4].map((step) => (
                        <div
                          key={step}
                          className={styles.meterSegment}
                          style={{
                            backgroundColor:
                              validation.score >= step ? validation.strengthColor : undefined,
                          }}
                        />
                      ))}
                    </div>
                  </div>
                )}
              </div>

              {/* Confirm Password Field */}
              <div className={styles.inputGroup}>
                <label htmlFor="confirm-password" className={styles.label}>
                  <span>Confirm Password</span>
                  {isSubmitted && confirmPassword.length > 0 && !validation.passwordsMatch && (
                    <span className={styles.errorMessage}>Passwords do not match</span>
                  )}
                </label>
                <div className={styles.inputWrapper}>
                  <ShieldCheck className={`w-4 h-4 ${styles.fieldIcon}`} />
                  <input
                    id="confirm-password"
                    name="confirmPassword"
                    type={showConfirmPassword ? 'text' : 'password'}
                    maxLength={UI_INPUT_LIMITS.passwordChars}
                    value={confirmPassword}
                    onChange={(e) => {
                      setConfirmPassword(clampChars(e.target.value, UI_INPUT_LIMITS.passwordChars));
                      if (apiError) setApiError(null);
                    }}
                    onPaste={(e) =>
                      handleClampedPaste(
                        e,
                        confirmPassword,
                        (raw) => clampChars(raw, UI_INPUT_LIMITS.passwordChars),
                        (next) => {
                          setConfirmPassword(next);
                          if (apiError) setApiError(null);
                        }
                      )
                    }
                    placeholder="Re-enter your new password"
                    autoComplete="new-password"
                    disabled={loading}
                    className={`${styles.input} ${
                      isSubmitted && (!confirmPassword || !validation.passwordsMatch)
                        ? styles.inputError
                        : ''
                    } ${validation.passwordsMatch && confirmPassword.length >= 8 ? styles.inputSuccess : ''}`}
                  />
                  <button
                    type="button"
                    onClick={() => setShowConfirmPassword((prev) => !prev)}
                    className={styles.toggleButton}
                    aria-label={showConfirmPassword ? 'Hide confirmed password' : 'Show confirmed password'}
                  >
                    {showConfirmPassword ? <EyeOff className="w-4 h-4" /> : <Eye className="w-4 h-4" />}
                  </button>
                </div>
              </div>

              {/* Requirements Checklist */}
              <div className={styles.requirementsBox}>
                <div className={styles.requirementsTitle}>Password Requirements:</div>
                <div
                  className={`${styles.requirementItem} ${
                    validation.minLength ? styles.requirementMet : ''
                  }`}
                >
                  <Check
                    className={`w-3.5 h-3.5 ${styles.requirementIcon} ${
                      validation.minLength ? 'text-emerald-600' : 'text-slate-300'
                    }`}
                  />
                  <span>At least 8 characters long</span>
                </div>
                <div
                  className={`${styles.requirementItem} ${
                    validation.hasUpper && validation.hasLower ? styles.requirementMet : ''
                  }`}
                >
                  <Check
                    className={`w-3.5 h-3.5 ${styles.requirementIcon} ${
                      validation.hasUpper && validation.hasLower
                        ? 'text-emerald-600'
                        : 'text-slate-300'
                    }`}
                  />
                  <span>Upper &amp; lowercase letters</span>
                </div>
                <div
                  className={`${styles.requirementItem} ${
                    validation.hasNumber || validation.hasSpecial ? styles.requirementMet : ''
                  }`}
                >
                  <Check
                    className={`w-3.5 h-3.5 ${styles.requirementIcon} ${
                      validation.hasNumber || validation.hasSpecial
                        ? 'text-emerald-600'
                        : 'text-slate-300'
                    }`}
                  />
                  <span>At least one number or special character</span>
                </div>
                <div
                  className={`${styles.requirementItem} ${
                    validation.passwordsMatch ? styles.requirementMet : ''
                  }`}
                >
                  <Check
                    className={`w-3.5 h-3.5 ${styles.requirementIcon} ${
                      validation.passwordsMatch ? 'text-emerald-600' : 'text-slate-300'
                    }`}
                  />
                  <span>Passwords match</span>
                </div>
              </div>

              {/* Submit Button */}
              <button
                type="submit"
                disabled={loading}
                className={styles.submitButton}
              >
                {loading ? (
                  <>
                    <RefreshCw className="w-4 h-4 animate-spin" />
                    <span>Updating Password...</span>
                  </>
                ) : (
                  <span>Update Password</span>
                )}
              </button>
            </form>

            <div className={styles.footerLinks}>
              <Link
                href="/login"
                data-glass="back-btn"
                className={`${styles.backLink} inline-flex items-center gap-1.5 px-3.5 py-2 rounded-xl`}
              >
                <ArrowLeft className="w-3.5 h-3.5" />
                <span>Back to Login</span>
              </Link>
            </div>
          </>
        )}
      </div>
    </div>
  );
}

export default function ResetPasswordPage() {
  return (
    <Suspense
      fallback={
        <div className={styles.pageContainer}>
          <div className={styles.card}>
            <div className="flex flex-col items-center justify-center p-8 space-y-3 text-slate-500">
              <RefreshCw className="w-6 h-6 animate-spin text-blue-600" />
              <p className="text-sm font-medium">Loading password recovery form...</p>
            </div>
          </div>
        </div>
      }
    >
      <ResetPasswordFormContent />
    </Suspense>
  );
}
