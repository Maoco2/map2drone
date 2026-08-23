import { useCallback } from 'react';
import { api } from '@/shared/utils/api';
import { useDrawStore, type DrawFeature } from '@/modules/map/drawStore';
import { useMissionStore } from './planningStore';
import { useMapStore } from '@/modules/map/store';
import type { Mission } from '@/shared/types/project';
import { computeFitBounds } from '@/modules/map/fitMission';
import {
  parsePlannerParams,
  type CaptureMode,
} from '@/modules/planning/generateRequest';
import { useTurnRadiusStore } from '@/modules/planning/turnRadiusStore';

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

/**
 * Fase 17B — restore a saved mission silently:
 * - geometry goes through drawStore.loadFeatures inside runSilently
 *   (no history entries, no dirty flag),
 * - parameters and plan go through missionStore.hydrateMission (never dirty).
 * Opening/Reopening a mission therefore never marks the planner dirty.
 */
export function useMissionLoader() {
  return useCallback(async (missionId: string) => {
    try {
      const mission = await api.missions.get(missionId);

      const mt = mission.mission_type;
      const isCorridor = mt === 'linear_corridor' || mt === 'LINEAR_CORRIDOR';

      // Rebuild source features: polygon (grid) first, then corridor centerline.
      const features: DrawFeature[] = [];

      if (mission.polygon_geojson) {
        const poly = JSON.parse(mission.polygon_geojson);
        const coords = poly.coordinates?.[0];
        if (coords?.length >= 3) {
          const points = coords.slice(0, -1).map((c: number[]) => ({ lng: c[0], lat: c[1] }));
          features.push({ id: `polygon_${mission.id}`, type: 'polygon', points, completed: true });
        }
      }

      let gridResult = null;
      if (mission.grid_result_json) {
        gridResult = JSON.parse(mission.grid_result_json);
      }

      if (isCorridor) {
        const cl = resolveCenterline(mission);
        const coords = cl?.coordinates;
        if (coords && coords.length >= 2) {
          const pts = coords.map((c) => ({ lng: Number(c[0]), lat: Number(c[1]) }));
          features.push({
            id: `centerline_${mission.id}`,
            type: 'polyline',
            points: pts,
            completed: true,
          });
        }
      }

      const params: Record<string, unknown> = {};
      if (mission.parameters_json) {
        const raw = JSON.parse(mission.parameters_json);
        if (raw.drone_id !== undefined) params.droneId = raw.drone_id;
        if (raw.altitude !== undefined) params.altitude = raw.altitude;
        if (raw.overlap_frontal !== undefined) params.overlapFrontal = raw.overlap_frontal;
        if (raw.overlap_lateral !== undefined) params.overlapLateral = raw.overlap_lateral;
        if (raw.altitude_mode !== undefined) params.altitudeMode = raw.altitude_mode;
        if (raw.width_left !== undefined) params.widthLeft = raw.width_left;
        if (raw.width_right !== undefined) params.widthRight = raw.width_right;

        // Fase 17C — restore planner-only decisions (capture mode, grid
        // orientation, grid pattern, turn mode). Legacy missions fall back
        // to the historical TIME/simple defaults.
        const planner = parsePlannerParams(raw);
        params.captureMode = planner.captureMode as CaptureMode;
        params.gridRotationDeg = planner.rotationDeg;
        params.gridType = planner.gridType;
        if (planner.turnRadiusMode) {
          const tr = useTurnRadiusStore.getState();
          tr.setMode(planner.turnRadiusMode);
          if (planner.turnRadiusMode === 'MANUAL' && planner.manualTurnRadiusM != null) {
            tr.setManualRadius(planner.manualTurnRadiusM);
          }
        }
      }

      useDrawStore.getState().runSilently(() => {
        useDrawStore.getState().loadFeatures(features);
        useMissionStore.getState().hydrateMission({
          ...(gridResult !== null ? { gridResult } : {}),
          missionVariant: isCorridor ? 'corridor' : 'grid',
          ...(params as any),
        });
      });

      // Frame the restored mission.
      const ms = useMissionStore.getState();
      const bounds = computeFitBounds(
        useDrawStore.getState().features,
        ms.flightLinesGeoJSON,
        ms.corridorPolygon,
      );
      const map = useMapStore.getState().mapRef;
      if (map && bounds) {
        map.fitBounds(bounds, { padding: 80, duration: 800 });
      }
    } catch (err) {
      console.error('Failed to load mission:', err);
    }
  }, []);
}
