import { describe, expect, it } from 'vitest';

import { plusMonths } from './logical-date';

describe('plusMonths', () => {
  it('adds months and years', () => {
    expect(plusMonths('2026-12-12', 1)).toBe('2027-01-12');
    expect(plusMonths('2026-12-12', 60)).toBe('2031-12-12');
  });

  it('clamps to the end of a shorter month', () => {
    expect(plusMonths('2027-01-31', 1)).toBe('2027-02-28');
    expect(plusMonths('2028-01-31', 1)).toBe('2028-02-29');
  });
});
