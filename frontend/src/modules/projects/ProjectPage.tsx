import { useEffect, useRef, useState } from 'react';
import { useParams, useNavigate } from 'react-router-dom';
import MapView from '@/modules/map/MapView';
import DrawingToolbar from '@/modules/map/DrawingToolbar';
import PropertiesPanel from '@/modules/planning/PropertiesPanel';
import { useProjectStore } from './store';
import { useMissionListStore } from '@/modules/missions/missionListStore';
import { useMissionStore } from '@/modules/missions/planningStore';
import { useDrawStore } from '@/modules/map/drawStore';
import { useTurnRadiusStore } from '@/modules/planning/turnRadiusStore';
import { useMissionLoader } from '@/modules/missions/useMissionLoader';
import {
  loadDraft,
  saveDraft,
  captureDraftFromStores,
  isDraftNewerThanMission,
  useDraftRecoveryStore,
} from '@/modules/missions/draftStore';
import { classifyDeepLink, projectUrl } from '@/modules/missions/deepLink';
import { useBreakpoint, useEscapeKey, currentBreakpoint } from '@/shared/hooks/useBreakpoint';
import { useShellUiStore } from '@/app/layouts/uiStore';

/**
 * Fase 17D — canonical workspace page.
 * /projects/:projectId                → project view
 * /projects/:projectId/missions/:id   → canonical mission deep link
 * A direct hit or an F5 must restore the exact mission (geometry, planner
 * inputs, plan). Invalid URLs get a friendly dead-end, never a silent swap.
 */
export default function ProjectPage() {
  const { projectId, missionId } = useParams();
  const navigate = useNavigate();

  const projects = useProjectStore((s) => s.projects);
  const selectedProjectId = useProjectStore((s) => s.selectedProjectId);
  const selectProject = useProjectStore((s) => s.selectProject);
  const fetchProjects = useProjectStore((s) => s.fetchProjects);
  const missions = useMissionListStore((s) => s.missions);
  const selectedMissionId = useMissionListStore((s) => s.selectedMissionId);
  const selectMission = useMissionListStore((s) => s.selectMission);
  const fetchMissions = useMissionListStore((s) => s.fetchMissions);
  const dirty = useMissionStore((s) => s.dirty);
  const loadMission = useMissionLoader();

  // Fase 17E — responsive inspector: static on desktop, drawer otherwise.
  const bp = useBreakpoint();
  const inspectorOpen = useShellUiStore((s) => s.inspectorOpen);
  const openInspector = useShellUiStore((s) => s.openInspector);
  const closeInspector = useShellUiStore((s) => s.closeInspector);
  useEscapeKey(bp !== 'desktop' && inspectorOpen, closeInspector);

  const [projectsReady, setProjectsReady] = useState(false);
  const [missionsReadyFor, setMissionsReadyFor] = useState<string | null>(null);
  /** Suppresses draft writes while a mission is being restored programmatically. */
  const restoringRef = useRef(false);

  useEffect(() => {
    let alive = true;
    fetchProjects().finally(() => {
      if (alive) setProjectsReady(true);
    });
    return () => {
      alive = false;
    };
  }, [fetchProjects]);

  // The URL is authoritative for the project context.
  useEffect(() => {
    if (projectId) selectProject(projectId);
  }, [projectId, selectProject]);

  useEffect(() => {
    let alive = true;
    if (!selectedProjectId) {
      setMissionsReadyFor(null);
      return;
    }
    fetchMissions().finally(() => {
      if (alive) setMissionsReadyFor(selectedProjectId);
    });
    return () => {
      alive = false;
    };
  }, [selectedProjectId, fetchMissions]);

  const projectFound = !!projectId && projects.some((p) => p.id === projectId);
  const missionsLoaded = !!projectId && missionsReadyFor === projectId;
  const missionFound: boolean | null = !missionId
    ? null
    : missions.some((m) => m.id === missionId)
      ? true
      : missionsLoaded
        ? false
        : null;

  const linkState = classifyDeepLink({
    urlProjectId: projectId,
    urlMissionId: missionId,
    projectsLoaded: projectsReady,
    missionsLoaded,
    projectFound,
    missionFound,
  });

  // ── Restore the mission addressed by the URL ────────────────────────────
  useEffect(() => {
    if (linkState !== 'ok' || !projectId || !missionId) return;
    if (selectedMissionId === missionId) return;
    let alive = true;
    restoringRef.current = true;
    (async () => {
      useDrawStore.getState().resetEditor();
      useMissionStore.getState().clear();
      await loadMission(missionId);
      if (!alive) return;
      selectMission(missionId);
      // Fase 17E §11 — a deep link on tablet/compact surfaces the inspector
      // immediately so the restored plan is visible without hunting for it.
      if (currentBreakpoint() !== 'desktop') {
        useShellUiStore.getState().openInspector();
      }
      // Fase 17D §6 — offer recovery when a newer local draft exists.
      const draft = loadDraft(projectId, missionId);
      const entry = useMissionListStore
        .getState()
        .missions.find((m) => m.id === missionId);
      if (
        draft &&
        (!entry?.updated_at || isDraftNewerThanMission(draft, entry.updated_at))
      ) {
        useDraftRecoveryStore.getState().setOffer(draft);
      } else {
        useDraftRecoveryStore.getState().clearOffer();
      }
      restoringRef.current = false;
    })();
    return () => {
      alive = false;
    };
  }, [linkState, projectId, missionId, selectedMissionId, selectMission, loadMission]);

  // Leaving the mission route (URL edited back to project level) drops the
  // planner context — guarded like any other internal navigation.
  useEffect(() => {
    if (linkState !== 'ok' || missionId || !selectedMissionId) return;
    useDrawStore.getState().resetEditor();
    useMissionStore.getState().clear();
    selectMission(null);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [linkState, missionId]);

  // ── Local draft persistence (browser only — never backend autosave) ─────
  useEffect(() => {
    if (!projectId || !missionId) return;
    let timer: ReturnType<typeof setTimeout> | undefined;
    const scheduleWrite = () => {
      if (timer) clearTimeout(timer);
      timer = setTimeout(() => {
        if (restoringRef.current) return;
        const payload = captureDraftFromStores();
        if (payload) saveDraft(projectId, missionId, payload);
      }, 800);
    };
    const unsubs = [
      useMissionStore.subscribe(scheduleWrite),
      useDrawStore.subscribe(scheduleWrite),
      useTurnRadiusStore.subscribe(scheduleWrite),
    ];
    return () => {
      if (timer) clearTimeout(timer);
      unsubs.forEach((u) => u());
    };
  }, [projectId, missionId]);

  // ── Browser-native protection for refresh/close ──────────────────────────
  useEffect(() => {
    if (!dirty) return;
    const handler = (e: BeforeUnloadEvent) => {
      e.preventDefault();
      e.returnValue = '';
    };
    window.addEventListener('beforeunload', handler);
    return () => window.removeEventListener('beforeunload', handler);
  }, [dirty]);

  if (linkState === 'loading') {
    return (
      <div className="h-full w-full flex items-center justify-center text-xs" style={{ color: 'var(--color-text-secondary)' }}>
        Cargando…
      </div>
    );
  }

  if (linkState === 'project-missing' || linkState === 'mission-missing') {
    return (
      <div className="h-full w-full flex items-center justify-center">
        <div
          data-testid="deeplink-missing"
          className="rounded p-6 w-96 space-y-3 text-center"
          style={{ backgroundColor: 'var(--color-panel)', border: '1px solid var(--color-border)' }}
        >
          <div className="text-sm font-semibold" style={{ color: 'var(--color-text)' }}>
            {linkState === 'project-missing'
              ? 'Este proyecto no existe o no tienes acceso'
              : 'Esta misión no existe o no pertenece al proyecto'}
          </div>
          <div className="text-xs leading-snug" style={{ color: 'var(--color-text-secondary)' }}>
            Es posible que el enlace haya sido eliminado o que la dirección esté incompleta.
          </div>
          <button
            onClick={() =>
              navigate(linkState === 'project-missing' ? '/projects' : projectUrl(projectId ?? ''))
            }
            className="px-3 py-1.5 text-xs rounded font-medium text-white"
            style={{ backgroundColor: '#4f8cff' }}
          >
            {linkState === 'project-missing' ? 'Ir a proyectos' : 'Volver al proyecto'}
          </button>
        </div>
      </div>
    );
  }

  return (
    <div className="h-full w-full flex">
      <div className="flex-1 relative min-w-0">
        <DrawingToolbar />
        <MapView />
        {bp !== 'desktop' && !inspectorOpen && (
          <button
            data-testid="inspector-open"
            onClick={openInspector}
            aria-label="Abrir panel del plan"
            className="absolute right-3 top-[3.75rem] z-10 w-10 h-10 rounded-full shadow-lg border flex items-center justify-center text-sm focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[#4f8cff]"
            style={{
              backgroundColor: 'var(--color-panel)',
              borderColor: 'var(--color-border)',
              color: 'var(--color-text)',
            }}
          >
            🧭
          </button>
        )}
      </div>

      {bp === 'desktop' && <PropertiesPanel />}

      {bp !== 'desktop' && inspectorOpen && (
        <>
          <div
            className="fixed inset-0 z-30"
            style={{ backgroundColor: 'rgba(0,0,0,0.45)' }}
            onClick={closeInspector}
            aria-hidden="true"
          />
          <aside
            data-testid="inspector-drawer"
            className="fixed inset-y-0 right-0 z-40 w-80 max-w-[88vw] shadow-2xl overflow-hidden"
            style={{ backgroundColor: 'var(--color-panel)' }}
          >
            <PropertiesPanel onClose={closeInspector} />
          </aside>
        </>
      )}
    </div>
  );
}
