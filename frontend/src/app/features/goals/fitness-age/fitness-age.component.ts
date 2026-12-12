import { ChangeDetectionStrategy, Component, effect, inject, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';

import { PlayApi } from '../../../core/play/play.api';
import { FitnessAge } from '../../../core/play/play.types';
import { DfCardComponent } from '../../../shared/ui/df-card/df-card.component';

/**
 * Fitness age (fun idea F3, owner decision 2026-12-12): each benchmark result is matched
 * to the age it's typical for, and the average is your fitness age. Needs a birth date,
 * sex (for the norms) and at least three tests done.
 */
@Component({
  selector: 'df-fitness-age',
  imports: [RouterLink, DfCardComponent],
  template: `
    @if (data(); as d) {
      <df-card class="fa">
        <p class="fa__label">Fitness age</p>
        @if (d.fitnessAge != null) {
          <p class="fa__main">
            <span class="fa__num">{{ d.fitnessAge }}</span>
            @if (d.age != null) {
              <span class="fa__vs">{{ verdict(d.fitnessAge, d.age) }}</span>
            }
          </p>
          <ul class="fa__parts">
            @for (p of d.parts; track p.key) {
              <li><span>{{ p.title }}</span><span>like a {{ p.matchedAge }}-year-old</span></li>
            }
          </ul>
          <p class="fa__note">A rough guide from typical results by age, not a medical test.</p>
        } @else if (d.missing === 'BIRTH_DATE') {
          <p class="fa__sub">Add your birth date in <a routerLink="/settings">Settings</a> to see how old your body acts.</p>
        } @else if (d.missing === 'SEX') {
          <p class="fa__sub">Set your sex under Body in <a routerLink="/settings">Settings</a>, since the age norms differ.</p>
        } @else {
          <p class="fa__sub">Do {{ 3 - d.testsDone }} more {{ 3 - d.testsDone === 1 ? 'benchmark test' : 'benchmark tests' }} below to get your fitness age.</p>
        }
      </df-card>
    }
  `,
  styles: `
    :host { display: block; margin-top: var(--space-5); }
    .fa { display: grid; gap: var(--space-2); }
    .fa__label { margin: 0; color: var(--ink-muted); font-size: var(--text-sm); }
    .fa__main { display: flex; gap: var(--space-3); align-items: baseline; margin: 0; }
    .fa__num { font-size: 2.25rem; font-weight: 700; line-height: 1; color: var(--heat-ink); }
    .fa__vs { color: var(--ink-muted); }
    .fa__sub, .fa__note { margin: 0; color: var(--ink-muted); font-size: var(--text-sm); line-height: 1.5; }
    .fa__parts { display: grid; gap: var(--space-1); margin: 0; padding: 0; list-style: none; font-size: var(--text-sm); }
    .fa__parts li { display: flex; justify-content: space-between; gap: var(--space-3); }
    .fa__parts li span:last-child { color: var(--ink-muted); }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class FitnessAgeComponent {
  private readonly api = inject(PlayApi);

  readonly today = input<string | null>(null);
  protected readonly data = signal<FitnessAge | null>(null);

  constructor() {
    effect(() => {
      this.today();
      void firstValueFrom(this.api.fitnessAge()).then(
        (d) => this.data.set(d),
        () => this.data.set(null),
      );
    });
  }

  protected verdict(fitness: number, age: number): string {
    const diff = age - fitness;
    if (diff >= 1) return `${diff} ${diff === 1 ? 'year' : 'years'} younger than you are`;
    if (diff <= -1) return `${-diff} ${diff === -1 ? 'year' : 'years'} older than you are`;
    return 'right on your real age';
  }
}
