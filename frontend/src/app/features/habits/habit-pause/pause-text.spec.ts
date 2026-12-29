import { describe, expect, it } from 'vitest';

import { HabitPause } from '../../../core/habits/habits.types';
import { pauseText, plusDays } from './pause-text';

const pause = (over: Partial<HabitPause>): HabitPause =>
  ({ id: 'p', habitId: null, habitName: null, from: '2027-01-02', to: '2027-01-05', started: false, ...over }) as HabitPause;

describe('pause text', () => {
  it('says who is paused and for how long', () => {
    expect(pauseText(pause({ started: true }))).toMatch(/^All habits paused until .*5 Jan/);
    expect(pauseText(pause({ habitName: 'Run' }))).toMatch(/^Run pauses .*2 Jan.* to .*5 Jan/);
    expect(pauseText(pause({ to: '2027-01-02' as HabitPause['to'] }))).toMatch(/^All habits pause on .*2 Jan/);
  });

  it('adds days across a year end', () => {
    expect(plusDays('2026-12-29' as HabitPause['from'], 6)).toBe('2027-01-04');
  });
});
