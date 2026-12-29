import { Source, Layer } from 'react-map-gl/maplibre';
import type { LayerProps } from 'react-map-gl/maplibre';
import { useDisplay } from './display';
import { useDrawStore } from './drawStore';
import { expandFeaturePoints, type LngLat } from './featureGeometry';
import { useMemo } from 'react';

const polygonOnly = ['match', ['get', 'type'], ['polygon', 'rectangle', 'circle'], true, false] as any;

const fillLayer: LayerProps = {
  id: 'draw-fill',
  type: 'fill',
  filter: polygonOnly,
  paint: {
    'fill-color': '#4f8cff',
    'fill-opacity': 0.15,
  },
};

const outlineLayer: LayerProps = {
  id: 'draw-outline',
  type: 'line',
  filter: polygonOnly,
  paint: {
    'line-color': '#4f8cff',
    'line-width': 3,
    'line-opacity': 1,
  },
};

const outlineSelectedLayer: LayerProps = {
  id: 'draw-outline-selected',
  type: 'line',
  filter: ['all', polygonOnly, ['==', ['get', 'id'], ['literal', '__none__']]] as any,
  paint: {
    'line-color': '#00e5ff',
    'line-width': 5,
    'line-opacity': 0.95,
  },
};

const polylineLayer: LayerProps = {
  id: 'draw-polyline',
  type: 'line',
  filter: ['==', ['get', 'type'], 'polyline'],
  paint: {
    'line-color': '#e53935',
    'line-width': 3,
    'line-opacity': 0.9,
  },
};

const polylineSelectedLayer: LayerProps = {
  id: 'draw-polyline-selected',
  type: 'line',
  filter: ['all', ['==', ['get', 'type'], 'polyline'], ['==', ['get', 'id'], ['literal', '__none__']]] as any,
  paint: {
    'line-color': '#00e5ff',
    'line-width': 5,
    'line-opacity': 0.95,
  },
};

const measureLayer: LayerProps = {
  id: 'draw-measure',
  type: 'line',
  filter: ['==', ['get', 'type'], 'measure'],
  paint: {
    'line-color': '#26c6da',
    'line-width': 2,
    'line-dasharray': [2, 1.5],
    'line-opacity': 0.9,
  },
};

const tempPointLayer: LayerProps = {
  id: 'draw-temp-points',
  type: 'circle',
  filter: ['==', ['get', 'type'], 'vertex'],
  paint: {
    'circle-radius': 4,
    'circle-color': '#4f8cff',
    'circle-stroke-width': 1.5,
    'circle-stroke-color': '#ffffff',
  },
};

const editVertexHandleLayer: LayerProps = {
  id: 'edit-vertices',
  type: 'circle',
  filter: ['==', ['get', 'kind'], 'vertex_handle'],
  paint: {
    'circle-radius': [
      'case',
      ['==', ['get', 'vidx'], ['literal', -2]],
      8,
      6,
    ] as any,
    'circle-color': ['case', ['==', ['get', 'vidx'], ['literal', -2]], '#00e5ff', '#ffffff'] as any,
    'circle-stroke-color': '#2979ff',
    'circle-stroke-width': 2.5,
    'circle-stroke-opacity': 1,
  },
};

const editMidpointLayer: LayerProps = {
  id: 'edit-midpoints',
  type: 'circle',
  filter: ['==', ['get', 'kind'], 'midpoint'],
  paint: {
    'circle-radius': 4,
    'circle-color': '#2979ff',
    'circle-stroke-color': '#ffffff',
    'circle-stroke-width': 1.5,
    'circle-opacity': 0.85,
  },
};

const MIDPOINT_MAX_VERTICES = 200;

function featureGeometry(f: NonNullable<ReturnType<typeof useDrawStore.getState>['features'][number]>): GeoJSON.Geometry | null {
  const pts: LngLat[] =
    f.type === 'rectangle' || f.type === 'circle' ? expandFeaturePoints(f) : f.points;
  if (f.type === 'polyline' || f.type === 'measure') {
    if (pts.length < 2) return null;
    return { type: 'LineString', coordinates: pts.map((p) => [p.lng, p.lat]) };
  }
  if (pts.length < 3) return null;
  const coords = pts.map((p) => [p.lng, p.lat]);
  coords.push([pts[0].lng, pts[0].lat]);
  return { type: 'Polygon', coordinates: [coords] };
}

function featuresToGeoJSON(
  features: import('./drawStore').DrawFeature[],
  currentFeature: import('./drawStore').DrawFeature | null,
): GeoJSON.FeatureCollection {
  const fc: GeoJSON.FeatureCollection = { type: 'FeatureCollection', features: [] };

  for (const f of features) {
    if (!f.completed || f.points.length < 2) continue;
    const geometry = featureGeometry(f);
    if (geometry) {
      fc.features.push({
        type: 'Feature',
        id: f.id,
        geometry,
        properties: { type: f.type, id: f.id },
      });
    }
  }

  if (currentFeature && !currentFeature.completed) {
    const c = currentFeature;
    const geometry = featureGeometry({ ...c, points: c.points } as any);
    if (geometry && (c.type !== 'polygon' || c.points.length >= 3)) {
      fc.features.push({
        type: 'Feature',
        id: 'temp',
        geometry,
        properties: { type: c.type === 'measure' ? 'measure' : c.type, temp: true },
      });
    }
    for (const pt of c.points) {
      fc.features.push({
        type: 'Feature',
        id: `v_${pt.lng}_${pt.lat}`,
        geometry: { type: 'Point', coordinates: [pt.lng, pt.lat] },
        properties: { type: 'vertex' },
      });
    }
  }

  return fc;
}

function selectedToEditGeoJSON(
  feature: import('./drawStore').DrawFeature | undefined,
  selectedVertexIndex: number | null,
): GeoJSON.FeatureCollection {
  const fc: GeoJSON.FeatureCollection = { type: 'FeatureCollection', features: [] };
  if (!feature || !feature.completed) return fc;

  const pts = feature.points;

  pts.forEach((pt, idx) => {
    fc.features.push({
      type: 'Feature',
      id: `h_${idx}`,
      geometry: { type: 'Point', coordinates: [pt.lng, pt.lat] },
      properties: { kind: 'vertex_handle', fid: feature.id, vidx: idx, selected: idx === selectedVertexIndex ? 1 : 0 },
    });
  });

  if (pts.length <= MIDPOINT_MAX_VERTICES) {
    const segmentCount = feature.type === 'polyline' ? pts.length - 1 : pts.length;
    for (let i = 0; i < segmentCount; i++) {
      const a = pts[i];
      const b = pts[(i + 1) % pts.length];
      fc.features.push({
        type: 'Feature',
        id: `m_${i}`,
        geometry: {
          type: 'Point',
          coordinates: [(a.lng + b.lng) / 2, (a.lat + b.lat) / 2],
        },
        properties: { kind: 'midpoint', fid: feature.id, segIdx: i },
      });
    }
  }

  return fc;
}

export default function DrawLayers() {
  const visible = useDisplay(s => s.polygon);
  const features = useDrawStore((s) => s.features);
  const currentFeature = useDrawStore((s) => s.currentFeature);
  const selectedFeatureId = useDrawStore((s) => s.selectedFeatureId);
  const selectedVertexIndex = useDrawStore((s) => s.selectedVertexIndex);

  const geoJSON = useMemo(
    () => featuresToGeoJSON(features, currentFeature),
    [features, currentFeature],
  );

  const editGeoJSON = useMemo(() => {
    const feature = features.find((f) => f.id === selectedFeatureId);
    return selectedToEditGeoJSON(feature, selectedVertexIndex);
  }, [features, selectedFeatureId, selectedVertexIndex]);

  const selectedFilterExpr = ['==', ['get', 'id'], ['literal', selectedFeatureId ?? '__none__']];
  const selectedOutline = {
    ...outlineSelectedLayer,
    filter: ['all', polygonOnly, selectedFilterExpr],
  } as any;
  const selectedPolyline = {
    ...polylineSelectedLayer,
    filter: ['all', ['==', ['get', 'type'], 'polyline'], selectedFilterExpr],
  } as any;

  const vertexPaintSelected = {
    ...editVertexHandleLayer,
    paint: {
      ...(editVertexHandleLayer as any).paint,
      'circle-color': [
        'case',
        ['==', ['get', 'vidx'], ['literal', selectedVertexIndex ?? -1]],
        '#00e5ff',
        '#ffffff',
      ],
    },
  } as any;

  return (
    <>
      <Source id="draw" type="geojson" data={geoJSON}>
        {(visible || currentFeature) && <Layer {...fillLayer} />}
        {(visible || currentFeature) && <Layer {...outlineLayer} />}
        {(visible || currentFeature) && <Layer {...selectedOutline} />}
        <Layer {...polylineLayer} />
        <Layer {...selectedPolyline} />
        <Layer {...measureLayer} />
        <Layer {...tempPointLayer} />
      </Source>
      {selectedFeatureId && (
        <Source id="draw-edit" type="geojson" data={editGeoJSON}>
          <Layer {...editMidpointLayer} />
          <Layer {...vertexPaintSelected} />
        </Source>
      )}
    </>
  );
}
