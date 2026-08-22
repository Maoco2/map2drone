/** Fase 15C — canonical/legacy mission type helpers (Operator UI). */

export function isCorridorType(missionType: string): boolean {
  return missionType === 'linear_corridor' || missionType === 'LINEAR_CORRIDOR';
}

export function isAreaType(missionType: string): boolean {
  return missionType === 'grid' || missionType === 'AREA_GRID';
}

export function missionTypeLabel(missionType: string): string {
  return isCorridorType(missionType) ? 'Corredor' : 'Área';
}
