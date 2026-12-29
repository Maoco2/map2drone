import { useMissionStore } from '@/modules/missions/planningStore';
import type { GridResult } from '@/shared/types/project';

export default function GroundProfile({ result }: {result: GridResult}) {
  const selected = useMissionStore(s => s.selectedWaypointIndex);
  const select = useMissionStore(s => s.setSelectedWaypointIndex);
  const points = result.waypoints;
  const home = result.turn_radius_result?.fly_route?.home_elevation_m;
  if (!Number.isFinite(home) || points.length < 2 ||
    points.some(w=>!Number.isFinite(w.elevation_msnm) || !Number.isFinite(w.altitude))) return null;
  const ground = points.map(w=>w.elevation_msnm! - home!);
  const flight = points.map(w=>w.altitude);
  const min = Math.min(...ground,...flight);
  const span = Math.max(...ground,...flight)-min || 1;
  const last = points.length-1;
  const i = Math.min(last, Math.max(0,selected ?? 0));
  const x = (j:number)=> 5 + 230*j/last;
  const y = (h:number)=> 96 - (h-min)/span*90;
  return <details className="rounded-lg p-2 text-xs border" style={{borderColor:'var(--color-border)'}} open>
    <summary className="cursor-pointer font-semibold">Perfil Ground · por waypoint</summary>
    <p className="mt-2">Altura desde despegue · {Math.min(...flight).toFixed(1)} a {Math.max(...flight).toFixed(1)} m</p>
    <svg viewBox="0 0 240 102" className="w-full cursor-crosshair" role="img" aria-label="Vuelo y terreno por número de waypoint"
      onPointerMove={e=>{
        const rect=e.currentTarget.getBoundingClientRect();
        select(Math.max(0,Math.min(last,Math.round(((e.clientX-rect.left)*240/rect.width-5)*last/230))));
      }}>
      {[ground,flight].map((a,k)=><polyline key={k} fill="none" stroke={k?'#24c993':'#eaa343'} strokeWidth="2"
        points={a.map((h,j)=>x(j)+','+y(h)).join(' ')}/>)}
      <line x1={x(i)} x2={x(i)} y1="0" y2="102" stroke="currentColor" strokeDasharray="3 3"/>
      <circle cx={x(i)} cy={y(flight[i])} r="3" fill="#24c993"/>
    </svg>
    <input aria-label="Seleccionar waypoint en el mapa" className="w-full" type="range" min="1" max={points.length}
      value={i+1} onChange={e=>select(Number(e.target.value)-1)}/>
    <div className="flex justify-between"><strong>WP {i+1}</strong><span>AGL estimada {(flight[i]-ground[i]).toFixed(1)} m</span></div>
    <p><span style={{color:'#24c993'}}>●</span> Vuelo {flight[i].toFixed(2)} m · <span style={{color:'#eaa343'}}>●</span> Suelo {ground[i].toFixed(2)} m</p>
    <p className="opacity-75 mt-1">Ambos relativos a Home. El DEM puede omitir obstáculos.</p>
  </details>;
}
