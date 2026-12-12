import { describe, expect, it } from 'vitest';

import { monthlyFrames } from './monthly-frames';

describe('monthlyFrames', () => {
  it('keeps the last photo of each month, oldest month first', () => {
    const frames = monthlyFrames([
      { takenOn: '2026-11-20', url: 'c' },
      { takenOn: '2026-10-02', url: 'a' },
      { takenOn: '2026-10-28', url: 'b' },
      { takenOn: '2026-11-03', url: 'x' },
    ]);
    expect(frames.map((f) => f.url)).toEqual(['b', 'c']);
  });
});
