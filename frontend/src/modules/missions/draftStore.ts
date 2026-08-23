import { create } from 'zustand';
import type { DrawFeature } from '@/modules/map/drawStore';
import { useDrawStore } from '@/modules/map/drawStore';
import { useMissionStore } from './planningStore';
import { useTurnRadiusStore } from '@/modules/planning/turnRadiusStore';
import type { CaptureMode } from '@/modules/planning/generateRequest';

/**
 * Fase 17D — local draft persistence (browser only, NEVER autosave to the
 * backend). A draft holds just enough editable planner inputs to reconstruct
 * the work session after an accidental close/refresh. It is keyed by
 * projectId+missionId so drafts can never leak between missions, and it is
 * not a second normative copy of the UMM: no plan blobs, no secrets.
 */

export const DRAFT_VERSION = 1;

export interface DraftPlannerState {
  droneId: string;
  altitude: number;
  overlapFrontal: number;
  overlapLateral: number;
  altitudeMode: string;
  missionVariant: 'grid' | 'corridor';
  widthLeft: number;
  widthRight: number;
  captureMode: CaptureMode;
  gridRotationDeg: number | null;
  gridType: 'simple' | 'cross';
}

export interface DraftTurnState {
  mode: 'AUTO' | 'MANUAL' | 'NONE';
  manualRadius: number;
  speedOverride: number | null;
  safetyFactor: number;
  clearance: number;
  maxLatAccel: number;
  minRadius: number;
  maxRadius: number;
}

export interface DraftPayload {
  version: typeof DRAFT_VERSION;
  projectId: string;
  missionId: string;
  savedAt: number;
  features: DrawFeature[];
  planner: DraftPlannerState;
  turn: DraftTurnState;
}

/** Injectable for tests / SSR-proofness (node has no localStorage). */
export type DraftStorage = {
  getItem: (k: string) => string | null;
  setItem: (k: string, v: string) => void;
  removeItem: (k: string) => void;
  key: (i: number) => string | null;
  length: number;
};

const PREFIX = 'map2drone.draft.';

export function draftKey(projectId: string, missionId: string): string {
  return `${PREFIX}${projectId}.${missionId}`;
}

function storage(): DraftStorage | null {
  try {
    if (typeof globalThis.localStorage !== 'undefined') return globalThis.localStorage;
  } catch { /* ignore */ }
  return null;
}

export function saveDraft(
  projectId: string,
  missionId: string,
  payload: Omit<DraftPayload, 'version' | 'projectId' | 'missionId'>,
  store: DraftStorage | null = storage(),
): void {
  if (!store) return;
  const full: DraftPayload = { ...payload, version: DRAFT_VERSION, projectId, missionId };
  try {
    store.setItem(draftKey(projectId, missionId), JSON.stringify(full));
  } catch { /* quota/private mode — draft is best-effort */ }
}

export function loadDraft(
  projectId: string,
  missionId: string,
  store: DraftStorage | null = storage(),
): DraftPayload | null {
  if (!store) return null;
  try {
    const raw = store.getItem(draftKey(projectId, missionId));
    if (!raw) return null;
    const p = JSON.parse(raw) as DraftPayload;
    if (p.version !== DRAFT_VERSION || p.projectId !== projectId || p.missionId !== missionId) {
      return null;
    }
    return p;
  } catch {
    return null;
  }
}

export function clearDraft(
  projectId: string,
  missionId: string,
  store: DraftStorage | null = storage(),
): void {
  store?.removeItem(draftKey(projectId, missionId));
}

/** Remove every draft belonging to a project (used when the project dies). */
export function clearProjectDrafts(projectId: string, store: DraftStorage | null = storage()): void {
  if (!store) return;
  const doomed: string[] = [];
  for (let i = 0; i < store.length; i++) {
    const k = store.key(i);
    if (k && k.startsWith(`${PREFIX}${projectId}.`)) doomed.push(k);
  }
  for (const k of doomed) store.removeItem(k);
}

/**
 * True when the local draft is newer than the last backend save — the classic
 * "closed the tab before saving" scenario that deserves a recovery prompt.
 */
export function isDraftNewerThanMission(draft: DraftPayload, missionUpdatedAt: string): boolean {
  const t = Date.parse(missionUpdatedAt);
  if (!Number.isFinite(t)) return true;
  return draft.savedAt > t;
}

// ---------------------------------------------------------------------------
// Store <-> draft bridges
// ---------------------------------------------------------------------------

export function captureDraftFromStores(): Omit<DraftPayload, 'version' | 'projectId' | 'missionId'> | null {
  const ms = useMissionStore.getState();
  if (!ms.dirty) return null; // nothing unsaved worth snapshotting
  const tr = useTurnRadiusStore.getState();
  return {
    savedAt: Date.now(),
    features: useDrawStore.getState().features,
    planner: {
      droneId: ms.droneId,
      altitude: ms.altitude,
      overlapFrontal: ms.overlapFrontal,
      overlapLateral: ms.overlapLateral,
      altitudeMode: ms.altitudeMode,
      missionVariant: ms.missionVariant,
      widthLeft: ms.widthLeft,
      widthRight: ms.widthRight,
      captureMode: ms.captureMode,
      gridRotationDeg: ms.gridRotationDeg,
      gridType: ms.gridType,
    },
    turn: {
      mode: tr.mode,
      manualRadius: tr.manualRadius,
      speedOverride: tr.speedOverride,
      safetyFactor: tr.safetyFactor,
      clearance: tr.clearance,
      maxLatAccel: tr.maxLatAccel,
      minRadius: tr.minRadius,
      maxRadius: tr.maxRadius,
    },
  };
}

/** Re-apply a recovered draft without marking anything as freshly loaded. */
export function applyDraftToStores(draft: DraftPayload): void {
  useDrawStore.getState().runSilently(() => {
    useDrawStore.getState().loadFeatures(draft.features);
    // gridResult is intentionally omitted: any server-restored plan stays on
    // screen but becomes stale, because noteGeometryChanged() below marks the
    // session dirty+stale exactly as if the operator had re-edited manually.
    useMissionStore.getState().hydrateMission({ ...draft.planner });
  });
  const tr = useTurnRadiusStore.getState();
  tr.setMode(draft.turn.mode);
  tr.setManualRadius(draft.turn.manualRadius);
  if (draft.turn.speedOverride != null) tr.setSpeedOverride(draft.turn.speedOverride);
  tr.setSafetyFactor(draft.turn.safetyFactor);
  tr.setClearance(draft.turn.clearance);
  tr.setMaxLatAccel(draft.turn.maxLatAccel);
  tr.setMinRadius(draft.turn.minRadius);
  tr.setMaxRadius(draft.turn.maxRadius);
  useMissionStore.getState().noteGeometryChanged();
}

// ---------------------------------------------------------------------------
// Recovery offer (never silent)
// ---------------------------------------------------------------------------

interface DraftRecoveryState {
  /** Pending recovery prompt: a draft newer than the saved mission exists. */
  offer: DraftPayload | null;
  setOffer: (d: DraftPayload | null) => void;
  clearOffer: () => void;
}

export const useDraftRecoveryStore = create<DraftRecoveryState>((set) => ({
  offer: null,
  setOffer: (offer) => set({ offer }),
  clearOffer: () => set({ offer: null }),
}));
