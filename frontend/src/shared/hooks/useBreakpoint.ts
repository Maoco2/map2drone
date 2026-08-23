import { useEffect, useState } from 'react';
import { classifyViewportWidth, isEscapeKey, type Breakpoint } from '@/shared/utils/responsive';

/** Reactive viewport breakpoint (resize listener with proper cleanup). */
export function useBreakpoint(): Breakpoint {
  const [bp, setBp] = useState<Breakpoint>(() =>
    typeof window !== 'undefined' ? classifyViewportWidth(window.innerWidth) : 'desktop',
  );

  useEffect(() => {
    const onResize = () => setBp(classifyViewportWidth(window.innerWidth));
    window.addEventListener('resize', onResize);
    return () => window.removeEventListener('resize', onResize);
  }, []);

  return bp;
}

/** Non-hook snapshot for effects/event handlers (never reactive). */
export function currentBreakpoint(): Breakpoint {
  return typeof window !== 'undefined' ? classifyViewportWidth(window.innerWidth) : 'desktop';
}

/**
 * Fase 17E §10 — run `handler` while `active`, on Escape. Modales, drawers y
 * edición inline cierran con Escape; el listener siempre se limpia.
 */
export function useEscapeKey(active: boolean, handler: () => void): void {
  useEffect(() => {
    if (!active) return;
    const onKeyDown = (e: KeyboardEvent) => {
      if (isEscapeKey(e)) handler();
    };
    document.addEventListener('keydown', onKeyDown);
    return () => document.removeEventListener('keydown', onKeyDown);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [active]);
}
