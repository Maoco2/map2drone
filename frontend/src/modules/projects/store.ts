import { create } from 'zustand';
import type { Project } from '@/shared/types/project';
import { api } from '@/shared/utils/api';

const LAST_PROJECT_KEY = 'map2drone.lastProjectId';

function loadProjectId(): string | null {
  try { return localStorage.getItem(LAST_PROJECT_KEY); } catch { return null; }
}

function persistProjectId(id: string | null): void {
  try { if (id) localStorage.setItem(LAST_PROJECT_KEY, id); else localStorage.removeItem(LAST_PROJECT_KEY); } catch { /* ignore */ }
}

interface ProjectStore {
  projects: Project[];
  selectedProjectId: string | null;
  loading: boolean;
  fetchProjects: () => Promise<void>;
  addProject: (name: string) => Promise<Project>;
  deleteProject: (id: string) => Promise<void>;
  selectProject: (id: string | null) => void;
}

export const useProjectStore = create<ProjectStore>((set, get) => ({
  projects: [],
  selectedProjectId: loadProjectId(),
  loading: false,

  fetchProjects: async () => {
    set({ loading: true });
    try {
      const projects = await api.projects.list();
      set({ projects, loading: false });
      // Fase 15C — the persisted selection must still exist and belong to the user.
      const sel = get().selectedProjectId;
      if (sel && !projects.some((p) => p.id === sel)) {
        persistProjectId(null);
        set({ selectedProjectId: null });
      }
    } catch (err) {
      console.error('fetchProjects error:', err);
      set({ loading: false });
    }
  },

  addProject: async (name: string) => {
    const proj = await api.projects.create({ name });
    set((s) => ({ projects: [proj, ...s.projects], selectedProjectId: proj.id }));
    persistProjectId(proj.id);
    return proj;
  },

  deleteProject: async (id: string) => {
    await api.projects.delete(id);
    const next = get().selectedProjectId === id ? null : get().selectedProjectId;
    persistProjectId(next);
    set((s) => ({
      projects: s.projects.filter((p) => p.id !== id),
      selectedProjectId: next,
    }));
  },

  selectProject: (id) => {
    persistProjectId(id);
    set({ selectedProjectId: id });
  },
}));
