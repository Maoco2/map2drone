import type { DrawFeature } from './drawStore';

export interface LngLat {
  lng: number;
  lat: number;
}

const EARTH_RADIUS_M = 6371000;

function circlePoints(center: LngLat, edge: LngLat): LngLat[] {
  const dLat = ((edge.lat - center.lat) * Math.PI) / 180;
  const dLon = ((edge.lng - center.lng) * Math.PI) / 180;
  const a =
    Math.sin(dLat / 2) ** 2 +
    Math.cos((center.lat * Math.PI) / 180) *
      Math.cos((edge.lat * Math.PI) / 180) *
      Math.sin(dLon / 2) ** 2;
  const radius = EARTH_RADIUS_M * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
  const cosLat = Math.cos((center.lat * Math.PI) / 180);
  const pts: LngLat[] = [];
  for (let angle = 0; angle < 360; angle += 10) {
    const rad = (angle * Math.PI) / 180;
    pts.push({
      lng: center.lng + ((radius / EARTH_RADIUS_M) * (180 / Math.PI) * Math.sin(rad)) / cosLat,
      lat: center.lat + (radius / EARTH_RADIUS_M) * (180 / Math.PI) * Math.cos(rad),
    });
  }
  return pts;
}

function rectanglePoints(p1: LngLat, p2: LngLat): LngLat[] {
  return [
    { lng: p1.lng, lat: p1.lat },
    { lng: p2.lng, lat: p1.lat },
    { lng: p2.lng, lat: p2.lat },
    { lng: p1.lng, lat: p2.lat },
  ];
}

export function expandFeaturePoints(feature: DrawFeature): LngLat[] {
  if (feature.type === 'rectangle' && feature.points.length >= 2) {
    return rectanglePoints(feature.points[0], feature.points[1]);
  }
  if (feature.type === 'circle' && feature.points.length >= 2) {
    return circlePoints(feature.points[0], feature.points[1]);
  }
  return feature.points;
}

export function polygonAreaM2(points: LngLat[]): number {
  if (points.length < 3) return 0;
  const lats = points.map((p) => p.lat);
  const lngs = points.map((p) => p.lng);
  const centerLat = (Math.min(...lats) + Math.max(...lats)) / 2;
  const degToM = 111320;
  const cosLat = Math.cos((centerLat * Math.PI) / 180);
  const pts = points.map((p) => ({
    x: (p.lng - (Math.min(...lngs) + Math.max(...lngs)) / 2) * degToM * cosLat,
    y: (p.lat - centerLat) * degToM,
  }));
  let area = 0;
  const n = pts.length;
  for (let i = 0; i < n; i++) {
    const j = (i + 1) % n;
    area += pts[i].x * pts[j].y - pts[j].x * pts[i].y;
  }
  return Math.abs(area) / 2;
}

export type Bounds = [[number, number], [number, number]];

export function pointsBounds(points: LngLat[]): Bounds | null {
  let minLng = Infinity;
  let maxLng = -Infinity;
  let minLat = Infinity;
  let maxLat = -Infinity;
  for (const pt of points) {
    if (pt.lng < minLng) minLng = pt.lng;
    if (pt.lng > maxLng) maxLng = pt.lng;
    if (pt.lat < minLat) minLat = pt.lat;
    if (pt.lat > maxLat) maxLat = pt.lat;
  }
  if (!isFinite(minLng) || !isFinite(minLat)) return null;
  return [
    [minLng, minLat],
    [maxLng, maxLat],
  ];
}

export function unionBounds(a: Bounds | null, b: Bounds | null): Bounds | null {
  if (!a) return b;
  if (!b) return a;
  return [
    [Math.min(a[0][0], b[0][0]), Math.min(a[0][1], b[0][1])],
    [Math.max(a[1][0], b[1][0]), Math.max(a[1][1], b[1][1])],
  ];
}

export function snapToVertices(
  lng: number,
  lat: number,
  features: DrawFeature[],
  toleranceDeg: number,
): LngLat {
  for (const feat of features) {
    if (!feat.completed || feat.type === 'measure') continue;
    for (const pt of feat.points) {
      if (Math.abs(pt.lat - lat) < toleranceDeg && Math.abs(pt.lng - lng) < toleranceDeg) {
        return { lng: pt.lng, lat: pt.lat };
      }
    }
  }
  return { lng, lat };
}
