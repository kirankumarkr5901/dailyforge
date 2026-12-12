import { ChangeDetectionStrategy, Component, effect, inject, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';

import { PlayApi } from '../../../core/play/play.api';
import { FitnessAge } from '../../../core/play/play.types';
import { DfCardComponent } from '../../../shared/ui/df-card/df-card.component';
import { milestoneText, resultText, tierLabel, trendText, verdict } from './fitness-age.text';

/**
 * Fitness age (fun idea F3, reworked 2026-12-12). Each benchmark is scored 0–100 against
 * typical results for your age and sex and given a tier; the weighted score moves the
 * number up to 15 years either side of your age. All the arithmetic is on the server
 * (FitnessAgeModel); this card only lays it out, with the next thing to unlock.
 */
@Component({
  selector: 'df-fitness-age',
  imports: [RouterLink, DfCardComponent],
  template: `
    @if (data(); as d) {
      <df-card class="fa">
        <h2 class="fa__label">Fitness age</h2>
        @if (d.fitnessAge != null && d.actualAge != null) {
          <div class="fa__main">
            <span class="fa__num">{{ d.fitnessAge }}</span>
            <span class="fa__vs">
              {{ verdict(d.fitnessAge, d.actualAge) }}
              @if (d.trend; as t) {
                <span class="fa__trend" [class.fa__trend--down]="t.delta < 0">{{ trendText(t) }}</span>
              }
            </span>
          </div>

          <ul class="fa__tests">
            @for (t of d.tests; track t.key) {
              <li class="fa__test">
                <span class="fa__name">{{ t.name }}<span class="fa__result">{{ resultText(t.unit, t.result) }}</span></span>
                <span class="fa__tier" [attr.data-tier]="t.tier">{{ tierLabel(t.tier) }}</span>
                <span class="fa__bar" role="img" [attr.aria-label]="'Score ' + t.score + ' of 100'">
                  <span class="fa__fill" [attr.data-tier]="t.tier" [style.width.%]="t.score"></span>
                </span>
              </li>
            }
            @for (name of d.untested; track name) {
              <li class="fa__test fa__test--untested">
                <span class="fa__name">{{ name }}</span>
                <span class="fa__untested">Not tested yet</span>
              </li>
            }
          </ul>

          @if (d.nextMilestone; as m) {
            <p class="fa__unlock"><strong>Next unlock:</strong> {{ milestoneText(m) }}</p>
          } @else if (d.maintain) {
            <p class="fa__unlock"><strong>Every test is Elite.</strong> Keep it there: retest every 4 weeks.</p>
          }
          <p class="fa__note">A rough guide from typical results by age, not a medical test.</p>
        } @else if (d.missing === 'BIRTH_DATE') {
          <p class="fa__sub">Add your birth date in <a routerLink="/settings">Settings</a> to see your fitness age.</p>
        } @else if (d.missing === 'SEX') {
          <p class="fa__sub">Set your sex under Body in <a routerLink="/settings">Settings</a>, since typical results differ.</p>
        } @else {
          <p class="fa__sub">
            Do {{ 3 - d.testsDone }} more {{ 3 - d.testsDone === 1 ? 'benchmark test' : 'benchmark tests' }} below to get your fitness age.
          </p>
        }
      </df-card>
    }
  `,
  styles: `
    :host { display: block; margin-top: var(--space-5); }
    .fa { display: grid; gap: var(--space-3); }
    .fa__label { margin: 0; color: var(--ink-muted); font-size: var(--text-sm); font-weight: 600; }
    .fa__main { display: flex; flex-wrap: wrap; gap: var(--space-1) var(--space-3); align-items: center; }
    .fa__num { font-size: 2.75rem; font-weight: 700; line-height: 1; color: var(--heat-ink); font-variant-numeric: tabular-nums; }
    .fa__vs { display: grid; gap: 2px; color: var(--ink); font-weight: 600; }
    .fa__trend { color: var(--ink-muted); font-size: var(--text-sm); font-weight: 500; }
    .fa__trend--down { color: var(--heat-ink-2); }
    .fa__sub, .fa__note { margin: 0; color: var(--ink-muted); font-size: var(--text-sm); line-height: 1.5; }
    .fa__note { font-size: var(--text-xs); }

    /* Phone first: name and tier on one line, the bar full width under them. */
    .fa__tests { display: grid; gap: var(--space-3); margin: 0; padding: 0; list-style: none; }
    .fa__test { display: grid; grid-template-columns: 1fr auto; gap: var(--space-1) var(--space-2); align-items: center; }
    .fa__name { display: flex; flex-wrap: wrap; gap: 0 var(--space-2); align-items: baseline; min-width: 0; font-weight: 600; }
    .fa__result { color: var(--ink-muted); font-size: var(--text-sm); font-weight: 400; }
    .fa__bar { grid-column: 1 / -1; height: 6px; overflow: hidden; border-radius: 3px; background: var(--surface-sunken); }
    .fa__fill { display: block; height: 100%; border-radius: inherit; }
    .fa__untested { color: var(--ink-faint); font-size: var(--text-sm); }
    .fa__test--untested .fa__name { color: var(--ink-muted); font-weight: 500; }

    /* Tier colour climbs the heat scale; the lower tiers stay neutral, not alarming. */
    .fa__tier { padding: 2px var(--space-2); border-radius: 999px; font-size: var(--text-xs); font-weight: 700; white-space: nowrap; }
    .fa__tier[data-tier='STARTING'], .fa__tier[data-tier='BUILDING'] { background: var(--surface-sunken); color: var(--ink-muted); }
    .fa__tier[data-tier='FIT'] { background: var(--heat-fill-1); color: var(--heat-ink-1); }
    .fa__tier[data-tier='STRONG'] { background: var(--heat-fill-2); color: var(--heat-ink-2); }
    .fa__tier[data-tier='ADVANCED'] { background: var(--heat-fill-3); color: var(--heat-ink-3); }
    .fa__tier[data-tier='ELITE'] { background: var(--heat-fill-4); color: var(--heat-ink-4); }
    .fa__fill[data-tier='STARTING'], .fa__fill[data-tier='BUILDING'] { background: var(--ink-faint); }
    .fa__fill[data-tier='FIT'] { background: var(--heat-1); }
    .fa__fill[data-tier='STRONG'] { background: var(--heat-2); }
    .fa__fill[data-tier='ADVANCED'] { background: var(--heat-3); }
    .fa__fill[data-tier='ELITE'] { background: var(--heat-4); }

    .fa__unlock { margin: 0; padding: var(--space-3); border-radius: var(--radius-control); background: var(--heat-wash);
      font-size: var(--text-sm); line-height: 1.45; }
    .fa__unlock strong { color: var(--heat-ink); }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class FitnessAgeComponent {
  private readonly api = inject(PlayApi);

  readonly today = input<string | null>(null);
  protected readonly data = signal<FitnessAge | null>(null);

  protected readonly tierLabel = tierLabel;
  protected readonly verdict = verdict;
  protected readonly resultText = resultText;
  protected readonly milestoneText = milestoneText;
  protected readonly trendText = trendText;

  constructor() {
    effect(() => {
      this.today();
      void firstValueFrom(this.api.fitnessAge()).then(
        (d) => this.data.set(d),
        () => this.data.set(null),
      );
    });
  }
}
