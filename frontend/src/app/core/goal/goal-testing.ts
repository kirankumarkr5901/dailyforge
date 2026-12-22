import { Goal } from './goal.types';

/** A plain running goal for specs; override what matters. */
export function goal(overrides: Partial<Goal>): Goal {
  return {
    id: 'g',
    title: 'Run 30 km',
    description: null,
    kind: 'RUN_DISTANCE',
    periodType: 'MONTH',
    startDate: '2026-12-01',
    endDate: '2026-12-31',
    rewardPoints: 100,
    status: 'ACTIVE',
    habitId: null,
    exerciseId: null,
    targetValue: 30,
    currentValue: 12,
    progressFraction: 0.4,
    startValue: null,
    lowering: false,
    reached: false,
    unit: null,
    nutritionMetric: null,
    expectedValue: 15,
    daysLeft: 10,
    missPenalty: 0,
    why: null,
    yearGoal: false,
    started: true,
    endedOn: null,
    endingSeen: false,
    missReason: null,
    nextTarget: null,
    checkpoints: [],
    ...overrides,
  };
}
