import { useCallback, useRef, useState } from 'react';
import { useMapStore } from './store';
import { useDrawStore, nextId } from './drawStore';
import { useMissionStore } from '@/modules/missions/planningStore';
import { importPolygonFromFile } from './polygonImport';
import fitMission from './fitMission';
import { useBreakpoint } from '@/shared/hooks/useBreakpoint';
import {
  splitToolbar,
  toolButtonSizeFor,
} from '@/shared/utils/responsive';

type ToolDef = {
  id: string;
  icon: string;
  label: string;
  group: 'edit' | 'draw' | 'view' | 'actions' | 'history';
};

const TOOLS: ToolDef[] = [
  { id: 'select', icon: '⬚', label: 'Seleccionar / Editar (S)', group: 'edit' },
  { id: 'pan', icon: '✋', label: 'Pan', group: 'edit' },
  { id: 'polygon', icon: '⬡', label: 'Polígono (doble clic / Enter para cerrar)', group: 'draw' },
  { id: 'rectangle', icon: '⬜', label: 'Rectángulo', group: 'draw' },
  { id: 'circle', icon: '⭕', label: 'Círculo', group: 'draw' },
  { id: 'polyline', icon: '〰', label: 'Línea central (corredor)', group: 'draw' },
  { id: 'measure', icon: '📏', label: 'Medir (no afecta la misión)', group: 'view' },
  { id: 'fit', icon: '⤢', label: 'Encuadrar misión', group: 'view' },
  { id: 'delete', icon: '🗑️', label: 'Eliminar geometría (clic)', group: 'actions' },
  { id: 'snap', icon: '⚡', label: 'Snap a vértices', group: 'actions' },
  { id: 'undo', icon: '↶', label: 'Deshacer (Ctrl+Z)', group: 'history' },
  { id: 'redo', icon: '↷', label: 'Rehacer (Ctrl+Shift+Z)', group: 'history' },
  { id: 'import', icon: '📂', label: 'Importar polígono', group: 'actions' },
  { id: 'clear', icon: '🗙', label: 'Borrar todo', group: 'actions' },
];

function ToolButton({
  tool,
  active,
  disabled,
  size,
  onClick,
}: {
  tool: ToolDef;
  active: boolean;
  disabled?: boolean;
  size: number;
  onClick: () => void;
}) {
  return (
    <button
      key={tool.id}
      onClick={onClick}
      disabled={disabled}
      className="flex items-center justify-center rounded text-sm transition-colors disabled:opacity-30 focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[#4f8cff]"
      style={{
        width: size,
        height: size,
        backgroundColor: active ? '#4f8cff' : 'transparent',
        color: active ? '#fff' : 'var(--color-text)',
        cursor: disabled ? 'not-allowed' : 'pointer',
      }}
      title={tool.label}
      aria-label={tool.label}
      aria-pressed={active}
    >
      {tool.icon}
    </button>
  );
}

/**
 * Fase 17E §5 — responsive map toolbar.
 * Desktop/tablet: full vertical column. Compact: ≥40px touch targets and the
 * secondary tools (círculo, medir, importar, borrar todo) collapse into an
 * overflow ⋯ menu so the column never covers the viewport.
 */
export default function DrawingToolbar() {
  const bp = useBreakpoint();
  const [overflowOpen, setOverflowOpen] = useState(false);
  const { activeTool, setActiveTool } = useMapStore();
  const features = useDrawStore((s) => s.features);
  const canUndo = useDrawStore((s) => s.past.length > 0);
  const canRedo = useDrawStore((s) => s.future.length > 0);
  const snapEnabled = useDrawStore((s) => s.snapEnabled);
  const undo = useDrawStore((s) => s.undo);
  const redo = useDrawStore((s) => s.redo);
  const toggleSnap = useDrawStore((s) => s.toggleSnap);
  const clearAll = useDrawStore((s) => s.clearAll);
  const addFeature = useDrawStore((s) => s.addFeature);
  const setSelectedFeature = useDrawStore((s) => s.setSelectedFeature);
  const clearPlanning = useMissionStore((s) => s.clear);
  const fileRef = useRef<HTMLInputElement>(null);

  const size = toolButtonSizeFor(bp);
  const { inline, overflow } = splitToolbar(TOOLS, bp);

  const handleClick = useCallback(
    (toolId: string) => {
      if (toolId === 'fit') {
        fitMission();
        return;
      }
      if (toolId === 'snap') {
        toggleSnap();
        return;
      }
      if (toolId === 'undo') {
        undo();
        return;
      }
      if (toolId === 'redo') {
        redo();
        return;
      }
      if (toolId === 'import') {
        fileRef.current?.click();
        return;
      }
      if (toolId === 'clear') {
        const confirmed =
          window.confirm('¿Borrar toda la geometría del plan? Esta acción se puede deshacer con Ctrl+Z.');
        if (!confirmed) return;
        clearAll();
        clearPlanning();
        setActiveTool(null);
        return;
      }

      // Drawing/select tools are mutually exclusive with an active selection.
      const drawTools = ['select', 'polygon', 'rectangle', 'circle', 'polyline', 'measure'];
      if (activeTool !== toolId && drawTools.includes(toolId)) {
        setSelectedFeature(null);
      }
      setActiveTool(activeTool === toolId ? null : toolId);
    },
    [activeTool, setActiveTool, clearAll, clearPlanning, undo, redo, toggleSnap, setSelectedFeature],
  );

  const handleFile = useCallback(
    async (e: React.ChangeEvent<HTMLInputElement>) => {
      const file = e.target.files?.[0];
      if (!file) return;
      try {
        const polys = await importPolygonFromFile(file);
        if (!polys.length) return;
        clearAll();
        for (const p of polys) {
          addFeature({ id: nextId(), type: 'polygon', points: p.points, completed: true });
        }
        fitMission();
      } catch (err) {
        alert(
          `Error al importar el polígono: ${err instanceof Error ? err.message : 'Error desconocido'}`,
        );
      }
      e.target.value = '';
    },
    [clearAll, addFeature],
  );

  const groups: ToolDef['group'][] = ['edit', 'draw', 'view', 'history', 'actions'];
  const isActive = (t: ToolDef) => (t.id === 'snap' ? snapEnabled : activeTool === t.id);
  const isDisabled = (t: ToolDef) => (t.id === 'undo' && !canUndo) || (t.id === 'redo' && !canRedo);

  // Compact top offset clears the mobile context bar (h-12).
  const containerStyle = {
    backgroundColor: 'var(--color-panel)',
    borderColor: 'var(--color-border)',
    ...(bp === 'compact' ? { top: 56 } : {}),
  };

  return (
    <div
      data-testid="drawing-toolbar"
      className="absolute left-3 z-10 flex flex-col gap-1 p-1.5 rounded-lg shadow-lg border max-h-[calc(100%-5rem)] overflow-y-auto"
      style={containerStyle}
    >
      {groups.map((g, gi) => (
        <div key={g} className="flex flex-col gap-1">
          {gi > 0 && (
            <div className="my-0.5 mx-auto w-6 h-px" style={{ backgroundColor: 'var(--color-border)' }} />
          )}
          {inline
            .filter((t) => t.group === g)
            .map((t) => (
              <ToolButton
                key={t.id}
                tool={t}
                active={isActive(t)}
                disabled={isDisabled(t)}
                size={size}
                onClick={() => handleClick(t.id)}
              />
            ))}
        </div>
      ))}

      {overflow.length > 0 && (
        <div className="flex flex-col gap-1">
          <div className="my-0.5 mx-auto w-6 h-px" style={{ backgroundColor: 'var(--color-border)' }} />
          <button
            data-testid="toolbar-overflow-toggle"
            onClick={() => setOverflowOpen((o) => !o)}
            aria-label="Más herramientas"
            aria-expanded={overflowOpen}
            className="flex items-center justify-center rounded text-sm transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[#4f8cff]"
            style={{
              width: size,
              height: size,
              backgroundColor: overflowOpen || overflow.some(isActive) ? '#4f8cff' : 'transparent',
              color: overflowOpen || overflow.some(isActive) ? '#fff' : 'var(--color-text)',
            }}
          >
            ⋯
          </button>
          {overflowOpen &&
            overflow.map((t) => (
              <ToolButton
                key={t.id}
                tool={t}
                active={isActive(t)}
                disabled={isDisabled(t)}
                size={size}
                onClick={() => {
                  handleClick(t.id);
                  setOverflowOpen(false);
                }}
              />
            ))}
        </div>
      )}

      <input
        ref={fileRef}
        type="file"
        accept=".geojson,.json,.kml,.kmz,.csv,.txt,.shp,.zip"
        onChange={handleFile}
        className="hidden"
      />
    </div>
  );
}
