import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { Check, LucideAngularModule, RotateCcw } from 'lucide-angular';

import { ComebackQuest, ComebackStep } from '../../../core/adventure/adventure.types';
import { DfCardComponent } from '../../../shared/ui/df-card/df-card.component';

/**
 * The comeback quest (owner request 2026-12-21): after three days without movement, three
 * days in a row back, ending in a full workout or a run. Shown only while one is running.
 */
@Component({
  selector: 'df-comeback-card',
  imports: [LucideAngularModule, DfCardComponent],
  template: `
    <section aria-labelledby="cb-title">
      <df-card class="cb">
        <h2 class="adv__title" id="cb-title">
          <lucide-icon class="adv__icon" [img]="icons.RotateCcw" [size]="20" aria-hidden="true" />
          {{ quest().status === 'DONE' ? 'Comeback complete' : 'Comeback quest' }}
        </h2>
        <p class="adv__muted cb__lead">
          @if (quest().status === 'DONE') {
            Three days back in a row. +{{ quest().points }} pts.
          } @else {
            Three quiet days happen. Three days back in a row pays +{{ quest().points }} pts.
          }
        </p>
        <ol class="cb__steps">
          @for (s of quest().steps; track s.day) {
            <li class="cb__step" [class]="'cb__step cb__step--' + s.state.toLowerCase()">
              <span class="cb__dot" aria-hidden="true">
                @if (s.state === 'DONE') {
                  <lucide-icon [img]="icons.Check" [size]="14" />
                } @else {
                  {{ s.day }}
                }
              </span>
              <span class="cb__text">
                <strong>{{ dayName(s) }}</strong>
                <span class="adv__muted">{{ s.ask }}</span>
              </span>
            </li>
          }
        </ol>
      </df-card>
    </section>
  `,
  styles: `
    @use '../adventure-shared';
    .cb { border: 1px solid var(--heat-2); }
    .cb__lead { margin: var(--space-1) 0 var(--space-3); }
    .cb__steps { list-style: none; margin: 0; padding: 0; display: grid; gap: var(--space-3); }
    .cb__step { display: flex; gap: var(--space-3); align-items: flex-start; }
    .cb__dot { flex: none; display: grid; place-items: center; width: 28px; height: 28px; border-radius: 50%;
      border: 1px solid var(--line); font-size: var(--text-sm); font-weight: 700; }
    .cb__step--done .cb__dot { background: var(--heat-2); border-color: var(--heat-2); color: var(--surface); }
    .cb__step--today .cb__dot { border-color: var(--heat-ink-2); color: var(--heat-ink-2); }
    .cb__step--upcoming { opacity: 0.6; }
    .cb__text { display: grid; gap: 2px; }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ComebackCardComponent {
  readonly quest = input.required<ComebackQuest>();
  protected readonly icons = { Check, RotateCcw };

  protected dayName(s: ComebackStep): string {
    const when = s.state === 'TODAY' ? ' · today' : s.state === 'DONE' ? ' · done' : '';
    return `Day ${s.day}${when}`;
  }
}
