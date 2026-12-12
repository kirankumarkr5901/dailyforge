import { ChangeDetectionStrategy, Component, effect, inject, input, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';

import { FunApi } from '../../../core/fun/fun.api';
import { Forecast } from '../../../core/fun/fun.types';
import { formatLong } from '../../../core/time/logical-date';
import { DfCardComponent } from '../../../shared/ui/df-card/df-card.component';
import { CollapseToggleComponent } from '../../../shared/ui/df-collapsible/collapse-toggle.component';

/**
 * Strength forecast (fun idea 3): when each main lift's one-rep max reaches its next
 * milestone at the current pace. Worked out to last Sunday, so it changes on Mondays.
 */
@Component({
  selector: 'df-fun-forecast',
  imports: [DfCardComponent, CollapseToggleComponent],
  template: `
    @if (forecast(); as f) {
      @if (f.lifts.length > 0) {
        <df-card>
          <div class="fc__top">
            <h2 class="fc__title">Strength forecast</h2>
            <df-collapse-toggle />
          </div>
          <ul class="fc__list">
            @for (l of f.lifts; track l.lift) {
              <li class="fc__row">
                <span class="fc__lift">{{ l.lift }}</span>
                @if (l.reachBy) {
                  <span class="fc__text">
                    {{ l.targetKg }} kg {{ l.fromGoal ? '(your goal)' : '' }} around <strong>{{ date(l.reachBy) }}</strong>
                  </span>
                } @else {
                  <span class="fc__text fc__text--muted">{{ l.note }}</span>
                }
                <span class="fc__now">One-rep max now about {{ l.currentKg }} kg</span>
              </li>
            }
          </ul>
          <p class="fc__note">At this pace, from your logs to {{ date(f.asOf) }}. Updated each Monday.</p>
        </df-card>
      }
    }
  `,
  styles: `
    :host { display: block; }
    .fc__top { display: flex; align-items: center; gap: var(--space-2); margin-bottom: var(--space-2); }
    .fc__title { margin: 0; font-size: var(--text-base); }
    .fc__list { display: grid; gap: var(--space-3); margin: 0; padding: 0; list-style: none; }
    .fc__row { display: grid; gap: 2px; }
    .fc__lift { font-weight: 600; }
    .fc__text { font-size: var(--text-sm); }
    .fc__text strong { color: var(--heat-ink-2); }
    .fc__text--muted, .fc__now, .fc__note { color: var(--ink-muted); font-size: var(--text-sm); }
    .fc__now { font-size: var(--text-xs); }
    .fc__note { margin: var(--space-3) 0 0; font-size: var(--text-xs); }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class FunForecastComponent {
  private readonly api = inject(FunApi);
  readonly today = input.required<string>();
  protected readonly forecast = signal<Forecast | null>(null);

  constructor() {
    effect(() => {
      this.today();
      void firstValueFrom(this.api.forecast()).then(
        (f) => this.forecast.set(f),
        () => this.forecast.set(null),
      );
    });
  }

  protected date(d: string): string {
    return formatLong(d);
  }
}
