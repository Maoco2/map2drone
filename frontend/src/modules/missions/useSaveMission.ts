import { useCallback } from 'react';
import { api } from '@/shared/utils/api';
import { useDrawStore, type DrawFeature } from '@/modules/map/drawStore';
import { useMissionStore } from './planningStore';
import { useMissionListStore } from './missionListStore';
import { useProjectStore } from '@/modules/projects/store';
import type { Mission } from '@/shared/types/project';

/** Fase 15B — polygon points for grid inputs (polygon/rectangle/circle). */
function polygonPoints(f: DrawFeature): { lng: number; lat: number }[] {
  if (f.type === 'rectangle' && f.points.length >= 2) {
    const [p1, p2] = [f.points[0], f.points[1]];
    return [
      { lng: p1.lng, lat: p1.lat },
      { lng: p2.lng, lat: p1.lat },
      { lng: p2.lng, lat: p2.lat },
      { lng: p1.lng, lat: p2.lat },
    ];
  }
  if (f.type === 'circle' && f.points.length >= 2) {
    const [center, edge] = [f.points[0], f.points[1]];
    const R = 6371000;
    const dLat = ((edge.lat - center.lat) * Math.PI) / 180;
    const dLon = ((edge.lng - center.lng) * Math.PI) / 180;
    const a = Math.sin(dLat / 2) ** 2 + Math.cos((center.lat * Math.PI) / 180) * Math.cos((edge.lat * Math.PI) / 180) * Math.sin(dLon / 2) ** 2;
    const radius = R * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    const pts: { lng: number; lat: number }[] = [];
    const cosLat = Math.cos((center.lat * Math.PI) / 180);
    for (let angle = 0; angle <= 360; angle += 10) {
      pts.push({ lng: center.lng + (radius / R) * (180 / Math.PI) * Math.sin((angle * Math.PI) / 180) / cosLat, lat: center.lat + (radius / R) * (180 / Math.PI) * Math.cos((angle * Math.PI) / 180) });
    }
    return pts;
  }
  return f.points;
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
 */
export function useSaveMission() {
  return useCallback(async (): Promise<Mission | null> => {
    const projectId = useProjectStore.getState().selectedProjectId;
    if (!projectId) return null;

    const ms = useMissionStore.getState();
    const features = useDrawStore.getState().features;
    const isCorridor = ms.missionVariant === 'corridor';

    const polygon = buildPolygon(features);
    const centerline = isCorridor ? buildCenterline(features) : null;

    const params = JSON.stringify({
      altitude: ms.altitude,
      overlap_frontal: ms.overlapFrontal,
      overlap_lateral: ms.overlapLateral,
      drone_id: ms.droneId,
      altitude_mode: ms.altitudeMode,
      ...(isCorridor ? { width_left: ms.widthLeft, width_right: ms.widthRight } : {}),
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
    return created;
  }, []);
}
