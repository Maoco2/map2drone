import { useMissionStore } from '@/modules/missions/planningStore';
import { formatOrDash } from './generateRequest';
import type { Waypoint } from '@/shared/types/project';

const ACTION_LABELS: Record<string, string> = {
  take_photo: 'Foto',
  start_record: 'Iniciar grabación',
  stop_record: 'Detener grabación',
  hover: 'Esperar',
  goto: 'Ir a',
};

function actionLabel(wp: Waypoint): string {
  if (!wp.action_type) return '—';
  const base = ACTION_LABELS[wp.action_type] ?? wp.action_type;
  return wp.action_param != null ? `${base} (${wp.action_param})` : base;
}

/**
 * Fase 17C — read-only waypoint table synced with the map.
 * Row click highlights the marker on the map and vice versa through
 * planningStore.selectedWaypointIndex (0-based internal, shown +1).
 */
export default function WaypointTable({ waypoints }: { waypoints: Waypoint[] }) {
  const selected = useMissionStore((s) => s.selectedWaypointIndex);
  const setSelected = useMissionStore((s) => s.setSelectedWaypointIndex);

  return (
    <div className="overflow-auto max-h-64 rounded" data-testid="waypoint-table">
      <table className="w-full text-[11px]" style={{ borderCollapse: 'collapse' }}>
        <thead>
          <tr style={{ color: 'var(--color-text-secondary)', textAlign: 'left' }}>
            <th className="px-1.5 py-1 sticky top-0" style={{ background: 'var(--color-surface)' }}>#</th>
            <th className="px-1.5 py-1 sticky top-0" style={{ background: 'var(--color-surface)' }}>Lat</th>
            <th className="px-1.5 py-1 sticky top-0" style={{ background: 'var(--color-surface)' }}>Lon</th>
            <th className="px-1.5 py-1 sticky top-0" style={{ background: 'var(--color-surface)' }}>Alt (m)</th>
            <th className="px-1.5 py-1 sticky top-0" style={{ background: 'var(--color-surface)' }}>Rumbo (°)</th>
            <th className="px-1.5 py-1 sticky top-0" style={{ background: 'var(--color-surface)' }}>Curva</th>
            <th className="px-1.5 py-1 sticky top-0" style={{ background: 'var(--color-surface)' }}>Acción</th>
          </tr>
        </thead>
        <tbody>
          {waypoints.map((wp, i) => (
            <tr
              key={i}
              onClick={() => setSelected(selected === i ? null : i)}
              data-testid={`wp-row-${i}`}
              data-selected={selected === i || undefined}
              className="cursor-pointer"
              style={{
                backgroundColor:
                  selected === i ? 'rgba(79,140,255,0.18)' : 'transparent',
                borderBottom: '1px solid var(--color-border)',
                color: 'var(--color-text)',
              }}
            >
              <td className="px-1.5 py-1 font-mono">{i + 1}</td>
              <td className="px-1.5 py-1 font-mono">{wp.latitude.toFixed(6)}</td>
              <td className="px-1.5 py-1 font-mono">{wp.longitude.toFixed(6)}</td>
              <td className="px-1.5 py-1 font-mono">{formatOrDash(wp.altitude, v => Number(v).toFixed(2))}</td>
              <td className="px-1.5 py-1 font-mono">{formatOrDash(wp.heading)}</td>
              <td className="px-1.5 py-1 font-mono">
                {formatOrDash(wp.curve_size_m, (v) => `${Number(v).toFixed(1)} m`)}
              </td>
              <td className="px-1.5 py-1">{actionLabel(wp)}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
