import { ChangeDetectionStrategy, Component, effect, inject, input, signal } from '@angular/core';
import { Router } from '@angular/router';
import { firstValueFrom } from 'rxjs';

import { SessionStore } from '../../../core/auth/session.store';
import { ScaleApi } from '../../../core/body/scale.api';
import { LogicalDate } from '../../../core/time/logical-date';
import { DfButtonComponent } from '../../../shared/ui/df-button/df-button.component';
import { DfCardComponent } from '../../../shared/ui/df-card/df-card.component';
import { CollapseToggleComponent } from '../../../shared/ui/df-collapsible/collapse-toggle.component';

/**
 * The weekly smart-scale nudge on Home (owner request): once a reading is a week old, a
 * small card asks for this week's. Only for someone who has logged a reading before, so
 * nobody without a scale is asked.
 */
@Component({
  selector: 'df-scale-nudge',
  imports: [DfButtonComponent, DfCardComponent, CollapseToggleComponent],
  template: `
    @if (show()) {
      <df-card class="nudge">
        <div class="nudge__text">
          <div class="nudge__head">
            <h2 class="nudge__title">Time for a scale reading</h2>
            <df-collapse-toggle />
          </div>
          <p class="nudge__sub">Your last one was {{ daysAgo() }} days ago.</p>
        </div>
        <button dfButton type="button" variant="secondary" (click)="open()">Open Body</button>
      </df-card>
    }
  `,
  styles: `
    :host {
      display: block;
    }
    .nudge {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: space-between;
      gap: var(--space-3);
    }
    .nudge__head {
      display: flex;
      align-items: center;
      gap: var(--space-2);
    }
    .nudge__text {
      display: flex;
      flex: 1 1 12rem;
      flex-direction: column;
      gap: var(--space-1);
      min-width: 0;
    }
    .nudge__title {
      margin: 0;
      font-size: var(--text-lg);
    }
    .nudge__sub {
      margin: 0;
      color: var(--ink-muted);
      font-size: var(--text-sm);
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ScaleNudgeComponent {
  private readonly api = inject(ScaleApi);
  private readonly router = inject(Router);
  private readonly session = inject(SessionStore);

  readonly today = input.required<LogicalDate>();
  protected readonly show = signal(false);
  protected readonly daysAgo = signal(0);

  constructor() {
    // Guests have no readings; asking would only open the sign-in sheet.
    effect(() => {
      if (this.session.isAuthenticated()) void this.check(this.today());
    });
  }

  private async check(today: LogicalDate): Promise<void> {
    try {
      const last = (await firstValueFrom(this.api.list(1))).readings[0];
      if (!last) {
        this.show.set(false);
        return;
      }
      const days = Math.round((Date.parse(today) - Date.parse(last.date)) / 86_400_000);
      this.daysAgo.set(days);
      this.show.set(days >= 7);
    } catch {
      this.show.set(false);
    }
  }

  protected open(): void {
    void this.router.navigateByUrl('/body');
  }
}
