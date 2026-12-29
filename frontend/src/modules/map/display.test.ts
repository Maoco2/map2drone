import { expect, test } from 'vitest';
import { guideLines, photoFrames } from './display';
import type { GridResult } from '@/shared/types/project';

test('Las guías no alteran los puntos ni el perfil de giro', () => {
  const plan = { waypoints: [[0,0],[1,0],[1,1],[0,1]].map(([longitude,latitude])=>({longitude,latitude})),
    turn_radius_result: {fly_route:{guard_distance_m:19,home_latitude:0,home_longitude:0},
      turns:[{metadata:{start_index:1,end_index:2}}]} } as unknown as GridResult;
  const before = JSON.stringify(plan);
  expect(guideLines(plan).features.map(f=>f.properties?.kind)).toEqual(['out','back','estimate']);
  expect(photoFrames(plan).features).toHaveLength(0);
  expect(JSON.stringify(plan)).toBe(before);
});

test('Solo las capturas activas tienen huella', () => {
  const plan = { footprint_width:100, footprint_height:80, photo_points:[false,true].map(capture=>({
    capture,latitude:3,longitude:-76,heading_deg:90
  })) } as unknown as GridResult;
  expect(photoFrames(plan).features).toHaveLength(1);
});

test('El enlace cruzado incluye las alturas intermedias como posiciones sin cambiar el plan', () => {
  const plan = { waypoints: [1,2,3,4,5].map(latitude=>({latitude,longitude:-76})),
    turn_radius_result: {fly_route:{cross:{start_index:1,end_index:3}}} } as unknown as GridResult;
  expect(guideLines(plan).features[0].geometry).toEqual({
    type:'LineString',coordinates:[[-76,2],[-76,3],[-76,4]]
  });
});
