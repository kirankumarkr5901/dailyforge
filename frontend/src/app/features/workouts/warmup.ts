import { Equipment, ExerciseBoardEntry } from '../../core/workouts/workouts.types';

/** One warm-up step: a weight (total kg; per hand when perHand) and reps. */
export interface WarmupStep {
  /** "bar × 10", "30 kg × 5", "(2 × 10 kg) × 8". */
  label: string;
}

const BAR_KG = 20;

/** What today's working sets will use, in total kg: the hint's next weight, else last time's best. */
export function workingWeight(entry: ExerciseBoardEntry): { kg: number; perHand: boolean } | null {
  const p = entry.progression;
  if (p && !p.suggestedAmount && p.suggestedWeightKg > 0) return { kg: p.suggestedWeightKg, perHand: !!p.perHand };
  if (p && p.lastWeightKg > 0) return { kg: p.lastWeightKg, perHand: !!p.perHand };
  const pr = entry.recentPr ?? entry.lifetimePr;
  if (pr && pr.totalWeightKg > 0) return { kg: pr.totalWeightKg, perHand: !!pr.perHand };
  return null;
}

function round(kg: number, step: number): number {
  return Math.round(kg / step) * step;
}

function fmt(kg: number): string {
  return `${Math.round(kg * 100) / 100}`;
}

/**
 * A short ramp up to the working weight, as the plan doc asks ("2–3 lighter sets on the
 * first lift"). A barbell starts with the empty bar; steps that round to the bar or to the
 * working weight are dropped. Null when there's nothing to ramp to.
 */
export function warmupFor(entry: ExerciseBoardEntry): WarmupStep[] | null {
  if ((entry.measure ?? 'REPS') !== 'REPS') return null;
  const work = workingWeight(entry);
  if (!work) return null;
  const equipment: Equipment = entry.equipment;
  const steps: WarmupStep[] = [];
  if (equipment === 'BARBELL') {
    if (work.kg <= BAR_KG) return null;
    steps.push({ label: 'bar × 10' });
    const seen = new Set<number>([BAR_KG, round(work.kg, 2.5)]);
    for (const [share, reps] of [
      [0.5, 5],
      [0.7, 3],
    ] as const) {
      const kg = round(work.kg * share, 2.5);
      if (kg > BAR_KG && !seen.has(kg)) {
        seen.add(kg);
        steps.push({ label: `${fmt(kg)} kg × ${reps}` });
      }
    }
    return steps;
  }
  if (equipment === 'DUMBBELL' || equipment === 'MACHINE' || equipment === 'CABLE') {
    const perHand = work.perHand;
    const each = perHand ? work.kg / 2 : work.kg;
    const seen = new Set<number>([round(each, 2.5)]);
    for (const [share, reps] of [
      [0.5, 8],
      [0.75, 4],
    ] as const) {
      const kg = round(each * share, 2.5);
      if (kg > 0 && !seen.has(kg)) {
        seen.add(kg);
        steps.push({ label: perHand ? `(2 × ${fmt(kg)} kg) × ${reps}` : `${fmt(kg)} kg × ${reps}` });
      }
    }
    return steps.length > 0 ? steps : null;
  }
  return null;
}
