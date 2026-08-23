/**
 * Fase 17E §8 — unified engine notices for the operator.
 * Spanish primary text; the original technical string is secondary (expandable
 * details) only when it adds diagnostic value. Used by planner results,
 * turn-radius warnings and export readiness alike.
 */

export interface EngineNotice {
  level: 'warning' | 'error' | 'info';
  /** Operator-facing Spanish text. */
  message: string;
  /** Original technical text, shown only as a collapsible detail. */
  technical?: string;
}

const LEVEL_COLOR: Record<EngineNotice['level'], string> = {
  warning: '#ffb74d',
  error: '#ff5252',
  info: '#4f8cff',
};

const LEVEL_BG: Record<EngineNotice['level'], string> = {
  warning: 'rgba(255,183,77,0.12)',
  error: 'rgba(255,82,82,0.10)',
  info: 'rgba(79,140,255,0.10)',
};

const LEVEL_ICON: Record<EngineNotice['level'], string> = {
  warning: '⚠',
  error: '✖',
  info: 'ℹ',
};

export default function EngineNoticeList({ notices }: { notices: EngineNotice[] }) {
  if (!notices.length) return null;
  return (
    <div className="space-y-1" data-testid="engine-notices">
      {notices.map((n, i) => (
        <div
          key={i}
          role={n.level === 'error' ? 'alert' : undefined}
          className="text-xs p-2 rounded space-y-1 leading-snug"
          style={{ color: LEVEL_COLOR[n.level], backgroundColor: LEVEL_BG[n.level] }}
        >
          <div>
            {LEVEL_ICON[n.level]} {n.message}
          </div>
          {n.technical && n.technical !== n.message && (
            <details className="text-[10px] opacity-80">
              <summary className="cursor-pointer select-none">Detalle técnico</summary>
              <span style={{ color: 'var(--color-text-secondary)' }}>{n.technical}</span>
            </details>
          )}
        </div>
      ))}
    </div>
  );
}
