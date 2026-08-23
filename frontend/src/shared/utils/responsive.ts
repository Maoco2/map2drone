/**
 * Fase 17E — pure responsive/layout logic.
 * No DOM access here so breakpoints, toolbar overflow and banner visibility
 * are unit-testable in node.
 */

export type Breakpoint = 'desktop' | 'tablet' | 'compact';

/** Tablet: 768–1023. Compact (phone/small): <768. Desktop: ≥1024. */
export function classifyViewportWidth(widthPx: number): Breakpoint {
  if (widthPx < 768) return 'compact';
  if (widthPx < 1024) return 'tablet';
  return 'desktop';
}

// ---------------------------------------------------------------------------
// Map toolbar layout
// ---------------------------------------------------------------------------

export interface ToolbarToolDef {
  id: string;
}

/** Tools hidden behind the ⋯ overflow menu on compact screens. */
export const COMPACT_OVERFLOW_TOOLS = ['circle', 'measure', 'import', 'clear'] as const;

export function toolbarOverflowFor(bp: Breakpoint): ReadonlySet<string> {
  return bp === 'compact' ? new Set<string>(COMPACT_OVERFLOW_TOOLS) : new Set<string>();
}

export function splitToolbar<T extends ToolbarToolDef>(
  tools: T[],
  bp: Breakpoint,
): { inline: T[]; overflow: T[] } {
  const hidden = toolbarOverflowFor(bp);
  return {
    inline: tools.filter((t) => !hidden.has(t.id)),
    overflow: tools.filter((t) => hidden.has(t.id)),
  };
}

/** Minimum hit target for pointer/touch controls per breakpoint. */
export function toolButtonSizeFor(bp: Breakpoint): number {
  return bp === 'compact' ? 40 : 32;
}

// ---------------------------------------------------------------------------
// Keyboard accessibility helper
// ---------------------------------------------------------------------------

export function isEscapeKey(e: { key?: string }): boolean {
  return e?.key === 'Escape' || e?.key === 'Esc';
}

// ---------------------------------------------------------------------------
// Draft recovery banner visibility (17D §6 revisited in 17E §7)
// ---------------------------------------------------------------------------

export function shouldShowDraftBanner(
  offer: unknown,
  projectId: string | null | undefined,
  missionId: string | null | undefined,
): boolean {
  return !!offer && !!projectId && !!missionId;
}
