/**
 * Easter eggs (fun idea F11): the decisions behind each surprise, kept free of Angular so
 * they can be tested on their own.
 */

export const TRAINING_MILESTONES = [100, 250, 500] as const;

/** A milestone message still shows for a couple of days after the day it was reached. */
const MILESTONE_GRACE_DAYS = 2;

/** The training-day milestone to show now, if any, given the ones already shown. */
export function milestoneToShow(trainingDays: number, seen: readonly number[]): number | null {
  for (const m of [...TRAINING_MILESTONES].reverse()) {
    if (trainingDays >= m && trainingDays <= m + MILESTONE_GRACE_DAYS && !seen.includes(m)) {
      return m;
    }
  }
  return null;
}

export function milestoneMessage(m: number): string {
  switch (m) {
    case 100:
      return '100 training days. Most people never reach this. You did.';
    case 250:
      return '250 training days. This is not a phase any more. This is who you are.';
    default:
      return `${m} training days. The forge has never burned this hot.`;
  }
}

/** 4:30 to 5:59 in the morning, local time. */
export function isEarlyBird(now: Date): boolean {
  const minutes = now.getHours() * 60 + now.getMinutes();
  return minutes >= 4 * 60 + 30 && minutes < 6 * 60;
}

export const KONAMI = [
  'ArrowUp', 'ArrowUp', 'ArrowDown', 'ArrowDown',
  'ArrowLeft', 'ArrowRight', 'ArrowLeft', 'ArrowRight', 'b', 'a',
] as const;

/** Feeds one key into the sequence; returns the new progress and whether it completed. */
export function konamiStep(progress: number, key: string): { progress: number; done: boolean } {
  const k = key.length === 1 ? key.toLowerCase() : key;
  if (k === KONAMI[progress]) {
    const next = progress + 1;
    return next === KONAMI.length ? { progress: 0, done: true } : { progress: next, done: false };
  }
  return { progress: k === KONAMI[0] ? 1 : 0, done: false };
}

export const LOGO_TAPS = 7;
const TAP_WINDOW_MS = 3000;

/** Records a logo tap; returns the taps still in the window and whether the egg hatched. */
export function logoTap(taps: readonly number[], now: number): { taps: number[]; hatched: boolean } {
  const recent = [...taps.filter((t) => now - t < TAP_WINDOW_MS), now];
  return recent.length >= LOGO_TAPS ? { taps: [], hatched: true } : { taps: recent, hatched: false };
}

export const SECRET_QUOTES = [
  'Iron never lies. — Henry Rollins',
  'The last three or four reps is what makes the muscle grow. — Arnold Schwarzenegger',
  "You found the secret. The real secret is showing up tomorrow.",
  'Strength does not come from winning. Your struggles develop your strengths.',
  'Hard work beats talent when talent does not work hard.',
  'A year from now you will wish you had started today.',
] as const;

export function secretQuote(random: number): string {
  return SECRET_QUOTES[Math.floor(random * SECRET_QUOTES.length) % SECRET_QUOTES.length];
}
