'use client';

import { useEffect, useState } from 'react';
import { AlertCircle, RefreshCw } from 'lucide-react';
import {
  clearAllBrowserCachesAndDevWorkers,
  isDevOrPreviewHost,
  isStaleChunkOrScriptError,
  triggerSilentChunkRecovery,
} from '@/lib/chunkRecovery';

export default function Error({
  error,
  reset,
}: {
  error: Error & { digest?: string };
  reset: () => void;
}) {
  const [isChunkError, setIsChunkError] = useState(false);
  const [isSilentRecovering, setIsSilentRecovering] = useState(false);
  const [isReloading, setIsReloading] = useState(false);

  useEffect(() => {
    const stale = isStaleChunkOrScriptError(error);
    if (stale) {
      setIsChunkError(true);
      setIsSilentRecovering(true);
      void triggerSilentChunkRecovery().then((reloaded) => {
        if (!reloaded) {
          setIsSilentRecovering(false);
        }
      });
      return;
    }
    console.error('App error boundary caught an error:', error);
  }, [error]);

  const handleReload = async () => {
    setIsReloading(true);
    try {
      await clearAllBrowserCachesAndDevWorkers(isDevOrPreviewHost());
    } catch {
      // Proceed to reload even if cache storage is unavailable
    }
    if (typeof window !== 'undefined') {
      window.location.reload();
    } else {
      reset();
    }
  };

  if (isSilentRecovering) {
    return (
      <div className="min-h-[100dvh] flex flex-col items-center justify-center p-6 bg-transparent text-center font-sans" />
    );
  }

  return (
    <div className="min-h-[100dvh] flex flex-col items-center justify-center p-6 bg-transparent text-center font-sans">
      <div
        data-glass="surface"
        className="w-full max-w-md bg-white/80 backdrop-blur-[16px] border border-white/80 rounded-3xl p-8 shadow-lg"
      >
        <div className="w-12 h-12 bg-amber-50 text-amber-600 rounded-2xl flex items-center justify-center mx-auto mb-4">
          <AlertCircle className="w-6 h-6" />
        </div>
        <h2 className="text-xl font-bold text-slate-900 mb-2">
          {isChunkError ? 'Application Update Ready' : 'Something went wrong'}
        </h2>
        <p className="text-slate-600 text-xs sm:text-sm mb-6 leading-relaxed">
          {isChunkError
            ? 'A new version of the app was loaded. Tap below to clear stale cache and refresh smoothly.'
            : error?.message || 'An unexpected error occurred. Please try refreshing the page.'}
        </p>
        <div className="flex flex-col gap-2.5">
          <button
            type="button"
            disabled={isReloading}
            onClick={() => void handleReload()}
            className="w-full min-h-[44px] py-2.5 px-5 bg-blue-600 hover:bg-blue-700 disabled:opacity-60 text-white font-bold text-sm rounded-2xl shadow-xs transition-all cursor-pointer flex items-center justify-center gap-2"
          >
            <RefreshCw className={`w-4 h-4 ${isReloading ? 'animate-spin' : ''}`} />
            <span>{isChunkError ? 'Refresh & Load Latest Version' : 'Reload Page'}</span>
          </button>
          {!isChunkError && (
            <button
              type="button"
              onClick={() => reset()}
              className="w-full min-h-[44px] py-2.5 px-4 bg-slate-100 hover:bg-slate-200 text-slate-800 font-semibold text-sm rounded-2xl transition-all cursor-pointer"
            >
              Try Again
            </button>
          )}
        </div>
      </div>
    </div>
  );
}
