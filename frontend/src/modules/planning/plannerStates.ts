import { missionStatusOf } from './generateRequest';

/**
 * Fase 17E §9 — normalized planner visual states.
 * No new backend states: this is a presentation-layer union derived from the
 * existing store flags (single source of truth stays missionStatusOf).
 */

export type PlannerUiState =
  | 'no-geometry'
  | 'ready'
  | 'generating'
  | 'plan-generated'
  | 'stale'
  | 'saving'
  | 'saved'
  | 'error';

export const PLANNER_UI_STATE_META: Record<
  PlannerUiState,
  { label: string; color: string }
> = {
  'no-geometry': { label: 'Sin geometría', color: '#9e9e9e' },
  ready: { label: 'Listo para generar', color: '#4f8cff' },
  generating: { label: 'Generando…', color: '#4f8cff' },
  saving: { label: 'Guardando…', color: '#00c853' },
  error: { label: 'Error', color: '#ff5252' },
  stale: { label: 'Plan desactualizado · Regenerar', color: '#ff9100' },
  'plan-generated': { label: 'Generado · cambios sin guardar', color: '#ffb74d' },
  saved: { label: 'Guardada ✓', color: '#00c853' },
};

export interface PlannerUiInputs {
  hasGeometry: boolean;
  hasResult: boolean;
  dirty: boolean;
  resultStale: boolean;
  generating: boolean;
  saving?: boolean;
  error?: string | null;
}

/**
 * Priority: transient actions (generating/saving) win over result states;
 * an error is surfaced only when no action is running. Result states reuse
 * the certified lifecycle matrix from 17C.
 */
export function plannerUiStateOf(s: PlannerUiInputs): PlannerUiState {
  if (s.generating) return 'generating';
  if (s.saving) return 'saving';
  if (s.error) return 'error';
  if (!s.hasResult) return s.hasGeometry ? 'ready' : 'no-geometry';
  const status = missionStatusOf({ hasResult: true, dirty: s.dirty, resultStale: s.resultStale });
  if (status === 'stale-result') return 'stale';
  if (status === 'saved') return 'saved';
  return 'plan-generated';
}
