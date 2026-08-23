import { useCallback } from 'react';
import { useNavigate } from 'react-router-dom';
import { api } from '@/shared/utils/api';
import { useDrawStore, type DrawFeature } from '@/modules/map/drawStore';
import { useMissionStore } from './planningStore';
import { useMissionListStore } from './missionListStore';
import { useProjectStore } from '@/modules/projects/store';
import type { Mission } from '@/shared/types/project';
import { expandFeaturePoints } from '@/modules/map/featureGeometry';
import {
  serializePlannerParams,
  type CaptureMode,
} from '@/modules/planning/generateRequest';
import { useTurnRadiusStore } from '@/modules/planning/turnRadiusStore';
import { clearDraft } from './draftStore';
import { missionUrl } from './deepLink';

/** Fase 17B — single shared geometry expander (rect/circle → ring points). */
function polygonPoints(f: DrawFeature) {
  return expandFeaturePoints(f);
}

function buildPolygon(features: DrawFeature[]): string | null {
  const f = features.filter((x) => (x.type === 'polygon' || x.type === 'rectangle' || x.type === 'circle') && x.completed && x.points.length >= 2).pop();
  if (!f) return null;
  const pts = polygonPoints(f);
  const coords = pts.map((p) => [p.lng, p.lat]);
  coords.push([pts[0].lng, pts[0].lat]);
  return JSON.stringify({ type: 'Polygon', coordinates: [coords] });
}

function buildCenterline(features: DrawFeature[]): string | null {
  const f = features.filter((x) => x.type === 'polyline' && x.completed && x.points.length >= 2).pop();
  if (!f) return null;
  return JSON.stringify({ type: 'LineString', coordinates: f.points.map((p) => [p.lng, p.lat]) });
}

/**
 * Fase 15B — Save Mission (explicit, decoupled from Generate). Persists the
 * current editable planner state + generated plan; creates the mission on first
 * save or updates the selected one. Generate itself no longer creates missions.
 *
 * Fase 17D — Save is the ONLY backend persistence:
 * - success → dirty=false, resultStale=false, local draft removed;
 * - failure → throws: planner state AND draft remain untouched.
 */
export function useSaveMission() {
  const navigate = useNavigate();
  return useCallback(async (): Promise<Mission | null> => {
    const projectId = useProjectStore.getState().selectedProjectId;
    if (!projectId) return null;

    const ms = useMissionStore.getState();
    const features = useDrawStore.getState().features;
    const isCorridor = ms.missionVariant === 'corridor';
    const trState = useTurnRadiusStore.getState();

    const polygon = buildPolygon(features);
    const centerline = isCorridor ? buildCenterline(features) : null;

    // Fase 17C — planner-only decisions ride along in parameters_json
    // (restored on reopen). Not a second copy of the UMM.
    const planner = serializePlannerParams({
      captureMode: ms.captureMode,
      gridType: ms.gridType,
      rotationDeg: ms.gridRotationDeg,
      turnRadiusMode: trState.mode,
      manualTurnRadiusM: trState.manualRadius,
    });
    const params = JSON.stringify({
      altitude: ms.altitude,
      overlap_frontal: ms.overlapFrontal,
      overlap_lateral: ms.overlapLateral,
      drone_id: ms.droneId,
      altitude_mode: ms.altitudeMode,
      ...(isCorridor ? { width_left: ms.widthLeft, width_right: ms.widthRight } : {}),
      ...planner,
    });
    const waypoints = JSON.stringify(ms.gridResult?.waypoints ?? []);
    const gridResult = ms.gridResult ? JSON.stringify(ms.gridResult) : '';

    const missionType = isCorridor ? 'LINEAR_CORRIDOR' : 'AREA_GRID';

    const selectedId = useMissionListStore.getState().selectedMissionId;
    if (selectedId) {
      const saved = await api.missions.update(selectedId, {
        polygon_geojson: polygon ?? '',
        centerline_geojson: centerline ?? '',
        waypoints_json: waypoints,
        parameters_json: params,
        grid_result_json: gridResult,
      });
      useMissionStore.getState().markSaved();
      clearDraft(projectId, selectedId);
      useMissionListStore.getState().fetchMissions();
      return saved;
    }

    const projectName = useProjectStore.getState().projects.find((p) => p.id === projectId)?.name ?? 'Project';
    const created = await api.missions.create(projectId, {
      name: `${projectName} Mission`,
      mission_type: missionType,
      polygon_geojson: polygon ?? '',
      centerline_geojson: centerline ?? '',
      waypoints_json: waypoints,
      parameters_json: params,
      grid_result_json: gridResult,
    });
    useMissionStore.getState().markSaved();
    useMissionListStore.getState().selectMission(created.id);
    useMissionListStore.getState().fetchMissions();
    // Fase 17D — adopt the canonical URL for the freshly created mission.
    navigate(missionUrl(projectId, created.id), { replace: true });
    return created;
  }, [navigate]);
}
