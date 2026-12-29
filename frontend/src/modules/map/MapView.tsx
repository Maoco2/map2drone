import { useMemo, useRef, useCallback, useEffect } from 'react';
import Map, { MapRef, Marker, NavigationControl, ScaleControl } from 'react-map-gl/maplibre';
import 'maplibre-gl/dist/maplibre-gl.css';
import { useMissionStore } from '@/modules/missions/planningStore';
import { useMapStore } from './store';
import { useDrawTools } from './useDrawTools';
import DrawLayers from './DrawLayers';
import MeasureInfo from './MeasureInfo';
import FlightLinesLayer from './FlightLinesLayer';
import { useDisplay } from './display';
import MapLegend from './MapLegend';
import MapHud from '@/modules/planning/MapHud';
import { useDrawStore } from './drawStore';
import type { StyleSpecification } from 'maplibre-gl';
import AdSlot from '@/shared/components/AdSlot';

export default function MapView() {
  const picking = useMissionStore(s => s.pickingHome);
  const showHome = useDisplay(s=>s.home);
  const home = useMissionStore(s => s.missionVariant === 'corridor' || (s.flyTurns && s.droneId === 'dji-lito-x1' && s.missionVariant === 'grid') ? s.home : null);
  const mapRef = useRef<MapRef>(null);
  const { viewState, setViewState, setMapRef, basemap } = useMapStore();

  const mapStyle = useMemo(() => {
    const rasterStyle = (tiles: string[], attribution: string): StyleSpecification => ({
      version: 8,
      glyphs: 'https://fonts.openmaptiles.org/{fontstack}/{range}.pbf',
      sources: { r: { type: 'raster', tiles, tileSize: 256, attribution } },
      layers: [{ id: 'r', type: 'raster', source: 'r', minzoom: 0, maxzoom: 22 }],
    });
    if (basemap === 'satellite') {
      return rasterStyle(
        ['https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}'],
        '&copy; Esri',
      );
    }
    if (basemap === 'hybrid') {
      return {
        version: 8,
        glyphs: 'https://fonts.openmaptiles.org/{fontstack}/{range}.pbf',
        sources: {
          sat: {
            type: 'raster',
            tiles: ['https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}'],
            tileSize: 256,
            attribution: '&copy; Esri',
          },
          labels: {
            type: 'raster',
            tiles: ['https://server.arcgisonline.com/ArcGIS/rest/services/Reference/World_Boundaries_and_Places/MapServer/tile/{z}/{y}/{x}'],
            tileSize: 256,
            attribution: '&copy; Esri',
          },
        },
        layers: [
          { id: 'satellite-layer', type: 'raster', source: 'sat', minzoom: 0, maxzoom: 22 },
          { id: 'labels-layer', type: 'raster', source: 'labels', minzoom: 0, maxzoom: 22 },
        ],
      } as StyleSpecification;
    }
    return rasterStyle(
      ['https://tile.opentopomap.org/{z}/{x}/{y}.png'],
      '&copy; OpenTopoMap contributors',
    );
  }, [basemap]);
  const {
    handleMapClick,
    handleMapDblClick,
    handleMapMouseMove,
    handleMouseDown,
    handleMouseUp,
    handleKeyDown,
  } = useDrawTools();

  const geoFetched = useRef(false);

  useEffect(() => {
    if (mapRef.current) {
      setMapRef(mapRef.current);
    }
  }, [mapRef.current, setMapRef]);

  useEffect(() => {
    if (picking) {
      const cancel = (e: KeyboardEvent) => {
        if (e.key === 'Escape') useMissionStore.getState().setPickingHome(false);
      };
      document.addEventListener('keydown', cancel);
      return () => document.removeEventListener('keydown', cancel);
    }
    document.addEventListener('keydown', handleKeyDown);
    return () => document.removeEventListener('keydown', handleKeyDown);
  }, [handleKeyDown, picking]);

  useEffect(() => {
    if (geoFetched.current) return;
    geoFetched.current = true;
    navigator.geolocation.getCurrentPosition(
      (pos) => {
        setViewState({
          latitude: pos.coords.latitude,
          longitude: pos.coords.longitude,
          zoom: 16,
        });
      },
      () => {},
      { enableHighAccuracy: true, timeout: 10000 },
    );
  }, [setViewState]);

  const onClick = useCallback(
    (e: any) => {
      if (useMissionStore.getState().pickingHome) {
        const { lat, lng } = e.lngLat.wrap();
        useMissionStore.getState().setHome({ lat, lng });
        return;
      }
      handleMapClick(e);
    },
    [handleMapClick],
  );

  const onDblClick = useCallback(
    (e: any) => {
      if (useMapStore.getState().activeTool && useMapStore.getState().activeTool !== 'pan') {
        e.originalEvent.preventDefault();
      }
      handleMapDblClick(e);
    },
    [handleMapDblClick],
  );

  const onMouseMove = useCallback(
    (e: any) => {
      const coord = document.getElementById('coordinate-display');
      if (coord && e.lngLat) {
        coord.textContent = `Lat: ${e.lngLat.lat.toFixed(6)} Lon: ${e.lngLat.lng.toFixed(6)}`;
      }
      if (!useMissionStore.getState().pickingHome) handleMapMouseMove(e);
    },
    [handleMapMouseMove],
  );

  return (
    <Map
      ref={mapRef}
      {...viewState}
      onMove={(evt) => setViewState(evt.viewState)}
      mapStyle={mapStyle}
      style={{ width: '100%', height: '100%' }}
      onClick={onClick}
      onDblClick={onDblClick}
      cursor={picking ? "crosshair" : undefined}
      onMouseDown={picking ? undefined : (e: any) => handleMouseDown(e)}
      onMouseUp={picking ? undefined : () => handleMouseUp()}
      onMouseMove={onMouseMove}
      attributionControl={false}
      doubleClickZoom={false}
    >
      <DrawLayers />
      <MeasureInfo />
      <FlightLinesLayer />
      {home && (showHome || picking) && <Marker longitude={home.lng} latitude={home.lat} anchor="center">
        <div title="Home aproximado" className="rounded-full border-2 border-white bg-amber-400 text-black font-bold shadow-lg w-7 h-7 grid place-items-center">H</div>
      </Marker>}
      {picking && <div className="absolute top-3 left-1/2 -translate-x-1/2 rounded bg-slate-900 px-3 py-2 text-white pointer-events-none text-sm">
        Marca Home en el mapa · Esc para cancelar
      </div>}
      <MapLegend />
      <MapHud />
      <NavigationControl position="top-right" />
      <ScaleControl unit="metric" />
      <div className="absolute bottom-2 left-2 z-10">
        <AdSlot slotId="map-banner" format="horizontal" />
      </div>
    </Map>
  );
}
