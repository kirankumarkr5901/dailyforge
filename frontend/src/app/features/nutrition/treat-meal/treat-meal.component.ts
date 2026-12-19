import { HttpClient, HttpErrorResponse } from '@angular/common/http';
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
import { PointsFeedback } from '../../../core/points/points-feedback';
import { PointsEnvelope } from '../../../core/points/points.types';
import { DfButtonComponent } from '../../../shared/ui/df-button/df-button.component';
import { DfSheetComponent } from '../../../shared/ui/df-sheet/df-sheet.component';
import { ToastService } from '../../../shared/ui/df-toast/toast.service';

/** Mirrors TreatMealService.Status. */
export interface TreatMealStatus {
  state: 'NONE' | 'READY' | 'WAITING' | 'USED_TODAY';
  useBy: string | null;
  canPostpone: boolean;
  postponedHits: number;
  recentHits: number;
  price: number;
  extraKcal: number;
  enabled: boolean;
}

const MONTHS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];

/**
 * Treat meals (owner design 2026-12-19): earned by hitting protein and calories on 10 of
 * 14 days. Silent: only a small chip in the Nutrition header while one is ready, waiting
 * after a postpone, or used today. Tapping it opens a short sheet to use or postpone it.
 */
@Component({
  selector: 'df-treat-meal',
  imports: [DfButtonComponent, DfSheetComponent],
  template: `
    @if (status(); as s) {
      @if (s.state !== 'NONE') {
        <button
          type="button"
          class="treat-chip"
          [class.treat-chip--ready]="s.state === 'READY'"
          (click)="open.set(true)"
        >
          🍕 {{ chipText(s) }}
        </button>
        <df-sheet [open]="open()" (openChange)="open.set($event)" heading="Treat meal">
          <div class="treat">
            @switch (s.state) {
              @case ('READY') {
                <p class="treat__text">
                  You earned it: protein and calories on target 10 of the last 14 days. Use it by
                  {{ dateLabel(s.useBy) }}.
                </p>
                <p class="treat__text">
                  Today's budget grows by {{ s.extraKcal }} kcal. It costs {{ s.price }} points. The
                  meal still counts, so log it as usual.
                </p>
                <button
                  dfButton
                  type="button"
                  variant="primary"
                  [fullWidth]="true"
                  [disabled]="busy()"
                  (click)="use()"
                >
                  Use it today · {{ s.price }} pts
                </button>
                @if (s.canPostpone) {
                  <button
                    dfButton
                    type="button"
                    variant="ghost"
                    [disabled]="busy()"
                    (click)="postpone()"
                  >
                    Postpone a week
                  </button>
                  <p class="treat__fine">
                    Once only. Next week it unlocks after 5 days on target; fall short and it's
                    gone.
                  </p>
                }
              }
              @case ('WAITING') {
                <p class="treat__text">
                  Postponed. Hit protein and calories on 5 days by {{ dateLabel(s.useBy) }} to
                  unlock it: {{ s.postponedHits }} of 5 so far.
                </p>
              }
              @case ('USED_TODAY') {
                <p class="treat__text">
                  Today's budget has {{ s.extraKcal }} kcal extra for your treat meal. Enjoy it.
                </p>
                <button dfButton type="button" variant="ghost" [disabled]="busy()" (click)="undo()">
                  Undo, get the points back
                </button>
              }
            }
          </div>
        </df-sheet>
      }
    }
  `,
  styles: `
    :host {
      display: contents;
    }
    .treat-chip {
      display: inline-flex;
      align-items: center;
      min-height: 32px;
      padding: 0 var(--space-3);
      border: 1px solid var(--line);
      border-radius: var(--radius-pill);
      background: var(--surface-sunken);
      color: var(--ink-muted);
      font: inherit;
      font-size: var(--text-sm);
      font-weight: 600;
      cursor: pointer;
    }
    .treat-chip--ready {
      border-color: var(--heat-2);
      color: var(--ink);
    }
    .treat {
      display: flex;
      flex-direction: column;
      gap: var(--space-3);
    }
    .treat__text {
      margin: 0;
    }
    .treat__fine {
      margin: 0;
      color: var(--ink-muted);
      font-size: var(--text-xs);
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TreatMealComponent {
  private readonly http = inject(HttpClient);
  private readonly toasts = inject(ToastService);
  private readonly session = inject(SessionStore);
  private readonly feedback = inject(PointsFeedback);
  private readonly base = `${environment.apiBaseUrl}/treat-meal`;

  /** Today's budget changed: the page reloads the day. */
  readonly changed = output<void>();

  protected readonly status = signal<TreatMealStatus | null>(null);
  protected readonly open = signal(false);
  protected readonly busy = signal(false);

  constructor() {
    effect(() => {
      if (this.session.isAuthenticated()) untracked(() => void this.load());
    });
  }

  private async load(): Promise<void> {
    try {
      this.status.set(await firstValueFrom(this.http.get<TreatMealStatus>(this.base)));
    } catch {
      // Silent by design: no chip when it can't be read.
    }
  }

  protected chipText(s: TreatMealStatus): string {
    switch (s.state) {
      case 'READY':
        return 'Treat meal ready';
      case 'WAITING':
        return `Treat meal ${s.postponedHits}/5`;
      default:
        return 'Treat meal today';
    }
  }

  protected use(): Promise<void> {
    return this.spend('use');
  }

  protected undo(): Promise<void> {
    return this.spend('undo');
  }

  protected async postpone(): Promise<void> {
    if (this.busy()) return;
    this.busy.set(true);
    try {
      this.status.set(
        await firstValueFrom(this.http.post<TreatMealStatus>(`${this.base}/postpone`, {})),
      );
      this.open.set(false);
      this.toasts.show('Postponed a week. Hit your targets on 5 days to keep it.');
    } catch (e) {
      this.fail(e);
    } finally {
      this.busy.set(false);
    }
  }

  /** The points toast says what happened; no second toast on top of it. */
  private async spend(action: 'use' | 'undo'): Promise<void> {
    if (this.busy()) return;
    this.busy.set(true);
    try {
      const r = await firstValueFrom(
        this.http.post<{ status: TreatMealStatus; points: PointsEnvelope }>(
          `${this.base}/${action}`,
          {},
        ),
      );
      this.status.set(r.status);
      this.open.set(false);
      this.feedback.apply(r.points);
      this.changed.emit();
    } catch (e) {
      this.fail(e);
    } finally {
      this.busy.set(false);
    }
  }

  private fail(e: unknown): void {
    const message =
      e instanceof HttpErrorResponse && typeof e.error?.message === 'string'
        ? e.error.message
        : 'That did not go through. Try again.';
    this.toasts.show(message, { tone: 'penalty' });
  }

  protected dateLabel(date: string | null): string {
    if (!date) return '';
    const [, m, d] = date.split('-').map(Number);
    return `${d} ${MONTHS[m - 1]}`;
  }
}
