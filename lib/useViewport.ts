'use client';

import { useEffect, useState } from 'react';

export type ViewportBreakpoint = 'mobile' | 'tablet' | 'desktop';

export interface ViewportState {
  width: number;
  height: number;
  breakpoint: ViewportBreakpoint;
  isMobile: boolean;
  isTablet: boolean;
  isDesktop: boolean;
  isHydrated: boolean;
}

export const MOBILE_MAX_WIDTH = 767.98;
export const TABLET_MIN_WIDTH = 768;
export const TABLET_MAX_WIDTH = 1023.98;
export const DESKTOP_MIN_WIDTH = 1024;

function readVisualWidth(): number {
  if (typeof window === 'undefined') return 0;
  const innerW = window.innerWidth || 0;
  const docW = typeof document !== 'undefined' ? document.documentElement?.clientWidth || 0 : 0;
  const vvW = window.visualViewport?.width ? Math.round(window.visualViewport.width) : 0;
  const candidates = [innerW, docW, vvW].filter((v) => v > 0);
  if (candidates.length === 0) return 0;
  // Use the smallest measured layout viewport width so overflowing content never inflates breakpoint detection
  return Math.min(...candidates);
}

function readVisualHeight(): number {
  if (typeof window === 'undefined') return 0;
  const innerH = window.innerHeight || 0;
  const docH = typeof document !== 'undefined' ? document.documentElement?.clientHeight || 0 : 0;
  return docH > 0 && innerH > 0 ? Math.min(innerH, docH) : innerH || docH || 0;
}

export function resolveBreakpointFromWidth(width: number): ViewportBreakpoint {
  if (typeof window !== 'undefined' && typeof window.matchMedia === 'function') {
    if (window.matchMedia(`(max-width: ${MOBILE_MAX_WIDTH}px)`).matches) {
      return 'mobile';
    }
    if (
      window.matchMedia(`(min-width: ${TABLET_MIN_WIDTH}px) and (max-width: ${TABLET_MAX_WIDTH}px)`).matches
    ) {
      return 'tablet';
    }
    if (window.matchMedia(`(min-width: ${DESKTOP_MIN_WIDTH}px)`).matches) {
      return 'desktop';
    }
  }
  if (width >= DESKTOP_MIN_WIDTH) return 'desktop';
  if (width >= TABLET_MIN_WIDTH) return 'tablet';
  return 'mobile';
}

export function getViewportSnapshot(): ViewportState {
  if (typeof window === 'undefined') {
    return {
      width: 0,
      height: 0,
      breakpoint: 'mobile',
      isMobile: true,
      isTablet: false,
      isDesktop: false,
      isHydrated: false,
    };
  }

  const width = readVisualWidth();
  const height = readVisualHeight();
  const breakpoint = resolveBreakpointFromWidth(width);

  return {
    width,
    height,
    breakpoint,
    isMobile: breakpoint === 'mobile',
    isTablet: breakpoint === 'tablet',
    isDesktop: breakpoint === 'desktop',
    isHydrated: true,
  };
}

export function isMobileViewportNow(): boolean {
  if (typeof window === 'undefined') return true;
  if (typeof window.matchMedia === 'function') {
    if (window.matchMedia(`(max-width: ${MOBILE_MAX_WIDTH}px)`).matches) {
      return true;
    }
  }
  return readVisualWidth() < TABLET_MIN_WIDTH;
}

export function useViewport(): ViewportState {
  // Default mobile-first during SSR so mobile screens never briefly receive a desktop layout pass
  const [viewport, setViewport] = useState<ViewportState>({
    width: 0,
    height: 0,
    breakpoint: 'mobile',
    isMobile: true,
    isTablet: false,
    isDesktop: false,
    isHydrated: false,
  });

  useEffect(() => {
    if (typeof window === 'undefined') return;

    const sync = () => {
      const next = getViewportSnapshot();
      setViewport((prev) => {
        if (
          prev.isHydrated === next.isHydrated &&
          prev.width === next.width &&
          prev.height === next.height &&
          prev.breakpoint === next.breakpoint
        ) {
          return prev;
        }
        return next;
      });
    };

    sync();

    const mobileMq = window.matchMedia(`(max-width: ${MOBILE_MAX_WIDTH}px)`);
    const tabletMq = window.matchMedia(
      `(min-width: ${TABLET_MIN_WIDTH}px) and (max-width: ${TABLET_MAX_WIDTH}px)`
    );
    const desktopMq = window.matchMedia(`(min-width: ${DESKTOP_MIN_WIDTH}px)`);

    mobileMq.addEventListener?.('change', sync);
    tabletMq.addEventListener?.('change', sync);
    desktopMq.addEventListener?.('change', sync);
    window.addEventListener('resize', sync, { passive: true });
    window.addEventListener('orientationchange', sync, { passive: true });
    window.visualViewport?.addEventListener('resize', sync);

    return () => {
      mobileMq.removeEventListener?.('change', sync);
      tabletMq.removeEventListener?.('change', sync);
      desktopMq.removeEventListener?.('change', sync);
      window.removeEventListener('resize', sync);
      window.removeEventListener('orientationchange', sync);
      window.visualViewport?.removeEventListener('resize', sync);
    };
  }, []);

  return viewport;
}

/**
 * Lightweight breakpoint-only hook using matchMedia.
 * Avoids re-rendering the root app tree when vertical height changes
 * (e.g. mobile browser address bar show/hide during scroll or soft keyboard toggle).
 */
export function useViewportBreakpoint(): ViewportBreakpoint {
  const [breakpoint, setBreakpoint] = useState<ViewportBreakpoint>('mobile');

  useEffect(() => {
    if (typeof window === 'undefined' || typeof window.matchMedia !== 'function') return;

    const mobileMq = window.matchMedia(`(max-width: ${MOBILE_MAX_WIDTH}px)`);
    const tabletMq = window.matchMedia(
      `(min-width: ${TABLET_MIN_WIDTH}px) and (max-width: ${TABLET_MAX_WIDTH}px)`
    );
    const desktopMq = window.matchMedia(`(min-width: ${DESKTOP_MIN_WIDTH}px)`);

    const syncBreakpoint = () => {
      const next: ViewportBreakpoint = desktopMq.matches
        ? 'desktop'
        : tabletMq.matches
        ? 'tablet'
        : 'mobile';
      setBreakpoint((prev) => (prev === next ? prev : next));
    };

    syncBreakpoint();

    mobileMq.addEventListener?.('change', syncBreakpoint);
    tabletMq.addEventListener?.('change', syncBreakpoint);
    desktopMq.addEventListener?.('change', syncBreakpoint);

    return () => {
      mobileMq.removeEventListener?.('change', syncBreakpoint);
      tabletMq.removeEventListener?.('change', syncBreakpoint);
      desktopMq.removeEventListener?.('change', syncBreakpoint);
    };
  }, []);

  return breakpoint;
}

