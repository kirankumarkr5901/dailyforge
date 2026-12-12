import { emberHeat, emberMood } from './ember-mood';

describe('emberMood', () => {
  it('picks the mood by active days', () => {
    expect(emberMood(7).name).toBe('Blazing');
    expect(emberMood(6).name).toBe('Blazing');
    expect(emberMood(5).name).toBe('Glowing');
    expect(emberMood(4).name).toBe('Glowing');
    expect(emberMood(3).name).toBe('Smouldering');
    expect(emberMood(2).name).toBe('Smouldering');
    expect(emberMood(1).name).toBe('Cold');
    expect(emberMood(0).name).toBe('Cold');
  });

  it('turns active days into a 0..1 heat', () => {
    expect(emberHeat(0)).toBe(0);
    expect(emberHeat(7)).toBe(1);
    expect(emberHeat(9)).toBe(1);
    expect(emberHeat(-1)).toBe(0);
  });
});
