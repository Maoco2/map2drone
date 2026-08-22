import { describe, expect, it } from 'vitest';
import type { Mission } from '@/shared/types/project';
import {
  sanitizeFilenamePart,
  buildM2dFilename,
  parsePersistedUmm,
  exportGate,
} from './exportMission';

function makeMission(overrides: Partial<Mission> = {}): Mission {
  return {
    id: 'm-1',
    project_id: 'p-1',
    name: 'CALLE 15',
    mission_type: 'AREA_GRID',
    polygon_geojson: '{}',
    waypoints_json: '[]',
    parameters_json: '{}',
    grid_result_json: '',
    created_at: '2026-01-01T00:00:00Z',
    updated_at: '2026-01-01T00:00:00Z',
    ...overrides,
  };
}

describe('sanitizeFilenamePart', () => {
  it('keeps alphanumerics and collapses separators', () => {
    expect(sanitizeFilenamePart('CRA 1 YUMBO')).toBe('CRA_1_YUMBO');
    expect(sanitizeFilenamePart('Cra_1__Yumbo')).toBe('Cra_1_Yumbo');
  });

  it('replaces unsafe characters', () => {
    expect(sanitizeFilenamePart('Cañón/15:este')).toBe('Ca_n_15_este');
  });
});

describe('buildM2dFilename', () => {
  it('builds Project_Mission_v1.m2d (15D spec example)', () => {
    expect(buildM2dFilename('CRA 1 YUMBO', 'CALLE 15', 1)).toBe('CRA_1_YUMBO_CALLE_15_v1.m2d');
  });

  it('falls back to Project/Mission/v1 when data is missing', () => {
    expect(buildM2dFilename('', '', null)).toBe('Project_Mission_v1.m2d');
    expect(buildM2dFilename('Proyecto X', 'Misión Y', undefined)).toBe('Proyecto_X_Misi_n_Y_v1.m2d');
  });
});

describe('parsePersistedUmm', () => {
  const umm = { mission_id: 'abc', height_m: 80, waypoints: [{ latitude: 3.4 }] };

  it('returns the parsed UMM when grid_result_json is valid', () => {
    const m = makeMission({ grid_result_json: JSON.stringify(umm) });
    expect(parsePersistedUmm(m)).toEqual(umm);
  });

  it('returns null for empty, invalid or waypoint-less payloads', () => {
    expect(parsePersistedUmm(makeMission({ grid_result_json: '' }))).toBeNull();
    expect(parsePersistedUmm(makeMission({ grid_result_json: '{not-json' }))).toBeNull();
    expect(parsePersistedUmm(makeMission({ grid_result_json: '{"foo":1}' }))).toBeNull();
  });

  it('never regenerates anything — output equals the persisted payload verbatim', () => {
    const raw = JSON.stringify({ ...umm, capture_interval: { recommended_interval_s: 2 }, turn_radius_result: { mode: 'AUTO', radius_m: 12 } });
    const out = parsePersistedUmm(makeMission({ grid_result_json: raw }));
    expect(out).toEqual(JSON.parse(raw));
  });
});

describe('exportGate (Fase 15D)', () => {
  const ok = { hasProject: true, hasMission: true, hasUmm: true, dirty: false };

  it('allows a saved mission with persisted UMM', () => {
    expect(exportGate(ok)).toEqual({ allowed: true });
  });

  it('disables export without project', () => {
    const r = exportGate({ ...ok, hasProject: false });
    expect(r.allowed).toBe(false);
    expect(r.reason).toBeTruthy();
  });

  it('disables export without mission', () => {
    const r = exportGate({ ...ok, hasMission: false });
    expect(r.allowed).toBe(false);
    expect(r.reason).toBeTruthy();
  });

  it('blocks export on dirty state until Save', () => {
    const r = exportGate({ ...ok, dirty: true });
    expect(r.allowed).toBe(false);
    expect(r.reason).toContain('cambios sin guardar');
  });

  it('disables export when the mission has no persisted UMM', () => {
    const r = exportGate({ ...ok, hasUmm: false });
    expect(r.allowed).toBe(false);
    expect(r.reason).toContain('plan generado');
  });
});
