'use client';

import React, { useCallback, useEffect, useState } from 'react';
import { AnimatePresence, motion } from 'motion/react';
import { LogOut } from 'lucide-react';
import AuthHeader from '../components/AuthHeader';
import MusicPlayerView from '../components/MusicPlayerView';
import MusicSettingsView from '../components/MusicSettingsView';
import AnimatedLogoutButton from '../components/AnimatedLogoutButton';
import { createClient } from '@/utils/supabase/client';
import { setBottomNavVisible } from '@/lib/notifications';
import { BACKDROP_TRANSITION, GPU_STYLE, SPRING_MODAL } from '@/lib/motion';

export default function SdMusicHomePage() {
  const [currentUser, setCurrentUser] = useState<any>(null);
  const [showSettings, setShowSettings] = useState(false);
  const [authOpenSignal, setAuthOpenSignal] = useState(0);
  const [requestedAuthTab, setRequestedAuthTab] = useState<'signin' | 'update_password'>('signin');
  const [signOutSignal, setSignOutSignal] = useState(0);
  const [showSignOutConfirm, setShowSignOutConfirm] = useState(false);
  const [isConfirmingSignOut, setIsConfirmingSignOut] = useState(false);

  useEffect(() => {
    setBottomNavVisible(false);
  }, []);

  // Intercept Supabase password recovery, email verification, and OAuth popup callbacks on root URL
  useEffect(() => {
    if (typeof window === 'undefined') return;

    const hash = window.location.hash || '';
    const search = window.location.search || '';
    const searchParams = new URLSearchParams(search);
    const hashParams = new URLSearchParams(hash.replace(/^#/, ''));

    const searchType = (searchParams.get('type') || '').toLowerCase();
    const hashType = (hashParams.get('type') || '').toLowerCase();
    const tokenHash = searchParams.get('token_hash');
    const urlError =
      searchParams.get('error') ||
      hashParams.get('error') ||
      searchParams.get('error_code') ||
      hashParams.get('error_code');

    if (hashType === 'recovery' || searchType === 'recovery') {
      window.location.replace('/reset-password' + search + hash);
      return;
    }

    if (
      tokenHash &&
      (searchType === 'signup' || searchType === 'email' || searchType === 'magiclink')
    ) {
      window.location.replace('/auth/callback' + search);
      return;
    }

    if (
      urlError &&
      (urlError === 'otp_expired' ||
        urlError === 'access_denied' ||
        hash.includes('error_description='))
    ) {
      window.location.replace('/reset-password' + search + hash);
      return;
    }

    if (window.opener && window.opener !== window) {
      if (hash.includes('access_token=') || search.includes('code=')) {
        try {
          window.opener.postMessage({ type: 'SUPABASE_AUTH_SUCCESS' }, '*');
        } catch {
          // Ignore postMessage restriction
        }
        const timer = window.setTimeout(() => {
          try {
            window.close();
          } catch {}
        }, 500);
        return () => window.clearTimeout(timer);
      }
    }

    try {
      const supabase = createClient();
      const {
        data: { subscription },
      } = supabase.auth.onAuthStateChange((event) => {
        if (event === 'PASSWORD_RECOVERY') {
          window.location.replace('/reset-password?verified=1');
        }
      });
      return () => {
        subscription?.unsubscribe();
      };
    } catch {
      // Ignore client initialization errors when offline
    }
  }, []);

  const handleUserChanged = useCallback((user: any) => {
    setCurrentUser((prev: any) => (prev?.id === user?.id ? prev : user));
  }, []);

  const handleOpenAuthModal = useCallback((tab: 'signin' | 'update_password' = 'signin') => {
    setRequestedAuthTab(tab);
    setAuthOpenSignal((s) => s + 1);
  }, []);

  const handleConfirmSignOut = useCallback(() => {
    setIsConfirmingSignOut(false);
    setShowSignOutConfirm(false);
    setSignOutSignal((s) => s + 1);
  }, []);

  return (
    <div className="min-h-[100dvh] w-full flex flex-col bg-transparent text-slate-900 dark:text-slate-100">
      {/* Headless Auth Manager (preserves sign-in modal, session sync, and sign-out without a top header card) */}
      <AuthHeader
        headless
        onUserChanged={handleUserChanged}
        onProfileTrigger={() => {
          if (currentUser) {
            setShowSettings(true);
          } else {
            handleOpenAuthModal('signin');
          }
        }}
        onRequestSignOut={() => setShowSignOutConfirm(true)}
        requestedAuthTab={requestedAuthTab}
        openSignal={authOpenSignal}
        signOutSignal={signOutSignal}
        isSignOutConfirmOpen={showSignOutConfirm}
      />

      {/* Main Content: Music Player or Settings */}
      <main className="flex-1 w-full">
        {showSettings ? (
          <MusicSettingsView
            currentUser={currentUser}
            onBack={() => setShowSettings(false)}
            onOpenAuthModal={handleOpenAuthModal}
            onRequestSignOut={() => setShowSignOutConfirm(true)}
            onAccountErased={() => {
              setCurrentUser(null);
              setShowSettings(false);
            }}
          />
        ) : (
          <MusicPlayerView
            onBack={() => {}}
            isActive
            appMode="music"
            currentUser={currentUser}
            onOpenSettings={() => setShowSettings(true)}
          />
        )}
      </main>

      {/* Sign Out Confirmation Modal */}
      <AnimatePresence>
        {showSignOutConfirm && (
          <motion.div
            key="sd-music-signout-backdrop"
            initial={{ opacity: 0 }}
            animate={{ opacity: 1 }}
            exit={{ opacity: 0 }}
            transition={BACKDROP_TRANSITION}
            className="fixed inset-0 z-[100050] bg-slate-950/45 backdrop-blur-sm flex items-center justify-center p-4"
            onClick={() => {
              if (!isConfirmingSignOut) setShowSignOutConfirm(false);
            }}
          >
            <motion.div
              key="sd-music-signout-dialog"
              initial={{ opacity: 0, scale: 0.95, y: 12 }}
              animate={{ opacity: 1, scale: 1, y: 0 }}
              exit={{ opacity: 0, scale: 0.96, y: 8 }}
              transition={SPRING_MODAL}
              style={GPU_STYLE}
              onClick={(e) => e.stopPropagation()}
              className="w-full max-w-sm rounded-3xl bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-800 p-5 shadow-2xl space-y-4"
            >
              <div className="flex items-start gap-3">
                <div className="w-10 h-10 rounded-2xl bg-rose-500/15 text-rose-600 dark:text-rose-400 flex items-center justify-center shrink-0">
                  <LogOut className="w-5 h-5" />
                </div>
                <div>
                  <h3 className="text-base font-extrabold text-slate-900 dark:text-white">
                    Sign Out of SD MUSIC?
                  </h3>
                  <p className="text-xs text-slate-500 dark:text-slate-400 mt-1">
                    Only this device session will be signed out. Your music preferences stay saved locally.
                  </p>
                </div>
              </div>
              <div className="flex items-center justify-end gap-2">
                <button
                  type="button"
                  disabled={isConfirmingSignOut}
                  onClick={() => setShowSignOutConfirm(false)}
                  className="px-4 py-2 rounded-xl bg-slate-100 dark:bg-slate-800 text-xs font-bold text-slate-700 dark:text-slate-200 hover:bg-slate-200 dark:hover:bg-slate-700 cursor-pointer disabled:opacity-50"
                >
                  Cancel
                </button>
                <AnimatedLogoutButton
                  label="Sign Out"
                  variant="confirm"
                  size="sm"
                  onAnimationStateChange={setIsConfirmingSignOut}
                  onClick={handleConfirmSignOut}
                />
              </div>
            </motion.div>
          </motion.div>
        )}
      </AnimatePresence>
    </div>
  );
}
