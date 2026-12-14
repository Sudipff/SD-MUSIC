'use client';

import React from 'react';
import {
  AlertCircle,
  AlertTriangle,
  CheckCircle2,
  Info,
  RefreshCw,
} from 'lucide-react';
import type { NotificationType } from '@/lib/notifications';

export interface CompactStatusBannerProps {
  message: string;
  type?: NotificationType;
  actionLabel?: string;
  onAction?: () => void;
  actionTone?: 'default' | 'danger';
  icon?: React.ReactNode;
  className?: string;
  role?: 'status' | 'alert';
}

export function renderCompactStatusIcon(type: NotificationType) {
  switch (type) {
    case 'success':
      return <CheckCircle2 className="w-4 h-4 text-emerald-400 shrink-0" aria-hidden="true" />;
    case 'sync':
      return <RefreshCw className="w-4 h-4 text-sky-400 shrink-0 animate-spin" aria-hidden="true" />;
    case 'warning':
      return <AlertTriangle className="w-4 h-4 text-amber-400 shrink-0" aria-hidden="true" />;
    case 'error':
      return <AlertCircle className="w-4 h-4 text-rose-400 shrink-0" aria-hidden="true" />;
    case 'info':
    default:
      return <Info className="w-4 h-4 text-blue-400 shrink-0" aria-hidden="true" />;
  }
}

export function getCompactStatusRingClass(type: NotificationType): string {
  switch (type) {
    case 'success':
      return 'border-emerald-500/30';
    case 'sync':
      return 'border-sky-500/35';
    case 'warning':
      return 'border-amber-500/35';
    case 'error':
      return 'border-rose-500/40';
    case 'info':
    default:
      return 'border-white/15';
  }
}

/**
 * Shared single-line compact status banner matching the exact typography,
 * padding, icon sizing, and non-wrapping truncation of the global toast pill.
 */
export default function CompactStatusBanner({
  message,
  type = 'info',
  actionLabel,
  onAction,
  actionTone = 'default',
  icon,
  className = '',
  role,
}: CompactStatusBannerProps) {
  const effectiveRole = role ?? (type === 'error' ? 'alert' : 'status');

  return (
    <div
      role={effectiveRole}
      data-glass="toast"
      className={`inline-flex items-center gap-2 min-h-[34px] max-h-[34px] px-3.5 py-2 rounded-full bg-slate-900/90 text-white backdrop-blur-2xl shadow-[0_8px_22px_rgba(15,23,42,0.22)] border ${getCompactStatusRingClass(
        type
      )} max-w-full overflow-hidden select-none ${className}`}
    >
      <span className="shrink-0 flex items-center">
        {icon ?? renderCompactStatusIcon(type)}
      </span>

      <span className="min-w-0 flex-1 text-xs font-semibold tracking-tight leading-none text-white/95 truncate whitespace-nowrap">
        {message}
      </span>

      {actionLabel && onAction && (
        <button
          type="button"
          onClick={onAction}
          className={`px-2 py-0.5 rounded-full text-[11px] font-bold leading-none whitespace-nowrap shrink-0 transition-colors cursor-pointer ${
            actionTone === 'danger'
              ? 'bg-rose-500/20 text-rose-200 hover:bg-rose-500/35'
              : 'bg-white text-slate-900 hover:bg-slate-100'
          }`}
        >
          {actionLabel}
        </button>
      )}
    </div>
  );
}
