import type { Transition } from 'motion/react';

/**
 * Unified 120Hz High-Refresh-Rate Motion Tokens for Calculator Max.
 * Every transition animates GPU-composited properties only (transform, opacity)
 * with critically-damped curves tuned for 8.33ms frames and zero micro-stutter.
 */
export const EASE_120HZ = [0.22, 1, 0.36, 1] as const;
export const EASE_EXPO_OUT = [0.16, 1, 0.3, 1] as const;
export const EASE_EXIT_120HZ = [0.4, 0, 1, 1] as const;

export const SCREEN_ENTER_TRANSITION: Transition = {
  duration: 0.19,
  ease: EASE_EXPO_OUT,
};

export const SCREEN_EXIT_TRANSITION: Transition = {
  duration: 0.085,
  ease: EASE_EXIT_120HZ,
};

export const SIGNIN_ENTER_TRANSITION: Transition = {
  duration: 0.21,
  ease: EASE_EXPO_OUT,
};

export const SIGNIN_EXIT_TRANSITION: Transition = {
  duration: 0.13,
  ease: EASE_EXIT_120HZ,
};

export const SPRING_SCREEN: Transition = {
  duration: 0.2,
  ease: EASE_EXPO_OUT,
};

export const SPRING_MODAL: Transition = {
  duration: 0.2,
  ease: EASE_EXPO_OUT,
};

export const SPRING_SHEET: Transition = {
  duration: 0.22,
  ease: EASE_EXPO_OUT,
};

export const SPRING_PILL: Transition = {
  type: 'spring',
  stiffness: 520,
  damping: 38,
  mass: 0.68,
};

export const SPRING_SNAPPY: Transition = {
  type: 'spring',
  stiffness: 560,
  damping: 36,
  mass: 0.58,
};

export const BACKDROP_TRANSITION: Transition = {
  duration: 0.16,
  ease: EASE_120HZ,
};

export const DELETE_MODAL_TRANSITION: Transition = {
  duration: 0.36,
  ease: EASE_120HZ,
};

export const DELETE_BACKDROP_TRANSITION: Transition = {
  duration: 0.32,
  ease: EASE_120HZ,
};

export const FAST_FADE_TRANSITION: Transition = {
  duration: 0.14,
  ease: EASE_EXPO_OUT,
};

export const TAB_PANEL_TRANSITION: Transition = {
  duration: 0.17,
  ease: EASE_EXPO_OUT,
};

export const GPU_STYLE = {
  willChange: 'transform, opacity' as const,
  backfaceVisibility: 'hidden' as const,
  WebkitBackfaceVisibility: 'hidden' as const,
};

