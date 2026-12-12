/** Mirrors the backend's FunService and LetterService (owner decisions 2026-12-12). */

import { LogicalDate } from '../time/logical-date';

export interface FunTotals {
  month: LogicalDate;
  volumeKg: number;
  volumeLine: string | null;
  distanceKm: number;
  distanceLine: string | null;
}

export interface LiftForecast {
  lift: string;
  currentKg: number;
  targetKg: number;
  fromGoal: boolean;
  reachBy: LogicalDate | null;
  note: string | null;
}

export interface Forecast {
  asOf: LogicalDate;
  lifts: LiftForecast[];
}

export interface OnThisDay {
  label: string;
  date: LogicalDate;
  then: string;
  now: string;
}

export interface Ember {
  activeDays: number;
  todayActive: boolean;
}

export interface WrappedCard {
  key: string;
  eyebrow: string;
  headline: string;
  detail: string;
}

export interface Wrapped {
  month: LogicalDate;
  title: string;
  cards: WrappedCard[];
}

export interface Letter {
  id: string;
  writtenOn: LogicalDate;
  openOn: LogicalDate;
  ready: boolean;
  opened: boolean;
  /** Null until it has been opened. */
  body: string | null;
}
