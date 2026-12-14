'use client';

import { useEffect } from 'react';

const DESKTOP_MEDIA_QUERY = '(min-width: 1024px)';
const MIN_ZOOM = 0.75;
const MAX_ZOOM = 2.5;
const DEFAULT_ZOOM = 1;
const ZOOM_SNAP_EPSILON = 0.012;

const DESKTOP_VIEWPORT_CONTENT =
  'width=device-width, initial-scale=1, minimum-scale=0.75, maximum-scale=2.5, user-scalable=yes, viewport-fit=cover, interactive-widget=resizes-content';
const MOBILE_VIEWPORT_CONTENT =
  'width=device-width, initial-scale=1, minimum-scale=1, maximum-scale=1, user-scalable=no, viewport-fit=cover, interactive-widget=resizes-content';

interface SafariGestureEvent extends UIEvent {
  scale: number;
}

type BodyStyleWithZoom = CSSStyleDeclaration & { zoom?: string };

function clampZoom(value: number): number {
  if (!Number.isFinite(value)) return DEFAULT_ZOOM;
  const clamped = Math.min(MAX_ZOOM, Math.max(MIN_ZOOM, value));
  if (Math.abs(clamped - DEFAULT_ZOOM) <= ZOOM_SNAP_EPSILON) {
    return DEFAULT_ZOOM;
  }
  return Math.round(clamped * 1000) / 1000;
}

function getTouchDistance(touches: TouchList): number {
  if (touches.length < 2) return 0;
  const dx = touches[0].clientX - touches[1].clientX;
  const dy = touches[0].clientY - touches[1].clientY;
  return Math.hypot(dx, dy);
}

function syncViewportMeta(isDesktop: boolean) {
  if (typeof document === 'undefined') return;
  const content = isDesktop ? DESKTOP_VIEWPORT_CONTENT : MOBILE_VIEWPORT_CONTENT;
  let meta = document.querySelector<HTMLMetaElement>('meta[name="viewport"]');
  if (!meta) {
    meta = document.createElement('meta');
    meta.name = 'viewport';
    document.head.appendChild(meta);
  }
  if (meta.getAttribute('content') !== content) {
    meta.setAttribute('content', content);
  }
}

export default function DesktopPinchZoomController() {
  useEffect(() => {
    if (typeof window === 'undefined' || typeof document === 'undefined') return;

    const mediaQuery = window.matchMedia(DESKTOP_MEDIA_QUERY);
    let isDesktop = mediaQuery.matches;
    let currentZoom = DEFAULT_ZOOM;
    let targetZoom = DEFAULT_ZOOM;
    let rafId: number | null = null;
    let pinchStartDistance = 0;
    let pinchStartZoom = DEFAULT_ZOOM;
    let gestureStartZoom = DEFAULT_ZOOM;

    const applyZoom = (nextZoom: number) => {
      const normalized = clampZoom(nextZoom);
      currentZoom = normalized;
      targetZoom = normalized;

      const bodyStyle = document.body.style as BodyStyleWithZoom;
      if (normalized === DEFAULT_ZOOM) {
        if (bodyStyle.zoom) {
          bodyStyle.zoom = '';
        }
        if (document.documentElement.dataset.desktopZoom !== undefined) {
          delete document.documentElement.dataset.desktopZoom;
        }
      } else {
        bodyStyle.zoom = String(normalized);
        document.documentElement.dataset.desktopZoom = String(normalized);
      }

      window.dispatchEvent(
        new CustomEvent('calcmax:desktop-zoom', { detail: { zoom: normalized } })
      );
    };

    const scheduleZoomApply = (nextZoom: number) => {
      targetZoom = clampZoom(nextZoom);
      if (rafId !== null) return;
      rafId = window.requestAnimationFrame(() => {
        rafId = null;
        if (!isDesktop) {
          if (currentZoom !== DEFAULT_ZOOM) {
            applyZoom(DEFAULT_ZOOM);
          }
          return;
        }
        if (Math.abs(targetZoom - currentZoom) >= 0.001) {
          applyZoom(targetZoom);
        }
      });
    };

    const syncDesktopMode = () => {
      isDesktop = mediaQuery.matches;
      syncViewportMeta(isDesktop);
      if (!isDesktop) {
        pinchStartDistance = 0;
        if (rafId !== null) {
          window.cancelAnimationFrame(rafId);
          rafId = null;
        }
        if (currentZoom !== DEFAULT_ZOOM || document.documentElement.dataset.desktopZoom) {
          applyZoom(DEFAULT_ZOOM);
        }
      }
    };

    syncDesktopMode();

    const handleWheel = (event: WheelEvent) => {
      if (!event.ctrlKey) return;
      event.preventDefault();
      if (!isDesktop) return;

      const clampedDelta = Math.max(-60, Math.min(60, event.deltaY));
      const factor = Math.exp(-clampedDelta * 0.0085);
      scheduleZoomApply(targetZoom * factor);
    };

    const handleTouchStart = (event: TouchEvent) => {
      if (event.touches.length <= 1) return;
      if (!isDesktop) {
        if (event.cancelable) event.preventDefault();
        return;
      }
      if (event.touches.length === 2) {
        const distance = getTouchDistance(event.touches);
        if (distance > 10) {
          pinchStartDistance = distance;
          pinchStartZoom = currentZoom;
        }
      }
    };

    const handleTouchMove = (event: TouchEvent) => {
      if (event.touches.length <= 1) return;
      if (event.cancelable) event.preventDefault();
      if (!isDesktop) return;

      if (event.touches.length === 2) {
        const distance = getTouchDistance(event.touches);
        if (pinchStartDistance <= 10) {
          pinchStartDistance = distance;
          pinchStartZoom = currentZoom;
          return;
        }
        if (distance > 10) {
          const ratio = distance / pinchStartDistance;
          scheduleZoomApply(pinchStartZoom * ratio);
        }
      }
    };

    const handleTouchEnd = (event: TouchEvent) => {
      if (event.touches.length < 2) {
        pinchStartDistance = 0;
      }
    };

    const handleGestureStart = (event: Event) => {
      if (event.cancelable) event.preventDefault();
      if (!isDesktop) return;
      gestureStartZoom = currentZoom;
    };

    const handleGestureChange = (event: Event) => {
      if (event.cancelable) event.preventDefault();
      if (!isDesktop) return;
      const gestureEvent = event as SafariGestureEvent;
      if (typeof gestureEvent.scale === 'number' && Number.isFinite(gestureEvent.scale)) {
        scheduleZoomApply(gestureStartZoom * gestureEvent.scale);
      }
    };

    const handleGestureEnd = (event: Event) => {
      if (event.cancelable) event.preventDefault();
    };

    const handleKeyDown = (event: KeyboardEvent) => {
      if (!isDesktop) return;
      if ((event.ctrlKey || event.metaKey) && (event.key === '0' || event.code === 'Digit0')) {
        if (currentZoom !== DEFAULT_ZOOM) {
          event.preventDefault();
          applyZoom(DEFAULT_ZOOM);
        }
      }
    };

    if (typeof mediaQuery.addEventListener === 'function') {
      mediaQuery.addEventListener('change', syncDesktopMode);
    } else {
      mediaQuery.addListener(syncDesktopMode);
    }

    window.addEventListener('resize', syncDesktopMode, { passive: true });
    window.addEventListener('wheel', handleWheel, { passive: false });
    window.addEventListener('touchstart', handleTouchStart, { passive: false });
    window.addEventListener('touchmove', handleTouchMove, { passive: false });
    window.addEventListener('touchend', handleTouchEnd, { passive: true });
    window.addEventListener('touchcancel', handleTouchEnd, { passive: true });
    window.addEventListener('gesturestart', handleGestureStart, { passive: false });
    window.addEventListener('gesturechange', handleGestureChange, { passive: false });
    window.addEventListener('gestureend', handleGestureEnd, { passive: false });
    window.addEventListener('keydown', handleKeyDown);

    return () => {
      if (rafId !== null) {
        window.cancelAnimationFrame(rafId);
      }
      if (typeof mediaQuery.removeEventListener === 'function') {
        mediaQuery.removeEventListener('change', syncDesktopMode);
      } else {
        mediaQuery.removeListener(syncDesktopMode);
      }
      window.removeEventListener('resize', syncDesktopMode);
      window.removeEventListener('wheel', handleWheel);
      window.removeEventListener('touchstart', handleTouchStart);
      window.removeEventListener('touchmove', handleTouchMove);
      window.removeEventListener('touchend', handleTouchEnd);
      window.removeEventListener('touchcancel', handleTouchEnd);
      window.removeEventListener('gesturestart', handleGestureStart);
      window.removeEventListener('gesturechange', handleGestureChange);
      window.removeEventListener('gestureend', handleGestureEnd);
      window.removeEventListener('keydown', handleKeyDown);
      const bodyStyle = document.body.style as BodyStyleWithZoom;
      bodyStyle.zoom = '';
      delete document.documentElement.dataset.desktopZoom;
    };
  }, []);

  return null;
}
