'use client';
import React, { useState, useEffect, useRef } from 'react';
import { createPortal } from 'react-dom';
import Link from 'next/link';
import { createClient } from '@/utils/supabase/client';
import { type User as SupabaseUser } from '@supabase/supabase-js';
import { getAuthProviderInfo } from '@/lib/authProvider';
import { isMobileViewportNow } from '@/lib/useViewport';
import { getOrCreateClientDeviceId } from '@/lib/deviceSession';
import { showNotification } from '@/lib/notifications';
import CompactStatusBanner from '@/components/CompactStatusBanner';
import { formatLocalDateKey } from '@/lib/dateTime';
import { scheduleBackgroundSync } from '@/lib/cacheFirst';
import { useFeatureFlags } from './FeatureFlagsProvider';
import AnimatedLogoutButton from './AnimatedLogoutButton';
import AnimatedDeleteButton from './AnimatedDeleteButton';
import { AnimatePresence, LayoutGroup, motion } from 'motion/react';
import {
  BACKDROP_TRANSITION,
  FAST_FADE_TRANSITION,
  GPU_STYLE,
  SIGNIN_ENTER_TRANSITION,
  SIGNIN_EXIT_TRANSITION,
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

import {
  LogIn,
  LogOut,
  Database,
  CheckCircle2,
  X,
  ShieldCheck,
  RefreshCw,
  Mail,
  Lock,
  UserPlus,
  Eye,
  EyeOff,
  User,
  ArrowRight,
  ArrowLeft,
  KeyRound,
  Calculator,
  Download,
  Trash2,
} from 'lucide-react';

interface AuthHeaderProps {
  onUserChanged?: (user: SupabaseUser | null) => void;
  onSyncHistory?: () => void;
  onModalOpenChange?: (open: boolean) => void;
  onProfileTrigger?: () => void;
  onRequestSignOut?: () => void;
  requestedAuthTab?: 'signin' | 'update_password';
  signOutSignal?: number;
  compactProfile?: boolean;
  headless?: boolean;
  openSignal?: number;
  closeSignal?: number;
  isSignOutConfirmOpen?: boolean;
}

type AuthTab = 'google' | 'email_login' | 'email_signup' | 'demo' | 'forgot_password' | 'update_password';

export default function AuthHeader({
  onUserChanged,
  onSyncHistory,
  onModalOpenChange,
  onProfileTrigger,
  onRequestSignOut,
  requestedAuthTab = 'signin',
  signOutSignal = 0,
  compactProfile = false,
  headless = false,
  openSignal = 0,
  closeSignal = 0,
  isSignOutConfirmOpen = false,
}: AuthHeaderProps) {
  const [mounted, setMounted] = useState(false);
  const [user, setUser] = useState<SupabaseUser | null>(null);
  const [loading, setLoading] = useState(true);
  const [showModal, setShowModal] = useState(false);
  const [isFullPage, setIsFullPage] = useState(true);
  const [activeTab, setActiveTab] = useState<AuthTab>('google');

  // Form states
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [newPassword, setNewPassword] = useState('');
  const [confirmPassword, setConfirmPassword] = useState('');
  const [otpCode, setOtpCode] = useState('');
  const [displayName, setDisplayName] = useState('');
  const [showPassword, setShowPassword] = useState(false);
  const [resetSent, setResetSent] = useState(false);
  const [pendingVerificationEmail, setPendingVerificationEmail] = useState<string | null>(null);
  const [resendingVerification, setResendingVerification] = useState(false);
  const [syncing, setSyncing] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [successMsg, setSuccessMsg] = useState<string | null>(null);
  const [actionLoading, setActionLoading] = useState(false);
  const [confirmEraseData, setConfirmEraseData] = useState(false);
  const [showSignOutConfirm, setShowSignOutConfirm] = useState(false);
  const [isConfirmingSignOut, setIsConfirmingSignOut] = useState(false);
  const [privacyNotice, setPrivacyNotice] = useState<string | null>(null);

  const supabase = React.useMemo(() => createClient(), []);
  const { emailLoginEnabled } = useFeatureFlags();
  const onUserChangedRef = useRef(onUserChanged);
  const onSyncHistoryRef = useRef(onSyncHistory);
  const syncedUserIdRef = useRef<string | null>(null);
  const remoteRevokeInProgressRef = useRef(false);
  const googleOAuthPendingRef = useRef(false);
  const googleOAuthStartedAtRef = useRef(0);
  const googlePopupRef = useRef<Window | null>(null);
  const googlePopupPollRef = useRef<number | null>(null);
  const googleSafetyTimerRef = useRef<number | null>(null);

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
      setActionLoading(false);
    }
  }, []);

  useEffect(() => {
    onUserChangedRef.current = onUserChanged;
    onSyncHistoryRef.current = onSyncHistory;
  });

  useEffect(() => {
    setMounted(true);
  }, []);

  useEffect(() => {
    if (!error) return;
    showNotification({
      id: 'auth-modal-error',
      message: error,
      type: 'error',
    });
  }, [error]);

  useEffect(() => {
    if (!successMsg) return;
    showNotification({
      id: 'auth-modal-success',
      message: successMsg,
      type: 'success',
    });
  }, [successMsg]);

  useEffect(() => {
    if (openSignal > 0) {
      if (requestedAuthTab === 'update_password') {
        if (!user || getAuthProviderInfo(user).isEmailPassword) {
          setActiveTab('update_password');
        } else {
          setActiveTab('google');
        }
      } else if (!user) {
        setActiveTab('google');
      }
      setError(null);
      setSuccessMsg(null);
      setShowModal(true);
      setIsFullPage(true);
    }
  }, [openSignal, requestedAuthTab]); // eslint-disable-line react-hooks/exhaustive-deps

  useEffect(() => {
    if (closeSignal > 0) {
      setShowModal(false);
      setConfirmEraseData(false);
      setError(null);
    }
  }, [closeSignal]);

  const signOutFnRef = useRef<(() => Promise<void>) | null>(null);
  useEffect(() => {
    if (signOutSignal > 0) {
      signOutFnRef.current?.();
    }
  }, [signOutSignal]);

  useEffect(() => {
    onModalOpenChange?.(showModal);
    if (!showModal && googleOAuthPendingRef.current) {
      clearGoogleOAuthWatchers(true);
    }
  }, [showModal, onModalOpenChange, clearGoogleOAuthWatchers]);

  useEffect(() => {
    if (activeTab !== 'google' && googleOAuthPendingRef.current) {
      clearGoogleOAuthWatchers(true);
    }
  }, [activeTab, clearGoogleOAuthWatchers]);

  useEffect(() => {
    let isMounted = true;

    // Detect if user landed on password recovery from email link
    if (typeof window !== 'undefined') {
      const hash = window.location.hash || '';
      const search = window.location.search || '';
      if (hash.includes('type=recovery') || search.includes('type=recovery')) {
        setActiveTab('update_password');
        setShowModal(true);
        setError(null);
      }
    }

    // Immediately hydrate cached user before network session verification to prevent header avatar/state mismatch on launch
    if (typeof window !== 'undefined') {
      const stored = localStorage.getItem('retail_calc_auth_user');
      if (stored) {
        try {
          const parsed = JSON.parse(stored);
          if (parsed?.id) {
            setUser((prev) => (prev?.id === parsed.id ? prev : parsed));
            setLoading(false);
            onUserChangedRef.current?.(parsed);
          }
        } catch {
          localStorage.removeItem('retail_calc_auth_user');
        }
      }
    }

    const getSession = async () => {
      try {
        const { data: { session } } = await supabase.auth.getSession();
        if (!isMounted) return;

        if (session?.user) {
          setUser((prev) => (prev?.id === session.user.id ? prev : session.user));
          onUserChangedRef.current?.(session.user);
          if (syncedUserIdRef.current !== session.user.id) {
            syncedUserIdRef.current = session.user.id;
            syncUserToCloudSql(session.user);
          }
        } else if (typeof window !== 'undefined') {
          const stored = localStorage.getItem('retail_calc_auth_user');
          if (stored) {
            try {
              const parsed = JSON.parse(stored);
              setUser((prev) => (prev?.id === parsed.id ? prev : parsed));
              onUserChangedRef.current?.(parsed);
            } catch {
              localStorage.removeItem('retail_calc_auth_user');
            }
          }
        }
      } catch (err) {
        console.warn('Session check warning:', err);
      } finally {
        if (isMounted) setLoading(false);
      }
    };

    const cancelIdleSession = scheduleBackgroundSync(() => {
      if (isMounted) {
        void getSession();
      }
    }, 120);

    const { data: { subscription } } = supabase.auth.onAuthStateChange(
      (_event, session) => {
        if (!isMounted) return;
        if (_event === 'PASSWORD_RECOVERY') {
          setActiveTab('update_password');
          setShowModal(true);
          setError(null);
          setSuccessMsg(null);
        }
        if (session?.user) {
          if (googleOAuthPendingRef.current) {
            clearGoogleOAuthWatchers(true);
          }
          setUser((prev) => (prev?.id === session.user.id ? prev : session.user));
          onUserChangedRef.current?.(session.user);
          if (syncedUserIdRef.current !== session.user.id) {
            syncedUserIdRef.current = session.user.id;
            syncUserToCloudSql(session.user, _event === 'SIGNED_IN' ? 'login' : 'heartbeat');
          }
        } else {
          if (typeof window !== 'undefined') {
            const stored = localStorage.getItem('retail_calc_auth_user');
            if (stored) {
              try {
                const parsed = JSON.parse(stored);
                setUser((prev) => (prev?.id === parsed.id ? prev : parsed));
                onUserChangedRef.current?.(parsed);
                return;
              } catch {
                localStorage.removeItem('retail_calc_auth_user');
              }
            }
          }
          setUser(null);
          syncedUserIdRef.current = null;
          onUserChangedRef.current?.(null);
          setLoading(false);
        }
      }
    );

    const handleAuthMessage = (event: MessageEvent) => {
      if (event.data?.type === 'SUPABASE_AUTH_SUCCESS') {
        clearGoogleOAuthWatchers(true);
        supabase.auth.getSession().then(({ data: { session } }) => {
          if (session?.user) {
            setUser(session.user);
            setShowModal(false);
            setIsFullPage(false);
            if (syncedUserIdRef.current !== session.user.id) {
              syncedUserIdRef.current = session.user.id;
              syncUserToCloudSql(session.user);
            }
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
        // Immediately terminate loading if popup closed, redirect returned, or user dismissed mobile picker tab
        if (!popup || popup.closed || elapsed > 350) {
          clearGoogleOAuthWatchers(true);
        }
      }
      supabase.auth.getSession().then(({ data: { session } }) => {
        if (session?.user && session.user.id !== syncedUserIdRef.current) {
          setUser(session.user);
          setShowModal(false);
          setIsFullPage(false);
          syncedUserIdRef.current = session.user.id;
          syncUserToCloudSql(session.user);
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
      isMounted = false;
      cancelIdleSession?.();
      clearGoogleOAuthWatchers(false);
      subscription.unsubscribe();
      window.removeEventListener('message', handleAuthMessage);
      window.removeEventListener('focus', handleReturnFromGooglePicker);
      window.removeEventListener('pageshow', handlePageShow);
      document.removeEventListener('visibilitychange', handleVisibilityChange);
    };
  }, [clearGoogleOAuthWatchers, supabase]);

  const handleRemoteRevokedSignOut = React.useCallback(async () => {
    if (remoteRevokeInProgressRef.current) return;
    remoteRevokeInProgressRef.current = true;
    try {
      const deviceId = getOrCreateClientDeviceId();
      if (typeof window !== 'undefined') {
        localStorage.removeItem('retail_calc_auth_user');
      }
      setShowSignOutConfirm(false);
      setUser(null);
      setActiveTab('google');
      setError(null);
      setSuccessMsg(null);
      setShowModal(false);
      setIsFullPage(false);
      setConfirmEraseData(false);
      setPrivacyNotice(null);
      syncedUserIdRef.current = null;
      onUserChangedRef.current?.(null);

      showNotification({
        id: 'remote-session-revoked',
        message: 'Signed out remotely from Security Settings',
        type: 'warning',
      });

      await Promise.allSettled([
        fetch('/api/auth/logout', {
          method: 'POST',
          headers: {
            'Content-Type': 'application/json',
            'x-device-id': deviceId,
          },
          body: JSON.stringify({ deviceId }),
        }),
        supabase.auth.signOut({ scope: 'local' }),
      ]);
    } finally {
      window.setTimeout(() => {
        remoteRevokeInProgressRef.current = false;
      }, 1500);
    }
  }, [supabase]);

  // Multi-device session heartbeat & real-time remote termination watcher
  // Coordinated across browser tabs with debouncing + 429 backoff to prevent rate limiting
  useEffect(() => {
    const activeUid = user?.id;
    if (!activeUid || activeUid === 'demo-user-pro') return;

    let cancelled = false;
    let inFlight = false;
    let debounceTimer: number | null = null;
    let backoffUntilMs = 0;
    let consecutive429s = 0;
    const deviceId = getOrCreateClientDeviceId();
    const heartbeatStorageKey = `calcmax_hb_ts_${activeUid}_${deviceId}`;
    const HEARTBEAT_MIN_GAP_MS = 90_000; // Cross-tab minimum 90s between heartbeats
    const HEARTBEAT_POLL_INTERVAL_MS = 180_000; // 3-minute steady-state visible polling

    const readLastHeartbeatMs = (): number => {
      try {
        const raw = window.localStorage.getItem(heartbeatStorageKey);
        const parsed = raw ? Number(raw) : 0;
        return Number.isFinite(parsed) ? parsed : 0;
      } catch {
        return 0;
      }
    };

    const writeLastHeartbeatMs = (ts: number) => {
      try {
        window.localStorage.setItem(heartbeatStorageKey, String(ts));
      } catch {
        // Ignore storage quota / private mode restrictions
      }
    };

    const runHeartbeat = async (force = false) => {
      if (cancelled || inFlight || remoteRevokeInProgressRef.current) return;
      const now = Date.now();
      if (now < backoffUntilMs) return;
      if (!force && now - readLastHeartbeatMs() < HEARTBEAT_MIN_GAP_MS) {
        return;
      }

      inFlight = true;
      writeLastHeartbeatMs(now);
      try {
        const {
          data: { session },
        } = await supabase.auth.getSession();
        const headers: Record<string, string> = {
          'Content-Type': 'application/json',
          'x-device-id': deviceId,
        };
        if (session?.access_token) {
          headers.Authorization = `Bearer ${session.access_token}`;
        }
        const res = await fetch('/api/auth/sessions', {
          method: 'POST',
          headers,
          body: JSON.stringify({ deviceId, mode: 'heartbeat' }),
        });
        if (cancelled) return;

        if (res.status === 429) {
          consecutive429s += 1;
          const retryHeader = Number(res.headers.get('retry-after') || '0');
          const backoffMs = Math.min(
            10 * 60_000,
            Math.max(retryHeader * 1000, 60_000 * Math.pow(2, consecutive429s - 1))
          );
          backoffUntilMs = Date.now() + backoffMs;
          return;
        }

        consecutive429s = 0;
        const data = await res.json().catch(() => ({}));
        if (data?.revoked) {
          void handleRemoteRevokedSignOut();
        }
      } catch {
        // Ignore transient network errors during heartbeat
      } finally {
        inFlight = false;
      }
    };

    const scheduleDebouncedHeartbeat = (delayMs = 1200) => {
      if (cancelled) return;
      if (debounceTimer !== null) {
        window.clearTimeout(debounceTimer);
      }
      debounceTimer = window.setTimeout(() => {
        debounceTimer = null;
        if (document.visibilityState === 'visible') {
          void runHeartbeat(false);
        }
      }, delayMs);
    };

    const onWindowFocus = () => {
      scheduleDebouncedHeartbeat(1200);
    };
    const onVisibility = () => {
      if (document.visibilityState === 'visible') {
        scheduleDebouncedHeartbeat(1200);
      }
    };

    let intervalId: number | null = null;
    let channel: any = null;
    const cancelIdleSetup = scheduleBackgroundSync(() => {
      if (cancelled) return;

      // Initial check (respects recent cross-tab heartbeat so opening new tabs doesn't spike traffic)
      scheduleDebouncedHeartbeat(400);

      intervalId = window.setInterval(() => {
        if (document.visibilityState === 'visible') {
          void runHeartbeat(false);
        }
      }, HEARTBEAT_POLL_INTERVAL_MS);

      window.addEventListener('focus', onWindowFocus);
      document.addEventListener('visibilitychange', onVisibility);

      // Real-time remote revocation listener via Supabase Realtime
      channel = supabase
        .channel(`active-session-${activeUid}-${deviceId}`)
        .on(
          'postgres_changes',
          {
            event: '*',
            schema: 'public',
            table: 'user_active_sessions',
            filter: `user_id=eq.${activeUid}`,
          },
          (payload: any) => {
            const row = payload?.new || payload?.old;
            if (!row || String(row.device_id || '') !== deviceId) return;
            if (payload.eventType === 'DELETE' || Boolean(payload?.new?.revoked_at)) {
              void handleRemoteRevokedSignOut();
            }
          }
        )
        .subscribe();
    }, 350);

    return () => {
      cancelled = true;
      cancelIdleSetup?.();
      if (debounceTimer !== null) {
        window.clearTimeout(debounceTimer);
      }
      if (intervalId !== null) {
        window.clearInterval(intervalId);
      }
      window.removeEventListener('focus', onWindowFocus);
      document.removeEventListener('visibilitychange', onVisibility);
      if (channel) {
        void supabase.removeChannel(channel);
      }
    };
  }, [user?.id, supabase, handleRemoteRevokedSignOut]);

  const syncUserToCloudSql = async (
    supabaseUser: SupabaseUser,
    sessionMode: 'login' | 'heartbeat' = 'heartbeat'
  ) => {
    try {
      setSyncing(true);
      setError(null);
      const { data: { session } } = await supabase.auth.getSession();
      if (!session?.access_token) return;
      const deviceId = getOrCreateClientDeviceId();
      const res = await fetch('/api/auth/sync', {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          Authorization: `Bearer ${session.access_token}`,
          'x-device-id': deviceId,
          'x-session-mode': sessionMode,
        },
      });
      if (res.ok) {
        onSyncHistoryRef.current?.();
      } else {
        const errData = await res.json().catch(() => ({}));
        if (errData?.revoked) {
          void handleRemoteRevokedSignOut();
          return;
        }
        console.warn('Cloud SQL auth sync info:', errData);
      }
    } catch (err: any) {
      console.warn('Note on Cloud SQL auth sync:', err?.message || err);
    } finally {
      setSyncing(false);
    }
  };

  const handleGoogleSignIn = async () => {
    clearGoogleOAuthWatchers(false);
    let waitingForExternalPicker = false;
    try {
      googleOAuthPendingRef.current = true;
      googleOAuthStartedAtRef.current = Date.now();
      setActionLoading(true);
      setError(null);
      const isEmbedded = typeof window !== 'undefined' && window.self !== window.top;
      const isMobile = isMobileViewportNow();

      if (isEmbedded) {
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
            : window.open(data.url, 'google_login_window', 'width=500,height=650,menubar=no,status=no');
          if (!popup) {
            setError('Popup blocked — allow or use Email');
          } else {
            googlePopupRef.current = popup;
            waitingForExternalPicker = true;
            // Poll popup closure so dismissing or canceling the Google picker ends loading immediately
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
                      setUser(session.user);
                      setShowModal(false);
                      setIsFullPage(false);
                      if (syncedUserIdRef.current !== session.user.id) {
                        syncedUserIdRef.current = session.user.id;
                        syncUserToCloudSql(session.user);
                      }
                    }
                  });
                }
              } catch {
                // Ignore cross-origin access errors; focus/visibility listeners also clear loading
              }
            }, 150);
            // Failsafe timeout so a detached tab can never cause an infinite loading loop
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
        // Safety fallback: if redirect is aborted/canceled or picker dismissed without unloading,
        // terminate loading cleanly instead of spinning indefinitely.
        googleSafetyTimerRef.current = window.setTimeout(() => {
          if (googleOAuthPendingRef.current) {
            clearGoogleOAuthWatchers(true);
          }
        }, 3500);
      }
    } catch (err: any) {
      clearGoogleOAuthWatchers(true);
      setError(err?.message || 'Google sign-in failed — use Email');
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
      setActionLoading(true);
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
        setError(gateData?.error || 'Too many attempts — try again soon');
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

        if (typeof window !== 'undefined') {
          localStorage.setItem('retail_calc_auth_user', JSON.stringify(data.user));
        }
        setUser(data.user);
        setShowModal(false);
        setIsFullPage(false);
        if (onUserChanged) onUserChanged(data.user);
        await syncUserToCloudSql(data.user, 'login');
        return;
      }

      // Surface unconfirmed email error directly with resend option instead of masking it as invalid password
      if (error && (error.message || '').toLowerCase().includes('email not confirmed')) {
        setPendingVerificationEmail(cleanEmail);
        setError(formatSupabaseEmailError(error, 'Email not confirmed.'));
        return;
      }

      // Fallback to backend email auth store only for legacy locally stored credentials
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
        setUser(fallbackData.user);
        setShowModal(false);
        setIsFullPage(false);
        if (onUserChanged) onUserChanged(fallbackData.user);
        onSyncHistoryRef.current?.();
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
      setActionLoading(false);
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
      setActionLoading(true);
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
          data: {
            full_name: cleanName,
          },
        },
      });

      const isAlreadyRegistered =
        (error &&
          (error.message.toLowerCase().includes('already registered') ||
            error.message.toLowerCase().includes('already exists'))) ||
        (data?.user && Array.isArray(data.user.identities) && data.user.identities.length === 0);

      const deviceId = getOrCreateClientDeviceId();

      if (isAlreadyRegistered) {
        // 1. Try signing in directly with Supabase in case password matches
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
          setUser(signInData.user);
          setShowModal(false);
          setIsFullPage(false);
          if (onUserChanged) onUserChanged(signInData.user);
          await syncUserToCloudSql(signInData.user, 'login');
          return;
        }

        if (signInErr && (signInErr.message || '').toLowerCase().includes('email not confirmed')) {
          setPendingVerificationEmail(cleanEmail);
          setError(formatSupabaseEmailError(signInErr, 'Email not confirmed yet'));
          setActiveTab('email_login');
          return;
        }

        setError('Account already exists — sign in');
        setActiveTab('email_login');
        return;
      }

      if (error) {
        setError(formatSupabaseEmailError(error, 'Could not create account'));
        return;
      }

      // If Supabase returned an active session (email auto-confirm is enabled), sign in immediately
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
        setUser(data.user);
        setShowModal(false);
        setIsFullPage(false);
        if (onUserChanged) onUserChanged(data.user);
        await syncUserToCloudSql(data.user, 'login');
        return;
      }

      // Email confirmation is required in Supabase (data.session is null): inform user honestly
      setPendingVerificationEmail(cleanEmail);
      setSuccessMsg('Account created — verify your email');
      setError(null);
      setResetSent(false);
      setActiveTab('email_login');
    } catch (err: any) {
      setError(formatSupabaseEmailError(err, 'Could not create account'));
    } finally {
      setActionLoading(false);
    }
  };

  const handleDemoSignIn = async () => {
    try {
      setActionLoading(true);
      setError(null);
      const demoUser: any = {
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
      setUser(demoUser);
      setShowModal(false);
      setIsFullPage(false);
      if (onUserChanged) onUserChanged(demoUser);
    } catch (err: any) {
      console.warn('Demo sign in warning:', err);
    } finally {
      setActionLoading(false);
    }
  };

  const handlePasswordReset = async (e?: React.FormEvent) => {
    if (e) e.preventDefault();
    if (!email || !email.trim()) {
      setError('Enter your email address first');
      return;
    }
    try {
      setActionLoading(true);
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
    } catch (err: any) {
      setError(formatSupabaseEmailError(err, 'Failed to send reset email'));
    } finally {
      setActionLoading(false);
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
      setActionLoading(true);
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
      setActionLoading(false);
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
      setActionLoading(true);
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
          console.warn('Supabase updateUser warning:', error.message);
          updateErrMsg = error.message;
        }
      } catch (authErr: any) {
        console.warn('Supabase auth update notice:', authErr);
        updateErrMsg = authErr?.message || '';
      }

      // 2. Sync password hash & audit log via backend API
      let serverAdminUpdated = false;
      try {
        const { data: { session } } = await supabase.auth.getSession();
        const token = session?.access_token;
        const currentEmail = email?.trim() || user?.email || session?.user?.email;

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

      setSuccessMsg('Your password has been changed successfully!');
      setPassword(newPassword);
      setNewPassword('');
      setConfirmPassword('');
      setOtpCode('');
      setResetSent(false);
      if (user) {
        setActiveTab('google');
      } else {
        setActiveTab('email_login');
      }
    } catch (err: any) {
      setError(err?.message || 'Failed to update password. Link may have expired.');
    } finally {
      setActionLoading(false);
    }
  };

  const handleSignOut = async () => {
    try {
      const deviceId = getOrCreateClientDeviceId();
      const {
        data: { session },
      } = await supabase.auth.getSession().catch(() => ({ data: { session: null } }));
      if (typeof window !== 'undefined') {
        localStorage.removeItem('retail_calc_auth_user');
        if ('serviceWorker' in navigator) {
          navigator.serviceWorker.controller?.postMessage({ type: 'CLEAR_API_CACHE' });
        }
      }
      // Apply local session & stay on Profile Settings view after falling animation finishes
      setShowSignOutConfirm(false);
      setUser(null);
      setActiveTab('google');
      setError(null);
      setSuccessMsg(null);
      setShowModal(false);
      setIsFullPage(false);
      setConfirmEraseData(false);
      setPrivacyNotice(null);
      syncedUserIdRef.current = null;
      if (onUserChanged) onUserChanged(null);

      // Revoke ONLY this device's server session & local Supabase session so other devices stay signed in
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

  signOutFnRef.current = handleSignOut;

  const triggerSignOutFlow = () => {
    if (onRequestSignOut) {
      onRequestSignOut();
    } else {
      setShowSignOutConfirm(true);
    }
  };

  const handleExportMyData = async () => {
    try {
      setActionLoading(true);
      setPrivacyNotice(null);
      const { data: { session } } = await supabase.auth.getSession();
      const res = await fetch('/api/privacy', {
        headers: session?.access_token ? { Authorization: `Bearer ${session.access_token}` } : undefined,
      });
      if (!res.ok) {
        setPrivacyNotice('Cloud archive unavailable');
        return;
      }
      const data = await res.json();
      const blob = new Blob([JSON.stringify(data, null, 2)], { type: 'application/json' });
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = `calculator-max-privacy-export-${formatLocalDateKey()}.json`;
      document.body.appendChild(a);
      a.click();
      document.body.removeChild(a);
      URL.revokeObjectURL(url);
      setPrivacyNotice('Privacy archive exported');
    } catch {
      setPrivacyNotice('Export failed');
    } finally {
      setActionLoading(false);
    }
  };

  const handleEraseMyData = async () => {
    try {
      setActionLoading(true);
      setPrivacyNotice(null);
      const { data: { session } } = await supabase.auth.getSession();
      const res = await fetch('/api/privacy', {
        method: 'DELETE',
        headers: session?.access_token ? { Authorization: `Bearer ${session.access_token}` } : undefined,
      });
      if (res.ok) {
        if (typeof window !== 'undefined') {
          localStorage.removeItem('retail_calc_auth_user');
          if (user?.id) {
            localStorage.removeItem(`retail-calc-history-${user.id}`);
          }
        }
        await supabase.auth.signOut().catch(() => {});
        setUser(null);
        setConfirmEraseData(false);
        setShowModal(false);
        setIsFullPage(false);
        if (onUserChanged) onUserChanged(null);
      } else {
        setPrivacyNotice('Cloud erasure failed');
      }
    } catch {
      setPrivacyNotice('Erasure request failed');
    } finally {
      setActionLoading(false);
    }
  };

  if (loading && !compactProfile && !headless) {
    return (
      <div className="flex items-center gap-2 bg-white/20 backdrop-blur-md px-3 py-1.5 rounded-2xl border border-white/30 text-white/80 text-xs">
        <RefreshCw className="w-3.5 h-3.5 animate-spin" />
        <span className="hidden sm:inline">Checking auth...</span>
      </div>
    );
  }

  return (
    <>
      {headless ? null : compactProfile ? (
        <button
          type="button"
          data-glass="profile-icon"
          onClick={() => {
            if (onProfileTrigger) {
              onProfileTrigger();
            } else {
              setShowModal(true);
              setIsFullPage(true);
            }
          }}
          className="w-[42px] h-[42px] min-w-[42px] min-h-[42px] flex items-center justify-center rounded-full transition-all cursor-pointer focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-blue-500 shrink-0"
          aria-label="Open Profile & Account Settings"
          title={user ? `Profile: ${user.user_metadata?.full_name || user.email}` : 'Profile & Sign In'}
        >
          {user ? (
            user.user_metadata?.avatar_url ? (
              <img
                src={user.user_metadata.avatar_url}
                alt={user.user_metadata?.full_name || 'Profile'}
                className="w-8 h-8 rounded-full object-cover"
                referrerPolicy="no-referrer"
              />
            ) : (
              <span className="font-extrabold text-sm leading-none">
                {((user.user_metadata?.full_name || user.email || 'U')[0] || 'U').toUpperCase()}
              </span>
            )
          ) : (
            <User className="w-[18px] h-[18px] stroke-[2.2]" />
          )}
        </button>
      ) : (
        <div className="flex items-center gap-2">
          {user ? (
            <div className="flex items-center gap-2 bg-white/20 backdrop-blur-md px-3 py-1.5 rounded-2xl border border-white/30 hover:bg-white/30 transition-all">
              <button
                type="button"
                onClick={() => setShowModal(true)}
                className="flex items-center gap-2 text-left focus:outline-none cursor-pointer"
              >
                {user.user_metadata?.avatar_url ? (
                  <img
                    src={user.user_metadata.avatar_url}
                    alt={user.user_metadata?.full_name || 'User'}
                    className="w-6 h-6 rounded-full border border-white/50 object-cover"
                  />
                ) : (
                  <div className="w-6 h-6 rounded-full bg-blue-100 text-blue-700 font-bold text-xs flex items-center justify-center">
                    {((user.user_metadata?.full_name || user.email || (user.is_anonymous ? 'Guest' : 'User'))[0] || 'U').toUpperCase()}
                  </div>
                )}
                <div className="hidden md:flex flex-col min-w-0">
                  <span className="text-xs font-extrabold text-white truncate max-w-[100px]">
                    {user.user_metadata?.full_name || (user.is_anonymous ? 'Guest User' : user.email?.split('@')[0])}
                  </span>
                  <span className="text-[9px] text-emerald-200 flex items-center gap-0.5">
                    <Database className="w-2.5 h-2.5" /> Cloud Synced
                  </span>
                </div>
              </button>
              <AnimatedLogoutButton
                onClick={triggerSignOutFlow}
                size="sm"
                variant="trigger"
                isConfirmOpen={showSignOutConfirm || isSignOutConfirmOpen}
                className="ml-1"
              />
            </div>
          ) : (
            <div className="flex items-center gap-1.5">
              <button
                type="button"
                data-glass="signin-btn"
                onClick={() => {
                  setShowModal(true);
                  setIsFullPage(true);
                }}
                className="flex items-center gap-1.5 px-3.5 py-2 sm:px-4 sm:py-2 rounded-2xl font-bold text-xs sm:text-sm transition-all hover:scale-105 active:scale-95 cursor-pointer"
              >
                <LogIn className="w-4 h-4" />
                <span>Sign In</span>
              </button>
            </div>
          )}
        </div>
      )}

      {/* Full-Page Login Overlay - Portalled directly to document.body with 120Hz native transitions */}
      {mounted && createPortal(
        <AnimatePresence>
          {showModal && (
            <motion.div
              key="auth-modal-portal-backdrop"
              id="auth-modal-portal-backdrop"
              initial={{ opacity: 0 }}
              animate={{ opacity: 1 }}
              exit={{ opacity: 0 }}
              transition={BACKDROP_TRANSITION}
              style={{ willChange: 'opacity' }}
              className="fixed inset-0 z-[9999] bg-slate-950/30 w-full h-[100dvh] min-h-[100dvh] overflow-hidden flex flex-col"
            >
              <motion.div
                initial={{ opacity: 0, y: 18 }}
                animate={{ opacity: 1, y: 0, transition: SIGNIN_ENTER_TRANSITION }}
                exit={{ opacity: 0, y: 14, transition: SIGNIN_EXIT_TRANSITION }}
                style={GPU_STYLE}
                onClick={(e) => e.stopPropagation()}
                className="relative bg-white dark:bg-slate-950 w-full h-[100dvh] min-h-[100dvh] overflow-hidden flex flex-col flex-1"
              >
                {/* Prominent Bottom-Right Back to Calculator Button (pinned cleanly inside shell so zero jump on animation settle) */}
                <motion.button
                  type="button"
                  data-glass="back-btn"
                  data-motion-control="true"
                  whileHover={{ y: -2, scale: 1.02 }}
                  whileTap={{ scale: 0.96 }}
                  transition={SPRING_SNAPPY}
                  style={GPU_STYLE}
                  onClick={() => {
                    clearGoogleOAuthWatchers(true);
                    setShowModal(false);
                  }}
                  className="absolute bottom-[max(1.5rem,calc(1rem+env(safe-area-inset-bottom,0px)))] right-6 z-50 flex items-center gap-2.5 px-5 py-3.5 sm:px-6 sm:py-4 min-h-[48px] font-extrabold text-sm sm:text-base rounded-2xl transition-colors cursor-pointer"
                  title="Close and return to Calculator"
                >
                  <ArrowLeft className="w-5 h-5 shrink-0" />
                  <span>Back to Calculator</span>
                </motion.button>

                {/* Scrollable Sign-In Content Container */}
                <div className="w-full flex-1 min-h-0 overflow-y-auto overscroll-y-contain flex flex-col md:flex-row">
                {/* Mobile Top Header Bar */}
                <div
                  data-sticky-secondary-header="true"
                  className="flex md:hidden items-center justify-between px-4 pt-[max(0.875rem,env(safe-area-inset-top,0px))] pb-3 bg-transparent backdrop-blur-lg sticky top-0 z-40 shrink-0"
                >
                  <div className="flex items-center gap-2">
                    <div className="w-8 h-8 bg-blue-600 rounded-xl flex items-center justify-center text-white shadow-xs">
                      <Calculator className="w-4 h-4" />
                    </div>
                    <span className="font-extrabold text-base text-slate-800 dark:text-slate-100">
                      Calculator <span className="text-blue-600 dark:text-sky-400">Max</span>
                    </span>
                  </div>
                </div>

            {/* Left Branding Container */}
            <div className="hidden md:flex md:w-5/12 lg:w-1/2 min-h-[100dvh] bg-gradient-to-br from-blue-700 via-indigo-800 to-slate-900 p-10 lg:p-14 flex-col justify-between text-white relative shrink-0">
              <div className="relative z-10 space-y-6">
                <div className="flex items-center gap-3">
                  <div className="w-12 h-12 bg-white/20 rounded-2xl flex items-center justify-center backdrop-blur-md border border-white/30 shadow-lg">
                    <Calculator className="w-6 h-6 text-white" />
                  </div>
                  <div>
                    <h2 className="text-2xl font-extrabold tracking-tight text-white leading-tight">
                      Calculator <span className="text-blue-300">Max</span>
                    </h2>
                    <p className="text-blue-200/80 text-xs font-semibold uppercase tracking-widest">
                      Pro Workspace
                    </p>
                  </div>
                </div>

                <div className="space-y-4 pt-8">
                  <h3 className="text-3xl lg:text-4xl font-black leading-tight tracking-tight">
                    Secure your <br />
                    <span className="text-transparent bg-clip-text bg-gradient-to-r from-blue-300 to-emerald-200">
                      financial data.
                    </span>
                  </h3>
                  <p className="text-sm text-blue-100/90 max-w-sm truncate">
                    Sync EMI, Wishlist, and calculation history.
                  </p>
                </div>
              </div>

              <div className="relative z-10 mt-12 bg-white/10 backdrop-blur-md border border-white/20 rounded-2xl p-5 shadow-lg">
                <div className="flex items-center gap-3">
                  <ShieldCheck className="w-5 h-5 text-emerald-300 shrink-0" />
                  <h4 className="font-bold text-sm truncate">Encrypted Cloud Sync</h4>
                </div>
              </div>
            </div>

            {/* Right Form Container */}
            <div className="w-full md:w-7/12 lg:w-1/2 min-h-[calc(100dvh-57px)] md:min-h-[100dvh] p-6 pb-24 sm:p-10 sm:pb-24 md:p-14 md:pb-24 flex flex-col justify-center overflow-y-auto bg-white dark:bg-slate-950">
              {user && activeTab !== 'update_password' ? (
                <div className="flex-1 flex flex-col items-center justify-center text-center space-y-4">
                  <div className="w-20 h-20 bg-emerald-100 dark:bg-emerald-950/70 rounded-full flex items-center justify-center text-emerald-600 dark:text-emerald-400 mb-2 border border-emerald-200 dark:border-emerald-500/40">
                    <CheckCircle2 className="w-10 h-10" />
                  </div>
                  <div>
                    <h3 className="text-2xl font-extrabold text-slate-800 dark:text-slate-100">
                      Welcome back, {user.user_metadata?.full_name || 'User'}!
                    </h3>
                    <p className="text-sm text-slate-500 dark:text-slate-400 mt-2 max-w-sm mx-auto">
                      Your session is authenticated and securely connected.
                    </p>
                  </div>
                  <div className="flex flex-col sm:flex-row gap-3 mt-4">
                    <button
                      type="button"
                      onClick={() => {
                        setShowModal(false);
                      }}
                      className="px-6 py-2.5 bg-blue-600 hover:bg-blue-700 text-white font-bold rounded-xl shadow-md transition-all flex items-center justify-center gap-2 cursor-pointer"
                    >
                      <span>Return to Application</span>
                      <ArrowRight className="w-4 h-4" />
                    </button>
                    {getAuthProviderInfo(user).isEmailPassword && (
                      <button
                        type="button"
                        onClick={() => {
                          setActiveTab('update_password');
                          setError(null);
                          setSuccessMsg(null);
                        }}
                        className="px-5 py-2.5 bg-indigo-50 dark:bg-indigo-950/60 hover:bg-indigo-100 dark:hover:bg-indigo-900/70 text-indigo-700 dark:text-indigo-300 font-bold rounded-xl border border-indigo-200 dark:border-indigo-500/40 transition-all flex items-center justify-center gap-2 cursor-pointer"
                      >
                        <KeyRound className="w-4 h-4" />
                        <span>Change Password</span>
                      </button>
                    )}
                    <AnimatedLogoutButton
                      onClick={triggerSignOutFlow}
                      size="md"
                      variant="trigger"
                      isConfirmOpen={showSignOutConfirm || isSignOutConfirmOpen}
                    />
                  </div>

                  {/* Privacy, Encryption & Compliance Controls */}
                  <div
                    data-delete-modal="true"
                    className="relative w-full max-w-md bg-slate-50 dark:bg-slate-900 border border-slate-200/80 dark:border-slate-700/80 rounded-2xl p-4 text-left space-y-3 mt-2 overflow-hidden isolate"
                  >
                    <div className="flex items-center justify-between gap-2">
                      <div className="flex items-center gap-2 text-xs font-bold text-slate-800 dark:text-slate-100">
                        <ShieldCheck className="w-4 h-4 text-emerald-600 dark:text-emerald-400 shrink-0" />
                        <span>Security & Data Privacy</span>
                      </div>
                      <span className="text-[10px] font-bold text-emerald-700 dark:text-emerald-300 bg-emerald-50 dark:bg-emerald-950/70 border border-emerald-200 dark:border-emerald-500/40 px-2 py-0.5 rounded-md">
                        AES-256-GCM + TLS
                      </span>
                    </div>

                    {privacyNotice && (
                      <CompactStatusBanner
                        type={privacyNotice.toLowerCase().includes('exported') ? 'success' : 'error'}
                        message={privacyNotice}
                        className="w-full"
                      />
                    )}

                    <div className="flex flex-wrap gap-2 overflow-hidden">
                      <button
                        type="button"
                        onClick={handleExportMyData}
                        disabled={actionLoading}
                        className="flex-1 min-w-[140px] py-2 px-3 bg-white dark:bg-slate-800 hover:bg-slate-100 dark:hover:bg-slate-700 text-slate-700 dark:text-slate-200 border border-slate-200 dark:border-slate-700 rounded-xl text-xs font-bold flex items-center justify-center gap-1.5 transition-colors cursor-pointer disabled:opacity-50"
                      >
                        <Download className="w-3.5 h-3.5" />
                        <span>Export My Data</span>
                      </button>

                      {!confirmEraseData ? (
                        <button
                          type="button"
                          onClick={() => setConfirmEraseData(true)}
                          disabled={actionLoading}
                          className="flex-1 min-w-[140px] py-2 px-3 bg-white dark:bg-slate-800 hover:bg-rose-50 dark:hover:bg-rose-950/60 text-rose-600 dark:text-rose-400 border border-rose-200 dark:border-rose-500/40 rounded-xl text-xs font-bold flex items-center justify-center gap-1.5 transition-colors cursor-pointer disabled:opacity-50"
                        >
                          <Trash2 className="w-3.5 h-3.5" />
                          <span>Erase Cloud Data</span>
                        </button>
                      ) : (
                        <div className="relative w-full flex items-center justify-end gap-2 pt-1 pb-1 -mb-1 overflow-hidden">
                          <button
                            type="button"
                            onClick={() => setConfirmEraseData(false)}
                            disabled={actionLoading}
                            className="py-2.5 px-3.5 bg-slate-200 dark:bg-slate-700 hover:bg-slate-300 dark:hover:bg-slate-600 text-slate-700 dark:text-slate-100 rounded-xl text-xs font-bold cursor-pointer"
                          >
                            Cancel
                          </button>
                          <AnimatedDeleteButton
                            onConfirm={handleEraseMyData}
                            disabled={actionLoading}
                            label="Delete"
                          />
                        </div>
                      )}
                    </div>
                  </div>

                  {syncing && (
                    <div className="flex items-center justify-center gap-2 text-xs font-semibold text-blue-600 dark:text-sky-400 bg-blue-50 dark:bg-blue-950/60 px-4 py-2 rounded-full animate-pulse mt-4">
                      <RefreshCw className="w-3.5 h-3.5 animate-spin" />
                      <span>Syncing your data...</span>
                    </div>
                  )}
                </div>
              ) : (
                <div className="flex-1 max-w-md w-full mx-auto flex flex-col justify-center relative">
                  <div className="mb-6 text-center md:text-left">
                    <h3 className="text-2xl sm:text-3xl font-extrabold text-slate-900 dark:text-white tracking-tight">
                      {activeTab === 'forgot_password'
                        ? 'Reset Password'
                        : activeTab === 'update_password'
                        ? 'Set New Password'
                        : activeTab === 'email_signup'
                        ? 'Create Account'
                        : 'Sign In'}
                    </h3>
                  </div>

                  {activeTab !== 'forgot_password' && activeTab !== 'update_password' && (
                    <LayoutGroup id="auth-modal-segmented-tabs">
                      <div className="relative flex gap-1 mb-7 bg-slate-100 dark:bg-slate-900 p-1 rounded-2xl border border-transparent dark:border-slate-800">
                        <button
                          type="button"
                          data-motion-control="true"
                          onClick={() => {
                            setActiveTab('google');
                            setError(null);
                            setSuccessMsg(null);
                            setResetSent(false);
                          }}
                          className={`relative flex-1 py-2.5 text-xs font-bold rounded-xl transition-colors cursor-pointer ${
                            activeTab === 'google' ? 'text-slate-900 dark:text-white' : 'text-slate-500 dark:text-slate-400 hover:text-slate-700 dark:hover:text-slate-200'
                          }`}
                        >
                          {activeTab === 'google' && (
                            <motion.span
                              layoutId="auth-modal-tab-pill"
                              transition={SPRING_PILL}
                              style={GPU_STYLE}
                              className="absolute inset-0 rounded-xl bg-white dark:bg-slate-800 shadow-sm"
                              aria-hidden="true"
                            />
                          )}
                          <span className="relative z-10">Google</span>
                        </button>
                        <button
                          type="button"
                          data-motion-control="true"
                          onClick={() => {
                            setActiveTab('email_login');
                            setError(null);
                            setSuccessMsg(null);
                            setResetSent(false);
                          }}
                          className={`relative flex-1 py-2.5 text-xs font-bold rounded-xl transition-colors cursor-pointer ${
                            activeTab === 'email_login' || activeTab === 'email_signup'
                              ? 'text-slate-900 dark:text-white'
                              : 'text-slate-500 dark:text-slate-400 hover:text-slate-700 dark:hover:text-slate-200'
                          }`}
                        >
                          {(activeTab === 'email_login' || activeTab === 'email_signup') && (
                            <motion.span
                              layoutId="auth-modal-tab-pill"
                              transition={SPRING_PILL}
                              style={GPU_STYLE}
                              className="absolute inset-0 rounded-xl bg-white dark:bg-slate-800 shadow-sm"
                              aria-hidden="true"
                            />
                          )}
                          <span className="relative z-10">Email</span>
                        </button>
                      </div>
                    </LayoutGroup>
                  )}

                  <AnimatePresence mode="wait" initial={false}>
                  {/* Tab 1: Google OAuth */}
                  {activeTab === 'google' && (
                    <motion.div
                      key="auth-tab-google"
                      initial={{ opacity: 0, x: -10 }}
                      animate={{ opacity: 1, x: 0 }}
                      exit={{ opacity: 0, x: -10 }}
                      transition={FAST_FADE_TRANSITION}
                      style={GPU_STYLE}
                      className="space-y-4 pt-1"
                    >
                      <motion.button
                        type="button"
                        data-motion-control="true"
                        whileHover={actionLoading ? undefined : { y: -1, scale: 1.008 }}
                        whileTap={actionLoading ? undefined : { scale: 0.98 }}
                        transition={SPRING_SNAPPY}
                        style={GPU_STYLE}
                        onClick={handleGoogleSignIn}
                        disabled={actionLoading}
                        className="relative overflow-hidden w-full min-h-[52px] py-3.5 px-4 bg-white dark:bg-slate-900 border-2 border-slate-200 dark:border-slate-700 hover:border-slate-300 dark:hover:border-slate-600 hover:bg-slate-50 dark:hover:bg-slate-800 text-slate-800 dark:text-slate-100 font-bold text-sm rounded-2xl shadow-sm transition-colors flex items-center justify-center gap-3 cursor-pointer disabled:opacity-80 disabled:cursor-wait"
                      >
                        <AnimatePresence mode="wait" initial={false}>
                          {actionLoading ? (
                            <motion.span
                              key="google-connecting"
                              initial={{ opacity: 0, y: 4 }}
                              animate={{ opacity: 1, y: 0 }}
                              exit={{ opacity: 0, y: -4 }}
                              transition={FAST_FADE_TRANSITION}
                              className="inline-flex items-center justify-center gap-2.5 text-slate-700 dark:text-slate-200"
                            >
                              <RefreshCw className="w-4.5 h-4.5 animate-spin text-blue-600 dark:text-sky-400 shrink-0" />
                              <span>Connecting to Google...</span>
                            </motion.span>
                          ) : (
                            <motion.span
                              key="google-idle"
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
                      <p className="text-center text-xs text-slate-500 dark:text-slate-400 font-medium pt-2">
                        Fastest method. No password required.
                      </p>
                    </motion.div>
                  )}

                  {/* Tab 2: Email Authentication */}
                  {(activeTab === 'email_login' || activeTab === 'email_signup') && !emailLoginEnabled && (
                    <motion.div
                      key="auth-tab-email-closed"
                      initial={{ opacity: 0, x: 10 }}
                      animate={{ opacity: 1, x: 0 }}
                      exit={{ opacity: 0, x: 10 }}
                      transition={FAST_FADE_TRANSITION}
                      style={GPU_STYLE}
                      className="rounded-2xl border border-amber-200 dark:border-amber-500/40 bg-amber-50/80 dark:bg-amber-950/35 p-6 text-center space-y-4"
                    >
                      <div className="w-12 h-12 rounded-2xl bg-amber-500/15 dark:bg-amber-500/20 border border-amber-500/30 text-amber-700 dark:text-amber-300 flex items-center justify-center mx-auto">
                        <Lock className="w-6 h-6" />
                      </div>
                      <div className="space-y-1.5">
                        <span className="inline-flex items-center px-3 py-1 rounded-lg bg-amber-500/20 dark:bg-amber-500/25 border border-amber-500/35 text-[11px] font-black uppercase tracking-[0.16em] text-amber-900 dark:text-amber-200">
                          TEMPORARY CLOSE
                        </span>
                        <h4 className="text-base font-extrabold text-slate-900 dark:text-white pt-1 truncate">
                          Email Login Temporarily Closed
                        </h4>
                        <p className="text-xs text-slate-600 dark:text-slate-300 truncate max-w-xs mx-auto">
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
                        className="w-full py-2.5 px-4 rounded-xl bg-slate-900 dark:bg-white text-white dark:text-slate-900 font-bold text-xs hover:opacity-90 transition-opacity cursor-pointer"
                      >
                        Switch to Google Sign-In
                      </button>
                    </motion.div>
                  )}

                  {(activeTab === 'email_login' || activeTab === 'email_signup') && emailLoginEnabled && (
                    <motion.form
                      key={activeTab}
                      initial={{ opacity: 0, x: 10 }}
                      animate={{ opacity: 1, x: 0 }}
                      exit={{ opacity: 0, x: 10 }}
                      transition={FAST_FADE_TRANSITION}
                      style={GPU_STYLE}
                      onSubmit={activeTab === 'email_login' ? handleEmailSignIn : handleEmailSignUp}
                      className="space-y-4"
                    >
                      {activeTab === 'email_signup' && (
                        <div>
                          <label className="block text-xs font-semibold text-slate-700 dark:text-slate-300 mb-1">
                            Full Name <span className="text-slate-400 font-normal">(Optional)</span>
                          </label>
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
                              placeholder="Enter full name"
                              className="w-full bg-white dark:bg-slate-900 text-slate-900 dark:text-slate-100 font-medium placeholder:text-slate-400 dark:placeholder:text-slate-500 border border-slate-300 dark:border-slate-700 rounded-xl py-2.5 pl-10 pr-4 text-sm focus:outline-none focus:border-blue-600 focus:ring-2 focus:ring-blue-100 dark:focus:ring-blue-900/50 transition-all shadow-xs"
                            />
                          </div>
                        </div>
                      )}
                      <div>
                        <label className="block text-xs font-semibold text-slate-700 dark:text-slate-300 mb-1">
                          Email Address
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
                            placeholder="name@example.com"
                            className="w-full bg-white dark:bg-slate-900 text-slate-900 dark:text-slate-100 font-medium placeholder:text-slate-400 dark:placeholder:text-slate-500 border border-slate-300 dark:border-slate-700 rounded-xl py-2.5 pl-10 pr-4 text-sm focus:outline-none focus:border-blue-600 focus:ring-2 focus:ring-blue-100 dark:focus:ring-blue-900/50 transition-all shadow-xs"
                          />
                        </div>
                      </div>
                      <div>
                        <label className="block text-xs font-semibold text-slate-700 dark:text-slate-300 mb-1">
                          Password
                        </label>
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
                            className="w-full bg-white dark:bg-slate-900 text-slate-900 dark:text-slate-100 font-medium placeholder:text-slate-400 dark:placeholder:text-slate-500 border border-slate-300 dark:border-slate-700 rounded-xl py-2.5 pl-10 pr-10 text-sm focus:outline-none focus:border-blue-600 focus:ring-2 focus:ring-blue-100 dark:focus:ring-blue-900/50 transition-all shadow-xs"
                          />
                          <div className="absolute inset-y-0 right-2 flex items-center">
                            <button
                              type="button"
                              onClick={() => setShowPassword(!showPassword)}
                              className="text-slate-400 hover:text-slate-600 dark:hover:text-slate-200 cursor-pointer p-1.5 rounded-lg"
                              aria-label={showPassword ? 'Hide password' : 'Show password'}
                            >
                              {showPassword ? <EyeOff className="w-4 h-4" /> : <Eye className="w-4 h-4" />}
                            </button>
                          </div>
                        </div>
                        {activeTab === 'email_login' && (
                          <div className="flex justify-end mt-1.5">
                            <button
                              type="button"
                              onClick={() => {
                                setActiveTab('forgot_password');
                                setError(null);
                                setResetSent(false);
                              }}
                              className="text-xs font-semibold text-blue-600 dark:text-sky-400 hover:text-blue-700 dark:hover:text-sky-300 hover:underline cursor-pointer transition-colors"
                            >
                              Forgot Password?
                            </button>
                          </div>
                        )}
                      </div>
                      {pendingVerificationEmail && activeTab === 'email_login' && (
                        <div className="bg-amber-50 dark:bg-amber-950/50 border border-amber-200 dark:border-amber-500/40 rounded-xl p-3 flex items-center justify-between gap-2 text-xs text-amber-900 dark:text-amber-200">
                          <span className="truncate min-w-0">
                            Verify <strong>{pendingVerificationEmail}</strong>
                          </span>
                          <button
                            type="button"
                            onClick={handleResendVerification}
                            disabled={resendingVerification}
                            className="px-3 py-1.5 bg-white dark:bg-slate-900 border border-amber-300 dark:border-amber-500/50 text-amber-900 dark:text-amber-200 font-bold rounded-lg hover:bg-amber-100/60 transition-colors cursor-pointer disabled:opacity-50 shrink-0"
                          >
                            {resendingVerification ? 'Sending...' : 'Resend Verification Email'}
                          </button>
                        </div>
                      )}
                      <button
                        type="submit"
                        disabled={actionLoading}
                        className="w-full py-3 bg-blue-600 hover:bg-blue-700 text-white font-bold text-sm rounded-xl shadow-md transition-all flex items-center justify-center gap-2 cursor-pointer disabled:opacity-50 mt-2"
                      >
                        {actionLoading ? (
                          <RefreshCw className="w-4 h-4 animate-spin" />
                        ) : activeTab === 'email_login' ? (
                          <>
                            <LogIn className="w-4 h-4" />
                            <span>Sign In with Email</span>
                          </>
                        ) : (
                          <>
                            <UserPlus className="w-4 h-4" />
                            <span>Create Account</span>
                          </>
                        )}
                      </button>
                      <div className="text-center pt-2">
                        {activeTab === 'email_login' ? (
                          <p className="text-xs text-slate-500 dark:text-slate-400">
                            Don&apos;t have an account?{' '}
                            <button
                              type="button"
                              onClick={() => {
                                setActiveTab('email_signup');
                                setError(null);
                                setSuccessMsg(null);
                                setResetSent(false);
                              }}
                              className="font-bold text-blue-600 dark:text-sky-400 hover:underline cursor-pointer"
                            >
                              Register here
                            </button>
                          </p>
                        ) : (
                          <p className="text-xs text-slate-500 dark:text-slate-400">
                            Already have an account?{' '}
                            <button
                              type="button"
                              onClick={() => {
                                setActiveTab('email_login');
                                setError(null);
                                setSuccessMsg(null);
                                setResetSent(false);
                              }}
                              className="font-bold text-blue-600 dark:text-sky-400 hover:underline cursor-pointer"
                            >
                              Sign in here
                            </button>
                          </p>
                        )}
                      </div>
                    </motion.form>
                  )}

                  {/* Tab: Forgot Password Prompt UI */}
                  {activeTab === 'forgot_password' && (
                    <motion.div
                      key="auth-tab-forgot"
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
                                disabled={actionLoading || !otpCode.trim()}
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
                              }}
                              className="flex-1 py-2.5 bg-emerald-600 hover:bg-emerald-700 text-white font-bold text-xs rounded-xl shadow-sm transition-all cursor-pointer"
                            >
                              Return to Sign In
                            </button>
                            <button
                              type="button"
                              onClick={handlePasswordReset}
                              disabled={actionLoading}
                              className="py-2.5 px-4 bg-white border border-emerald-300 text-emerald-800 font-semibold text-xs rounded-xl hover:bg-emerald-50 transition-all cursor-pointer disabled:opacity-50"
                            >
                              {actionLoading ? 'Sending...' : 'Resend Link'}
                            </button>
                          </div>
                        </div>
                      ) : (
                        <form onSubmit={handlePasswordReset} className="space-y-4">

                          <div>
                            <label className="block text-xs font-semibold text-slate-700 dark:text-slate-300 mb-1">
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
                                placeholder="name@example.com"
                                className="w-full bg-white dark:bg-slate-900 text-slate-900 dark:text-slate-100 font-medium placeholder:text-slate-400 dark:placeholder:text-slate-500 border border-slate-300 dark:border-slate-700 rounded-xl py-2.5 pl-10 pr-4 text-sm focus:outline-none focus:border-blue-600 focus:ring-2 focus:ring-blue-100 dark:focus:ring-blue-900/50 transition-all shadow-xs"
                              />
                            </div>
                          </div>

                          <button
                            type="submit"
                            disabled={actionLoading}
                            className="w-full py-3 bg-blue-600 hover:bg-blue-700 text-white font-bold text-sm rounded-xl shadow-md transition-all flex items-center justify-center gap-2 cursor-pointer disabled:opacity-50 mt-2"
                          >
                            {actionLoading ? (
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
                              className="text-xs font-semibold text-slate-500 dark:text-slate-400 hover:text-slate-800 dark:hover:text-slate-200 hover:underline cursor-pointer"
                            >
                              Remember your password? Back to Sign In
                            </button>
                          </div>
                        </form>
                      )}
                    </motion.div>
                  )}

                  {/* Tab: Update Password */}
                  {activeTab === 'update_password' && (
                    <motion.form
                      key="auth-tab-update-pw"
                      initial={{ opacity: 0, x: 10 }}
                      animate={{ opacity: 1, x: 0 }}
                      exit={{ opacity: 0, x: 10 }}
                      transition={FAST_FADE_TRANSITION}
                      style={GPU_STYLE}
                      onSubmit={handleUpdatePassword}
                      className="space-y-4"
                    >

                      <div>
                        <label className="block text-xs font-semibold text-slate-700 dark:text-slate-300 mb-1">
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
                              setNewPassword(
                                clampChars(e.target.value, UI_INPUT_LIMITS.passwordChars)
                              )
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
                            className="w-full bg-white dark:bg-slate-900 text-slate-900 dark:text-slate-100 font-medium placeholder:text-slate-400 dark:placeholder:text-slate-500 border border-slate-300 dark:border-slate-700 rounded-xl py-2.5 pl-10 pr-10 text-sm focus:outline-none focus:border-blue-600 focus:ring-2 focus:ring-blue-100 dark:focus:ring-blue-900/50 transition-all shadow-xs"
                          />
                          <div className="absolute inset-y-0 right-2 flex items-center">
                            <button
                              type="button"
                              onClick={() => setShowPassword(!showPassword)}
                              className="text-slate-400 hover:text-slate-600 dark:hover:text-slate-200 cursor-pointer p-1.5 rounded-lg"
                              aria-label={showPassword ? 'Hide password' : 'Show password'}
                            >
                              {showPassword ? <EyeOff className="w-4 h-4" /> : <Eye className="w-4 h-4" />}
                            </button>
                          </div>
                        </div>
                      </div>

                      <div>
                        <label className="block text-xs font-semibold text-slate-700 dark:text-slate-300 mb-1">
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
                            className="w-full bg-white dark:bg-slate-900 text-slate-900 dark:text-slate-100 font-medium placeholder:text-slate-400 dark:placeholder:text-slate-500 border border-slate-300 dark:border-slate-700 rounded-xl py-2.5 pl-10 pr-4 text-sm focus:outline-none focus:border-blue-600 focus:ring-2 focus:ring-blue-100 dark:focus:ring-blue-900/50 transition-all shadow-xs"
                          />
                        </div>
                      </div>

                      <button
                        type="submit"
                        disabled={actionLoading}
                        className="w-full py-3 bg-blue-600 hover:bg-blue-700 text-white font-bold text-sm rounded-xl shadow-md transition-all flex items-center justify-center gap-2 cursor-pointer disabled:opacity-50 mt-2"
                      >
                        {actionLoading ? (
                          <RefreshCw className="w-4 h-4 animate-spin" />
                        ) : (
                          <>
                            <CheckCircle2 className="w-4 h-4" />
                            <span>Save New Password</span>
                          </>
                        )}
                      </button>

                      {!user && (
                        <div className="text-center pt-2">
                          <button
                            type="button"
                            onClick={() => {
                              setActiveTab('email_login');
                              setError(null);
                            }}
                            className="text-xs font-semibold text-slate-500 dark:text-slate-400 hover:text-slate-800 dark:hover:text-slate-200 hover:underline cursor-pointer"
                          >
                            Cancel and back to Sign In
                          </button>
                        </div>
                      )}
                    </motion.form>
                  )}
                  </AnimatePresence>

                  <div className="bg-slate-50 dark:bg-slate-900 rounded-2xl p-3 border border-slate-200/80 dark:border-slate-700/80 text-left text-[11px] text-slate-500 dark:text-slate-400 space-y-1 mt-4">
                    <div className="flex items-center gap-1.5 font-bold text-slate-700 dark:text-slate-200">
                      <Database className="w-3.5 h-3.5 text-blue-600 dark:text-sky-400" />
                      <span>SD MUSIC Account Benefits:</span>
                    </div>
                    <p>• Manage active devices and session security</p>
                    <p>• Seamless sign-in with Google or Email & Password</p>
                    <p>• Privacy export and full account data controls</p>
                  </div>
                </div>
              )}
            </div>
                </div>
              </motion.div>
            </motion.div>
          )}
        </AnimatePresence>,
        document.body
      )}

      {/* Standalone Fallback Sign-Out Confirmation Popup */}
      {mounted && !onRequestSignOut && createPortal(
        <AnimatePresence>
          {showSignOutConfirm && (
            <motion.div
              key="auth-fallback-signout-backdrop"
              data-glass="backdrop"
              data-logout-confirm-backdrop="true"
              initial={{ opacity: 0 }}
              animate={{ opacity: 1 }}
              exit={{ opacity: 0 }}
              transition={BACKDROP_TRANSITION}
              style={{ willChange: 'opacity' }}
              className="fixed inset-0 z-[100001] flex items-center justify-center p-4 bg-slate-950/40 backdrop-blur-xl"
              onClick={() => {
                if (!isConfirmingSignOut) setShowSignOutConfirm(false);
              }}
            >
              <motion.div
                data-logout-confirm-overlay="true"
                initial={{ opacity: 0, scale: 0.94, y: 14 }}
                animate={{ opacity: 1, scale: 1, y: 0 }}
                exit={{ opacity: 0, scale: 0.95, y: 10 }}
                transition={SPRING_MODAL}
                style={GPU_STYLE}
                onClick={(e) => e.stopPropagation()}
                className="w-full max-w-sm rounded-3xl p-6 shadow-2xl space-y-4"
              >
                <div className="flex items-start gap-3">
                  <div className="w-11 h-11 rounded-2xl bg-rose-500/12 text-rose-600 dark:text-rose-400 flex items-center justify-center shrink-0 border border-rose-500/20">
                    <LogOut className="w-5 h-5" />
                  </div>
                  <div className="min-w-0">
                    <h3 className="text-base font-extrabold text-slate-900 dark:text-white truncate">Sign Out of Calculator Max?</h3>
                    <p className="text-xs text-slate-600 dark:text-slate-300 mt-1 truncate">
                      Local data stays on this device.
                    </p>
                  </div>
                </div>
                <div className="flex items-center justify-end gap-2.5 pt-2 border-t border-slate-300/40 dark:border-slate-700/60">
                  <button
                    type="button"
                    data-glass="control"
                    disabled={isConfirmingSignOut}
                    onClick={() => setShowSignOutConfirm(false)}
                    className="px-4 py-2.5 rounded-xl border border-white/85 dark:border-slate-700 bg-white/60 dark:bg-slate-800/80 hover:bg-white/80 dark:hover:bg-slate-800 text-xs font-bold text-slate-800 dark:text-slate-100 cursor-pointer disabled:opacity-50 disabled:cursor-not-allowed"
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
                    size="sm"
                  />
                </div>
              </motion.div>
            </motion.div>
          )}
        </AnimatePresence>,
        document.body
      )}
    </>
  );
}
