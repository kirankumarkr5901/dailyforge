import { FitnessMilestone, FitnessTier, FitnessTrend, FitnessUnit } from '../../../core/play/play.types';

/** Tier labels; the bands are 90+ Elite, 75 Advanced, 60 Strong, 40 Fit, 20 Building, below that Starting. */
export const TIER_LABELS: Record<FitnessTier, string> = {
  STARTING: 'Starting',
  BUILDING: 'Building',
  FIT: 'Fit',
  STRONG: 'Strong',
  ADVANCED: 'Advanced',
  ELITE: 'Elite',
};

function clock(seconds: number): string {
  const s = Math.round(seconds);
  return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, '0')}`;
}

function kg(value: number): string {
  return Number.isInteger(value) ? String(value) : value.toFixed(1);
}

export function tierLabel(tier: FitnessTier): string {
  return TIER_LABELS[tier];
}

/** A test result as it reads in a row: "85 kg × 5", "12 reps", "75 s", "33:00". */
export function resultText(unit: FitnessUnit, value: number): string {
  switch (unit) {
    case 'kg':
      return `${kg(value)} kg × 5`;
    case 'reps':
      return `${Math.round(value)} ${Math.round(value) === 1 ? 'rep' : 'reps'}`;
    case 's':
      return `${Math.round(value)} s`;
    case 'time':
      return clock(value);
  }
}

/** The line under the big number. Never says "older": the gap is something to unlock. */
export function verdict(fitnessAge: number, actualAge: number): string {
  const diff = actualAge - fitnessAge;
  if (diff === 0) return 'Same as your age';
  const years = (n: number) => `${n} ${n === 1 ? 'year' : 'years'}`;
  return diff > 0 ? `${years(diff)} younger than you` : `${years(-diff)} to unlock`;
}

/** "5 km in 31:39 → Building · fitness age 23". */
export function milestoneText(m: FitnessMilestone): string {
  const target = m.unit === 'time' ? `${m.test} in ${clock(m.targetResult)}` : `${m.test} ${resultText(m.unit, m.targetResult)}`;
  return `${target} → ${TIER_LABELS[m.targetTier]} · fitness age ${m.projectedFitnessAge}`;
}

/** "↓ 3 years since 12 Nov". */
export function trendText(t: FitnessTrend, locale = 'en-GB'): string {
  const [y, mo, d] = t.sinceDate.split('-').map(Number);
  const since = new Date(Date.UTC(y, mo - 1, d)).toLocaleDateString(locale, { day: 'numeric', month: 'short', timeZone: 'UTC' });
  if (t.delta === 0) return `No change since ${since}`;
  const n = Math.abs(t.delta);
  return `${t.delta < 0 ? '↓' : '↑'} ${n} ${n === 1 ? 'year' : 'years'} since ${since}`;
}
