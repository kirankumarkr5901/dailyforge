import { effortLabel, isEasyEffort } from './run-effort';

describe('run effort', () => {
  it('names every level, Steady included (owner report: Steady showed as Hard)', () => {
    expect([1, 2, 3, 4, 5].map(effortLabel)).toEqual([
      'Very light',
      'Light',
      'Steady',
      'Hard',
      'All-out',
    ]);
    expect(effortLabel(null)).toBeNull();
  });

  it('counts only the two light levels as easy running', () => {
    expect([1, 2, 3, 4, 5].map(isEasyEffort)).toEqual([true, true, false, false, false]);
  });
});
