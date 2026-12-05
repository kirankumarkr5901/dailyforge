import { describe, expect, it } from 'vitest';

import { spokenName } from './spoken-name';

describe('spokenName', () => {
  it('reads the side out in words', () => {
    expect(spokenName('Pigeon · L')).toBe('Pigeon, left side');
    expect(spokenName('Spinal twist · R')).toBe('Spinal twist, right side');
  });

  it('turns other separators into speech', () => {
    expect(spokenName('Leg swings · front-back')).toBe('Leg swings, front-back');
    expect(spokenName('Band pull-aparts / arm circles')).toBe('Band pull-aparts or arm circles');
    expect(spokenName('Hips & Ankles')).toBe('Hips and Ankles');
  });
});
