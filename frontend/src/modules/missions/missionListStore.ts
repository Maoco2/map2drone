import { create } from 'zustand';
import type { Mission } from '@/shared/types/project';
import { api } from '@/shared/utils/api';
import { useProjectStore } from '@/modules/projects/store';

const LAST_MISSION_KEY = 'map2drone.lastMissionId';

function loadMissionId(): string | null {
  try { return localStorage.getItem(LAST_MISSION_KEY); } catch { return null; }
}

function persistMissionId(id: string | null): void {
  try { if (id) localStorage.setItem(LAST_MISSION_KEY, id); else localStorage.removeItem(LAST_MISSION_KEY); } catch { /* ignore */ }
}

interface MissionListState {
  missions: Mission[];
  selectedMissionId: string | null;
  loading: boolean;
  fetchMissions: () => Promise<void>;
  selectMission: (id: string | null) => void;
  renameMission: (id: string, name: string) => Promise<void>;
  deleteMission: (id: string) => Promise<void>;
}

export const useMissionListStore = create<MissionListState>((set, get) => ({
  missions: [],
  selectedMissionId: loadMissionId(),
  loading: false,

  fetchMissions: async () => {
    const projectId = useProjectStore.getState().selectedProjectId;
    if (!projectId) {
      persistMissionId(null);
      set({ missions: [], selectedMissionId: null, loading: false });
      return;
    }
    set({ loading: true });
    try {
      const missions = await api.missions.list(projectId);
      // Fase 15C — a selected mission must belong to the active project.
      const sel = get().selectedMissionId;
      const stillValid = sel && missions.some((m) => m.id === sel);
      if (!stillValid) persistMissionId(null);
      set({ missions, selectedMissionId: stillValid ? sel : null, loading: false });
    } catch {
      set({ loading: false });
    }
  },

  selectMission: (id) => {
    persistMissionId(id);
    set({ selectedMissionId: id });
  },

  renameMission: async (id, name) => {
    await api.missions.update(id, { name });
    const missions = get().missions.map((m) => (m.id === id ? { ...m, name } : m));
    set({ missions });
  },

  deleteMission: async (id) => {
    await api.missions.delete(id);
    const missions = get().missions.filter((m) => m.id !== id);
    const next = get().selectedMissionId === id ? null : get().selectedMissionId;
    persistMissionId(next);
    set({ missions, selectedMissionId: next });
  },
}));
