import { describe, it, expect } from 'vitest';
import { isCorridorType, isAreaType, missionTypeLabel } from './missionTypes';

describe('missionTypes (Fase 15C)', () => {
  it('detects canonical and legacy corridor types', () => {
    expect(isCorridorType('LINEAR_CORRIDOR')).toBe(true);
    expect(isCorridorType('linear_corridor')).toBe(true);
    expect(isCorridorType('AREA_GRID')).toBe(false);
    expect(isCorridorType('grid')).toBe(false);
  });

  it('detects canonical and legacy area types', () => {
    expect(isAreaType('AREA_GRID')).toBe(true);
    expect(isAreaType('grid')).toBe(true);
    expect(isAreaType('LINEAR_CORRIDOR')).toBe(false);
  });

  it('labels types in Spanish', () => {
    expect(missionTypeLabel('LINEAR_CORRIDOR')).toBe('Corredor');
    expect(missionTypeLabel('linear_corridor')).toBe('Corredor');
    expect(missionTypeLabel('AREA_GRID')).toBe('Área');
    expect(missionTypeLabel('grid')).toBe('Área');
  });
});
