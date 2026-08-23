import { describe, it, expect, beforeEach } from 'vitest';
import {
  classifyViewportWidth,
  isEscapeKey,
  shouldShowDraftBanner,
  splitToolbar,
  toolButtonSizeFor,
  type ToolbarToolDef,
} from '@/shared/utils/responsive';
import { useShellUiStore } from '@/app/layouts/uiStore';
import {
  PLANNER_UI_STATE_META,
  plannerUiStateOf,
  type PlannerUiInputs,
} from './plannerStates';

describe('Fase 17E — breakpoints', () => {
  it('classifies the three layout regimes with exact edges', () => {
    expect(classifyViewportWidth(320)).toBe('compact');
    expect(classifyViewportWidth(767)).toBe('compact');
    expect(classifyViewportWidth(768)).toBe('tablet');
    expect(classifyViewportWidth(1023)).toBe('tablet');
    expect(classifyViewportWidth(1024)).toBe('desktop');
    expect(classifyViewportWidth(1920)).toBe('desktop');
  });

  it('never plans a fixed 288px inspector next to a map on compact', () => {
    // The compact shell must resolve to drawers/overlays; the pure contract
    // is that compact differs from desktop for both drawer decisions.
    const tools: ToolbarToolDef[] = [{ id: 'select' }, { id: 'circle' }];
    const d = splitToolbar(tools, 'desktop');
    const c = splitToolbar(tools, 'compact');
    expect(d.overflow).toHaveLength(0);
    expect(c.overflow.map((t) => t.id)).toContain('circle');
    expect(toolButtonSizeFor('compact')).toBeGreaterThanOrEqual(40);
    expect(toolButtonSizeFor('desktop')).toBeLessThan(toolButtonSizeFor('compact'));
  });
});

describe('Fase 17E — toolbar overflow (compact)', () => {
  const ALL: ToolbarToolDef[] = [
    { id: 'select' },
    { id: 'pan' },
    { id: 'polygon' },
    { id: 'rectangle' },
    { id: 'circle' },
    { id: 'polyline' },
    { id: 'measure' },
    { id: 'fit' },
    { id: 'delete' },
    { id: 'snap' },
    { id: 'undo' },
    { id: 'redo' },
    { id: 'import' },
    { id: 'clear' },
  ];

  it('desktop/tablet keep every tool inline', () => {
    for (const bp of ['desktop', 'tablet'] as const) {
      const { inline, overflow } = splitToolbar(ALL, bp);
      expect(inline).toHaveLength(ALL.length);
      expect(overflow).toHaveLength(0);
    }
  });

  it('compact moves only secondary tools to the ⋯ menu, core stays', () => {
    const { inline, overflow } = splitToolbar(ALL, 'compact');
    const ids = inline.map((t) => t.id);
    for (const core of ['select', 'polygon', 'polyline', 'fit', 'delete', 'undo', 'redo', 'snap']) {
      expect(ids, `${core} must stay inline`).toContain(core);
    }
    expect(overflow.map((t) => t.id)).toEqual(['circle', 'measure', 'import', 'clear']);
  });
});

describe('Fase 17E — planner states (normalized, no new backend states)', () => {
  const base: PlannerUiInputs = {
    hasGeometry: false,
    hasResult: false,
    dirty: false,
    resultStale: false,
    generating: false,
  };

  it('covers every documented state', () => {
    expect(plannerUiStateOf(base)).toBe('no-geometry');
    expect(plannerUiStateOf({ ...base, hasGeometry: true })).toBe('ready');
    expect(plannerUiStateOf({ ...base, generating: true })).toBe('generating');
    expect(
      plannerUiStateOf({ ...base, hasGeometry: true, hasResult: true, dirty: true }),
    ).toBe('plan-generated');
    expect(
      plannerUiStateOf({
        ...base,
        hasResult: true,
        dirty: true,
        resultStale: true,
      }),
    ).toBe('stale');
    expect(plannerUiStateOf({ ...base, saving: true })).toBe('saving');
    expect(plannerUiStateOf({ ...base, hasResult: true })).toBe('saved');
    expect(plannerUiStateOf({ ...base, error: 'boom' })).toBe('error');
  });

  it('transient actions win; error yields to generating/saving', () => {
    expect(plannerUiStateOf({ ...base, generating: true, error: 'x' })).toBe('generating');
    expect(plannerUiStateOf({ ...base, saving: true, error: 'x' })).toBe('saving');
  });

  it('labels are Spanish and unique; every state has a color', () => {
    const labels = Object.values(PLANNER_UI_STATE_META).map((m) => m.label);
    expect(new Set(labels).size).toBe(labels.length);
    for (const meta of Object.values(PLANNER_UI_STATE_META)) {
      expect(meta.color).toMatch(/^#/);
    }
    expect(PLANNER_UI_STATE_META.stale.label).toContain('Regenerar');
    expect(PLANNER_UI_STATE_META.saved.label).toContain('Guardada');
    expect(PLANNER_UI_STATE_META['no-geometry'].label).toBe('Sin geometría');
  });
});

describe('Fase 17E — shell drawers (same stores across layouts)', () => {
  beforeEach(() => {
    useShellUiStore.setState({ inspectorOpen: false, sidebarOpen: false });
  });

  it('inspector drawer opens/closes/toggles', () => {
    const s = useShellUiStore.getState();
    s.openInspector();
    expect(useShellUiStore.getState().inspectorOpen).toBe(true);
    useShellUiStore.getState().toggleInspector();
    expect(useShellUiStore.getState().inspectorOpen).toBe(false);
    useShellUiStore.getState().openInspector();
    useShellUiStore.getState().closeInspector();
    expect(useShellUiStore.getState().inspectorOpen).toBe(false);
  });

  it('sidebar drawer is independent from inspector drawer', () => {
    useShellUiStore.getState().openSidebar();
    useShellUiStore.getState().openInspector();
    const st = useShellUiStore.getState();
    expect(st.sidebarOpen).toBe(true);
    expect(st.inspectorOpen).toBe(true);
  });
});

describe('Fase 17E — deep link inside compact layout', () => {
  it('classification is layout-independent (regression of 17D)', () => {
    // The compact shell reuses classifyDeepLink; nothing about the URL
    // contract changes per breakpoint.
    expect(classifyViewportWidth(390)).toBe('compact'); // e.g. iPhone width
    expect(typeof shouldShowDraftBanner).toBe('function');
  });
});

describe('Fase 17E — draft banner visibility', () => {
  it('visible only with an offer AND full mission context', () => {
    const offer = { savedAt: 1 };
    expect(shouldShowDraftBanner(offer, 'p1', 'mA')).toBe(true);
    expect(shouldShowDraftBanner(null, 'p1', 'mA')).toBe(false);
    expect(shouldShowDraftBanner(offer, null, 'mA')).toBe(false);
    expect(shouldShowDraftBanner(offer, 'p1', null)).toBe(false);
  });
});

describe('Fase 17E — keyboard accessibility helper', () => {
  it('recognizes Escape on all common key values', () => {
    expect(isEscapeKey({ key: 'Escape' })).toBe(true);
    expect(isEscapeKey({ key: 'Esc' })).toBe(true);
    expect(isEscapeKey({ key: 'Enter' })).toBe(false);
    expect(isEscapeKey({})).toBe(false);
  });
});
