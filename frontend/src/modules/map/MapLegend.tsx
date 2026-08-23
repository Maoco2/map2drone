import { useEffect, useState } from 'react';
import { useBreakpoint } from '@/shared/hooks/useBreakpoint';

const ITEMS = [
  { color: '#4f8cff', kind: 'fill', label: 'Geometría fuente (editable)' },
  { color: '#2979ff', kind: 'dot', label: 'Vértice / punto medio (+)' },
  { color: '#00e676', kind: 'line', label: 'Líneas de vuelo' },
  { color: '#e53935', kind: 'line', label: 'Centro corredor' },
  { color: '#1a5276', kind: 'dot', label: 'Waypoint' },
  { color: '#ffab00', kind: 'dot', label: 'Disparo foto' },
  { color: '#e040fb', kind: 'line', label: 'Curva de giro' },
  { color: '#26c6da', kind: 'dash', label: 'Medición (no afecta misión)' },
];

/**
 * Fase 17E §5 — on compact screens the legend starts collapsed as a small
 * chip so it never covers the geometry; desktop keeps it always visible.
 */
export default function MapLegend() {
  const bp = useBreakpoint();
  const [open, setOpen] = useState(bp !== 'compact');

  useEffect(() => {
    setOpen(bp !== 'compact');
  }, [bp]);

  if (!open) {
    return (
      <button
        data-testid="map-legend-toggle"
        onClick={() => setOpen(true)}
        aria-label="Mostrar leyenda del mapa"
        className="absolute right-3 bottom-16 z-10 px-2 h-8 rounded-full shadow-lg border text-[11px] flex items-center gap-1"
        style={{
          backgroundColor: 'var(--color-panel, rgba(20,20,20,0.85))',
          borderColor: 'var(--color-border, #444)',
          color: 'var(--color-text, #eee)',
        }}
      >
        ▦ Leyenda
      </button>
    );
  }

  return (
    <div
      data-testid="map-legend"
      className="absolute right-3 bottom-16 z-10 p-2 rounded-lg shadow-lg border text-[11px] leading-5 select-none"
      style={{
        backgroundColor: 'var(--color-panel, rgba(20,20,20,0.85))',
        borderColor: 'var(--color-border, #444)',
        color: 'var(--color-text, #eee)',
      }}
    >
      <div className="flex items-center justify-between gap-3 mb-1">
        <span className="font-semibold">Leyenda</span>
        {bp === 'compact' && (
          <button
            onClick={() => setOpen(false)}
            aria-label="Ocultar leyenda del mapa"
            className="opacity-60 hover:opacity-100"
          >
            ✕
          </button>
        )}
      </div>
      {ITEMS.map((item) => (
        <div key={item.label} className="flex items-center gap-2">
          <span
            style={{
              width: 18,
              height: item.kind === 'fill' ? 10 : 3,
              borderRadius: item.kind === 'dot' ? '50%' : 2,
              backgroundColor: item.color,
              display: 'inline-block',
              border: item.kind === 'dash' ? undefined : 'none',
            }}
          />
          <span>{item.label}</span>
        </div>
      ))}
    </div>
  );
}
