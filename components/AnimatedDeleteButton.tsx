'use client';

import React, { useEffect, useRef, useState } from 'react';
import { motion } from 'motion/react';

type DeletePhase = 'idle' | 'deconstructing' | 'collapsing';

export interface AnimatedDeleteButtonProps {
  onConfirm: () => void | Promise<void>;
  label?: string;
  disabled?: boolean;
  className?: string;
}

const SHRED_PARTICLES = [
  { id: 0, startX: 16, endX: -12, delay: 0.06, w: 3.5, h: 3.5, rot: -85 },
  { id: 1, startX: 28, endX: -8, delay: 0.14, w: 4, h: 3, rot: 110 },
  { id: 2, startX: 40, endX: -14, delay: 0.22, w: 3, h: 4, rot: -135 },
  { id: 3, startX: 50, endX: -10, delay: 0.3, w: 3.5, h: 3.5, rot: 145 },
];

export default function AnimatedDeleteButton({
  onConfirm,
  label = 'Delete',
  disabled = false,
  className = '',
}: AnimatedDeleteButtonProps) {
  const [phase, setPhase] = useState<DeletePhase>('idle');
  const [isHovered, setIsHovered] = useState(false);
  const timersRef = useRef<number[]>([]);

  useEffect(() => {
    return () => {
      timersRef.current.forEach((id) => window.clearTimeout(id));
      timersRef.current = [];
    };
  }, []);

  const handleClick = () => {
    if (disabled || phase !== 'idle') return;

    timersRef.current.forEach((id) => window.clearTimeout(id));
    timersRef.current = [];

    // Trigger visual deconstruction with a deliberate, controlled cadence
    setPhase('deconstructing');

    const t1 = window.setTimeout(() => {
      setPhase('collapsing');
    }, 780);

    const t2 = window.setTimeout(() => {
      void onConfirm();
    }, 1180);

    timersRef.current = [t1, t2];
  };

  const isDeconstructing = phase === 'deconstructing';
  const isCollapsing = phase === 'collapsing';
  const isActive = isHovered || isDeconstructing || isCollapsing;
  const chars = Array.from(label);

  return (
    <motion.button
      type="button"
      data-delete-btn="true"
      data-delete-active={isActive ? 'true' : 'false'}
      disabled={disabled || phase !== 'idle'}
      onClick={handleClick}
      onHoverStart={() => setIsHovered(true)}
      onHoverEnd={() => setIsHovered(false)}
      animate={
        isCollapsing
          ? { scale: 0.78, opacity: 0, y: 3 }
          : isDeconstructing
            ? { scale: [1, 0.97, 1.02, 1], opacity: 1, y: 0 }
            : { scale: 1, opacity: 1, y: 0 }
      }
      transition={
        isCollapsing
          ? { duration: 0.38, ease: [0.32, 0, 0.67, 0] }
          : { duration: 0.56, ease: [0.22, 1, 0.36, 1] }
      }
      whileTap={!disabled && phase === 'idle' ? { scale: 0.96 } : undefined}
      className={`relative inline-flex items-center justify-center min-h-[42px] p-0 rounded-full text-white font-bold text-xs sm:text-[13px] tracking-[0.01em] select-none overflow-hidden isolate cursor-pointer disabled:cursor-not-allowed ${className}`}
    >
      {/* Strictly Clipped Inner Animation Stage (prevents GPU-transformed icon/text/particles from painting outside bounds) */}
      <span
        data-delete-stage="true"
        style={{
          clipPath: 'inset(0 round 9999px)',
          WebkitClipPath: 'inset(0 round 9999px)',
          contain: 'paint',
        }}
        className="relative inline-flex items-center justify-center gap-2.5 w-full min-h-[42px] px-5 py-2.5 rounded-full overflow-hidden isolate"
      >
        {/* Subtle top specular highlight */}
        <span
          aria-hidden="true"
          className="pointer-events-none absolute inset-x-3 top-[1px] h-[42%] rounded-full bg-gradient-to-b from-white/25 to-transparent"
        />

        {/* Articulated Trash Bin Icon (pure HTML/CSS spans — zero custom SVGs) */}
        <span
          aria-hidden="true"
          className="relative z-10 w-[18px] h-[20px] shrink-0 flex items-center justify-center"
        >
          {/* Lid + Handle */}
          <motion.span
            animate={
              isDeconstructing
                ? { rotate: -64, y: -4.5, x: -2.5 }
                : isCollapsing
                  ? { rotate: 0, y: 0, x: 0 }
                  : isHovered
                    ? { rotate: -28, y: -2.5, x: -1 }
                    : { rotate: 0, y: 0, x: 0 }
            }
            transition={{ duration: isDeconstructing ? 0.36 : 0.34, ease: [0.22, 1, 0.36, 1] }}
            className="absolute top-[3px] left-[1px] w-[16px] h-[2.2px] rounded-full bg-white origin-left block"
          >
            <span className="absolute -top-[2.6px] left-1/2 -translate-x-1/2 w-[6px] h-[2.4px] rounded-t-[2px] border-t-[1.7px] border-x-[1.7px] border-white block" />
          </motion.span>

          {/* Bin Body */}
          <motion.span
            animate={
              isDeconstructing
                ? { rotate: [0, -6, 5, -3, 0], scale: [1, 1.07, 1.04, 1.02] }
                : isCollapsing
                  ? { scale: [1.02, 0.88], rotate: 0 }
                  : isHovered
                    ? { rotate: 5, scale: 1.02 }
                    : { rotate: 0, scale: 1 }
            }
            transition={{ duration: isDeconstructing ? 0.62 : 0.36, ease: 'easeInOut' }}
            className="absolute bottom-[1.5px] left-[2.5px] w-[13px] h-[13.5px] rounded-b-[3.5px] rounded-t-[1px] border-[1.75px] border-white block"
          >
            <span className="absolute left-[2.2px] top-[2px] bottom-[2px] w-[1.4px] rounded-full bg-white/85 block" />
            <span className="absolute right-[2.2px] top-[2px] bottom-[2px] w-[1.4px] rounded-full bg-white/85 block" />
          </motion.span>
        </span>

        {/* Physically Deconstructing "Delete" Characters */}
        <span className="relative z-10 inline-flex items-center whitespace-pre leading-none">
          {chars.map((char, idx) => {
            const total = Math.max(1, chars.length);
            const pullX = -(24 + idx * 6.5);
            const arcY = 10 + (idx % 2) * 3;
            const spin = (idx % 2 === 0 ? -1 : 1) * (40 + idx * 16);

            return (
              <motion.span
                key={`${char}-${idx}`}
                animate={
                  isDeconstructing || isCollapsing
                    ? {
                        x: pullX,
                        y: [-2, arcY],
                        rotate: spin,
                        scale: 0.2,
                        opacity: 0,
                      }
                    : {
                        x: 0,
                        y: 0,
                        rotate: 0,
                        scale: 1,
                        opacity: 1,
                      }
                }
                transition={
                  isDeconstructing || isCollapsing
                    ? {
                        duration: 0.54,
                        delay: (idx / total) * 0.22,
                        ease: [0.32, 0, 0.2, 1],
                      }
                    : { duration: 0.24 }
                }
                className="inline-block"
              >
                {char}
              </motion.span>
            );
          })}
        </span>

        {/* Falling Shredded Particles Drawn Into Trash Can */}
        {isDeconstructing &&
          SHRED_PARTICLES.map((p) => (
            <motion.span
              key={p.id}
              aria-hidden="true"
              initial={{ x: p.startX, y: -4, scale: 0.9, opacity: 0.95, rotate: 0 }}
              animate={{ x: p.endX, y: 12, scale: 0.2, opacity: 0, rotate: p.rot }}
              transition={{ duration: 0.56, delay: p.delay, ease: [0.32, 0, 0.2, 1] }}
              style={{ width: p.w, height: p.h }}
              className="pointer-events-none absolute left-[24px] top-1/2 rounded-[1px] bg-white/95"
            />
          ))}
      </span>
    </motion.button>
  );
}
