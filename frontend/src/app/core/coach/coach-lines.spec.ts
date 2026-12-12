import { describe, expect, it } from 'vitest';

import { coachLine } from './coach-lines';

describe('coachLine', () => {
  it('keeps the standard wording by default', () => {
    expect(coachLine(null, 'points', 12)).toBe('+12 pts');
    expect(coachLine('STANDARD', 'sessionDone')).toBe('Session complete!');
  });

  it('words each moment in the chosen voice', () => {
    expect(coachLine('SERGEANT', 'points', 5)).toContain('+5 pts');
    expect(coachLine('ZEN', 'missedDay')).toContain('gently');
    expect(coachLine('SARCASTIC', 'pr')).toContain('PR');
  });
});
