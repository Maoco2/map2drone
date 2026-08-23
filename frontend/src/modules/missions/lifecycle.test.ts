import { describe, it, expect, beforeEach } from 'vitest';
import {
  buildDuplicatePayload,
  classifyDeepLink,
  DUPLICATE_EXCLUDED_FIELDS,
  DUPLICATED_FIELDS,
  missionUrl,
  projectUrl,
} from './deepLink';
import {
  clearDraft,
  clearProjectDrafts,
  DRAFT_VERSION,
  draftKey,
  isDraftNewerThanMission,
  loadDraft,
  saveDraft,
  type DraftPayload,
  type DraftStorage,
} from './draftStore';
import { useNavGuardStore, proceedWithGuard } from './navGuardStore';
import { parsePlannerParams } from '@/modules/planning/generateRequest';
import { useMissionStore } from './planningStore';
import type { Mission } from '@/shared/types/project';

// ── in-memory localStorage shim (node test env has none) ────────────────────
function memoryStorage(): DraftStorage {
  const map = new Map<string, string>();
  return {
    getItem: (k) => map.get(k) ?? null,
    setItem: (k, v) => void map.set(k, v),
    removeItem: (k) => void map.delete(k),
    key: (i) => [...map.keys()][i] ?? null,
    get length() {
      return map.size;
    },
  };
}

function fakeDraft(over: Partial<DraftPayload> = {}): DraftPayload {
  return {
    version: DRAFT_VERSION,
    projectId: 'p1',
    missionId: 'mA',
    savedAt: 1_000,
    features: [],
    planner: {
      droneId: 'd1',
      altitude: 100,
      overlapFrontal: 75,
      overlapLateral: 65,
      altitudeMode: 'takeoff',
      missionVariant: 'grid',
      widthLeft: 100,
      widthRight: 100,
      captureMode: 'TIME',
      gridRotationDeg: null,
      gridType: 'simple',
    },
    turn: {
      mode: 'NONE',
      manualRadius: 8,
      speedOverride: null,
      safetyFactor: 1.25,
      clearance: 4,
      maxLatAccel: 4.5,
      minRadius: 2,
      maxRadius: 50,
    },
    ...over,
  };
}

function fakeMission(over: Partial<Mission> = {}): Mission {
  return {
    id: 'mA',
    project_id: 'p1',
    name: 'Misión A',
    mission_type: 'AREA_GRID',
    polygon_geojson: '',
    waypoints_json: '[]',
    parameters_json: '',
    grid_result_json: '',
    created_at: '2026-08-20T10:00:00Z',
    updated_at: '2026-08-20T10:00:00Z',
    ...over,
  };
}

beforeEach(() => {
  useNavGuardStore.getState().cancel();
});

describe('Fase 17D — canonical URLs', () => {
  it('mission deep link has the documented shape', () => {
    expect(missionUrl('p1', 'mA')).toBe('/projects/p1/missions/mA');
    expect(projectUrl('p1')).toBe('/projects/p1');
    expect(missionUrl('p1', 'mA')).toContain(projectUrl('p1'));
  });
});

describe('Fase 17D — deep-link classification (F5 / direct hit)', () => {
  const base = {
    urlProjectId: 'p1' as string | undefined,
    urlMissionId: 'mA' as string | undefined,
    projectsLoaded: true,
    missionsLoaded: true,
    projectFound: true,
    missionFound: true as boolean | null,
  };

  it('resolves ok when both entities exist', () => {
    expect(classifyDeepLink(base)).toBe('ok');
  });

  it('waits while data is loading instead of guessing', () => {
    expect(classifyDeepLink({ ...base, projectsLoaded: false })).toBe('loading');
    expect(classifyDeepLink({ ...base, missionsLoaded: false })).toBe('loading');
  });

  it('friendly dead-end for a missing project (never silent fallback)', () => {
    expect(classifyDeepLink({ ...base, projectFound: false })).toBe('project-missing');
    expect(classifyDeepLink({ ...base, urlProjectId: undefined })).toBe('project-missing');
  });

  it('friendly dead-end for a missing mission (never another mission)', () => {
    expect(classifyDeepLink({ ...base, missionFound: false })).toBe('mission-missing');
    expect(classifyDeepLink({ ...base, missionFound: null })).toBe('mission-missing');
  });

  it('project-level URL is ok without a mission', () => {
    expect(classifyDeepLink({ ...base, urlMissionId: undefined })).toBe('ok');
  });
});

describe('Fase 17D — duplicate mission contract', () => {
  it('copies exactly the reusable content fields plus a marked name', () => {
    const src = fakeMission({
      name: 'Viñedo norte',
      polygon_geojson: '{"type":"Polygon"}',
      parameters_json: '{"altitude":120,"capture_mode":"DISTANCE"}',
      grid_result_json: '{"waypoints":[]}',
      centerline_geojson: null,
      lineage_id: 'lineage-src',
      mission_version: 3,
      parent_version: 2,
    });
    const payload = buildDuplicatePayload(src);
    expect(Object.keys(payload).sort()).toEqual(
      ['grid_result_json', 'mission_type', 'name', 'parameters_json', 'polygon_geojson', 'centerline_geojson', 'waypoints_json'].sort(),
    );
    expect(payload.name).toBe('Viñedo norte (copia)');
    expect(payload.polygon_geojson).toBe('{"type":"Polygon"}');
    expect(payload.parameters_json).toContain('DISTANCE');
    expect(payload.centerline_geojson).toBe('');
  });

  it('never carries .m2d identity fields into the copy', () => {
    const src = fakeMission({ lineage_id: 'L', mission_version: 7, parent_version: 6 });
    const payload = buildDuplicatePayload(src) as unknown as Record<string, unknown>;
    // `name` is intentionally re-generated ("… (copia)"); every other identity
    // field must be absent — the backend create endpoint assigns them fresh.
    for (const f of DUPLICATE_EXCLUDED_FIELDS.filter((f) => f !== 'name')) {
      expect(payload, `field ${f} must not travel`).not.toHaveProperty(f);
    }
    expect(payload.name).toBe('Misión A (copia)');
    expect(DUPLICATED_FIELDS).not.toContain('id');
    expect(DUPLICATED_FIELDS).not.toContain('lineage_id');
  });

  it('duplicates legacy missions (empty metadata blobs)', () => {
    const legacy = fakeMission({
      parameters_json: '',
      grid_result_json: '',
      waypoints_json: '',
      polygon_geojson: '{"type":"Polygon","coordinates":[[[0,0],[1,0],[1,1],[0,0]]]}',
      lineage_id: null,
    });
    const payload = buildDuplicatePayload(legacy);
    expect(payload.polygon_geojson).toContain('Polygon');
    expect(payload.parameters_json).toBe('');
  });

  it('long names are truncated keeping the copy suffix within 255 chars', () => {
    const src = fakeMission({ name: 'x'.repeat(260) });
    const payload = buildDuplicatePayload(src);
    expect(payload.name.length).toBeLessThanOrEqual(255);
    expect(payload.name.endsWith(' (copia)')).toBe(true);
  });
});

describe('Fase 17D — draft persistence & isolation', () => {
  it('roundtrips a draft per projectId+missionId', () => {
    const store = memoryStorage();
    saveDraft('p1', 'mA', { ...fakeDraft(), savedAt: 1234 }, store);
    const loaded = loadDraft('p1', 'mA', store);
    expect(loaded?.savedAt).toBe(1234);
    expect(loaded?.planner.captureMode).toBe('TIME');
    expect(loaded?.turn.mode).toBe('NONE');
  });

  it('drafts never mix between missions A and B', () => {
    const store = memoryStorage();
    saveDraft('p1', 'mA', fakeDraft({ savedAt: 1 }), store);
    saveDraft('p1', 'mB', fakeDraft({ savedAt: 2, missionId: 'mB' }), store);
    expect(loadDraft('p1', 'mA', store)?.savedAt).toBe(1);
    expect(loadDraft('p1', 'mB', store)?.savedAt).toBe(2);

    clearDraft('p1', 'mA', store);
    expect(loadDraft('p1', 'mA', store)).toBeNull();
    expect(loadDraft('p1', 'mB', store)?.savedAt).toBe(2);
  });

  it('clearProjectDrafts wipes only that project’s drafts', () => {
    const store = memoryStorage();
    saveDraft('p1', 'mA', fakeDraft(), store);
    saveDraft('p1', 'mB', fakeDraft({ missionId: 'mB' }), store);
    saveDraft('p2', 'mC', fakeDraft({ projectId: 'p2', missionId: 'mC' }), store);
    clearProjectDrafts('p1', store);
    expect(loadDraft('p1', 'mA', store)).toBeNull();
    expect(loadDraft('p1', 'mB', store)).toBeNull();
    expect(loadDraft('p2', 'mC', store)).not.toBeNull();
  });

  it('rejects foreign or corrupted payloads defensively', () => {
    const store = memoryStorage();
    store.setItem(draftKey('p1', 'mA'), JSON.stringify({ ...fakeDraft(), version: 99 }));
    expect(loadDraft('p1', 'mA', store)).toBeNull();
    store.setItem(draftKey('p1', 'mA'), '{broken json');
    expect(loadDraft('p1', 'mA', store)).toBeNull();
    store.setItem(draftKey('p9', 'mZ'), JSON.stringify(fakeDraft()));
    expect(loadDraft('p1', 'mA', store)).toBeNull();
  });

  it('recovery prompt only fires for drafts newer than the backend save', () => {
    const d = fakeDraft({ savedAt: Date.parse('2026-08-21T12:00:00Z') });
    expect(isDraftNewerThanMission(d, '2026-08-21T11:00:00Z')).toBe(true);
    expect(isDraftNewerThanMission(d, '2026-08-22T00:00:00Z')).toBe(false);
    // Unparseable timestamp → treat draft as newer (safe recovery offer).
    expect(isDraftNewerThanMission(d, '')).toBe(true);
  });
});

describe('Fase 17D — navigation guard (Guardar | Descartar | Cancelar)', () => {
  it('proceeds immediately (with cleanup) when nothing is dirty', () => {
    let cleaned = false;
    let proceeded = false;
    proceedWithGuard({
      dirty: false,
      save: () => {
        throw new Error('save must not run');
      },
      cleanup: () => {
        cleaned = true;
      },
      proceed: () => {
        proceeded = true;
      },
    });
    expect(cleaned).toBe(true);
    expect(proceeded).toBe(true);
    expect(useNavGuardStore.getState().pending).toBeNull();
  });

  it('dirty navigation opens the dialog and Cancelar aborts everything', () => {
    let proceeded = false;
    proceedWithGuard({ dirty: true, save: () => {}, proceed: () => { proceeded = true; } });
    expect(useNavGuardStore.getState().pending).not.toBeNull();
    useNavGuardStore.getState().cancel();
    expect(proceeded).toBe(false);
    expect(useNavGuardStore.getState().pending).toBeNull();
  });

  it('Descartar skips save but still cleans up and proceeds', () => {
    let saved = false;
    let cleaned = false;
    let proceeded = false;
    proceedWithGuard({
      dirty: true,
      save: () => {
        saved = true;
      },
      cleanup: () => {
        cleaned = true;
      },
      proceed: () => {
        proceeded = true;
      },
    });
    useNavGuardStore.getState().confirmDiscard();
    expect(saved).toBe(false);
    expect(cleaned).toBe(true);
    expect(proceeded).toBe(true);
  });

  it('Guardar runs save → cleanup → proceed; a failed save keeps the guard open', async () => {
    let order: string[] = [];
    proceedWithGuard({
      dirty: true,
      save: () => {
        order.push('save');
      },
      cleanup: () => {
        order.push('cleanup');
      },
      proceed: () => {
        order.push('proceed');
      },
    });
    await useNavGuardStore.getState().confirmSave();
    expect(order).toEqual(['save', 'cleanup', 'proceed']);
    expect(useNavGuardStore.getState().pending).toBeNull();

    order = [];
    proceedWithGuard({
      dirty: true,
      save: () => {
        throw new Error('backend down');
      },
      cleanup: () => {
        order.push('cleanup');
      },
      proceed: () => {
        order.push('proceed');
      },
    });
    await useNavGuardStore.getState().confirmSave();
    // Save failure preserves state AND draft: dialog stays, nothing proceeds.
    expect(order).toEqual([]);
    expect(useNavGuardStore.getState().pending).not.toBeNull();
    expect(useNavGuardStore.getState().busy).toBe(false);
    useNavGuardStore.getState().cancel();
  });
});

describe('Fase 17D — Save contract at store level', () => {
  beforeEach(() => {
    useMissionStore.getState().clear();
  });

  it('successful Save clears dirty AND the staleness signal (consistent stored pair)', () => {
    const s = useMissionStore.getState();
    s.setGridResult({
      waypoints: [], total_distance: 0, estimated_time_sec: 0, photo_count: 0,
      battery_count: 1, gsd: 1, footprint_width: 1, footprint_height: 1,
      line_spacing: 1, photo_spacing: 1, recommended_speed_ms: 4,
    });
    useMissionStore.getState().setAltitude(150); // dirty + stale
    expect(useMissionStore.getState().resultStale).toBe(true);
    useMissionStore.getState().markSaved();
    const after = useMissionStore.getState();
    expect(after.dirty).toBe(false);
    expect(after.resultStale).toBe(false);
  });
});

describe('Fase 17D — legacy mission compatibility', () => {
  it('missions without Planner-2.0 metadata open with historical defaults', () => {
    const parsed = parsePlannerParams(JSON.parse('{"altitude":100}') as object);
    expect(parsed.captureMode).toBe('TIME'); // historical behavior
    expect(parsed.gridType).toBe('simple');
    expect(parsed.rotationDeg).toBeNull(); // engine-optimal sweep
    expect(parsed.turnRadiusMode).toBeNull(); // untouched turn store
  });
});
