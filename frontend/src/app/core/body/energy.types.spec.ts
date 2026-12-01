import { Energy, energyExplained } from './energy.types';

const base: Energy = {
  tdeeKcal: 2298,
  method: 'ACTIVITY',
  bmrKcal: 1600,
  bmrSource: 'SCALE',
  weightKg: 75,
  activityTdeeKcal: 2298,
  stepsKcal: 169,
  workoutKcal: 161,
  runKcal: 48,
  avgSteps: 6500,
  stepDays: 28,
  workoutSessionsPerWeek: 5,
  runKmPerWeek: 5,
  learnedTdeeKcal: null,
  avgIntakeKcal: null,
  loggedDays: 0,
  weightKgPerWeek: null,
  learnedNote: 'Log your meals on 14 more days to learn your real burn.',
};

describe('energyExplained', () => {
  it('lists what the activity burn is made of', () => {
    const text = energyExplained(base);
    expect(text).toContain('2,298');
    expect(text).toContain('steps +169');
    expect(text).toContain('workouts +161');
    expect(text).toContain('runs +48');
  });

  it('says when the burn is learned from food and weight', () => {
    const text = energyExplained({
      ...base,
      method: 'LEARNED',
      tdeeKcal: 2450,
      learnedTdeeKcal: 2450,
      loggedDays: 21,
      weightKgPerWeek: -0.45,
    });
    expect(text).toContain('learned from 21 days');
    expect(text).toContain('−0.45 kg a week');
  });
});
