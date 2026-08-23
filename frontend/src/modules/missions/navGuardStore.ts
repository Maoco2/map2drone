import { create } from 'zustand';

/**
 * Fase 17D — navigation guard for unsaved work.
 * Internal navigations that would drop dirty planner state (mission switch,
 * project switch, deletions, logout) must offer Guardar | Descartar |
 * Cancelar. The dialog itself lives in NavGuardDialog; this store is the
 * tiny state machine between callers and the UI.
 */

export interface NavGuardRequest {
  /** Operator-facing context line (Spanish). */
  message?: string;
  onSave: () => unknown;
  onDiscard: () => void;
}

interface NavGuardState {
  pending: NavGuardRequest | null;
  busy: boolean;
  request: (req: NavGuardRequest) => void;
  cancel: () => void;
  confirmSave: () => Promise<void>;
  confirmDiscard: () => void;
}

export const useNavGuardStore = create<NavGuardState>((set, get) => ({
  pending: null,
  busy: false,

  request: (req) => set({ pending: req }),

  cancel: () => set({ pending: null, busy: false }),

  confirmSave: async () => {
    const p = get().pending;
    if (!p || get().busy) return;
    set({ busy: true });
    try {
      await p.onSave();
      set({ pending: null, busy: false });
    } catch {
      // Save failed: keep the guard open so the operator can retry or cancel.
      set({ busy: false });
    }
  },

  confirmDiscard: () => {
    const p = get().pending;
    if (!p || get().busy) return;
    set({ pending: null });
    p.onDiscard();
  },
}));

/**
 * Ergonomic wrapper used by navigation call-sites:
 * - not dirty → cleanup (optional) + proceed immediately;
 * - dirty → Guardar | Descartar | Cancelar dialog; both Guardar and Descartar
 *   run cleanup and then proceed, Cancelar aborts silently.
 * If Save fails inside the guard, nothing proceeds and the dialog stays open.
 */
export function proceedWithGuard(options: {
  dirty: boolean;
  message?: string;
  save: () => unknown;
  cleanup?: () => void;
  proceed: () => void;
}): void {
  const { dirty, message, save, cleanup, proceed } = options;
  if (!dirty) {
    cleanup?.();
    proceed();
    return;
  }
  useNavGuardStore.getState().request({
    ...(message ? { message } : {}),
    onSave: async () => {
      await save();
      cleanup?.();
      proceed();
    },
    onDiscard: () => {
      cleanup?.();
      proceed();
    },
  });
}
