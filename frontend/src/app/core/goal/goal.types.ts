/** Mirrors the backend's GoalDtos (spec §5.4, §8.6). */

import { LogicalDate } from '../time/logical-date';

export type GoalKind =
  | 'HABIT_ADHERENCE'
  | 'EXERCISE_TARGET'
  | 'RUN_DISTANCE'
  | 'BODY_METRIC'
  | 'CUSTOM'
  | 'STEP_DAYS'
  | 'NUTRITION_DAYS'
  | 'WORKOUT_DAYS';
/** Which days a NUTRITION_DAYS goal counts: protein target reached, or calorie budget kept. */
export type GoalNutritionMetric = 'PROTEIN' | 'CALORIES';
export type GoalPeriodType = 'WEEK' | 'MONTH' | 'YEAR' | 'TARGET_DATE';
/** What got in the way of a missed goal. */
export type GoalMissReason = 'TOO_BIG' | 'NO_TIME' | 'INJURY' | 'LOST_INTEREST';
export type GoalStatus = 'ACTIVE' | 'COMPLETED' | 'FAILED' | 'ARCHIVED';

/** A quarter of a year goal. */
export interface GoalCheckpoint {
  quarter: number;
  dueOn: LogicalDate;
  target: number;
  reachedOn: LogicalDate | null;
  /** Its date passed without reaching the target; costs nothing. */
  missed: boolean;
}

export interface Goal {
  id: string;
  title: string;
  description: string | null;
  kind: GoalKind;
  periodType: GoalPeriodType;
  startDate: LogicalDate;
  endDate: LogicalDate | null;
  rewardPoints: number;
  status: GoalStatus;
  habitId: string | null;
  exerciseId: string | null;
  targetValue: number | null;
  currentValue: number;
  progressFraction: number;
  /** A weight goal's weight, or a lift goal's best, from before it began. */
  startValue: number | null;
  /** A weight goal whose target is below where it started. */
  lowering: boolean;
  /** A habit goal at its streak: claimable, even if the streak later breaks. */
  reached: boolean;
  /** What a custom goal counts ("books"). */
  unit: string | null;
  nutritionMetric: GoalNutritionMetric | null;
  /** Where an even pace would be by today; null where pace means nothing. */
  expectedValue: number | null;
  /** Days left counting today (1 on the last day); null without an end date. */
  daysLeft: number | null;
  /** What missing the deadline costs, fixed when the goal was made (points idea 17); 0 for none. */
  missPenalty: number;
  /** Why it matters, in the user's own words. */
  why: string | null;
  /** One of up to three goals for a whole year, with quarterly checkpoints. */
  yearGoal: boolean;
  /** False for a goal set ahead, before its first day. */
  started: boolean;
  /** The day it was finished, or the deadline it missed. */
  endedOn: LogicalDate | null;
  /** Whether its full-screen ending has been shown. */
  endingSeen: boolean;
  missReason: GoalMissReason | null;
  /** The target offered for the next goal once this one has ended. */
  nextTarget: number | null;
  checkpoints: GoalCheckpoint[];
}

/**
 * Every field optional: a PATCH changes only what it names. Kind, period, start date and
 * what the goal measures are not here — changing what a goal counts halfway through
 * would mean its progress so far was measuring something else.
 */
export interface UpdateGoalPayload {
  title?: string;
  description?: string;
  targetDate?: LogicalDate;
  rewardPoints?: number;
  targetValue?: number;
  /** Blank clears it. */
  why?: string;
}

export interface CreateGoalPayload {
  title: string;
  description?: string;
  kind: GoalKind;
  periodType: GoalPeriodType;
  startDate: LogicalDate;
  targetDate?: LogicalDate;
  rewardPoints?: number;
  habitId?: string;
  exerciseId?: string;
  targetValue?: number;
  unit?: string;
  nutritionMetric?: GoalNutritionMetric;
  why?: string;
  yearGoal?: boolean;
}
