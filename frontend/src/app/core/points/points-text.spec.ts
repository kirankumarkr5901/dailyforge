import { describe, expect, it } from 'vitest';

import { signedPoints } from './points-text';

describe('signedPoints', () => {
  it('signs gains only', () => {
    expect(signedPoints(12)).toBe('+12 pts');
    expect(signedPoints(-5)).toBe('-5 pts');
    expect(signedPoints(0)).toBe('0 pts');
  });
});
