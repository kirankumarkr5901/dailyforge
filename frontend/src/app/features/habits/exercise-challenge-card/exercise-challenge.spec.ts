import { describe, expect, it } from 'vitest';

import { finalTarget, formatAmount } from './exercise-challenge';

describe('exercise challenge', () => {
  it('formats holds and reps', () => {
    expect(formatAmount('SECONDS', 45)).toBe('45 s');
    expect(formatAmount('SECONDS', 65)).toBe('1:05');
    expect(formatAmount('REPS', 1)).toBe('1 rep');
    expect(formatAmount('REPS', 12)).toBe('12 reps');
  });

  it('works out the day-30 target', () => {
    expect(finalTarget('SECONDS', 60)).toBe(90);
    expect(finalTarget('REPS', 20)).toBe(30);
  });
});
