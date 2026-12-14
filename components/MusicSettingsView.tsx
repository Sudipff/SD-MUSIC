'use client';

import React, { useState } from 'react';
import Link from 'next/link';
import {
  ArrowLeft,
  Check,
  Code2,
  Download,
  ExternalLink,
  Facebook,
  Globe,
  Headphones,
  Instagram,
  KeyRound,
  LogIn,
  LogOut,
  Mail,
  Moon,
  Radio,
  RotateCcw,
  Shield,
  Sliders,
  Sun,
  Trash2,
  User,
} from 'lucide-react';
import { MUSIC_LANGUAGE_OPTIONS, type MusicSearchSource } from '@/lib/musicTypes';
import { useMusicPlayer } from './MusicPlayerProvider';
import { useTheme } from './ThemeProvider';
import { getAuthProviderInfo } from '@/lib/authProvider';
import { showNotification } from '@/lib/notifications';
import ActiveDevicesPanel from './ActiveDevicesPanel';
import AnimatedLogoutButton from './AnimatedLogoutButton';
import AnimatedDeleteButton from './AnimatedDeleteButton';
import { createClient } from '@/utils/supabase/client';
import { formatLocalDateKey } from '@/lib/dateTime';

const AUDIO_QUALITY_OPTIONS: Array<{ kbps: number; label: string; desc: string }> = [
  { kbps: 64, label: '64 kbps', desc: 'Data Saver (Default)' },
  { kbps: 96, label: '96 kbps', desc: 'Economy' },
  { kbps: 160, label: '160 kbps', desc: 'Standard' },
  { kbps: 256, label: '256 kbps', desc: 'High' },
  { kbps: 320, label: '320 kbps', desc: 'Ultra' },
];

const DEVELOPER_INFO = {
  name: 'Sudip Debnath',
  role: 'Creator & Developer',
  photoUrl: '', // Add circular photo path or URL (e.g. '/developer-photo.jpg')
  facebookUrl: '', // Add Facebook profile URL (e.g. 'https://facebook.com/username')
  instagramUrl: '', // Add Instagram profile URL (e.g. 'https://instagram.com/username')
  feedbackEmail: 'sudipdebnath416@gmail.com',
};

interface MusicSettingsViewProps {
  currentUser: any;
  onBack: () => void;
  onOpenAuthModal: (tab?: 'signin' | 'update_password') => void;
  onRequestSignOut: () => void;
  onAccountErased?: () => void;
}

export default function MusicSettingsView({
  currentUser,
  onBack,
  onOpenAuthModal,
  onRequestSignOut,
  onAccountErased,
}: MusicSettingsViewProps) {
  const {
    searchSource,
    setSearchSource,
    selectedLanguages,
    setSelectedLanguages,
    preferredAudioQuality,
    setPreferredAudioQuality,
  } = useMusicPlayer();
  const { isDark, setTheme } = useTheme();
  const [privacyBusy, setPrivacyBusy] = useState(false);
  const [confirmErase, setConfirmErase] = useState(false);

  const authProvider = currentUser ? getAuthProviderInfo(currentUser) : null;

  const handleToggleLanguage = (langId: string) => {
    const exists = selectedLanguages.includes(langId);
    const next = exists
      ? selectedLanguages.filter((id) => id !== langId)
      : [...selectedLanguages, langId].slice(0, 8);
    setSelectedLanguages(next);
    if (next.length === 0) {
      showNotification({ id: 'music-lang', message: 'Languages reset to All', type: 'info' });
    } else {
      const labels = next.map(
        (id) => MUSIC_LANGUAGE_OPTIONS.find((opt) => opt.id === id)?.label || id
      );
      showNotification({
        id: 'music-lang',
        message: `Prioritizing ${labels.join(', ')}`,
        type: 'success',
      });
    }
  };

  const handleSourceChange = (source: MusicSearchSource) => {
    setSearchSource(source);
    showNotification({
      id: 'music-source',
      message: `Switched source to ${source === 'ytmusic' ? 'YouTube Music' : 'YouTube'}`,
      type: 'success',
    });
  };

  const handleQualityChange = (kbps: number) => {
    setPreferredAudioQuality(kbps);
    showNotification({
      id: 'music-quality',
      message: `Preferred audio quality set to ${kbps} kbps`,
      type: 'success',
    });
  };

  const handleExportPrivacyData = async () => {
    try {
      setPrivacyBusy(true);
      const supabase = createClient();
      const {
        data: { session },
      } = await supabase.auth.getSession();
      const res = await fetch('/api/privacy', {
        headers: session?.access_token
          ? { Authorization: `Bearer ${session.access_token}` }
          : undefined,
      });
      if (!res.ok) {
        showNotification({
          id: 'privacy-export',
          message: 'Sign in with a cloud account to export data',
          type: 'warning',
        });
        return;
      }
      const data = await res.json();
      const blob = new Blob([JSON.stringify(data, null, 2)], { type: 'application/json' });
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = `sd-music-privacy-export-${formatLocalDateKey()}.json`;
      document.body.appendChild(a);
      a.click();
      document.body.removeChild(a);
      URL.revokeObjectURL(url);
      showNotification({
        id: 'privacy-export',
        message: 'Account data exported',
        type: 'success',
      });
    } catch {
      showNotification({ id: 'privacy-export', message: 'Export failed', type: 'error' });
    } finally {
      setPrivacyBusy(false);
    }
  };

  const handleEraseAccountData = async () => {
    try {
      setPrivacyBusy(true);
      const supabase = createClient();
      const {
        data: { session },
      } = await supabase.auth.getSession();
      const res = await fetch('/api/privacy', {
        method: 'DELETE',
        headers: session?.access_token
          ? { Authorization: `Bearer ${session.access_token}` }
          : undefined,
      });
      if (!res.ok) {
        showNotification({
          id: 'privacy-erase',
          message: 'Account erasure failed',
          type: 'error',
        });
        return;
      }
      if (typeof window !== 'undefined') {
        window.localStorage.removeItem('retail_calc_auth_user');
      }
      await supabase.auth.signOut({ scope: 'local' }).catch(() => {});
      setConfirmErase(false);
      onAccountErased?.();
      showNotification({
        id: 'privacy-erase',
        message: 'Account data erased',
        type: 'success',
      });
    } catch {
      showNotification({ id: 'privacy-erase', message: 'Erasure request failed', type: 'error' });
    } finally {
      setPrivacyBusy(false);
    }
  };

  return (
    <div className="w-full max-w-3xl mx-auto px-3 sm:px-6 pt-3 pb-28 space-y-5">
      <div className="flex items-center justify-between gap-3">
        <button
          type="button"
          onClick={onBack}
          className="inline-flex items-center gap-2 px-3.5 py-2 rounded-xl bg-white/80 dark:bg-slate-900/80 border border-slate-200/80 dark:border-slate-700/70 text-sm font-bold text-slate-800 dark:text-slate-100 hover:bg-white dark:hover:bg-slate-800 transition-colors cursor-pointer"
        >
          <ArrowLeft className="w-4 h-4" />
          <span>Back to Music</span>
        </button>
        <h1 className="text-lg font-extrabold tracking-tight text-slate-900 dark:text-white">
          Settings & Account
        </h1>
      </div>

      {/* Account Card */}
      <section className="rounded-3xl bg-white/85 dark:bg-slate-900/80 border border-slate-200/80 dark:border-slate-800 p-5 shadow-sm space-y-4">
        <div className="flex items-center gap-2 text-xs font-extrabold uppercase tracking-wider text-indigo-600 dark:text-indigo-400">
          <User className="w-4 h-4" />
          <span>Account & Authentication</span>
        </div>

        {currentUser ? (
          <div className="space-y-4">
            <div className="flex flex-wrap items-center justify-between gap-4">
              <div className="flex items-center gap-3.5 min-w-0">
                {currentUser.user_metadata?.avatar_url ? (
                  <img
                    src={currentUser.user_metadata.avatar_url}
                    alt={currentUser.user_metadata?.full_name || 'Account'}
                    className="w-12 h-12 rounded-2xl object-cover border border-slate-200 dark:border-slate-700"
                    referrerPolicy="no-referrer"
                  />
                ) : (
                  <div className="w-12 h-12 rounded-2xl bg-gradient-to-br from-indigo-600 to-fuchsia-600 text-white font-extrabold text-lg flex items-center justify-center shadow-sm">
                    {(currentUser.user_metadata?.full_name || currentUser.email || 'U')
                      .charAt(0)
                      .toUpperCase()}
                  </div>
                )}
                <div className="min-w-0">
                  <p className="text-base font-extrabold text-slate-900 dark:text-white truncate">
                    {currentUser.user_metadata?.full_name || currentUser.email || 'Signed In User'}
                  </p>
                  <p className="text-xs text-slate-500 dark:text-slate-400 truncate">
                    {currentUser.email}
                  </p>
                  {authProvider && (
                    <span className="inline-flex items-center mt-1 px-2 py-0.5 rounded-md text-[11px] font-bold bg-indigo-50 dark:bg-indigo-500/15 text-indigo-700 dark:text-indigo-300">
                      {authProvider.isGoogle
                        ? 'Google Account'
                        : authProvider.isEmailPassword
                        ? 'Email & Password'
                        : authProvider.isDemo
                        ? 'Demo Session'
                        : 'Signed In'}
                    </span>
                  )}
                </div>
              </div>

              <div className="flex items-center gap-2 flex-wrap">
                {authProvider?.isEmailPassword && (
                  <button
                    type="button"
                    onClick={() => onOpenAuthModal('update_password')}
                    className="inline-flex items-center gap-1.5 px-3.5 py-2 rounded-xl bg-indigo-50 dark:bg-indigo-500/15 text-indigo-700 dark:text-indigo-300 text-xs font-bold border border-indigo-200/70 dark:border-indigo-500/30 hover:bg-indigo-100 dark:hover:bg-indigo-500/25 transition-colors cursor-pointer"
                  >
                    <KeyRound className="w-3.5 h-3.5" />
                    <span>Change Password</span>
                  </button>
                )}
                <AnimatedLogoutButton
                  onClick={onRequestSignOut}
                  size="sm"
                  variant="trigger"
                />
              </div>
            </div>

            {currentUser.id && currentUser.id !== 'demo-user-pro' && (
              <div className="pt-2 border-t border-slate-200/70 dark:border-slate-800">
                <ActiveDevicesPanel
                  currentUser={currentUser}
                  onRemoteRevokedCurrent={onRequestSignOut}
                />
              </div>
            )}

            <div className="pt-3 border-t border-slate-200/70 dark:border-slate-800 flex flex-wrap items-center justify-between gap-2">
              <div className="flex items-center gap-2 text-xs text-slate-500 dark:text-slate-400">
                <Shield className="w-4 h-4 text-emerald-500" />
                <span>Privacy & Account Controls</span>
              </div>
              <div className="flex items-center gap-2">
                <button
                  type="button"
                  disabled={privacyBusy}
                  onClick={handleExportPrivacyData}
                  className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-xl bg-slate-100 dark:bg-slate-800 text-slate-700 dark:text-slate-200 text-xs font-bold hover:bg-slate-200 dark:hover:bg-slate-700 transition-colors cursor-pointer disabled:opacity-50"
                >
                  <Download className="w-3.5 h-3.5" />
                  <span>Export Data</span>
                </button>
                {!confirmErase ? (
                  <button
                    type="button"
                    disabled={privacyBusy}
                    onClick={() => setConfirmErase(true)}
                    className="inline-flex items-center gap-1.5 px-3 py-1.5 rounded-xl bg-rose-50 dark:bg-rose-500/15 text-rose-600 dark:text-rose-300 text-xs font-bold hover:bg-rose-100 dark:hover:bg-rose-500/25 transition-colors cursor-pointer disabled:opacity-50"
                  >
                    <Trash2 className="w-3.5 h-3.5" />
                    <span>Erase Account Data</span>
                  </button>
                ) : (
                  <div className="flex items-center gap-1.5">
                    <button
                      type="button"
                      onClick={() => setConfirmErase(false)}
                      className="px-2.5 py-1.5 rounded-xl bg-slate-100 dark:bg-slate-800 text-xs font-bold text-slate-700 dark:text-slate-200 cursor-pointer"
                    >
                      Cancel
                    </button>
                    <AnimatedDeleteButton
                      label="Confirm Erase"
                      disabled={privacyBusy}
                      onConfirm={handleEraseAccountData}
                    />
                  </div>
                )}
              </div>
            </div>
          </div>
        ) : (
          <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
            <div>
              <p className="text-sm font-bold text-slate-900 dark:text-white">
                Sign in to SD MUSIC
              </p>
              <p className="text-xs text-slate-500 dark:text-slate-400 mt-0.5">
                Use Google or Email & Password to manage your account and active devices.
              </p>
            </div>
            <div className="flex items-center gap-2 shrink-0">
              <button
                type="button"
                onClick={() => onOpenAuthModal('signin')}
                className="inline-flex items-center gap-2 px-4 py-2.5 rounded-xl bg-indigo-600 hover:bg-indigo-700 text-white text-xs font-bold shadow-sm transition-colors cursor-pointer"
              >
                <LogIn className="w-4 h-4" />
                <span>Sign In</span>
              </button>
              <Link
                href="/login"
                className="inline-flex items-center gap-1.5 px-3.5 py-2.5 rounded-xl bg-slate-100 dark:bg-slate-800 text-slate-800 dark:text-slate-100 text-xs font-bold hover:bg-slate-200 dark:hover:bg-slate-700 transition-colors"
              >
                <span>Full Login Page</span>
              </Link>
            </div>
          </div>
        )}
      </section>

      {/* Music Source */}
      <section className="rounded-3xl bg-white/85 dark:bg-slate-900/80 border border-slate-200/80 dark:border-slate-800 p-5 shadow-sm space-y-3">
        <div className="flex items-center gap-2 text-xs font-extrabold uppercase tracking-wider text-indigo-600 dark:text-indigo-400">
          <Radio className="w-4 h-4" />
          <span>Music Source</span>
        </div>
        <div className="grid grid-cols-2 gap-2.5">
          {(
            [
              { id: 'ytmusic', label: 'YouTube Music' },
              { id: 'youtube', label: 'YouTube' },
            ] as const
          ).map((opt) => {
            const active = searchSource === opt.id;
            return (
              <button
                key={opt.id}
                type="button"
                onClick={() => handleSourceChange(opt.id)}
                className={`flex items-center justify-center gap-2 px-4 py-3 rounded-2xl text-sm font-bold border transition-all cursor-pointer ${
                  active
                    ? 'bg-indigo-600 text-white border-indigo-600 shadow-sm'
                    : 'bg-slate-50 dark:bg-slate-800/70 text-slate-700 dark:text-slate-200 border-slate-200/80 dark:border-slate-700 hover:bg-slate-100 dark:hover:bg-slate-800'
                }`}
              >
                {active && <Check className="w-4 h-4" />}
                <span>{opt.label}</span>
              </button>
            );
          })}
        </div>
      </section>

      {/* Music Languages */}
      <section className="rounded-3xl bg-white/85 dark:bg-slate-900/80 border border-slate-200/80 dark:border-slate-800 p-5 shadow-sm space-y-3">
        <div className="flex items-center justify-between gap-2">
          <div className="flex items-center gap-2 text-xs font-extrabold uppercase tracking-wider text-indigo-600 dark:text-indigo-400">
            <Globe className="w-4 h-4" />
            <span>Music Languages</span>
          </div>
          {selectedLanguages.length > 0 && (
            <button
              type="button"
              onClick={() => {
                setSelectedLanguages([]);
                showNotification({
                  id: 'music-lang',
                  message: 'Music languages reset to All Languages',
                  type: 'info',
                });
              }}
              className="inline-flex items-center gap-1 text-xs font-bold text-indigo-600 dark:text-indigo-400 hover:underline cursor-pointer"
            >
              <RotateCcw className="w-3.5 h-3.5" />
              <span>Reset All</span>
            </button>
          )}
        </div>
        <p className="text-xs text-slate-500 dark:text-slate-400">
          {selectedLanguages.length === 0
            ? 'Showing global recommendations across all languages.'
            : `Prioritizing ${selectedLanguages.length} selected language${selectedLanguages.length === 1 ? '' : 's'} (up to 8).`}
        </p>
        <div className="flex flex-wrap gap-2">
          {MUSIC_LANGUAGE_OPTIONS.map((lang) => {
            const active = selectedLanguages.includes(lang.id);
            return (
              <button
                key={lang.id}
                type="button"
                onClick={() => handleToggleLanguage(lang.id)}
                className={`inline-flex items-center gap-1.5 px-3 py-1.5 rounded-xl text-xs font-bold border transition-all cursor-pointer ${
                  active
                    ? 'bg-indigo-600 text-white border-indigo-600 shadow-xs'
                    : 'bg-slate-50 dark:bg-slate-800/70 text-slate-700 dark:text-slate-200 border-slate-200/80 dark:border-slate-700 hover:bg-slate-100 dark:hover:bg-slate-800'
                }`}
              >
                {active && <Check className="w-3.5 h-3.5" />}
                <span>{lang.label}</span>
              </button>
            );
          })}
        </div>
      </section>

      {/* Preferred Audio Quality */}
      <section className="rounded-3xl bg-white/85 dark:bg-slate-900/80 border border-slate-200/80 dark:border-slate-800 p-5 shadow-sm space-y-3">
        <div className="flex items-center gap-2 text-xs font-extrabold uppercase tracking-wider text-indigo-600 dark:text-indigo-400">
          <Sliders className="w-4 h-4" />
          <span>Preferred Audio Quality</span>
        </div>
        <div className="grid grid-cols-1 sm:grid-cols-2 gap-2">
          {AUDIO_QUALITY_OPTIONS.map((opt) => {
            const active = preferredAudioQuality === opt.kbps;
            return (
              <button
                key={opt.kbps}
                type="button"
                onClick={() => handleQualityChange(opt.kbps)}
                className={`flex items-center justify-between px-4 py-2.5 rounded-2xl border text-left transition-all cursor-pointer ${
                  active
                    ? 'bg-indigo-50 dark:bg-indigo-500/20 border-indigo-500 text-indigo-700 dark:text-indigo-200'
                    : 'bg-slate-50 dark:bg-slate-800/60 border-slate-200/80 dark:border-slate-700 text-slate-800 dark:text-slate-200 hover:bg-slate-100 dark:hover:bg-slate-800'
                }`}
              >
                <div>
                  <p className="text-sm font-bold">{opt.label}</p>
                  <p className="text-[11px] opacity-75">{opt.desc}</p>
                </div>
                {active && <Check className="w-4 h-4 shrink-0" />}
              </button>
            );
          })}
        </div>
      </section>

      {/* Appearance Theme */}
      <section className="rounded-3xl bg-white/85 dark:bg-slate-900/80 border border-slate-200/80 dark:border-slate-800 p-5 shadow-sm space-y-3">
        <div className="flex items-center gap-2 text-xs font-extrabold uppercase tracking-wider text-indigo-600 dark:text-indigo-400">
          <Headphones className="w-4 h-4" />
          <span>Appearance</span>
        </div>
        <div className="grid grid-cols-2 gap-2.5">
          <button
            type="button"
            onClick={() => setTheme('light')}
            className={`flex items-center justify-center gap-2 px-4 py-2.5 rounded-2xl text-sm font-bold border transition-all cursor-pointer ${
              !isDark
                ? 'bg-indigo-600 text-white border-indigo-600'
                : 'bg-slate-50 dark:bg-slate-800/70 text-slate-700 dark:text-slate-200 border-slate-200/80 dark:border-slate-700'
            }`}
          >
            <Sun className="w-4 h-4" />
            <span>Light</span>
          </button>
          <button
            type="button"
            onClick={() => setTheme('dark')}
            className={`flex items-center justify-center gap-2 px-4 py-2.5 rounded-2xl text-sm font-bold border transition-all cursor-pointer ${
              isDark
                ? 'bg-indigo-600 text-white border-indigo-600'
                : 'bg-slate-50 dark:bg-slate-800/70 text-slate-700 dark:text-slate-200 border-slate-200/80 dark:border-slate-700'
            }`}
          >
            <Moon className="w-4 h-4" />
            <span>Dark</span>
          </button>
        </div>
      </section>

      {/* About SD MUSIC */}
      <section className="rounded-3xl bg-white/85 dark:bg-slate-900/80 border border-slate-200/80 dark:border-slate-800 p-5 shadow-sm flex items-center gap-4">
        <img
          src="/sd-music-logo.png"
          alt="SD MUSIC Logo"
          className="w-14 h-14 rounded-2xl object-cover shadow-sm shrink-0"
        />
        <div>
          <h2 className="text-base font-extrabold text-slate-900 dark:text-white">SD MUSIC</h2>
          <p className="text-xs text-slate-500 dark:text-slate-400">
            Lightweight music discovery, streaming, synced lyrics, and secure cloud authentication.
          </p>
        </div>
      </section>

      {/* Developer Info Card */}
      <section className="rounded-3xl bg-white/85 dark:bg-slate-900/80 border border-slate-200/80 dark:border-slate-800 p-5 shadow-sm space-y-4">
        <div className="flex items-center gap-2 text-xs font-extrabold uppercase tracking-wider text-indigo-600 dark:text-indigo-400">
          <Code2 className="w-4 h-4" />
          <span>Developer Info</span>
        </div>

        <div className="flex items-center gap-4">
          {DEVELOPER_INFO.photoUrl ? (
            <img
              src={DEVELOPER_INFO.photoUrl}
              alt={DEVELOPER_INFO.name}
              className="w-16 h-16 rounded-full object-cover border-2 border-indigo-500/40 shadow-sm shrink-0"
              referrerPolicy="no-referrer"
            />
          ) : (
            <div
              aria-label="Developer photo placeholder"
              className="w-16 h-16 rounded-full bg-slate-100 dark:bg-slate-800/80 border-2 border-dashed border-slate-300 dark:border-slate-600 flex flex-col items-center justify-center text-slate-400 dark:text-slate-500 shrink-0"
            >
              <User className="w-6 h-6" />
              <span className="text-[9px] font-bold uppercase tracking-wider mt-0.5">Photo</span>
            </div>
          )}

          <div className="min-w-0">
            <h3 className="text-base font-extrabold text-slate-900 dark:text-white truncate">
              {DEVELOPER_INFO.name}
            </h3>
            <p className="text-xs font-medium text-slate-500 dark:text-slate-400">
              {DEVELOPER_INFO.role}
            </p>
          </div>
        </div>

        {/* Social Link Placeholders */}
        <div className="grid grid-cols-1 sm:grid-cols-2 gap-2.5">
          {DEVELOPER_INFO.facebookUrl ? (
            <a
              href={DEVELOPER_INFO.facebookUrl}
              target="_blank"
              rel="noopener noreferrer"
              className="flex items-center justify-between gap-2 px-4 py-2.5 rounded-2xl bg-slate-50 dark:bg-slate-800/70 border border-slate-200/80 dark:border-slate-700 text-slate-800 dark:text-slate-200 hover:border-blue-400/70 hover:bg-blue-50/60 dark:hover:bg-blue-500/10 transition-colors"
            >
              <span className="flex items-center gap-2.5 text-sm font-bold">
                <Facebook className="w-4 h-4 text-blue-600 dark:text-blue-400 shrink-0" />
                <span>Facebook</span>
              </span>
              <ExternalLink className="w-3.5 h-3.5 text-slate-400 shrink-0" />
            </a>
          ) : (
            <button
              type="button"
              onClick={() =>
                showNotification('Facebook link placeholder — add your URL in DEVELOPER_INFO.', 'info')
              }
              className="flex items-center justify-between gap-2 px-4 py-2.5 rounded-2xl bg-slate-50 dark:bg-slate-800/60 border border-dashed border-slate-300 dark:border-slate-700 text-slate-700 dark:text-slate-300 hover:bg-slate-100 dark:hover:bg-slate-800 transition-colors cursor-pointer"
            >
              <span className="flex items-center gap-2.5 text-sm font-bold">
                <Facebook className="w-4 h-4 text-blue-600 dark:text-blue-400 shrink-0" />
                <span>Facebook</span>
              </span>
              <span className="text-[11px] font-semibold text-slate-400 dark:text-slate-500">
                Add link
              </span>
            </button>
          )}

          {DEVELOPER_INFO.instagramUrl ? (
            <a
              href={DEVELOPER_INFO.instagramUrl}
              target="_blank"
              rel="noopener noreferrer"
              className="flex items-center justify-between gap-2 px-4 py-2.5 rounded-2xl bg-slate-50 dark:bg-slate-800/70 border border-slate-200/80 dark:border-slate-700 text-slate-800 dark:text-slate-200 hover:border-pink-400/70 hover:bg-pink-50/60 dark:hover:bg-pink-500/10 transition-colors"
            >
              <span className="flex items-center gap-2.5 text-sm font-bold">
                <Instagram className="w-4 h-4 text-pink-600 dark:text-pink-400 shrink-0" />
                <span>Instagram</span>
              </span>
              <ExternalLink className="w-3.5 h-3.5 text-slate-400 shrink-0" />
            </a>
          ) : (
            <button
              type="button"
              onClick={() =>
                showNotification('Instagram link placeholder — add your URL in DEVELOPER_INFO.', 'info')
              }
              className="flex items-center justify-between gap-2 px-4 py-2.5 rounded-2xl bg-slate-50 dark:bg-slate-800/60 border border-dashed border-slate-300 dark:border-slate-700 text-slate-700 dark:text-slate-300 hover:bg-slate-100 dark:hover:bg-slate-800 transition-colors cursor-pointer"
            >
              <span className="flex items-center gap-2.5 text-sm font-bold">
                <Instagram className="w-4 h-4 text-pink-600 dark:text-pink-400 shrink-0" />
                <span>Instagram</span>
              </span>
              <span className="text-[11px] font-semibold text-slate-400 dark:text-slate-500">
                Add link
              </span>
            </button>
          )}
        </div>

        {/* Feedback Email Slot */}
        <a
          href={`mailto:${DEVELOPER_INFO.feedbackEmail}?subject=${encodeURIComponent('SD MUSIC Feedback')}`}
          className="flex items-center justify-between gap-3 px-4 py-3 rounded-2xl bg-indigo-50/70 dark:bg-indigo-500/10 border border-indigo-200/70 dark:border-indigo-500/25 hover:bg-indigo-100/70 dark:hover:bg-indigo-500/20 transition-colors"
        >
          <div className="flex items-center gap-3 min-w-0">
            <div className="w-9 h-9 rounded-xl bg-indigo-600/15 dark:bg-indigo-400/15 text-indigo-600 dark:text-indigo-400 flex items-center justify-center shrink-0">
              <Mail className="w-4 h-4" />
            </div>
            <div className="min-w-0">
              <p className="text-[11px] font-bold uppercase tracking-wider text-indigo-600 dark:text-indigo-400">
                Send Feedback
              </p>
              <p className="text-sm font-bold text-slate-900 dark:text-white truncate">
                {DEVELOPER_INFO.feedbackEmail}
              </p>
            </div>
          </div>
          <ExternalLink className="w-4 h-4 text-indigo-500 dark:text-indigo-400 shrink-0" />
        </a>
      </section>
    </div>
  );
}
