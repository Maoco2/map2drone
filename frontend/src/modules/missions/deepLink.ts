import type { Mission } from '@/shared/types/project';

/**
 * Fase 17D — canonical deep-link URLs and pure deep-link classification.
 * The canonical mission URL is /projects/:projectId/missions/:missionId.
 */

export function projectUrl(projectId: string): string {
  return `/projects/${projectId}`;
}

export function missionUrl(projectId: string, missionId: string): string {
  return `${projectUrl(projectId)}/missions/${missionId}`;
}

export type DeepLinkState =
  | 'loading'
  | 'ok'
  | 'project-missing'
  | 'mission-missing';

/**
 * Classify a deep link once the relevant data is (or is not) available.
 * `projectFound === null` / `missionFound === null` mean "not fetched yet".
 * An invalid URL must resolve to a friendly missing state — never silently
 * fall back to another mission.
 */
export function classifyDeepLink(args: {
  urlProjectId: string | undefined;
  urlMissionId: string | undefined;
  projectsLoaded: boolean;
  missionsLoaded: boolean;
  projectFound: boolean;
  missionFound: boolean | null;
}): DeepLinkState {
  if (!args.urlProjectId) return 'project-missing';
  if (!args.projectsLoaded) return 'loading';
  if (!args.projectFound) return 'project-missing';
  if (!args.urlMissionId) return 'ok';
  if (!args.missionsLoaded) return 'loading';
  if (args.missionFound === null || !args.missionFound) return 'mission-missing';
  return 'ok';
}

// ---------------------------------------------------------------------------
// Duplicate mission (Fase 17D §4)
// ---------------------------------------------------------------------------

/** Fields contractually safe to reuse in a copy: inputs/config/geometry/plan. */
export const DUPLICATED_FIELDS = [
  'mission_type',
  'polygon_geojson',
  'centerline_geojson',
  'waypoints_json',
  'parameters_json',
  'grid_result_json',
] as const;

/** Identity fields that are NEVER carried into a copy. */
export const DUPLICATE_EXCLUDED_FIELDS = [
  'id',
  'project_id',
  'name',
  'created_at',
  'updated_at',
  'lineage_id',
  'mission_version',
  'parent_version',
] as const;

/** Exact wire shape sent when duplicating (backend fills the identity). */
export interface DuplicateMissionPayload {
  name: string;
  mission_type: string;
  polygon_geojson: string;
  centerline_geojson: string;
  waypoints_json: string;
  parameters_json: string;
  grid_result_json: string;
}

const COPY_SUFFIX = ' (copia)';

/**
 * Build the creation payload for a duplicated mission:
 * new mission_id + new lineage_id + version 1 + parent null come from the
 * backend create endpoint; here we only decide WHICH content fields travel.
 * The .m2d identity is derived from lineage at export time, so a copy is a
 * brand-new normative identity by construction.
 */
export function buildDuplicatePayload(src: Mission): DuplicateMissionPayload {
  let name = `${src.name}${COPY_SUFFIX}`;
  if (name.length > 255) name = name.slice(0, 255 - COPY_SUFFIX.length) + COPY_SUFFIX;
  return {
    name,
    mission_type: src.mission_type,
    polygon_geojson: src.polygon_geojson ?? '',
    centerline_geojson: src.centerline_geojson ?? '',
    waypoints_json: src.waypoints_json ?? '',
    parameters_json: src.parameters_json ?? '',
    grid_result_json: src.grid_result_json ?? '',
  };
}
