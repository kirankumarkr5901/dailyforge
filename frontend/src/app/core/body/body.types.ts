/** Mirrors the backend's BodyDtos (spec §8.8). No points anywhere on this surface. */

import { LogicalDate } from '../time/logical-date';

export type BmiBand = 'UNDERWEIGHT' | 'NORMAL' | 'OVERWEIGHT' | 'OBESE';

export interface BodyMetric {
  id: string;
  date: LogicalDate;
  weightKg: number;
  heightCm: number | null;
  bodyFatPct: number | null;
  note: string | null;
  /** Tape measurements in cm; null when not taken that day. Limbs on both sides, biceps flexed. */
  neckCm: number | null;
  shouldersCm: number | null;
  chestCm: number | null;
  waistCm: number | null;
  hipsCm: number | null;
  bicepsLeftCm: number | null;
  bicepsRightCm: number | null;
  forearmLeftCm: number | null;
  forearmRightCm: number | null;
  thighLeftCm: number | null;
  thighRightCm: number | null;
  calfLeftCm: number | null;
  calfRightCm: number | null;
}

export type MeasurementKey =
  | 'neckCm'
  | 'shouldersCm'
  | 'chestCm'
  | 'waistCm'
  | 'hipsCm'
  | 'bicepsLeftCm'
  | 'bicepsRightCm'
  | 'forearmLeftCm'
  | 'forearmRightCm'
  | 'thighLeftCm'
  | 'thighRightCm'
  | 'calfLeftCm'
  | 'calfRightCm';

export type MeasurementGroup = 'Body' | 'Arms' | 'Legs';

/** Every tape measurement, in the order they're taken and shown (owner request: both sides). */
export const MEASUREMENTS: readonly {
  key: MeasurementKey;
  label: string;
  group: MeasurementGroup;
  min: number;
  max: number;
}[] = [
  { key: 'neckCm', label: 'Neck', group: 'Body', min: 15, max: 80 },
  { key: 'shouldersCm', label: 'Shoulders (around)', group: 'Body', min: 50, max: 250 },
  { key: 'chestCm', label: 'Chest', group: 'Body', min: 20, max: 250 },
  { key: 'waistCm', label: 'Waist', group: 'Body', min: 20, max: 250 },
  { key: 'hipsCm', label: 'Hips', group: 'Body', min: 20, max: 250 },
  { key: 'bicepsLeftCm', label: 'Biceps, left (flexed)', group: 'Arms', min: 10, max: 100 },
  { key: 'bicepsRightCm', label: 'Biceps, right (flexed)', group: 'Arms', min: 10, max: 100 },
  { key: 'forearmLeftCm', label: 'Forearm, left', group: 'Arms', min: 10, max: 80 },
  { key: 'forearmRightCm', label: 'Forearm, right', group: 'Arms', min: 10, max: 80 },
  { key: 'thighLeftCm', label: 'Thigh, left', group: 'Legs', min: 10, max: 150 },
  { key: 'thighRightCm', label: 'Thigh, right', group: 'Legs', min: 10, max: 150 },
  { key: 'calfLeftCm', label: 'Calf, left', group: 'Legs', min: 10, max: 100 },
  { key: 'calfRightCm', label: 'Calf, right', group: 'Legs', min: 10, max: 100 },
];

export const MEASUREMENT_GROUPS: readonly MeasurementGroup[] = ['Body', 'Arms', 'Legs'];

export interface LogWeightPayload {
  date: LogicalDate;
  weightKg: number;
  heightCm?: number;
  bodyFatPct?: number;
  note?: string;
  neckCm?: number;
  shouldersCm?: number;
  chestCm?: number;
  waistCm?: number;
  hipsCm?: number;
  bicepsLeftCm?: number;
  bicepsRightCm?: number;
  forearmLeftCm?: number;
  forearmRightCm?: number;
  thighLeftCm?: number;
  thighRightCm?: number;
  calfLeftCm?: number;
  calfRightCm?: number;
}

export type BodySex = 'MALE' | 'FEMALE';
export type BodyGoal = 'LOSE_FAT' | 'BUILD_MUSCLE' | 'RECOMP' | 'MAINTAIN';

/** Which body-fat formula, what the person is aiming for, and the estimates so far. */
export interface BodyProfile {
  sex: BodySex | null;
  goal: BodyGoal | null;
  bodyFat: { date: LogicalDate; pct: number }[];
}

/** The AI's read of the last eight weeks against the goal. */
export interface BodyDirection {
  verdict: 'ON_TRACK' | 'MIXED' | 'OFF_TRACK' | 'NOT_ENOUGH_DATA';
  summary: string;
  points: string[];
}

export interface MovingAveragePoint {
  date: LogicalDate;
  average: number;
}

export interface BodySummary {
  entries: BodyMetric[];
  currentWeightKg: number | null;
  bmi: number | null;
  band: BmiBand | null;
  deltaSinceLastLog: number | null;
  deltaSince30Days: number | null;
  movingAverage: MovingAveragePoint[];
  weeklyStreak: number;
  /** Latest 7-day average weight. */
  weeklyAverageKg: number | null;
  /** How much that average moved over two weeks; null without enough history. */
  weeklyAverageChange14Days: number | null;
  /** The average moved less than 0.2 kg in two weeks. */
  stalled: boolean;
}
