/** Mirrors the backend's HabitDtos (spec §4.3, §5.4, §8). */

import { LogicalDate } from '../time/logical-date';
import { PointsEnvelope } from '../points/points.types';

export type HabitType = 'NORMAL' | 'STRICT';

export type HabitDayState = 'DONE' | 'MISSED' | 'PENDING' | 'PLANNED' | 'FLEX';

/** Days off. `habitId` and `habitName` are null when it covers every habit. */
export interface HabitPause {
  id: string;
  habitId: string | null;
  habitName: string | null;
  from: LogicalDate;
  to: LogicalDate;
  started: boolean;
}

export interface Habit {
  id: string;
  /** Echoed back on edit so a stale device cannot overwrite a newer one. */
  version: number;
  name: string;
  icon: string;
  points: number;
  type: HabitType;
  penaltyPoints: number;
  baseBonus: number;
  bonusMultiplier: number;
  /** Bitmask, bit0 = Monday .. bit6 = Sunday (spec §5.4). */
  scheduleDays: number;
  /** Set for an "N times a week" habit, on any days. */
  timesPerWeek: number | null;
  sortOrder: number;
  activeFrom: LogicalDate;
  archived: boolean;
}

export interface CreateHabitPayload {
  name: string;
  icon: string;
  points: number;
  type: HabitType;
  penaltyPoints?: number;
  /** Left unset to take the HABIT_CONSISTENCY default (spec §5.4). */
  baseBonus?: number;
  bonusMultiplier?: number;
  scheduleDays?: number;
  timesPerWeek?: number;
}

export interface UpdateHabitPayload {
  name?: string;
  icon?: string;
  points?: number;
  type?: HabitType;
  penaltyPoints?: number;
  scheduleDays?: number;
  timesPerWeek?: number;
}

export interface BoardEntry {
  id: string;
  name: string;
  icon: string;
  points: number;
  type: HabitType;
  state: HabitDayState;
  /** Only meaningful when state is PLANNED: has this future day already been pre-ticked? */
  plannedDone: boolean;
  currentStreak: number;
  bestStreak: number;
  editable: boolean;
  /** Set for a weekly habit: that week's target. Its streak counts weeks. */
  timesPerWeek: number | null;
  doneThisWeek: number;
}

export interface HabitBoard {
  date: LogicalDate;
  habits: BoardEntry[];
  /** Server-computed, never client-derived (spec §8.4). Null when nothing is close. */
  bonusHint: string | null;
}

export interface BonusPreview {
  /** The bonus a 7/14/21/28-day streak would earn at these settings (spec §8.2). */
  firstFourBonuses: number[];
}

export interface HabitLogResponse {
  points: PointsEnvelope;
}
