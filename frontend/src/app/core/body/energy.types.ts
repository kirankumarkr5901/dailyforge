/** The daily burn (owner request), from activity or learned from food and weight. Mirrors EnergyService.Energy. */
export interface Energy {
  tdeeKcal: number;
  method: 'LEARNED' | 'ACTIVITY';
  bmrKcal: number;
  bmrSource: 'SCALE' | 'LEAN_MASS' | 'WEIGHT';
  weightKg: number;
  activityTdeeKcal: number;
  stepsKcal: number;
  workoutKcal: number;
  runKcal: number;
  avgSteps: number;
  stepDays: number;
  workoutSessionsPerWeek: number;
  runKmPerWeek: number;
  learnedTdeeKcal: number | null;
  avgIntakeKcal: number | null;
  loggedDays: number;
  weightKgPerWeek: number | null;
  /** Why the learned burn isn't used yet, or null when it is. */
  learnedNote: string | null;
}

const BMR_SOURCE: Record<Energy['bmrSource'], string> = {
  SCALE: 'from your scale',
  LEAN_MASS: 'from your lean mass',
  WEIGHT: 'estimated from your weight',
};

/** One or two sentences saying where the burn comes from. */
export function energyExplained(e: Energy): string {
  const k = (n: number) => Math.round(n).toLocaleString();
  if (e.method === 'LEARNED') {
    const trend =
      e.weightKgPerWeek === null
        ? ''
        : ` (weight ${e.weightKgPerWeek > 0 ? '+' : e.weightKgPerWeek < 0 ? '−' : '±'}${Math.abs(e.weightKgPerWeek)} kg a week)`;
    return `You burn about ${k(e.tdeeKcal)} kcal a day, learned from ${e.loggedDays} days of logged food and your weight trend${trend}.`;
  }
  const parts = [`resting ${k(e.bmrKcal)} ${BMR_SOURCE[e.bmrSource]} × 1.2`];
  if (e.stepsKcal) parts.push(`steps +${k(e.stepsKcal)}`);
  if (e.workoutKcal) parts.push(`workouts +${k(e.workoutKcal)}`);
  if (e.runKcal) parts.push(`runs +${k(e.runKcal)}`);
  return `You burn about ${k(e.tdeeKcal)} kcal a day: ${parts.join(', ')} (last 4 weeks).`;
}
