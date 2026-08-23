import { create } from 'zustand';
import { useMissionStore } from '@/modules/missions/planningStore';
import { expandFeaturePoints, snapToVertices, type LngLat } from './featureGeometry';

export interface DrawPoint {
  id?: string;
  lng: number;
  lat: number;
}

export type DrawFeatureType = 'polygon' | 'rectangle' | 'circle' | 'polyline' | 'measure';

export interface DrawFeature {
  id: string;
  type: DrawFeatureType;
  points: DrawPoint[];
  properties?: Record<string, any>;
  completed: boolean;
}

type HistoryEntry = { features: DrawFeature[] };

const HISTORY_LIMIT = 50;

export function isMissionGeometry(f: DrawFeature): boolean {
  return f.type !== 'measure';
}

export function minVerticesFor(type: DrawFeatureType): number {
  return type === 'polyline' ? 2 : 3;
}

interface DrawStore {
  features: DrawFeature[];
  currentFeature: DrawFeature | null;
  drawMode: 'none' | 'drawing' | 'editing';
  snapEnabled: boolean;
  selectedFeatureId: string | null;
  selectedVertexIndex: number | null;

  past: HistoryEntry[];
  future: HistoryEntry[];

  addFeature: (feature: DrawFeature) => void;
  removeFeature: (id: string) => void;
  setCurrentFeature: (feature: DrawFeature | null) => void;
  setDrawMode: (mode: 'none' | 'drawing' | 'editing') => void;
  toggleSnap: () => void;
  setSelectedFeature: (id: string | null) => void;
  setSelectedVertex: (index: number | null) => void;

  beginDrag: () => void;
  moveVertex: (featureId: string, index: number, lng: number, lat: number, useSnap?: boolean) => void;
  setFeaturePoints: (featureId: string, points: DrawPoint[]) => void;
  insertVertexOnSegment: (featureId: string, afterIndex: number, lng: number, lat: number) => boolean;
  removeVertex: (featureId: string, index: number) => boolean;
  translateFeature: (featureId: string, dLng: number, dLat: number) => void;
  convertToPolygon: (featureId: string) => boolean;

  undo: () => void;
  redo: () => void;

  clearAll: () => void;
  resetEditor: () => void;
  loadFeatures: (features: DrawFeature[]) => void;
  runSilently: (fn: () => void) => void;

  toGeoJSON: () => GeoJSON.FeatureCollection;
}

let featureCounter = 0;
function nextId() {
  featureCounter += 1;
  return `draw_${featureCounter}`;
}

let silentDepth = 0;

function cloneFeatures(features: DrawFeature[]): DrawFeature[] {
  return features.map((f) => ({ ...f, points: f.points.map((p) => ({ ...p })) }));
}

function findFeature(features: DrawFeature[], id: string | null): DrawFeature | undefined {
  if (!id) return undefined;
  return features.find((f) => f.id === id);
}

function notifyGeometryChanged(featureId: string | null) {
  if (silentDepth > 0) return;
  const store = useDrawStore.getState();
  const feature = findFeature(store.features, featureId);
  if (!feature || !isMissionGeometry(feature)) return;
  useMissionStore.getState().noteGeometryChanged();
}

export const useDrawStore = create<DrawStore>((set, get) => {
  const pushHistory = () => {
    if (silentDepth > 0) return;
    set((s) => ({
      past: [...s.past.slice(-HISTORY_LIMIT + 1), { features: cloneFeatures(s.features) }],
      future: [],
    }));
  };

  const withFeaturePoints = (
    featureId: string,
    mutator: (points: DrawPoint[], feature: DrawFeature) => DrawPoint[] | null,
    options: { history?: boolean } = {},
  ): boolean => {
    const state = get();
    const feature = findFeature(state.features, featureId);
    if (!feature) return false;
    const next = mutator(feature.points, feature);
    if (!next) return false;
    if (options.history !== false) pushHistory();
    set((s) => ({
      features: s.features.map((f) => (f.id === featureId ? { ...f, points: next } : f)),
    }));
    notifyGeometryChanged(featureId);
    return true;
  };

  return {
    features: [],
    currentFeature: null,
    drawMode: 'none',
    snapEnabled: false,
    selectedFeatureId: null,
    selectedVertexIndex: null,
    past: [],
    future: [],

    addFeature: (feature) => {
      pushHistory();
      set((s) => ({ features: [...s.features, feature] }));
      if (feature.completed && isMissionGeometry(feature)) {
        notifyGeometryChanged(feature.id);
      }
    },

    removeFeature: (id) => {
      const feature = findFeature(get().features, id);
      if (!feature) return;
      pushHistory();
      set((s) => ({
        features: s.features.filter((f) => f.id !== id),
        selectedFeatureId: s.selectedFeatureId === id ? null : s.selectedFeatureId,
        selectedVertexIndex: s.selectedFeatureId === id ? null : s.selectedVertexIndex,
        drawMode: s.selectedFeatureId === id ? 'none' : s.drawMode,
      }));
      if (isMissionGeometry(feature)) notifyGeometryChanged(id);
    },

    setCurrentFeature: (feature) => set({ currentFeature: feature }),

    setDrawMode: (mode) => set({ drawMode: mode }),

    toggleSnap: () => set((s) => ({ snapEnabled: !s.snapEnabled })),

    setSelectedFeature: (id) =>
      set({ selectedFeatureId: id, selectedVertexIndex: null, drawMode: id ? 'editing' : 'none' }),

    setSelectedVertex: (index) => set({ selectedVertexIndex: index }),

    beginDrag: () => pushHistory(),

    moveVertex: (featureId, index, lng, lat, useSnap = false) => {
      let finalLng = lng;
      let finalLat = lat;
      if (useSnap && silentDepth === 0) {
        const others = get().features.filter((f) => f.id !== featureId);
        const snapped = snapToVertices(lng, lat, others, 0.0001);
        finalLng = snapped.lng;
        finalLat = snapped.lat;
      }
      withFeaturePoints(
        featureId,
        (points) => {
          if (index < 0 || index >= points.length) return null;
          return points.map((p, i) => (i === index ? { ...p, lng: finalLng, lat: finalLat } : p));
        },
        { history: false },
      );
    },

    setFeaturePoints: (featureId, points) => {
      const feature = findFeature(get().features, featureId);
      if (!feature) return;
      set((s) => ({
        features: s.features.map((f) =>
          f.id === featureId ? { ...f, points: points.map((p) => ({ ...p })) } : f,
        ),
      }));
      notifyGeometryChanged(featureId);
    },

    insertVertexOnSegment: (featureId, afterIndex, lng, lat) => {
      const inserted = withFeaturePoints(featureId, (points, feature) => {
        if (!feature.completed) return null;
        if (afterIndex < -1 || afterIndex >= points.length) return null;
        const next = [...points];
        next.splice(afterIndex + 1, 0, { lng, lat });
        return next;
      });
      if (inserted) {
        set({ selectedVertexIndex: afterIndex + 1 });
      }
      return inserted;
    },

    removeVertex: (featureId, index) => {
      const removed = withFeaturePoints(featureId, (points, feature) => {
        if (index < 0 || index >= points.length) return null;
        if (points.length <= minVerticesFor(feature.type)) return null;
        return points.filter((_, i) => i !== index);
      });
      if (removed) {
        set({ selectedVertexIndex: null });
      }
      return removed;
    },

    translateFeature: (featureId, dLng, dLat) => {
      withFeaturePoints(featureId, (points) =>
        points.map((p) => ({ ...p, lng: p.lng + dLng, lat: p.lat + dLat })),
      );
    },

    convertToPolygon: (featureId) => {
      const feature = findFeature(get().features, featureId);
      if (!feature || (feature.type !== 'rectangle' && feature.type !== 'circle')) return false;
      const expanded = expandFeaturePoints(feature);
      pushHistory();
      set((s) => ({
        features: s.features.map((f) =>
          f.id === featureId
            ? { ...f, type: 'polygon', points: expanded.map((p) => ({ ...p })) }
            : f,
        ),
      }));
      notifyGeometryChanged(featureId);
      return true;
    },

    undo: () => {
      const { past } = get();
      if (!past.length) return;
      const entry = past[past.length - 1];
      set((s) => ({
        past: s.past.slice(0, -1),
        future: [...s.future.slice(-HISTORY_LIMIT + 1), { features: cloneFeatures(s.features) }],
        features: entry.features,
        selectedFeatureId: null,
        selectedVertexIndex: null,
        drawMode: 'none',
      }));
      if (silentDepth === 0) useMissionStore.getState().noteGeometryChanged();
    },

    redo: () => {
      const { future } = get();
      if (!future.length) return;
      const entry = future[future.length - 1];
      set((s) => ({
        future: s.future.slice(0, -1),
        past: [...s.past.slice(-HISTORY_LIMIT + 1), { features: cloneFeatures(s.features) }],
        features: entry.features,
        selectedFeatureId: null,
        selectedVertexIndex: null,
        drawMode: 'none',
      }));
      if (silentDepth === 0) useMissionStore.getState().noteGeometryChanged();
    },

    clearAll: () => {
      const hadMissionGeometry = get().features.some(isMissionGeometry);
      pushHistory();
      set({
        features: [],
        currentFeature: null,
        selectedFeatureId: null,
        selectedVertexIndex: null,
        drawMode: 'none',
      });
      if (hadMissionGeometry && silentDepth === 0) {
        useMissionStore.getState().noteGeometryChanged();
      }
    },

    resetEditor: () => {
      set({
        features: [],
        currentFeature: null,
        selectedFeatureId: null,
        selectedVertexIndex: null,
        drawMode: 'none',
        past: [],
        future: [],
      });
    },

    loadFeatures: (features) => {
      set({
        features: cloneFeatures(features),
        currentFeature: null,
        selectedFeatureId: null,
        selectedVertexIndex: null,
        drawMode: 'none',
        past: [],
        future: [],
      });
    },

    runSilently: (fn) => {
      silentDepth += 1;
      try {
        fn();
      } finally {
        silentDepth -= 1;
      }
    },

    toGeoJSON: () => {
      const { features } = get();
      return {
        type: 'FeatureCollection',
        features: features
          .filter((f) => f.completed && f.points.length >= 2)
          .map((f) => {
            let geometry: GeoJSON.Geometry;
            switch (f.type) {
              case 'polygon': {
                const coords = f.points.map((p) => [p.lng, p.lat]);
                coords.push([f.points[0].lng, f.points[0].lat]);
                geometry = { type: 'Polygon', coordinates: [coords] };
                break;
              }
              case 'rectangle':
              case 'circle':
                geometry = polygonFromExpanded(expandFeaturePoints(f));
                break;
              case 'polyline':
                geometry = {
                  type: 'LineString',
                  coordinates: f.points.map((p) => [p.lng, p.lat]),
                };
                break;
              case 'measure':
                geometry = {
                  type: 'LineString',
                  coordinates: f.points.map((p) => [p.lng, p.lat]),
                };
                break;
              default:
                geometry = { type: 'Point', coordinates: [0, 0] };
            }
            return {
              type: 'Feature' as const,
              id: f.id,
              geometry,
              properties: { type: f.type, id: f.id },
            };
          }),
      };
    },
  };
});

function polygonFromExpanded(points: LngLat[]): GeoJSON.Polygon {
  const coords = points.map((p) => [p.lng, p.lat]);
  coords.push([points[0].lng, points[0].lat]);
  return { type: 'Polygon', coordinates: [coords] };
}

export { nextId };
