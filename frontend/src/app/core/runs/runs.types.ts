/** Mirrors the backend's RunDtos (spec §6, §8.5). */

import { LogicalDate } from '../time/logical-date';
import { PointsEnvelope } from '../points/points.types';

/** EASY: an ordinary run under 10 km, neither intervals nor tempo (owner request). */
export type RunType = 'LONG' | 'EASY' | 'INTERVAL' | 'TEMPO';

export type Bracket = 'D5K' | 'D10K' | 'D15K' | 'D21K' | 'D25K' | 'D42K' | 'D50K';

export interface Run {
  id: string;
  /** Echoed back on edit so a stale device cannot overwrite a newer one. */
  version: number;
  date: LogicalDate;
  distanceMeters: number;
  durationSeconds: number;
  type: RunType;
  paceSecPerKm: number;
  note: string | null;
  feltEffort: number | null;
}

export interface LogRunPayload {
  date: LogicalDate;
  distanceMeters: number;
  durationSeconds: number;
  type?: RunType;
  note?: string;
  feltEffort?: number;
}

export interface RunWriteResponse {
  run: Run;
  points: PointsEnvelope;
}

export interface DeleteRunResponse {
  points: PointsEnvelope;
}

export interface RunRecords {
  lifetimeRunPoints: number;
  topByDistance: Run[];
  topByPace: Run[];
  byBracket: Record<Bracket, Run[]>;
}

/** One week of running (Monday start), split by felt effort. */
export interface RunWeek {
  weekStart: LogicalDate;
  metres: number;
  easyMetres: number;
  hardMetres: number;
  unratedMetres: number;
}

/** Weekly load: the ~10% rule against last week and the easy share (server-computed). */
export interface RunLoad {
  weeks: RunWeek[];
  thisWeekMetres: number;
  lastWeekMetres: number;
  changePercent: number | null;
  warning: boolean;
  capMetres: number | null;
  easyPercent: number | null;
  unratedRuns: number;
}

/** One of the 4+2 plan's two runs this week. */
export interface RunPlanSession {
  date: string;
  title: string;
  detail: string;
  effort: string;
  /** A run is logged on that day. */
  done: boolean;
}

/** The 4+2 plan's runs for this week: Thursday quality, Saturday long. */
export interface RunPlan {
  /** 1-based week of the 8-week build; 0 before it starts. */
  week: number;
  weeks: number;
  startsOn: string;
  weekStart: string;
  weekKm: number;
  deload: boolean;
  finished: boolean;
  thursday: RunPlanSession;
  saturday: RunPlanSession;
}
