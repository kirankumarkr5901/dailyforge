import { ChangeDetectionStrategy, Component, effect, inject, input, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';

import { FunApi } from '../../../core/fun/fun.api';
import { OnThisDay } from '../../../core/fun/fun.types';
import { DfCardComponent } from '../../../shared/ui/df-card/df-card.component';
import { CollapseToggleComponent } from '../../../shared/ui/df-collapsible/collapse-toggle.component';

/** On this day (fun idea 6): a result from a year ago (else a month ago) beside today's. */
@Component({
  selector: 'df-on-this-day',
  imports: [DfCardComponent, CollapseToggleComponent],
  template: `
    @if (day(); as d) {
      <df-card>
        <div class="otd__top">
          <p class="otd__label">{{ d.label }}</p>
          <df-collapse-toggle />
        </div>
        <p class="otd__then">{{ d.then }}</p>
        @if (d.now) {
          <p class="otd__now">{{ d.now }}</p>
        }
      </df-card>
    }
  `,
  styles: `
    :host { display: block; }
    .otd__top { display: flex; align-items: center; gap: var(--space-2); }
    .otd__label { margin: 0; color: var(--heat-ink-2); font-size: var(--text-xs); font-weight: 700; letter-spacing: 0.04em; text-transform: uppercase; }
    .otd__then { margin: var(--space-1) 0 0; font-weight: 600; }
    .otd__now { margin: var(--space-1) 0 0; color: var(--ink-muted); font-size: var(--text-sm); }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class OnThisDayComponent {
  private readonly api = inject(FunApi);
  readonly today = input.required<string>();
  protected readonly day = signal<OnThisDay | null>(null);

  constructor() {
    effect(() => {
      this.today();
      void firstValueFrom(this.api.onThisDay()).then(
        (d) => this.day.set(d ?? null),
        () => this.day.set(null),
      );
    });
  }
}
