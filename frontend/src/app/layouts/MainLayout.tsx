import { Outlet } from 'react-router-dom';
import Sidebar from './Sidebar';
import StatusBar from './StatusBar';
import NavGuardDialog from './NavGuardDialog';
import { useBreakpoint, useEscapeKey } from '@/shared/hooks/useBreakpoint';
import { useShellUiStore } from './uiStore';

/**
 * Fase 17E — responsive shell.
 * desktop (≥1024): Sidebar | Map | Inspector (all static).
 * tablet/compact (<1024): full-width map + floating top bar; the sidebar
 * becomes a left drawer. The inspector drawer is owned by ProjectPage.
 */
export default function MainLayout() {
  const bp = useBreakpoint();
  const sidebarOpen = useShellUiStore((s) => s.sidebarOpen);
  const openSidebar = useShellUiStore((s) => s.openSidebar);
  const closeSidebar = useShellUiStore((s) => s.closeSidebar);

  useEscapeKey(bp !== 'desktop' && sidebarOpen, closeSidebar);

  return (
    <div className="h-full w-full flex flex-col" style={{ backgroundColor: 'var(--color-surface)' }}>
      <div className="flex flex-1 overflow-hidden relative">
        {bp === 'desktop' && (
          <>
            <Sidebar variant="static" />
            <main className="flex-1 relative overflow-hidden">
              <Outlet />
            </main>
          </>
        )}

        {bp !== 'desktop' && (
          <>
            <main className="flex-1 relative overflow-hidden">
              {/* Compact/tablet context bar — never covers the toolbar column */}
              <div
                data-testid="mobile-topbar"
                className="absolute top-0 inset-x-0 z-20 h-12 flex items-center gap-1 px-2 border-b"
                style={{
                  backgroundColor: 'var(--color-panel)',
                  borderColor: 'var(--color-border)',
                }}
              >
                <button
                  onClick={openSidebar}
                  aria-label="Abrir panel lateral"
                  data-testid="sidebar-open"
                  className="w-10 h-10 rounded flex items-center justify-center text-base"
                  style={{ color: 'var(--color-text)' }}
                >
                  ☰
                </button>
                <img src="/icon-map2drone.png" alt="" className="w-5 h-5" />
                <span className="text-xs font-semibold" style={{ color: 'var(--color-text)' }}>
                  Map2Drone
                </span>
              </div>
              <div className="absolute inset-0 pt-12">
                <Outlet />
              </div>
            </main>

            {sidebarOpen && (
              <>
                <div
                  className="fixed inset-0 z-30"
                  style={{ backgroundColor: 'rgba(0,0,0,0.45)' }}
                  onClick={closeSidebar}
                  aria-hidden="true"
                />
                <div data-testid="sidebar-drawer" className="fixed inset-y-0 left-0 z-40 shadow-2xl">
                  <Sidebar variant="drawer" onClose={closeSidebar} />
                </div>
              </>
            )}
          </>
        )}
      </div>
      <StatusBar />
      <NavGuardDialog />
    </div>
  );
}
