'use client';

import { useEffect } from 'react';

const SCROLL_TRANSITION_DISTANCE_PX = 120;
const BOTTOM_FADE_DISTANCE_PX = 80;

function smoothstep(t: number): number {
  const clamped = Math.min(1, Math.max(0, t));
  return clamped * clamped * (3 - 2 * clamped);
}

/**
 * ScrollGlassController
 * ---------------------
 * Lightweight, zero-rerender scroll driver that maps window scroll position
 * to root CSS custom properties at 60/120Hz via requestAnimationFrame:
 * - `--scroll-progress` (0 -> 1 over 0..120px scroll): intensifies sticky header,
 *   search bar, and bottom nav frost up to their configured peak CSS variables
 *   and reveals the feathered top edge-fade veil as content scrolls underneath.
 * - `--scroll-bottom-progress` (1 -> 0 over final 80px): blends scrolling content
 *   smoothly behind the fixed bottom navigation capsule and clears at page end.
 */
export default function ScrollGlassController() {
  useEffect(() => {
    if (typeof window === 'undefined' || typeof document === 'undefined') return;

    const rootStyle = document.documentElement.style;
    let rafId: number | null = null;
    let lastTop = -1;
    let lastBottom = -1;
    let isNavigating = false;

    const syncScrollVars = () => {
      rafId = null;
      if (document.documentElement.dataset.modalOpen === 'true') return;

      const scrollY = Math.max(
        0,
        window.scrollY || window.pageYOffset || document.documentElement.scrollTop || 0
      );
      const viewportHeight = window.innerHeight || document.documentElement.clientHeight || 0;
      const docHeight = Math.max(
        document.documentElement.scrollHeight || 0,
        document.body ? document.body.scrollHeight : 0
      );

      const topProgress = smoothstep(scrollY / SCROLL_TRANSITION_DISTANCE_PX);
      const remainingBelow = Math.max(0, docHeight - (scrollY + viewportHeight));
      const bottomProgress =
        docHeight > viewportHeight + 8
          ? smoothstep(remainingBelow / BOTTOM_FADE_DISTANCE_PX)
          : 0;

      // Quantize to 0.02 steps to prevent excessive :root style invalidations during fast scroll
      const roundedTop = Math.round(topProgress * 50) / 50;
      const roundedBottom = Math.round(bottomProgress * 50) / 50;

      if (roundedTop !== lastTop) {
        lastTop = roundedTop;
        rootStyle.setProperty('--scroll-progress', String(roundedTop));
      }
      if (roundedBottom !== lastBottom) {
        lastBottom = roundedBottom;
        rootStyle.setProperty('--scroll-bottom-progress', String(roundedBottom));
      }
    };

    const scheduleSync = () => {
      if (isNavigating || rafId !== null) return;
      rafId = window.requestAnimationFrame(syncScrollVars);
    };

    // Initial synchronous paint alignment
    syncScrollVars();

    let navTransitionTimer: number | null = null;

    const handleNavigationStart = (e: Event) => {
      const targetScrollY = (e as CustomEvent<{ scrollY?: number }>)?.detail?.scrollY;
      isNavigating = true;
      if (navTransitionTimer !== null) {
        window.clearTimeout(navTransitionTimer);
      }

      if (typeof targetScrollY === 'number') {
        const clampedScrollY = Math.max(0, targetScrollY);
        const topProgress = smoothstep(clampedScrollY / SCROLL_TRANSITION_DISTANCE_PX);
        const roundedTop = Math.round(topProgress * 50) / 50;
        if (roundedTop !== lastTop) {
          lastTop = roundedTop;
          rootStyle.setProperty('--scroll-progress', String(roundedTop));
        }
      }

      navTransitionTimer = window.setTimeout(() => {
        navTransitionTimer = null;
        isNavigating = false;
        scheduleSync();
      }, 190);
    };

    window.addEventListener('scroll', scheduleSync, { passive: true });
    window.addEventListener('resize', scheduleSync, { passive: true });
    window.addEventListener('orientationchange', scheduleSync, { passive: true });
    window.addEventListener('popstate', scheduleSync);
    window.addEventListener('calcmax:navigation-start', handleNavigationStart);

    // Global On-Screen Keyboard Scroll & Clearance Controller:
    // Automatically scrolls the active input/select/textarea into the visible area
    // above the soft keyboard on focus, typing, and keyboard resize across all views
    // (Store & Thermal Receipt Setup, Add SKU, Custom Bill Item, EMI Calculator, Wishlist Savings Planner, etc.).
    let baselineHeight = Math.max(
      window.innerHeight || 0,
      window.visualViewport?.height ? Math.round(window.visualViewport.height) : 0
    );
    const kbTimers: number[] = [];

    const clearKbTimers = () => {
      while (kbTimers.length > 0) {
        const id = kbTimers.pop();
        if (id !== undefined) window.clearTimeout(id);
      }
    };

    const isEditableField = (el: Element | null): el is HTMLElement => {
      if (!(el instanceof HTMLElement)) return false;
      const tag = el.tagName;
      if (tag === 'TEXTAREA' || tag === 'SELECT') return true;
      if (tag === 'INPUT') {
        const type = ((el as HTMLInputElement).type || 'text').toLowerCase();
        return !['button', 'checkbox', 'radio', 'submit', 'reset', 'file', 'hidden', 'range', 'color'].includes(
          type
        );
      }
      return el.isContentEditable;
    };

    const isPickerField = (el: Element | null): boolean => {
      if (!(el instanceof HTMLElement)) return false;
      if (el.tagName === 'SELECT') return true;
      if (el.tagName === 'INPUT') {
        const type = ((el as HTMLInputElement).type || 'text').toLowerCase();
        return ['date', 'datetime-local', 'time', 'month', 'week'].includes(type);
      }
      return false;
    };

    const emitKeyboardState = (open: boolean) => {
      window.dispatchEvent(new CustomEvent('calcmax:keyboard-state', { detail: { open } }));
    };

    const findScrollableContainer = (target: HTMLElement): HTMLElement | null => {
      const explicitContainer = target.closest(
        '[data-keyboard-scroll-container="true"]'
      ) as HTMLElement | null;
      if (explicitContainer) return explicitContainer;

      let node: HTMLElement | null = target.parentElement;
      while (node && node !== document.body && node !== document.documentElement) {
        const style = window.getComputedStyle(node);
        const overflowY = style.overflowY;
        if (
          (overflowY === 'auto' || overflowY === 'scroll') &&
          node.scrollHeight > node.clientHeight + 4
        ) {
          return node;
        }
        node = node.parentElement;
      }
      return null;
    };

    const syncKeyboardStateAndScroll = (targetEl?: HTMLElement | null, immediate = false) => {
      const vv = window.visualViewport;
      const innerH = window.innerHeight || document.documentElement.clientHeight || 0;
      const vvH = vv ? Math.round(vv.height) : innerH;
      const vvTop = vv ? Math.max(0, Math.round(vv.offsetTop)) : 0;

      const activeEl =
        targetEl && document.contains(targetEl)
          ? targetEl
          : isEditableField(document.activeElement)
          ? document.activeElement
          : null;

      if (!activeEl && vvH > baselineHeight) {
        baselineHeight = vvH;
      } else if (baselineHeight === 0) {
        baselineHeight = Math.max(innerH, vvH);
      }

      const refHeight = Math.max(innerH, baselineHeight);
      const kbInset = Math.max(0, refHeight - (vvH + vvTop));
      const isMobileViewport = window.innerWidth < 1024;
      const isKbOpen =
        isMobileViewport &&
        Boolean(activeEl) &&
        !isPickerField(activeEl) &&
        (kbInset > 80 || refHeight - vvH > 80);

      const isInsideStickyHeader = Boolean(
        activeEl?.closest(
          'header[data-sticky-home-header="true"], [data-sticky-secondary-header], [data-glass="header"]'
        )
      );

      const wasKbOpen = document.documentElement.dataset.keyboardOpen === 'true';
      if (isKbOpen) {
        document.documentElement.dataset.keyboardOpen = 'true';
        if (isInsideStickyHeader) {
          document.documentElement.dataset.keyboardTarget = 'sticky-header';
        } else {
          delete document.documentElement.dataset.keyboardTarget;
        }
        rootStyle.setProperty('--keyboard-inset-height', `${Math.max(kbInset, 280)}px`);
      } else {
        delete document.documentElement.dataset.keyboardOpen;
        delete document.documentElement.dataset.keyboardTarget;
        rootStyle.setProperty('--keyboard-inset-height', '0px');
      }
      if (wasKbOpen !== isKbOpen) {
        emitKeyboardState(isKbOpen);
      }

      if (!activeEl || isInsideStickyHeader) return;
      if (activeEl.hasAttribute('data-pdf-inline-input')) return;

      const isInsidePdfWorkspace = Boolean(
        activeEl.closest('[data-pdf-workspace="true"], [data-image-workspace="true"]')
      );

      const scrollContainer = findScrollableContainer(activeEl);
      if (scrollContainer) {
        const containerRect = scrollContainer.getBoundingClientRect();
        const targetRect = activeEl.getBoundingClientRect();

        // Visible top and bottom of the scroll container clamped to visualViewport
        const visibleTop = Math.max(containerRect.top, vvTop);
        const visibleBottom = Math.min(containerRect.bottom, vvTop + vvH);
        const visibleHeight = visibleBottom - visibleTop;
        if (visibleHeight <= 0) return;

        const topSafeMargin = Math.min(52, Math.max(12, Math.floor(visibleHeight * 0.16)));
        const bottomSafeMargin = Math.min(44, Math.max(16, Math.floor(visibleHeight * 0.14)));

        const safeTopEdge = visibleTop + topSafeMargin;
        const safeBottomEdge = visibleBottom - bottomSafeMargin;

        if (targetRect.bottom > safeBottomEdge || targetRect.top < safeTopEdge) {
          const desiredTop = Math.max(
            safeTopEdge,
            Math.min(
              visibleTop + Math.round((visibleHeight - targetRect.height) * 0.34),
              Math.max(safeTopEdge, safeBottomEdge - targetRect.height)
            )
          );
          const delta = targetRect.top - desiredTop;
          if (Math.abs(delta) > 2) {
            const nextScrollTop = Math.max(0, scrollContainer.scrollTop + delta);
            if (immediate) {
              scrollContainer.scrollTop = nextScrollTop;
            } else {
              scrollContainer.scrollTo({ top: nextScrollTop, behavior: 'smooth' });
            }
          }
        }
        return;
      }

      if (isInsidePdfWorkspace) return;

      // Window/document-level scrolling (skip while a modal scroll lock is active so background stays locked)
      if (document.documentElement.dataset.modalOpen === 'true') return;
      const stickyHeader = document.querySelector(
        '[data-sticky-secondary-header], [data-sticky-home-header]'
      ) as HTMLElement | null;
      const headerBottom = stickyHeader
        ? Math.max(0, stickyHeader.getBoundingClientRect().bottom)
        : vvTop;

      const visibleTop = Math.max(vvTop, headerBottom) + 18;
      // Reserve clearance above the bottom of the visual viewport so the input and its error/helper text stay clearly visible
      const visibleBottom = vvTop + vvH - 28;
      const visibleSpan = visibleBottom - visibleTop;
      const targetRect = activeEl.getBoundingClientRect();

      if (visibleSpan <= 20) return;

      if (targetRect.bottom > visibleBottom || targetRect.top < visibleTop) {
        const desiredTop = Math.max(
          visibleTop,
          Math.min(
            visibleTop + Math.round((visibleSpan - targetRect.height) * 0.3),
            Math.max(visibleTop, visibleBottom - targetRect.height)
          )
        );
        const delta = targetRect.top - desiredTop;
        if (Math.abs(delta) > 2) {
          const currentScrollY =
            window.scrollY || window.pageYOffset || document.documentElement.scrollTop || 0;
          const nextScrollY = Math.max(0, currentScrollY + delta);
          window.scrollTo({
            top: nextScrollY,
            behavior: immediate ? 'auto' : 'smooth',
          });
        }
      }
    };

    const scheduleKeyboardScrollPasses = (target: HTMLElement) => {
      clearKbTimers();
      window.requestAnimationFrame(() => syncKeyboardStateAndScroll(target, false));
      for (const delay of [100, 240, 420, 620]) {
        kbTimers.push(
          window.setTimeout(() => {
            syncKeyboardStateAndScroll(target, false);
          }, delay)
        );
      }
    };

    const handleGlobalFocusIn = (e: FocusEvent) => {
      const target = e.target as Element | null;
      if (!isEditableField(target)) return;
      scheduleKeyboardScrollPasses(target);
    };

    const handleGlobalFocusOut = () => {
      clearKbTimers();
      kbTimers.push(
        window.setTimeout(() => {
          if (!isEditableField(document.activeElement)) {
            const wasKbOpen = document.documentElement.dataset.keyboardOpen === 'true';
            delete document.documentElement.dataset.keyboardOpen;
            delete document.documentElement.dataset.keyboardTarget;
            rootStyle.setProperty('--keyboard-inset-height', '0px');
            if (wasKbOpen) {
              emitKeyboardState(false);
            }
          }
        }, 120)
      );
    };

    const handleGlobalInput = (e: Event) => {
      const target = e.target as Element | null;
      if (!isEditableField(target)) return;
      window.requestAnimationFrame(() => syncKeyboardStateAndScroll(target, true));
    };

    const handleVisualViewportChange = () => {
      scheduleSync();
      if (isEditableField(document.activeElement)) {
        const active = document.activeElement;
        window.requestAnimationFrame(() => syncKeyboardStateAndScroll(active, true));
      } else {
        syncKeyboardStateAndScroll(null, true);
      }
    };

    document.addEventListener('focusin', handleGlobalFocusIn, true);
    document.addEventListener('focusout', handleGlobalFocusOut, true);
    document.addEventListener('input', handleGlobalInput, true);
    window.visualViewport?.addEventListener('resize', handleVisualViewportChange);
    window.visualViewport?.addEventListener('scroll', handleVisualViewportChange);

    let resizeObserver: ResizeObserver | null = null;
    if (typeof ResizeObserver !== 'undefined' && document.body) {
      resizeObserver = new ResizeObserver(scheduleSync);
      resizeObserver.observe(document.body);
    }

    return () => {
      if (rafId !== null) {
        window.cancelAnimationFrame(rafId);
      }
      if (navTransitionTimer !== null) {
        window.clearTimeout(navTransitionTimer);
      }
      clearKbTimers();
      delete document.documentElement.dataset.navTransitioning;
      delete document.documentElement.dataset.keyboardOpen;
      delete document.documentElement.dataset.keyboardTarget;
      window.removeEventListener('scroll', scheduleSync);
      window.removeEventListener('resize', scheduleSync);
      window.removeEventListener('orientationchange', scheduleSync);
      window.removeEventListener('popstate', scheduleSync);
      window.removeEventListener('calcmax:navigation-start', handleNavigationStart);
      document.removeEventListener('focusin', handleGlobalFocusIn, true);
      document.removeEventListener('focusout', handleGlobalFocusOut, true);
      document.removeEventListener('input', handleGlobalInput, true);
      window.visualViewport?.removeEventListener('resize', handleVisualViewportChange);
      window.visualViewport?.removeEventListener('scroll', handleVisualViewportChange);
      resizeObserver?.disconnect();
    };
  }, []);

  return null;
}
