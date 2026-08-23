import { useNavigate } from 'react-router-dom';
import { useProjectStore } from '@/modules/projects/store';
import { useThemeStore } from '@/shared/hooks/useTheme';
import { useAuthStore } from '@/modules/auth/authStore';
import { useSidebarStore } from './sidebarStore';
import ProjectTree from '@/modules/projects/ProjectTree';
import LayerPanel from './LayerPanel';
import MissionPanel from '@/modules/missions/MissionPanel';
import ExportPanel from '@/modules/export/ExportPanel';
import { useMissionStore } from '@/modules/missions/planningStore';
import { useSaveMission } from '@/modules/missions/useSaveMission';
import { proceedWithGuard } from '@/modules/missions/navGuardStore';
import AdSlot from '@/shared/components/AdSlot';

type Tab = 'projects' | 'basemap' | 'missions' | 'export';

interface SidebarProps {
  variant?: 'static' | 'drawer';
  onClose?: () => void;
}

export default function Sidebar({ variant = 'static', onClose }: SidebarProps) {
  const { activeTab, setActiveTab } = useSidebarStore();
  const { isDark, toggle } = useThemeStore();
  const { user, logout } = useAuthStore();
  const dirty = useMissionStore((s) => s.dirty);
  const saveMission = useSaveMission();
  const navigate = useNavigate();

  // Fase 17D §9 — leaving the planner via logout is guarded too.
  const handleLogout = () => {
    proceedWithGuard({
      dirty,
      message: 'Hay cambios sin guardar. Se perderán si cierras sesión sin guardar.',
      save: () => saveMission(),
      cleanup: () => {
        useMissionStore.getState().clear();
      },
      proceed: () => {
        logout();
        navigate('/');
      },
    });
  };

  // Fase 17E §12 — Spanish tab labels.
  const tabs: { id: Tab; label: string; icon: string }[] = [
    { id: 'projects', label: 'Proyectos', icon: '📁' },
    { id: 'basemap', label: 'Mapa base', icon: '🗺️' },
    { id: 'missions', label: 'Misiones', icon: '✈️' },
    { id: 'export', label: 'Exportar', icon: '📤' },
  ];

  return (
    <aside
      className={
        variant === 'static'
          ? 'w-72 flex flex-col border-r shrink-0 h-full'
          : 'w-72 max-w-[85vw] h-full flex flex-col border-r'
      }
      style={{
        backgroundColor: 'var(--color-panel)',
        borderColor: 'var(--color-border)',
      }}
    >
      <div className="flex items-center justify-between px-4 py-3 border-b" style={{ borderColor: 'var(--color-border)' }}>
        <div className="flex items-center gap-2">
          <img src="/icon-map2drone.png" alt="Map2Drone" className="w-6 h-6" />
          <span className="font-semibold text-sm">Map2Drone</span>
        </div>
        <div className="flex items-center gap-1">
          <button
            onClick={toggle}
            aria-label={isDark ? 'Cambiar a tema claro' : 'Cambiar a tema oscuro'}
            className="text-xs w-8 h-8 rounded flex items-center justify-center"
            style={{ backgroundColor: 'var(--color-surface)' }}
          >
            {isDark ? '☀️' : '🌙'}
          </button>
          {variant === 'drawer' && (
            <button
              onClick={onClose}
              aria-label="Cerrar panel lateral"
              data-testid="sidebar-close"
              className="text-xs w-8 h-8 rounded flex items-center justify-center"
              style={{ color: 'var(--color-text-secondary)' }}
            >
              ✕
            </button>
          )}
        </div>
      </div>

      <div className="flex border-b" style={{ borderColor: 'var(--color-border)' }}>
        {tabs.map((t) => (
          <button
            key={t.id}
            onClick={() => setActiveTab(t.id)}
            aria-label={`Pestaña ${t.label}`}
            className="flex-1 py-2 text-xs font-medium transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-[#4f8cff]"
            style={{
              backgroundColor: activeTab === t.id ? 'var(--color-surface)' : 'transparent',
              color: activeTab === t.id ? 'var(--color-text)' : 'var(--color-text-secondary)',
              borderBottom: activeTab === t.id ? '2px solid #4f8cff' : '2px solid transparent',
            }}
          >
            <span aria-hidden="true">{t.icon}</span> {t.label}
          </button>
        ))}
      </div>

      <div className="flex-1 overflow-y-auto p-2">
        {activeTab === 'projects' && <ProjectTree />}
        {activeTab === 'basemap' && <LayerPanel />}
        {activeTab === 'missions' && <MissionPanel />}
        {activeTab === 'export' && <ExportPanel />}
      </div>
      <AdSlot slotId="sidebar-banner" format="horizontal" className="px-2 py-1" />
      <div className="flex items-center justify-between gap-2 px-4 py-2 border-t text-xs"
        style={{ borderColor: 'var(--color-border)', color: 'var(--color-text-secondary)' }}>
        <span className="truncate">{user?.full_name || user?.email}</span>
        <button
          onClick={handleLogout}
          aria-label="Cerrar sesión"
          className="text-xs px-2 py-1.5 rounded hover:bg-red-100 hover:text-red-600 transition-colors shrink-0"
        >
          Salir
        </button>
      </div>
    </aside>
  );
}
