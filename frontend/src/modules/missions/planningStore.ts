import { create } from 'zustand';
import type {
  Waypoint,
  GridResult,
  CaptureIntervalResult,
} from '@/shared/types/project';
import type { CaptureMode } from '@/modules/planning/generateRequest';

interface MissionState {
  corridorExterior: boolean;
  setCorridorExterior: (active: boolean) => void;
  nativeTurns: boolean;
  setNativeTurns: (active: boolean) => void;
  flyTurns: boolean;
  home: { lat: number; lng: number } | null;
  pickingHome: boolean;
  setPickingHome: (active: boolean) => void;
  setHome: (home: { lat: number; lng: number } | null) => void;
  setFlyTurns: (active: boolean) => void;
  gridResult: GridResult | null;
  generating: boolean;
  error: string | null;
  flightLinesGeoJSON: GeoJSON.FeatureCollection | null;
  corridorPolygon: GeoJSON.Polygon | null;
  corridorWarnings: string[];
  droneId: string;
  altitude: number;
  overlapFrontal: number;
  overlapLateral: number;
  altitudeMode: string;
  waypointMode: string;
  photoSpacing: number;
  missionVariant: 'grid' | 'corridor';
  widthLeft: number;
  widthRight: number;
  /** Fase 15C — true when editable inputs changed since the last Save. */
  dirty: boolean;
  /** Fase 17C — certified capture mode (TIME | DISTANCE | NONE). */
  captureMode: CaptureMode;
  /** Fase 17C — grid azimuth in degrees; null = engine-optimal sweep. */
  gridRotationDeg: number | null;
  /** Fase 17C — grid pattern; persisted per mission since 17C. */
  gridType: 'simple' | 'cross';
  /** Fase 17C — a generated plan exists but inputs changed afterwards. */
  resultStale: boolean;
  /** Fase 17C — waypoint highlighted from the results table or the map. */
  selectedWaypointIndex: number | null;

  setDroneId: (id: string) => void;
  setAltitude: (alt: number) => void;
  setOverlapFrontal: (val: number) => void;
  setOverlapLateral: (val: number) => void;
  setAltitudeMode: (mode: string) => void;
  setGridResult: (result: GridResult | null) => void;
  setGenerating: (v: boolean) => void;
  setError: (err: string | null) => void;
  setMissionVariant: (v: 'grid' | 'corridor') => void;
  setWidthLeft: (w: number) => void;
  setWidthRight: (w: number) => void;
  setCaptureMode: (mode: CaptureMode) => void;
  setGridRotationDeg: (deg: number | null) => void;
  setGridType: (t: 'simple' | 'cross') => void;
  setSelectedWaypointIndex: (i: number | null) => void;
  markSaved: () => void;
  clear: () => void;
  /** Fase 17B — real geometry edits flow through here (never during restore). */
  noteGeometryChanged: () => void;
  /**
   * Fase 17B — restore a full mission state without touching dirty flags.
   * Fixes the false-dirty issue when loading/reopening missions.
   */
  hydrateMission: (
    state: Partial<{
      gridResult: GridResult | null;
      droneId: string;
      altitude: number;
      overlapFrontal: number;
      overlapLateral: number;
      altitudeMode: string;
      missionVariant: 'grid' | 'corridor';
      widthLeft: number;
      widthRight: number;
      captureMode: CaptureMode;
      gridRotationDeg: number | null;
      gridType: 'simple' | 'cross';
    }>,
  ) => void;
}

/** Engine-derived view state for the current result (backend is authoritative). */
export interface DerivedFlightState {
  flightLinesGeoJSON: GeoJSON.FeatureCollection;
  corridorPolygon: GeoJSON.Polygon | null;
  corridorWarnings: string[];
  waypointMode: string;
  photoSpacing: number;
}

function waypointsToFeatures(waypoints: Waypoint[]): GeoJSON.Feature[] {
  return waypoints.map((wp, i) => ({
    type: 'Feature',
    id: `wp_${i}`,
    geometry: { type: 'Point', coordinates: [wp.longitude, wp.latitude] },
    properties: {
      index: i + 1,
      altitude: wp.altitude,
      heading: wp.heading,
      speed: wp.speed ?? null,
      curve_size_m: wp.curve_size_m ?? null,
      action_type: wp.action_type ?? null,
      action_param: wp.action_param ?? null,
      type: 'waypoint',
    },
  }));
}

export function deriveFlightState(result: GridResult): DerivedFlightState {
  // Backend is the single source of truth for flight lines and photo points;
  // the frontend only visualizes them (it no longer reconstructs geometry).
  const lines: GeoJSON.Feature[] = [];
  const flightLines = result.flight_lines_geojson ?? result.geometry?.flight_lines_geojson;
  if (flightLines?.features?.length) {
    flightLines.features.forEach((f, i) => {
      lines.push({
        type: 'Feature',
        id: `fl_${i}`,
        geometry: f.geometry,
        properties: { type: 'scan' },
      });
    });
  }

  const points: GeoJSON.Feature[] = waypointsToFeatures(result.waypoints);

  const photoTriggers: GeoJSON.Feature[] = (result.photo_points ?? [])
    .filter((p) => p.capture)
    .map((p) => ({
      type: 'Feature',
      id: `pt_${p.index}`,
      geometry: { type: 'Point', coordinates: [p.longitude, p.latitude] },
      properties: { type: 'photo_trigger' },
    }));

  return {
    flightLinesGeoJSON: {
      type: 'FeatureCollection',
      features: [...lines, ...points, ...photoTriggers],
    },
    corridorPolygon: result.geometry?.polygon_geojson ?? null,
    corridorWarnings: result.warnings ?? [],
    waypointMode: result.waypoint_mode || 'photo',
    photoSpacing: result.photo_spacing,
  };
}

const EMPTY_DERIVED = {
  flightLinesGeoJSON: null,
  corridorPolygon: null,
  corridorWarnings: [] as string[],
  waypointMode: 'photo',
  photoSpacing: 0,
};

/** Input change → dirty + stale generated result (if any). */
function inputChanged(set: any, extra: Record<string, unknown> = {}) {
  const s = useMissionStore.getState();
  set({
    ...extra,
    dirty: true,
    ...(s.gridResult ? { resultStale: true } : {}),
  });
}

function flySettings(result?: GridResult | null) {
  const route = result?.turn_radius_result?.fly_route;
  const nativeTurns = route?.profile === 'lito-native-v1';
  const flyTurns = nativeTurns || route?.profile === 'lito-tangent-v1';
  const home = flyTurns && route.home_latitude != null && route.home_longitude != null
    ? { lat: route.home_latitude, lng: route.home_longitude } : null;
  const info = result?.corridor_info;
  return {
    home: info?.home_latitude != null && info.home_longitude != null
      ? { lat: info.home_latitude, lng: info.home_longitude } : home,
    corridorExterior: info?.exterior ?? false, nativeTurns, flyTurns, pickingHome: false,
  };
}

export const useMissionStore = create<MissionState>((set) => ({
  ...flySettings(),
  setCorridorExterior: corridorExterior => inputChanged(set, { corridorExterior }),
  setPickingHome: pickingHome => set({ pickingHome }),
  setHome: home => inputChanged(set, { home, pickingHome: false, error: null }),
  setNativeTurns: nativeTurns => inputChanged(set, { nativeTurns }),
  setFlyTurns: flyTurns => inputChanged(set, { flyTurns, pickingHome: false }),
  gridResult: null,
  generating: false,
  error: null,
  ...EMPTY_DERIVED,
  droneId: '',
  altitude: 100,
  overlapFrontal: 75,
  overlapLateral: 65,
  altitudeMode: 'takeoff',
  waypointMode: 'photo',
  photoSpacing: 0,
  missionVariant: 'grid',
  widthLeft: 100,
  widthRight: 100,
  dirty: false,
  captureMode: 'TIME',
  gridRotationDeg: null,
  gridType: 'simple',
  resultStale: false,
  selectedWaypointIndex: null,

  setDroneId: (id) => inputChanged(set, { droneId: id, pickingHome: false }),
  setAltitude: (alt) => inputChanged(set, { altitude: alt }),
  setOverlapFrontal: (val) => inputChanged(set, { overlapFrontal: val }),
  setOverlapLateral: (val) => inputChanged(set, { overlapLateral: val }),
  setAltitudeMode: (mode) => inputChanged(set, { altitudeMode: mode }),
  setMissionVariant: (v) => inputChanged(set, { missionVariant: v, pickingHome: false }),
  setWidthLeft: (w) => inputChanged(set, { widthLeft: w }),
  setWidthRight: (w) => inputChanged(set, { widthRight: w }),
  setCaptureMode: (mode) => inputChanged(set, { captureMode: mode }),
  setGridRotationDeg: (deg) => inputChanged(set, { gridRotationDeg: deg }),
  setGridType: (t) => inputChanged(set, { gridType: t }),
  // Highlighting a waypoint is pure inspection: never dirty, never stale.
  setSelectedWaypointIndex: (i) => set({ selectedWaypointIndex: i }),

  setGridResult: (result) => {
    if (!result) {
      set({ gridResult: null, ...EMPTY_DERIVED, resultStale: false, selectedWaypointIndex: null });
      return;
    }
    set({
      ...flySettings(result),
      gridResult: result,
      ...deriveFlightState(result),
      dirty: true,
      resultStale: false,
      selectedWaypointIndex: null,
    });
  },
  setGenerating: (v) => set({ generating: v }),
  setError: (err) => set({ error: err }),
  markSaved: () =>
    // Fase 17D — after an explicit Save the stored pair (inputs + plan) is
    // durable and consistent, so the session staleness signal resets too.
    set({ dirty: false, resultStale: false }),
  clear: () =>
    set({
      ...flySettings(),
      gridResult: null,
      generating: false,
      error: null,
      ...EMPTY_DERIVED,
      altitudeMode: 'takeoff',
      waypointMode: 'photo',
      photoSpacing: 0,
      dirty: false,
      resultStale: false,
      selectedWaypointIndex: null,
    }),
  noteGeometryChanged: () =>
    set((s: MissionState) => ({
      dirty: true,
      ...(s.gridResult ? { resultStale: true } : {}),
    })),
  hydrateMission: (state) => {
    const derived =
      state.gridResult !== undefined
        ? state.gridResult
          ? deriveFlightState(state.gridResult)
          : EMPTY_DERIVED
        : {};
    set({
      ...(state.gridResult !== undefined ? { gridResult: state.gridResult, ...flySettings(state.gridResult) } : {}),
      ...(state.droneId !== undefined ? { droneId: state.droneId } : {}),
      ...(state.altitude !== undefined ? { altitude: state.altitude } : {}),
      ...(state.overlapFrontal !== undefined ? { overlapFrontal: state.overlapFrontal } : {}),
      ...(state.overlapLateral !== undefined ? { overlapLateral: state.overlapLateral } : {}),
      ...(state.altitudeMode !== undefined ? { altitudeMode: state.altitudeMode } : {}),
      ...(state.missionVariant !== undefined ? { missionVariant: state.missionVariant } : {}),
      ...(state.widthLeft !== undefined ? { widthLeft: state.widthLeft } : {}),
      ...(state.widthRight !== undefined ? { widthRight: state.widthRight } : {}),
      ...(state.captureMode !== undefined ? { captureMode: state.captureMode } : {}),
      ...(state.gridRotationDeg !== undefined ? { gridRotationDeg: state.gridRotationDeg } : {}),
      ...(state.gridType !== undefined ? { gridType: state.gridType } : {}),
      ...derived,
      dirty: false,
      resultStale: false,
      selectedWaypointIndex: null,
    });
  },
}));

/** Capture interval block of the current result, when fresh enough to trust. */
export function selectEngineCapture(s: MissionState): CaptureIntervalResult | null {
  if (!s.gridResult || s.resultStale) return null;
  return s.gridResult.capture_interval ?? null;
}
