'use client';

import React, { useEffect, useState } from 'react';
import { usePathname } from 'next/navigation';
import { AnimatePresence, motion, useReducedMotion } from 'motion/react';
import {
  X,
} from 'lucide-react';
import {
  dismissNotification,
  getActiveNotification,
  getBottomNavVisible,
  subscribeBottomNavVisibility,
  subscribeNotifications,
  type AppNotification,
} from '@/lib/notifications';
import {
  getCompactStatusRingClass,
  renderCompactStatusIcon,
} from '@/components/CompactStatusBanner';
import { GPU_STYLE, SPRING_SNAPPY } from '@/lib/motion';

export default function NotificationBanner() {
  const pathname = usePathname();
  const prefersReducedMotion = useReducedMotion();
  const [notification, setNotification] = useState<AppNotification | null>(() =>
    getActiveNotification()
  );
  const [bottomNavVisible, setBottomNavVisible] = useState<boolean>(() =>
    getBottomNavVisible()
  );
  const [keyboardHidingNav, setKeyboardHidingNav] = useState<boolean>(false);

  useEffect(() => {
    const unsubNotif = subscribeNotifications(setNotification);
    const unsubNav = subscribeBottomNavVisibility(setBottomNavVisible);
    const syncKeyboardBannerOffset = () => {
      const isKbOpen =
        typeof document !== 'undefined' &&
        document.documentElement.dataset.keyboardOpen === 'true' &&
        window.innerWidth < 1024;
      setKeyboardHidingNav(isKbOpen);
    };
    const handleKeyboardState = (e: Event) => {
      const open = Boolean((e as CustomEvent<{ open?: boolean }>)?.detail?.open);
      setKeyboardHidingNav(open && window.innerWidth < 1024);
    };
    syncKeyboardBannerOffset();
    window.addEventListener('calcmax:keyboard-state', handleKeyboardState);
    window.addEventListener('resize', syncKeyboardBannerOffset, { passive: true });
    return () => {
      unsubNotif();
      unsubNav();
      window.removeEventListener('calcmax:keyboard-state', handleKeyboardState);
      window.removeEventListener('resize', syncKeyboardBannerOffset);
    };
  }, []);

  const hasBottomNavBar = pathname === '/' && bottomNavVisible && !keyboardHidingNav;
  const bottomPositionClass = hasBottomNavBar
    ? 'bottom-[calc(6.75rem+env(safe-area-inset-bottom,0px))]'
    : 'bottom-[calc(1.25rem+env(safe-area-inset-bottom,0px))]';

  const effectiveActionLabel =
    notification?.actionLabel || (notification?.deepLink ? 'Open' : undefined);

  const isInteractiveDismissVisible =
    Boolean(notification) &&
    (notification!.duration === 0 ||
      notification!.type === 'error' ||
      notification!.type === 'warning' ||
      Boolean(effectiveActionLabel));

  const triggerBannerAction = (notif: AppNotification) => {
    const action = notif.onAction;
    dismissNotification(notif.id);
    action?.();
  };

  return (
    <div
      className={`fixed left-1/2 -translate-x-1/2 ${bottomPositionClass} z-[100070] pointer-events-none w-auto max-w-[min(calc(100vw-1.25rem),26rem)] transition-[bottom] duration-200`}
    >
      <AnimatePresence mode="wait">
        {notification && (
          <motion.div
            key={`${notification.id}-${notification.type}-${notification.timestamp}`}
            initial={
              prefersReducedMotion
                ? { opacity: 0 }
                : { opacity: 0, y: 12, scale: 0.96 }
            }
            animate={
              prefersReducedMotion
                ? { opacity: 1 }
                : { opacity: 1, y: 0, scale: 1 }
            }
            exit={
              prefersReducedMotion
                ? { opacity: 0 }
                : { opacity: 0, y: 8, scale: 0.96 }
            }
            transition={prefersReducedMotion ? { duration: 0.12 } : SPRING_SNAPPY}
            style={GPU_STYLE}
            role={notification.type === 'error' ? 'alert' : 'status'}
            aria-live={notification.type === 'error' ? 'assertive' : 'polite'}
            data-testid="unified-notification-banner"
            data-glass="toast"
            onClick={() => {
              if (notification.deepLink) {
                triggerBannerAction(notification);
              } else if (!notification.actionLabel) {
                dismissNotification(notification.id);
              }
            }}
            className={`pointer-events-auto flex items-center gap-2 min-h-[34px] max-h-[34px] px-3.5 py-2 rounded-full bg-slate-900/90 text-white backdrop-blur-2xl shadow-[0_12px_32px_rgba(15,23,42,0.34)] border ${getCompactStatusRingClass(
              notification.type
            )} cursor-pointer select-none max-w-full overflow-hidden`}
          >
            <div className="shrink-0 flex items-center">
              {renderCompactStatusIcon(notification.type)}
            </div>

            <p className="min-w-0 flex-1 text-xs font-semibold tracking-tight leading-none text-white/95 truncate whitespace-nowrap">
              {notification.message}
            </p>

            {effectiveActionLabel && (notification.onAction || notification.deepLink) && (
              <button
                type="button"
                onClick={(e) => {
                  e.stopPropagation();
                  triggerBannerAction(notification);
                }}
                className="px-2 py-0.5 rounded-full bg-white text-slate-900 hover:bg-slate-100 text-[11px] font-bold leading-none whitespace-nowrap shrink-0 transition-colors cursor-pointer"
              >
                {effectiveActionLabel}
              </button>
            )}

            {isInteractiveDismissVisible && (
              <button
                type="button"
                onClick={(e) => {
                  e.stopPropagation();
                  dismissNotification(notification.id);
                }}
                aria-label="Dismiss notification"
                className="w-4 h-4 -mr-0.5 rounded-full flex items-center justify-center text-white/65 hover:text-white hover:bg-white/10 transition-colors shrink-0 cursor-pointer"
              >
                <X className="w-3 h-3" />
              </button>
            )}
          </motion.div>
        )}
      </AnimatePresence>
    </div>
  );
}
