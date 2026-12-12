import { describe, expect, it } from 'vitest';
import { goalEndingText, goalPaceText, goalProgressText, goalToGo, isEndingShort } from './goal-format';
import { Goal } from './goal.types';

function goal(overrides: Partial<Goal>): Goal {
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
    ...overrides,
  };
}

describe('goal-format', () => {
  it('shows progress with the kind unit', () => {
    expect(goalProgressText(goal({}))).toBe('12 / 30 km');
    expect(goalProgressText(goal({ kind: 'STEP_DAYS', targetValue: 5, currentValue: 2 }))).toBe('2 / 5 days');
    expect(goalProgressText(goal({ kind: 'CUSTOM', targetValue: 3, currentValue: 1, unit: 'books' }))).toBe('1 / 3 books');
    expect(goalProgressText(goal({ kind: 'CUSTOM', targetValue: null }))).toBeNull();
  });

  it('says lose or gain for a weight goal', () => {
    const loss = goal({ kind: 'BODY_METRIC', targetValue: 70, currentValue: 76, startValue: 78, lowering: true });
    expect(goalProgressText(loss)).toBe('Now 76 kg · lose to 70 kg');
    expect(goalToGo(loss)).toBe('6 kg to lose');
  });

  it('compares with an even pace', () => {
    expect(goalPaceText(goal({}))).toBe('3 km behind pace');
    expect(goalPaceText(goal({ currentValue: 18 }))).toBe('3 km ahead of pace');
    expect(goalPaceText(goal({ currentValue: 15.2 }))).toBe('On pace');
    expect(goalPaceText(goal({ expectedValue: null }))).toBeNull();
    expect(goalPaceText(goal({ kind: 'WORKOUT_DAYS', targetValue: 4, currentValue: 1, expectedValue: 2 }))).toBe('1 day behind pace');
    const loss = goal({ kind: 'BODY_METRIC', targetValue: 70, currentValue: 75, startValue: 78, lowering: true, expectedValue: 76 });
    expect(goalPaceText(loss)).toBe('1 kg ahead of pace');
  });

  it('flags the last three days while still short', () => {
    expect(isEndingShort(goal({}))).toBe(false);
    expect(goalEndingText(goal({ daysLeft: 3 }))).toBe('3 days left · 18 km to go');
    expect(goalEndingText(goal({ daysLeft: 1 }))).toBe('Last day · 18 km to go');
    expect(isEndingShort(goal({ daysLeft: 2, progressFraction: 1 }))).toBe(false);
    expect(isEndingShort(goal({ daysLeft: 2, kind: 'HABIT_ADHERENCE', reached: true }))).toBe(false);
  });
});
