import { useState } from 'react';
import { useMissionStore } from '@/modules/missions/planningStore';
import { formatOrDash } from '@/modules/planning/generateRequest';

const COLLAPSE_KEY = 'map2drone.hud.collapsed';

/**
 * Fase 17C — collapsible HUD over the map. Values mirror the engine result
 * only ('—' when absent or stale); it never recomputes anything.
 */
export default function MapHud() {
  const gridResult = useMissionStore((s) => s.gridResult);
  const altitude = useMissionStore((s) => s.altitude);
  const [collapsed, setCollapsed] = useState(
    () => localStorage.getItem(COLLAPSE_KEY) === '1',
  );

  const stale = useMissionStore((s) => s.resultStale);
  const r = !stale ? gridResult : null;

  const toggle = () => {
    setCollapsed((c) => {
      localStorage.setItem(COLLAPSE_KEY, c ? '0' : '1');
      return !c;
    });
  };

  if (!collapsed && !gridResult && !altitude) return null;

  return (
    <div
      data-testid="map-hud"
      className="absolute left-1/2 -translate-x-1/2 z-10 rounded shadow-lg text-xs"
      style={{
        bottom: 12,
        backgroundColor: 'rgba(20,20,24,0.85)',
        border: '1px solid var(--color-border)',
        color: 'var(--color-text)',
        backdropFilter: 'blur(4px)',
      }}
    >
      {collapsed ? (
        <button onClick={toggle} className="px-3 py-1 font-medium" data-testid="hud-expand">
          HUD ▲
        </button>
      ) : (
        <div className="flex items-center gap-3 px-3 py-1.5">
          <HudCell label="Altura" value={`${Math.round(altitude)} m`} />
          <HudCell label="GSD" value={formatOrDash(r?.gsd, (v) => `${Number(v).toFixed(1)} cm/px`)} />
          <HudCell label="Distancia" value={formatOrDash(r?.total_distance, (v) => `${Math.round(Number(v))} m`)} />
          <HudCell
            label="Tiempo"
            value={formatOrDash(r?.estimated_time_sec, (v) => {
              const min = Math.floor(Math.round(Number(v)) / 60);
              return `${min}:${String(Math.round(Number(v)) % 60).padStart(2, "0")}`;
            })}
          />
          <HudCell label="Fotos" value={formatOrDash(r?.photo_count)} />
          <button
            onClick={toggle}
            className="ml-1 opacity-60 hover:opacity-100"
            data-testid="hud-collapse"
            aria-label="Colapsar HUD"
          >
            ▼
          </button>
        </div>
      )}
    </div>
  );
}

function HudCell({ label, value }: { label: string; value: string }) {
  return (
    <div className="flex flex-col items-center leading-tight">
      <span className="text-[9px] uppercase tracking-wide" style={{ color: 'var(--color-text-secondary)' }}>
        {label}
      </span>
      <span className="font-mono">{value}</span>
    </div>
  );
}
