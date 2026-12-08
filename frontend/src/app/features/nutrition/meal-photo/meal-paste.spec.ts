import { PASTE_EXAMPLE, readPastedMeal } from './meal-paste';

describe('readPastedMeal', () => {
  it('reads the format the Claude skill writes', () => {
    expect(readPastedMeal(PASTE_EXAMPLE)).toEqual([
      {
        name: '2 chapati',
        portionG: 120,
        kcal: 380,
        proteinG: 12,
        carbsG: 60,
        fatG: 10,
        fiberG: 6,
        sugarG: 1,
        note: 'With ghee',
      },
    ]);
  });

  it('skips sentences, a total, a table header and divider, and keeps decimals', () => {
    const text = [
      "Here's your meal:",
      '```',
      '| Dish | Portion | kcal |',
      '|---|---|---|',
      '- Dal tadka | portion: 200 g | calories: 1,200 | protein 13.5g | fibre 7,5 g',
      '**Rice** | portion 150 g | kcal 195 | carbs 42.25 g',
      'Total | kcal 1395',
      '```',
    ].join('\n');
    const dishes = readPastedMeal(text);
    expect(dishes.map((d) => d.name)).toEqual(['Dal tadka', 'Rice']);
    expect(dishes[0]).toMatchObject({ portionG: 200, kcal: 1200, proteinG: 13.5, fiberG: 7.5 });
    expect(dishes[1]).toMatchObject({ portionG: 150, kcal: 195, carbsG: 42.25, fatG: 0 });
  });

  it('finds nothing in plain text', () => {
    expect(readPastedMeal('2 idli and sambar')).toEqual([]);
  });
});
