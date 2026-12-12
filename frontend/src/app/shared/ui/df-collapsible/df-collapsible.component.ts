import { DOCUMENT } from '@angular/common';
import { ChangeDetectionStrategy, Component, ViewEncapsulation, computed, inject, input, signal } from '@angular/core';
import { ChevronDown, LucideAngularModule } from 'lucide-angular';

import { readCollapsed, withCollapsed, writeCollapsed } from './collapsed-today';

/**
 * Wraps a card so it can be shrunk to one line for the rest of the day (Home's cards, the
 * mystery finisher on Workouts). The card itself shows the collapse button by placing a
 * `<df-collapse-toggle />` in its title row; collapsed, this shows a slim bar that opens
 * it again. With `defaultCollapsed` the card starts as that bar, a nudge to tap, and what
 * lasts the day is opening it. Either way every card is back to its default tomorrow.
 *
 * When the wrapped card renders nothing (not its day, no data), the wrapper hides too.
 * Unencapsulated so that rule can look at the projected card's host element.
 */
@Component({
  selector: 'df-collapsible',
  imports: [LucideAngularModule],
  template: `
    @if (collapsed()) {
      <button type="button" class="hc__bar" aria-expanded="false" (click)="setCollapsed(false)">
        <span class="hc__label">{{ label() }}</span>
        <span class="hc__hint">{{ hint() }}</span>
        <lucide-icon class="hc__chev" [img]="chevron" [size]="18" aria-hidden="true" />
      </button>
    }
    <div class="hc__body" [hidden]="collapsed()"><ng-content /></div>
  `,
  styles: `
    df-collapsible { display: block; }
    df-collapsible:has(> .hc__body > :empty) { display: none; }
    .hc__bar {
      display: flex; gap: var(--space-2); align-items: center; width: 100%; min-height: 44px;
      padding: var(--space-2) var(--space-4); border: 1px solid var(--line); border-radius: var(--radius-card);
      background: var(--surface-raised); color: var(--ink); font: inherit; text-align: left; cursor: pointer;
    }
    .hc__bar:focus-visible { outline: 2px solid var(--focus); outline-offset: 2px; }
    .hc__label { flex: 1; min-width: 0; overflow: hidden; font-size: var(--text-sm); font-weight: 600;
      text-overflow: ellipsis; white-space: nowrap; }
    .hc__hint { color: var(--ink-muted); font-size: var(--text-xs); }
    .hc__chev { flex: none; color: var(--ink-faint); }
  `,
  encapsulation: ViewEncapsulation.None,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DfCollapsibleComponent {
  private readonly storage = inject(DOCUMENT).defaultView?.localStorage ?? null;

  /** Unique per card, e.g. 'quote'. */
  readonly key = input.required<string>();
  /** What the collapsed bar says, e.g. 'Strength forecast'. */
  readonly label = input.required<string>();
  readonly today = input.required<string>();
  /** Start collapsed, as a one-line nudge. */
  readonly defaultCollapsed = input(false);
  /** The word at the end of the collapsed bar. */
  readonly hint = input('Show');

  private readonly map = signal(readCollapsed(this.storage));
  /** Today's entry means "the opposite of the default today". */
  readonly collapsed = computed(() => (this.map()[this.key()] === this.today()) !== this.defaultCollapsed());

  protected readonly chevron = ChevronDown;

  setCollapsed(collapsed: boolean): void {
    // Re-read first: other cards on the page write to the same entry.
    const toggled = collapsed !== this.defaultCollapsed();
    const next = withCollapsed(readCollapsed(this.storage), this.key(), this.today(), toggled);
    writeCollapsed(this.storage, next);
    this.map.set(next);
  }
}
