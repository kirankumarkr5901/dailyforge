import { portionName, scaleAmounts } from './scale-amounts';

describe('scaleAmounts', () => {
  const dal = { grams: 9, kcal: 181, fatG: 5.25, carbsG: 22, fiberG: 5, sugarG: 2 };

  it('scales every amount, calories whole and grams to two decimals', () => {
    expect(scaleAmounts(dal, 1.5)).toEqual({
      grams: 13.5,
      kcal: 272,
      fatG: 7.88,
      carbsG: 33,
      fiberG: 7.5,
      sugarG: 3,
    });
    expect(scaleAmounts(dal, 0.5).kcal).toBe(91);
  });

  it('stops at the per-entry limits instead of being refused', () => {
    expect(scaleAmounts({ ...dal, grams: 120, kcal: 2000 }, 2)).toMatchObject({
      grams: 200,
      kcal: 3000,
    });
  });
});

describe('portionName', () => {
  it('names only a portion other than one serving', () => {
    expect(portionName('2 eggs', 1)).toBe('2 eggs');
    expect(portionName('2 eggs', 0.5)).toBe('2 eggs ×½');
    expect(portionName('Dal bowl', 1.5)).toBe('Dal bowl ×1½');
    expect(portionName('Dal bowl', 2)).toBe('Dal bowl ×2');
  });
});
