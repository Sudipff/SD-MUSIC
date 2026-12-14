'use client';

import React, { useState, useEffect } from 'react';
import Link from 'next/link';
import { useRouter } from 'next/navigation';
import {
  Calculator,
  Mail,
  Lock,
  User,
  ArrowLeft,
  CheckCircle2,
  RefreshCw,
  Zap,
  Eye,
  EyeOff,
  KeyRound,
  LogOut,
  ArrowRight,
} from 'lucide-react';
import { createClient } from '@/utils/supabase/client';
import { getAuthProviderInfo } from '@/lib/authProvider';
import { isMobileViewportNow } from '@/lib/useViewport';
import { getOrCreateClientDeviceId } from '@/lib/deviceSession';
import { showNotification } from '@/lib/notifications';
import { useFeatureFlags } from '@/components/FeatureFlagsProvider';
import AnimatedLogoutButton from '@/components/AnimatedLogoutButton';
import { AnimatePresence, LayoutGroup, motion } from 'motion/react';
import {
  FAST_FADE_TRANSITION,
  GPU_STYLE,
  SIGNIN_ENTER_TRANSITION,
  SPRING_MODAL,
  SPRING_PILL,
  SPRING_SCREEN,
  SPRING_SNAPPY,
} from '@/lib/motion';
import {
  UI_INPUT_LIMITS,
  clampChars,
  clampDigits,
  handleClampedPaste,
} from '@/lib/inputLimits';

type AuthTab = 'google' | 'email_login' | 'email_signup' | 'demo' | 'forgot_password' | 'update_password';

export default function LoginPage() {
  const router = useRouter();
  const [activeTab, setActiveTab] = useState<AuthTab>('email_login');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [newPassword, setNewPassword] = useState('');
  const [confirmPassword, setConfirmPassword] = useState('');
  const [displayName, setDisplayName] = useState('');
  const [showPassword, setShowPassword] = useState(false);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [successMsg, setSuccessMsg] = useState<string | null>(null);
  const [resetSent, setResetSent] = useState(false);
  const [otpCode, setOtpCode] = useState('');
  const [pendingVerificationEmail, setPendingVerificationEmail] = useState<string | null>(null);
  const [resendingVerification, setResendingVerification] = useState(false);
  const [currentUser, setCurrentUser] = useState<any>(null);
  const [showSignOutConfirm, setShowSignOutConfirm] = useState(false);
  const [isConfirmingSignOut, setIsConfirmingSignOut] = useState(false);

  const supabase = React.useMemo(() => createClient(), []);
  const { emailLoginEnabled } = useFeatureFlags();
  const googleOAuthPendingRef = React.useRef(false);
  const googleOAuthStartedAtRef = React.useRef(0);
  const googlePopupRef = React.useRef<Window | null>(null);
  const googlePopupPollRef = React.useRef<number | null>(null);
  const googleSafetyTimerRef = React.useRef<number | null>(null);

  const clearGoogleOAuthWatchers = React.useCallback((resetLoading = true) => {
    googleOAuthPendingRef.current = false;
    googlePopupRef.current = null;
    if (googlePopupPollRef.current !== null) {
      window.clearInterval(googlePopupPollRef.current);
      googlePopupPollRef.current = null;
    }
    if (googleSafetyTimerRef.current !== null) {
      window.clearTimeout(googleSafetyTimerRef.current);
      googleSafetyTimerRef.current = null;
    }
    if (resetLoading) {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    if (activeTab !== 'google' && googleOAuthPendingRef.current) {
      clearGoogleOAuthWatchers(true);
    }
  }, [activeTab, clearGoogleOAuthWatchers]);

  useEffect(() => {
    if (!error) return;
    showNotification({
      id: 'login-page-error',
      message: error,
      type: 'error',
    });
  }, [error]);

  useEffect(() => {
    if (!successMsg) return;
    showNotification({
      id: 'login-page-success',
      message: successMsg,
      type: 'success',
    });
  }, [successMsg]);

  useEffect(() => {
    // Check query/hash params for password recovery, confirmation, or auth callback feedback
    if (typeof window !== 'undefined') {
      const hash = window.location.hash || '';
      const search = window.location.search || '';
      const searchParams = new URLSearchParams(search);
      const hashParams = new URLSearchParams(hash.replace(/^#/, ''));
      const searchType = (searchParams.get('type') || '').toLowerCase();
      const hashType = (hashParams.get('type') || '').toLowerCase();

      if (hashType === 'recovery' || searchType === 'recovery') {
        router.push('/reset-password' + search + hash);
        return;
      }

      const tabParam = searchParams.get('tab');
      if (tabParam === 'forgot_password') {
        setActiveTab('forgot_password');
      } else if (tabParam === 'signup') {
        setActiveTab('email_signup');
      }

      if (searchParams.get('reset') === 'success') {
        setSuccessMsg('Password updated — sign in');
        setActiveTab('email_login');
      } else if (searchParams.get('confirmed') === '1') {
        setSuccessMsg('Email confirmed — sign in');
        setActiveTab('email_login');
      }

      const urlError = searchParams.get('error') || hashParams.get('error');
      const urlErrorDesc = searchParams.get('error_description') || hashParams.get('error_description');
      if (urlError) {
        setError(urlErrorDesc || 'Authentication failed — try again');
      }
    }

    // Check Supabase session
    supabase.auth.getSession().then(({ data: { session } }) => {
      if (session?.user) {
        setCurrentUser(session.user);
      } else if (typeof window !== 'undefined') {
        const local = localStorage.getItem('retail_calc_auth_user');
        if (local) {
          try {
            setCurrentUser(JSON.parse(local));
          } catch {
            localStorage.removeItem('retail_calc_auth_user');
          }
        }
      }
    });

    const { data: { subscription } } = supabase.auth.onAuthStateChange((_event, session) => {
      if (_event === 'PASSWORD_RECOVERY') {
        setActiveTab('update_password');
      }
      if (session?.user) {
        clearGoogleOAuthWatchers(true);
        setCurrentUser(session.user);
      }
    });

    const handleAuthMessage = (event: MessageEvent) => {
      if (event.data?.type === 'SUPABASE_AUTH_SUCCESS') {
        clearGoogleOAuthWatchers(true);
        supabase.auth.getSession().then(({ data: { session } }) => {
          if (session?.user) {
            setCurrentUser(session.user);
          }
        });
      } else if (
        event.data?.type === 'SUPABASE_AUTH_CANCELLED' ||
        event.data?.type === 'OAUTH_AUTH_CANCELLED'
      ) {
        clearGoogleOAuthWatchers(true);
      }
    };

    const handleReturnFromGooglePicker = () => {
      if (googleOAuthPendingRef.current) {
        const popup = googlePopupRef.current;
        const elapsed = Date.now() - googleOAuthStartedAtRef.current;
        if (!popup || popup.closed || elapsed > 350) {
          clearGoogleOAuthWatchers(true);
        }
      }
      supabase.auth.getSession().then(({ data: { session } }) => {
        if (session?.user) {
          setCurrentUser(session.user);
        }
      });
    };

    const handleVisibilityChange = () => {
      if (document.visibilityState === 'visible') {
        handleReturnFromGooglePicker();
      }
    };

    const handlePageShow = () => {
      if (googleOAuthPendingRef.current) {
        clearGoogleOAuthWatchers(true);
      }
    };

    window.addEventListener('message', handleAuthMessage);
    window.addEventListener('focus', handleReturnFromGooglePicker);
    window.addEventListener('pageshow', handlePageShow);
    document.addEventListener('visibilitychange', handleVisibilityChange);

    return () => {
      clearGoogleOAuthWatchers(false);
      subscription.unsubscribe();
      window.removeEventListener('message', handleAuthMessage);
      window.removeEventListener('focus', handleReturnFromGooglePicker);
      window.removeEventListener('pageshow', handlePageShow);
      document.removeEventListener('visibilitychange', handleVisibilityChange);
    };
  }, [clearGoogleOAuthWatchers, router, supabase]);

  const handleSignOut = async () => {
    try {
      const deviceId = getOrCreateClientDeviceId();
      const {
        data: { session },
      } = await supabase.auth.getSession().catch(() => ({ data: { session: null } }));
      if (typeof window !== 'undefined') {
        localStorage.removeItem('retail_calc_auth_user');
      }
      setShowSignOutConfirm(false);
      setCurrentUser(null);
      setSuccessMsg('Signed out on this device');
      void Promise.allSettled([
        fetch('/api/auth/logout', {
          method: 'POST',
          headers: {
            'Content-Type': 'application/json',
            'x-device-id': deviceId,
            ...(session?.access_token ? { Authorization: `Bearer ${session.access_token}` } : {}),
          },
          body: JSON.stringify({ deviceId }),
        }),
        supabase.auth.signOut({ scope: 'local' }),
      ]);
    } catch (err: any) {
      console.warn('Sign out warning:', err);
    }
  };

  const handleGoogleSignIn = async () => {
    clearGoogleOAuthWatchers(false);
    let waitingForExternalPicker = false;
    try {
      googleOAuthPendingRef.current = true;
      googleOAuthStartedAtRef.current = Date.now();
      setLoading(true);
      setError(null);
      const isInIframe = typeof window !== 'undefined' && window.self !== window.top;
      const isMobile = isMobileViewportNow();

      if (isInIframe) {
        const { data, error } = await supabase.auth.signInWithOAuth({
          provider: 'google',
          options: {
            redirectTo: window.location.origin,
            skipBrowserRedirect: true,
            queryParams: {
              prompt: 'select_account',
            },
          },
        });
        if (error) throw error;
        if (data?.url) {
          const popup = isMobile
            ? window.open(data.url, '_blank')
            : window.open(data.url, 'google_login_popup', 'width=500,height=650,menubar=no,status=no');
          if (!popup) {
            setError('Popup blocked by browser. Please allow popups or use Email.');
          } else {
            googlePopupRef.current = popup;
            waitingForExternalPicker = true;
            googlePopupPollRef.current = window.setInterval(() => {
              if (!googleOAuthPendingRef.current) {
                clearGoogleOAuthWatchers(false);
                return;
              }
              try {
                if (popup.closed) {
                  clearGoogleOAuthWatchers(true);
                  supabase.auth.getSession().then(({ data: { session } }) => {
                    if (session?.user) {
                      setCurrentUser(session.user);
                    }
                  });
                }
              } catch {
                // Ignore cross-origin errors; focus/visibility listeners also clear loading
              }
            }, 150);
            googleSafetyTimerRef.current = window.setTimeout(() => {
              if (googleOAuthPendingRef.current) {
                clearGoogleOAuthWatchers(true);
              }
            }, 30000);
          }
        }
      } else {
        const { error } = await supabase.auth.signInWithOAuth({
          provider: 'google',
          options: {
            redirectTo: window.location.origin,
            queryParams: {
              prompt: 'select_account',
            },
          },
        });
        if (error) throw error;
        waitingForExternalPicker = true;
        googleSafetyTimerRef.current = window.setTimeout(() => {
          if (googleOAuthPendingRef.current) {
            clearGoogleOAuthWatchers(true);
          }
        }, 3500);
      }
    } catch (err: any) {
      clearGoogleOAuthWatchers(true);
      setError(err?.message || 'Google sign-in could not be completed. Please try Email.');
    } finally {
      if (!waitingForExternalPicker) {
        clearGoogleOAuthWatchers(true);
      }
    }
  };

  const formatSupabaseEmailError = (err: any, fallback: string): string => {
    const raw = String(err?.message || '').trim();
    const lower = raw.toLowerCase();
    const status = Number(err?.status || 0);
    if (
      status === 429 ||
      lower.includes('rate limit') ||
      lower.includes('over_email_send_rate_limit') ||
      lower.includes('email rate limit')
    ) {
      return 'Email rate limit reached — wait and retry';
    }
    if (lower.includes('for security purposes, you can only request this after')) {
      return raw;
    }
    if (lower.includes('email not confirmed')) {
      return 'Email not confirmed — check inbox';
    }
    return raw || fallback;
  };

  const handleResendVerification = async () => {
    const targetEmail = (pendingVerificationEmail || email || '').trim();
    if (!targetEmail) {
      setError('Enter your email address first');
      return;
    }
    try {
      setResendingVerification(true);
      setError(null);
      const emailRedirectTo =
        typeof window !== 'undefined'
          ? `${window.location.origin}/auth/callback?next=${encodeURIComponent('/login?confirmed=1')}`
          : undefined;
      const { error: resendError } = await supabase.auth.resend({
        type: 'signup',
        email: targetEmail,
        options: {
          emailRedirectTo,
        },
      });
      if (resendError) {
        setError(formatSupabaseEmailError(resendError, 'Could not resend verification'));
        return;
      }
      setSuccessMsg('Verification email resent');
    } catch (err: any) {
      setError(formatSupabaseEmailError(err, 'Could not resend verification'));
    } finally {
      setResendingVerification(false);
    }
  };

  const handleEmailSignIn = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!emailLoginEnabled) {
      setError('Email login is temporarily closed');
      return;
    }
    if (!email || !password) {
      setError('Enter email and password');
      return;
    }
    try {
      setLoading(true);
      setError(null);
      setSuccessMsg(null);
      setResetSent(false);
      setPendingVerificationEmail(null);
      const cleanEmail = email.trim();

      // Server-side brute-force rate-limit gate before attempting sign-in
      const gateRes = await fetch('/api/auth/email', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          action: 'login_gate',
          email: cleanEmail,
        }),
      }).catch(() => null);

      if (gateRes && gateRes.status === 429) {
        const gateData = await gateRes.json().catch(() => ({}));
        setError(
          gateData?.error ||
            'Too many login attempts. Please wait a few minutes and try again.'
        );
        return;
      }

      const { data, error } = await supabase.auth.signInWithPassword({
        email: cleanEmail,
        password,
      });

      const deviceId = getOrCreateClientDeviceId();

      if (!error && data?.user) {
        await fetch('/api/auth/email', {
          method: 'POST',
          headers: {
            'Content-Type': 'application/json',
            'x-device-id': deviceId,
          },
          body: JSON.stringify({
            action: 'signin',
            email: cleanEmail,
            password,
            displayName: data.user.user_metadata?.full_name,
            supabaseAccessToken: data.session?.access_token,
            forceSync: true,
            deviceId,
          }),
        }).catch(() => {});

        if (data.session?.access_token) {
          await fetch('/api/auth/sync', {
            method: 'POST',
            headers: {
              'Content-Type': 'application/json',
              Authorization: `Bearer ${data.session.access_token}`,
              'x-device-id': deviceId,
              'x-session-mode': 'login',
            },
          }).catch(() => {});
        }

        if (typeof window !== 'undefined') {
          localStorage.setItem('retail_calc_auth_user', JSON.stringify(data.user));
        }
        router.push('/');
        return;
      }

      if (error && (error.message || '').toLowerCase().includes('email not confirmed')) {
        setPendingVerificationEmail(cleanEmail);
        setError(formatSupabaseEmailError(error, 'Email not confirmed.'));
        return;
      }

      const fallbackRes = await fetch('/api/auth/email', {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          'x-device-id': deviceId,
        },
        body: JSON.stringify({
          action: 'signin',
          email: cleanEmail,
          password,
          deviceId,
        }),
      });
      const fallbackData = await fallbackRes.json().catch(() => ({}));

      if (fallbackRes.ok && fallbackData?.success && fallbackData?.user) {
        if (typeof window !== 'undefined') {
          localStorage.setItem('retail_calc_auth_user', JSON.stringify(fallbackData.user));
        }
        setCurrentUser(fallbackData.user);
        router.push('/');
        return;
      }

      if (fallbackRes.status === 429) {
        setError(fallbackData?.error || 'Too many failed login attempts. Please try again later.');
        return;
      }

      setError(formatSupabaseEmailError(error, fallbackData?.error || 'Invalid email or password.'));
    } catch (err: any) {
      setError(formatSupabaseEmailError(err, 'Invalid email or password.'));
    } finally {
      setLoading(false);
    }
  };

  const handleEmailSignUp = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!emailLoginEnabled) {
      setError('Email registration is currently closed (TEMPORARY CLOSE).');
      return;
    }
    if (!email || !password) {
      setError('Please provide an email and password.');
      return;
    }
    if (password.length < 6) {
      setError('Password must be at least 6 characters long.');
      return;
    }
    try {
      setLoading(true);
      setError(null);
      setSuccessMsg(null);
      setResetSent(false);
      setPendingVerificationEmail(null);
      const cleanEmail = email.trim();
      const cleanName = displayName.trim() || cleanEmail.split('@')[0] || 'Store Retailer';
      const emailRedirectTo =
        typeof window !== 'undefined'
          ? `${window.location.origin}/auth/callback?next=${encodeURIComponent('/login?confirmed=1')}`
          : undefined;

      const { data, error } = await supabase.auth.signUp({
        email: cleanEmail,
        password,
        options: {
          emailRedirectTo,
          data: { full_name: cleanName },
        },
      });

      const isAlreadyRegistered =
        (error &&
          (error.message.toLowerCase().includes('already registered') ||
            error.message.toLowerCase().includes('already exists'))) ||
        (data?.user && Array.isArray(data.user.identities) && data.user.identities.length === 0);

      const deviceId = getOrCreateClientDeviceId();

      if (isAlreadyRegistered) {
        const { data: signInData, error: signInErr } = await supabase.auth.signInWithPassword({
          email: cleanEmail,
          password,
        });
        if (!signInErr && signInData?.user) {
          await fetch('/api/auth/email', {
            method: 'POST',
            headers: {
              'Content-Type': 'application/json',
              'x-device-id': deviceId,
            },
            body: JSON.stringify({
              action: 'signup',
              email: cleanEmail,
              password,
              displayName: cleanName,
              supabaseAccessToken: signInData.session?.access_token,
              forceSync: true,
              deviceId,
            }),
          }).catch(() => {});

          if (typeof window !== 'undefined') {
            localStorage.setItem('retail_calc_auth_user', JSON.stringify(signInData.user));
          }
          router.push('/');
          return;
        }

        if (signInErr && (signInErr.message || '').toLowerCase().includes('email not confirmed')) {
          setPendingVerificationEmail(cleanEmail);
          setError(formatSupabaseEmailError(signInErr, 'This email is already registered but not confirmed yet.'));
          setActiveTab('email_login');
          return;
        }

        setError('An account with this email already exists. Please sign in with your password, or use "Forgot Password?".');
        setActiveTab('email_login');
        return;
      }

      if (error) {
        setError(formatSupabaseEmailError(error, 'Unable to register.'));
        return;
      }

      if (data?.session && data?.user) {
        await fetch('/api/auth/email', {
          method: 'POST',
          headers: {
            'Content-Type': 'application/json',
            'x-device-id': deviceId,
          },
          body: JSON.stringify({
            action: 'signup',
            email: cleanEmail,
            password,
            displayName: cleanName,
            supabaseAccessToken: data.session.access_token,
            forceSync: true,
            deviceId,
          }),
        }).catch(() => null);

        if (typeof window !== 'undefined') {
          localStorage.setItem('retail_calc_auth_user', JSON.stringify(data.user));
        }
        router.push('/');
        return;
      }

      // Email confirmation required in Supabase (data.session is null)
      setPendingVerificationEmail(cleanEmail);
      setSuccessMsg('Account created — verify your email');
      setResetSent(false);
      setActiveTab('email_login');
    } catch (err: any) {
      setError(formatSupabaseEmailError(err, 'Unable to register.'));
    } finally {
      setLoading(false);
    }
  };

  const handlePasswordReset = async (e?: React.FormEvent) => {
    if (e) e.preventDefault();
    if (!email || !email.trim()) {
      setError('Enter your email address first');
      return;
    }
    try {
      setLoading(true);
      setError(null);
      setSuccessMsg(null);
      const redirectUrl =
        typeof window !== 'undefined'
          ? `${window.location.origin}/auth/callback?next=/reset-password&type=recovery`
          : undefined;
      const { error } = await supabase.auth.resetPasswordForEmail(email.trim(), {
        redirectTo: redirectUrl,
      });
      if (error) throw error;
      setResetSent(true);
      setSuccessMsg('Password reset email sent');
    } catch (err: any) {
      setError(formatSupabaseEmailError(err, 'Failed to send reset email'));
    } finally {
      setLoading(false);
    }
  };

  const handleVerifyOtp = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!email || !email.trim()) {
      setError('Enter your email address first');
      return;
    }
    if (!otpCode || !otpCode.trim()) {
      setError('Enter the 6-digit email code');
      return;
    }
    try {
      setLoading(true);
      setError(null);
      const cleanToken = otpCode.trim();

      let tokenToVerify = cleanToken;
      if (cleanToken.includes('token=')) {
        const match = cleanToken.match(/token=([a-zA-Z0-9_-]+)/);
        if (match && match[1]) tokenToVerify = match[1];
      }

      const { error: otpError } = await supabase.auth.verifyOtp({
        email: email.trim(),
        token: tokenToVerify,
        type: 'recovery',
      });

      if (otpError) {
        const { error: emailError } = await supabase.auth.verifyOtp({
          email: email.trim(),
          token: tokenToVerify,
          type: 'email',
        });
        if (emailError) throw otpError;
      }

      setSuccessMsg('Code verified — set new password');
      setActiveTab('update_password');
    } catch (err: any) {
      setError(err?.message || 'Invalid or expired code');
    } finally {
      setLoading(false);
    }
  };

  const handleUpdatePassword = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!newPassword || newPassword.length < 6) {
      setError('Password must be 6+ characters');
      return;
    }
    if (newPassword !== confirmPassword) {
      setError('Passwords do not match');
      return;
    }
    try {
      setLoading(true);
      setError(null);

      let supabaseUpdated = false;
      let updateErrMsg = '';

      // 1. Update password in Supabase Auth
      try {
        const { data: updatedData, error } = await supabase.auth.updateUser({
          password: newPassword,
        });
        if (!error && updatedData?.user) {
          supabaseUpdated = true;
        } else if (error) {
          console.warn('Supabase client updateUser warning:', error.message);
          updateErrMsg = error.message;
        }
      } catch (authErr: any) {
        console.warn('Supabase auth update notice:', authErr);
        updateErrMsg = authErr?.message || '';
      }

      // 2. Call backend /api/auth/reset-password API
      let serverAdminUpdated = false;
      try {
        const { data: { session } } = await supabase.auth.getSession();
        const token = session?.access_token;
        const currentEmail = email?.trim() || currentUser?.email || session?.user?.email;

        const res = await fetch('/api/auth/reset-password', {
          method: 'POST',
          headers: {
            'Content-Type': 'application/json',
            ...(token ? { Authorization: `Bearer ${token}` } : {}),
          },
          body: JSON.stringify({
            newPassword,
            confirmPassword,
            token,
            email: currentEmail,
          }),
        });

        const data = await res.json().catch(() => ({}));
        if (res.ok && data?.supabaseAdminUpdated) {
          serverAdminUpdated = true;
        } else if (!res.ok && !supabaseUpdated) {
          throw new Error(data.error || updateErrMsg || 'Failed to update password.');
        }
      } catch (backendErr: any) {
        if (!supabaseUpdated) {
          throw backendErr;
        }
      }

      if (!supabaseUpdated && !serverAdminUpdated) {
        throw new Error(
          updateErrMsg || 'Failed to update password in Supabase Auth. Your recovery session may have expired.'
        );
      }

      setSuccessMsg('Password updated');
      setPassword(newPassword);
      setNewPassword('');
      setConfirmPassword('');
      setOtpCode('');
      if (currentUser) {
        setActiveTab('google');
      } else {
        setActiveTab('email_login');
      }
    } catch (err: any) {
      setError(err?.message || 'Password update failed');
    } finally {
      setLoading(false);
    }
  };

  const handleDemoSignIn = async () => {
    try {
      setLoading(true);
      setError(null);
      const demoUser = {
        id: 'demo-user-pro',
        email: 'retailer.pro@retailcalc.pro',
        user_metadata: { full_name: 'Alex Rivera (Demo Store)' },
        is_anonymous: false,
        aud: 'authenticated',
        created_at: new Date().toISOString(),
      };
      if (typeof window !== 'undefined') {
        localStorage.setItem('retail_calc_auth_user', JSON.stringify(demoUser));
      }
      router.push('/');
    } finally {
      setLoading(false);
    }
  };

  return (
    <motion.div
      initial={{ opacity: 0, y: 12 }}
      animate={{ opacity: 1, y: 0 }}
      transition={SIGNIN_ENTER_TRANSITION}
      style={GPU_STYLE}
      className="min-h-[100dvh] w-full bg-white flex flex-col overflow-y-auto overscroll-y-contain"
    >
      <div className="w-full min-h-[100dvh] bg-white flex flex-col md:flex-row relative flex-1">
        {/* Mobile Top Bar */}
        <div
          data-sticky-secondary-header="true"
          className="flex md:hidden items-center justify-between px-4 pt-3.5 pb-3 bg-transparent isolate sticky top-0 z-40 shrink-0"
        >
          <div className="flex items-center gap-2">
            <img
              src="/sd-music-logo.png"
              alt="SD MUSIC"
              className="w-8 h-8 rounded-xl object-cover shadow-xs"
            />
            <span className="font-extrabold text-base text-slate-800">
              SD <span className="text-indigo-600">MUSIC</span>
            </span>
          </div>
        </div>

        {/* Prominent Bottom-Right Back to Music Button */}
        <motion.div
          whileHover={{ y: -2, scale: 1.02 }}
          whileTap={{ scale: 0.96 }}
          transition={SPRING_SNAPPY}
          style={GPU_STYLE}
          className="fixed bottom-6 right-6 z-50"
        >
          <Link
            href="/"
            data-glass="back-btn"
            className="flex items-center gap-2.5 px-5 py-3.5 sm:px-6 sm:py-4 min-h-[48px] font-extrabold text-sm sm:text-base rounded-2xl transition-colors cursor-pointer"
          >
            <ArrowLeft className="w-5 h-5 shrink-0" />
            <span>Back to Music</span>
          </Link>
        </motion.div>

        {/* Left Hero Container */}
        <div className="hidden md:flex md:w-5/12 lg:w-1/2 min-h-[100dvh] bg-gradient-to-br from-indigo-700 via-violet-800 to-slate-950 p-10 lg:p-14 flex-col justify-between text-white relative shrink-0 overflow-y-auto">
          <div className="relative z-10 space-y-6">
            <div className="flex items-center gap-3">
              <img
                src="/sd-music-logo.png"
                alt="SD MUSIC"
                className="w-12 h-12 rounded-2xl object-cover border border-white/30 shadow-lg"
              />
              <div>
                <h2 className="text-2xl font-extrabold tracking-tight text-white leading-tight">
                  SD <span className="text-indigo-300">MUSIC</span>
                </h2>
                <p className="text-indigo-200/80 text-xs font-semibold uppercase tracking-widest">
                  Music &amp; Audio
                </p>
              </div>
            </div>

            <div className="space-y-4 pt-6">
              <div className="flex items-start gap-3">
                <div className="w-8 h-8 rounded-xl bg-indigo-500/30 flex items-center justify-center shrink-0 mt-0.5 border border-indigo-400/20">
                  <Zap className="w-4 h-4 text-indigo-300" />
                </div>
                <div className="min-w-0">
                  <h4 className="text-sm font-bold text-white truncate">Seamless Music &amp; Synced Sessions</h4>
                  <p className="text-xs text-indigo-100/75 mt-0.5 truncate">
                    Sign in to manage active devices and secure your SD MUSIC account.
                  </p>
                </div>
              </div>
            </div>
          </div>

          <div className="relative z-10 pt-6 border-t border-white/10 text-xs text-blue-200/60">
            Secure Cloud Authentication
          </div>
        </div>

        {/* Right Form Container */}
        <div className="w-full md:w-7/12 lg:w-1/2 min-h-[calc(100dvh-57px)] md:min-h-[100dvh] p-6 pb-24 sm:p-10 sm:pb-24 md:p-14 md:pb-24 flex flex-col justify-center overflow-y-auto overscroll-y-contain">
          <div className="max-w-md w-full mx-auto">
          {currentUser && activeTab !== 'update_password' ? (
            <div className="py-8 text-center space-y-4">
              <div className="w-16 h-16 bg-emerald-100 text-emerald-600 rounded-full flex items-center justify-center mx-auto border border-emerald-200">
                <CheckCircle2 className="w-8 h-8" />
              </div>
              <div>
                <h3 className="text-2xl font-extrabold text-slate-800">
                  Currently Signed In
                </h3>
                <p className="text-sm text-slate-500 mt-1">
                  You are logged in as{' '}
                  <strong className="text-slate-800">
                    {currentUser.user_metadata?.full_name || currentUser.email || 'User'}
                  </strong>
                </p>
              </div>
              <div className="pt-4 flex flex-col sm:flex-row gap-3 justify-center max-w-sm mx-auto">
                <Link
                  href="/"
                  className="px-5 py-2.5 bg-blue-600 hover:bg-blue-700 text-white font-bold text-xs rounded-xl shadow-sm transition-all flex items-center justify-center gap-2"
                >
                  <span>Go to SD MUSIC</span>
                  <ArrowRight className="w-4 h-4" />
                </Link>
                {getAuthProviderInfo(currentUser).isEmailPassword && (
                  <button
                    type="button"
                    onClick={() => {
                      setActiveTab('update_password');
                      setError(null);
                      setSuccessMsg(null);
                    }}
                    className="px-5 py-2.5 bg-indigo-50 hover:bg-indigo-100 text-indigo-700 font-bold text-xs rounded-xl border border-indigo-200 transition-all flex items-center justify-center gap-2 cursor-pointer"
                  >
                    <KeyRound className="w-4 h-4" />
                    <span>Change Password</span>
                  </button>
                )}
                <AnimatedLogoutButton
                  onClick={() => setShowSignOutConfirm(true)}
                  disabled={loading}
                  size="md"
                  variant="trigger"
                  isConfirmOpen={showSignOutConfirm}
                />
              </div>
              <AnimatePresence>
                {showSignOutConfirm && (
                  <motion.div
                    key="login-page-signout-confirm"
                    data-logout-confirm-overlay="true"
                    initial={{ opacity: 0, scale: 0.95, y: 10 }}
                    animate={{ opacity: 1, scale: 1, y: 0 }}
                    exit={{ opacity: 0, scale: 0.96, y: 8 }}
                    transition={SPRING_MODAL}
                    style={GPU_STYLE}
                    className="max-w-sm mx-auto mt-4 rounded-2xl p-4 shadow-xl text-left space-y-3"
                  >
                    <div className="flex items-start gap-2.5">
                      <div className="w-9 h-9 rounded-xl bg-rose-500/12 text-rose-600 border border-rose-500/20 flex items-center justify-center shrink-0">
                        <LogOut className="w-4 h-4" />
                      </div>
                      <div>
                        <p className="text-sm font-bold text-slate-900">Sign Out of SD MUSIC?</p>
                        <p className="text-xs text-slate-600 mt-0.5">
                          Your music preferences stay on this device until you sign back in.
                        </p>
                      </div>
                    </div>
                    <div className="flex items-center justify-end gap-2">
                      <button
                        type="button"
                        data-glass="control"
                        disabled={isConfirmingSignOut}
                        onClick={() => setShowSignOutConfirm(false)}
                        className="px-3.5 py-2 rounded-xl border border-white/85 bg-white/60 hover:bg-white/80 text-xs font-bold text-slate-800 cursor-pointer disabled:opacity-50 disabled:cursor-not-allowed"
                      >
                        Cancel
                      </button>
                      <AnimatedLogoutButton
                        label="Confirm"
                        variant="confirm"
                        onAnimationStateChange={setIsConfirmingSignOut}
                        onClick={() => {
                          setIsConfirmingSignOut(false);
                          void handleSignOut();
                        }}
                        disabled={loading}
                        size="sm"
                      />
                    </div>
                  </motion.div>
                )}
              </AnimatePresence>
            </div>
          ) : (
            <>
              <div className="mb-6">
                <h1 className="text-2xl sm:text-3xl font-extrabold text-slate-900 tracking-tight">
                  {activeTab === 'forgot_password'
                    ? 'Reset Password'
                    : activeTab === 'update_password'
                    ? 'Set New Password'
                    : activeTab === 'email_signup'
                    ? 'Create Account'
                    : 'Welcome Back'}
                </h1>
              </div>

              {/* Nav Tabs (hidden when on forgot_password or update_password) */}
              {activeTab !== 'forgot_password' && activeTab !== 'update_password' && (
                <LayoutGroup id="login-page-segmented-tabs">
                  <div className="relative flex gap-1 mb-6 bg-slate-100 p-1 rounded-2xl">
                    <button
                      type="button"
                      data-motion-control="true"
                      onClick={() => {
                        setActiveTab('email_login');
                        setError(null);
                        setSuccessMsg(null);
                      }}
                      className={`relative flex-1 py-2.5 text-xs font-bold rounded-xl transition-colors cursor-pointer ${
                        activeTab === 'email_login' || activeTab === 'email_signup'
                          ? 'text-slate-900'
                          : 'text-slate-500 hover:text-slate-700'
                      }`}
                    >
                      {(activeTab === 'email_login' || activeTab === 'email_signup') && (
                        <motion.span
                          layoutId="login-page-tab-pill"
                          transition={SPRING_PILL}
                          style={GPU_STYLE}
                          className="absolute inset-0 rounded-xl bg-white shadow-sm"
                          aria-hidden="true"
                        />
                      )}
                      <span className="relative z-10">Email</span>
                    </button>
                    <button
                      type="button"
                      data-motion-control="true"
                      onClick={() => {
                        setActiveTab('google');
                        setError(null);
                        setSuccessMsg(null);
                      }}
                      className={`relative flex-1 py-2.5 text-xs font-bold rounded-xl transition-colors cursor-pointer ${
                        activeTab === 'google'
                          ? 'text-slate-900'
                          : 'text-slate-500 hover:text-slate-700'
                      }`}
                    >
                      {activeTab === 'google' && (
                        <motion.span
                          layoutId="login-page-tab-pill"
                          transition={SPRING_PILL}
                          style={GPU_STYLE}
                          className="absolute inset-0 rounded-xl bg-white shadow-sm"
                          aria-hidden="true"
                        />
                      )}
                      <span className="relative z-10">Google</span>
                    </button>
                  </div>
                </LayoutGroup>
              )}

              <AnimatePresence mode="wait" initial={false}>
              {/* Email Tab */}
              {(activeTab === 'email_login' || activeTab === 'email_signup') && !emailLoginEnabled && (
                <motion.div
                  key="login-tab-email-closed"
                  initial={{ opacity: 0, x: -10 }}
                  animate={{ opacity: 1, x: 0 }}
                  exit={{ opacity: 0, x: -10 }}
                  transition={FAST_FADE_TRANSITION}
                  style={GPU_STYLE}
                  className="rounded-2xl border border-amber-200 bg-amber-50/80 p-6 text-center space-y-4"
                >
                  <div className="w-12 h-12 rounded-2xl bg-amber-500/15 border border-amber-500/30 text-amber-700 flex items-center justify-center mx-auto">
                    <Lock className="w-6 h-6" />
                  </div>
                  <div className="space-y-1.5">
                    <span className="inline-flex items-center px-3 py-1 rounded-lg bg-amber-500/20 border border-amber-500/35 text-[11px] font-black uppercase tracking-[0.16em] text-amber-900">
                      TEMPORARY CLOSE
                    </span>
                    <h4 className="text-base font-extrabold text-slate-900 pt-1 truncate">
                      Email Login Temporarily Closed
                    </h4>
                    <p className="text-xs text-slate-600 truncate max-w-xs mx-auto">
                      Use Google Sign-In instead.
                    </p>
                  </div>
                  <button
                    type="button"
                    onClick={() => {
                      setActiveTab('google');
                      setError(null);
                      setSuccessMsg(null);
                    }}
                    className="w-full py-2.5 px-4 rounded-xl bg-slate-900 text-white font-bold text-xs hover:bg-slate-800 transition-colors cursor-pointer"
                  >
                    Switch to Google Sign-In
                  </button>
                </motion.div>
              )}

              {(activeTab === 'email_login' || activeTab === 'email_signup') && emailLoginEnabled && (
                <motion.form
                  key={activeTab}
                  initial={{ opacity: 0, x: -10 }}
                  animate={{ opacity: 1, x: 0 }}
                  exit={{ opacity: 0, x: -10 }}
                  transition={FAST_FADE_TRANSITION}
                  style={GPU_STYLE}
                  onSubmit={activeTab === 'email_login' ? handleEmailSignIn : handleEmailSignUp}
                  className="space-y-4"
                >
                  {activeTab === 'email_signup' && (
                    <div>
                      <label className="block text-xs font-semibold text-slate-700 mb-1">Full Name</label>
                      <div className="relative">
                        <User className="w-4 h-4 text-slate-400 absolute left-3.5 top-1/2 -translate-y-1/2 pointer-events-none" />
                        <input
                          type="text"
                          maxLength={UI_INPUT_LIMITS.displayNameChars}
                          value={displayName}
                          onChange={(e) =>
                            setDisplayName(
                              clampChars(e.target.value, UI_INPUT_LIMITS.displayNameChars)
                            )
                          }
                          onPaste={(e) =>
                            handleClampedPaste(
                              e,
                              displayName,
                              (raw) => clampChars(raw, UI_INPUT_LIMITS.displayNameChars),
                              setDisplayName
                            )
                          }
                          placeholder="Alex Rivera"
                          className="w-full bg-white text-slate-900 font-medium placeholder:text-slate-400 border border-slate-300 rounded-xl py-2.5 pl-10 pr-4 text-sm focus:outline-none focus:border-blue-600 focus:ring-2 focus:ring-blue-100 transition-all shadow-xs"
                        />
                      </div>
                    </div>
                  )}

                  <div>
                    <label className="block text-xs font-semibold text-slate-700 mb-1">Email Address</label>
                    <div className="relative">
                      <Mail className="w-4 h-4 text-slate-400 absolute left-3.5 top-1/2 -translate-y-1/2 pointer-events-none" />
                      <input
                        type="email"
                        required
                        maxLength={UI_INPUT_LIMITS.emailChars}
                        value={email}
                        onChange={(e) =>
                          setEmail(clampChars(e.target.value, UI_INPUT_LIMITS.emailChars))
                        }
                        onPaste={(e) =>
                          handleClampedPaste(
                            e,
                            email,
                            (raw) => clampChars(raw, UI_INPUT_LIMITS.emailChars),
                            setEmail
                          )
                        }
                        placeholder="retailer@example.com"
                        className="w-full bg-white text-slate-900 font-medium placeholder:text-slate-400 border border-slate-300 rounded-xl py-2.5 pl-10 pr-4 text-sm focus:outline-none focus:border-blue-600 focus:ring-2 focus:ring-blue-100 transition-all shadow-xs"
                      />
                    </div>
                  </div>

                  <div>
                    <label className="block text-xs font-semibold text-slate-700 mb-1">Password</label>
                    <div className="relative">
                      <Lock className="w-4 h-4 text-slate-400 absolute left-3.5 top-1/2 -translate-y-1/2 pointer-events-none" />
                      <input
                        type={showPassword ? 'text' : 'password'}
                        required
                        maxLength={UI_INPUT_LIMITS.passwordChars}
                        value={password}
                        onChange={(e) =>
                          setPassword(clampChars(e.target.value, UI_INPUT_LIMITS.passwordChars))
                        }
                        onPaste={(e) =>
                          handleClampedPaste(
                            e,
                            password,
                            (raw) => clampChars(raw, UI_INPUT_LIMITS.passwordChars),
                            setPassword
                          )
                        }
                        placeholder="••••••••"
                        className="w-full bg-white text-slate-900 font-medium placeholder:text-slate-400 border border-slate-300 rounded-xl py-2.5 pl-10 pr-10 text-sm focus:outline-none focus:border-blue-600 focus:ring-2 focus:ring-blue-100 transition-all shadow-xs"
                      />
                      <div className="absolute inset-y-0 right-2 flex items-center">
                        <button
                          type="button"
                          onClick={() => setShowPassword(!showPassword)}
                          className="text-slate-400 hover:text-slate-600 cursor-pointer p-1.5 rounded-lg"
                          aria-label={showPassword ? 'Hide password' : 'Show password'}
                        >
                          {showPassword ? <EyeOff className="w-4 h-4" /> : <Eye className="w-4 h-4" />}
                        </button>
                      </div>
                    </div>

                    {/* Forgot Password Link strictly below the password field in email_login */}
                    {activeTab === 'email_login' && (
                      <div className="flex justify-end mt-1.5">
                        <button
                          type="button"
                          onClick={() => {
                            setActiveTab('forgot_password');
                            setError(null);
                            setSuccessMsg(null);
                            setResetSent(false);
                          }}
                          className="text-xs font-semibold text-blue-600 hover:text-blue-700 hover:underline cursor-pointer transition-colors"
                        >
                          Forgot Password?
                        </button>
                      </div>
                    )}
                  </div>

                  {pendingVerificationEmail && activeTab === 'email_login' && (
                    <div className="bg-amber-50 border border-amber-200 rounded-xl p-3 flex items-center justify-between gap-2 text-xs text-amber-900">
                      <span className="truncate min-w-0">
                        Verify <strong>{pendingVerificationEmail}</strong>
                      </span>
                      <button
                        type="button"
                        onClick={handleResendVerification}
                        disabled={resendingVerification}
                        className="px-3 py-1.5 bg-white border border-amber-300 text-amber-900 font-bold rounded-lg hover:bg-amber-100/60 transition-colors cursor-pointer disabled:opacity-50 shrink-0"
                      >
                        {resendingVerification ? 'Sending...' : 'Resend Verification Email'}
                      </button>
                    </div>
                  )}

                  <button
                    type="submit"
                    disabled={loading}
                    className="w-full py-3 bg-blue-600 hover:bg-blue-700 text-white font-bold text-sm rounded-xl shadow-md transition-all flex items-center justify-center gap-2 cursor-pointer disabled:opacity-50 mt-2"
                  >
                    {loading ? <RefreshCw className="w-4 h-4 animate-spin" /> : activeTab === 'email_login' ? 'Sign In' : 'Create Account'}
                  </button>

                  <div className="text-center pt-2 text-xs text-slate-500">
                    {activeTab === 'email_login' ? (
                      <span>
                        Don&apos;t have an account?{' '}
                        <button
                          type="button"
                          onClick={() => {
                            setActiveTab('email_signup');
                            setError(null);
                          }}
                          className="text-blue-600 font-bold hover:underline cursor-pointer"
                        >
                          Register here
                        </button>
                      </span>
                    ) : (
                      <span>
                        Already have an account?{' '}
                        <button
                          type="button"
                          onClick={() => {
                            setActiveTab('email_login');
                            setError(null);
                          }}
                          className="text-blue-600 font-bold hover:underline cursor-pointer"
                        >
                          Sign In
                        </button>
                      </span>
                    )}
                  </div>
                </motion.form>
              )}

              {/* Forgot Password Prompt UI */}
              {activeTab === 'forgot_password' && (
                <motion.div
                  key="login-tab-forgot"
                  initial={{ opacity: 0, x: 10 }}
                  animate={{ opacity: 1, x: 0 }}
                  exit={{ opacity: 0, x: 10 }}
                  transition={FAST_FADE_TRANSITION}
                  style={GPU_STYLE}
                  className="space-y-4"
                >
                  <button
                    type="button"
                    data-glass="back-btn"
                    onClick={() => {
                      setActiveTab('email_login');
                      setError(null);
                      setSuccessMsg(null);
                      setResetSent(false);
                    }}
                    className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-xl text-xs font-bold mb-2 transition-colors cursor-pointer"
                  >
                    <ArrowLeft className="w-3.5 h-3.5" />
                    <span>Back to Sign In</span>
                  </button>

                  {resetSent ? (
                    <div className="bg-emerald-50 border border-emerald-200 rounded-2xl p-5 text-center space-y-3">
                      <div className="w-12 h-12 bg-emerald-100 text-emerald-600 rounded-full flex items-center justify-center mx-auto">
                        <CheckCircle2 className="w-6 h-6" />
                      </div>
                      <h4 className="font-bold text-emerald-900 text-base">Reset Link Sent</h4>
                      <p className="text-xs text-emerald-700 max-w-xs mx-auto truncate">
                        Sent to <strong className="font-semibold">{email}</strong>
                      </p>

                      <form onSubmit={handleVerifyOtp} className="pt-2 border-t border-emerald-200/80 text-left space-y-2">
                        <label className="block text-[11px] font-bold text-emerald-900">
                          Have a 6-digit recovery code from the email?
                        </label>
                        <div className="flex gap-2">
                          <input
                            type="text"
                            inputMode="numeric"
                            maxLength={UI_INPUT_LIMITS.otpCodeDigits}
                            value={otpCode}
                            onChange={(e) =>
                              setOtpCode(clampDigits(e.target.value, UI_INPUT_LIMITS.otpCodeDigits))
                            }
                            onPaste={(e) =>
                              handleClampedPaste(
                                e,
                                otpCode,
                                (raw) => clampDigits(raw, UI_INPUT_LIMITS.otpCodeDigits),
                                setOtpCode
                              )
                            }
                            placeholder="Enter 6-digit code"
                            className="flex-1 bg-white text-slate-900 font-medium placeholder:text-slate-400 border border-emerald-300 rounded-xl py-2 px-3 text-xs focus:outline-none focus:border-emerald-600"
                          />
                          <button
                            type="submit"
                            disabled={loading || !otpCode.trim()}
                            className="px-3.5 py-2 bg-emerald-700 hover:bg-emerald-800 text-white font-bold text-xs rounded-xl transition-colors cursor-pointer disabled:opacity-50 shrink-0"
                          >
                            Verify Code
                          </button>
                        </div>
                      </form>

                      <div className="pt-2 flex flex-col sm:flex-row gap-2">
                        <button
                          type="button"
                          onClick={() => {
                            setActiveTab('email_login');
                            setResetSent(false);
                            setSuccessMsg(null);
                          }}
                          className="flex-1 py-2.5 bg-slate-100 hover:bg-slate-200 text-slate-700 font-bold text-xs rounded-xl transition-all cursor-pointer"
                        >
                          Return to Sign In
                        </button>
                        <button
                          type="button"
                          onClick={handlePasswordReset}
                          disabled={loading}
                          className="py-2.5 px-4 bg-white border border-emerald-300 text-emerald-800 font-semibold text-xs rounded-xl hover:bg-emerald-50 transition-all cursor-pointer disabled:opacity-50"
                        >
                          {loading ? 'Sending...' : 'Resend Link'}
                        </button>
                      </div>
                    </div>
                  ) : (
                    <form onSubmit={handlePasswordReset} className="space-y-4">

                      <div>
                        <label className="block text-xs font-semibold text-slate-700 mb-1">
                          Account Email Address
                        </label>
                        <div className="relative">
                          <Mail className="w-4 h-4 text-slate-400 absolute left-3.5 top-1/2 -translate-y-1/2 pointer-events-none" />
                          <input
                            type="email"
                            required
                            maxLength={UI_INPUT_LIMITS.emailChars}
                            value={email}
                            onChange={(e) =>
                              setEmail(clampChars(e.target.value, UI_INPUT_LIMITS.emailChars))
                            }
                            onPaste={(e) =>
                              handleClampedPaste(
                                e,
                                email,
                                (raw) => clampChars(raw, UI_INPUT_LIMITS.emailChars),
                                setEmail
                              )
                            }
                            placeholder="retailer@example.com"
                            className="w-full bg-white text-slate-900 font-medium placeholder:text-slate-400 border border-slate-300 rounded-xl py-2.5 pl-10 pr-4 text-sm focus:outline-none focus:border-blue-600 focus:ring-2 focus:ring-blue-100 transition-all shadow-xs"
                          />
                        </div>
                      </div>

                      <button
                        type="submit"
                        disabled={loading}
                        className="w-full py-3 bg-blue-600 hover:bg-blue-700 text-white font-bold text-sm rounded-xl shadow-md transition-all flex items-center justify-center gap-2 cursor-pointer disabled:opacity-50 mt-2"
                      >
                        {loading ? (
                          <RefreshCw className="w-4 h-4 animate-spin" />
                        ) : (
                          <>
                            <Mail className="w-4 h-4" />
                            <span>Send Reset Link</span>
                          </>
                        )}
                      </button>

                      <div className="text-center pt-2">
                        <button
                          type="button"
                          onClick={() => {
                            setActiveTab('email_login');
                            setError(null);
                          }}
                          className="text-xs font-semibold text-slate-500 hover:text-slate-800 hover:underline cursor-pointer"
                        >
                          Remember your password? Back to Sign In
                        </button>
                      </div>
                    </form>
                  )}
                </motion.div>
              )}

              {/* Set New Password UI (When arrived via recovery link) */}
              {activeTab === 'update_password' && (
                <motion.form
                  key="login-tab-update-pw"
                  initial={{ opacity: 0, x: 10 }}
                  animate={{ opacity: 1, x: 0 }}
                  exit={{ opacity: 0, x: 10 }}
                  transition={FAST_FADE_TRANSITION}
                  style={GPU_STYLE}
                  onSubmit={handleUpdatePassword}
                  className="space-y-4"
                >

                  <div>
                    <label className="block text-xs font-semibold text-slate-700 mb-1">
                      New Password (minimum 6 characters)
                    </label>
                    <div className="relative">
                      <Lock className="w-4 h-4 text-slate-400 absolute left-3.5 top-1/2 -translate-y-1/2 pointer-events-none" />
                      <input
                        type={showPassword ? 'text' : 'password'}
                        required
                        minLength={6}
                        maxLength={UI_INPUT_LIMITS.passwordChars}
                        value={newPassword}
                        onChange={(e) =>
                          setNewPassword(clampChars(e.target.value, UI_INPUT_LIMITS.passwordChars))
                        }
                        onPaste={(e) =>
                          handleClampedPaste(
                            e,
                            newPassword,
                            (raw) => clampChars(raw, UI_INPUT_LIMITS.passwordChars),
                            setNewPassword
                          )
                        }
                        placeholder="••••••••"
                        className="w-full bg-white text-slate-900 font-medium placeholder:text-slate-400 border border-slate-300 rounded-xl py-2.5 pl-10 pr-10 text-sm focus:outline-none focus:border-blue-600 focus:ring-2 focus:ring-blue-100 transition-all shadow-xs"
                      />
                      <div className="absolute inset-y-0 right-2 flex items-center">
                        <button
                          type="button"
                          onClick={() => setShowPassword(!showPassword)}
                          className="text-slate-400 hover:text-slate-600 cursor-pointer p-1.5 rounded-lg"
                          aria-label={showPassword ? 'Hide password' : 'Show password'}
                        >
                          {showPassword ? <EyeOff className="w-4 h-4" /> : <Eye className="w-4 h-4" />}
                        </button>
                      </div>
                    </div>
                  </div>

                  <div>
                    <label className="block text-xs font-semibold text-slate-700 mb-1">
                      Confirm New Password
                    </label>
                    <div className="relative">
                      <Lock className="w-4 h-4 text-slate-400 absolute left-3.5 top-1/2 -translate-y-1/2 pointer-events-none" />
                      <input
                        type={showPassword ? 'text' : 'password'}
                        required
                        minLength={6}
                        maxLength={UI_INPUT_LIMITS.passwordChars}
                        value={confirmPassword}
                        onChange={(e) =>
                          setConfirmPassword(
                            clampChars(e.target.value, UI_INPUT_LIMITS.passwordChars)
                          )
                        }
                        onPaste={(e) =>
                          handleClampedPaste(
                            e,
                            confirmPassword,
                            (raw) => clampChars(raw, UI_INPUT_LIMITS.passwordChars),
                            setConfirmPassword
                          )
                        }
                        placeholder="••••••••"
                        className="w-full bg-white text-slate-900 font-medium placeholder:text-slate-400 border border-slate-300 rounded-xl py-2.5 pl-10 pr-4 text-sm focus:outline-none focus:border-blue-600 focus:ring-2 focus:ring-blue-100 transition-all shadow-xs"
                      />
                    </div>
                  </div>

                  <button
                    type="submit"
                    disabled={loading}
                    className="w-full py-3 bg-blue-600 hover:bg-blue-700 text-white font-bold text-sm rounded-xl shadow-md transition-all flex items-center justify-center gap-2 cursor-pointer disabled:opacity-50 mt-2"
                  >
                    {loading ? (
                      <RefreshCw className="w-4 h-4 animate-spin" />
                    ) : (
                      <>
                        <CheckCircle2 className="w-4 h-4" />
                        <span>Update &amp; Save New Password</span>
                      </>
                    )}
                  </button>

                  {!currentUser && (
                    <div className="text-center pt-2">
                      <button
                        type="button"
                        onClick={() => {
                          setActiveTab('email_login');
                          setError(null);
                        }}
                        className="text-xs font-semibold text-slate-500 hover:text-slate-800 hover:underline cursor-pointer"
                      >
                        Cancel and back to Sign In
                      </button>
                    </div>
                  )}
                </motion.form>
              )}

              {/* Google Tab */}
              {activeTab === 'google' && (
                <motion.div
                  key="login-tab-google"
                  initial={{ opacity: 0, x: 10 }}
                  animate={{ opacity: 1, x: 0 }}
                  exit={{ opacity: 0, x: 10 }}
                  transition={FAST_FADE_TRANSITION}
                  style={GPU_STYLE}
                  className="space-y-4 pt-2"
                >
                  <motion.button
                    type="button"
                    data-motion-control="true"
                    whileHover={loading ? undefined : { y: -1, scale: 1.008 }}
                    whileTap={loading ? undefined : { scale: 0.98 }}
                    transition={SPRING_SNAPPY}
                    style={GPU_STYLE}
                    onClick={handleGoogleSignIn}
                    disabled={loading}
                    className="relative overflow-hidden w-full min-h-[52px] py-3.5 px-4 bg-white border-2 border-slate-200 hover:border-slate-300 hover:bg-slate-50 text-slate-800 font-bold text-sm rounded-2xl shadow-sm transition-colors flex items-center justify-center gap-3 cursor-pointer disabled:opacity-80 disabled:cursor-wait"
                  >
                    <AnimatePresence mode="wait" initial={false}>
                      {loading ? (
                        <motion.span
                          key="login-google-connecting"
                          initial={{ opacity: 0, y: 4 }}
                          animate={{ opacity: 1, y: 0 }}
                          exit={{ opacity: 0, y: -4 }}
                          transition={FAST_FADE_TRANSITION}
                          className="inline-flex items-center justify-center gap-2.5 text-slate-700"
                        >
                          <RefreshCw className="w-4.5 h-4.5 animate-spin text-blue-600 shrink-0" />
                          <span>Connecting to Google...</span>
                        </motion.span>
                      ) : (
                        <motion.span
                          key="login-google-idle"
                          initial={{ opacity: 0, y: 4 }}
                          animate={{ opacity: 1, y: 0 }}
                          exit={{ opacity: 0, y: -4 }}
                          transition={FAST_FADE_TRANSITION}
                          className="inline-flex items-center justify-center gap-3"
                        >
                          <svg className="w-5 h-5 shrink-0" viewBox="0 0 24 24">
                            <path fill="#4285F4" d="M22.56 12.25c0-.78-.07-1.53-.2-2.25H12v4.26h5.92c-.26 1.37-1.04 2.53-2.21 3.31v2.77h3.57c2.08-1.92 3.28-4.74 3.28-8.09z" />
                            <path fill="#34A853" d="M12 23c2.97 0 5.46-.98 7.28-2.66l-3.57-2.77c-.98.66-2.23 1.06-3.71 1.06-2.86 0-5.29-1.93-6.16-4.53H2.18v2.84C3.99 20.53 7.7 23 12 23z" />
                            <path fill="#FBBC05" d="M5.84 14.09c-.22-.66-.35-1.36-.35-2.09s.13-1.43.35-2.09V7.07H2.18C1.43 8.55 1 10.22 1 12s.43 3.45 1.18 4.93l2.85-2.22.81-.62z" />
                            <path fill="#EA4335" d="M12 5.38c1.62 0 3.06.56 4.21 1.64l3.15-3.15C17.45 2.09 14.97 1 12 1 7.7 1 3.99 3.47 2.18 7.07l3.66 2.84c.87-2.6 3.3-4.53 6.16-4.53z" />
                          </svg>
                          <span>Continue with Google</span>
                        </motion.span>
                      )}
                    </AnimatePresence>
                  </motion.button>
                  <p className="text-center text-xs text-slate-500 font-medium truncate">
                    Quick passwordless Google sign-in
                  </p>
                </motion.div>
              )}
              </AnimatePresence>

            </>
          )}
          </div>
        </div>
      </div>
    </motion.div>
  );
}
