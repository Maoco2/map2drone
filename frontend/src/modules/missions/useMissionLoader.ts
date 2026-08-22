import { useCallback } from 'react';
import { api } from '@/shared/utils/api';
import { useDrawStore } from '@/modules/map/drawStore';
import { useMissionStore } from './planningStore';
import { useMapStore } from '@/modules/map/store';
import { useMissionListStore } from './missionListStore';
import type { Mission } from '@/shared/types/project';

/** Fase 15B — resolve a corridor centerline: new column first, legacy fallback. */
function resolveCenterline(mission: Mission): { coordinates: number[][] } | null {
  if (mission.centerline_geojson) {
    try {
      const cl = JSON.parse(mission.centerline_geojson);
      if (cl?.type === 'LineString') return cl;
    } catch {
      /* ignore */
    }
  }
  if (mission.grid_result_json) {
    try {
      const blob = JSON.parse(mission.grid_result_json);
      const cl = blob?.geometry?.centerline_geojson ?? blob?.centerline_geojson;
      if (cl?.type === 'LineString') return cl;
    } catch {
      /* ignore */
    }
  }
  return null;
}

export function useMissionLoader() {
  const setGridResult = useMissionStore((s) => s.setGridResult);
  const setDroneId = useMissionStore((s) => s.setDroneId);
  const setAltitude = useMissionStore((s) => s.setAltitude);
  const setOverlapFrontal = useMissionStore((s) => s.setOverlapFrontal);
  const setOverlapLateral = useMissionStore((s) => s.setOverlapLateral);
  const setAltitudeMode = useMissionStore((s) => s.setAltitudeMode);
  const setMissionVariant = useMissionStore((s) => s.setMissionVariant);
  const setWidthLeft = useMissionStore((s) => s.setWidthLeft);
  const setWidthRight = useMissionStore((s) => s.setWidthRight);
  const markSaved = useMissionStore((s) => s.markSaved);

  return useCallback(async (missionId: string) => {
    try {
      const mission = await api.missions.get(missionId);

      const mt = mission.mission_type;
      const isCorridor = mt === 'linear_corridor' || mt === 'LINEAR_CORRIDOR';
      setMissionVariant(isCorridor ? 'corridor' : 'grid');

      // Restore the original polygon (grid) or derived corridor polygon.
      if (mission.polygon_geojson) {
        const poly = JSON.parse(mission.polygon_geojson);
        const coords = poly.coordinates?.[0];
        if (coords?.length >= 3) {
          const points = coords.slice(0, -1).map((c: number[]) => ({ lng: c[0], lat: c[1] }));
          useDrawStore.getState().clearAll();
          const id = `draw_${Date.now()}`;
          useDrawStore.getState().addFeature({ id, type: 'polygon', points, completed: true });
          const map = useMapStore.getState().mapRef;
          if (map) {
            let minLng = Infinity, maxLng = -Infinity, minLat = Infinity, maxLat = -Infinity;
            for (const pt of points) {
              if (pt.lng < minLng) minLng = pt.lng;
              if (pt.lng > maxLng) maxLng = pt.lng;
              if (pt.lat < minLat) minLat = pt.lat;
              if (pt.lat > maxLat) maxLat = pt.lat;
            }
            if (isFinite(minLng)) {
              map.fitBounds([[minLng, minLat], [maxLng, maxLat]], { padding: 80, duration: 800 });
            }
          }
        }
      }

      // Fase 15B — restore the editable corridor centerline explicitly.
      if (isCorridor) {
        const cl = resolveCenterline(mission);
        const coords = cl?.coordinates;
        if (coords && coords.length >= 2) {
          const pts = coords.map((c) => ({ lng: Number(c[0]), lat: Number(c[1]) }));
          const drawStore = useDrawStore.getState();
          for (const f of drawStore.features) {
            if (f.type === 'polyline') drawStore.removeFeature(f.id);
          }
          drawStore.addFeature({ id: `centerline_${mission.id}`, type: 'polyline', points: pts, completed: true });
        }
      }

      // Restore parameters.
      if (mission.parameters_json) {
        const params = JSON.parse(mission.parameters_json);
        if (params.drone_id) setDroneId(params.drone_id);
        if (params.altitude) setAltitude(params.altitude);
        if (params.overlap_frontal) setOverlapFrontal(params.overlap_frontal);
        if (params.overlap_lateral) setOverlapLateral(params.overlap_lateral);
        if (params.altitude_mode) setAltitudeMode(params.altitude_mode);
        if (params.width_left) setWidthLeft(params.width_left);
        if (params.width_right) setWidthRight(params.width_right);
      }

      // Restore the generated plan.
      if (mission.grid_result_json) {
        const grid = JSON.parse(mission.grid_result_json);
        setGridResult(grid);
      }
      markSaved();
    } catch (err) {
      console.error('Failed to load mission:', err);
    }
  }, [setGridResult, setDroneId, setAltitude, setOverlapFrontal, setOverlapLateral, setAltitudeMode, setMissionVariant, setWidthLeft, setWidthRight, markSaved]);
}
