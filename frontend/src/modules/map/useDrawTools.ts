import { useCallback, useRef } from 'react';
import type { MapLayerMouseEvent, MapMouseEvent } from 'react-map-gl/maplibre';
import { useMapStore } from './store';
import { useDrawStore, nextId, type DrawPoint } from './drawStore';
import { snapToVertices } from './featureGeometry';

const BODY_LAYERS = ['draw-fill', 'draw-outline', 'draw-polyline'];
const VERTEX_LAYER = 'edit-vertices';
const MIDPOINT_LAYER = 'edit-midpoints';

interface VertexDrag {
  kind: 'vertex';
  featureId: string;
  index: number;
}

interface TranslateDrag {
  kind: 'translate';
  featureId: string;
  origin: { lng: number; lat: number };
  originalPoints: DrawPoint[];
}

type DragState = VertexDrag | TranslateDrag | null;

function queryLayers(point: unknown, layers: string[]): any[] {
  const mapRef = useMapStore.getState().mapRef as any;
  if (!mapRef) return [];
  try {
    return mapRef.queryRenderedFeatures(point, { layers }) ?? [];
  } catch {
    return [];
  }
}

function setMapInteraction(enabled: boolean) {
  const mapRef = useMapStore.getState().mapRef as any;
  try {
    const gl = mapRef?.getMap?.();
    if (gl?.dragPan) {
      if (enabled) gl.dragPan.enable();
      else gl.dragPan.disable();
    }
  } catch {
    /* interaction helpers unavailable in tests/headless */
  }
}

export function useDrawTools() {
  const dragRef = useRef<DragState>(null);

  const finishSelection = useCallback(() => {
    useDrawStore.getState().setSelectedFeature(null);
  }, []);

  const handleMapClick = useCallback(
    (e: MapLayerMouseEvent) => {
      const store = useDrawStore.getState();
      const activeTool = useMapStore.getState().activeTool;
      if (!activeTool || activeTool === 'pan') return;

      if (activeTool === 'select') {
        const vertexHits = queryLayers(e.point, [VERTEX_LAYER]);
        if (vertexHits.length > 0) {
          const props = vertexHits[0].properties ?? {};
          store.setSelectedFeature(String(props.fid));
          store.setSelectedVertex(Number(props.vidx));
          return;
        }
        const midpointHits = queryLayers(e.point, [MIDPOINT_LAYER]);
        if (midpointHits.length > 0) {
          const props = midpointHits[0].properties ?? {};
          const fid = String(props.fid);
          const segIdx = Number(props.segIdx);
          store.insertVertexOnSegment(fid, segIdx, e.lngLat.lng, e.lngLat.lat);
          return;
        }
        const bodyHits = queryLayers(e.point, BODY_LAYERS);
        for (const hit of bodyHits) {
          const fid = String(hit.properties?.id ?? hit.id ?? '');
          const feature = store.features.find((f) => f.id === fid);
          if (!feature || feature.type === 'measure') continue;
          if (feature.type === 'rectangle' || feature.type === 'circle') {
            store.convertToPolygon(feature.id);
          }
          store.setSelectedFeature(feature.id);
          return;
        }
        finishSelection();
        return;
      }

      if (activeTool === 'delete') {
        const hits = queryLayers(e.point, [...BODY_LAYERS, 'draw-measure']);
        if (hits.length > 0) {
          const fid = String(hits[0].properties?.id ?? hits[0].id ?? '');
          if (fid) useDrawStore.getState().removeFeature(fid);
        }
        return;
      }

      let lng = e.lngLat.lng;
      let lat = e.lngLat.lat;
      if (useDrawStore.getState().snapEnabled) {
        const snapped = snapToVertices(lng, lat, useDrawStore.getState().features, 0.0001);
        lng = snapped.lng;
        lat = snapped.lat;
      }
      const point = { lng, lat };

      if (activeTool === 'measure') {
        const current = useDrawStore.getState().currentFeature;
        if (!current || current.completed || current.type !== 'measure') {
          useDrawStore.getState().setCurrentFeature({
            id: nextId(),
            type: 'measure',
            points: [point, point],
            completed: false,
          });
          useDrawStore.getState().setDrawMode('drawing');
        } else {
          useDrawStore.getState().addFeature({
            ...current,
            points: [current.points[0], point],
            completed: true,
          });
          useDrawStore.getState().setCurrentFeature(null);
          useDrawStore.getState().setDrawMode('none');
        }
        return;
      }

      const current = useDrawStore.getState().currentFeature;
      if (!current || current.completed) {
        const newFeature = {
          id: nextId(),
          type: activeTool as 'polygon' | 'rectangle' | 'circle' | 'polyline',
          points: [point],
          completed: false,
        };
        useDrawStore.getState().setCurrentFeature(newFeature);
        useDrawStore.getState().setDrawMode('drawing');

        if (activeTool === 'rectangle' || activeTool === 'circle') {
          useDrawStore.getState().setCurrentFeature({
            ...newFeature,
            points: [point, point],
          });
        }
        return;
      }

      if (activeTool === 'rectangle' || activeTool === 'circle') {
        useDrawStore.getState().addFeature({
          ...current,
          points: [...current.points.slice(0, 1), point],
          completed: true,
        });
        useDrawStore.getState().setCurrentFeature(null);
        useDrawStore.getState().setDrawMode('none');
      } else if (activeTool === 'polyline' || activeTool === 'polygon') {
        useDrawStore.getState().setCurrentFeature({
          ...current,
          points: [...current.points, point],
        });
      }
    },
    [finishSelection],
  );

  const handleMouseDown = useCallback((e: MapMouseEvent) => {
    const activeTool = useMapStore.getState().activeTool;
    if (activeTool !== 'select') return;
    const store = useDrawStore.getState();

    const vertexHits = queryLayers(e.point, [VERTEX_LAYER]);
    if (vertexHits.length > 0) {
      const props = vertexHits[0].properties ?? {};
      const featureId = String(props.fid);
      const index = Number(props.vidx);
      const feature = store.features.find((f) => f.id === featureId);
      if (!feature) return;
      store.beginDrag();
      dragRef.current = { kind: 'vertex', featureId, index };
      setMapInteraction(false);
      return;
    }

    const selectedId = store.selectedFeatureId;
    if (!selectedId) return;
    const bodyHits = queryLayers(e.point, BODY_LAYERS);
    const hit = bodyHits.find((h) => String(h.properties?.id ?? '') === selectedId);
    if (!hit) return;
    const feature = store.features.find((f) => f.id === selectedId);
    if (!feature || !feature.completed) return;
    store.beginDrag();
    dragRef.current = {
      kind: 'translate',
      featureId: selectedId,
      origin: { lng: e.lngLat.lng, lat: e.lngLat.lat },
      originalPoints: feature.points.map((p) => ({ ...p })),
    };
    setMapInteraction(false);
  }, []);

  const handleMouseMove = useCallback((e: MapMouseEvent) => {
    const activeTool = useMapStore.getState().activeTool;
    const drawStore = useDrawStore.getState();
    const drag = dragRef.current;

    if (drag) {
      if (drag.kind === 'vertex') {
        drawStore.moveVertex(drag.featureId, drag.index, e.lngLat.lng, e.lngLat.lat, drawStore.snapEnabled);
      } else {
        const dLng = e.lngLat.lng - drag.origin.lng;
        const dLat = e.lngLat.lat - drag.origin.lat;
        drawStore.setFeaturePoints(
          drag.featureId,
          drag.originalPoints.map((p) => ({ ...p, lng: p.lng + dLng, lat: p.lat + dLat })),
        );
      }
      return;
    }

    const drawMode = drawStore.drawMode;
    const current = drawStore.currentFeature;

    if (!activeTool || activeTool === 'pan') {
      useMapStore.getState().setCursor('default');
      return;
    }

    if (
      activeTool === 'polygon' ||
      activeTool === 'rectangle' ||
      activeTool === 'circle' ||
      activeTool === 'polyline' ||
      activeTool === 'measure'
    ) {
      useMapStore.getState().setCursor('crosshair');
    } else if (activeTool === 'delete' || activeTool === 'select') {
      useMapStore.getState().setCursor('pointer');
    } else {
      useMapStore.getState().setCursor('default');
    }

    if (drawMode === 'drawing' && current && !current.completed) {
      if (activeTool === 'measure') {
        useDrawStore.getState().setCurrentFeature({
          ...current,
          points: [current.points[0], { lng: e.lngLat.lng, lat: e.lngLat.lat }],
        });
      } else if (activeTool === 'rectangle' || activeTool === 'circle') {
        const first = current.points[0];
        if (first) {
          useDrawStore.getState().setCurrentFeature({
            ...current,
            points: [first, { lng: e.lngLat.lng, lat: e.lngLat.lat }],
          });
        }
      }
    }
  }, []);

  const handleMouseUp = useCallback(() => {
    if (dragRef.current) {
      dragRef.current = null;
      setMapInteraction(true);
    }
  }, []);

  const handleMapDblClick = useCallback((_e: MapLayerMouseEvent) => {
    const activeTool = useMapStore.getState().activeTool;
    if (!activeTool || activeTool === 'pan') return;

    const current = useDrawStore.getState().currentFeature;
    if (!current || current.completed) return;

    if (activeTool === 'polygon' || activeTool === 'polyline') {
      if (current.points.length >= 2) {
        const completedFeature = { ...current, completed: true };
        useDrawStore.getState().setCurrentFeature(null);
        useDrawStore.getState().addFeature(completedFeature);
        useDrawStore.getState().setDrawMode('none');
      }
    }
  }, []);

  const handleKeyDown = useCallback((e: KeyboardEvent) => {
    const target = e.target as HTMLElement | null;
    if (target && (target.tagName === 'INPUT' || target.tagName === 'TEXTAREA' || target.isContentEditable)) {
      return;
    }

    const store = useDrawStore.getState();
    const current = store.currentFeature;

    if (e.key === 'Escape') {
      if (current && !current.completed) {
        useDrawStore.getState().setCurrentFeature(null);
        useDrawStore.getState().setDrawMode('none');
        useMapStore.getState().setActiveTool(null);
      } else if (store.selectedVertexIndex != null) {
        useDrawStore.getState().setSelectedVertex(null);
      } else if (store.selectedFeatureId) {
        useDrawStore.getState().setSelectedFeature(null);
      } else {
        useMapStore.getState().setActiveTool(null);
      }
      return;
    }

    if (e.key === 'Enter' && current && !current.completed && current.points.length >= 2) {
      if (current.type === 'polygon' || current.type === 'polyline') {
        useDrawStore.getState().addFeature({ ...current, completed: true });
        useDrawStore.getState().setCurrentFeature(null);
        useDrawStore.getState().setDrawMode('none');
      }
      return;
    }

    if ((e.key === 'Delete' || e.key === 'Backspace')) {
      if (useMapStore.getState().activeTool !== 'select') return;
      if (store.selectedVertexIndex != null && store.selectedFeatureId) {
        useDrawStore.getState().removeVertex(store.selectedFeatureId, store.selectedVertexIndex);
      } else if (store.selectedFeatureId) {
        useDrawStore.getState().removeFeature(store.selectedFeatureId);
      }
      return;
    }

    if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'z') {
      e.preventDefault();
      if (e.shiftKey) useDrawStore.getState().redo();
      else useDrawStore.getState().undo();
      return;
    }

    if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'y') {
      e.preventDefault();
      useDrawStore.getState().redo();
    }
  }, []);

  return { handleMapClick, handleMouseDown, handleMouseUp, handleMapDblClick, handleMapMouseMove: handleMouseMove, handleKeyDown };
}
