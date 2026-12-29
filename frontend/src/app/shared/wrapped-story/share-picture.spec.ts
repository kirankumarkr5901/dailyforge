import { describe, expect, it } from 'vitest';

import { wrapText } from './share-picture';

describe('wrapText', () => {
  const measure = (s: string) => s.length;

  it('breaks at words', () => {
    expect(wrapText('Your 2026 so far', 9, 2, measure)).toEqual(['Your 2026', 'so far']);
  });

  it('cuts what does not fit', () => {
    expect(wrapText('Romanian deadlift, 120 kg', 12, 1, measure)).toEqual(['Romanian…']);
    expect(wrapText('Pneumonoultra', 6, 1, measure)).toEqual(['Pneumonoultra']);
  });
});
