import GroundProfile from './GroundProfile';
import { useMissionStore } from '@/modules/missions/planningStore';
import type { GridResult } from '@/shared/types/project';
import {
  formatOrDash,
  translateEngineWarning,
  captureSummaryRows,
} from './generateRequest';
import WaypointTable from './WaypointTable';
import EngineNoticeList, { type EngineNotice } from '@/shared/components/EngineNotice';

function fmt(n: number | null | undefined, digits = 1, unit = ''): string {
  return formatOrDash(n, (v) => `${Number(v).toFixed(digits)}${unit}`);
}

function Metric({ label, value }: { label: string; value: string }) {
  return (
    <div className="flex justify-between gap-2 text-xs">
      <span style={{ color: 'var(--color-text-secondary)' }}>{label}</span>
      <span className="font-mono" data-testid={`metric-${label}`}>{value}</span>
    </div>
  );
}

/**
 * Fase 17C — RESULTADOS tab. Every value comes from the engine response;
 * absent values render as '—', never as invented zeros. Warnings are shown
 * in operator language with the technical detail preserved.
 */
export default function ResultsView() {
  const gridResult = useMissionStore((s) => s.gridResult);
  const resultStale = useMissionStore((s) => s.resultStale);
  const droneId = useMissionStore((s) => s.droneId);
  const captureMode = useMissionStore((s) => s.captureMode);

  if (!gridResult) return null;
  const r: GridResult = gridResult;

  const isCorridor = r.corridor_length_m != null;
  const captureRows = resultStale ? null : captureSummaryRows(captureMode, r.capture_interval);
  const warnings = r.warnings ?? [];
  const trWarnings = r.turn_radius_warnings ?? [];
  const trResult = !resultStale && r.turn_radius_result ? r.turn_radius_result : null;
  const fly = trResult?.fly_route;
  const wpCount = r.waypoints?.length ?? 0;

  // Fase 17E §8 — unified engine notices (Spanish first, technical secondary).
  const toNotices = (raw: string[]): EngineNotice[] =>
    raw.map((w) => {
      if (w.startsWith('Rejilla cruzada experimental')) return { level: 'warning', message: w };
      const translated = translateEngineWarning(w);
      return translated
        ? { level: 'warning' as const, message: translated, technical: w }
        : { level: 'warning' as const, message: 'Aviso del motor de planificación.', technical: w };
    });
  const trNotices = toNotices(trWarnings);
  const warningNotices = toNotices(warnings.filter(w=>!w.startsWith('Giros exteriores')));

  return (
    <div className="space-y-3 p-2 overflow-y-auto" data-testid="results-view">
      {resultStale && (
        <div
          data-testid="stale-banner"
          className="px-2 py-1.5 rounded text-xs font-medium"
          style={{ color: '#ff9100', backgroundColor: 'rgba(255,145,0,0.12)' }}
        >
          Los parámetros cambiaron después de generar. Estos resultados pueden estar
          desactualizados: pulsa Regenerar.
        </div>
      )}

      {!resultStale && <div className="grid grid-cols-2 gap-2">
        {[
          ['Distancia', fmt(r.total_distance,0,' m')],
          ['Tiempo en ruta', r.estimated_time_sec == null ? '—' : Math.floor(Math.round(r.estimated_time_sec)/60)+' min '+Math.round(r.estimated_time_sec)%60+' s'],
          ['Velocidad recomendada', fmt(r.recommended_speed_ms,1,' m/s')],
          ['Fotos estimadas', String(r.photo_count ?? '—')],
        ].map(([label,value])=><div key={label} className="rounded-lg px-2 py-2" style={{background:'rgba(79,140,255,.12)'}}>
          <div className="text-[11px] opacity-80">{label}</div><strong className="text-sm tabular-nums">{value}</strong>
        </div>)}
      </div>}
      {!resultStale && fly && <GroundProfile result={r}/>}
      <section className="space-y-1">
        <h4 className="text-xs font-semibold" style={{ color: 'var(--color-text)' }}>Resumen del vuelo</h4>
        <Metric label="Waypoints" value={String(r.waypoints?.length ?? 0)} />
        {fly && <>
          {fly.cross && <div className="rounded p-2 space-y-1 text-xs border border-amber-500">
            <strong>Rejilla cruzada · dos barridos</strong>
            <Metric label="Orientaciones" value={`${r.sweep_deg}° / ${fly.cross.second_angle_deg}°`} />
            <Metric label={`Enlace WP ${fly.cross.start_index + 1} → ${fly.cross.end_index + 1}`} value={fmt(fly.cross.distance_m,1,' m')} />
            {fly.auto?.routes_compared != null && <Metric label="Rutas comparadas" value={String(fly.auto.routes_compared)} />}
            {fly.auto && fly.cross.samples != null && fly.cross.samples > 0 && <>
              <Metric label="Puntos internos del enlace" value={`${fly.cross.end_index - fly.cross.start_index - 1} de ${fly.cross.samples}`} />
              <Metric label="Error de interpolación del enlace" value={fmt(fly.cross.interpolation_error_m,2,' m')} />
            </>}
            <p>Tramo naranja de transición. Comprueba su trayectoria y alturas en DJI Fly en tierra.</p>
          </div>}
          {fly.auto && <>
            <Metric label="Orientaciones válidas" value={String(fly.auto.compared)} />
            {fly.auto.home_distance_m != null && (
              <Metric label="Home · ida y vuelta estimada" value={fmt(fly.auto.home_distance_m, 0, ' m')} />
            )}
            {fly.max_interpolation_error_m != null && (
              <Metric label="Ascenso + descenso en ruta" value={fmt(fly.auto.profile_change_m, 1, ' m')} />
            )}
          </>}
          {fly.max_interpolation_error_m != null && <>
            <Metric label="Muestras del terreno" value={String(fly.sampled_points)} />
            <Metric label="Error máx. de interpolación DEM" value={fmt(fly.max_interpolation_error_m, 2, ' m')} />
          </>}
          {fly.profile === 'lito-native-v1' && <p>Giros nativos · Solo prueba en tierra. Distancia y tiempo según segmentos rectos. Curva real pendiente de verificar.</p>}
          {fly.guard_distance_m != null && <Metric label="Controles en las pasadas" value={`${fly.line_guards} a ${fly.guard_distance_m} m`} />}
          {fly.turn_controls != null && <Metric label="Puntos auxiliares de giro" value={String(fly.turn_controls)} />}
          <p className="text-[11px] opacity-80">Tiempo solo en ruta. No incluye reserva, aproximación ni regreso.</p>
          <Metric label="Waypoints por KMZ DJI Fly" value={`${wpCount} / 200`} />
          {wpCount > 200 && <p className="text-xs text-amber-500">
            Puedes guardar el plan completo. Para DJI Fly divide el área en misiones de hasta 200 puntos.
          </p>}
        </>}
        {resultStale && <>
        <Metric label="Distancia total" value={fmt(r.total_distance, 0, ' m')} />
        <Metric
          label="Tiempo de ruta estimado"
          value={formatOrDash(r.estimated_time_sec, (v) => {
            const min = Math.floor(Math.round(Number(v)) / 60);
            const sec = Math.round(Number(v)) % 60;
            return `${min}m ${sec}s`;
          })}
        />
        </>}
        <Metric label="Baterías" value={String(r.battery_count ?? '—')} />
        {resultStale && <Metric
          label="Velocidad recomendada"
          value={fmt(resultStale ? null : r.recommended_speed_ms, Number.isInteger(r.recommended_speed_ms) ? 0 : 2, ' m/s')}
        />}
        {!resultStale && droneId === 'dji-lito-x1' && !Number.isInteger(r.recommended_speed_ms) && (
          <p className="text-xs" style={{ color: '#ffb74d' }}>
            Plan anterior con velocidad decimal. Vuelve a generar para recalcular la misión con velocidad entera.
          </p>
        )}
        {!resultStale && r.speed_limiting_factor && (
          <Metric label="Factor limitante" value={r.speed_limiting_factor} />
        )}
      </section>

      <section className="space-y-1">
        <h4 className="text-xs font-semibold" style={{ color: 'var(--color-text)' }}>Fotogrametría (calculado)</h4>
        <Metric label="GSD" value={fmt(resultStale ? null : r.gsd, 1, ' cm/px')} />
        <Metric
          label="Footprint"
          value={
            resultStale || (r.footprint_width == null && r.footprint_height == null)
              ? '—'
              : `${r.footprint_width.toFixed(1)} × ${r.footprint_height.toFixed(1)} m`
          }
        />
        <Metric label="Separación entre líneas" value={fmt(resultStale ? null : r.line_spacing, 1, ' m')} />
        {!isCorridor && (
          <>
            <Metric label="Líneas de vuelo" value={resultStale ? '—' : String(r.num_lines ?? '—')} />
            <Metric
              label="Orientación aplicada"
              value={resultStale ? '—' : formatOrDash(r.sweep_deg, (v) => `${Number(Number(v).toFixed(1))}°`)}
            />
          </>
        )}
      </section>

      <section className="space-y-1">
        <h4 className="text-xs font-semibold" style={{ color: 'var(--color-text)' }}>Captura</h4>
        <Metric
          label="Modo de captura"
          value={{ TIME: 'Por tiempo', DISTANCE: 'Por distancia', NONE: 'Desactivada' }[captureMode]}
        />
        {(captureRows ?? [{ label: 'Valores', value: resultStale ? 'desactualizados' : '—' }]).map((row) => (
          <Metric key={row.label} label={row.label} value={row.value} />
        ))}
        {!resultStale && r.speed_limiting_factor && captureMode === 'TIME' && r.waypoint_mode !== 'photo' && (
          <p className="text-xs" style={{ color: 'var(--color-text-secondary)' }}>
            Estimación por línea con una toma al inicio, sin contar giros. El KMZ de Android solo incluye la ruta.
          </p>
        )}
        <Metric label="Fotos estimadas" value={resultStale ? '—' : String(r.photo_count ?? '—')} />
      </section>

      {isCorridor && (
        <section className="space-y-1">
          <h4 className="text-xs font-semibold" style={{ color: 'var(--color-text)' }}>Corredor</h4>
          {r.corridor_info && <>
            <Metric label="Pasadas" value={String(r.num_lines)} />
            {r.corridor_info.access_m != null && <>
              <Metric label="Inicio WP 1" value={r.corridor_info.interior_start ? 'Interior' : 'Extremo'} />
              <Metric label="Home a WP 1" value={fmt(r.corridor_info.access_m, 1, ' m')} />
              <Metric label="Recorrido repetido" value={fmt(r.corridor_info.repeated_m, 1, ' m')} />
            </>}
            <Metric label="Cambios de pasada" value={String(r.corridor_info.transitions)} />
            {r.corridor_info.lateral_overlap != null && <Metric label="Traslape lateral nominal" value={fmt(r.corridor_info.lateral_overlap, 1, ' %')} />}
            {r.corridor_info.error != null && <Metric label="Error de interpolación DEM" value={fmt(r.corridor_info.error, 2, ' m')} />}
            {r.corridor_info.interior_corners != null && <>
              <Metric label="Curvas interiores" value={String(r.corridor_info.interior_corners)} />
              <Metric label="Controles reutilizados" value={String(r.corridor_info.controls_reused)} />
              <Metric label="Controles nuevos" value={String(r.corridor_info.controls_added)} />
              <Metric label="Refuerzos de altura" value={String(r.corridor_info.terrain_added)} />
            </>}
            {r.corridor_info.exterior && <p>Extremos prolongados. Revisa las curvas en DJI Fly con B2. Solo prueba en tierra.</p>}
          </>}
          <Metric label="Longitud" value={fmt(r.corridor_length_m, 1, ' m')} />
          <Metric label="Área" value={fmt(r.corridor_area_m2, 0, ' m²')} />
        </section>
      )}

      {trResult && (
        <section className="space-y-1" data-testid="turn-results">
          <h4 className="text-xs font-semibold" style={{ color: 'var(--color-text)' }}>Giros</h4>
          <Metric
            label="Radio aplicado"
            value={trResult.mode === 'NONE' ? 'Sin curva' : fmt(trResult.radius_m, 2, ' m')}
          />
          <Metric label="Giros" value={String(trResult.turn_count)} />
          {trWarnings.length > 0 && <EngineNoticeList notices={trNotices} />}
        </section>
      )}

      {warnings.filter(w => w.startsWith('Giros exteriores')).map(w =>
        <p key={w} className="text-xs text-amber-500">{w}</p>)}
      {warningNotices.length > 0 && (
        <section className="space-y-1">
          <h4 className="text-xs font-semibold" style={{ color: 'var(--color-text)' }}>Avisos</h4>
          <EngineNoticeList notices={warningNotices} />
        </section>
      )}

      <section className="space-y-1">
        <h4 className="text-xs font-semibold" style={{ color: 'var(--color-text)' }}>
          Waypoints ({r.waypoints?.length ?? 0})
        </h4>
        {r.waypoints?.length ? (
          <WaypointTable waypoints={r.waypoints} />
        ) : (
          <div className="text-xs" style={{ color: 'var(--color-text-secondary)' }}>—</div>
        )}
      </section>
    </div>
  );
}
