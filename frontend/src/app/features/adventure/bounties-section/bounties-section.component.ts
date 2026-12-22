import { ChangeDetectionStrategy, Component, inject, input, output, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { Check, LucideAngularModule, Shuffle, Target } from 'lucide-angular';

import { AdventureApi } from '../../../core/adventure/adventure.api';
import { Bounty, BountyWeek } from '../../../core/adventure/adventure.types';
import { errorMessage } from '../../../core/http/server-message';
import { formatLong } from '../../../core/time/logical-date';
import { DfCardComponent } from '../../../shared/ui/df-card/df-card.component';
import { ToastService } from '../../../shared/ui/df-toast/toast.service';

/** Weekly bounties (owner request 2026-12-21): three targets from your own last four weeks. */
@Component({
  selector: 'df-bounties-section',
  imports: [LucideAngularModule, DfCardComponent],
  template: `
    <section aria-labelledby="bounty-title">
      <div class="adv__head">
        <h2 class="adv__title" id="bounty-title">
          <lucide-icon class="adv__icon" [img]="icons.Target" [size]="20" aria-hidden="true" />
          Weekly bounties
        </h2>
        <span class="adv__muted">until {{ short(week().weekEnd) }}</span>
      </div>
      <df-card>
        <ul class="bty__list">
          @for (b of week().bounties; track b.id) {
            <li class="bty__item" [class.bty__item--done]="b.done">
              <div class="bty__top">
                <span class="bty__label">
                  @if (b.done) {
                    <lucide-icon class="bty__check" [img]="icons.Check" [size]="16" aria-hidden="true" />
                  }
                  {{ b.label }}
                </span>
                <strong class="bty__count">{{ num(b.progress) }} / {{ num(b.target) }}{{ b.unit ? ' ' + b.unit : '' }}</strong>
              </div>
              <div class="adv__bar" role="progressbar" [attr.aria-label]="b.label" [attr.aria-valuenow]="b.progress"
                   aria-valuemin="0" [attr.aria-valuemax]="b.target">
                <div class="adv__fill" [style.width.%]="pct(b)"></div>
              </div>
              @if (!b.done && !week().rerollUsed) {
                <button type="button" class="bty__reroll" [disabled]="busy()" (click)="reroll(b)">
                  <lucide-icon [img]="icons.Shuffle" [size]="14" aria-hidden="true" /> Swap this one
                </button>
              }
            </li>
          }
        </ul>
        <p class="adv__muted bty__foot">
          @if (week().allDone) {
            All three done this week.
          } @else {
            +{{ week().pointsEach }} pts each, +{{ week().pointsAll }} more for all three.
            {{ week().rerollUsed ? 'Swap used this week.' : 'One swap a week.' }}
          }
        </p>
      </df-card>
    </section>
  `,
  styles: `
    @use '../adventure-shared';
    .bty__list { list-style: none; margin: 0; padding: 0; display: grid; gap: var(--space-4); }
    .bty__top { display: flex; justify-content: space-between; align-items: baseline; gap: var(--space-2);
      margin-bottom: var(--space-1); }
    .bty__label { display: inline-flex; align-items: center; gap: var(--space-1); font-weight: 600; }
    .bty__check { color: var(--heat-ink-2); }
    .bty__count { flex: none; font-size: var(--text-sm); }
    .bty__item--done .bty__label { color: var(--ink-muted); }
    .bty__reroll { display: inline-flex; align-items: center; gap: var(--space-1); margin-top: var(--space-2);
      padding: var(--space-1) 0; border: 0; background: none; color: var(--ink-muted); font: inherit;
      font-size: var(--text-sm); cursor: pointer; min-height: 32px; }
    .bty__reroll:disabled { opacity: 0.5; }
    .bty__foot { margin-top: var(--space-4); }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class BountiesSectionComponent {
  private readonly api = inject(AdventureApi);
  private readonly toasts = inject(ToastService);

  readonly week = input.required<BountyWeek>();
  readonly changed = output<void>();

  protected readonly icons = { Check, Shuffle, Target };
  protected readonly busy = signal(false);

  protected async reroll(b: Bounty): Promise<void> {
    this.busy.set(true);
    try {
      await firstValueFrom(this.api.rerollBounty(b.id));
      this.changed.emit();
    } catch (e) {
      this.toasts.show(errorMessage(e, "Couldn't swap that bounty."), { tone: 'penalty' });
    } finally {
      this.busy.set(false);
    }
  }

  protected pct(b: Bounty): number {
    return b.target > 0 ? Math.min(100, (b.progress / b.target) * 100) : 0;
  }

  protected num(n: number): string {
    return n.toLocaleString('en-IN');
  }

  protected short(d: string): string {
    return formatLong(d);
  }
}
