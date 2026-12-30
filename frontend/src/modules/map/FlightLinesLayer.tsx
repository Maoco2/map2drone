import { Source, Layer, Marker, Popup } from 'react-map-gl/maplibre';
import type { LayerProps } from 'react-map-gl/maplibre';
import { useMissionStore } from '@/modules/missions/planningStore';
import { useTurnRadiusStore } from '@/modules/planning/turnRadiusStore';
import { useMapStore } from './store';
import { photoFrames, guideLines, useDisplay } from './display';
import { useMemo } from 'react';

const scanLineLayer: LayerProps = {
  id: 'flight-scan-lines',
  type: 'line',
  filter: ['==', ['get', 'type'], 'scan'],
  paint: {
    'line-color': '#00e676',
    'line-width': 2,
    'line-opacity': 0.8,
  },
};

const giroLineLayer: LayerProps = {
  id: 'flight-giro-lines',
  type: 'line',
  filter: ['==', ['get', 'type'], 'giro'],
  paint: {
    'line-color': '#ff9100',
    'line-width': 1.5,
    'line-dasharray': [2, 2],
    'line-opacity': 0.6,
  },
};

const photoTriggerLayer: LayerProps = {
  id: 'flight-photo-triggers',
  type: 'circle',
  filter: ['==', ['get', 'type'], 'photo_trigger'],
  paint: {
    'circle-radius': 2,
    'circle-color': '#ffab00',
    'circle-opacity': 0.6,
  },
};

const corridorFillLayer: LayerProps = {
  id: 'corridor-polygon-fill',
  type: 'fill',
  paint: {
    'fill-color': '#4f8cff',
    'fill-opacity': 0.08,
  },
};

const corridorOutlineLayer: LayerProps = {
  id: 'corridor-polygon-outline',
  type: 'line',
  paint: {
    'line-color': '#2979ff',
    'line-width': 1.5,
    'line-dasharray': [1, 0.5],
    'line-opacity': 0.7,
  },
};

const centerlineLayer: LayerProps = {
  id: 'corridor-centerline',
  type: 'line',
  paint: {
    'line-color': '#e53935',
    'line-width': 3,
    'line-opacity': 0.9,
  },
};

const turnArcLayer: LayerProps = {
  id: 'turn-radius-arc',
  type: 'line',
  filter: ['==', ['get', 'kind'], 'turn_arc'],
  paint: {
    'line-color': '#e040fb',
    'line-width': 2.5,
    'line-dasharray': [3, 2],
    'line-opacity': 0.95,
  },
};

const turnCenterLayer: LayerProps = {
  id: 'turn-radius-center',
  type: 'circle',
  filter: ['==', ['get', 'kind'], 'turn_center'],
  paint: {
    'circle-radius': 4,
    'circle-color': '#e040fb',
    'circle-stroke-color': '#ffffff',
    'circle-stroke-width': 1,
  },
};

const clearanceBufferFillLayer: LayerProps = {
  id: 'turn-radius-clearance-fill',
  type: 'fill',
  filter: ['==', ['get', 'kind'], 'clearance_buffer'],
  paint: {
    'fill-color': '#e040fb',
    'fill-opacity': 0.06,
  },
};

const clearanceBufferOutlineLayer: LayerProps = {
  id: 'turn-radius-clearance-outline',
  type: 'line',
  filter: ['==', ['get', 'kind'], 'clearance_buffer'],
  paint: {
    'line-color': '#e040fb',
    'line-width': 1,
    'line-dasharray': [1, 1],
    'line-opacity': 0.4,
  },
};

function WaypointMarker({
  feature,
  selected,
  compact, tone, label, heights,
  onSelect,
}: {
  feature: GeoJSON.Feature;
  selected: boolean;
  compact: boolean; tone: string; label: string; heights: boolean;
  onSelect: (f: GeoJSON.Feature) => void;
}) {
  const coords = (feature.geometry as GeoJSON.Point).coordinates;
  const props = feature.properties as Record<string, any>;
  const index = props.index;
  const altitude = props.altitude;
  const radius = compact ? 4 : index >= 100 ? 14 : 11;

  return (
    <Marker longitude={coords[0]} latitude={coords[1]}>
      <div style={{ position: 'relative', width: 0, height: 0 }}>
        <div
          data-testid={`waypoint-marker-${index}`}
          onClick={(e) => {
            e.stopPropagation();
            onSelect(feature);
          }}
          style={{
            position: 'absolute',
            left: -radius,
            top: -radius,
            width: radius * 2,
            height: radius * 2,
            borderRadius: '50%',
            backgroundColor: tone,
            border: selected ? '2.5px solid #00e5ff' : '1.5px solid #ffffff',
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'center',
            fontSize: 11,
            fontWeight: 700,
            color: tone === '#ffca28' ? '#111' : '#ffffff',
            fontFamily: 'Arial, sans-serif',
            cursor: 'pointer',
          }}
        >
          {!compact && (label || index)}
        </div>
        {heights && <div
          style={{
            position: 'absolute',
            left: 0,
            top: radius + 2,
            transform: 'translateX(-50%)',
            whiteSpace: 'nowrap',
            fontSize: 9,
            fontWeight: 600,
            color: '#f1c40f',
            fontFamily: 'Arial, sans-serif',
            backgroundColor: 'rgba(0,0,0,0.7)',
            padding: '0 3px',
            borderRadius: 2,
            pointerEvents: 'none',
          }}
        >
          {Number(altitude).toFixed(2)} m
        </div>}
      </div>
    </Marker>
  );
}

function WaypointInfoRow({ label, value }: { label: string; value: string | number | null }) {
  if (value === null || value === undefined || value === '') return null;
  return (
    <div style={{ display: 'flex', justifyContent: 'space-between', gap: 12 }}>
      <span style={{ color: '#888' }}>{label}</span>
      <span style={{ fontWeight: 500 }}>{value}</span>
    </div>
  );
}

/** Fase 17B — read-only waypoint inspection popup (no manual modification). */
export function WaypointPopup({
  feature,
  onClose,
}: {
  feature: GeoJSON.Feature;
  onClose: () => void;
}) {
  const coords = (feature.geometry as GeoJSON.Point).coordinates;
  const p = feature.properties as Record<string, any>;
  return (
    <Popup
      longitude={coords[0]}
      latitude={coords[1]}
      anchor="bottom"
      offset={18}
      closeOnClick={false}
      onClose={onClose}
      maxWidth="240px"
    >
      <div data-testid="waypoint-popup" style={{ fontSize: 12, minWidth: 180 }}>
        <div style={{ fontWeight: 700, marginBottom: 4 }}>WP {p.index}</div>
        <WaypointInfoRow label="Lat" value={coords[1].toFixed(6)} />
        <WaypointInfoRow label="Lon" value={coords[0].toFixed(6)} />
        <WaypointInfoRow label="Altitud" value={`${Number(p.altitude).toFixed(2)} m`} />
        {p.heading !== undefined && (
          <WaypointInfoRow label="Heading" value={`${Number(p.heading).toFixed(1)}°`} />
        )}
        {p.speed != null && <WaypointInfoRow label="Velocidad" value={`${p.speed} m/s`} />}
        {p.curve_size_m != null && (
          <WaypointInfoRow label="Curva" value={`${Number(p.curve_size_m).toFixed(1)} m`} />
        )}
        {p.action_type ? (
          <WaypointInfoRow
            label="Acción"
            value={
              p.action_param != null
                ? `tipo ${p.action_type} (${p.action_param})`
                : `tipo ${p.action_type}`
            }
          />
        ) : null}
      </div>
    </Popup>
  );
}

export default function FlightLinesLayer() {
  const geoJSON = useMissionStore((s) => s.flightLinesGeoJSON);
  const corridorPolygon = useMissionStore((s) => s.corridorPolygon);
  const centerline = useMissionStore((s) => s.gridResult?.geometry?.centerline_geojson);
  // Fase 17C — selection lives in the store so the results table and the map
  // stay in sync (row click highlights the marker and vice versa).
  const selectedWpIndex = useMissionStore((s) => s.selectedWaypointIndex);
  const setSelectedWpIndex = useMissionStore((s) => s.setSelectedWaypointIndex);
  const preview = useTurnRadiusStore((s) => s.result);
  const planned = useMissionStore((s) => s.gridResult?.turn_radius_result);
  const layers = useDisplay();
  const result = useMissionStore(s=>s.gridResult);
  const frames = useMemo(()=>photoFrames(layers.coverage ? result : null),[layers.coverage,result]);
  const guides = useMemo(()=>guideLines(result),[result]);
  const guards = useMemo(()=>new Set(planned?.fly_route?.guard_distance_m
    ? planned.turns.flatMap(t=>[Number(t.metadata.start_index)-1, Number(t.metadata.end_index)+1]) : []),[planned]);
  const zoom = useMapStore(s => s.viewState.zoom);
  const turnControls = useMemo(() => {
    const ids = new Set<number>();
    if (planned?.fly_route) {
      for (const turn of planned.turns ?? []) {
        const from = Number(turn.metadata?.start_index);
        const to = Number(turn.metadata?.end_index);
        if (Number.isInteger(from) && Number.isInteger(to) && from >= 0 && to <= (geoJSON?.features.length ?? 0)) {
          for (let i = from + 1; i < to; i++) ids.add(i);
        }
      }
    }
    return ids;
  }, [planned, geoJSON]);
  const turnRadiusResult = planned?.fly_route ? planned : preview;

  const data = useMemo(() => {
    if (!geoJSON) return { type: 'FeatureCollection', features: [] } as GeoJSON.FeatureCollection;
    return geoJSON;
  }, [geoJSON]);

  const turnGeometry = useMemo(() => {
    const geometry = turnRadiusResult?.geometry;
    if (!geometry || !geometry.features?.length) return null;
    return geometry;
  }, [turnRadiusResult]);

  const waypointFeatures = useMemo(() => {
    if (!geoJSON) return [];
    return geoJSON.features.filter((f) => f.properties?.type === 'waypoint');
  }, [geoJSON]);

  const closesAtStart = result?.corridor_info?.interior_start &&
    waypointFeatures.length > 1 && JSON.stringify(waypointFeatures[0].geometry) ===
      JSON.stringify(waypointFeatures[waypointFeatures.length - 1].geometry);
  const selectedWp =
    selectedWpIndex != null ? (waypointFeatures[selectedWpIndex] ?? null) : null;

  if (!geoJSON) return null;

  return (
    <>
      {layers.coverage && <Source id="camera-frames" type="geojson" data={frames}>
        <Layer id="camera-footprints" type="fill" paint={{'fill-color':'#06b6d4','fill-opacity':0.09,'fill-outline-color':'#0891b2'}}/>
      </Source>}
      {layers.polygon && corridorPolygon && (
        <Source id="corridor-polygon" type="geojson" data={corridorPolygon}>
          <Layer {...corridorFillLayer} />
          <Layer {...corridorOutlineLayer} />
        </Source>
      )}
      {centerline && (
        <Source id="corridor-centerline" type="geojson" data={centerline}>
          <Layer {...centerlineLayer} />
        </Source>
      )}
      {layers.turns && turnGeometry && (
        <Source id="turn-radius" type="geojson" data={turnGeometry}>
          <Layer {...clearanceBufferFillLayer} />
          <Layer {...clearanceBufferOutlineLayer} />
          <Layer {...turnArcLayer} />
          <Layer {...turnCenterLayer} />
        </Source>
      )}
      <Source id="flight-lines" type="geojson" data={data}>
        {layers.lines && <Layer {...scanLineLayer} />}
        {layers.turns && <Layer {...giroLineLayer} />}
        {layers.photos && <Layer {...photoTriggerLayer} />}
      </Source>
      <Source id="mission-guides" type="geojson" data={guides}>
        {layers.lines && <Layer id="grid-transition" type="line" filter={['==',['get','kind'],'transition']}
          paint={{'line-color':'#ff9100','line-width':4}} />}
        {layers.estimate && <Layer id="guide-curve" type="line" filter={['==',['get','kind'],'estimate']}
          paint={{'line-color':'#d946ef','line-width':3}} />}
        {layers.approach && <Layer id="guide-home" type="line" filter={['match',['get','kind'],['out','back'],true,false]}
          paint={{'line-color':['case',['==',['get','kind'],'out'],'#168aff','#ff9010'],'line-dasharray':[3,3],'line-width':2}} />}
      </Source>
      {waypointFeatures.map((f, i) => !(closesAtStart && i === waypointFeatures.length - 1 && selectedWpIndex !== i) && (selectedWpIndex === i || (guards.has(i) ? layers.controls : layers.points)) && (
        <WaypointMarker
          key={f.id}
          feature={f}
          selected={selectedWpIndex === i}
          tone={i===0 ? '#008354' : i===waypointFeatures.length-1 ? '#be3454' : guards.has(i) ? '#ffca28' : '#1a5276'}
          label={i===0 ? (closesAtStart ? 'I/F' : 'I') : i===waypointFeatures.length-1 ? 'F' : ''}
          heights={layers.heights && (zoom>=18 || selectedWpIndex===i)}
          compact={selectedWpIndex !== i && i>0 && i<waypointFeatures.length-1 && !layers.numbers &&
            zoom < (turnControls.has(i) ? 20 : 18)}
          onSelect={() => setSelectedWpIndex(selectedWpIndex === i ? null : i)}
        />
      ))}
      {selectedWp && (
        <WaypointPopup feature={selectedWp} onClose={() => setSelectedWpIndex(null)} />
      )}
    </>
  );
}
