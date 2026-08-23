import { useEffect, useCallback, useMemo, useRef, useState } from 'react';
import { api } from '@/shared/utils/api';
import { useExportStore, buildExportData, COMPAT_COLORS } from './exportStore';
import { useMissionStore } from '@/modules/missions/planningStore';
import { useProjectStore } from '@/modules/projects/store';
import { useMissionListStore } from '@/modules/missions/missionListStore';
import { useTurnRadiusStore } from '@/modules/planning/turnRadiusStore';
import { buildTurnRadiusConfig, missionTypeLabel } from '@/shared/utils/turnRadius';
import type { Drone, ExportFormatCheckItem } from '@/shared/types/project';
import {
  sanitizeFilenamePart,
  buildM2dFilename,
  parsePersistedUmm,
  exportGate,
} from './exportMission';

function downloadBlob(blob: Blob, filename: string) {
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = filename;
  a.click();
  URL.revokeObjectURL(url);
}

function fmtNum(v: number | null | undefined, unit = '', digits = 1): string {
  if (v == null || !Number.isFinite(v)) return '—';
  return `${v.toFixed(digits)}${unit ? ` ${unit}` : ''}`;
}

function fmtDuration(sec: number | null | undefined): string {
  if (sec == null || !Number.isFinite(sec) || sec <= 0) return '—';
  const m = Math.floor(sec / 60);
  const s = Math.round(sec % 60);
  return m > 0 ? `${m} min ${s} s` : `${s} s`;
}

export default function ExportPanel() {
  const {
    formats, selectedFormats, status, progress, error, checks,
    lchmPathMode, lchmHeadingMode, lchmPhotoMode, lchmPhotoDistance,
    setFormats, setChecks, toggleFormat, selectAll, deselectAll,
    setStatus, setProgress, setError, reset,
    setLchmPathMode, setLchmHeadingMode, setLchmPhotoMode, setLchmPhotoDistance,
  } = useExportStore();

  const project = useProjectStore(
    (s) => s.projects.find((p) => p.id === s.selectedProjectId) ?? null
  );
  const mission = useMissionListStore(
    (s) => s.missions.find((m) => m.id === s.selectedMissionId) ?? null
  );
  const gridResult = useMissionStore((s) => s.gridResult);
  const dirty = useMissionStore((s) => s.dirty);

  // Fase 15D — the export source is the UMM persisted in the saved mission.
  const umm = useMemo(() => (mission ? parsePersistedUmm(mission) : null), [mission]);

  const gate = useMemo(
    () =>
      exportGate({
        hasProject: !!project,
        hasMission: !!mission,
        hasUmm: !!umm,
        dirty,
      }),
    [project, mission, umm, dirty]
  );

  const lchmSelected = selectedFormats.includes('litchi_lchm');
  const m2dSelected = selectedFormats.includes('m2d');

  useEffect(() => {
    api.export.listFormats().then(setFormats).catch(() => {});
  }, [setFormats]);

  // Fase 15D — .m2d is the native format and starts selected.
  const preselectedRef = useRef(false);
  useEffect(() => {
    if (!preselectedRef.current && formats.length > 0 && useExportStore.getState().selectedFormats.length === 0) {
      preselectedRef.current = true;
      toggleFormat('m2d');
    }
  }, [formats, toggleFormat]);

  // Fase 15D — contextual filename base: `{Project}_{Mission}_v{N}`.
  const baseName = project && mission
    ? `${sanitizeFilenamePart(project.name)}_${sanitizeFilenamePart(mission.name)}_v${mission.mission_version ?? 1}`
    : 'mission';

  const dronesRef = useRef<Drone[] | null>(null);

  const getDrones = useCallback(async (): Promise<Drone[]> => {
    if (!dronesRef.current) {
      try {
        dronesRef.current = await api.drones.list();
      } catch {
        dronesRef.current = [];
      }
    }
    return dronesRef.current;
  }, []);

  // Legacy flat payload — only used by the non-native exporters that still
  // consume /export/{fmt} and /export/multi. .m2d never goes through here.
  const buildLegacyPayload = useCallback(async () => {
    if (!gridResult || !project) return null;
    const drones = await getDrones();
    const droneId = useMissionStore.getState().droneId;
    const drone = drones.find((d) => d.id === droneId);
    const ci = gridResult.capture_interval;
    let photoCapture: Record<string, unknown> | undefined;
    if (lchmPhotoMode === 'TIME') {
      const rec = ci?.recommended_interval_s;
      if (rec != null) {
        photoCapture = { mode: 'TIME', time_interval_s: rec };
      }
    } else if (lchmPhotoMode === 'DISTANCE') {
      const dist = parseFloat(lchmPhotoDistance);
      if (Number.isFinite(dist) && dist > 0) {
        photoCapture = { mode: 'DISTANCE', distance_interval_m: dist };
      }
    }
    const trState = useTurnRadiusStore.getState();
    const variant = useMissionStore.getState().missionVariant;
    const turnRadius = trState.mode !== 'NONE'
      ? buildTurnRadiusConfig(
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
          gridResult.recommended_speed_ms ?? 0,
          {
            mission_type: missionTypeLabel(variant),
            line_spacing: gridResult.line_spacing ?? 0,
            flight_lines_geojson: variant === 'corridor' ? gridResult.geometry?.flight_lines_geojson : undefined,
          },
        )
      : undefined;
    return {
      ...buildExportData(gridResult, project.name, {
        path_mode: lchmPathMode,
        heading_mode: lchmHeadingMode,
        photo_capture: photoCapture,
        turn_radius: turnRadius,
      }),
      altitude_mode: useMissionStore.getState().altitudeMode,
      drone_name: drone?.name ?? droneId,
    };
  }, [gridResult, project, lchmPathMode, lchmHeadingMode, lchmPhotoMode, lchmPhotoDistance, getDrones]);

  // Fase 15D — readiness via /export/check-umm against the persisted UMM.
  useEffect(() => {
    if (!umm || selectedFormats.length === 0 || dirty) return;
    let cancelled = false;
    api.export
      .checkUmm({ mission: umm, formats: selectedFormats })
      .then((resp) => {
        if (cancelled || !resp) return;
        const items: ExportFormatCheckItem[] = resp.items.map((it) => ({
          id: it.id,
          name: it.name,
          extension: it.extension,
          warnings: it.warnings.map((w) => ({
            code: String((w as any).code ?? ''),
            message: String((w as any).message ?? ''),
          })),
        })) as ExportFormatCheckItem[];
        setChecks(items);
      })
      .catch(() => {});
    return () => {
      cancelled = true;
    };
  }, [umm, selectedFormats, dirty, setChecks]);

  // Fase 15D — pre-export summary, built exclusively from persisted data.
  const [aircraftName, setAircraftName] = useState<string>('—');
  useEffect(() => {
    let cancelled = false;
    let droneId: string | null = null;
    try {
      droneId = mission?.parameters_json ? JSON.parse(mission.parameters_json).drone_id ?? null : null;
    } catch {
      droneId = null;
    }
    if (!mission || !droneId) {
      setAircraftName('—');
      return;
    }
    getDrones().then((ds) => {
      if (cancelled) return;
      setAircraftName(ds.find((d) => d.id === droneId)?.name ?? String(droneId));
    });
    return () => {
      cancelled = true;
    };
  }, [mission, getDrones]);

  const summary = useMemo(() => {
    if (!umm) return null;
    const wpCount = Array.isArray(umm.waypoints) ? (umm.waypoints as unknown[]).length : null;
    return {
      aircraft: aircraftName,
      altitude: gridResult?.waypoints?.[0]?.altitude,
      waypoints: wpCount,
      distance: gridResult?.total_distance,
      duration: gridResult?.estimated_time_sec,
      gsd: gridResult?.gsd,
      capture:
        gridResult?.capture_interval?.recommended_interval_s != null
          ? `${gridResult.capture_interval.recommended_interval_s} s`
          : '—',
      turn:
        gridResult?.turn_radius_result && gridResult.turn_radius_result.mode !== 'NONE'
          ? `${gridResult.turn_radius_result.mode} · R=${fmtNum(gridResult.turn_radius_result.radius_m, 'm')}`
          : '—',
    };
  }, [umm, aircraftName, gridResult]);

  const sortedFormats = useMemo(() => {
    const native = formats.filter((f) => f.id === 'm2d');
    const rest = formats.filter((f) => f.id !== 'm2d');
    return [...native, ...rest];
  }, [formats]);

  const handleExport = useCallback(async () => {
    if (!gate.allowed || !project || !mission || !umm || selectedFormats.length === 0) return;
    setStatus('exporting');
    setProgress(0);
    setError(null);

    try {
      const totalSteps = (selectedFormats.includes('m2d') ? 1 : 0) + (selectedFormats.filter((f) => f !== 'm2d').length > 0 ? 1 : 0);

      // Native format → POST /export/umm/m2d with the persisted UMM.
      // The saved mission lineage anchors the exporter identity
      // (M2dExporter treats payload.mission_id as authoritative), so every
      // .m2d of this mission shares one lineage across versions/exports.
      if (selectedFormats.includes('m2d')) {
        const anchorId = mission.lineage_id || mission.id;
        // Fase 16B — the mission row is also the source of the normative
        // name (planning responses carry no name); injected next to the
        // lineage anchor exactly like mission_id.
        const blob = await api.export.umm('m2d', { mission: { ...umm, mission_id: anchorId, name: mission.name } });
        downloadBlob(blob, buildM2dFilename(project.name, mission.name, mission.mission_version));
        setProgress(Math.round((1 / Math.max(totalSteps, 1)) * 100));
      }

      const others = selectedFormats.filter((f) => f !== 'm2d');
      if (others.length > 0) {
        const data = await buildLegacyPayload();
        if (!data) throw new Error('No mission data');
        if (others.length === 1) {
          const blob = await api.export.format(others[0], data);
          const fmt = formats.find((f) => f.id === others[0]);
          const filename = others[0] === 'litchi_lchm'
            ? `${baseName}_litchi.lchm`
            : `${baseName}${fmt?.extension || '.dat'}`;
          downloadBlob(blob, filename);
        } else {
          const blob = await api.export.multi({ ...data, formats: others });
          downloadBlob(blob, `${baseName}_map2drone.zip`);
        }
      }

      setProgress(100);
      setStatus('done');
    } catch (err: any) {
      setError(err.message || 'Export failed');
      setStatus('error');
    }
  }, [gate, project, mission, umm, selectedFormats, formats, baseName, buildLegacyPayload, setStatus, setProgress, setError]);

  return (
    <div className="space-y-3 p-3" style={{ color: 'var(--color-text)' }}>
      <div className="text-xs font-medium" style={{ color: 'var(--color-text-secondary)' }}>
        EXPORTAR
      </div>

      {/* Contexto: Proyecto / Misión / Tipo · versión */}
      {!project && (
        <div className="text-xs rounded p-2 border" style={{ borderColor: 'var(--color-border)', color: 'var(--color-text-secondary)' }}>
          Selecciona un proyecto para exportar.
        </div>
      )}
      {project && !mission && (
        <div className="text-xs rounded p-2 border" style={{ borderColor: 'var(--color-border)', color: 'var(--color-text-secondary)' }}>
          Selecciona o guarda una misión antes de exportar.
        </div>
      )}
      {project && mission && (
        <div className="rounded border p-2 space-y-0.5" style={{ borderColor: 'var(--color-border)' }}>
          <div className="text-xs font-semibold truncate">{project.name}</div>
          <div className="text-xs truncate" style={{ color: 'var(--color-text-secondary)' }}>
            {mission.name} ·{' '}
            {mission.mission_type === 'LINEAR_CORRIDOR' || mission.mission_type === 'linear_corridor'
              ? 'Corredor'
              : 'Área'}{' '}
            · v{mission.mission_version ?? 1}
          </div>
          {dirty && (
            <div className="text-[10px] mt-1 px-1.5 py-1 rounded" style={{ backgroundColor: 'rgba(255,145,0,0.15)', color: '#ffb74d' }}>
              Cambios sin guardar
            </div>
          )}
        </div>
      )}

      {/* Resumen previo (datos persistidos; ausentes → —) */}
      {mission && summary && (
        <div className="rounded border p-2 grid grid-cols-2 gap-x-2 gap-y-1 text-[10px]" style={{ borderColor: 'var(--color-border)' }}>
          <span style={{ color: 'var(--color-text-secondary)' }}>Aeronave</span>
          <span className="truncate text-right">{summary.aircraft}</span>
          <span style={{ color: 'var(--color-text-secondary)' }}>Altura</span>
          <span className="text-right">{summary.altitude != null ? fmtNum(summary.altitude, 'm') : '—'}</span>
          <span style={{ color: 'var(--color-text-secondary)' }}>Waypoints</span>
          <span className="text-right">{summary.waypoints ?? '—'}</span>
          <span style={{ color: 'var(--color-text-secondary)' }}>Distancia</span>
          <span className="text-right">{summary.distance != null ? fmtNum(summary.distance, 'm') : '—'}</span>
          <span style={{ color: 'var(--color-text-secondary)' }}>Duración</span>
          <span className="text-right">{fmtDuration(summary.duration)}</span>
          <span style={{ color: 'var(--color-text-secondary)' }}>GSD</span>
          <span className="text-right">{summary.gsd != null ? fmtNum(summary.gsd, 'cm/px', 2) : '—'}</span>
          <span style={{ color: 'var(--color-text-secondary)' }}>Captura</span>
          <span className="text-right">{summary.capture}</span>
          <span style={{ color: 'var(--color-text-secondary)' }}>Giros</span>
          <span className="truncate text-right">{summary.turn}</span>
        </div>
      )}

      {/* Formatos: nativo primero, luego los demás */}
      {mission && (
        <>
          <div className="space-y-1">
            <div className="flex items-center justify-between">
              <span className="text-xs font-medium" style={{ color: 'var(--color-text-secondary)' }}>
                Formato nativo
              </span>
            </div>
            {sortedFormats
              .filter((f) => f.id === 'm2d')
              .map((fmt) => {
                const sel = selectedFormats.includes(fmt.id);
                const check = checks[fmt.id];
                const warnings = sel && check ? check.warnings : [];
                return (
                  <div key={fmt.id}>
                    <div
                      className="w-full rounded text-xs text-left border transition-colors"
                      style={{
                        backgroundColor: sel ? 'rgba(0,200,83,0.08)' : 'transparent',
                        borderColor: sel ? '#00c853' : 'var(--color-border)',
                        color: 'var(--color-text)',
                      }}
                    >
                      <button onClick={() => toggleFormat(fmt.id)} className="w-full flex items-center gap-2 px-2 py-1.5 text-left">
                        <span
                          className="w-2.5 h-2.5 rounded-full shrink-0"
                          style={{ backgroundColor: sel ? '#00c853' : 'transparent', border: '1px solid #00c853' }}
                        />
                        <div className="flex-1 min-w-0">
                          <div className="flex items-center gap-1.5">
                            <span className="font-medium truncate">Map2Drone Mission (.m2d)</span>
                            <span className="px-1 py-px rounded text-[9px] font-semibold shrink-0 text-white" style={{ backgroundColor: '#00c853' }}>
                              Formato nativo
                            </span>
                          </div>
                          <div className="text-[10px] opacity-60 truncate">Recomendado para Map2Drone Flight</div>
                        </div>
                        <span className="text-[10px] opacity-40 font-mono">.m2d</span>
                      </button>
                      {warnings.map((w: any, wi) => (
                        <div key={`m2d-w-${wi}`} className="flex gap-1.5 text-[10px] leading-snug rounded px-1.5 py-1 mx-2 mb-2" style={{ backgroundColor: 'rgba(255,145,0,0.15)', color: '#ffb74d' }}>
                          <span className="shrink-0">⚠</span>
                          <span>{String(w.message)}</span>
                        </div>
                      ))}
                    </div>
                  </div>
                );
              })}
          </div>

          <div className="space-y-1">
            <div className="flex items-center justify-between">
              <span className="text-xs font-medium" style={{ color: 'var(--color-text-secondary)' }}>
                Otros formatos ({selectedFormats.filter((f) => f !== 'm2d').length}/{Math.max(formats.length - 1, 0)})
              </span>
              <div className="flex gap-2">
                <button onClick={selectAll} className="text-[10px] underline opacity-60 hover:opacity-100">Todos</button>
                <button onClick={deselectAll} className="text-[10px] underline opacity-60 hover:opacity-100">Ninguno</button>
              </div>
            </div>
            <div className="space-y-1 max-h-60 overflow-y-auto">
              {sortedFormats
                .filter((f) => f.id !== 'm2d')
                .map((fmt) => {
                  const sel = selectedFormats.includes(fmt.id);
                  const compat = fmt.compatibility;
                  const compatColor = compat ? (COMPAT_COLORS[compat.category] || '#9e9e9e') : '#9e9e9e';
                  const check = checks[fmt.id];
                  const warnings = sel && check ? check.warnings : [];
                  return (
                    <div
                      key={fmt.id}
                      className="w-full rounded text-xs text-left border transition-colors"
                      style={{
                        backgroundColor: sel ? 'var(--color-surface)' : 'transparent',
                        borderColor: sel ? '#4f8cff' : 'var(--color-border)',
                        color: 'var(--color-text)',
                      }}
                    >
                      <button onClick={() => toggleFormat(fmt.id)} className="w-full flex items-center gap-2 px-2 py-1.5 text-left">
                        <span
                          className="w-2.5 h-2.5 rounded-full shrink-0"
                          style={{ backgroundColor: sel ? '#4f8cff' : 'transparent', border: '1px solid var(--color-border)' }}
                        />
                        <div className="flex-1 min-w-0">
                          <div className="flex items-center gap-1.5">
                            <span className="font-medium truncate">{fmt.name}</span>
                            {compat && (
                              <span className="px-1 py-px rounded text-[9px] font-semibold shrink-0 text-white" style={{ backgroundColor: compatColor }}>
                                {compat.label}
                              </span>
                            )}
                          </div>
                          <div className="text-[10px] opacity-60 truncate">{fmt.description}</div>
                        </div>
                        <span className="text-[10px] opacity-40 font-mono">{fmt.extension}</span>
                      </button>
                      {sel && warnings.map((w: any, wi) => (
                        <div
                          key={`${fmt.id}-${wi}`}
                          className="flex gap-1.5 text-[10px] leading-snug rounded px-1.5 py-1 mx-2 mb-2"
                          style={
                            w.code === 'not_a_mission' || w.code === 'no_mavlink_framing'
                              ? { backgroundColor: 'rgba(229,57,53,0.15)', color: '#ff6b6b' }
                              : { backgroundColor: 'rgba(255,145,0,0.15)', color: '#ffb74d' }
                          }
                        >
                          <span className="shrink-0">⚠</span>
                          <span>{String(w.message)}</span>
                        </div>
                      ))}
                    </div>
                  );
                })}
            </div>
          </div>
        </>
      )}

      {lchmSelected && (
        <div className="space-y-2 rounded border p-2" style={{ borderColor: 'var(--color-border)' }}>
          <div className="text-xs font-medium" style={{ color: 'var(--color-text-secondary)' }}>
            Litchi LCHM options
          </div>
          <div className="grid grid-cols-2 gap-2">
            <div className="space-y-1">
              <label className="text-xs block" style={{ color: 'var(--color-text-secondary)' }}>Path mode</label>
              <select value={lchmPathMode} onChange={(e) => setLchmPathMode(e.target.value)} className="w-full px-2 py-1.5 text-xs rounded border" style={{ backgroundColor: 'var(--color-surface)', borderColor: 'var(--color-border)', color: 'var(--color-text)' }}>
                <option value="STRAIGHT">Recto (Straight)</option>
                <option value="CURVED_TURNS">Curvo (Curved)</option>
              </select>
            </div>
            <div className="space-y-1">
              <label className="text-xs block" style={{ color: 'var(--color-text-secondary)' }}>Heading mode</label>
              <select value={lchmHeadingMode} onChange={(e) => setLchmHeadingMode(e.target.value)} className="w-full px-2 py-1.5 text-xs rounded border" style={{ backgroundColor: 'var(--color-surface)', borderColor: 'var(--color-border)', color: 'var(--color-text)' }}>
                <option value="FOLLOW_PATH">Seguir camino</option>
                <option value="CUSTOM_POI">Personalizado (POI)</option>
              </select>
            </div>
          </div>
          <div className="space-y-1">
            <label className="text-xs block" style={{ color: 'var(--color-text-secondary)' }}>Photo capture</label>
            <div className="grid grid-cols-3 gap-1">
              {[
                ['NONE', 'Sin fotos'],
                ['TIME', 'Tiempo'],
                ['DISTANCE', 'Distancia'],
              ].map(([value, label]) => (
                <label
                  key={value}
                  className="flex items-center justify-center gap-1 text-[10px] rounded px-1.5 py-1 border cursor-pointer"
                  style={{
                    backgroundColor: lchmPhotoMode === value ? 'rgba(79,140,255,0.12)' : 'transparent',
                    borderColor: lchmPhotoMode === value ? '#4f8cff' : 'var(--color-border)',
                    color: 'var(--color-text)',
                  }}
                >
                  <input type="radio" name="lchmPhotoMode" value={value} checked={lchmPhotoMode === value} onChange={() => setLchmPhotoMode(value)} className="sr-only" />
                  {label}
                </label>
              ))}
            </div>
            {lchmPhotoMode === 'DISTANCE' && (
              <input
                type="number"
                min="0"
                step="0.5"
                value={lchmPhotoDistance}
                onChange={(e) => setLchmPhotoDistance(e.target.value)}
                placeholder="Distancia entre fotos (m)"
                className="w-full px-2 py-1.5 text-xs rounded border"
                style={{ backgroundColor: 'var(--color-surface)', borderColor: 'var(--color-border)', color: 'var(--color-text)' }}
              />
            )}
          </div>
        </div>
      )}

      {dirty && mission && (
        <div className="text-xs p-2 rounded" style={{ backgroundColor: 'rgba(255,145,0,0.12)', color: '#ffb74d' }}>
          La misión tiene cambios sin guardar. Guarda antes de exportar.
        </div>
      )}

      {!gate.allowed && !dirty && gate.reason && mission && (
        <div className="text-xs p-2 rounded" style={{ backgroundColor: 'rgba(255,145,0,0.12)', color: '#ffb74d' }}>
          {gate.reason}
        </div>
      )}

      {error && (
        <div className="text-xs p-2 rounded" style={{ backgroundColor: 'rgba(255,0,0,0.1)', color: '#ff4444' }}>
          {error}
        </div>
      )}

      {status === 'exporting' && (
        <div className="space-y-1">
          <div className="text-xs opacity-60">Exportando... {progress}%</div>
          <div className="h-1.5 rounded-full overflow-hidden" style={{ backgroundColor: 'var(--color-border)' }}>
            <div className="h-full rounded-full transition-all" style={{ width: `${progress}%`, backgroundColor: '#00c853' }} />
          </div>
        </div>
      )}

      <button
        onClick={handleExport}
        disabled={!gate.allowed || status === 'exporting' || selectedFormats.length === 0}
        className="w-full py-2 text-xs rounded font-medium text-white transition-opacity disabled:opacity-40 hover:opacity-90"
        style={{ backgroundColor: '#00c853' }}
      >
        {status === 'exporting'
          ? 'Exportando...'
          : !gate.allowed
            ? 'Exportación bloqueada'
            : selectedFormats.length === 1 && m2dSelected
              ? 'Exportar .m2d'
              : selectedFormats.length === 1
                ? `Exportar ${formats.find((f) => f.id === selectedFormats[0])?.name || ''}`
                : `Exportar ${selectedFormats.length} formatos`}
      </button>

      {status === 'done' && (
        <div className="text-xs text-center" style={{ color: '#00c853' }}>
          Export completed successfully
        </div>
      )}

      <div className="text-[10px] leading-snug rounded p-2 space-y-1" style={{ color: '#ffb74d', backgroundColor: 'rgba(255,145,0,0.12)' }}>
        <div className="flex gap-1.5">
          <span className="shrink-0">⚠</span>
          <span>
            Este plan es una propuesta de cálculo automático. Verifique las condiciones reales
            de vuelo, obstáculos, restricciones de espacio aéreo y normativa aeronáutica local
            antes de volar. El operador es responsable de la seguridad de personas, bienes y del
            cumplimiento de la ley.
          </span>
        </div>
      </div>
    </div>
  );
}
