import { useCallback, useMemo, useState, useEffect, useRef } from 'react';
import { useQuery } from '@tanstack/react-query';
import { api } from '@/shared/utils/api';
import { useDrawStore, nextId } from '@/modules/map/drawStore';
import { useMapStore } from '@/modules/map/store';
import { useMissionStore } from '@/modules/missions/planningStore';
import { expandFeaturePoints, polygonAreaM2 } from '@/modules/map/featureGeometry';
import { useSidebarStore } from '@/app/layouts/sidebarStore';
import { useProjectStore } from '@/modules/projects/store';
import { useMissionListStore } from '@/modules/missions/missionListStore';
import {
  applyDraftToStores,
  clearDraft,
  useDraftRecoveryStore,
} from '@/modules/missions/draftStore';
import { useSaveMission } from '@/modules/missions/useSaveMission';
import type { Drone, Camera } from '@/shared/types/project';
import {
  buildTurnRadiusConfig,
  missionTypeLabel,
} from '@/shared/utils/turnRadius';
import { useTurnRadiusStore } from './turnRadiusStore';
import TurnRadiusPanel from './TurnRadiusPanel';
import CaptureModeCard from './CaptureModeCard';
import ResultsView from './ResultsView';
import AdSlot from '@/shared/components/AdSlot';
import {
  buildGridRequest,
  buildCorridorRequest,
  formatOrDash,
  normalizeRotationDeg,
} from './generateRequest';
import { plannerUiStateOf, PLANNER_UI_STATE_META } from './plannerStates';

/**
 * Fase 17D §6 — recovery offer. A newer local draft exists for this mission;
 * recovery is always explicit (Recuperar | Descartar), never silent.
 */
function DraftRecoveryBanner() {
  const offer = useDraftRecoveryStore((s) => s.offer);
  const setOffer = useDraftRecoveryStore((s) => s.setOffer);
  const projectId = useProjectStore((s) => s.selectedProjectId);
  const missionId = useMissionListStore((s) => s.selectedMissionId);
  if (!offer || !projectId || !missionId) return null;

  return (
    <div
      data-testid="draft-recovery"
      className="mx-3 mt-3 p-2 rounded text-xs space-y-2"
      style={{ border: '1px solid #ffb74d', backgroundColor: 'rgba(255,183,77,0.12)' }}
    >
      <div className="font-medium" style={{ color: 'var(--color-text)' }}>
        Hay cambios sin guardar de una sesión anterior
      </div>
      <div className="flex gap-2">
        <button
          data-testid="draft-recover"
          onClick={() => {
            applyDraftToStores(offer);
            setOffer(null);
          }}
          className="flex-1 py-1 rounded font-medium text-white"
          style={{ backgroundColor: '#4f8cff' }}
        >
          Recuperar
        </button>
        <button
          data-testid="draft-discard"
          onClick={() => {
            clearDraft(projectId, missionId);
            setOffer(null);
          }}
          className="flex-1 py-1 rounded border font-medium"
          style={{
            backgroundColor: 'var(--color-surface)',
            borderColor: 'var(--color-border)',
            color: 'var(--color-text)',
          }}
        >
          Descartar
        </button>
      </div>
    </div>
  );
}

interface PropertiesPanelProps {
  /** Present only in the responsive drawer (17E) — shows a close button. */
  onClose?: () => void;
}

export default function PropertiesPanel({ onClose }: PropertiesPanelProps) {
  const { data: drones } = useQuery({ queryKey: ['drones'], queryFn: api.drones.list });
  const { data: cameras } = useQuery({ queryKey: ['cameras'], queryFn: api.cameras.list });

  const features = useDrawStore((s) => s.features);
  const {
    droneId, altitude, overlapFrontal, overlapLateral,
    gridResult, generating, error, altitudeMode,
    missionVariant, widthLeft, widthRight,
    captureMode, gridType, gridRotationDeg,
    dirty, resultStale,
    setDroneId, setAltitude, setOverlapFrontal, setOverlapLateral,
    setGridResult, setGenerating, setError, setAltitudeMode,
    setMissionVariant, setWidthLeft, setWidthRight,
    setGridType, setGridRotationDeg,
  } = useMissionStore();
  const selectedProjectId = useProjectStore((s) => s.selectedProjectId);
  const selectedProject = useProjectStore((s) => s.projects.find((p) => p.id === s.selectedProjectId));
  const fetchMissions = useMissionListStore((s) => s.fetchMissions);
  const saveMission = useSaveMission();
  const { corridorExterior, setCorridorExterior, nativeTurns, setNativeTurns, flyTurns, setFlyTurns, home, setHome, pickingHome, setPickingHome } = useMissionStore();
  const [saving, setSaving] = useState(false);
  const [savedMsg, setSavedMsg] = useState<string | null>(null);
  const [tab, setTab] = useState<'plan' | 'results'>('plan');
  const selectedMission = useMissionListStore((s) => s.missions.find((m) => m.id === s.selectedMissionId));

  const [selectedMfr, setSelectedMfr] = useState('');
  const [importingFile, setImportingFile] = useState(false);
  const fileInputRef = useRef<HTMLInputElement>(null);

  const manufacturers = useMemo(() => {
    if (!drones) return [];
    return [...new Set(drones.map((d: Drone) => d.manufacturer))].sort();
  }, [drones]);
  const filteredDrones = useMemo(() => {
    if (!drones) return [];
    if (!selectedMfr) return [];
    return drones.filter((d: Drone) => d.manufacturer === selectedMfr);
  }, [drones, selectedMfr]);

  // Fase 15D — reopening a mission restores drone_id; the manufacturer select
  // must follow the persisted aircraft instead of staying empty.
  useEffect(() => {
    if (!droneId || !drones) return;
    const restored = drones.find((d: Drone) => d.id === droneId);
    if (restored && restored.manufacturer !== selectedMfr) setSelectedMfr(restored.manufacturer);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [droneId, drones]);

  const lastFeature = features.filter(
    (f) => (f.type === 'polygon' || f.type === 'rectangle' || f.type === 'circle') && f.completed && f.points.length >= 2
  ).pop();

  const drone = useMemo(() => drones?.find((d: Drone) => d.id === droneId), [drones, droneId]);
  const camera = useMemo(
    () => cameras?.find((c: Camera) => c.id === drone?.camera_id),
    [cameras, drone],
  );

  // Fase 17C — cascade summary + explicit missing-camera state.
  const missingCamera = Boolean(droneId && drone && !drone.camera_id);

  const polygonPoints = useMemo(() => {
    if (!lastFeature) return null;
    return expandFeaturePoints(lastFeature);
  }, [lastFeature]);

  const polygonArea = useMemo(() => {
    if (!polygonPoints) return null;
    const areaM2 = polygonAreaM2(polygonPoints);
    return { m2: areaM2, ha: areaM2 / 10000 };
  }, [polygonPoints]);

  const status = plannerUiStateOf({
    hasGeometry:
      missionVariant === 'corridor'
        ? features.some((f) => f.type === 'polyline' && f.completed && f.points.length >= 2)
        : !!lastFeature,
    hasResult: !!gridResult,
    dirty,
    resultStale,
    generating,
    saving,
    error,
  });
  const statusMeta = PLANNER_UI_STATE_META[status];

  const handleGenerate = useCallback(async () => {
    if (!droneId || !drone || !drone.camera_id) return;
    setGenerating(true);
    setError(null);
    try {
      const trState = useTurnRadiusStore.getState();
      const turnRadiusConfig = buildTurnRadiusConfig(
        {
          mode: trState.mode,
          manualRadius: trState.manualRadius,
          speedOverride: trState.speedOverride,
          safetyFactor: trState.safetyFactor,
          clearance: trState.clearance,
          maxLatAccel: trState.maxLatAccel,
          minRadius: trState.minRadius,
          maxRadius: trState.maxRadius,
        },
        0,
        { mission_type: missionTypeLabel(missionVariant), line_spacing: 0 },
      );
      if (missionVariant === 'corridor') {
        let lineFeature = features
          .filter((f) => f.type === 'polyline' && f.completed && f.points.length >= 2)
          .pop();
        if (!lineFeature) {
          const currentFeature = useDrawStore.getState().currentFeature;
          if (currentFeature && currentFeature.type === 'polyline' && currentFeature.points.length >= 2) {
            const committed = { ...currentFeature, completed: true };
            useDrawStore.getState().addFeature(committed);
            useDrawStore.getState().setCurrentFeature(null);
            lineFeature = committed;
          }
        }
        if (!lineFeature) {
          setError('Traza primero la línea central con la herramienta Polilínea');
          setGenerating(false);
          return;
        }
        const body = buildCorridorRequest({
          centerlinePoints: lineFeature.points,
          widthLeft: Number(widthLeft),
          widthRight: Number(widthRight),
          altitude: Number(altitude),
          overlapFrontal: Number(overlapFrontal),
          overlapLateral: Number(overlapLateral),
          droneId,
          projectId: selectedProjectId,
          altitudeMode,
          captureMode,
          turnRadius: turnRadiusConfig ?? undefined,
        });
        if (pickingHome) throw new Error('Marca Home en el mapa o cancela la selección.');
        if (altitudeMode === 'ground' && !home) throw new Error('Marca el despegue real en el mapa para Suelo.');
        const request = {
          ...body, exterior_turns: droneId === 'dji-lito-x1' && corridorExterior,
          ...(home ? { home_latitude: home.lat, home_longitude: home.lng } : {}),
        };
        const result = await api.planning.corridor(request);
        if (home && result.corridor_info?.home_latitude == null)
          throw new Error('El servidor no confirmó el Home del corredor.');
        setGridResult(result);
        fetchMissions();
        setTab('results');
        return;
      }

      if (!polygonPoints) return;
      const body = buildGridRequest({
        polygonPoints,
        altitude: Number(altitude),
        overlapFrontal: Number(overlapFrontal),
        overlapLateral: Number(overlapLateral),
        droneId,
        projectId: selectedProjectId,
        gridType,
        altitudeMode,
        captureMode,
        rotationDeg: gridRotationDeg,
        turnRadius: turnRadiusConfig ?? undefined,
      });
      const continuous = flyTurns && droneId === 'dji-lito-x1';
      if (continuous && (!body.turn_radius || body.turn_radius.mode === 'NONE' || captureMode !== 'TIME')) {
        throw new Error('Selecciona captura por tiempo y giros AUTO o MANUAL.');
      }
      const ground = continuous && altitudeMode === 'ground';
      if (ground && !home) throw new Error('Marca Home en el mapa para calcular las alturas sobre el terreno.');
      if (continuous && pickingHome) throw new Error('Marca Home en el mapa o cancela la selección.');
      const result = await api.planning.grid(continuous ? {
        ...body,
        turn_radius: { ...body.turn_radius!, fly_continuous: true, fly_native: nativeTurns },
        ...(home ? { home_latitude: home.lat, home_longitude: home.lng } : {}),
      } : body);
      if (continuous && gridType === 'cross' && !result.turn_radius_result?.fly_route?.cross) {
        throw new Error('Falta el enlace entre los barridos. Actualiza el servidor antes de guardar.');
      }
      if (continuous && result.turn_radius_result?.fly_route?.profile !== (nativeTurns ? 'lito-native-v1' : 'lito-tangent-v1')) {
        throw new Error('El servidor todavía no admite giros continuos. Actualiza el motor.');
      }
      setGridResult(result);
      fetchMissions();
      setTab('results');
    } catch (err: any) {
      setError(err.message || 'Error al generar la misión');
    } finally {
      setGenerating(false);
    }
  }, [corridorExterior, nativeTurns, flyTurns, home, pickingHome, droneId, drone, altitude, overlapFrontal, overlapLateral, polygonPoints, selectedProjectId, gridType, gridRotationDeg, altitudeMode, captureMode, missionVariant, widthLeft, widthRight, features, setGridResult, setGenerating, setError, fetchMissions]);

  const handleOpenExport = useCallback(() => {
    useSidebarStore.getState().setActiveTab('export');
  }, []);

  const handleImportFile = useCallback(async (file: File) => {
    const ext = file.name.split('.').pop()?.toLowerCase() || '';
    const allowed = ['geojson', 'json', 'kml', 'kmz', 'shp', 'gpkg'];
    if (!allowed.includes(ext)) {
      setError(`Formato no soportado: .${ext}`);
      return;
    }
    setImportingFile(true);
    setError(null);
    try {
      const parsed = await api.planning.corridorParse(file);
      const coords = parsed.centerline?.coordinates ?? [];
      const pts = coords.map((c) => ({ lng: Number(c[0]), lat: Number(c[1]) }));
      if (pts.length < 2) {
        setError('No se encontró una línea central en el archivo');
        return;
      }
      const drawStore = useDrawStore.getState();
      for (const f of drawStore.features) {
        if (f.type === 'polyline') drawStore.removeFeature(f.id);
      }
      drawStore.addFeature({
        id: nextId(),
        type: 'polyline',
        points: pts,
        completed: true,
      });
      setGridResult(null);
      const map = useMapStore.getState().mapRef;
      if (map) {
        const lngs = pts.map((p) => p.lng);
        const lats = pts.map((p) => p.lat);
        map.fitBounds(
          [[Math.min(...lngs), Math.min(...lats)], [Math.max(...lngs), Math.max(...lats)]],
          { padding: 80, duration: 800 },
        );
      }
    } catch (err: any) {
      setError(err.message || 'Error al importar el corredor');
    } finally {
      setImportingFile(false);
    }
  }, [setGridResult, setError]);

  const field = (
    label: string,
    value: string | number,
    onChange: (v: any) => void,
    opts?: { min?: number; max?: number; step?: number },
    tag?: 'input' | 'calc',
  ) => (
    <div className="flex items-center gap-2">
      <label className="text-xs shrink-0 w-28" style={{ color: 'var(--color-text-secondary)' }}>
        {label}
      </label>
      <input
        type="number"
        value={value}
        onChange={(e) => onChange(e.target.valueAsNumber || 0)}
        className="flex-1 px-2 py-1 text-xs rounded border outline-none"
        style={{
          backgroundColor: 'var(--color-surface)',
          borderColor: tag === 'calc' ? 'rgba(79,140,255,0.45)' : 'var(--color-border)',
          color: 'var(--color-text)',
          ...(tag === 'calc' ? { pointerEvents: 'none' as const, opacity: 0.9 } : {}),
        }}
        {...opts}
      />
    </div>
  );

  const sectionTitle = (t: string) => (
    <div className="text-xs font-medium" style={{ color: 'var(--color-text-secondary)' }}>{t}</div>
  );

  const toggleBtn = (active: boolean, onClick: () => void, label: string, key?: string) => (
    <button
      key={key}
      onClick={onClick}
      className={`flex-1 py-1.5 text-xs rounded font-medium border transition-colors ${
        active ? 'text-white' : 'opacity-70 hover:opacity-100'
      }`}
      style={{
        backgroundColor: active ? '#4f8cff' : 'var(--color-surface)',
        borderColor: 'var(--color-border)',
        color: active ? '#fff' : 'var(--color-text)',
      }}
    >
      {label}
    </button>
  );

  const homeControls = (
    <div className="space-y-1 text-xs">
      <button type="button" disabled={generating} aria-pressed={pickingHome}
        className="w-full rounded bg-blue-600 text-white px-2 py-2 font-semibold"
        onClick={() => setPickingHome(!pickingHome)}>
        {pickingHome ? 'Cancelar selección' : home ? '✓ Home marcado · Mover' : 'Marcar Home en el mapa'}
      </button>
      {pickingHome && <p>Haz clic en el mapa donde prevés despegar. Esc cancela.</p>}
      {home && <button type="button" disabled={generating} className="underline"
        onClick={() => setHome(null)}>Quitar Home</button>}
      <p>{missionVariant === 'corridor'
        ? 'WP 1 se ubica sobre la pasada más cercana al Home, incluso a mitad del corredor.'
        : gridType === 'cross' && gridRotationDeg == null
        ? 'AUTO compara el acceso desde Home, el enlace y el regreso. El inicio puede variar.'
        : 'La primera pasada empieza por el extremo más cercano a Home.'}</p>
      {altitudeMode === 'ground' && <p>Para Suelo, marca el despegue real. Si cambia, regenera el plan. El modelo de terreno puede omitir obstáculos.</p>}
    </div>
  );

  const canGenerate = Boolean(droneId && drone?.camera_id &&
    (missionVariant === 'corridor' || lastFeature));
  const isStale = Boolean(gridResult && resultStale);

  return (
    <aside
      className={`${onClose ? 'w-full' : 'w-72'} h-full flex flex-col border-l shrink-0 overflow-hidden`}
      style={{
        backgroundColor: 'var(--color-panel)',
        borderColor: 'var(--color-border)',
      }}
    >
      {/* Header — Fase 17E §3 compact context: Proyecto › Misión · tipo · estado */}
      <div className="px-3 py-2.5 border-b" style={{ borderColor: 'var(--color-border)' }}>
        <div className="flex items-start justify-between gap-2">
          <div
            className="min-w-0 text-[11px] truncate"
            style={{ color: 'var(--color-text-secondary)' }}
            data-testid="planner-context"
          >
            {selectedProject?.name ?? 'Sin proyecto'}
            {selectedMission && (
              <>
                {' › '}
                <span className="font-medium" style={{ color: 'var(--color-text)' }}>
                  {selectedMission.name}
                </span>
              </>
            )}
          </div>
          {onClose && (
            <button
              onClick={onClose}
              aria-label="Cerrar panel del plan"
              data-testid="inspector-close"
              className="shrink-0 w-7 h-7 -mt-0.5 -mr-1 rounded flex items-center justify-center text-xs focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[#4f8cff]"
              style={{ color: 'var(--color-text-secondary)' }}
            >
              ✕
            </button>
          )}
        </div>
        {selectedMission && (
          <div className="flex items-center gap-2 mt-1 text-[11px]">
            <span
              className="font-medium"
              style={{
                padding: '0 6px',
                borderRadius: 9999,
                color: '#4f8cff',
                backgroundColor: 'rgba(79,140,255,0.12)',
              }}
            >
              {missionVariant === 'corridor' ? 'Corredor' : 'Área'}
            </span>
            <span
              data-testid="mission-status"
              className="font-medium truncate"
              style={{ color: statusMeta.color }}
            >
              {statusMeta.label}
            </span>
          </div>
        )}
      </div>

      <DraftRecoveryBanner />

      {/* Tabs PLAN | RESULTADOS */}
      <div className="flex border-b" style={{ borderColor: 'var(--color-border)' }}>
        {(['plan', 'results'] as const).map((t) => (
          <button
            key={t}
            data-testid={`tab-${t}`}
            onClick={() => setTab(t)}
            disabled={t === 'results' && !gridResult}
            className="flex-1 py-2 text-xs font-semibold transition-colors disabled:opacity-30"
            style={{
              borderBottom: tab === t ? '2px solid #4f8cff' : '2px solid transparent',
              color: tab === t ? '#4f8cff' : 'var(--color-text-secondary)',
              backgroundColor: 'transparent',
            }}
          >
            {t === 'plan' ? 'PLAN' : 'RESULTADOS'}
          </button>
        ))}
      </div>

      <div className="flex-1 overflow-y-auto min-h-0">
        {tab === 'results' ? (
          <ResultsView />
        ) : (
          <div className="p-3 space-y-3">
            {/* ── Misión ─────────────────────────────────────────── */}
            <section className="space-y-2">
              {sectionTitle('Misión')}
              <div className="flex gap-2">
                {toggleBtn(missionVariant === 'grid', () => setMissionVariant('grid'), 'Área', 'grid')}
                {toggleBtn(missionVariant === 'corridor', () => setMissionVariant('corridor'), 'Corredor', 'corridor')}
              </div>
            </section>

            {/* ── Aeronave / cámara (cascada) ────────────────────── */}
            <section className="space-y-2" data-testid="aircraft-section">
              {sectionTitle('Aeronave y cámara')}
              <select
                value={selectedMfr}
                onChange={(e) => {
                  setSelectedMfr(e.target.value);
                  setDroneId('');
                }}
                className="w-full px-2 py-1.5 text-xs rounded border outline-none"
                style={{ backgroundColor: 'var(--color-surface)', borderColor: 'var(--color-border)', color: 'var(--color-text)' }}
              >
                <option value="">Fabricante</option>
                {manufacturers.map((mfr: string) => (
                  <option key={mfr} value={mfr}>{mfr}</option>
                ))}
              </select>
              <select
                value={droneId}
                onChange={(e) => setDroneId(e.target.value)}
                className="w-full px-2 py-1.5 text-xs rounded border outline-none"
                style={{ backgroundColor: 'var(--color-surface)', borderColor: 'var(--color-border)', color: 'var(--color-text)' }}
                disabled={!selectedMfr}
              >
                <option value="">Modelo</option>
                {filteredDrones.map((d: Drone) => (
                  <option key={d.id} value={d.id}>{d.name}</option>
                ))}
              </select>
              {/* Compact cascade summary — single source, no duplicated profiles */}
              {missingCamera ? (
                <div
                  data-testid="missing-camera"
                  className="text-xs px-2 py-1.5 rounded leading-snug"
                  style={{ color: '#ffb74d', backgroundColor: 'rgba(255,183,77,0.12)' }}
                >
                  Esta aeronave no tiene cámara asociada en el catálogo. Selecciona otro modelo o registra una cámara para poder generar.
                </div>
              ) : drone && camera ? (
                <div className="text-xs px-1" style={{ color: 'var(--color-text-secondary)' }}>
                  Cámara: {camera.name}
                </div>
              ) : null}
            </section>

            {/* ── Geometría fuente ──────────────────────────────── */}
            <section className="space-y-1">
              {sectionTitle('Geometría')}
              {missionVariant === 'corridor' ? (
                <div className="text-xs space-y-1" style={{ color: 'var(--color-text-secondary)' }}>
                  <div>
                    Línea central:{' '}
                    {features.filter((f) => f.type === 'polyline' && f.completed && f.points.length >= 2).length > 0
                      ? 'trazada'
                      : useDrawStore.getState().currentFeature?.type === 'polyline' && (useDrawStore.getState().currentFeature?.points.length ?? 0) >= 2
                        ? 'en progreso'
                        : 'sin trazar'}
                  </div>
                  {homeControls}
                  <div className="flex gap-2 items-center">
                    <button
                      onClick={() => fileInputRef.current?.click()}
                      disabled={importingFile}
                      className="py-1 px-2 text-[11px] rounded font-medium border transition-colors disabled:opacity-40 hover:opacity-90"
                      style={{
                        backgroundColor: 'var(--color-surface)',
                        borderColor: 'var(--color-border)',
                        color: 'var(--color-text)',
                      }}
                    >
                      {importingFile ? 'Importando…' : '📂 Importar línea central'}
                    </button>
                    <input
                      ref={fileInputRef}
                      type="file"
                      hidden
                      accept=".geojson,.json,.kml,.kmz,.shp,.gpkg"
                      onChange={(e) => {
                        const f = e.target.files?.[0];
                        if (f) handleImportFile(f);
                        e.target.value = '';
                      }}
                    />
                  </div>
                  <div className="text-[10px] leading-relaxed">
                    Importar muestra la línea en el mapa (KML, KMZ, GeoPackage, GeoJSON,
                    Shapefile) — el plan se genera solo al pulsar Generar.
                  </div>
                </div>
              ) : (
                <div className="text-xs space-y-1" style={{ color: 'var(--color-text-secondary)' }}>
                  <div>Polígono: {polygonPoints ? `${polygonPoints.length} vértices` : 'sin dibujar'}</div>
                  {polygonArea && (
                    <div>
                      Área: <span className="font-mono">{polygonArea.m2.toFixed(0)} m²</span>
                      {' '}(<span className="font-mono">{polygonArea.ha.toFixed(2)} ha</span>)
                    </div>
                  )}
                </div>
              )}
            </section>

            {/* ── Fotogrametría: ENTRADA vs CALCULADO ────────────── */}
            <section className="space-y-2" data-testid="photogrammetry-section">
              {sectionTitle('Fotogrametría')}
              <div className="space-y-1.5">
                <div className="text-[10px] uppercase tracking-wide" style={{ color: 'var(--color-text-secondary)' }}>Entrada</div>
                {field('Altura (m)', altitude, setAltitude, { min: 10, max: 500, step: 5 })}
                {field('Overlap frontal %', overlapFrontal, setOverlapFrontal, { min: 50, max: 95, step: 1 })}
                {field('Overlap lateral %', overlapLateral, setOverlapLateral, { min: 30, max: 90, step: 1 })}
              </div>
              <div className="space-y-1.5 pt-1 border-t" style={{ borderColor: 'var(--color-border)' }}>
                <div className="text-[10px] uppercase tracking-wide" style={{ color: '#4f8cff' }}>Calculado (motor)</div>
                <CalcRow label="GSD" value={formatOrDash(!resultStale ? gridResult?.gsd : null, (v) => `${Number(v).toFixed(1)} cm/px`)} />
                <CalcRow
                  label="Footprint"
                  value={
                    !resultStale && gridResult
                      ? `${gridResult.footprint_width.toFixed(1)} × ${gridResult.footprint_height.toFixed(1)} m`
                      : '—'
                  }
                />
                <CalcRow label="Separación líneas" value={formatOrDash(!resultStale ? gridResult?.line_spacing : null, (v) => `${Number(v).toFixed(1)} m`)} />
                <CalcRow label="Separación fotos" value={formatOrDash(!resultStale ? gridResult?.photo_spacing : null, (v) => `${Number(v).toFixed(1)} m`)} />
                {!gridResult && (
                  <div className="text-[10px]" style={{ color: 'var(--color-text-secondary)' }}>
                    Se calculan al generar la misión.
                  </div>
                )}
              </div>
            </section>

            {/* ── Corredor: anchos ──────────────────────────────── */}
            {missionVariant === 'corridor' && (
              <section className="space-y-2">
                {sectionTitle('Ancho del corredor')}
                {field('Izquierda (m)', widthLeft, setWidthLeft, { min: 1, max: 10000, step: 1 })}
                {field('Derecha (m)', widthRight, setWidthRight, { min: 1, max: 10000, step: 1 })}
              </section>
            )}

            {/* ── Vuelo: modo altitud + patrón + orientación ────── */}
            <section className="space-y-2">
              {sectionTitle('Vuelo')}
              <div className="flex gap-2">
                {toggleBtn(altitudeMode === 'takeoff', () => setAltitudeMode('takeoff'), 'Despegue', 'takeoff')}
                {toggleBtn(altitudeMode === 'ground', () => setAltitudeMode('ground'), 'Suelo (AGL)', 'ground')}
              </div>
              {missionVariant === 'grid' && (
                <>
                  <div className="flex gap-2 pt-1">
                    {toggleBtn(gridType === 'simple', () => setGridType('simple'), 'Rejilla simple', 'simple')}
                    {toggleBtn(gridType === 'cross', () => setGridType('cross'), 'Cruzada', 'cross')}
                  </div>
                  <div className="space-y-1 pt-1" data-testid="rotation-control">
                    <label className="text-xs block" style={{ color: 'var(--color-text-secondary)' }}>
                      Orientación del barrido (grados)
                    </label>
                    <div className="flex gap-2 items-center">
                      <button
                        onClick={() => setGridRotationDeg(null)}
                        className={`px-2 py-1 text-[11px] rounded border font-medium ${
                          gridRotationDeg === null ? 'text-white' : ''
                        }`}
                        style={{
                          backgroundColor: gridRotationDeg === null ? '#4f8cff' : 'var(--color-surface)',
                          borderColor: 'var(--color-border)',
                          color: gridRotationDeg === null ? '#fff' : 'var(--color-text)',
                        }}
                      >
                        Auto
                      </button>
                      <input
                        type="number"
                        min={0}
                        max={359}
                        step={1}
                        value={gridRotationDeg ?? 0}
                        onChange={(e) =>
                          setGridRotationDeg(normalizeRotationDeg(e.target.valueAsNumber))
                        }
                        className="flex-1 px-2 py-1 text-xs rounded border outline-none"
                        style={{
                          backgroundColor: 'var(--color-surface)',
                          borderColor: gridRotationDeg !== null ? 'rgba(79,140,255,0.45)' : 'var(--color-border)',
                          color: 'var(--color-text)',
                        }}
                      />
                    </div>
                    <div className="text-[10px]" style={{ color: 'var(--color-text-secondary)' }}>
                      {gridRotationDeg === null
                        ? (flyTurns && droneId === 'dji-lito-x1'
                          ? 'AUTO compara pasadas, giros y trayectos desde y hacia Home. En Suelo incluye el relieve. Prioriza un solo KMZ y menos puntos entre rutas de tiempo similar.'
                          : 'El motor elige el ángulo óptimo.')
                        : `Barrido fijado a ${normalizeRotationDeg(gridRotationDeg)}°. La geometría dibujada no se modifica.`}
                    </div>
                  </div>
                </>
              )}
            </section>

            {/* ── Captura ───────────────────────────────────────── */}
            <CaptureModeCard drone={drone} camera={camera} />

            {/* ── Giros ─────────────────────────────────────────── */}
            <section className="space-y-2">
              {sectionTitle('Giros')}
              <TurnRadiusPanel />
              {droneId === 'dji-lito-x1' && (
                <div className="space-y-2 text-xs p-2 border rounded">
                  {missionVariant === 'corridor' && droneId === 'dji-lito-x1' && (
                    <label className="flex gap-2 items-center">
                      <input type="checkbox" checked={corridorExterior} disabled={generating}
                        onChange={e => setCorridorExterior(e.target.checked)} />
                      Prolongar extremos · AUTO y Tiempo · Controles interiores en Suelo para B2
                    </label>
                  )}
                  {missionVariant === 'grid' && <>
                  <label className="flex gap-2 items-center">
                    <input type="checkbox" checked={flyTurns} disabled={generating}
                      onChange={e => { setFlyTurns(e.target.checked); }} />
                    Giros continuos DJI Fly (experimental)
                  </label>
                  {flyTurns && gridType === 'cross' && <p className="text-amber-500">Dos barridos a 90° con un solo Home. Revisa el enlace naranja en tierra antes de usar la misión.</p>}
                  {flyTurns && <p>Rejilla simple o cruzada · Tiempo · AUTO o MANUAL. Los giros salen del área de captura. Revisa el espacio exterior antes de transferir.</p>}
                  {flyTurns && <>
                    <label><input type="checkbox" checked={nativeTurns} disabled={generating}
                      onChange={e => setNativeTurns(e.target.checked)} /> Giros nativos · sin puntos sobre el arco</label>
                    {nativeTurns && <p>Prueba en tierra · Variante A en Android. DJI Fly determina la curva real.</p>}
                  </>}
                  </>}
                  {missionVariant === 'grid' && flyTurns && homeControls}
                </div>
              )}
            </section>

            <AdSlot slotId="properties-rectangle" format="rectangle" className="py-2" />
          </div>
        )}
      </div>

      {/* Sticky action footer — Fase 17E §4: Generar/Regenerar + Guardar
          siempre visibles sin depender del scroll. */}
      {tab === 'plan' && (
        <div
          data-testid="plan-actions"
          className="shrink-0 border-t p-3 space-y-2"
          style={{ borderColor: 'var(--color-border)', backgroundColor: 'var(--color-panel)' }}
        >
          {isStale && (
            <div
              className="text-xs px-2 py-1.5 rounded"
              style={{ color: '#ff9100', backgroundColor: 'rgba(255,145,0,0.12)' }}
            >
              Los resultados visibles quedaron desactualizados. Pulsa Regenerar para recalcular.
            </div>
          )}

          {error && (
            <div className="text-xs p-2 rounded" style={{ color: '#ff5252', backgroundColor: 'rgba(255,82,82,0.1)' }}>
              {error}
            </div>
          )}

          <button
            onClick={handleGenerate}
            disabled={!canGenerate || generating}
            data-testid="generate-button"
            className="w-full py-2 text-xs rounded font-medium text-white transition-opacity disabled:opacity-40 hover:opacity-90 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[#4f8cff]"
            style={{ backgroundColor: '#4f8cff' }}
          >
            {generating ? 'Generando…' : isStale ? 'Regenerar' : 'Generar plan'}
          </button>

          <button
            onClick={async () => {
              setSaving(true);
              setSavedMsg(null);
              try {
                await saveMission();
                setSavedMsg('Guardada ✓');
              } catch {
                setSavedMsg('Error al guardar');
              } finally {
                setSaving(false);
              }
            }}
            disabled={saving}
            data-testid="save-button"
            className="w-full py-2 text-xs rounded font-medium text-white transition-opacity disabled:opacity-40 hover:opacity-90 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[#00c853]"
            style={{ backgroundColor: '#00c853' }}
          >
            {saving ? 'Guardando…' : 'Guardar misión'}
          </button>
          {savedMsg && (
            <div
              className="text-xs"
              style={{
                color:
                  savedMsg === 'Guardada ✓'
                    ? '#00c853'
                    : savedMsg === 'Error al guardar'
                      ? '#ff5252'
                      : 'var(--color-text-secondary)',
              }}
            >
              {savedMsg}
            </div>
          )}
        </div>
      )}
    </aside>
  );
}

function CalcRow({ label, value }: { label: string; value: string }) {
  return (
    <div className="flex justify-between gap-2 text-xs pl-2">
      <span style={{ color: 'var(--color-text-secondary)' }}>{label}</span>
      <span className="font-mono" style={{ color: 'var(--color-text)' }} data-testid={`calc-${label}`}>{value}</span>
    </div>
  );
}
