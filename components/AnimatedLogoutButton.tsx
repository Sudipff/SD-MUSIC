'use client';

import React, { useEffect, useRef, useState } from 'react';
import { createPortal } from 'react-dom';
import { motion } from 'motion/react';

export type LogoutButtonVariant = 'trigger' | 'confirm';

type TriggerPhase = 'idle' | 'entering' | 'inside' | 'returning';
type ConfirmPhase = 'idle' | 'exiting' | 'falling' | 'done';

interface PortalFlight {
  left: number;
  top: number;
  width: number;
  height: number;
  startX: number;
  runOutX: number;
  fallEndX: number;
  fallDistance: number;
}

export interface AnimatedLogoutButtonProps {
  onClick: () => void | Promise<void>;
  label?: string;
  size?: 'sm' | 'md';
  disabled?: boolean;
  className?: string;
  title?: string;
  variant?: LogoutButtonVariant;
  isConfirmOpen?: boolean;
  onAnimationStateChange?: (animating: boolean) => void;
}

function ArticulatedFigure({
  frontArmRotate,
  backArmRotate,
  frontLegRotate,
  frontCalfRotate,
  backLegRotate,
  backCalfRotate,
  limbTransition,
}: {
  frontArmRotate: number | number[];
  backArmRotate: number | number[];
  frontLegRotate: number | number[];
  frontCalfRotate: number | number[];
  backLegRotate: number | number[];
  backCalfRotate: number | number[];
  limbTransition: Record<string, unknown>;
}) {
  return (
    <>
      {/* Head */}
      <span className="logout-figure-front absolute left-[6.5px] top-[0.5px] w-[3.8px] h-[3.8px] rounded-full block" />

      {/* Back Arm */}
      <motion.span
        animate={{ rotate: backArmRotate }}
        transition={limbTransition}
        className="logout-figure-back absolute left-[5.8px] top-[5.2px] w-[2px] h-[4.6px] rounded-full origin-top block"
      >
        <span className="logout-figure-back absolute left-0 top-[3.4px] w-[1.8px] h-[3.4px] rounded-full origin-top -rotate-[34deg] block" />
      </motion.span>

      {/* Back Leg */}
      <motion.span
        animate={{ rotate: backLegRotate }}
        transition={limbTransition}
        className="logout-figure-back absolute left-[5.4px] top-[10.2px] w-[2.3px] h-[5px] rounded-full origin-top block"
      >
        <motion.span
          animate={{ rotate: backCalfRotate }}
          transition={limbTransition}
          className="logout-figure-back absolute left-0 top-[3.7px] w-[2px] h-[4.5px] rounded-full origin-top block"
        />
      </motion.span>

      {/* Torso */}
      <span className="logout-figure-front absolute left-[5.8px] top-[4.6px] w-[3px] h-[6.8px] rounded-full rotate-[14deg] block" />

      {/* Front Leg */}
      <motion.span
        animate={{ rotate: frontLegRotate }}
        transition={limbTransition}
        className="logout-figure-front absolute left-[6.3px] top-[10.2px] w-[2.3px] h-[5.1px] rounded-full origin-top block"
      >
        <motion.span
          animate={{ rotate: frontCalfRotate }}
          transition={limbTransition}
          className="logout-figure-front absolute left-0 top-[3.7px] w-[2px] h-[4.6px] rounded-full origin-top block"
        />
      </motion.span>

      {/* Front Arm */}
      <motion.span
        animate={{ rotate: frontArmRotate }}
        transition={limbTransition}
        className="logout-figure-front absolute left-[7.1px] top-[5.2px] w-[2px] h-[4.7px] rounded-full origin-top block"
      >
        <span className="logout-figure-front absolute left-0 top-[3.4px] w-[1.8px] h-[3.6px] rounded-full origin-top -rotate-[26deg] block" />
      </motion.span>
    </>
  );
}

export default function AnimatedLogoutButton({
  onClick,
  label = 'Log Out',
  size = 'md',
  disabled = false,
  className = '',
  title,
  variant = 'trigger',
  isConfirmOpen,
  onAnimationStateChange,
}: AnimatedLogoutButtonProps) {
  const [triggerPhase, setTriggerPhase] = useState<TriggerPhase>('idle');
  const [confirmPhase, setConfirmPhase] = useState<ConfirmPhase>('idle');
  const [portalFlight, setPortalFlight] = useState<PortalFlight | null>(null);
  const [isHovered, setIsHovered] = useState(false);

  const sceneRef = useRef<HTMLSpanElement | null>(null);
  const timersRef = useRef<number[]>([]);
  const prevConfirmOpenRef = useRef<boolean>(Boolean(isConfirmOpen));
  const confirmCompletedRef = useRef<boolean>(false);

  useEffect(() => {
    return () => {
      timersRef.current.forEach((id) => window.clearTimeout(id));
      timersRef.current = [];
    };
  }, []);

  const clearTimers = () => {
    timersRef.current.forEach((id) => window.clearTimeout(id));
    timersRef.current = [];
  };

  // When the user cancels the confirmation popup (isConfirmOpen: true -> false),
  // animate the character returning back outside from behind the door.
  useEffect(() => {
    const wasOpen = prevConfirmOpenRef.current;
    const nowOpen = Boolean(isConfirmOpen);
    prevConfirmOpenRef.current = nowOpen;

    if (
      variant === 'trigger' &&
      wasOpen &&
      !nowOpen &&
      (triggerPhase === 'inside' || triggerPhase === 'entering')
    ) {
      clearTimers();
      setTriggerPhase('returning');
      const tReturn = window.setTimeout(() => {
        setTriggerPhase('idle');
      }, 420);
      timersRef.current = [tReturn];
    }
  }, [isConfirmOpen, variant, triggerPhase]);

  const finishConfirmFlight = () => {
    if (confirmCompletedRef.current) return;
    confirmCompletedRef.current = true;
    clearTimers();
    setPortalFlight(null);
    setConfirmPhase('done');
    onAnimationStateChange?.(false);
    void onClick();
  };

  const handleClick = () => {
    if (disabled) return;
    if (variant === 'trigger' && triggerPhase !== 'idle') return;
    if (variant === 'confirm' && confirmPhase !== 'idle') return;

    clearTimers();
    onAnimationStateChange?.(true);

    if (variant === 'trigger') {
      // STAGE 1 ('Log Out'): Character runs into the door and stays inside while confirmation popup is open
      setTriggerPhase('entering');

      const t1 = window.setTimeout(() => {
        setTriggerPhase('inside');
      }, 340);

      const t2 = window.setTimeout(() => {
        onAnimationStateChange?.(false);
        void onClick();
      }, 390);

      if (typeof isConfirmOpen === 'undefined') {
        const tFallback = window.setTimeout(() => {
          setTriggerPhase('idle');
        }, 1200);
        timersRef.current = [t1, t2, tFallback];
      } else {
        timersRef.current = [t1, t2];
      }
      return;
    }

    // STAGE 2 ('Confirm'): Character runs out from the door and visually falls all the way down off the screen.
    // The confirmation popup closes & transitions to the login screen only after the fall is 100% finished.
    confirmCompletedRef.current = false;
    const rect = sceneRef.current?.getBoundingClientRect();
    if (rect && typeof window !== 'undefined') {
      const startX = 8;
      const maxSafeRight = Math.max(18, window.innerWidth - rect.left - 34);
      const runOutX = Math.min(28, maxSafeRight);
      const fallEndX = Math.min(runOutX + 16, Math.max(runOutX + 6, window.innerWidth - rect.left - 24));
      const fallDistance = Math.max(480, window.innerHeight - rect.top + 140);

      setPortalFlight({
        left: rect.left,
        top: rect.top,
        width: rect.width,
        height: rect.height,
        startX,
        runOutX,
        fallEndX,
        fallDistance,
      });
    }

    setConfirmPhase('exiting');

    // Phase 2A (0–340ms): Character bursts out from the open doorway
    // Phase 2B (340–1200ms): Door closes behind character while character tumbles all the way off the bottom of the screen
    const t1 = window.setTimeout(() => {
      setConfirmPhase('falling');
    }, 340);

    // Trigger completion strictly after the full 1180ms exit + fall trajectory has completely finished
    const t2 = window.setTimeout(() => {
      finishConfirmFlight();
    }, 1220);

    timersRef.current = [t1, t2];
  };

  const isEntering = variant === 'trigger' && triggerPhase === 'entering';
  const isInside = variant === 'trigger' && triggerPhase === 'inside';
  const isReturning = variant === 'trigger' && triggerPhase === 'returning';
  const isExiting = variant === 'confirm' && confirmPhase === 'exiting';
  const isFalling = variant === 'confirm' && confirmPhase === 'falling';
  const isConfirmDone = variant === 'confirm' && confirmPhase === 'done';
  const isAnimating = isEntering || isInside || isReturning || isExiting || isFalling || isConfirmDone;

  const sizeClasses =
    size === 'sm'
      ? 'h-[38px] px-3.5 gap-2.5 text-[13px] rounded-lg'
      : 'h-[44px] px-5 gap-3.5 text-sm rounded-[9px]';

  // Door swing angle (degrees around right hinge)
  const doorRotateY = isEntering
    ? 68
    : isInside
      ? 0
      : isReturning
        ? 64
        : isExiting
          ? 74
          : isFalling || isConfirmDone
            ? 0
            : variant === 'confirm'
              ? isHovered
                ? 52
                : 42
              : isHovered
                ? 36
                : 22;

  // In-button figure motion (hidden once confirm flight hands off to viewport portal)
  const inButtonFigureAnimate = isEntering
    ? {
        x: [0, 5.5, 12, 17.5],
        y: [0, -1.8, 0.3, -0.4],
        rotate: [0, 8, 12, 14],
        scale: [1, 1, 0.96, 0.88],
        scaleX: 1,
        opacity: [1, 1, 0.96, 0],
      }
    : isInside
      ? {
          x: 18,
          y: 0,
          rotate: 14,
          scale: 0.85,
          scaleX: 1,
          opacity: 0,
        }
      : isReturning
        ? {
            x: [17.5, 11.5, 5, 0],
            y: [-0.4, -1.6, 0.3, 0],
            rotate: [-10, -8, -4, 0],
            scale: [0.9, 0.96, 1, 1],
            scaleX: [-1, -1, -1, 1],
            opacity: [0, 0.92, 1, 1],
          }
        : variant === 'confirm'
          ? isHovered
            ? {
                x: 10,
                y: -0.7,
                rotate: 7,
                scale: 1,
                scaleX: 1,
                opacity: 1,
              }
            : {
                x: 8,
                y: 0,
                rotate: 4,
                scale: 1,
                scaleX: 1,
                opacity: 1,
              }
          : isHovered
            ? {
                x: 2.5,
                y: -0.6,
                rotate: 5,
                scale: 1,
                scaleX: 1,
                opacity: 1,
              }
            : {
                x: 0,
                y: 0,
                rotate: 0,
                scale: 1,
                scaleX: 1,
                opacity: 1,
              };

  const inButtonFigureTransition = isEntering
    ? { duration: 0.34, ease: 'easeInOut' as const }
    : isReturning
      ? {
          duration: 0.4,
          ease: 'easeOut' as const,
          scaleX: { duration: 0.4, times: [0, 0.55, 0.88, 1] },
        }
      : { duration: 0.2, ease: [0.22, 1, 0.36, 1] as const };

  // Articulated limb kinematics for running, returning, and mid-air tumbling
  const isRunning = isEntering || isReturning || isExiting;
  const frontArmRotate = isRunning
    ? [-68, 38, -68, 30]
    : isFalling
      ? [-138, -110, -148, -124]
      : isHovered
        ? [-58, -36, -58]
        : -50;

  const backArmRotate = isRunning
    ? [56, -46, 56, -38]
    : isFalling
      ? [-118, -146, -108, -138]
      : isHovered
        ? [48, 26, 48]
        : 42;

  const frontLegRotate = isRunning
    ? [-56, 42, -56, 34]
    : isFalling
      ? [-42, 26, -36, 20]
      : isHovered
        ? [-44, -22, -44]
        : -36;

  const frontCalfRotate = isRunning
    ? [20, 62, 20, 56]
    : isFalling
      ? [64, 24, 72, 32]
      : isHovered
        ? [24, 38, 24]
        : 28;

  const backLegRotate = isRunning
    ? [48, -50, 48, -42]
    : isFalling
      ? [36, -32, 42, -26]
      : isHovered
        ? [40, 18, 40]
        : 34;

  const backCalfRotate = isRunning
    ? [50, 16, 50, 24]
    : isFalling
      ? [32, 68, 26, 62]
      : isHovered
        ? [42, 26, 42]
        : 36;

  const limbTransition = isRunning
    ? { duration: isReturning ? 0.38 : 0.32, ease: 'linear' as const }
    : isFalling
      ? { duration: 0.64, ease: 'easeInOut' as const }
      : isHovered && !isAnimating
        ? { duration: 0.7, repeat: Infinity, ease: 'easeInOut' as const }
        : { duration: 0.2, ease: 'easeOut' as const };

  return (
    <>
      <motion.button
        type="button"
        data-logout-btn="true"
        aria-label={label}
        title={title ?? label}
        disabled={disabled}
        onClick={handleClick}
        onHoverStart={() => setIsHovered(true)}
        onHoverEnd={() => setIsHovered(false)}
        whileTap={!disabled && !isAnimating ? { scale: 0.97 } : undefined}
        className={`group relative inline-flex items-center justify-center font-semibold tracking-[0.01em] border backdrop-blur-2xl shadow-sm select-none overflow-hidden cursor-pointer transition-[background,border-color,box-shadow,color] duration-200 disabled:opacity-55 disabled:cursor-not-allowed ${sizeClasses} ${className}`}
      >
        <motion.span
          animate={{
            x: isAnimating ? 2 : 0,
            opacity: isFalling || isConfirmDone ? 0.75 : 1,
          }}
          transition={{ duration: 0.24, ease: [0.22, 1, 0.36, 1] }}
          className="whitespace-nowrap leading-none"
        >
          {label}
        </motion.span>

        {/* Running Figure & 3-Layer Depth-Stacked Doorway Scene */}
        <span
          ref={sceneRef}
          aria-hidden="true"
          className={`relative shrink-0 overflow-hidden ${
            size === 'sm' ? 'w-[30px] h-[22px] scale-95' : 'w-[32px] h-[24px]'
          }`}
        >
          {/* LAYER 1 (z-0): Interior Doorway Recess */}
          <span className="logout-door-recess absolute right-0 top-[1px] z-0 w-[13px] h-[21px] rounded-[2px] block" />

          {/* LAYER 2 (z-10): In-button Articulated Figure (stays hidden once confirm flight starts/completes) */}
          {!portalFlight && !isConfirmDone && (
            <motion.span
              animate={inButtonFigureAnimate}
              transition={inButtonFigureTransition}
              className="absolute left-[1px] top-[2px] z-10 w-[15px] h-[19px] block pointer-events-none"
            >
              <ArticulatedFigure
                frontArmRotate={frontArmRotate}
                backArmRotate={backArmRotate}
                frontLegRotate={frontLegRotate}
                frontCalfRotate={frontCalfRotate}
                backLegRotate={backLegRotate}
                backCalfRotate={backCalfRotate}
                limbTransition={limbTransition}
              />
            </motion.span>
          )}

          {/* LAYER 3 (z-20): 3D Swinging Door Leaf */}
          <span className="pointer-events-none absolute right-0 top-[1px] z-20 w-[13px] h-[21px] [perspective:110px]">
            <motion.span
              animate={{ rotateY: doorRotateY }}
              transition={{
                duration: isInside || isFalling || isConfirmDone ? 0.22 : 0.24,
                ease: [0.22, 1, 0.36, 1],
              }}
              className="logout-door-leaf absolute inset-0 rounded-[2px] origin-right block shadow-[inset_1px_0_0_rgba(255,255,255,0.25)]"
            >
              {/* Doorknob */}
              <span className="logout-door-knob absolute left-[2.5px] top-1/2 -translate-y-1/2 w-[2.5px] h-[2.5px] rounded-full block" />
            </motion.span>
          </span>
        </span>
      </motion.button>

      {/* Viewport-Fixed Portal for Stage 2 ('Confirm'): Figure runs out of the door & visibly falls all the way off-screen */}
      {portalFlight &&
        typeof document !== 'undefined' &&
        createPortal(
          <span
            aria-hidden="true"
            data-logout-portal="true"
            style={{
              position: 'fixed',
              left: portalFlight.left,
              top: portalFlight.top,
              width: portalFlight.width,
              height: portalFlight.height,
              zIndex: 100010,
              pointerEvents: 'none',
            }}
          >
            <motion.span
              initial={{
                x: portalFlight.startX,
                y: 0,
                rotate: 4,
                scale: 1,
                opacity: 1,
              }}
              animate={{
                x: [
                  portalFlight.startX,
                  portalFlight.startX + (portalFlight.runOutX - portalFlight.startX) * 0.5,
                  portalFlight.runOutX,
                  portalFlight.runOutX + 7,
                  portalFlight.runOutX + 12,
                  portalFlight.fallEndX,
                ],
                y: [0, -3.5, -4.5, 42, portalFlight.fallDistance * 0.48, portalFlight.fallDistance],
                rotate: [4, 14, 22, 118, 240, 352],
                scale: [1, 1.07, 1.14, 1.22, 1.16, 1.08],
                opacity: [1, 1, 1, 1, 0.96, 0],
              }}
              transition={{
                duration: 1.18,
                times: [0, 0.14, 0.28, 0.48, 0.76, 1],
                ease: 'easeInOut',
              }}
              className="absolute left-[1px] top-[2px] w-[15px] h-[19px] block drop-shadow-[0_4px_8px_rgba(15,23,42,0.35)]"
            >
              <ArticulatedFigure
                frontArmRotate={frontArmRotate}
                backArmRotate={backArmRotate}
                frontLegRotate={frontLegRotate}
                frontCalfRotate={frontCalfRotate}
                backLegRotate={backLegRotate}
                backCalfRotate={backCalfRotate}
                limbTransition={limbTransition}
              />
            </motion.span>
          </span>,
          document.body
        )}
    </>
  );
}
