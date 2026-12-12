/** Mirrors the backend's spend module (owner decisions 2026-12-12). */

import { PointsEnvelope } from '../points/points.types';
import { LogicalDate } from '../time/logical-date';

export type FreezeKind = 'HABIT' | 'FORGE';

/** A streak that can be frozen right now, and for which day. */
export interface FreezeOffer {
  kind: FreezeKind;
  targetId: string | null;
  name: string;
  date: LogicalDate;
  streak: number;
}

export interface FreezeStatus {
  price: number;
  perMonth: number;
  usedThisMonth: number;
  enabled: boolean;
  offers: FreezeOffer[];
}

export type StakeMetric = 'WORKOUTS' | 'RUNS' | 'RUN_KM';
export type StakeState = 'ACTIVE' | 'WON' | 'LOST';

export interface Stake {
  id: string;
  weekStart: LogicalDate;
  metric: StakeMetric;
  target: number;
  amount: number;
  state: StakeState;
  settledOn: LogicalDate | null;
  progress: number;
  payout: number;
}

export interface StakeStatus {
  canPlace: boolean;
  cannotPlaceReason: string | null;
  minAmount: number;
  multiplier: number;
  current: Stake | null;
  recent: Stake[];
}

export interface GymDay {
  date: LogicalDate;
  gymDay: boolean;
  trained: boolean;
  skipped: boolean;
  skipCost: number;
}

export interface GymStatus {
  /** Weekday bitmask (bit 0 = Monday), or null when gym days are off. */
  days: number | null;
  since: LogicalDate | null;
  missedCost: number;
  skipCost: number;
  freeSkipsPerWeek: number;
  freeSkipsLeft: number;
  week: GymDay[];
}

export interface PointCost {
  ruleCode: string;
  field: string;
  label: string;
  unit: string;
  min: number;
  max: number;
  value: number;
  defaultValue: number;
}

export interface EnvelopeResponse {
  points: PointsEnvelope;
}
