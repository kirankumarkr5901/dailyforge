import { describe, expect, it } from 'vitest';

import { milestoneText, resultText, trendText, verdict } from './fitness-age.text';

describe('fitness age text', () => {
  it('frames the gap to your age without saying older', () => {
    expect(verdict(22, 25)).toBe('3 years younger than you');
    expect(verdict(24, 25)).toBe('1 year younger than you');
    expect(verdict(25, 25)).toBe('Same as your age');
    expect(verdict(28, 25)).toBe('3 years to unlock');
    expect(verdict(26, 25)).toBe('1 year to unlock');
  });

  it('formats each kind of result', () => {
    expect(resultText('kg', 85)).toBe('85 kg × 5');
    expect(resultText('kg', 82.5)).toBe('82.5 kg × 5');
    expect(resultText('reps', 1)).toBe('1 rep');
    expect(resultText('reps', 12)).toBe('12 reps');
    expect(resultText('s', 75)).toBe('75 s');
    expect(resultText('time', 1980)).toBe('33:00');
    expect(resultText('time', 1899)).toBe('31:39');
  });

  it('writes the next unlock', () => {
    expect(milestoneText({ key: 'run5k', test: '5 km', unit: 'time', targetResult: 1899, targetTier: 'BUILDING', projectedFitnessAge: 23 }))
      .toBe('5 km in 31:39 → Building · fitness age 23');
    expect(milestoneText({ key: 'bench', test: 'Bench press', unit: 'kg', targetResult: 82.5, targetTier: 'STRONG', projectedFitnessAge: 24 }))
      .toBe('Bench press 82.5 kg × 5 → Strong · fitness age 24');
  });

  it('writes the trend', () => {
    expect(trendText({ delta: -3, sinceDate: '2026-11-12' })).toBe('↓ 3 years since 12 Nov');
    expect(trendText({ delta: 1, sinceDate: '2026-11-12' })).toBe('↑ 1 year since 12 Nov');
    expect(trendText({ delta: 0, sinceDate: '2026-11-12' })).toBe('No change since 12 Nov');
  });
});
