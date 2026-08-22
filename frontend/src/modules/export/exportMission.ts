import type { Mission } from '@/shared/types/project';

/**
 * Fase 15D — pure helpers for mission-context export.
 *
 * The exported file must represent exactly the saved mission: the UMM comes
 * from the persisted `grid_result_json`; nothing is recomputed here.
 */

/** Sanitizes a name fragment for safe use inside a download filename. */
export function sanitizeFilenamePart(value: string): string {
  return value
    .replace(/[^A-Za-z0-9_.\- ]/g, '_')
    .trim()
    .replace(/[\s_]+/g, '_');
}

/** Recommended .m2d filename: `{Project}_{Mission}_v{N}.m2d`. */
export function buildM2dFilename(projectName: string, missionName: string, version: number | null | undefined): string {
  const project = sanitizeFilenamePart(projectName || 'Project') || 'Project';
  const mission = sanitizeFilenamePart(missionName || 'Mission') || 'Mission';
  return `${project}_${mission}_v${version ?? 1}.m2d`;
}

/** Parses the persisted Universal Mission payload from a saved Mission row. */
export function parsePersistedUmm(mission: Mission): Record<string, unknown> | null {
  if (!mission.grid_result_json) return null;
  try {
    const blob = JSON.parse(mission.grid_result_json);
    if (blob && typeof blob === 'object' && blob.waypoints) return blob;
    return null;
  } catch {
    return null;
  }
}

export interface ExportGateArgs {
  hasProject: boolean;
  hasMission: boolean;
  hasUmm: boolean;
  dirty: boolean;
}

export interface ExportGateResult {
  allowed: boolean;
  reason?: string;
}

/** Fase 15D — gating rules for the contextual export operation. */
export function exportGate(args: ExportGateArgs): ExportGateResult {
  if (!args.hasProject) {
    return { allowed: false, reason: 'Selecciona un proyecto para exportar' };
  }
  if (!args.hasMission) {
    return { allowed: false, reason: 'Selecciona o guarda una misión antes de exportar' };
  }
  if (args.dirty) {
    return { allowed: false, reason: 'La misión tiene cambios sin guardar. Guarda antes de exportar.' };
  }
  if (!args.hasUmm) {
    return { allowed: false, reason: 'La misión no tiene un plan generado guardado' };
  }
  return { allowed: true };
}
