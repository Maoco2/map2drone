import { useMemo } from 'react';
import type { Camera, Drone, CaptureIntervalResult } from '@/shared/types/project';
import { useMissionStore } from '@/modules/missions/planningStore';
import { computeLiveCapture } from '@/shared/utils/captureInterval';
import {
  CAPTURE_MODES,
  CAPTURE_MODE_INFO,
  captureSummaryRows,
  type CaptureMode,
} from './generateRequest';

interface CaptureModeCardProps {
  drone?: Drone;
  camera?: Camera;
}

/**
 * Fase 17C P0 — expose the certified capture_mode decision (TIME/DISTANCE/NONE).
 * Engine values are shown verbatim; before Generate the local mirror is
 * explicitly labeled as an estimate. NONE never invents triggers.
 */
export default function CaptureModeCard({ drone, camera }: CaptureModeCardProps) {
  const captureMode = useMissionStore((s) => s.captureMode);
  const setCaptureMode = useMissionStore((s) => s.setCaptureMode);
  const altitude = useMissionStore((s) => s.altitude);
  const overlapFrontal = useMissionStore((s) => s.overlapFrontal);
  const overlapLateral = useMissionStore((s) => s.overlapLateral);
  const altitudeMode = useMissionStore((s) => s.altitudeMode);

  const liveEstimate = useMemo(() => {
    if (!camera || !drone) return null;
    return computeLiveCapture({
      altitude: Number(altitude),
      camera,
      drone,
      captureMode,
      frontOverlap: Number(overlapFrontal),
      terrainFollow: altitudeMode === 'ground',
    });
  }, [camera, drone, altitude, overlapFrontal, altitudeMode, captureMode]);

  const info = CAPTURE_MODE_INFO[captureMode];

  return (
    <div
      data-testid="capture-mode-card"
      className="space-y-2 p-2 rounded text-xs"
      style={{ backgroundColor: 'var(--color-surface)', border: '1px solid var(--color-border)' }}
    >
      <div className="font-semibold" style={{ color: 'var(--color-text)' }}>
        Modo de captura
      </div>

      <div className="flex gap-1">
        {CAPTURE_MODES.map((m: CaptureMode) => (
          <button
            key={m}
            data-testid={`capture-mode-${m.toLowerCase()}`}
            onClick={() => setCaptureMode(m)}
            className={`flex-1 py-1.5 rounded font-medium border transition-colors ${
              captureMode === m ? 'text-white' : 'opacity-70 hover:opacity-100'
            }`}
            style={{
              backgroundColor: captureMode === m ? '#4f8cff' : 'transparent',
              borderColor: 'var(--color-border)',
              color: captureMode === m ? '#fff' : 'var(--color-text)',
            }}
            title={CAPTURE_MODE_INFO[m].label}
          >
            {m}
          </button>
        ))}
      </div>

      <div className="leading-snug" style={{ color: 'var(--color-text-secondary)' }}>
        <span className="font-medium" style={{ color: 'var(--color-text)' }}>
          {info.label}
        </span>{' '}
        · {info.hint}
      </div>

      {captureMode === 'NONE' ? (
        <div
          data-testid="capture-disabled-note"
          className="px-2 py-1.5 rounded font-medium"
          style={{ color: '#ffb74d', backgroundColor: 'rgba(255,183,77,0.12)' }}
        >
          Captura automática: Desactivada — no se generarán disparos de foto.
        </div>
      ) : !camera || !drone ? (
        <div className="leading-snug" style={{ color: '#ffb74d' }}>
          Selecciona una aeronave con cámara para ver el intervalo o espaciado.
        </div>
      ) : null}

      {captureMode !== 'NONE' && camera && drone && (
        <EngineOrEstimate estimate={liveEstimate?.result ?? null} />
      )}
    </div>
  );
}

function EngineOrEstimate({
  estimate,
}: {
  estimate: CaptureIntervalResult | null;
}) {
  const gridResult = useMissionStore((s) => s.gridResult);
  const resultStale = useMissionStore((s) => s.resultStale);
  const captureMode = useMissionStore((s) => s.captureMode);

  const engineFresh = gridResult && !resultStale ? gridResult.capture_interval : null;
  const source = engineFresh ? 'motor de captura' : 'estimación local (pendiente de generar)';
  const ci = engineFresh ?? estimate;

  const rows = captureSummaryRows(captureMode, ci);

  return (
    <div className="space-y-1 pt-1 border-t" style={{ borderColor: 'var(--color-border)' }}>
      {rows.map((r) => (
        <div key={r.label} className="flex justify-between gap-2">
          <span style={{ color: 'var(--color-text-secondary)' }}>{r.label}</span>
          <span className="font-mono" data-testid={`capture-row-${r.label}`}>
            {r.value}
          </span>
        </div>
      ))}
      <div className="text-[10px]" style={{ color: 'var(--color-text-secondary)' }}>
        Fuente: {source}
      </div>
      {!engineFresh && (
        <div className="text-[10px]" style={{ color: 'var(--color-text-secondary)' }}>
          El valor definitivo lo entrega el motor al generar la misión.
        </div>
      )}
    </div>
  );
}
