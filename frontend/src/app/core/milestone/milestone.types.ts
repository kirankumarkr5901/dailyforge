/** Mirrors the backend's MilestoneRecapResponse (spec §7 extension — "milestones for
 * every month, yearly", owner feedback). */

import { PointsCategory } from '../points/points.types';
import { LogicalDate } from '../time/logical-date';

export type RecapPeriod = 'MONTH' | 'YEAR';

export interface MilestoneRecap {
  startDate: LogicalDate;
  endDate: LogicalDate;
  totalPoints: number;
  byCategory: Partial<Record<PointsCategory, number>>;
  workoutDays: number;
  runDays: number;
  runDistanceMeters: number;
  habitsCompleted: number;
  goalsCompleted: number;
  /** The day that earned the most points; null when none earned any. */
  bestDay: LogicalDate | null;
  bestDayPoints: number;
  highlights: RecapHighlights;
}

/** PRs, longest run and streak, plus nutrition, weight and Forge 66 for the period. */
export interface RecapHighlights {
  prsSet: number;
  longestRunMeters: number;
  longestStreak: { habit: string; days: number } | null;
  foodLoggedDays: number;
  caloriesOnTargetDays: number;
  proteinOnTargetDays: number;
  weightStartKg: number | null;
  weightEndKg: number | null;
  forgeQuestsDone: number;
  forgeActiveDays: number;
}
