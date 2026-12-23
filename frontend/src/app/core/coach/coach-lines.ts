import { CoachVoice } from '../api/api.types';

/**
 * Coach voices (fun idea F10): the wording of the few toasts that change with the voice.
 * Kept free of Angular so it can be tested on its own; the backend words the pushes.
 */
export type CoachMoment = 'points' | 'sessionDone' | 'pr';

const LINES: Record<CoachVoice, Record<CoachMoment, (n: number) => string>> = {
  STANDARD: {
    points: (n) => `+${n} pts`,
    sessionDone: () => 'Session complete!',
    pr: () => 'personal record!',
  },
  SERGEANT: {
    points: (n) => `+${n} pts. Again!`,
    sessionDone: () => 'Session done. Hydrate and report back tomorrow, recruit!',
    pr: () => 'new record! Outstanding, soldier!',
  },
  ZEN: {
    points: (n) => `+${n} pts. Breathe it in.`,
    sessionDone: () => 'The session is complete, as is this moment.',
    pr: () => 'a new best. Notice it, then let it go.',
  },
  SARCASTIC: {
    points: (n) => `+${n} pts. Look at you.`,
    sessionDone: () => "Session done. Who are you and what did you do with the old you?",
    pr: () => 'a PR? Did someone swap your plates?',
  },
};

export function coachLine(voice: CoachVoice | null | undefined, moment: CoachMoment, n = 0): string {
  return (LINES[voice ?? 'STANDARD'] ?? LINES.STANDARD)[moment](n);
}
