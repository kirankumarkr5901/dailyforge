import { describe, expect, it } from 'vitest';

import { GauntletStatus } from '../../../core/adventure/gauntlet.api';
import { add, hold, msLeft, readRun, saveRun, startRun, togglePause } from './gauntlet-run';
import { clock, foldedHint, homeLine, parseScore, resultLine, scoreText, tally, trialLine } from './gauntlet.text';

const trial = { name: 'Read 5 pages', from: '2026-12-23', day: 3, days: 7, ticks: 2, needed: 6, over: false };
const status: GauntletStatus = { card: null, trial: null, faced: 9, dodged: 3, bests: [], own: [], points: 50, bestPoints: 50 };

describe('gauntlet wording', () => {
  it('writes clocks and scores', () => {
    expect(clock(754)).toBe('12:34');
    expect(clock(-1)).toBe('0:00');
    expect(scoreText(1, 'ROUNDS')).toBe('1 round');
    expect(scoreText(75, 'SECONDS')).toBe('1:15 min');
    expect(resultLine(12, 11, 'ROUNDS')).toBe('Best: 11 rounds. Today: 12 rounds.');
    expect(resultLine(12, null, 'ROUNDS')).toBe("Today: 12 rounds. That's the one to beat.");
  });

  it('folds to the most useful line', () => {
    expect(foldedHint(status)).toBe('Faced 9, dodged 3');
    expect(foldedHint({ ...status, trial })).toBe('Habit day 3 of 7');
    expect(foldedHint({ ...status, trial: { ...trial, over: true } })).toBe('Keep it or drop it?');
    expect(tally(0, 0)).toBe('Opens on surprise days');
    expect(trialLine({ ...trial, over: true, ticks: 4 })).toContain('6 were needed');
  });

  it("keeps the secret on Home until it's opened", () => {
    expect(homeLine(null)).toBeNull();
    expect(homeLine({ open: true, title: null, trialOver: null })).toBe('Open today. Break the seal.');
    expect(homeLine({ open: false, title: null, trialOver: 'Read 5 pages' })).toBe('Keep "Read 5 pages"?');
  });

  it('accepts only a sensible score', () => {
    expect(parseScore(' 12 ')).toBe(12);
    for (const bad of ['', '0', '-3', '1.5', '5001', 'abc']) expect(parseScore(bad)).toBeNull();
  });
});

describe('gauntlet run', () => {
  it('counts from the clock, and a pause stops it', () => {
    let run = startRun('a', 20, 0);
    expect(msLeft(run, 60_000)).toBe(19 * 60_000);
    run = togglePause(run, 60_000);
    expect(msLeft(run, 999_000)).toBe(19 * 60_000);
    run = togglePause(run, 1_000_000);
    expect(msLeft(run, 1_060_000)).toBe(18 * 60_000);
    expect(msLeft(run, 99_999_999)).toBe(0);
  });

  it('counts taps, never below zero, and keeps only the longest hold', () => {
    const run = startRun('a', 15, 0);
    expect(add(add(run, 5), -10).count).toBe(0);
    expect(hold(hold(run, 14.9), 8).count).toBe(14);
  });

  it("survives a reload, but only for the same card", () => {
    const run = add(startRun('2026-12-23:TOM_HOLLAND', 20, 0), 3);
    saveRun(localStorage, run);
    expect(readRun(localStorage, '2026-12-23:TOM_HOLLAND')).toEqual(run);
    expect(readRun(localStorage, 'other')).toBeNull();
    saveRun(localStorage, null);
    expect(readRun(localStorage, run.id)).toBeNull();
  });
});
