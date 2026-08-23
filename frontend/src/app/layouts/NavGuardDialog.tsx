import { useNavGuardStore } from '@/modules/missions/navGuardStore';
import { useEscapeKey } from '@/shared/hooks/useBreakpoint';

/**
 * Fase 17D — Guardar | Descartar | Cancelar dialog for guarded internal
 * navigation while the planner has unsaved changes. Mounted once in
 * MainLayout; state lives in navGuardStore.
 */
export default function NavGuardDialog() {
  const pending = useNavGuardStore((s) => s.pending);
  const busy = useNavGuardStore((s) => s.busy);
  const cancel = useNavGuardStore((s) => s.cancel);
  const confirmSave = useNavGuardStore((s) => s.confirmSave);
  const confirmDiscard = useNavGuardStore((s) => s.confirmDiscard);

  // Fase 17E §10 — Escape cancels (keeps the operator in the planner).
  useEscapeKey(!!pending, cancel);

  if (!pending) return null;

  return (
    <div
      data-testid="nav-guard"
      role="alertdialog"
      aria-modal="true"
      aria-label="Hay cambios sin guardar"
      className="fixed inset-0 z-[100] flex items-center justify-center"
      style={{ backgroundColor: 'rgba(0,0,0,0.5)' }}
    >
      <div
        className="rounded p-4 w-80 space-y-3 shadow-xl"
        style={{ backgroundColor: 'var(--color-panel)', border: '1px solid var(--color-border)' }}
        onClick={(e) => e.stopPropagation()}
      >
        <div className="text-sm font-semibold" style={{ color: 'var(--color-text)' }}>
          Hay cambios sin guardar
        </div>
        <div className="text-xs leading-snug" style={{ color: 'var(--color-text-secondary)' }}>
          {pending.message ??
            'La misión tiene cambios que aún no se han guardado. ¿Qué quieres hacer?'}
        </div>
        <div className="flex gap-2 pt-1">
          <button
            onClick={cancel}
            disabled={busy}
            data-testid="nav-guard-cancel"
            className="flex-1 py-1.5 text-xs rounded border disabled:opacity-40"
            style={{
              backgroundColor: 'var(--color-surface)',
              borderColor: 'var(--color-border)',
              color: 'var(--color-text)',
            }}
          >
            Cancelar
          </button>
          <button
            onClick={confirmDiscard}
            disabled={busy}
            data-testid="nav-guard-discard"
            className="flex-1 py-1.5 text-xs rounded border font-medium disabled:opacity-40 hover:bg-red-50"
            style={{
              backgroundColor: 'var(--color-surface)',
              borderColor: '#ff5252',
              color: '#ff5252',
            }}
          >
            Descartar
          </button>
          <button
            onClick={confirmSave}
            disabled={busy}
            data-testid="nav-guard-save"
            className="flex-1 py-1.5 text-xs rounded font-medium text-white disabled:opacity-40"
            style={{ backgroundColor: '#00c853' }}
          >
            {busy ? 'Guardando…' : 'Guardar'}
          </button>
        </div>
      </div>
    </div>
  );
}
