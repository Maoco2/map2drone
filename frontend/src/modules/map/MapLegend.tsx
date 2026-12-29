import { useState } from 'react';
import { useDisplay, defaults } from './display';

const labels: Record<keyof typeof defaults, string> = {
  polygon: 'Polígono de captura', coverage: 'Huellas estimadas', lines: 'Pasadas', turns: 'Conexiones del plan', estimate: 'Curvas orientativas · 19 m',
  home: 'Home', approach: 'Ida y regreso · referencia',
  points: 'Waypoints', numbers: 'Mostrar números a todo zoom',
  heights: 'Alturas al ampliar', photos: 'Disparos del plan', controls: 'Controles de pasada',
};

export default function MapLegend() {
  const [open, setOpen] = useState(false);
  const layers = useDisplay();
  return <div className="absolute right-3 bottom-16 z-10 rounded-xl shadow-lg border text-xs"
    style={{background:'var(--color-panel)',color:'var(--color-text)',borderColor:'var(--color-border)'}}
    onClick={e=>e.stopPropagation()}>
    <button className="px-3 py-2 font-semibold w-full text-left" data-testid="map-legend-toggle"
      aria-expanded={open} onClick={()=>setOpen(!open)}>▤ Capas y leyenda {open ? '−' : '+'}</button>
    {open && <div data-testid="map-legend" className="px-3 pb-3 overflow-y-auto max-h-[52vh] w-56">
      {(Object.keys(labels) as (keyof typeof defaults)[]).map(k =>
        <label key={k} className="flex gap-2 py-1 items-center">
          <input type="checkbox" checked={layers[k]} onChange={()=>useDisplay.setState({[k]:!layers[k]})}/>
          {labels[k]}
        </label>)}
      <p className="text-[11px] opacity-80 mt-2">Verde · captura<br/>Morado · giro · Amarillo · control<br/>Azul · ida · Naranja · regreso</p>
      <p className="text-[11px] mt-2">Huellas solo si el plan incluye posiciones de foto. Las guías son ilustrativas. No se exportan ni predicen el recorrido real.</p>
      <button className="mt-2 underline" onClick={()=>useDisplay.setState(defaults)}>Restablecer capas</button>
    </div>}
  </div>;
}
