import { describe, expect, it } from 'vitest';

import { fmt2, round2 } from './decimals';

describe('two decimals', () => {
  it('rounds to two decimals and drops trailing zeros', () => {
    expect(fmt2(72.456)).toBe('72.46');
    expect(fmt2(72.4)).toBe('72.4');
    expect(fmt2(72)).toBe('72');
    expect(fmt2(-0.001)).toBe('0');
    expect(round2(5.254)).toBe(5.25);
    expect(round2(1.255)).toBe(1.26); // float noise: 1.255 * 100 is 125.4999…
  });
});
