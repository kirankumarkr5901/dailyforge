import { describe, expect, it } from 'vitest';
import { goal } from './goal-testing';
import { goalStory, nextCheckpoint, nextGoalTitle, yearToPlan } from './goal-story';
import { goalProgressText, goalWhyText } from './goal-format';

describe('goal story', () => {
  it('tells a finished lift: where it started, how long, what next', () => {
    const cards = goalStory(
      goal({ kind: 'EXERCISE_TARGET', title: 'Bench 85 kg', status: 'COMPLETED', startValue: 75, currentValue: 85, targetValue: 85,
        startDate: '2026-12-01', endDate: '2026-12-31', endedOn: '2026-12-22', nextTarget: 90 }),
    );
    expect(cards.map((c) => c.headline)).toEqual(['Bench 85 kg', '75 → 85 kg', '22 days', 'Go for 90 kg?']);
    expect(cards[2].detail).toContain('9 days before the deadline.');
  });

  it('asks a missed goal why, then offers a smaller one', () => {
    const cards = goalStory(goal({ status: 'FAILED', targetValue: 50, currentValue: 32, nextTarget: 35 }));
    expect(cards.map((c) => c.key)).toEqual(['result', 'reason', 'next']);
    expect(cards[0].detail).toBe('You reached 32 of 50 km in 31 days.');
    expect(cards[2].headline).toBe('Try 35 km instead?');
  });

  it('swaps only the target number in the title', () => {
    expect(nextGoalTitle(goal({ title: 'Run 50 km in 150 days', targetValue: 50 }), 35)).toBe('Run 35 km in 150 days');
    expect(nextGoalTitle(goal({ title: 'Read more', targetValue: 12 }), 14)).toBe('Read more');
  });

  it('plans a year in December and January only', () => {
    expect(yearToPlan('2026-12-22')).toBe(2027);
    expect(yearToPlan('2027-01-31')).toBe(2027);
    expect(yearToPlan('2027-02-01')).toBeNull();
  });

  it('names the next checkpoint, passing over reached and missed ones', () => {
    const c = (quarter: number, dueOn: string, target: number, reachedOn: string | null, missed: boolean) => ({ quarter, dueOn, target, reachedOn, missed });
    const year = goal({ checkpoints: [c(1, '2027-03-31', 150, '2027-03-20', false), c(2, '2027-06-30', 300, null, true), c(3, '2027-09-30', 450, null, false)] });
    expect(nextCheckpoint(year)).toMatch(/^450 km by 30 Sept?$/);
  });

  it('shows a lift from its start, and the why only when behind', () => {
    expect(goalProgressText(goal({ kind: 'EXERCISE_TARGET', startValue: 80, currentValue: 90, targetValue: 100 }))).toBe('Now 90 kg · from 80 to 100 kg');
    expect(goalWhyText(goal({ why: 'For the hills', currentValue: 5, expectedValue: 15 }))).toBe('For the hills');
    expect(goalWhyText(goal({ why: 'For the hills', currentValue: 20, expectedValue: 15 }))).toBeNull();
  });
});
