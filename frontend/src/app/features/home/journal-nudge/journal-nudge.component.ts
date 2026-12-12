import { HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, effect, inject, input, signal } from '@angular/core';
import { Router } from '@angular/router';
import { firstValueFrom } from 'rxjs';

import { JournalApi } from '../../../core/journal/journal.api';
import { LogicalDate } from '../../../core/time/logical-date';
import { DfButtonComponent } from '../../../shared/ui/df-button/df-button.component';
import { DfCardComponent } from '../../../shared/ui/df-card/df-card.component';
import { CollapseToggleComponent } from '../../../shared/ui/df-collapsible/collapse-toggle.component';

/** From this hour of the phone's clock, Home asks for today's entry. */
const EVENING_HOUR = 18;

/**
 * The evening nudge on Home (owner request): from 6 pm, while today has no journal entry
 * that earned its points, a small card links to the journal. It never shows the entry.
 */
@Component({
  selector: 'df-journal-nudge',
  imports: [DfButtonComponent, DfCardComponent, CollapseToggleComponent],
  template: `
    @if (show()) {
      <df-card class="nudge">
        <div class="nudge__text">
          <div class="nudge__head">
            <h2 class="nudge__title">Write today's entry</h2>
            <df-collapse-toggle />
          </div>
          <p class="nudge__sub">A few lines on your day. Earns points tonight or tomorrow.</p>
        </div>
        <button dfButton type="button" variant="primary" (click)="open()">Open journal</button>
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
export class JournalNudgeComponent {
  private readonly api = inject(JournalApi);
  private readonly router = inject(Router);

  readonly today = input.required<LogicalDate>();
  protected readonly show = signal(false);

  constructor() {
    effect(() => void this.check(this.today()));
  }

  private async check(today: LogicalDate): Promise<void> {
    // The hour is only a "is it evening yet" hint, so the phone's own clock is right here.
    if (new Date().getHours() < EVENING_HOUR) {
      this.show.set(false);
      return;
    }
    try {
      const entry = await firstValueFrom(this.api.get(today));
      this.show.set(!entry.earned);
    } catch (e) {
      this.show.set(e instanceof HttpErrorResponse && e.status === 404);
    }
  }

  protected open(): void {
    void this.router.navigateByUrl('/journal');
  }
}
