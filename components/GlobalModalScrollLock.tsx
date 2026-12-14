'use client';

import React, { createContext, useContext, useEffect, useId, useState } from 'react';

interface ModalScrollLockContextValue {
  isModalOpen: boolean;
  activeModalCount: number;
  acquireLock: (id: string) => void;
  releaseLock: (id: string) => void;
}

const ModalScrollLockContext = createContext<ModalScrollLockContextValue>({
  isModalOpen: false,
  activeModalCount: 0,
  acquireLock: () => {},
  releaseLock: () => {},
});

const EXPLICIT_MODAL_SELECTOR = [
  '[role="dialog"]',
  '[role="alertdialog"]',
  '[aria-modal="true"]',
  '[data-glass="backdrop"]',
  '[data-glass="modal"]',
  '[data-modal-lock="true"]',
  '[data-delete-modal="true"]',
  '#auth-modal-portal-backdrop',
  '[data-note-editor="true"]',
  '[data-task-detail="true"]',
  '[data-task-create="true"]',
].join(', ');

const manualLockIds = new Set<string>();
const stateListeners = new Set<() => void>();
let currentDomModalCount = 0;
let isScrollLocked = false;
let savedScrollY = 0;

function notifyLockSubscribers() {
  stateListeners.forEach((fn) => {
    try {
      fn();
    } catch {
      // Ignore subscriber errors
    }
  });
}

function isElementVisibleModal(el: Element): el is HTMLElement {
  if (!(el instanceof HTMLElement)) return false;
  if (el.hidden) return false;
  if (el.getAttribute('aria-hidden') === 'true' && el.getAttribute('aria-modal') !== 'true') {
    return false;
  }
  const style = window.getComputedStyle(el);
  if (
    style.display === 'none' ||
    style.visibility === 'hidden' ||
    style.pointerEvents === 'none'
  ) {
    return false;
  }
  const rect = el.getBoundingClientRect();
  return rect.width > 0 && rect.height > 0;
}

function isFullViewportOverlayModal(el: HTMLElement): boolean {
  if (
    el.dataset.floatingBottomNavWrapper === 'true' ||
    el.dataset.glass === 'toast' ||
    el.dataset.statusBarShield === 'true' ||
    el.getAttribute('role') === 'status' ||
    el.getAttribute('aria-live')
  ) {
    return false;
  }
  if (!isElementVisibleModal(el)) return false;
  const style = window.getComputedStyle(el);
  if (style.position !== 'fixed') return false;
  const zIndex = Number.parseInt(style.zIndex || '0', 10);
  if (!Number.isFinite(zIndex) || zIndex < 50) return false;
  const rect = el.getBoundingClientRect();
  const vw = window.innerWidth || document.documentElement.clientWidth || 0;
  const vh = window.innerHeight || document.documentElement.clientHeight || 0;
  return rect.width >= vw * 0.92 && rect.height >= vh * 0.92;
}

function countActiveDomModals(): number {
  if (typeof document === 'undefined' || !document.body) return 0;

  const detectedRoots = new Set<HTMLElement>();
  const explicitMatches = document.body.querySelectorAll(EXPLICIT_MODAL_SELECTOR);
  explicitMatches.forEach((node) => {
    if (isElementVisibleModal(node)) {
      detectedRoots.add(node);
    }
  });

  // Also detect full-viewport fixed overlays (e.g. portals without role="dialog")
  const fixedOverlays = document.body.querySelectorAll('.fixed.inset-0');
  fixedOverlays.forEach((node) => {
    if (node instanceof HTMLElement && isFullViewportOverlayModal(node)) {
      detectedRoots.add(node);
    }
  });

  return detectedRoots.size;
}

function captureCurrentScrollY(): number {
  const inlineTop = document.body.style.top;
  if (document.body.style.position === 'fixed' && inlineTop) {
    const parsed = Number.parseFloat(inlineTop);
    if (Number.isFinite(parsed) && parsed < 0) {
      return Math.round(Math.abs(parsed));
    }
  }
  return Math.max(
    0,
    Math.round(window.scrollY || window.pageYOffset || document.documentElement.scrollTop || 0)
  );
}

function applyScrollLock(shouldLock: boolean) {
  if (typeof window === 'undefined' || typeof document === 'undefined') return;
  const html = document.documentElement;
  const body = document.body;
  if (!html || !body) return;

  if (shouldLock === isScrollLocked) return;

  if (shouldLock) {
    savedScrollY = captureCurrentScrollY();
    const scrollbarGap = Math.max(0, window.innerWidth - html.clientWidth);
    html.style.setProperty('--modal-lock-scroll-top', `-${savedScrollY}px`);
    html.style.setProperty('--modal-lock-scrollbar-gap', `${scrollbarGap}px`);
    html.dataset.modalOpen = 'true';
    html.classList.add('modal-scroll-locked');
    body.classList.add('modal-scroll-locked');
    isScrollLocked = true;
  } else {
    const restoreY = savedScrollY;
    isScrollLocked = false;
    delete html.dataset.modalOpen;
    html.classList.remove('modal-scroll-locked');
    body.classList.remove('modal-scroll-locked');
    html.style.removeProperty('--modal-lock-scroll-top');
    html.style.removeProperty('--modal-lock-scrollbar-gap');
    try {
      window.scrollTo({ top: restoreY, left: 0, behavior: 'instant' as ScrollBehavior });
    } catch {
      window.scrollTo(0, restoreY);
    }
  }
}

function syncGlobalLockState() {
  const total = manualLockIds.size + currentDomModalCount;
  applyScrollLock(total > 0);
  notifyLockSubscribers();
}

export function acquireModalScrollLock(id: string) {
  if (!id) return;
  manualLockIds.add(id);
  syncGlobalLockState();
}

export function releaseModalScrollLock(id: string) {
  if (!id) return;
  if (manualLockIds.delete(id)) {
    syncGlobalLockState();
  }
}

export function useModalScrollLock(isOpen: boolean, customId?: string) {
  const autoId = useId();
  const lockId = customId || `modal-lock-${autoId}`;

  useEffect(() => {
    if (!isOpen) return;
    acquireModalScrollLock(lockId);
    return () => {
      releaseModalScrollLock(lockId);
    };
  }, [isOpen, lockId]);
}

export function useModalLockState(): ModalScrollLockContextValue {
  return useContext(ModalScrollLockContext);
}

function findActiveModalRootForNode(target: EventTarget | null): HTMLElement | null {
  if (!(target instanceof Node)) return null;
  let el: HTMLElement | null =
    target instanceof HTMLElement ? target : target.parentElement;

  while (el && el !== document.body && el !== document.documentElement) {
    if (
      el.matches(EXPLICIT_MODAL_SELECTOR) ||
      (el.classList.contains('fixed') && el.classList.contains('inset-0') && isFullViewportOverlayModal(el))
    ) {
      return el;
    }
    el = el.parentElement;
  }
  return null;
}

function findScrollableWithinModal(
  target: EventTarget | null,
  modalRoot: HTMLElement
): HTMLElement | null {
  if (!(target instanceof Node)) return null;
  let el: HTMLElement | null =
    target instanceof HTMLElement ? target : target.parentElement;

  while (el && el !== document.body && el !== document.documentElement) {
    const style = window.getComputedStyle(el);
    const overflowY = style.overflowY;
    const overflowX = style.overflowX;
    const canScrollY =
      (overflowY === 'auto' || overflowY === 'scroll' || overflowY === 'overlay') &&
      el.scrollHeight > el.clientHeight + 1;
    const canScrollX =
      (overflowX === 'auto' || overflowX === 'scroll' || overflowX === 'overlay') &&
      el.scrollWidth > el.clientWidth + 1;

    if (canScrollY || canScrollX) {
      return el;
    }
    if (el === modalRoot) break;
    el = el.parentElement;
  }
  return null;
}

/**
 * GlobalModalScrollLockProvider
 * -----------------------------
 * Provides both explicit modal scroll-lock state management (`useModalScrollLock`,
 * `acquireModalScrollLock`, `releaseModalScrollLock`) and an automatic DOM observer
 * that locks underlying page scroll whenever ANY dialog, pop-up, or modal is active,
 * keeping background content strictly pinned in place until fully dismissed.
 */
export function GlobalModalScrollLockProvider({
  children,
}: {
  children?: React.ReactNode;
}) {
  const [activeModalCount, setActiveModalCount] = useState<number>(0);

  useEffect(() => {
    if (typeof window === 'undefined' || typeof document === 'undefined') return;

    const handleStateChange = () => {
      setActiveModalCount(manualLockIds.size + currentDomModalCount);
    };
    stateListeners.add(handleStateChange);

    let rafId: number | null = null;
    const scanDomModals = () => {
      rafId = null;
      const nextCount = countActiveDomModals();
      if (nextCount !== currentDomModalCount) {
        currentDomModalCount = nextCount;
        syncGlobalLockState();
      } else {
        // Ensure lock stays consistent even if another script touched attributes
        const total = manualLockIds.size + currentDomModalCount;
        applyScrollLock(total > 0);
      }
    };

    const scheduleScan = () => {
      if (rafId !== null) return;
      rafId = window.requestAnimationFrame(scanDomModals);
    };

    // Initial synchronous scan
    scanDomModals();

    const observer = new MutationObserver(scheduleScan);
    if (document.body) {
      observer.observe(document.body, {
        childList: true,
        subtree: true,
        attributes: true,
        attributeFilter: ['role', 'aria-modal', 'aria-hidden', 'hidden', 'data-glass', 'data-modal-lock', 'style', 'class'],
      });
    }

    // Touch & wheel scroll-bleed prevention while locked:
    // Blocks background scroll gestures while permitting smooth scrolling inside
    // genuinely scrollable regions of the active modal/dialog.
    let touchStartY = 0;

    const handleTouchStart = (event: TouchEvent) => {
      if (!isScrollLocked || event.touches.length === 0) return;
      touchStartY = event.touches[0].clientY;
    };

    const handleTouchMove = (event: TouchEvent) => {
      if (!isScrollLocked) return;
      if (event.touches.length > 1) return; // Allow pinch zoom

      const target = event.target;
      if (target instanceof HTMLInputElement && target.type === 'range') return;

      const modalRoot = findActiveModalRootForNode(target);
      if (!modalRoot) {
        if (event.cancelable) event.preventDefault();
        return;
      }

      const scrollable = findScrollableWithinModal(target, modalRoot);
      if (!scrollable) {
        if (event.cancelable) event.preventDefault();
        return;
      }

      const currentY = event.touches[0]?.clientY ?? touchStartY;
      const deltaY = currentY - touchStartY;
      const atTop = scrollable.scrollTop <= 0;
      const atBottom =
        scrollable.scrollTop + scrollable.clientHeight >= scrollable.scrollHeight - 1;

      if ((deltaY > 0 && atTop) || (deltaY < 0 && atBottom)) {
        if (scrollable.scrollHeight > scrollable.clientHeight + 1 && event.cancelable) {
          event.preventDefault();
        }
      }
    };

    const handleWheel = (event: WheelEvent) => {
      if (!isScrollLocked) return;
      const modalRoot = findActiveModalRootForNode(event.target);
      if (!modalRoot) {
        if (event.cancelable) event.preventDefault();
        return;
      }

      const scrollable = findScrollableWithinModal(event.target, modalRoot);
      if (!scrollable) {
        if (event.cancelable) event.preventDefault();
        return;
      }

      const atTop = scrollable.scrollTop <= 0;
      const atBottom =
        scrollable.scrollTop + scrollable.clientHeight >= scrollable.scrollHeight - 1;

      if ((event.deltaY < 0 && atTop) || (event.deltaY > 0 && atBottom)) {
        if (event.cancelable) event.preventDefault();
      }
    };

    document.addEventListener('touchstart', handleTouchStart, { passive: true, capture: true });
    document.addEventListener('touchmove', handleTouchMove, { passive: false, capture: true });
    document.addEventListener('wheel', handleWheel, { passive: false, capture: true });

    return () => {
      if (rafId !== null) window.cancelAnimationFrame(rafId);
      observer.disconnect();
      stateListeners.delete(handleStateChange);
      document.removeEventListener('touchstart', handleTouchStart, true);
      document.removeEventListener('touchmove', handleTouchMove, true);
      document.removeEventListener('wheel', handleWheel, true);
      currentDomModalCount = 0;
      if (manualLockIds.size === 0) {
        applyScrollLock(false);
      }
    };
  }, []);

  return (
    <ModalScrollLockContext.Provider
      value={{
        isModalOpen: activeModalCount > 0,
        activeModalCount,
        acquireLock: acquireModalScrollLock,
        releaseLock: releaseModalScrollLock,
      }}
    >
      {children}
    </ModalScrollLockContext.Provider>
  );
}

export default GlobalModalScrollLockProvider;
