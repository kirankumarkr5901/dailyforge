import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of } from 'rxjs';

import { PlayApi } from '../../../core/play/play.api';
import { FitnessAge } from '../../../core/play/play.types';
import { FitnessAgeComponent } from './fitness-age.component';

const OWNER: FitnessAge = {
  actualAge: 25,
  fitnessAge: 24,
  overallScore: 53,
  tests: [
    { key: 'bench', name: 'Bench press', unit: 'kg', result: 85, score: 85, tier: 'ADVANCED' },
    { key: 'pullups', name: 'Pull-ups', unit: 'reps', result: 12, score: 84, tier: 'ADVANCED' },
    { key: 'squat', name: 'Back squat', unit: 'kg', result: 80, score: 45, tier: 'FIT' },
    { key: 'run5k', name: '5 km', unit: 'time', result: 1980, score: 13, tier: 'STARTING' },
  ],
  nextMilestone: { key: 'run5k', test: '5 km', unit: 'time', targetResult: 1899, targetTier: 'BUILDING', projectedFitnessAge: 23 },
  maintain: false,
  trend: { delta: -3, sinceDate: '2026-11-12' },
  missing: null,
  testsDone: 4,
  untested: ['Dead hang'],
};

async function render(data: FitnessAge): Promise<HTMLElement> {
  TestBed.configureTestingModule({
    imports: [FitnessAgeComponent],
    providers: [provideRouter([]), { provide: PlayApi, useValue: { fitnessAge: () => of(data) } }],
  });
  const fixture = TestBed.createComponent(FitnessAgeComponent);
  // The first pass runs the load effect; then wait for the data and render it.
  fixture.detectChanges();
  await fixture.whenStable();
  await Promise.resolve();
  fixture.detectChanges();
  return fixture.nativeElement as HTMLElement;
}

describe('FitnessAgeComponent', () => {
  it('shows tiers, the next unlock and the trend, and never an age per test', async () => {
    const root = await render(OWNER);
    const text = root.textContent ?? '';

    expect(Array.from(root.querySelectorAll('.fa__tier')).map((e) => e.textContent?.trim()))
      .toEqual(['Advanced', 'Advanced', 'Fit', 'Starting']);
    expect(text).toContain('1 year younger than you');
    expect(text).toContain('Next unlock: 5 km in 31:39 → Building · fitness age 23');
    expect(text).toContain('↓ 3 years since 12 Nov');
    expect(text).toContain('Not tested yet');
    expect(text).toContain('A rough guide from typical results by age, not a medical test.');
    expect(text).not.toContain('year-old');
    expect(text).not.toContain('older than you');
  });

  it('frames an older number as years to unlock', async () => {
    const root = await render({ ...OWNER, fitnessAge: 28, trend: null });
    expect(root.textContent).toContain('3 years to unlock');
    expect(root.textContent).not.toContain('older');
  });

  it('says to keep it when every test is Elite', async () => {
    const root = await render({
      ...OWNER,
      fitnessAge: 10,
      tests: OWNER.tests.map((t) => ({ ...t, score: 95, tier: 'ELITE' as const })),
      nextMilestone: null,
      maintain: true,
    });
    expect(root.textContent).toContain('Every test is Elite.');
    expect(root.textContent).not.toContain('Next unlock');
  });
});
