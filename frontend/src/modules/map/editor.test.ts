import { describe, it, expect, beforeEach } from 'vitest';
import {
  useDrawStore,
  nextId,
  isMissionGeometry,
  type DrawFeature,
} from './drawStore';
import { useMissionStore } from '@/modules/missions/planningStore';
import { expandFeaturePoints, snapToVertices, pointsBounds, unionBounds } from './featureGeometry';
import { computeFitBounds } from './fitMission';

function squarePoints(offsetLng = 0, offsetLat = 0): DrawFeature['points'] {
  return [
    { lng: -99.2 + offsetLng, lat: 19.4 + offsetLat },
    { lng: -99.1 + offsetLng, lat: 19.4 + offsetLat },
    { lng: -99.1 + offsetLng, lat: 19.5 + offsetLat },
    { lng: -99.2 + offsetLng, lat: 19.5 + offsetLat },
  ];
}

function makePolygon(offsetLng = 0): DrawFeature {
  return { id: nextId(), type: 'polygon', points: squarePoints(offsetLng), completed: true };
}

function makePolyline(): DrawFeature {
  return {
    id: nextId(),
    type: 'polyline',
    points: [
      { lng: -100.0, lat: 20.0 },
      { lng: -99.9, lat: 20.05 },
      { lng: -99.8, lat: 20.1 },
    ],
    completed: true,
  };
}

function makeMeasure(): DrawFeature {
  return {
    id: nextId(),
    type: 'measure',
    points: [
      { lng: -101.0, lat: 21.0 },
      { lng: -101.01, lat: 21.0 },
    ],
    completed: true,
  };
}

const ds = () => useDrawStore.getState();
const ms = () => useMissionStore.getState();

beforeEach(() => {
  useDrawStore.getState().resetEditor();
  useMissionStore.getState().hydrateMission({
    gridResult: null,
    droneId: '',
    altitude: 100,
    overlapFrontal: 75,
    overlapLateral: 65,
    altitudeMode: 'takeoff',
    missionVariant: 'grid',
    widthLeft: 100,
    widthRight: 100,
  });
});

describe('Fase 17B — selección y edición', () => {
  it('seleccionar una geometría activa el modo edición con vértices', () => {
    const f = makePolygon();
    ds().addFeature(f);
    ds().setSelectedFeature(f.id);
    expect(ds().selectedFeatureId).toBe(f.id);
    expect(ds().drawMode).toBe('editing');
    ds().setSelectedFeature(null);
    expect(ds().selectedFeatureId).toBeNull();
    expect(ds().drawMode).toBe('none');
  });

  it('mover un vértice actualiza la geometría fuente que consume Generate', () => {
    const f = makePolygon();
    ds().addFeature(f);
    ds().beginDrag();
    ds().moveVertex(f.id, 1, -99.15, 19.41);
    const moved = ds().features.find((x) => x.id === f.id)!;
    expect(moved.points[1]).toEqual({ lng: -99.15, lat: 19.41 });
  });

  it('insertar vértice en segmento y eliminarlo respeta mínimos (polígono >= 3, línea >= 2)', () => {
    const f = makePolygon();
    ds().addFeature(f);
    expect(ds().insertVertexOnSegment(f.id, 0, -99.15, 19.4)).toBe(true);
    expect(ds().features[0].points.length).toBe(5);
    expect(ds().selectedVertexIndex).toBe(1);

    // cannot go below minimum
    let ok = true;
    while (ok) ok = ds().removeVertex(f.id, 0);
    expect(ds().features[0].points.length).toBe(3);
    expect(ds().removeVertex(f.id, 0)).toBe(false);

    const line = makePolyline();
    ds().addFeature(line);
    ok = true;
    while (ok) ok = ds().removeVertex(line.id, 0);
    expect(ds().features.find((x) => x.id === line.id)!.points.length).toBe(2);
  });

  it('eliminar feature completa y deselecciona', () => {
    const f = makePolygon();
    ds().addFeature(f);
    ds().setSelectedFeature(f.id);
    ds().removeFeature(f.id);
    expect(ds().features.length).toBe(0);
    expect(ds().selectedFeatureId).toBeNull();
    expect(ms().dirty).toBe(true);
  });

  it('trasladar la geometría completa mantiene la forma', () => {
    const f = makePolygon();
    ds().addFeature(f);
    const before = ds().features[0].points.map((p) => ({ ...p }));
    ds().translateFeature(f.id, 0.01, -0.005);
    const after = ds().features[0].points;
    after.forEach((p, i) => {
      expect(p.lng).toBeCloseTo(before[i].lng + 0.01, 10);
      expect(p.lat).toBeCloseTo(before[i].lat - 0.005, 10);
    });
  });
});

describe('Fase 17B — undo / redo', () => {
  it('secuencia dibujo → mover → insertar → eliminar → undo ×4 → redo restaura cada estado', () => {
    const f = makePolygon();
    ds().addFeature(f); // history #1 (pre-add)
    expect(ms().dirty).toBe(true);

    ms().markSaved();
    ds().beginDrag();
    ds().moveVertex(f.id, 0, -99.25, 19.35); // history #2 (pre-move)
    ds().insertVertexOnSegment(f.id, 1, -99.05, 19.45); // history #3 (pre-insert)

    const fivePointsState = JSON.stringify(ds().features);
    ds().removeFeature(f.id); // history #4 (pre-remove)
    expect(ds().features.length).toBe(0);
    expect(ds().past.length).toBe(4);

    ds().undo(); // back to 5-point polygon (remove undone)
    expect(JSON.stringify(ds().features)).toBe(fivePointsState);
    ds().undo(); // back to moved vertex (insert undone)
    expect(ds().features[0].points[0]).toEqual({ lng: -99.25, lat: 19.35 });
    ds().undo(); // back to original square (move undone via beginDrag snapshot)
    expect(ds().features[0].points[0]).toEqual({ lng: -99.2, lat: 19.4 });
    ds().undo(); // back to pre-add (empty canvas, drawing undone)
    expect(ds().features.length).toBe(0);
    expect(ds().past.length).toBe(0);

    ds().redo(); // square back
    expect(ds().features[0].points[0]).toEqual({ lng: -99.2, lat: 19.4 });
    ds().redo(); // moved vertex back
    expect(ds().features[0].points[0]).toEqual({ lng: -99.25, lat: 19.35 });
    ds().redo(); // inserted vertex back
    expect(ds().features[0].points.length).toBe(5);
    // the original empty-canvas snapshot stays on the redo stack tail by design
    expect(ds().future.length).toBe(1);
  });

  it('el historial tiene límite y solo contiene ediciones geométricas (no parámetros de misión)', () => {
    const f = makePolygon();
    ms().setAltitude(150); // mission parameter: must NOT create geometry history
    expect(ds().past.length).toBe(0);
    for (let i = 0; i < 60; i++) {
      ds().addFeature({ ...makePolygon(), id: nextId() });
    }
    expect(ds().past.length).toBeLessThanOrEqual(50);
    void f;
  });
});

describe('Fase 17B — snap', () => {
  it('moveVertex con snap imanta a vértices de otras geometrías', () => {
    const a = makePolygon();
    ds().addFeature(a);
    const b = makePolygon(0.5);
    ds().addFeature(b);
    // vertex 0 of b is at (-98.7, 19.4); drag near a's vertex 1 (-99.1, 19.4)
    ds().beginDrag();
    ds().moveVertex(b.id, 0, -99.1000001, 19.4000001, true);
    const v = ds().features.find((x) => x.id === b.id)!.points[0];
    expect(v.lng).toBeCloseTo(-99.1, 6);
    expect(v.lat).toBeCloseTo(19.4, 6);
    expect(snapToVertices(-50, -50, [a], 0.0001)).toEqual({ lng: -50, lat: -50 });
  });

  it('snapToVertices ignora features measure', () => {
    const m = makeMeasure();
    const out = snapToVertices(m.points[0].lng, m.points[0].lat, [m], 0.001);
    expect(out).toEqual({ lng: m.points[0].lng, lat: m.points[0].lat });
  });
});

describe('Fase 17B — Measure aislado de la geometría de misión', () => {
  it('las mediciones no marcan dirty ni entran al historial de misión', () => {
    expect(isMissionGeometry(makeMeasure())).toBe(false);
    expect(isMissionGeometry(makePolygon())).toBe(true);

    const before = ms().dirty;
    ds().addFeature(makeMeasure());
    expect(ms().dirty).toBe(before); // unchanged

    const f = makePolygon();
    ds().addFeature(f);
    expect(ms().dirty).toBe(true);
    ms().markSaved();
    ds().addFeature(makeMeasure());
    expect(ms().dirty).toBe(false);

    // Save pipeline ignores measures entirely (type filter lives in useSaveMission).
    const missionCandidates = ds().features.filter(
      (x) => x.type === 'polygon' || x.type === 'rectangle' || x.type === 'circle' || x.type === 'polyline',
    );
    expect(missionCandidates.every((x) => x.type !== 'measure')).toBe(true);
  });
});

describe('Fase 17B — dirty state', () => {
  it('selección/encuadre no ensucian; edición real sí; restauración nunca', () => {
    const f = makePolygon();
    ds().addFeature(f);
    ms().markSaved();

    ds().setSelectedFeature(f.id);
    ds().setSelectedVertex(2);
    expect(ms().dirty).toBe(false);

    ds().moveVertex(f.id, 2, -99.11, 19.49);
    expect(ms().dirty).toBe(true);
    ms().markSaved();

    // silent restore (Open/Reopen path)
    ds().runSilently(() => {
      ds().loadFeatures([makePolygon(1)]);
    });
    expect(ms().dirty).toBe(false);
    expect(ds().past.length).toBe(0); // no history pollution from restore
  });
});

describe('Fase 17B — reopen exacto', () => {
  it('loadFeatures restaura la geometría guardada byte a byte (polígono y centro corredor)', () => {
    const poly = makePolygon(2);
    const line = makePolyline();
    const saved = [poly, line];

    ds().loadFeatures(saved);
    expect(ds().features.map((f) => ({ id: f.id, type: f.type }))).toEqual(
      saved.map((f) => ({ id: f.id, type: f.type })),
    );
    expect(ds().features[0].points).toEqual(poly.points);
    expect(ds().features[1].points).toEqual(line.points);
    expect(ds().past.length).toBe(0);
    expect(ds().future.length).toBe(0);
  });
});

describe('Fase 17B — corredor: centro editable, derivados intactos', () => {
  it('editar el centro no toca el polígono fuente y viceversa', () => {
    const poly = makePolygon();
    const line = makePolyline();
    ds().addFeature(poly);
    ds().addFeature(line);
    ms().hydrateMission({ missionVariant: 'corridor' });

    const polyBefore = JSON.stringify(ds().features.find((x) => x.id === poly.id));
    ds().moveVertex(line.id, 1, -99.7, 20.08);
    expect(JSON.stringify(ds().features.find((x) => x.id === poly.id))).toBe(polyBefore);

    const lineBefore = JSON.stringify(ds().features.find((x) => x.id === line.id));
    ds().moveVertex(poly.id, 0, -99.21, 19.39);
    expect(JSON.stringify(ds().features.find((x) => x.id === line.id))).toBe(lineBefore);

    // switching variant back must not mutate any geometry
    ms().hydrateMission({ missionVariant: 'grid' });
    expect(JSON.stringify(ds().features.find((x) => x.id === line.id))).toBe(lineBefore);
  });
});

describe('Fase 17B — Fit Mission bounds', () => {
  it('sin resultado encuadra solo la fuente; con resultado une fuente ∪ líneas ∪ corredor', () => {
    const poly = makePolygon();
    const feats = [poly];
    const sourceOnly = computeFitBounds(feats, null, null);
    expect(sourceOnly).toEqual(pointsBounds(poly.points));

    const linesFC: GeoJSON.FeatureCollection = {
      type: 'FeatureCollection',
      features: [
        {
          type: 'Feature',
          geometry: {
            type: 'LineString',
            coordinates: [
              [-99.05, 19.42],
              [-98.95, 19.44],
            ],
          },
          properties: { type: 'scan' },
        },
      ],
    };
    const corridor: GeoJSON.Polygon = {
      type: 'Polygon',
      coordinates: [
        [
          [-99.3, 19.3],
          [-99.28, 19.3],
          [-99.28, 19.32],
          [-99.3, 19.32],
          [-99.3, 19.3],
        ],
      ],
    };
    const combined = computeFitBounds(feats, linesFC, corridor)!;
    let expected = unionBounds(pointsBounds(poly.points), pointsBounds([{ lng: -99.05, lat: 19.42 }, { lng: -98.95, lat: 19.44 }]));
    expected = unionBounds(expected, pointsBounds(corridor.coordinates[0].map(([lng, lat]) => ({ lng, lat }))));
    expect(combined).toEqual(expected);
    expect(combined![1][0]).toBeGreaterThan(sourceOnly![1][0]); // extends east past source
    expect(combined![0][1]).toBeLessThan(sourceOnly![0][1]); // extends south into corridor
  });
});

describe('Fase 17B — inspección de waypoints', () => {
  it('los waypoints exponen lat/lon, altitud, heading y curve_size_m para el popup (solo lectura)', () => {
    const gridResult = {
      waypoints: [
        { latitude: 19.4, longitude: -99.1, altitude: 120, heading: 90, speed: 8, curve_size_m: 12.5, action_type: 1, action_param: 1 },
        { latitude: 19.41, longitude: -99.1, altitude: 120, heading: 0 },
      ],
      total_distance: 1000,
      estimated_time_sec: 300,
      photo_count: 10,
      battery_count: 1,
      gsd: 2.5,
      footprint_width: 100,
      footprint_height: 80,
      line_spacing: 40,
      photo_spacing: 30,
      recommended_speed_ms: 8,
    } as any;

    ms().hydrateMission({ gridResult });
    const wpProps = ms().flightLinesGeoJSON!.features
      .filter((f) => f.properties?.type === 'waypoint')
      .map((f) => f.properties);

    expect(wpProps.length).toBe(2);
    expect(wpProps[0]).toMatchObject({
      index: 1,
      altitude: 120,
      heading: 90,
      speed: 8,
      curve_size_m: 12.5,
      action_type: 1,
    });
    expect(wpProps[1]?.curve_size_m ?? null).toBeNull();
    // hydration never dirties
    expect(ms().dirty).toBe(false);
  });
});

describe('Fase 17B — conversión rect/círculo → polígono', () => {
  it('convertir es reversible con undo y preserva el contorno', () => {
    const rect: DrawFeature = {
      id: nextId(),
      type: 'rectangle',
      points: [
        { lng: -99.2, lat: 19.4 },
        { lng: -99.1, lat: 19.5 },
      ],
      completed: true,
    };
    ds().addFeature(rect);
    expect(ds().convertToPolygon(rect.id)).toBe(true);
    const converted = ds().features.find((x) => x.id === rect.id)!;
    expect(converted.type).toBe('polygon');
    expect(converted.points.length).toBe(4);

    ds().undo();
    const reverted = ds().features.find((x) => x.id === rect.id)!;
    expect(reverted.type).toBe('rectangle');

    const circle: DrawFeature = {
      id: nextId(),
      type: 'circle',
      points: [
        { lng: -99.15, lat: 19.45 },
        { lng: -99.14, lat: 19.45 },
      ],
      completed: true,
    };
    ds().addFeature(circle);
    expect(ds().convertToPolygon(circle.id)).toBe(true);
    expect(expandFeaturePoints(circle).length).toBe(36);
  });
});

it('restores the planned Home, invalidates a moved start and clears it on a new mission', () => {
  const result = {
    waypoints: [],
    turn_radius_result: { fly_route: { profile: 'lito-tangent-v1', home_latitude: 37, home_longitude: -6 } },
  } as unknown as NonNullable<ReturnType<typeof ms>['gridResult']>;
  ms().hydrateMission({ gridResult: result });
  expect(ms().home).toEqual({ lat: 37, lng: -6 });
  ms().setPickingHome(true);
  ms().setHome({ lat: 37.001, lng: -6 });
  expect(ms().pickingHome).toBe(false);
  expect(ms().resultStale).toBe(true);
  ms().clear();
  expect(ms().home).toBeNull();
  expect(ms().flyTurns).toBe(false);
});
