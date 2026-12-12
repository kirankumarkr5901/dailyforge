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
export type GoalStatus = 'ACTIVE' | 'COMPLETED' | 'FAILED' | 'ARCHIVED';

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
  /** A weight goal's weight when it was set. */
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
}
