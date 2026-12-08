import { MealPhotoDish } from '../../../core/nutrition/protein.types';

/**
 * Nutrition pasted from another app (owner request: they ask Claude, then paste the
 * answer), read on the phone so it works without the app's AI. One dish a line, parts
 * split by "|", each part a label and a number, in any order:
 *
 *   2 chapati | portion 120 g | kcal 380 | protein 12 g | carbs 60 g | fat 10 g | fiber 6 g | sugar 1 g | note With ghee
 *
 * Lines without a "|" are skipped, so a sentence before or after doesn't matter, and so
 * are a markdown table's header and divider rows and a "Total" line.
 */
export const PASTE_EXAMPLE =
  '2 chapati | portion 120 g | kcal 380 | protein 12 g | carbs 60 g | fat 10 g | fiber 6 g | sugar 1 g | note With ghee';

const FIELDS: Record<string, keyof MealPhotoDish> = {
  portion: 'portionG',
  kcal: 'kcal',
  calories: 'kcal',
  protein: 'proteinG',
  carbs: 'carbsG',
  carbohydrates: 'carbsG',
  fat: 'fatG',
  fiber: 'fiberG',
  fibre: 'fiberG',
  sugar: 'sugarG',
};

export function readPastedMeal(text: string): MealPhotoDish[] {
  const dishes: MealPhotoDish[] = [];
  for (const raw of text.split(/\r?\n/)) {
    // Bullets, code fences and a markdown table's outer pipes are not part of the dish.
    const line = raw
      .replace(/`/g, '')
      .trim()
      .replace(/^[-*•]\s+/, '')
      .replace(/^\|/, '')
      .replace(/\|$/, '')
      .trim();
    if (!line.includes('|')) continue;
    const [first, ...parts] = line.split('|').map((p) => p.trim());
    const name = first.replace(/\*\*/g, '').trim();
    if (!name || /^total\b/i.test(name) || /^[-:\s]+$/.test(name)) continue;
    const dish: MealPhotoDish = {
      name: name.slice(0, 60),
      portionG: 0,
      proteinG: 0,
      kcal: 0,
      fatG: 0,
      carbsG: 0,
      fiberG: 0,
      sugarG: 0,
    };
    let numbers = 0;
    for (const part of parts) {
      const m = /^([a-z]+)\s*:?\s*(.*)$/i.exec(part);
      if (!m) continue;
      const label = m[1].toLowerCase();
      if (label === 'note') {
        dish.note = m[2].trim().slice(0, 300);
        continue;
      }
      const field = FIELDS[label];
      // "1,200 kcal" is twelve hundred; "1,5 g" is one and a half.
      const value = /(\d+(?:[.,]\d+)?)/.exec(m[2].replace(/(\d),(?=\d{3}(?!\d))/g, '$1'));
      if (!field || !value) continue;
      (dish[field] as number) = Number(value[1].replace(',', '.'));
      numbers++;
    }
    if (numbers > 0) dishes.push(dish);
  }
  return dishes;
}
