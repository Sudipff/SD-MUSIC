'use client';

import React, { createContext, useCallback, useContext, useEffect, useMemo, useState } from 'react';

export const EMAIL_LOGIN_FLAG_STORAGE_KEY = 'calcmax_email_login_enabled';
const EMAIL_LOGIN_FLAG_EVENT = 'calcmax:email-login-flag-changed';

interface FeatureFlagsContextValue {
  emailLoginEnabled: boolean;
  setEmailLoginEnabled: (enabled: boolean) => void;
  toggleEmailLoginEnabled: () => void;
}

const FeatureFlagsContext = createContext<FeatureFlagsContextValue>({
  emailLoginEnabled: false,
  setEmailLoginEnabled: () => {},
  toggleEmailLoginEnabled: () => {},
});

function readStoredEmailLoginFlag(): boolean {
  if (typeof window === 'undefined') return false;
  try {
    return window.localStorage.getItem(EMAIL_LOGIN_FLAG_STORAGE_KEY) === 'true';
  } catch {
    return false;
  }
}

export function FeatureFlagsProvider({ children }: { children: React.ReactNode }) {
  // Always default to false (disabled with 'TEMPORARY CLOSE' notice) until explicitly enabled in Advanced Options
  const [emailLoginEnabled, setEmailLoginEnabledState] = useState<boolean>(false);

  useEffect(() => {
    setEmailLoginEnabledState(readStoredEmailLoginFlag());

    const handleStorage = (event: StorageEvent) => {
      if (event.key === EMAIL_LOGIN_FLAG_STORAGE_KEY || event.key === null) {
        setEmailLoginEnabledState(readStoredEmailLoginFlag());
      }
    };

    const handleCustomEvent = (event: Event) => {
      const detail = (event as CustomEvent<{ enabled?: boolean }>).detail;
      if (typeof detail?.enabled === 'boolean') {
        setEmailLoginEnabledState(detail.enabled);
      } else {
        setEmailLoginEnabledState(readStoredEmailLoginFlag());
      }
    };

    window.addEventListener('storage', handleStorage);
    window.addEventListener(EMAIL_LOGIN_FLAG_EVENT, handleCustomEvent as EventListener);
    return () => {
      window.removeEventListener('storage', handleStorage);
      window.removeEventListener(EMAIL_LOGIN_FLAG_EVENT, handleCustomEvent as EventListener);
    };
  }, []);

  const setEmailLoginEnabled = useCallback((enabled: boolean) => {
    const next = Boolean(enabled);
    setEmailLoginEnabledState(next);
    if (typeof window !== 'undefined') {
      try {
        if (next) {
          window.localStorage.setItem(EMAIL_LOGIN_FLAG_STORAGE_KEY, 'true');
        } else {
          window.localStorage.removeItem(EMAIL_LOGIN_FLAG_STORAGE_KEY);
        }
        window.dispatchEvent(
          new CustomEvent(EMAIL_LOGIN_FLAG_EVENT, { detail: { enabled: next } })
        );
      } catch {
        // Ignore storage write restrictions
      }
    }
  }, []);

  const toggleEmailLoginEnabled = useCallback(() => {
    setEmailLoginEnabledState((prev) => {
      const next = !prev;
      if (typeof window !== 'undefined') {
        try {
          if (next) {
            window.localStorage.setItem(EMAIL_LOGIN_FLAG_STORAGE_KEY, 'true');
          } else {
            window.localStorage.removeItem(EMAIL_LOGIN_FLAG_STORAGE_KEY);
          }
          window.dispatchEvent(
            new CustomEvent(EMAIL_LOGIN_FLAG_EVENT, { detail: { enabled: next } })
          );
        } catch {
          // Ignore storage write restrictions
        }
      }
      return next;
    });
  }, []);

  const value = useMemo(
    () => ({
      emailLoginEnabled,
      setEmailLoginEnabled,
      toggleEmailLoginEnabled,
    }),
    [emailLoginEnabled, setEmailLoginEnabled, toggleEmailLoginEnabled]
  );

  return <FeatureFlagsContext.Provider value={value}>{children}</FeatureFlagsContext.Provider>;
}

export function useFeatureFlags(): FeatureFlagsContextValue {
  return useContext(FeatureFlagsContext);
}
