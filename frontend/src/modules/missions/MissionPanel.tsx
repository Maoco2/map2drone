import { useEffect, useState } from 'react';
import { useMissionListStore } from './missionListStore';
import { useProjectStore } from '@/modules/projects/store';
import { useDrawStore } from '@/modules/map/drawStore';
import { useMissionStore } from './planningStore';
import { useMissionLoader } from './useMissionLoader';
import { api } from '@/shared/utils/api';
import { isCorridorType } from '@/shared/utils/missionTypes';
import type { Mission } from '@/shared/types/project';

type Filter = 'all' | 'area' | 'corridor';

function missionMeta(m: Mission): { altitude?: number; waypoints?: number } {
  let altitude: number | undefined;
  let waypoints: number | undefined;
  try {
    const p = m.parameters_json ? JSON.parse(m.parameters_json) : null;
    if (p?.altitude != null) altitude = Number(p.altitude);
  } catch { /* ignore */ }
  try {
    const w = m.waypoints_json ? JSON.parse(m.waypoints_json) : null;
    if (Array.isArray(w)) waypoints = w.length;
  } catch { /* ignore */ }
  return { altitude, waypoints };
}

export default function MissionPanel() {
  const { missions, loading, fetchMissions, selectedMissionId, selectMission, deleteMission } = useMissionListStore();
  const selectedProjectId = useProjectStore((s) => s.selectedProjectId);
  const projectName = useProjectStore((s) => s.projects.find((p) => p.id === s.selectedProjectId)?.name);
  const clearAll = useDrawStore((s) => s.clearAll);
  const clearPlanning = useMissionStore((s) => s.clear);
  const dirty = useMissionStore((s) => s.dirty);
  const loadMission = useMissionLoader();

  const [filter, setFilter] = useState<Filter>('all');
  const [showNew, setShowNew] = useState(false);
  const [newName, setNewName] = useState('');
  const [newType, setNewType] = useState<'AREA_GRID' | 'LINEAR_CORRIDOR'>('AREA_GRID');
  const [creating, setCreating] = useState(false);
  const [error, setError] = useState('');

  useEffect(() => { fetchMissions(); }, [fetchMissions, selectedProjectId]);

  const guardUnsaved = (): boolean => {
    if (!useMissionStore.getState().dirty) return true;
    return window.confirm('Hay cambios sin guardar. ¿Deseas descartarlos?');
  };

  const handleSelect = async (id: string) => {
    if (!guardUnsaved()) return;
    selectMission(id);
    await loadMission(id);
  };

  const handleCreate = async () => {
    const name = newName.trim();
    if (!name) { setError('El nombre es obligatorio'); return; }
    if (name.length > 255) { setError('Nombre demasiado largo'); return; }
    if (creating || !selectedProjectId) return;
    if (!guardUnsaved()) return;
    setCreating(true);
    setError('');
    try {
      const created = await api.missions.create(selectedProjectId, {
        name,
        mission_type: newType,
        polygon_geojson: '',
        centerline_geojson: '',
        waypoints_json: '',
        parameters_json: '',
        grid_result_json: '',
      });
      clearAll();
      clearPlanning();
      useMissionStore.getState().setMissionVariant(newType === 'LINEAR_CORRIDOR' ? 'corridor' : 'grid');
      selectMission(created.id);
      await fetchMissions();
      setShowNew(false);
      setNewName('');
    } catch (e) {
      setError((e as Error)?.message || 'No se pudo crear la misión');
    } finally {
      setCreating(false);
    }
  };

  const handleDelete = async (m: Mission) => {
    if (!window.confirm(`Eliminar ${m.name}\n\nEsta acción no se puede deshacer.`)) return;
    await deleteMission(m.id);
    clearAll();
    clearPlanning();
  };

  const filtered = missions.filter((m) => {
    if (filter === 'area') return !isCorridorType(m.mission_type);
    if (filter === 'corridor') return isCorridorType(m.mission_type);
    return true;
  });

  return (
    <div className="space-y-2">
      <div className="text-xs rounded p-2" style={{ backgroundColor: 'var(--color-surface)', border: '1px solid var(--color-border)' }}>
        <div className="font-semibold" style={{ color: 'var(--color-text)' }}>{projectName ?? 'Sin proyecto'}</div>
        <div style={{ color: 'var(--color-text-secondary)' }}>{missions.length} misiones</div>
      </div>

      {!selectedProjectId ? (
        <div className="text-xs px-2 py-6 text-center" style={{ color: 'var(--color-text-secondary)' }}>
          Selecciona un proyecto para ver sus misiones
        </div>
      ) : (
        <>
          <div className="flex gap-1">
            {(['all', 'area', 'corridor'] as Filter[]).map((f) => (
              <button key={f} onClick={() => setFilter(f)}
                className="flex-1 py-1 text-xs rounded border"
                style={{
                  backgroundColor: filter === f ? '#4f8cff' : 'var(--color-surface)',
                  color: filter === f ? '#fff' : 'var(--color-text-secondary)',
                  borderColor: 'var(--color-border)',
                }}>
                {f === 'all' ? 'Todas' : f === 'area' ? 'Área' : 'Corredor'}
              </button>
            ))}
          </div>

          <button onClick={() => { setShowNew(true); setNewName(''); setError(''); }}
            className="w-full py-1.5 text-xs rounded font-medium text-white" style={{ backgroundColor: '#4f8cff' }}>
            + Nueva misión
          </button>

          {loading && <p className="text-xs px-2 py-2 text-center" style={{ color: 'var(--color-text-secondary)' }}>Cargando…</p>}

          {!loading && filtered.length === 0 && (
            <p className="text-xs px-2 py-4 text-center" style={{ color: 'var(--color-text-secondary)' }}>
              No hay misiones en este filtro
            </p>
          )}

          <div className="space-y-1.5 max-h-[55vh] overflow-y-auto pr-0.5">
            {filtered.map((m) => {
              const meta = missionMeta(m);
              const active = selectedMissionId === m.id;
              const cardDirty = active && dirty;
              return (
                <div key={m.id} className="rounded border p-2 group" onClick={() => handleSelect(m.id)}
                  style={{ backgroundColor: active ? 'var(--color-surface)' : 'transparent', borderColor: active ? '#4f8cff' : 'var(--color-border)', cursor: 'pointer' }}>
                  <div className="flex items-center justify-between gap-1">
                    <span className="text-xs font-medium truncate" style={{ color: 'var(--color-text)' }} title={m.name}>{m.name}</span>
                    <span className="text-[10px] px-1.5 py-px rounded shrink-0"
                      style={{ backgroundColor: isCorridorType(m.mission_type) ? 'rgba(255,145,0,0.2)' : 'rgba(79,140,255,0.2)', color: 'var(--color-text)' }}>
                      {isCorridorType(m.mission_type) ? 'Corredor' : 'Área'}
                    </span>
                  </div>
                  <div className="text-[10px] mt-0.5" style={{ color: 'var(--color-text-secondary)' }}>
                    {new Date(m.created_at).toLocaleDateString()}
                    {meta.altitude != null ? ` · ${meta.altitude} m` : ''}
                    {meta.waypoints != null ? ` · ${meta.waypoints} WP` : ''}
                  </div>
                  <div className="flex items-center justify-between mt-1">
                    <span className="text-[10px]" style={{ color: cardDirty ? '#ffb74d' : 'var(--color-text-secondary)' }}>
                      {cardDirty ? 'Cambios sin guardar' : active ? 'Guardada ✓' : 'Guardada'}
                    </span>
                    <button onClick={(e) => { e.stopPropagation(); handleDelete(m); }}
                      className="text-[10px] opacity-0 group-hover:opacity-100 px-1 rounded hover:bg-red-100 hover:text-red-600"
                      style={{ color: 'var(--color-text-secondary)' }} title="Eliminar">
                      Eliminar
                    </button>
                  </div>
                </div>
              );
            })}
          </div>
        </>
      )}

      {showNew && (
        <div className="fixed inset-0 z-50 flex items-center justify-center" style={{ backgroundColor: 'rgba(0,0,0,0.5)' }}
          onClick={() => setShowNew(false)}>
          <div className="rounded p-4 w-72 space-y-3" style={{ backgroundColor: 'var(--color-panel)' }} onClick={(e) => e.stopPropagation()}>
            <div className="text-sm font-semibold" style={{ color: 'var(--color-text)' }}>Nueva misión</div>
            <div>
              <label className="text-xs block mb-1" style={{ color: 'var(--color-text-secondary)' }}>Nombre *</label>
              <input autoFocus value={newName} onChange={(e) => { setNewName(e.target.value); setError(''); }}
                className="w-full px-2 py-1.5 text-xs rounded border outline-none"
                style={{ backgroundColor: 'var(--color-surface)', borderColor: 'var(--color-border)', color: 'var(--color-text)' }} />
            </div>
            <div>
              <label className="text-xs block mb-1" style={{ color: 'var(--color-text-secondary)' }}>Tipo</label>
              <div className="flex gap-2">
                <button onClick={() => setNewType('AREA_GRID')}
                  className="flex-1 py-1.5 text-xs rounded border"
                  style={{ backgroundColor: newType === 'AREA_GRID' ? '#4f8cff' : 'var(--color-surface)', color: newType === 'AREA_GRID' ? '#fff' : 'var(--color-text)', borderColor: 'var(--color-border)' }}>
                  Área
                </button>
                <button onClick={() => setNewType('LINEAR_CORRIDOR')}
                  className="flex-1 py-1.5 text-xs rounded border"
                  style={{ backgroundColor: newType === 'LINEAR_CORRIDOR' ? '#4f8cff' : 'var(--color-surface)', color: newType === 'LINEAR_CORRIDOR' ? '#fff' : 'var(--color-text)', borderColor: 'var(--color-border)' }}>
                  Corredor
                </button>
              </div>
            </div>
            {error && <div className="text-xs" style={{ color: '#ff5252' }}>{error}</div>}
            <div className="flex gap-2">
              <button onClick={() => setShowNew(false)} className="flex-1 py-1.5 text-xs rounded border"
                style={{ backgroundColor: 'var(--color-surface)', borderColor: 'var(--color-border)', color: 'var(--color-text)' }}>
                Cancelar
              </button>
              <button onClick={handleCreate} disabled={creating}
                className="flex-1 py-1.5 text-xs rounded font-medium text-white disabled:opacity-40" style={{ backgroundColor: '#4f8cff' }}>
                {creating ? 'Creando…' : 'Crear misión'}
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
