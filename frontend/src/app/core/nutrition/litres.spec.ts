import { describe, expect, it } from 'vitest';

import { litres } from './litres';

describe('litres', () => {
  it('keeps up to two decimals and drops trailing zeros', () => {
    expect(litres(1750)).toBe('1.75');
    expect(litres(2500)).toBe('2.5');
    expect(litres(3000)).toBe('3');
    expect(litres(1255)).toBe('1.26');
    expect(litres(0)).toBe('0');
  });
});
