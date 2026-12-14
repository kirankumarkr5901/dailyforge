import { ExerciseMeasure } from './measure';
import { ExerciseType } from './exercise-type';
/** Mirrors the backend's WorkoutDtos (spec §6, §8.3). */

import { LogicalDate } from '../time/logical-date';
import { PointsEnvelope } from '../points/points.types';

export type ExerciseKind = 'STRENGTH' | 'CARDIO';
export type Equipment = 'DUMBBELL' | 'BARBELL' | 'BODYWEIGHT' | 'MACHINE' | 'CABLE' | 'NONE';
export type WeightMode = 'SINGLE' | 'COMBINED';

export interface Exercise {
  id: string;
  name: string;
  kind: ExerciseKind;
  equipment: Equipment;
  muscleGroups: string[];
  /** Helper (indirect) muscles: shown, never counted for sets. */
  secondaryMuscles?: string[];
  isElite: boolean;
  /** Reps (default), TIME (seconds) or DISTANCE (metres). */
  measure?: ExerciseMeasure;
  ownedByMe: boolean;
  archived: boolean;
  /** Sent back as If-Match when editing, so a stale device cannot overwrite a newer one. */
  version: number;
  /** Compound, isolation, isometric, explosive or cardio. */
  type?: ExerciseType;
}

export interface CreateExercisePayload {
  name: string;
  kind: ExerciseKind;
  equipment: Equipment;
  muscleGroups?: string[];
  secondaryMuscles?: string[];
  isElite?: boolean;
  measure?: ExerciseMeasure;
  /** Left out, the server guesses it from the name. */
  type?: ExerciseType;
}

/** Every field optional: a PATCH changes only what it names. */
export interface UpdateExercisePayload {
  name?: string;
  kind?: ExerciseKind;
  equipment?: Equipment;
  muscleGroups?: string[];
  secondaryMuscles?: string[];
  isElite?: boolean;
  measure?: ExerciseMeasure;
  /** Left out, the server guesses it from the name. */
  type?: ExerciseType;
}

export interface PlanExercise {
  id: string;
  exerciseId: string;
  exerciseName: string;
  muscleGroups: string[];
  /** Helper (indirect) muscles: shown, never counted for sets. */
  secondaryMuscles?: string[];
  isElite: boolean;
  /** Reps (default), TIME (seconds) or DISTANCE (metres). */
  measure?: ExerciseMeasure;
  dayIndex: number;
  sortOrder: number;
  targetSets: number | null;
  targetReps: number | null;
  /** Top of the rep range; null for a single number. */
  targetRepsMax: number | null;
  notes: string | null;
  /** Rest between sets for this exercise; null means the default rest. */
  restSeconds: number | null;
  /** Stand-ins by name, closest first (at most two). */
  swaps?: string[];
}

export interface WorkoutPlan {
  id: string;
  name: string;
  dayCount: number;
  dayLabels: string[];
  isActive: boolean;
  exercises: PlanExercise[];
}

export interface Pr {
  /** Both hands together for a per-hand set: records are compared on the total. */
  totalWeightKg: number;
  reps: number;
  achievedOn: LogicalDate;
  /** Logged per hand: shown as "2 × each hand" rather than the total. */
  perHand?: boolean;
}

export interface WorkoutSet {
  id: string;
  /** Echoed back on edit so a stale device cannot overwrite a newer one. */
  version: number;
  exerciseId: string;
  setNumber: number;
  enteredWeight: number;
  weightMode: WeightMode;
  addedWeight: number | null;
  reps: number;
  totalWeightKg: number;
  /** Treadmill details; null on other sets. */
  inclinePct?: number | null;
  speedKmh?: number | null;
  distanceKm?: number | null;
}

export interface ExerciseBoardEntry {
  /** Compound, isolation, isometric, explosive or cardio. */
  type?: ExerciseType;
  exerciseId: string;
  name: string;
  kind: ExerciseKind;
  equipment: Equipment;
  muscleGroups: string[];
  /** Helper (indirect) muscles: shown, never counted for sets. */
  secondaryMuscles?: string[];
  isElite: boolean;
  /** Reps (default), TIME (seconds) or DISTANCE (metres). */
  measure?: ExerciseMeasure;
  recentPr: Pr | null;
  lifetimePr: Pr | null;
  sets: WorkoutSet[];
  /** Only an exercise you own can be edited; the shared catalogue is not yours to rename. */
  ownedByMe: boolean;
  /** Echoed back as If-Match when editing. */
  version: number;
  /**
   * When you said you were finished with this exercise, or null.
   *
   * The third state the board needs: sets logged says the work started, this says it
   * finished. No set count can stand in for it.
   */
  completedAt: string | null;
  /** Skipped for this session (completedAt is set too: it counts as finished). */
  skipped: boolean;
  skipReason: SkipReason | null;
  /** The plan's target for today; null on a freeform session or when none was set. */
  targetSets: number | null;
  targetReps: number | null;
  /** Top of the rep range; null for a single number. */
  targetRepsMax: number | null;
  notes: string | null;
  /** Present only when last time every working set hit the top of the rep range. */
  progression: Progression | null;
  /** The plan row this card comes from, for editing its targets; null on a freeform session. */
  planExerciseId: string | null;
  /** Rest between sets for this exercise; null means the default rest. */
  restSeconds: number | null;
  /** No better set in 4 weeks than in the 4 weeks before; never in or right after a deload. */
  stalled?: boolean;
  /** Swapped in for today in place of this planned exercise; null when not a swap. */
  swappedFromId: string | null;
  swappedFromName: string | null;
  /** Its superset partner today, or null; supersetInPlan when the pair is kept in the plan. */
  supersetPartnerId: string | null;
  supersetInPlan: boolean;
  /** The plan's stand-ins, closest first; empty once swapped today or when none. */
  planSwaps?: string[];
}

/** "Last time: 4 x 8 at 60 kg, every set on target. Try 62.5 kg." Weights are totals, as the board shows them. */
export interface Progression {
  lastDate: LogicalDate;
  lastWeightKg: number;
  lastSets: number;
  lastReps: number;
  suggestedWeightKg: number;
  /** Logged per hand: shown as "(2 × each)"; the weights above are still totals. */
  perHand?: boolean;
  /** Set when the step is more time or distance (weight stays): seconds or metres. */
  suggestedAmount?: number | null;
}

export interface WorkoutSession {
  id: string;
  date: LogicalDate;
  planId: string | null;
  dayIndex: number | null;
  completed: boolean;
  exercises: ExerciseBoardEntry[];
  /** This week is a deload: the targets on the board are already halved. */
  deload: boolean;
  /** Once the session is complete: its summary; null before that. */
  summary: SessionSummary | null;
}

export interface SessionNumbers {
  date: LogicalDate;
  sets: number;
  exercises: number;
  /** Weight x reps over rep-counted strength sets. */
  volumeKg: number;
  /** First set to finish; null with no sets. */
  minutes: number | null;
}

/** A finished session, and the last time this plan day was trained. */
export interface SessionSummary {
  today: SessionNumbers;
  skipped: number;
  /** Exercises with a set heavier than anything before today. */
  prs: string[];
  previous: SessionNumbers | null;
}

export interface LogSetPayload {
  date: LogicalDate;
  exerciseId: string;
  planId?: string | null;
  dayIndex?: number | null;
  enteredWeight?: number;
  weightMode: WeightMode;
  addedWeight?: number;
  reps: number;
  /** The phone's own id for this set, so a resent offline set is saved once. */
  clientId?: string;
  inclinePct?: number | null;
  speedKmh?: number | null;
  distanceKm?: number | null;
}

export interface UpdateSetPayload {
  enteredWeight?: number;
  weightMode: WeightMode;
  addedWeight?: number;
  reps: number;
  inclinePct?: number | null;
  speedKmh?: number | null;
  distanceKm?: number | null;
}

export interface SetWriteResponse {
  set: WorkoutSet;
  points: PointsEnvelope;
}

export interface DeleteSetResponse {
  points: PointsEnvelope;
}

export interface ExerciseHistoryEntry {
  date: LogicalDate;
  set: WorkoutSet;
}

/** Sets per primary muscle for one Monday-to-Sunday week, with the usual target band. */
export interface MuscleVolume {
  group: string;
  sets: number;
  /** This muscle's weekly target; null for a muscle without one (e.g. forearms). */
  min: number | null;
  max: number | null;
  /** AI, USER (edited) or DEFAULT. */
  targetSource: 'AI' | 'USER' | 'DEFAULT' | null;
}

export interface WeeklyVolume {
  weekStart: LogicalDate;
  weekEnd: LogicalDate;
  muscles: MuscleVolume[];
  /** Main muscles at or above their minimum this week, out of {@link mainMuscles}. */
  reached: number;
  mainMuscles: number;
  pointsPerMuscle: number;
  allBonus: number;
}

/** Why an exercise was skipped for one session (optional). */
export type SkipReason = 'MACHINE_TAKEN' | 'PAIN' | 'NO_TIME' | 'NOT_TODAY';

export const SKIP_REASON_LABELS: Record<SkipReason, string> = {
  MACHINE_TAKEN: 'Machine taken',
  PAIN: 'Pain',
  NO_TIME: 'Short on time',
  NOT_TODAY: "Don't feel like it",
};
