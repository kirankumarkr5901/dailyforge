import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { LucideAngularModule, Trophy as TrophyIcon } from 'lucide-angular';

import { PlayApi } from '../../../core/play/play.api';
import { Trophy, TrophyGroup } from '../../../core/play/play.types';
import { formatLong } from '../../../core/time/logical-date';
import { DfCardComponent } from '../../../shared/ui/df-card/df-card.component';
import { DfSheetComponent } from '../../../shared/ui/df-sheet/df-sheet.component';

const GROUP_NAMES: Record<TrophyGroup, string> = { LIFT: 'Lifts', RUN: 'Runs', BENCHMARK: 'Benchmarks' };

/**
 * Trophy shelf (fun idea F6, owner decision 2026-12-12): one trophy per lift, run
 * distance and benchmark test. Gold is the current best, silver the best before it. Tap
 * one for the date and value.
 */
@Component({
  selector: 'df-trophy-shelf',
  imports: [LucideAngularModule, DfCardComponent, DfSheetComponent],
  template: `
    @if (trophies().length > 0) {
      <section class="ts">
        <h2 class="ts__heading">Trophy shelf</h2>
        @for (g of groups(); track g.group) {
          <df-card class="ts__group">
            <h3 class="ts__group-name">{{ g.name }}</h3>
            <ul class="ts__shelf">
              @for (t of g.trophies; track t.key) {
                <li>
                  <button type="button" class="ts__trophy" (click)="selected.set(t)">
                    <lucide-icon class="ts__cup ts__cup--gold" [img]="icon" [size]="26" aria-hidden="true" />
                    <span class="ts__name">{{ t.title }}</span>
                    <span class="ts__value">{{ t.gold.text }}</span>
                  </button>
                </li>
              }
            </ul>
          </df-card>
        }
      </section>

      <df-sheet [heading]="selected()?.title ?? 'Trophy'" [open]="!!selected()" (openChange)="$event || selected.set(null)">
        @if (selected(); as t) {
          <div class="ts__detail">
            <p class="ts__mark">
              <lucide-icon class="ts__cup--gold" [img]="icon" [size]="20" aria-hidden="true" />
              <span><strong>Gold · {{ t.gold.text }}</strong><br />{{ date(t.gold.on) }}</span>
            </p>
            @if (t.silver; as s) {
              <p class="ts__mark">
                <lucide-icon class="ts__cup--silver" [img]="icon" [size]="20" aria-hidden="true" />
                <span><strong>Silver · {{ s.text }}</strong><br />{{ date(s.on) }}</span>
              </p>
            } @else {
              <p class="ts__none">No silver yet: this is your only best so far.</p>
            }
          </div>
        }
      </df-sheet>
    }
  `,
  styles: `
    :host { display: block; }
    .ts { display: flex; flex-direction: column; gap: var(--space-3); margin-top: var(--space-5); }
    .ts__heading { margin: 0; font-size: var(--text-base); font-weight: 600; }
    .ts__group-name { margin: 0 0 var(--space-2); color: var(--ink-muted); font-size: var(--text-sm); font-weight: 600; }
    .ts__shelf { display: grid; grid-template-columns: repeat(auto-fill, minmax(96px, 1fr)); gap: var(--space-2);
      margin: 0; padding: 0 0 var(--space-2); list-style: none; border-bottom: 3px solid var(--border-strong, var(--border)); }
    .ts__trophy { display: grid; justify-items: center; gap: 2px; width: 100%; min-height: 44px; padding: var(--space-2) var(--space-1);
      border: 0; border-radius: var(--radius-md, 10px); background: none; color: inherit; text-align: center; cursor: pointer; }
    .ts__trophy:hover { background: var(--surface-sunken, transparent); }
    .ts__trophy:focus-visible { outline: 2px solid var(--focus); outline-offset: 2px; }
    .ts__cup--gold { color: #d4a017; }
    .ts__cup--silver { color: #a8a9ad; }
    .ts__name { font-size: var(--text-xs); color: var(--ink-muted); line-height: 1.2; }
    .ts__value { font-size: var(--text-sm); font-weight: 600; }
    .ts__detail { display: grid; gap: var(--space-3); }
    .ts__detail-title { margin: 0; font-size: var(--text-lg); }
    .ts__mark { display: flex; gap: var(--space-2); align-items: flex-start; margin: 0; }
    .ts__none { margin: 0; color: var(--ink-muted); }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TrophyShelfComponent {
  private readonly api = inject(PlayApi);

  protected readonly icon = TrophyIcon;
  protected readonly trophies = signal<Trophy[]>([]);
  protected readonly selected = signal<Trophy | null>(null);
  protected readonly groups = computed(() =>
    (['LIFT', 'RUN', 'BENCHMARK'] as TrophyGroup[])
      .map((group) => ({ group, name: GROUP_NAMES[group], trophies: this.trophies().filter((t) => t.group === group) }))
      .filter((g) => g.trophies.length > 0),
  );

  constructor() {
    void firstValueFrom(this.api.trophies()).then(
      (t) => this.trophies.set(t),
      () => this.trophies.set([]),
    );
  }

  protected date(on: string): string {
    return formatLong(on);
  }
}
