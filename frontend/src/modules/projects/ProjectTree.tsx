import { useState, useEffect } from 'react';
import { useNavigate } from 'react-router-dom';
import { useProjectStore } from './store';
import { api } from '@/shared/utils/api';
import { useDrawStore } from '@/modules/map/drawStore';
import { useMissionStore } from '@/modules/missions/planningStore';
import { useMissionListStore } from '@/modules/missions/missionListStore';
import { clearProjectDrafts } from '@/modules/missions/draftStore';
import { proceedWithGuard } from '@/modules/missions/navGuardStore';
import { projectUrl } from '@/modules/missions/deepLink';
import { useSaveMission } from '@/modules/missions/useSaveMission';

function resetWorkspace() {
  useDrawStore.getState().resetEditor();
  useMissionStore.getState().clear();
  useMissionListStore.getState().selectMission(null);
}

export default function ProjectTree() {
  const { projects, selectedProjectId, selectProject, addProject, deleteProject, fetchProjects, loading } = useProjectStore();
  const dirty = useMissionStore((s) => s.dirty);
  const saveMission = useSaveMission();
  const navigate = useNavigate();
  const [showForm, setShowForm] = useState(false);
  const [name, setName] = useState('');
  const [error, setError] = useState('');
  const [editingId, setEditingId] = useState<string | null>(null);
  const [editName, setEditName] = useState('');
  const [renameError, setRenameError] = useState('');

  useEffect(() => {
    fetchProjects();
  }, [fetchProjects]);

  const handleCreate = async () => {
    if (!name.trim()) return;
    setError('');
    try {
      const proj = await addProject(name.trim());
      resetWorkspace();
      navigate(projectUrl(proj.id));
      setName('');
      setShowForm(false);
    } catch {
      // Operator UI: friendly message, no internal codes.
      setError('No se pudo crear el proyecto');
    }
  };

  const openProject = (id: string) => {
    proceedWithGuard({
      dirty,
      save: () => saveMission(),
      cleanup: () => resetWorkspace(),
      proceed: () => {
        selectProject(id);
        navigate(projectUrl(id));
      },
    });
  };

  const handleDeleteProject = async (id: string, projectName: string) => {
    if (!confirm(`Eliminar el proyecto "${projectName}"?\n\nTambién se eliminarán todas sus misiones. Esta acción no se puede deshacer.`)) return;
    const wasActive = selectedProjectId === id;
    proceedWithGuard({
      dirty: wasActive && dirty,
      save: () => saveMission(),
      cleanup: () => resetWorkspace(),
      proceed: async () => {
        await deleteProject(id);
        // Fase 17D §10 — the project's drafts die with it.
        clearProjectDrafts(id);
        if (wasActive) navigate('/projects');
      },
    });
  };

  const handleRename = async (id: string) => {
    if (!editName.trim()) { setEditingId(null); return; }
    try {
      await api.projects.update(id, { name: editName.trim() });
      await fetchProjects();
      setEditingId(null);
    } catch {
      setRenameError('No se pudo renombrar el proyecto');
    }
  };

  return (
    <div>
      {loading && (
        <p className="text-xs px-2 py-4 text-center" style={{ color: 'var(--color-text-secondary)' }}>
          Cargando…
        </p>
      )}

      {!loading && projects.length === 0 && !showForm && (
        <p className="text-xs px-2 py-4 text-center" style={{ color: 'var(--color-text-secondary)' }}>
          Aún no hay proyectos. Crea el primero para organizar tus misiones.
        </p>
      )}

      <div className="space-y-0.5">
        {projects.map((p) => (
          <div
            key={p.id}
            className="flex items-center gap-1 px-2 py-1.5 rounded transition-colors group"
            style={{
              backgroundColor: selectedProjectId === p.id ? 'var(--color-surface)' : 'transparent',
              borderLeft: selectedProjectId === p.id ? '3px solid #4f8cff' : '3px solid transparent',
            }}
          >
            {editingId === p.id ? (
              <div className="flex-1 min-w-0">
                <input
                  autoFocus
                  value={editName}
                  onChange={(e) => { setEditName(e.target.value); setRenameError(''); }}
                  onKeyDown={(e) => {
                    if (e.key === 'Enter') handleRename(p.id);
                    if (e.key === 'Escape') setEditingId(null);
                  }}
                  onBlur={() => handleRename(p.id)}
                  className="w-full px-1.5 py-0.5 text-xs rounded border outline-none"
                  style={{ backgroundColor: 'var(--color-surface)', borderColor: 'var(--color-border)', color: 'var(--color-text)' }}
                  onClick={(e) => e.stopPropagation()}
                />
                {renameError && (
                  <div className="text-[10px] mt-0.5" style={{ color: '#ff5252' }}>{renameError}</div>
                )}
              </div>
            ) : (
              <button
                onClick={() => openProject(p.id)}
                className="flex-1 text-left text-xs font-medium truncate"
                style={{ color: 'var(--color-text)' }}
                title={p.name}
              >
                {p.name}
              </button>
            )}

            {/* Fase 17E §6 — always visible (touch, no hover dependency). */}
            <div className="flex gap-0.5 transition-opacity">
              <button
                onClick={() => { setEditingId(p.id); setEditName(p.name); setRenameError(''); }}
                className="px-1 py-0.5 rounded text-xs hover:bg-blue-100 hover:text-blue-600 transition-colors"
                title="Editar nombre"
              >
                <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 16 16" fill="currentColor" className="w-3.5 h-3.5">
                  <path d="M11.013 1.427a1.75 1.75 0 0 1 2.474 0l1.086 1.086a1.75 1.75 0 0 1 0 2.474l-8.61 8.61c-.21.21-.47.364-.756.445l-3.251.93a.75.75 0 0 1-.927-.928l.929-3.25a1.75 1.75 0 0 1 .445-.758l8.61-8.61Z" />
                </svg>
              </button>
              <button
                onClick={() => handleDeleteProject(p.id, p.name)}
                className="px-1 py-0.5 rounded text-xs hover:bg-red-100 hover:text-red-600 transition-colors"
                title="Eliminar proyecto"
              >
                <svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 16 16" fill="currentColor" className="w-3.5 h-3.5">
                  <path fillRule="evenodd" d="M5 3.25V4H2.75a.75.75 0 0 0 0 1.5h.3l.815 8.15A1.5 1.5 0 0 0 5.357 15h5.286a1.5 1.5 0 0 0 1.492-1.35l.815-8.15h.3a.75.75 0 0 0 0-1.5H11v-.75A2.25 2.25 0 0 0 8.75 1h-1.5A2.25 2.25 0 0 0 5 3.25Zm2.25-.75a.75.75 0 0 0-.75.75V4h3v-.75a.75.75 0 0 0-.75-.75h-1.5ZM6.05 6a.75.75 0 0 1 .787.713l.275 5.5a.75.75 0 0 1-1.498.074l-.275-5.5A.75.75 0 0 1 6.05 6Zm3.9 0a.75.75 0 0 1 .712.787l-.275 5.5a.75.75 0 0 1-1.498-.074l.275-5.5a.75.75 0 0 1 .786-.713Z" clipRule="evenodd" />
                </svg>
              </button>
            </div>
          </div>
        ))}
      </div>

      {showForm && (
        <div className="p-2 space-y-2 border-t mt-2" style={{ borderColor: 'var(--color-border)' }}>
          {error && (
            <div className="text-xs p-1.5 rounded bg-red-50 text-red-600">{error}</div>
          )}
          <input
            autoFocus
            value={name}
            onChange={(e) => { setName(e.target.value); setError(''); }}
            placeholder="Nombre del proyecto"
            className="w-full px-2 py-1.5 text-xs rounded border outline-none"
            style={{
              backgroundColor: 'var(--color-surface)',
              borderColor: 'var(--color-border)',
              color: 'var(--color-text)',
            }}
            onKeyDown={(e) => e.key === 'Enter' && handleCreate()}
          />
          <div className="flex gap-1">
            <button
              onClick={handleCreate}
              className="flex-1 py-1 text-xs rounded text-white"
              style={{ backgroundColor: '#4f8cff' }}
            >
              Crear
            </button>
            <button
              onClick={() => setShowForm(false)}
              className="px-3 py-1 text-xs rounded"
              style={{ backgroundColor: 'var(--color-surface)' }}
            >
              Cancelar
            </button>
          </div>
        </div>
      )}

      {!showForm && (
        <button
          onClick={() => setShowForm(true)}
          className="w-full mt-2 py-1.5 text-xs rounded font-medium transition-colors hover:opacity-80 text-white"
          style={{ backgroundColor: '#4f8cff' }}
        >
          + Nuevo proyecto
        </button>
      )}
    </div>
  );
}
