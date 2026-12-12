/**
 * What a set of an exercise counts (owner request: a plank is timed, a carry is a
 * distance). A set's `reps` holds the count in this unit; weight goes with any of them.
 * Mirrors ExerciseMeasure.java.
 */
export type ExerciseMeasure = 'REPS' | 'TIME' | 'DISTANCE';

export const MEASURE_OPTIONS = [
  { value: 'REPS', label: 'Reps' },
  { value: 'TIME', label: 'Time (min:sec)' },
  { value: 'DISTANCE', label: 'Distance (metres)' },
] as const;

export function measureOf(m: ExerciseMeasure | null | undefined): ExerciseMeasure {
  return m ?? 'REPS';
}

/** A time in seconds as people read it: "45 s", "1:30". */
export function seconds(n: number): string {
  if (n < 60) return `${n} s`;
  return `${Math.floor(n / 60)}:${String(n % 60).padStart(2, '0')}`;
}

/** One set's count in its unit: "8", "45 s", "40 m". */
export function amount(n: number, m: ExerciseMeasure | null | undefined): string {
  switch (measureOf(m)) {
    case 'TIME':
      return seconds(n);
    case 'DISTANCE':
      return `${n} m`;
    default:
      return `${n}`;
  }
}

/**
 * A set as the card shows it: weight and count. Reps read "60 kg × 8"; a hold or a carry
 * reads "+10 kg · 45 s" / "(2 × 24 kg) · 40 m", or just "45 s" with no weight.
 */
export function setText(
  weight: string | null,
  n: number,
  m: ExerciseMeasure | null | undefined,
): string {
  if (measureOf(m) === 'REPS') return `${weight ?? 'BW'} × ${n}`;
  return weight ? `${weight} · ${amount(n, m)}` : amount(n, m);
}

/** A target range in its unit: "8–12 reps", "30–45 s", "30–40 m". */
export function rangeText(
  lo: number,
  hi: number | null,
  m: ExerciseMeasure | null | undefined,
): string {
  const range = hi && hi > lo ? `${lo}–${hi}` : `${lo}`;
  switch (measureOf(m)) {
    case 'TIME':
      // A minute or more reads as a clock: a 15-minute walk is "15:00", not "900 s".
      if (lo >= 60) return hi && hi > lo ? `${seconds(lo)}–${seconds(hi)}` : seconds(lo);
      return `${range} s`;
    case 'DISTANCE':
      return `${range} m`;
    default:
      return `${range} reps`;
  }
}

/** The field's label and limits when logging or setting targets. */
export function fieldOf(m: ExerciseMeasure | null | undefined): {
  label: string;
  suffix: string;
  max: number;
  step: number;
} {
  switch (measureOf(m)) {
    case 'TIME':
      return { label: 'Seconds', suffix: 's', max: 14400, step: 5 };
    case 'DISTANCE':
      return { label: 'Metres', suffix: 'm', max: 5000, step: 5 };
    default:
      return { label: 'Reps', suffix: '', max: 100, step: 1 };
  }
}

/**
 * A treadmill or incline exercise (owner request 2026-12-12): a timed exercise whose name
 * says so. Its sets also take incline %, speed and distance. Mirrors CardioDetails.java.
 */
export function isTreadmill(name: string | null | undefined, m: ExerciseMeasure | null | undefined): boolean {
  return measureOf(m) === 'TIME' && /treadmill|incline/i.test(name ?? '');
}

/** Splits seconds into whole minutes and the seconds left, for the min:sec fields. */
export function splitSeconds(total: number): { min: number; sec: number } {
  const t = Math.max(0, Math.round(total));
  return { min: Math.floor(t / 60), sec: t % 60 };
}

/** "12% · 5.5 km/h · 2.3 km": whichever treadmill details a set has, or null. */
export function cardioText(set: {
  inclinePct?: number | null;
  speedKmh?: number | null;
  distanceKm?: number | null;
}): string | null {
  const parts: string[] = [];
  if (set.inclinePct != null) parts.push(`${set.inclinePct}%`);
  if (set.speedKmh != null) parts.push(`${set.speedKmh} km/h`);
  if (set.distanceKm != null) parts.push(`${set.distanceKm} km`);
  return parts.length ? parts.join(' · ') : null;
}
