import { NutritionAmounts } from '../../core/nutrition/protein.types';
import { round2 } from '../../core/format/decimals';

/** The server's per-entry limits; a scaled serving stops at them rather than being refused. */
const LIMITS: NutritionAmounts = {
  grams: 200,
  kcal: 3000,
  fatG: 300,
  carbsG: 500,
  fiberG: 100,
  sugarG: 300,
};

/**
 * Amounts times `factor` (½, 1½, 2 servings): grams to two decimals, calories whole,
 * each inside the per-entry limits.
 */
export function scaleAmounts(a: NutritionAmounts, factor: number): NutritionAmounts {
  const n = (v: number, max: number) => Math.max(0, Math.min(max, round2(v * factor)));
  return {
    grams: n(a.grams, LIMITS.grams),
    kcal: Math.round(n(a.kcal, LIMITS.kcal)),
    fatG: n(a.fatG, LIMITS.fatG),
    carbsG: n(a.carbsG, LIMITS.carbsG),
    fiberG: n(a.fiberG, LIMITS.fiberG),
    sugarG: n(a.sugarG, LIMITS.sugarG),
  };
}

/** How a portion reads in the day's log: "2 eggs" for one, "2 eggs ×1½" otherwise. */
export function portionName(name: string, portion: number): string {
  if (portion === 1) return name;
  const label = portion === 0.5 ? '½' : portion === 1.5 ? '1½' : String(portion);
  return `${name} ×${label}`.slice(0, 60);
}
