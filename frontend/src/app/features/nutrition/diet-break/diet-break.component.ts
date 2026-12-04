import { HttpClient } from '@angular/common/http';
import {
  ChangeDetectionStrategy,
  Component,
  effect,
  inject,
  output,
  signal,
  untracked,
} from '@angular/core';
import { firstValueFrom } from 'rxjs';

import { environment } from '../../../../environments/environment';
import { SessionStore } from '../../../core/auth/session.store';
import { DfButtonComponent } from '../../../shared/ui/df-button/df-button.component';
import { ToastService } from '../../../shared/ui/df-toast/toast.service';

/** Mirrors DietBreakService.Status. */
export interface DietBreakStatus {
  active: { startsOn: string; endsOn: string; maintenanceKcal: number } | null;
  cutWeeks: number;
  suggest: boolean;
  maintenanceKcal: number | null;
}

const MONTHS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];

/**
 * Diet breaks (owner request): after about 10 weeks of eating below your burn, the app
 * suggests two weeks at maintenance. One tap starts it; it ends by itself and the saved
 * cut budget comes back. While it runs, each day's budget is the maintenance figure.
 */
@Component({
  selector: 'df-diet-break',
  imports: [DfButtonComponent],
  template: `
    @if (status(); as s) {
      @if (s.active; as b) {
        <div class="diet-break diet-break--on" role="status">
          <p class="diet-break__text">
            <strong>Diet break until {{ dateLabel(b.endsOn) }}.</strong>
            Eat around maintenance, {{ b.maintenanceKcal.toLocaleString() }} kcal a day. Your cut
            budget comes back by itself after.
          </p>
          <div class="diet-break__actions">
            <button dfButton type="button" variant="ghost" [disabled]="busy()" (click)="end()">
              End the break early
            </button>
          </div>
        </div>
      } @else if (s.suggest && s.maintenanceKcal) {
        <div class="diet-break" role="status">
          <p class="diet-break__text">
            <strong>{{ s.cutWeeks }} weeks of cutting. Time for a diet break?</strong>
            Two weeks at maintenance ({{ s.maintenanceKcal.toLocaleString() }} kcal a day) helps you
            keep muscle and makes the rest of the cut easier to stick to.
          </p>
          <div class="diet-break__actions">
            <button dfButton type="button" variant="primary" [disabled]="busy()" (click)="start()">
              Start a 2-week break
            </button>
            <button dfButton type="button" variant="ghost" [disabled]="busy()" (click)="snooze()">
              Not now
            </button>
          </div>
        </div>
      }
    }
  `,
  styles: `
    :host {
      display: block;
    }
    .diet-break {
      display: flex;
      flex-direction: column;
      gap: var(--space-2);
      padding: var(--space-3);
      border-left: 3px solid var(--heat-2);
      border-radius: 6px;
      background: var(--surface-sunken);
    }
    .diet-break--on {
      border-left-color: var(--done);
    }
    .diet-break__text {
      margin: 0;
      color: var(--ink);
      font-size: var(--text-sm);
    }
    .diet-break__actions {
      display: flex;
      flex-wrap: wrap;
      gap: var(--space-2);
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DietBreakComponent {
  private readonly http = inject(HttpClient);
  private readonly toasts = inject(ToastService);
  private readonly session = inject(SessionStore);
  private readonly base = `${environment.apiBaseUrl}/diet-break`;

  /** A break started or ended: today's budget changed. Carries whether one is running. */
  readonly changed = output<boolean>();
  /** Whether a break is running, once known; the page hides the budget suggestion then. */
  readonly activeChange = output<boolean>();

  protected readonly status = signal<DietBreakStatus | null>(null);
  protected readonly busy = signal(false);

  constructor() {
    effect(() => {
      if (this.session.isAuthenticated()) untracked(() => void this.load());
    });
  }

  private async load(): Promise<void> {
    try {
      this.set(await firstValueFrom(this.http.get<DietBreakStatus>(this.base)));
    } catch {
      this.status.set(null);
    }
  }

  private set(s: DietBreakStatus): void {
    this.status.set(s);
    this.activeChange.emit(!!s.active);
  }

  protected start(): Promise<void> {
    return this.post('start', 'Diet break started: two weeks at maintenance.');
  }

  protected end(): Promise<void> {
    return this.post('end', 'Break ended. Your cut budget is back from tomorrow.');
  }

  protected snooze(): Promise<void> {
    return this.post('snooze', null);
  }

  private async post(action: 'start' | 'end' | 'snooze', message: string | null): Promise<void> {
    this.busy.set(true);
    try {
      const s = await firstValueFrom(this.http.post<DietBreakStatus>(`${this.base}/${action}`, {}));
      this.set(s);
      if (action !== 'snooze') this.changed.emit(!!s.active);
      if (message) this.toasts.show(message, { tone: 'earned' });
    } catch {
      this.toasts.show('That did not save. Check your connection and try again.', {
        tone: 'penalty',
      });
    } finally {
      this.busy.set(false);
    }
  }

  /** "17 Dec". */
  protected dateLabel(date: string): string {
    const [, m, d] = date.split('-').map(Number);
    return `${d} ${MONTHS[m - 1]}`;
  }
}
