import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';

import { Ghost, GhostLine, MilestoneApi } from '../../../core/milestone/milestone.api';
import { ghostGap, ghostNumber, ghostSummary } from './ghost.text';
import { DfDisclosureComponent } from '../../../shared/ui/df-disclosure/df-disclosure.component';

/**
 * The ghost of last month (owner request 2026-12-21): this month so far against last month
 * to the same day. Folded to one line until tapped.
 */
@Component({
  selector: 'df-ghost-card',
  imports: [DfDisclosureComponent],
  template: `
    @if (ghost(); as g) {
      <df-disclosure heading="Ghost of last month" [summary]="summary()">
        <p class="ghost__lead">Day {{ g.day }} of this month against day {{ g.day }} of last month.</p>
        <ul class="ghost__list">
          @for (l of g.lines; track l.key) {
            <li class="ghost__row">
              <span class="ghost__label">{{ l.label }}</span>
              <span class="ghost__nums">
                <strong>{{ fmt(l.now) }}</strong> <span class="ghost__vs">vs {{ fmt(l.then) }}{{ l.unit ? ' ' + l.unit : '' }}</span>
              </span>
              <span class="ghost__gap" [class.ghost__gap--ahead]="l.now > l.then" [class.ghost__gap--behind]="l.now < l.then">
                {{ gap(l) }}
              </span>
            </li>
          }
        </ul>
      </df-disclosure>
    }
  `,
  styles: `
    :host { display: block; }
    .ghost__lead { margin: 0 0 var(--space-3); color: var(--ink-muted); font-size: var(--text-sm); }
    .ghost__list { list-style: none; margin: 0; padding: 0; display: grid; gap: var(--space-3); }
    .ghost__row { display: grid; grid-template-columns: 1fr auto; gap: 2px var(--space-3); align-items: baseline; }
    .ghost__label { font-weight: 600; }
    .ghost__nums { text-align: right; }
    .ghost__vs { color: var(--ink-muted); font-size: var(--text-sm); }
    .ghost__gap { grid-column: 1 / -1; color: var(--ink-muted); font-size: var(--text-sm); }
    .ghost__gap--ahead { color: var(--heat-ink-2); }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GhostCardComponent {
  private readonly api = inject(MilestoneApi);
  protected readonly ghost = signal<Ghost | null>(null);

  protected readonly summary = computed(() => {
    const g = this.ghost();
    return g ? ghostSummary(g) : null;
  });

  constructor() {
    void firstValueFrom(this.api.ghost()).then(
      (g) => this.ghost.set(g),
      () => this.ghost.set(null),
    );
  }

  protected fmt(n: number): string {
    return ghostNumber(n);
  }

  protected gap(l: GhostLine): string {
    return ghostGap(l);
  }
}
