import { useMapStore } from './store';
import { useMissionStore } from '@/modules/missions/planningStore';
import { useDrawStore, type DrawFeature } from './drawStore';
import { pointsBounds, unionBounds, type Bounds } from './featureGeometry';

/**
 * Fase 17B — frame the mission on the map.
 * With a generated plan: fits source geometry ∪ result (lines, corridor).
 * Without one: fits the source geometry only.
 */
export function computeFitBounds(
  features: DrawFeature[],
  flightLinesGeoJSON: GeoJSON.FeatureCollection | null,
  corridorPolygon: GeoJSON.Polygon | null,
): Bounds | null {
  const boundsList: Bounds[] = [];

  for (const f of features) {
    if (!f.completed || f.points.length < 2) continue;
    const b = pointsBounds(f.points);
    if (b) boundsList.push(b);
  }

  if (flightLinesGeoJSON?.features?.length) {
    const allCoords: { lng: number; lat: number }[] = [];
    for (const feat of flightLinesGeoJSON.features) {
      const geom = feat.geometry;
      if (geom.type === 'Point') {
        allCoords.push({ lng: geom.coordinates[0], lat: geom.coordinates[1] });
      } else if (geom.type === 'LineString') {
        for (const c of geom.coordinates) allCoords.push({ lng: c[0], lat: c[1] });
      } else if (geom.type === 'MultiLineString') {
        for (const line of geom.coordinates) {
          for (const c of line) allCoords.push({ lng: c[0], lat: c[1] });
        }
      }
    }
    const b = pointsBounds(allCoords);
    if (b) boundsList.push(b);
  }

  if (corridorPolygon?.coordinates?.[0]) {
    const ring = corridorPolygon.coordinates[0].map((c) => ({ lng: c[0], lat: c[1] }));
    const b = pointsBounds(ring);
    if (b) boundsList.push(b);
  }

  return boundsList.reduce((acc, b) => unionBounds(acc, b), null as Bounds | null);
}

export default function fitMission() {
  const ms = useMissionStore.getState();
  const drawFeatures = useDrawStore.getState().features;
  const bounds = computeFitBounds(drawFeatures, ms.flightLinesGeoJSON, ms.corridorPolygon);
  if (!bounds) return false;
  const map = useMapStore.getState().mapRef;
  if (!map) return false;
  map.fitBounds(bounds, { padding: 80, duration: 800 });
  return true;
}
