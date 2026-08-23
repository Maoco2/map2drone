import { create } from 'zustand';

/**
 * Fase 17E — responsive shell UI state (drawers). Purely presentational:
 * no planning data lives here, so desktop / tablet / compact layouts reuse
 * exactly the same stores underneath.
 */
interface ShellUiState {
  /** Right inspector drawer (tablet/compact only). */
  inspectorOpen: boolean;
  /** Left sidebar drawer (compact only; tablet keeps it compactable). */
  sidebarOpen: boolean;
  openInspector: () => void;
  closeInspector: () => void;
  toggleInspector: () => void;
  openSidebar: () => void;
  closeSidebar: () => void;
}

export const useShellUiStore = create<ShellUiState>((set) => ({
  inspectorOpen: false,
  sidebarOpen: false,
  openInspector: () => set({ inspectorOpen: true }),
  closeInspector: () => set({ inspectorOpen: false }),
  toggleInspector: () => set((s) => ({ inspectorOpen: !s.inspectorOpen })),
  openSidebar: () => set({ sidebarOpen: true }),
  closeSidebar: () => set({ sidebarOpen: false }),
}));
