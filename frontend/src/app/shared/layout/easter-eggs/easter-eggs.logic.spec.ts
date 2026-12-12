import { describe, expect, it } from 'vitest';

import { isEarlyBird, konamiStep, KONAMI, logoTap, milestoneToShow, secretQuote } from './easter-eggs.logic';

describe('easter eggs', () => {
  it('shows a milestone on the day and shortly after, once', () => {
    expect(milestoneToShow(99, [])).toBeNull();
    expect(milestoneToShow(100, [])).toBe(100);
    expect(milestoneToShow(102, [])).toBe(100);
    expect(milestoneToShow(103, [])).toBeNull();
    expect(milestoneToShow(100, [100])).toBeNull();
    expect(milestoneToShow(251, [100])).toBe(250);
  });

  it('knows the early-bird window', () => {
    expect(isEarlyBird(new Date(2026, 11, 12, 4, 29))).toBe(false);
    expect(isEarlyBird(new Date(2026, 11, 12, 4, 30))).toBe(true);
    expect(isEarlyBird(new Date(2026, 11, 12, 5, 59))).toBe(true);
    expect(isEarlyBird(new Date(2026, 11, 12, 6, 0))).toBe(false);
  });

  it('completes the Konami code and resets on a wrong key', () => {
    let p = 0;
    let done = false;
    for (const key of KONAMI) ({ progress: p, done } = konamiStep(p, key));
    expect(done).toBe(true);
    expect(konamiStep(3, 'x')).toEqual({ progress: 0, done: false });
    expect(konamiStep(2, 'ArrowUp')).toEqual({ progress: 1, done: false });
    expect(konamiStep(9, 'B')).toEqual({ progress: 0, done: false });
  });

  it('hatches after seven quick logo taps only', () => {
    let taps: number[] = [];
    let hatched = false;
    for (let i = 0; i < 7; i++) ({ taps, hatched } = logoTap(taps, 1000 + i * 200));
    expect(hatched).toBe(true);
    taps = [];
    for (let i = 0; i < 7; i++) ({ taps, hatched } = logoTap(taps, i * 1000));
    expect(hatched).toBe(false);
  });

  it('always picks a quote', () => {
    expect(secretQuote(0)).toBeTruthy();
    expect(secretQuote(0.9999)).toBeTruthy();
  });
});
