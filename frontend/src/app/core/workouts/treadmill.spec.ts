import { describe, expect, it } from 'vitest';

import { cardioText, isTreadmill, splitSeconds } from './measure';

describe('treadmill details', () => {
  it('knows a treadmill or incline exercise by name, only when timed', () => {
    expect(isTreadmill('Treadmill run', 'TIME')).toBe(true);
    expect(isTreadmill('Incline walk', 'TIME')).toBe(true);
    expect(isTreadmill('Incline dumbbell press', 'REPS')).toBe(false);
    expect(isTreadmill('Plank', 'TIME')).toBe(false);
  });

  it('splits seconds into minutes and seconds', () => {
    expect(splitSeconds(1500)).toEqual({ min: 25, sec: 0 });
    expect(splitSeconds(95)).toEqual({ min: 1, sec: 35 });
  });

  it('writes whichever details a set has', () => {
    expect(cardioText({ inclinePct: 12, speedKmh: 5.5, distanceKm: 2.3 })).toBe('12% · 5.5 km/h · 2.3 km');
    expect(cardioText({ speedKmh: 6 })).toBe('6 km/h');
    expect(cardioText({})).toBeNull();
  });
});
