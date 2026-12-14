'use client';

import React, { memo, useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
  CheckCircle2,
  ChevronDown,
  ChevronUp,
  Clock,
  Laptop,
  LogOut,
  RefreshCw,
  ShieldCheck,
  Smartphone,
  Tablet,
} from 'lucide-react';
import { AnimatePresence, motion } from 'motion/react';
import { createClient } from '@/utils/supabase/client';
import {
  ActiveDeviceSession,
  DeviceCategory,
  formatRelativeSessionTime,
  getOrCreateClientDeviceId,
} from '@/lib/deviceSession';
import { showNotification } from '@/lib/notifications';
import { FAST_FADE_TRANSITION, GPU_STYLE } from '@/lib/motion';
import {
  clearCachedSessions,
  readCachedSessions,
  writeCachedSessions,
} from '@/lib/activeDevicesCache';

interface ActiveDevicesPanelProps {
  currentUser: any;
  onRemoteRevokedCurrent?: () => Promise<void> | void;
}

const MANUAL_REFRESH_COOLDOWN_MS = 2500;
const INITIAL_VISIBLE_DEVICES = 3;

const shortDateFormatter =
  typeof Intl !== 'undefined'
    ? new Intl.DateTimeFormat(undefined, { month: 'short', day: 'numeric' })
    : null;

function formatSignedInDate(isoString?: string | null): string {
  if (!isoString) return '';
  const parsed = Date.parse(isoString);
  if (Number.isNaN(parsed)) return '';
  const date = new Date(parsed);
  return shortDateFormatter ? shortDateFormatter.format(date) : date.toLocaleDateString();
}

function formatUpdatedLabel(isoString?: string | null): string {
  const rel = formatRelativeSessionTime(isoString);
  return rel === 'Active now' ? 'just now' : rel;
}

function sortSessions(list: ActiveDeviceSession[]): ActiveDeviceSession[] {
  return [...list].sort((a, b) => {
    if (a.isCurrent !== b.isCurrent) return a.isCurrent ? -1 : 1;
    const aTime = Date.parse(a.lastActiveAt || a.createdAt || '') || 0;
    const bTime = Date.parse(b.lastActiveAt || b.createdAt || '') || 0;
    return bTime - aTime;
  });
}

const DeviceTypeIcon = memo(function DeviceTypeIcon({
  type,
  isCurrent,
}: {
  type: DeviceCategory;
  isCurrent: boolean;
}) {
  const iconClass = isCurrent
    ? 'w-5 h-5 text-emerald-600 dark:text-emerald-400'
    : 'w-5 h-5 text-slate-600 dark:text-slate-300';
  if (type === 'mobile') return <Smartphone className={iconClass} />;
  if (type === 'tablet') return <Tablet className={iconClass} />;
  return <Laptop className={iconClass} />;
});

interface DeviceSessionRowProps {
  session: ActiveDeviceSession;
  isBusy: boolean;
  disableActions: boolean;
  onRevoke: (target: ActiveDeviceSession) => void;
}

const DeviceSessionRow = memo(function DeviceSessionRow({
  session,
  isBusy,
  disableActions,
  onRevoke,
}: DeviceSessionRowProps) {
  const signedInDate = useMemo(
    () => formatSignedInDate(session.createdAt),
    [session.createdAt]
  );

  const activityLabel = session.isCurrent
    ? 'Active now'
    : formatRelativeSessionTime(session.lastActiveAt);

  return (
    <motion.div
      initial={{ opacity: 0, y: 4 }}
      animate={{ opacity: 1, y: 0 }}
      exit={{ opacity: 0, scale: 0.98 }}
      transition={FAST_FADE_TRANSITION}
      style={GPU_STYLE}
      className={`flex items-center justify-between gap-2.5 px-3 py-2.5 rounded-xl border transition-colors ${
        session.isCurrent
          ? 'bg-emerald-50/70 dark:bg-emerald-950/25 border-emerald-200/90 dark:border-emerald-800/60'
          : 'bg-white dark:bg-slate-800/80 border-slate-200/90 dark:border-slate-700/80'
      }`}
    >
      <div className="flex items-center gap-2.5 min-w-0 flex-1">
        <div
          className={`w-9 h-9 rounded-xl flex items-center justify-center shrink-0 border ${
            session.isCurrent
              ? 'bg-emerald-500/12 border-emerald-500/25'
              : 'bg-slate-100 dark:bg-slate-700/70 border-slate-200/80 dark:border-slate-600/60'
          }`}
        >
          <DeviceTypeIcon type={session.deviceType} isCurrent={session.isCurrent} />
        </div>

        <div className="min-w-0 flex-1">
          <div className="flex items-center gap-1.5 min-w-0">
            <span className="text-[14.5px] sm:text-[15px] font-bold text-slate-800 dark:text-slate-100 truncate">
              {session.deviceName}
            </span>
            {session.isCurrent && (
              <span className="inline-flex items-center gap-1 px-1.5 py-0.5 rounded-md text-[11px] font-bold bg-emerald-600 text-white shrink-0 whitespace-nowrap">
                <CheckCircle2 className="w-3 h-3" />
                This device
              </span>
            )}
          </div>

          <div className="flex items-center gap-1.5 text-[12.5px] sm:text-[13px] text-slate-500 dark:text-slate-400 mt-0.5 min-w-0">
            <span className="inline-flex items-center gap-1 shrink-0">
              <Clock className="w-3.5 h-3.5 opacity-75 shrink-0" />
              {activityLabel}
            </span>
            {signedInDate && (
              <span className="text-slate-400 dark:text-slate-500 truncate">
                · Signed in {signedInDate}
              </span>
            )}
          </div>
        </div>
      </div>

      {!session.isCurrent && (
        <button
          type="button"
          onClick={() => onRevoke(session)}
          disabled={isBusy || disableActions}
          className="inline-flex items-center justify-center gap-1.5 min-h-[36px] px-2.5 py-1.5 rounded-lg bg-rose-50 dark:bg-rose-950/40 hover:bg-rose-100 dark:hover:bg-rose-900/50 border border-rose-200 dark:border-rose-800/70 text-xs sm:text-[13px] font-bold text-rose-700 dark:text-rose-300 transition-colors cursor-pointer disabled:opacity-50 shrink-0 whitespace-nowrap"
        >
          {isBusy ? (
            <RefreshCw className="w-3.5 h-3.5 animate-spin" />
          ) : (
            <LogOut className="w-3.5 h-3.5" />
          )}
          <span>{isBusy ? 'Ending...' : 'Sign Out'}</span>
        </button>
      )}
    </motion.div>
  );
});

export default function ActiveDevicesPanel({
  currentUser,
  onRemoteRevokedCurrent,
}: ActiveDevicesPanelProps) {
  const supabase = useMemo(() => createClient(), []);
  const uid: string | null = currentUser?.id ?? null;
  const isDemoUser = !uid || uid === 'demo-user-pro';

  const [sessions, setSessions] = useState<ActiveDeviceSession[]>(() => {
    if (isDemoUser) return [];
    return readCachedSessions(uid)?.sessions ?? [];
  });
  const [lastUpdatedAt, setLastUpdatedAt] = useState<string | null>(() => {
    if (isDemoUser) return null;
    return readCachedSessions(uid)?.updatedAt ?? null;
  });
  const [loading, setLoading] = useState<boolean>(() => {
    if (isDemoUser) return false;
    return readCachedSessions(uid) === null;
  });
  const [refreshing, setRefreshing] = useState(false);
  const [revokingId, setRevokingId] = useState<string | null>(null);
  const [revokingOthers, setRevokingOthers] = useState(false);
  const [confirmRevokeOthers, setConfirmRevokeOthers] = useState(false);
  const [showAllDevices, setShowAllDevices] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [cooldownUntilMs, setCooldownUntilMs] = useState<number>(0);

  // Request coordination refs (prevent overlapping requests, double-clicks, and rate limiting)
  const mountedRef = useRef(true);
  const fetchInFlightRef = useRef<Promise<void> | null>(null);
  const fetchAbortRef = useRef<AbortController | null>(null);
  const rateLimitUntilRef = useRef<number>(0);
  const pendingRevokeIdsRef = useRef<Set<string>>(new Set());
  const revokeOthersInFlightRef = useRef<boolean>(false);

  useEffect(() => {
    mountedRef.current = true;
    return () => {
      mountedRef.current = false;
      fetchAbortRef.current?.abort();
      fetchAbortRef.current = null;
    };
  }, []);

  // Automatically clear button cooldown visual once rate-limit/refresh cooldown expires
  useEffect(() => {
    const remaining = cooldownUntilMs - Date.now();
    if (remaining <= 0) return;
    const timer = window.setTimeout(() => {
      if (mountedRef.current) setCooldownUntilMs(0);
    }, remaining + 50);
    return () => window.clearTimeout(timer);
  }, [cooldownUntilMs]);

  useEffect(() => {
    if (!error) return;
    showNotification({
      id: 'active-devices-error',
      message: error,
      type: 'error',
    });
  }, [error]);

  const applyRateLimitBackoff = useCallback((res: Response, data: any) => {
    const headerSec = Number(res.headers.get('retry-after') || '0');
    const bodySec = Number(data?.retryAfterSeconds || 0);
    const waitSec = Math.max(5, Math.min(300, Math.ceil(Math.max(headerSec, bodySec, 15))));
    const until = Date.now() + waitSec * 1000;
    rateLimitUntilRef.current = until;
    if (mountedRef.current) {
      setCooldownUntilMs(until);
    }
    return waitSec;
  }, []);

  const getAuthHeaders = useCallback(async (): Promise<Record<string, string>> => {
    const deviceId = getOrCreateClientDeviceId();
    const headers: Record<string, string> = {
      'Content-Type': 'application/json',
      'x-device-id': deviceId,
    };
    try {
      const {
        data: { session },
      } = await supabase.auth.getSession();
      if (session?.access_token) {
        headers.Authorization = `Bearer ${session.access_token}`;
      }
    } catch {
      // Fall back to HttpOnly cookie authentication
    }
    return headers;
  }, [supabase]);

  const fetchSessions = useCallback(
    async (options?: { silent?: boolean }) => {
      const silent = options?.silent ?? false;

      if (isDemoUser || !uid) {
        setSessions([]);
        setLastUpdatedAt(null);
        setLoading(false);
        return;
      }

      const now = Date.now();
      if (now < rateLimitUntilRef.current) {
        if (!silent) {
          const waitSec = Math.max(1, Math.ceil((rateLimitUntilRef.current - now) / 1000));
          setError(`Wait ${waitSec}s before refreshing`);
        }
        return;
      }

      if (fetchInFlightRef.current) {
        return fetchInFlightRef.current;
      }

      const controller = new AbortController();
      fetchAbortRef.current = controller;

      const run = (async () => {
        try {
          if (!silent) {
            setRefreshing(true);
            setCooldownUntilMs(Date.now() + MANUAL_REFRESH_COOLDOWN_MS);
          }
          setError(null);
          const headers = await getAuthHeaders();
          const res = await fetch('/api/auth/sessions', {
            method: 'GET',
            headers,
            cache: 'no-store',
            signal: controller.signal,
          });
          const data = await res.json().catch(() => ({}));
          if (!mountedRef.current) return;

          if (res.status === 429) {
            const waitSec = applyRateLimitBackoff(res, data);
            setError(`Too many requests — wait ${waitSec}s`);
            return;
          }

          if (res.status === 401 && data?.revoked) {
            setSessions([]);
            clearCachedSessions(uid);
            if (onRemoteRevokedCurrent) {
              await onRemoteRevokedCurrent();
            }
            return;
          }

          if (!res.ok) {
            setError(data?.error || 'Could not load device sessions');
            return;
          }

          const nextSessions = sortSessions(
            Array.isArray(data?.sessions)
              ? data.sessions.map((item: ActiveDeviceSession) => ({ ...item, ipAddress: '' }))
              : []
          );
          const syncedAt = writeCachedSessions(uid, nextSessions);
          setSessions(nextSessions);
          setLastUpdatedAt(syncedAt);
        } catch (err) {
          if ((err as { name?: string })?.name === 'AbortError') return;
          if (mountedRef.current && !silent) {
            setError('Session service unavailable');
          }
        } finally {
          fetchInFlightRef.current = null;
          if (fetchAbortRef.current === controller) {
            fetchAbortRef.current = null;
          }
          if (mountedRef.current) {
            setLoading(false);
            setRefreshing(false);
          }
        }
      })();

      fetchInFlightRef.current = run;
      return run;
    },
    [applyRateLimitBackoff, getAuthHeaders, isDemoUser, onRemoteRevokedCurrent, uid]
  );

  // Hydrate strictly from local cache; only fetch automatically if no cache exists yet.
  useEffect(() => {
    if (isDemoUser || !uid) {
      setSessions([]);
      setLastUpdatedAt(null);
      setLoading(false);
      return;
    }

    const cached = readCachedSessions(uid);
    if (cached !== null) {
      setSessions(cached.sessions);
      setLastUpdatedAt(cached.updatedAt);
      setLoading(false);
      return;
    }

    setLoading(true);
    void fetchSessions({ silent: true });
  }, [isDemoUser, uid, fetchSessions]);

  const handleRevokeSession = useCallback(
    async (target: ActiveDeviceSession) => {
      if (pendingRevokeIdsRef.current.has(target.id) || revokeOthersInFlightRef.current) return;
      const now = Date.now();
      if (now < rateLimitUntilRef.current) {
        const waitSec = Math.max(1, Math.ceil((rateLimitUntilRef.current - now) / 1000));
        setError(`Rate limited — wait ${waitSec}s`);
        return;
      }

      pendingRevokeIdsRef.current.add(target.id);
      try {
        setRevokingId(target.id);
        setError(null);
        const headers = await getAuthHeaders();
        const res = await fetch('/api/auth/sessions', {
          method: 'DELETE',
          headers,
          body: JSON.stringify({
            sessionId: target.id,
            deviceId: target.deviceId,
            currentDeviceId: getOrCreateClientDeviceId(),
          }),
        });
        const data = await res.json().catch(() => ({}));
        if (!mountedRef.current) return;

        if (res.status === 429) {
          const waitSec = applyRateLimitBackoff(res, data);
          setError(`Too many requests — wait ${waitSec}s`);
          return;
        }

        if (!res.ok) {
          setError(data?.error || 'Could not sign out device');
          return;
        }

        setSessions((prev) => {
          const next = prev.filter((item) => item.id !== target.id);
          const syncedAt = writeCachedSessions(uid, next);
          setLastUpdatedAt(syncedAt);
          return next;
        });
        showNotification({
          id: 'active-devices-revoke',
          message: `Signed out ${target.deviceName}`,
          type: 'success',
        });

        if (data?.revokedCurrentDevice && onRemoteRevokedCurrent) {
          clearCachedSessions(uid);
          await onRemoteRevokedCurrent();
        }
      } catch {
        if (mountedRef.current) {
          setError('Failed to terminate the device session.');
        }
      } finally {
        pendingRevokeIdsRef.current.delete(target.id);
        if (mountedRef.current) {
          setRevokingId((prev) => (prev === target.id ? null : prev));
        }
      }
    },
    [applyRateLimitBackoff, getAuthHeaders, onRemoteRevokedCurrent, uid]
  );

  const handleRevokeAllOtherSessions = useCallback(async () => {
    if (revokeOthersInFlightRef.current) return;
    const now = Date.now();
    if (now < rateLimitUntilRef.current) {
      const waitSec = Math.max(1, Math.ceil((rateLimitUntilRef.current - now) / 1000));
      setError(`Rate limited — wait ${waitSec}s`);
      return;
    }

    revokeOthersInFlightRef.current = true;
    try {
      setRevokingOthers(true);
      setError(null);
      const headers = await getAuthHeaders();
      const currentDeviceId = getOrCreateClientDeviceId();
      const res = await fetch('/api/auth/sessions', {
        method: 'DELETE',
        headers,
        body: JSON.stringify({
          scope: 'others',
          currentDeviceId,
        }),
      });
      const data = await res.json().catch(() => ({}));
      if (!mountedRef.current) return;

      if (res.status === 429) {
        const waitSec = applyRateLimitBackoff(res, data);
        setError(`Too many requests — wait ${waitSec}s`);
        return;
      }

      if (!res.ok) {
        setError(data?.error || 'Could not sign out devices');
        return;
      }

      setSessions((prev) => {
        const next = prev.filter((item) => item.isCurrent);
        const syncedAt = writeCachedSessions(uid, next);
        setLastUpdatedAt(syncedAt);
        return next;
      });
      setConfirmRevokeOthers(false);
      setShowAllDevices(false);
      const count = Number(data?.revokedCount || 0);
      showNotification({
        id: 'active-devices-revoke-others',
        message:
          count > 0
            ? `Signed out ${count} other ${count === 1 ? 'device' : 'devices'}`
            : 'All other devices signed out',
        type: 'success',
      });
    } catch {
      if (mountedRef.current) {
        setError('Failed to sign out other devices.');
      }
    } finally {
      revokeOthersInFlightRef.current = false;
      if (mountedRef.current) {
        setRevokingOthers(false);
      }
    }
  }, [applyRateLimitBackoff, getAuthHeaders, uid]);

  const handleManualRefresh = useCallback(() => {
    if (refreshing || cooldownUntilMs > Date.now()) return;
    void fetchSessions({ silent: false });
  }, [cooldownUntilMs, fetchSessions, refreshing]);

  const { sortedSessions, otherDevicesCount } = useMemo(() => {
    const ordered = sortSessions(sessions);
    let others = 0;
    for (let i = 0; i < ordered.length; i += 1) {
      if (!ordered[i].isCurrent) others += 1;
    }
    return { sortedSessions: ordered, otherDevicesCount: others };
  }, [sessions]);

  if (isDemoUser) {
    return (
      <div className="pt-3.5 border-t border-slate-200/80 dark:border-slate-800">
        <div className="flex items-center justify-between gap-2 text-base sm:text-[17px] font-bold text-slate-800 dark:text-slate-100">
          <div className="flex items-center gap-2 min-w-0">
            <Laptop className="w-5 h-5 text-emerald-600 dark:text-emerald-400 shrink-0" />
            <span className="truncate">Active Devices</span>
          </div>
          <span className="text-xs font-semibold text-slate-500 dark:text-slate-400 truncate">
            Sign in required
          </span>
        </div>
      </div>
    );
  }

  const isRefreshDisabled = refreshing || cooldownUntilMs > Date.now();
  const hasHiddenDevices = sortedSessions.length > INITIAL_VISIBLE_DEVICES;
  const visibleSessions =
    hasHiddenDevices && !showAllDevices
      ? sortedSessions.slice(0, INITIAL_VISIBLE_DEVICES)
      : sortedSessions;

  return (
    <div className="pt-4 border-t border-slate-200/80 dark:border-slate-800 space-y-3">
      {/* Header row */}
      <div className="flex items-center justify-between gap-2.5">
        <div className="min-w-0">
          <div className="flex items-center gap-2 flex-wrap">
            <h5 className="text-[15.5px] sm:text-base font-bold text-slate-800 dark:text-slate-100 truncate">
              Active Devices
            </h5>
            <span className="inline-flex items-center px-2 py-0.5 rounded-md text-xs font-bold bg-emerald-500/12 text-emerald-700 dark:text-emerald-300 border border-emerald-500/20 tabular-nums">
              {loading
                ? '...'
                : `${sortedSessions.length} ${sortedSessions.length === 1 ? 'device' : 'devices'}`}
            </span>
          </div>
          {lastUpdatedAt && (
            <p className="text-[11.5px] sm:text-xs text-slate-400 dark:text-slate-500 mt-0.5 truncate">
              Updated {formatUpdatedLabel(lastUpdatedAt)}
            </p>
          )}
        </div>

        <button
          type="button"
          onClick={handleManualRefresh}
          disabled={isRefreshDisabled}
          aria-label="Refresh active devices"
          className="inline-flex items-center justify-center gap-1.5 min-h-[36px] px-3 py-1.5 rounded-xl bg-white dark:bg-slate-800 hover:bg-slate-100 dark:hover:bg-slate-700 border border-slate-200 dark:border-slate-700 text-xs sm:text-[13px] font-bold text-slate-700 dark:text-slate-200 transition-colors cursor-pointer disabled:opacity-50 disabled:cursor-not-allowed shrink-0"
        >
          <RefreshCw className={`w-3.5 h-3.5 ${refreshing ? 'animate-spin' : ''}`} />
          <span className="hidden sm:inline">{refreshing ? 'Refreshing...' : 'Refresh'}</span>
        </button>
      </div>

      {/* Sessions list */}
      {loading ? (
        <div className="space-y-2">
          <div className="h-[58px] rounded-xl bg-slate-200/60 dark:bg-slate-800/70 animate-pulse" />
        </div>
      ) : sortedSessions.length === 0 ? (
        <div className="px-3.5 py-3 rounded-xl bg-white dark:bg-slate-800/70 border border-slate-200/80 dark:border-slate-700/80 text-xs sm:text-sm text-slate-500 dark:text-slate-400 flex items-center gap-2.5">
          <ShieldCheck className="w-4 h-4 text-emerald-500 shrink-0" />
          <span>No active device sessions cached. Tap Refresh to check.</span>
        </div>
      ) : (
        <div className="space-y-2">
          <AnimatePresence initial={false}>
            {visibleSessions.map((session) => (
              <DeviceSessionRow
                key={session.id}
                session={session}
                isBusy={revokingId === session.id}
                disableActions={revokingOthers}
                onRevoke={handleRevokeSession}
              />
            ))}
          </AnimatePresence>

          {hasHiddenDevices && (
            <button
              type="button"
              onClick={() => setShowAllDevices((prev) => !prev)}
              className="w-full inline-flex items-center justify-center gap-1.5 py-2 px-3 rounded-xl bg-slate-100/80 dark:bg-slate-800/60 hover:bg-slate-200/70 dark:hover:bg-slate-800 border border-slate-200/80 dark:border-slate-700/70 text-xs font-bold text-slate-600 dark:text-slate-300 transition-colors cursor-pointer"
            >
              {showAllDevices ? (
                <>
                  <ChevronUp className="w-3.5 h-3.5" />
                  <span>Show fewer devices</span>
                </>
              ) : (
                <>
                  <ChevronDown className="w-3.5 h-3.5" />
                  <span>
                    Show {sortedSessions.length - INITIAL_VISIBLE_DEVICES} more{' '}
                    {sortedSessions.length - INITIAL_VISIBLE_DEVICES === 1 ? 'device' : 'devices'}
                  </span>
                </>
              )}
            </button>
          )}
        </div>
      )}

      {/* Bulk action: Sign out all other devices */}
      {otherDevicesCount > 0 && (
        <div className="pt-0.5">
          {!confirmRevokeOthers ? (
            <button
              type="button"
              onClick={() => setConfirmRevokeOthers(true)}
              disabled={revokingOthers}
              className="w-full sm:w-auto inline-flex items-center justify-center gap-2 px-3.5 py-2 rounded-xl bg-white dark:bg-slate-800 hover:bg-rose-50 dark:hover:bg-rose-950/30 border border-slate-200 dark:border-slate-700 hover:border-rose-200 dark:hover:border-rose-800 text-xs sm:text-sm font-bold text-rose-600 dark:text-rose-400 transition-colors cursor-pointer"
            >
              <LogOut className="w-3.5 h-3.5" />
              <span>
                Sign Out All Other{' '}
                {otherDevicesCount === 1 ? 'Device' : `Devices (${otherDevicesCount})`}
              </span>
            </button>
          ) : (
            <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-2.5 p-3 rounded-xl bg-rose-50/90 dark:bg-rose-950/35 border border-rose-200 dark:border-rose-800/70">
              <p className="text-xs sm:text-sm font-semibold text-rose-800 dark:text-rose-200">
                Sign out {otherDevicesCount} other {otherDevicesCount === 1 ? 'device' : 'devices'}?
                This device will stay signed in.
              </p>
              <div className="flex items-center gap-2 shrink-0">
                <button
                  type="button"
                  onClick={() => setConfirmRevokeOthers(false)}
                  disabled={revokingOthers}
                  className="px-3 py-1.5 rounded-lg bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 text-xs sm:text-sm font-bold text-slate-700 dark:text-slate-200 cursor-pointer"
                >
                  Cancel
                </button>
                <button
                  type="button"
                  onClick={() => void handleRevokeAllOtherSessions()}
                  disabled={revokingOthers}
                  className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-lg bg-rose-600 hover:bg-rose-700 text-white text-xs sm:text-sm font-bold cursor-pointer disabled:opacity-50"
                >
                  {revokingOthers && <RefreshCw className="w-3.5 h-3.5 animate-spin" />}
                  <span>Confirm</span>
                </button>
              </div>
            </div>
          )}
        </div>
      )}
    </div>
  );
}
