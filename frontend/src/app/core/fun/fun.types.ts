/** Mirrors the backend's FunService and LetterService (owner decisions 2026-12-12). */

import { LogicalDate } from '../time/logical-date';

export interface FunTotals {
  month: LogicalDate;
  volumeKg: number;
  volumeLine: string | null;
  distanceKm: number;
  distanceLine: string | null;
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

export interface ShareStat {
  label: string;
  value: string;
}

export interface Wrapped {
  month: LogicalDate;
  title: string;
  cards: WrappedCard[];
  /** The year's Wrapped only: what goes on the picture to share. Never journal content. */
  share?: ShareStat[];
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
