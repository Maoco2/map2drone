import type { CaptureIntervalResult, TurnRadiusConfig } from '@/shared/types/project';

/**
 * Fase 17C — pure planning-request builders and operator-facing formatting.
 *
 * Mapping chain: UI state -> certified request fields -> engine -> results.
 * No photogrammetry math happens here: every computed value shown to the
 * operator comes from the backend engines (single source of truth).
 */

export type CaptureMode = 'TIME' | 'DISTANCE' | 'NONE';

export const CAPTURE_MODES: readonly CaptureMode[] = ['TIME', 'DISTANCE', 'NONE'] as const;

export const CAPTURE_MODE_INFO: Record<
  CaptureMode,
  { label: string; short: string; hint: string }
> = {
  TIME: {
    label: 'Por tiempo',
    short: 'Cada N s',
    hint: 'Dispara a intervalos regulares de tiempo usando el intervalo recomendado por el motor de captura.',
  },
  DISTANCE: {
    label: 'Por distancia',
    short: 'Cada N m',
    hint: 'Dispara cada vez que la aeronave recorre el espaciado requerido calculado por el motor de captura.',
  },
  NONE: {
    label: 'Sin captura',
    short: 'Manual',
    hint: 'Sin disparo automático: la aeronave sobrevuela el área y el operador dispara manualmente.',
  },
};

/** Normalize any user-entered azimuth into 0..359 integer degrees. */
export function normalizeRotationDeg(deg: number | null | undefined): number | null {
  if (deg === null || deg === undefined || !Number.isFinite(deg)) return null;
  const normalized = Math.round(deg) % 360;
  return (normalized + 360) % 360;
}

/** '—' when the engine did not deliver a value. Never invents zero. */
export function formatOrDash(
  value: number | string | null | undefined,
  fmt?: (v: number | string) => string,
): string {
  if (value === null || value === undefined || value === '' || Number.isNaN(value)) return '—';
  return fmt ? fmt(value) : String(value);
}

// ---------------------------------------------------------------------------
// Generate request builders
// ---------------------------------------------------------------------------

export interface GridGeometryInput {
  /** Expanded ring points of the source polygon (lng/lat), unclosed. */
  polygonPoints: { lng: number; lat: number }[];
}

export interface GridRequestInput extends GridGeometryInput {
  altitude: number;
  overlapFrontal: number;
  overlapLateral: number;
  droneId: string;
  projectId?: string | null;
  gridType: 'simple' | 'cross';
  altitudeMode: string;
  captureMode: CaptureMode;
  /** null = AUTO sweep chosen by the engine (optimal angle). */
  rotationDeg: number | null;
  turnRadius?: TurnRadiusConfig;
}

export interface GridRequestBody {
  polygon: GeoJSON.Polygon;
  altitude: number;
  overlap_frontal: number;
  overlap_lateral: number;
  drone_id: string;
  project_id?: string;
  grid_type: 'simple' | 'cross';
  altitude_mode: string;
  capture_mode: CaptureMode;
  turn_radius?: TurnRadiusConfig;
  rotation_deg?: number;
}

/**
 * Build the certified `/planning/grid` payload.
 * The stored source geometry is never mutated: `rotation_deg` lets the engine
 * rotate the sweep server-side while the frontend keeps the original shape.
 */
export function buildGridRequest(input: GridRequestInput): GridRequestBody {
  const coords = input.polygonPoints.map((p) => [p.lng, p.lat]);
  if (input.polygonPoints.length >= 3) {
    coords.push([input.polygonPoints[0].lng, input.polygonPoints[0].lat]);
  }
  const body: GridRequestBody = {
    polygon: { type: 'Polygon', coordinates: [coords] },
    altitude: Number(input.altitude),
    overlap_frontal: Number(input.overlapFrontal),
    overlap_lateral: Number(input.overlapLateral),
    drone_id: input.droneId,
    grid_type: input.gridType,
    altitude_mode: input.altitudeMode,
    capture_mode: input.captureMode,
  };
  if (input.projectId) body.project_id = input.projectId;
  if (input.turnRadius) body.turn_radius = input.turnRadius;
  const rot = normalizeRotationDeg(input.rotationDeg);
  if (rot !== null) body.rotation_deg = rot;
  return body;
}

export interface CorridorRequestInput {
  centerlinePoints: { lng: number; lat: number }[];
  widthLeft: number;
  widthRight: number;
  altitude: number;
  overlapFrontal: number;
  overlapLateral: number;
  droneId: string;
  projectId?: string | null;
  altitudeMode: string;
  captureMode: CaptureMode;
  turnRadius?: TurnRadiusConfig;
}

export interface CorridorRequestBody {
  centerline: GeoJSON.LineString;
  width_left: number;
  width_right: number;
  altitude: number;
  overlap_frontal: number;
  overlap_lateral: number;
  drone_id: string;
  project_id?: string;
  altitude_mode: string;
  capture_mode: CaptureMode;
  turn_radius?: TurnRadiusConfig;
}

export function buildCorridorRequest(input: CorridorRequestInput): CorridorRequestBody {
  const body: CorridorRequestBody = {
    centerline: {
      type: 'LineString',
      coordinates: input.centerlinePoints.map((p) => [p.lng, p.lat]),
    },
    width_left: Number(input.widthLeft),
    width_right: Number(input.widthRight),
    altitude: Number(input.altitude),
    overlap_frontal: Number(input.overlapFrontal),
    overlap_lateral: Number(input.overlapLateral),
    drone_id: input.droneId,
    altitude_mode: input.altitudeMode,
    capture_mode: input.captureMode,
  };
  if (input.projectId) body.project_id = input.projectId;
  if (input.turnRadius) body.turn_radius = input.turnRadius;
  return body;
}

// ---------------------------------------------------------------------------
// Mission status (Fase 17C section K)
// ---------------------------------------------------------------------------

export type MissionStatusKey =
  | 'empty'
  | 'pending-generate'
  | 'stale-result'
  | 'generated-unsaved'
  | 'saved';

export const MISSION_STATUS_META: Record<
  MissionStatusKey,
  { label: string; color: string }
> = {
  empty: { label: 'Sin plan', color: '#9e9e9e' },
  'pending-generate': { label: 'Cambios sin generar', color: '#ffb74d' },
  'stale-result': { label: 'Resultado desactualizado · Regenerar', color: '#ff9100' },
  'generated-unsaved': { label: 'Generado · cambios sin guardar', color: '#4f8cff' },
  saved: { label: 'Guardada ✓', color: '#00c853' },
};

export function missionStatusOf(state: {
  hasResult: boolean;
  dirty: boolean;
  resultStale: boolean;
}): MissionStatusKey {
  if (!state.hasResult) return state.dirty ? 'pending-generate' : 'empty';
  if (state.resultStale) return 'stale-result';
  return state.dirty ? 'generated-unsaved' : 'saved';
}

// ---------------------------------------------------------------------------
// Engine warning translation (operator language, technical value preserved)
// ---------------------------------------------------------------------------

const WARNING_TRANSLATIONS: [RegExp, string][] = [
  [
    /Elevation data unavailable/i,
    'Datos de elevación no disponibles: en modo Suelo (AGL) se usaron vértices de las líneas de vuelo y el intervalo de captura asume la altitud solicitada.',
  ],
  [
    /Radius .*(is )?below the vehicle minimum/i,
    'El radio quedó por debajo del mínimo del vehículo: se aplicó el mínimo configurable.',
  ],
  [
    /Radius .*exceeds the configured maximum/i,
    'El radio supera el máximo configurado. Recomendación: reduzca la velocidad de giro o aumente el radio máximo permitido.',
  ],
  [
    /Dynamic radius .*below the vehicle minimum/i,
    'El radio dinámico está por debajo del mínimo del vehículo: se ajustó al mínimo.',
  ],
  [
    /Dynamic radius .*exceeds the configured maximum/i,
    'El radio dinámico supera el máximo configurado: se ajustó al máximo.',
  ],
  [
    /does not fit inside the available maneuver space/i,
    'La curva no cabe en el espacio disponible entre líneas. Mitigaciones: reducir la velocidad de giro, ampliar el área o extender las líneas de vuelo.',
  ],
  [
    /Turn angle .*outside the valid range/i,
    'Ángulo de giro fuera del rango válido (0°, 180°].',
  ],
];

/**
 * Spanish operator message for a known engine warning.
 * Returns null when no translation exists — the caller then shows the
 * original technical text so nothing is lost for diagnosis.
 */
export function translateEngineWarning(warning: string): string | null {
  for (const [pattern, message] of WARNING_TRANSLATIONS) {
    if (pattern.test(warning)) return message;
  }
  return null;
}

// ---------------------------------------------------------------------------
// parameters_json persistence (planner-only decisions, NOT a UMM copy)
// ---------------------------------------------------------------------------

export interface SerializedPlannerParams {
  capture_mode: CaptureMode;
  grid_type: 'simple' | 'cross';
  rotation_deg?: number;
  turn_radius_mode?: 'AUTO' | 'MANUAL' | 'NONE';
  manual_turn_radius_m?: number;
}

export function serializePlannerParams(params: {
  captureMode: CaptureMode;
  gridType: 'simple' | 'cross';
  rotationDeg: number | null;
  turnRadiusMode?: 'AUTO' | 'MANUAL' | 'NONE' | null;
  manualTurnRadiusM?: number | null;
}): SerializedPlannerParams {
  const out: SerializedPlannerParams = {
    capture_mode: params.captureMode,
    grid_type: params.gridType,
  };
  const rot = normalizeRotationDeg(params.rotationDeg);
  if (rot !== null && rot !== 0) out.rotation_deg = rot;
  if (params.turnRadiusMode) {
    out.turn_radius_mode = params.turnRadiusMode;
    if (params.turnRadiusMode === 'MANUAL' && params.manualTurnRadiusM != null) {
      out.manual_turn_radius_m = params.manualTurnRadiusM;
    }
  }
  return out;
}

export interface ParsedPlannerParams {
  captureMode: CaptureMode;
  gridType: 'simple' | 'cross';
  rotationDeg: number | null;
  turnRadiusMode: 'AUTO' | 'MANUAL' | 'NONE' | null;
  manualTurnRadiusM: number | null;
}

/** Legacy missions without planner keys fall back to historical behavior. */
export function parsePlannerParams(raw: unknown): ParsedPlannerParams {
  const p = (raw ?? {}) as Record<string, unknown>;
  const captureMode = (['TIME', 'DISTANCE', 'NONE'] as const).includes(p.capture_mode as CaptureMode)
    ? (p.capture_mode as CaptureMode)
    : 'TIME';
  const gridType = p.grid_type === 'cross' ? 'cross' : 'simple';
  const turnRadiusMode = (['AUTO', 'MANUAL', 'NONE'] as const).includes(
    p.turn_radius_mode as 'AUTO',
  )
    ? (p.turn_radius_mode as ParsedPlannerParams['turnRadiusMode'])
    : null;
  return {
    captureMode,
    gridType,
    rotationDeg: typeof p.rotation_deg === 'number' ? normalizeRotationDeg(p.rotation_deg) : null,
    turnRadiusMode,
    manualTurnRadiusM:
      typeof p.manual_turn_radius_m === 'number' ? p.manual_turn_radius_m : null,
  };
}

// ---------------------------------------------------------------------------
// Capture summary rows (engine values only — never recomputed here)
// ---------------------------------------------------------------------------

export interface SummaryRow {
  label: string;
  value: string;
}

/**
 * Operator-facing capture block for RESULTADOS.
 * TIME -> recommended interval from the Capture Interval Engine.
 * DISTANCE -> required spacing from the same engine.
 * NONE -> explicit disabled statement, no triggers row invented.
 */
export function captureSummaryRows(
  mode: CaptureMode,
  ci: CaptureIntervalResult | null | undefined,
): SummaryRow[] {
  if (mode === 'NONE') {
    return [{ label: 'Captura automática', value: 'Desactivada' }];
  }
  if (!ci) {
    return [
      mode === 'TIME'
        ? { label: 'Intervalo de captura', value: '—' }
        : { label: 'Espaciado de captura', value: '—' },
    ];
  }
  if (mode === 'TIME') {
    const rows: SummaryRow[] = [
      {
        label: 'Intervalo recomendado',
        value: ci.recommended_interval_s != null ? `${ci.recommended_interval_s}s` : '—',
      },
      {
        label: 'Espaciado resultante',
        value:
          ci.actual_photo_spacing_m != null
            ? `${ci.actual_photo_spacing_m.toFixed(1)} m`
            : '—',
      },
    ];
    if (ci.effective_front_overlap != null) {
      rows.push({
        label: 'Overlap frontal efectivo',
        value: `${ci.effective_front_overlap.toFixed(1)} %`,
      });
    }
    return rows;
  }
  // DISTANCE
  const rows: SummaryRow[] = [
    {
      label: 'Espaciado requerido',
      value:
        ci.required_photo_spacing_m != null
          ? `${ci.required_photo_spacing_m.toFixed(1)} m`
          : '—',
    },
    {
      label: 'Intervalo equivalente',
      value: ci.recommended_interval_s != null ? `${ci.recommended_interval_s}s` : '—',
    },
  ];
  return rows;
}
