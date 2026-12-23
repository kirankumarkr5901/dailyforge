/** Mirrors the backend's RewardDtos (spec §5.4, §8.9). */

import { PointsEnvelope } from '../points/points.types';
import { LogicalDate } from '../time/logical-date';

export type RewardTier = 'MICRO' | 'WEEKLY' | 'MONTHLY';

export interface Reward {
  id: string;
  /** Echoed back on edit so a stale device cannot overwrite a newer one. */
  version: number;
  name: string;
  cost: number;
  icon: string;
  tier: RewardTier;
  isRepeatable: boolean;
  /** The allowance per period, or null for no limit. The tier says how often it refreshes. */
  stock: number | null;
  /** How much of that allowance is left right now; null when there is no limit. */
  remaining: number | null;
  /** The day the allowance comes back; null when there is no limit. */
  refreshesOn: LogicalDate | null;
  /** Points set aside toward this reward (points idea 4). */
  saved: number;
  /** A real achievement needed as well as the points (points idea 13); null for none. */
  conditionMetric: RewardConditionMetric | null;
  conditionTarget: number | null;
  conditionRef: string | null;
  /** The condition's figure now; null without a condition. */
  conditionCurrent: number | null;
  /** True when there is no condition, or it is met. */
  conditionMet: boolean;
}

export type RewardConditionMetric = 'RUN_KM' | 'WORKOUTS' | 'BENCHMARK' | 'HABIT_STREAK' | 'BODY_WEIGHT' | 'LIFT_1RM';

export interface CreateRewardPayload {
  name: string;
  cost: number;
  icon: string;
  tier: RewardTier;
  isRepeatable: boolean;
  stock?: number;
  conditionMetric?: RewardConditionMetric | null;
  conditionTarget?: number | null;
  conditionRef?: string | null;
}

export interface MysteryResponse {
  redemptionId: string;
  rewardId: string;
  rewardName: string;
  points: PointsEnvelope;
}

export interface SavingsResponse {
  points: PointsEnvelope;
}

export interface RedeemResponse {
  redemptionId: string;
  points: PointsEnvelope;
}

export interface Redemption {
  id: string;
  rewardId: string;
  pointsSpent: number;
  redeemedAt: string;
  refunded: boolean;
  mystery: boolean;
  fromSavings: number;
}

export interface RefundResponse {
  points: PointsEnvelope;
}

/** Something you feel like buying, on hold until its wait is over (want list, 2026-12-23). */
export interface Want {
  id: string;
  name: string;
  /** Whole rupees. */
  price: number;
  addedOn: LogicalDate;
  askOn: LogicalDate;
  daysLeft: number;
  /** Its wait is over and it has no answer yet. */
  ready: boolean;
  status: 'WAITING' | 'DROPPED' | 'BOUGHT' | 'EARNING';
  decidedOn: LogicalDate | null;
  /** What it would cost as a reward, at the rate in Settings. */
  points: number;
  /** Points taken for buying it before its wait was over. */
  charged: number;
}

export type WantChoice = 'DROP' | 'BOUGHT' | 'WAIT' | 'EARN';

export interface WantList {
  waiting: Want[];
  decided: Want[];
  /** Rupees of everything let go. */
  notSpent: number;
}
