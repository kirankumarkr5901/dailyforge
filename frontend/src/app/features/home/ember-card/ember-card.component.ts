import { ChangeDetectionStrategy, Component, computed, effect, inject, input, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';

import { FunApi } from '../../../core/fun/fun.api';
import { Ember } from '../../../core/fun/fun.types';
import { DfCardComponent } from '../../../shared/ui/df-card/df-card.component';

/** How the ember looks and what it says, by active days in the last 7. */
const MOODS: { min: number; name: string; line: string }[] = [
  { min: 6, name: 'Blazing', line: 'The forge is roaring.' },
  { min: 4, name: 'Glowing', line: 'Hot and steady.' },
  { min: 2, name: 'Smouldering', line: 'Still warm. Feed it.' },
  { min: 0, name: 'Cold', line: 'Gone grey. One thing today lights it.' },
];

/**
 * A forge that's alive (fun idea 8): an ember that glows with the days you showed up in
 * the last 7 and cools when they're skipped. Any day something earned points counts.
 */
@Component({
  selector: 'df-ember-card',
  imports: [DfCardComponent],
  templateUrl: './ember-card.component.html',
  styleUrl: './ember-card.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EmberCardComponent {
  private readonly api = inject(FunApi);

  /** Today; a change (a new day, or a reload after logging) re-reads the ember. */
  readonly today = input.required<string>();
  readonly refreshKey = input<unknown>(null);

  protected readonly ember = signal<Ember | null>(null);
  protected readonly heat = computed(() => (this.ember()?.activeDays ?? 0) / 7);
  protected readonly mood = computed(() => {
    const days = this.ember()?.activeDays ?? 0;
    return MOODS.find((m) => days >= m.min)!;
  });

  constructor() {
    effect(() => {
      this.today();
      this.refreshKey();
      void firstValueFrom(this.api.ember()).then(
        (e) => this.ember.set(e),
        () => this.ember.set(null),
      );
    });
  }
}
