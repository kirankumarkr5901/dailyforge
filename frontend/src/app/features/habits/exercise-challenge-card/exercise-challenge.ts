import { ChallengeUnit } from '../../../core/challenges/challenges.api';

/** "1:05" for holds, "12 reps" for reps. Kept free of Angular so it can be tested. */
export function formatAmount(unit: ChallengeUnit | null, value: number): string {
  if (unit === 'REPS') return `${value} ${value === 1 ? 'rep' : 'reps'}`;
  if (value < 60) return `${value} s`;
  const m = Math.floor(value / 60);
  const s = value % 60;
  return `${m}:${String(s).padStart(2, '0')}`;
}

/** The day-30 target, 150% of the test, rounded like the server's plan. */
export function finalTarget(unit: ChallengeUnit | null, test: number): number {
  const raw = test * 1.5;
  return unit === 'SECONDS' ? Math.max(5, Math.round(raw / 5) * 5) : Math.max(1, Math.round(raw));
}
