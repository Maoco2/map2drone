import { describe, it, expect, beforeEach } from 'vitest';
import {
  CAPTURE_MODE_INFO,
  buildGridRequest,
  buildCorridorRequest,
  captureSummaryRows,
  formatOrDash,
  missionStatusOf,
  MISSION_STATUS_META,
  normalizeRotationDeg,
  parsePlannerParams,
  serializePlannerParams,
  translateEngineWarning,
} from './generateRequest';
import { useMissionStore } from '@/modules/missions/planningStore';
import type { GridResult } from '@/shared/types/project';

function fakeGridResult(): GridResult {
  return {
    waypoints: [
      { latitude: 40.0, longitude: -3.0, altitude: 100, heading: 0 },
      { latitude: 40.001, longitude: -3.0, altitude: 100, heading: 90 },
    ],
    total_distance: 1200,
    estimated_time_sec: 300,
    photo_count: 24,
    battery_count: 1,
    gsd: 2.7,
    footprint_width: 30,
    footprint_height: 20,
    line_spacing: 25,
    photo_spacing: 18,
    recommended_speed_ms: 5,
    sweep_deg: 42,
    num_lines: 5,
    waypoint_mode: 'photo',
    capture_interval: {
      status: 'VALID',
      recommended_interval_s: 2,
      required_photo_spacing_m: 10,
      actual_photo_spacing_m: 9.8,
      effective_front_overlap: 76.2,
      required_front_overlap: 75,
    },
    turn_radius_result: null,
    turn_radius_warnings: [],
    flight_lines_geojson: { type: 'FeatureCollection', features: [] },
    photo_points: [],
  };
}

describe('Fase 17C — generateRequest builders', () => {
  it('grid: sends certified capture_mode and rotation_deg only when manual', () => {
    const body = buildGridRequest({
      polygonPoints: [
        { lng: -3, lat: 40 },
        { lng: -3.01, lat: 40 },
        { lng: -3.01, lat: 40.01 },
      ],
      altitude: 100,
      overlapFrontal: 75,
      overlapLateral: 65,
      droneId: 'd1',
      projectId: 'p1',
      gridType: 'cross',
      altitudeMode: 'ground',
      captureMode: 'DISTANCE',
      rotationDeg: null,
    });
    expect(body.capture_mode).toBe('DISTANCE');
    expect(body.grid_type).toBe('cross');
    expect(body.rotation_deg).toBeUndefined();
    // Ring is closed for the engine
    const ring = body.polygon.coordinates[0];
    expect(ring[0]).toEqual(ring[ring.length - 1]);
    expect(ring).toHaveLength(4);
  });

  it('grid: manual azimuth is normalized into 0..359', () => {
    const body = buildGridRequest({
      polygonPoints: [{ lng: -3, lat: 40 }],
      altitude: 100,
      overlapFrontal: 75,
      overlapLateral: 65,
      droneId: 'd1',
      gridType: 'simple',
      altitudeMode: 'takeoff',
      captureMode: 'TIME',
      rotationDeg: 370,
    });
    expect(body.rotation_deg).toBe(10);
  });

  it('corridor: carries capture_mode and widths', () => {
    const body = buildCorridorRequest({
      centerlinePoints: [
        { lng: -3, lat: 40 },
        { lng: -3.01, lat: 40.01 },
      ],
      widthLeft: 80,
      widthRight: 60,
      altitude: 90,
      overlapFrontal: 80,
      overlapLateral: 70,
      droneId: 'd2',
      altitudeMode: 'takeoff',
      captureMode: 'NONE',
    });
    expect(body.capture_mode).toBe('NONE');
    expect(body.width_left).toBe(80);
    expect(body.width_right).toBe(60);
  });
});

describe('Fase 17C — capture mode contract (B)', () => {
  it('TIME shows engine-recommended interval', () => {
    const rows = captureSummaryRows('TIME', fakeGridResult().capture_interval);
    expect(rows.find((r) => r.label === 'Intervalo recomendado')?.value).toBe('2s');
    expect(rows.find((r) => r.label === 'Espaciado resultante')?.value).toBe('9.8 m');
  });

  it('DISTANCE shows engine-required spacing', () => {
    const rows = captureSummaryRows('DISTANCE', fakeGridResult().capture_interval);
    expect(rows.find((r) => r.label === 'Espaciado requerido')?.value).toBe('10.0 m');
  });

  it('NONE states capture is disabled and invents no trigger rows', () => {
    const rows = captureSummaryRows('NONE', fakeGridResult().capture_interval);
    expect(rows).toHaveLength(1);
    expect(rows[0].value).toContain('Desactivada');
  });

  it('missing camera/engine data renders — not zero', () => {
    const rows = captureSummaryRows('TIME', null);
    expect(rows[0].value).toBe('—');
    expect(formatOrDash(undefined)).toBe('—');
    expect(formatOrDash(null)).toBe('—');
    expect(formatOrDash(0)).toBe('0');
  });

  it('every mode has operator-facing Spanish labels', () => {
    expect(CAPTURE_MODE_INFO.TIME.label).toBe('Por tiempo');
    expect(CAPTURE_MODE_INFO.DISTANCE.label).toBe('Por distancia');
    expect(CAPTURE_MODE_INFO.NONE.label).toBe('Sin captura');
  });
});

describe('Fase 17C — lifecycle status matrix (K)', () => {
  it('covers the five distinct states', () => {
    expect(missionStatusOf({ hasResult: false, dirty: false, resultStale: false })).toBe('empty');
    expect(missionStatusOf({ hasResult: false, dirty: true, resultStale: false })).toBe('pending-generate');
    expect(missionStatusOf({ hasResult: true, dirty: true, resultStale: true })).toBe('stale-result');
    expect(missionStatusOf({ hasResult: true, dirty: true, resultStale: false })).toBe('generated-unsaved');
    expect(missionStatusOf({ hasResult: true, dirty: false, resultStale: false })).toBe('saved');
  });

  it('status labels are Spanish and distinct', () => {
    const labels = Object.values(MISSION_STATUS_META).map((m) => m.label);
    expect(new Set(labels).size).toBe(labels.length);
    expect(MISSION_STATUS_META['stale-result'].label).toContain('Regenerar');
    expect(MISSION_STATUS_META.saved.label).toContain('Guardada');
  });
});

describe('Fase 17C — parameters_json persistence roundtrip (L)', () => {
  it('serialize -> parse preserves every planner decision', () => {
    const saved = serializePlannerParams({
      captureMode: 'DISTANCE',
      gridType: 'cross',
      rotationDeg: 275,
      turnRadiusMode: 'MANUAL',
      manualTurnRadiusM: 15,
    });
    const restored = parsePlannerParams(JSON.parse(JSON.stringify(saved)));
    expect(restored.captureMode).toBe('DISTANCE');
    expect(restored.gridType).toBe('cross');
    expect(restored.rotationDeg).toBe(275);
    expect(restored.turnRadiusMode).toBe('MANUAL');
    expect(restored.manualTurnRadiusM).toBe(15);
  });

  it('legacy missions without planner keys fall back to historical behavior', () => {
    const restored = parsePlannerParams({});
    expect(restored.captureMode).toBe('TIME');
    expect(restored.gridType).toBe('simple');
    expect(restored.rotationDeg).toBeNull();
    expect(restored.turnRadiusMode).toBeNull();
  });

  it('AUTO rotation (null) is not serialized as an explicit degree', () => {
    const saved = serializePlannerParams({
      captureMode: 'TIME',
      gridType: 'simple',
      rotationDeg: null,
    });
    expect(saved.rotation_deg).toBeUndefined();
  });
});

describe('Fase 17C — warning translation (F)', () => {
  it('translates known turn-radius engine warnings keeping meaning', () => {
    expect(
      translateEngineWarning(
        'Radius 2.00 m exceeds the configured maximum 50.00 m. Recommendation: reduce the turn speed or configure a larger maximum radius.',
      ),
    ).toContain('máximo configurado');
    expect(
      translateEngineWarning(
        'The turn geometry does not fit inside the available maneuver space. Mitigations: reduce turn speed, enlarge the maneuver area, or extend the flight lines.',
      ),
    ).toContain('no cabe en el espacio disponible');
  });

  it('translates elevation fallback warnings from grid/corridor engines', () => {
    const out = translateEngineWarning(
      'Elevation data unavailable — Ground (AGL) mode used vertex waypoints at flight-line corners.',
    );
    expect(out).toContain('elevación no disponibles');
  });

  it('returns null for unknown warnings so technical text can be preserved', () => {
    expect(translateEngineWarning('Some future engine message')).toBeNull();
  });
});

describe('Fase 17C — normalizeRotationDeg (E)', () => {
  it('wraps any input into 0..359 without mutating source geometry', () => {
    expect(normalizeRotationDeg(370)).toBe(10);
    expect(normalizeRotationDeg(-90)).toBe(270);
    expect(normalizeRotationDeg(359.6)).toBe(0);
    expect(normalizeRotationDeg(null)).toBeNull();
    expect(normalizeRotationDeg(Number.NaN)).toBeNull();
  });
});

describe('Fase 17C — store stale semantics (K)', () => {
  beforeEach(() => {
    useMissionStore.getState().clear();
  });

  it('input change after Generate marks result stale and requires Regenerar', () => {
    const s = useMissionStore.getState();
    s.setDroneId('d1');
    s.setGridResult(fakeGridResult());
    expect(useMissionStore.getState().resultStale).toBe(false);

    useMissionStore.getState().setOverlapFrontal(80);
    const after = useMissionStore.getState();
    expect(after.dirty).toBe(true);
    expect(after.resultStale).toBe(true);
    expect(missionStatusOf({ hasResult: !!after.gridResult, dirty: after.dirty, resultStale: after.resultStale })).toBe('stale-result');

    // Regenerating clears staleness
    useMissionStore.getState().setGridResult(fakeGridResult());
    expect(useMissionStore.getState().resultStale).toBe(false);
  });

  it('capture mode change also invalidates the generated plan', () => {
    const s = useMissionStore.getState();
    s.setGridResult(fakeGridResult());
    useMissionStore.getState().setCaptureMode('NONE');
    expect(useMissionStore.getState().resultStale).toBe(true);
  });

  it('hydrateMission restores planner state without dirty flags', () => {
    useMissionStore.getState().hydrateMission({
      gridResult: fakeGridResult(),
      droneId: 'd9',
      captureMode: 'DISTANCE',
      gridRotationDeg: 30,
      gridType: 'cross',
    });
    const s = useMissionStore.getState();
    expect(s.dirty).toBe(false);
    expect(s.resultStale).toBe(false);
    expect(s.captureMode).toBe('DISTANCE');
    expect(s.gridRotationDeg).toBe(30);
    expect(s.gridType).toBe('cross');
    expect(s.flightLinesGeoJSON).not.toBeNull();
  });

  it('waypoint selection is inspection-only: never marks dirty or stale', () => {
    useMissionStore.getState().setGridResult(fakeGridResult());
    useMissionStore.getState().setSelectedWaypointIndex(1);
    const s = useMissionStore.getState();
    expect(s.selectedWaypointIndex).toBe(1);
    expect(s.dirty).toBe(true); // dirty from setGridResult itself, unchanged by selection
    expect(s.resultStale).toBe(false);
  });
});
