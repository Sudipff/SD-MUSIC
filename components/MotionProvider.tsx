'use client';

import React from 'react';
import { MotionConfig } from 'motion/react';
import { EASE_120HZ } from '@/lib/motion';

export default function MotionProvider({ children }: { children: React.ReactNode }) {
  return (
    <MotionConfig
      reducedMotion="user"
      transition={{
        duration: 0.2,
        ease: EASE_120HZ,
      }}
    >
      {children}
    </MotionConfig>
  );
}
