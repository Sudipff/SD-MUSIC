'use client';

import React, { useEffect, useState } from 'react';
import { WifiOff } from 'lucide-react';
import {
  clearAllBrowserCachesAndDevWorkers,
  isDevOrPreviewHost,
} from '@/lib/chunkRecovery';

export function useOnlineStatus(): boolean {
  const [isOnline, setIsOnline] = useState<boolean>(true);

  useEffect(() => {
    setIsOnline(typeof navigator !== 'undefined' ? navigator.onLine : true);

    const handleOnline = () => setIsOnline(true);
    const handleOffline = () => setIsOnline(false);

    window.addEventListener('online', handleOnline);
    window.addEventListener('offline', handleOffline);

    return () => {
      window.removeEventListener('online', handleOnline);
      window.removeEventListener('offline', handleOffline);
    };
  }, []);

  return isOnline;
}

export function OfflineWifiIndicator() {
  const isOnline = useOnlineStatus();

  if (isOnline) return null;

  return (
    <span
      role="status"
      aria-live="polite"
      aria-label="Offline — no internet connection"
      title="Offline"
      data-testid="offline-wifi-indicator"
      className="w-8 h-8 rounded-full bg-rose-50 dark:bg-rose-500/15 border border-rose-200/90 dark:border-rose-500/30 text-red-500 flex items-center justify-center shadow-2xs shrink-0"
    >
      <WifiOff className="w-4 h-4 stroke-[2.25]" />
    </span>
  );
}

export default function PwaRuntime() {
  useEffect(() => {
    if (typeof window === 'undefined') return;
    if (isDevOrPreviewHost()) {
      void clearAllBrowserCachesAndDevWorkers(true);
      return;
    }
    if ('serviceWorker' in navigator) {
      navigator.serviceWorker.register('/sw.js', { scope: '/' }).catch(() => {
        // Service worker registration is best-effort
      });
    }
  }, []);

  return null;
}
