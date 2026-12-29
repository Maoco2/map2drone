import { create } from 'zustand';
import type { GridResult } from '@/shared/types/project';

export const defaults = {
  polygon: true, coverage: false, lines: true, turns: true, estimate: false, home: true, approach: false,
  points: true, numbers: false, heights: false, photos: false, controls: true,
};
export const useDisplay = create<typeof defaults>(() => defaults);

// Independent map overlay. Never modify the mission geometry or exported points.
export function guideLines(r?: GridResult | null): GeoJSON.FeatureCollection {
  const features: GeoJSON.Feature[] = [];
  const route = r?.turn_radius_result?.fly_route;
  const pts = r?.waypoints.map(p => [p.longitude, p.latitude]) ?? [];
  if (!route || pts.length < 2) return { type: 'FeatureCollection', features };
  function line(kind: string, coordinates: number[][]) {
    features.push({ type: 'Feature', properties: { kind }, geometry: { type: 'LineString', coordinates } });
  }
  if (route.home_longitude != null && route.home_latitude != null) {
    const home = [route.home_longitude, route.home_latitude];
    line('out', [home, pts[0]]);
    line('back', [pts[pts.length - 1], home]);
  }
  if (route.cross) {
    const {start_index, end_index} = route.cross;
    line('transition', pts.slice(start_index, end_index + 1));
  }
  if (route.guard_distance_m) for (const t of r?.turn_radius_result?.turns ?? []) {
    const i = Number(t.metadata.start_index);
    const j = Number(t.metadata.end_index);
    if (j !== i + 1 || !pts[i-1] || !pts[j+1]) continue;
    const [a,b,c,d] = [pts[i-1],pts[i],pts[j],pts[j+1]];
    const mid = b.map((x,k) => (x + c[k]) / 2);
    const curve = (u: number[], v: number[], z: number[]) => Array.from({length: 17}, (_, n) => {
      const s = n / 16;
      return u.map((x,k) => (1-s)**2*x + 2*(1-s)*s*v[k] + s*s*z[k]);
    });
    line('estimate', [...curve(a,b,mid), ...curve(mid,c,d).slice(1)]);
  }
  return { type: 'FeatureCollection', features };
}

/** Approximate flat-ground photo frames, only where the engine supplied triggers. */
export function photoFrames(r?: GridResult | null): GeoJSON.FeatureCollection {
  const features: GeoJSON.Feature[] = [];
  if (r && r.footprint_width > 0 && r.footprint_height > 0) {
    for (const p of r.photo_points ?? []) {
      if (!p.capture || !Number.isFinite(p.heading_deg) || Math.abs(p.latitude)>89) continue;
      const h = p.heading_deg*Math.PI/180;
      const ring = [[-1,-1],[1,-1],[1,1],[-1,1],[-1,-1]].map(([a,b])=>{
        const x = a*r.footprint_width/2, y = b*r.footprint_height/2;
        return [p.longitude+(x*Math.cos(h)+y*Math.sin(h))/(111320*Math.cos(p.latitude*Math.PI/180)),
          p.latitude+(y*Math.cos(h)-x*Math.sin(h))/111320];
      });
      features.push({type:'Feature',properties:{},geometry:{type:'Polygon',coordinates:[ring]}});
    }
  }
  return {type:'FeatureCollection',features};
}
