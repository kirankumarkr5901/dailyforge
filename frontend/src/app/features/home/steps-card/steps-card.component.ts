import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  signal,
  untracked,
} from '@angular/core';
import { FormsModule } from '@angular/forms';
import { firstValueFrom } from 'rxjs';

import { StepsApi } from '../../../core/activity/steps.api';
import { SessionStore } from '../../../core/auth/session.store';
import { PointsStore } from '../../../core/points/points.store';
import { LogicalDate } from '../../../core/time/logical-date';
import { DfButtonComponent } from '../../../shared/ui/df-button/df-button.component';
import { DfCardComponent } from '../../../shared/ui/df-card/df-card.component';
import { DfDateStepperComponent } from '../../../shared/ui/df-date-stepper/df-date-stepper.component';
import { ToastService } from '../../../shared/ui/df-toast/toast.service';

/** From this time of the phone's clock, the card asks for today's steps (owner request). */
const NIGHT_MINUTES = 23 * 60 + 30;

/**
 * Daily steps on Home, next to Water (owner request): type the count from the phone's own
 * step counter and save. A missed day can be picked and filled in; today and yesterday earn
 * the target's points, older days are kept for the daily burn only. Reaching the target pays once a day; the steps also
 * feed the daily burn behind the calorie suggestion. From 11:30 pm, with nothing entered
 * yet, it asks for today's.
 */
@Component({
  selector: 'df-steps-card',
  imports: [FormsModule, DfButtonComponent, DfCardComponent, DfDateStepperComponent],
  templateUrl: './steps-card.component.html',
  styleUrl: './steps-card.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class StepsCardComponent {
  private readonly api = inject(StepsApi);
  private readonly points = inject(PointsStore);
  private readonly toasts = inject(ToastService);
  private readonly session = inject(SessionStore);

  /** The day shown: today, or a missed day being filled in (owner request). */
  protected readonly date = signal<LogicalDate | null>(null);
  protected readonly today = signal<LogicalDate | null>(null);
  /** Today and yesterday earn the target's points; older days are saved without. */
  protected readonly earnsPoints = signal(true);
  protected readonly steps = signal(0);
  protected readonly target = signal(8000);
  protected readonly draft = signal<number | null>(null);
  protected readonly busy = signal(false);

  protected readonly percent = computed(() =>
    this.target() ? Math.min(100, (this.steps() / this.target()) * 100) : 0,
  );
  protected readonly reached = computed(() => this.steps() >= this.target());

  /** The phone's minutes past midnight, checked each minute for the night nudge. */
  private readonly minutes = signal(nowMinutes());
  protected readonly nudge = computed(
    () =>
      this.date() !== null &&
      this.date() === this.today() &&
      this.steps() === 0 &&
      this.minutes() >= NIGHT_MINUTES,
  );

  constructor() {
    const timer = setInterval(() => this.minutes.set(nowMinutes()), 60_000);
    inject(DestroyRef).onDestroy(() => clearInterval(timer));
    effect(() => {
      if (this.session.isAuthenticated()) untracked(() => void this.load());
    });
  }

  private async load(date?: LogicalDate): Promise<void> {
    try {
      const day = await firstValueFrom(this.api.get(date));
      if (!date) this.today.set(day.date);
      this.date.set(day.date);
      this.steps.set(day.steps);
      this.target.set(day.target);
      this.earnsPoints.set(day.earnsPoints);
      this.draft.set(null);
    } catch {
      // Home works without it.
    }
  }

  /** Another day, to fill in one that was missed. */
  protected pick(date: LogicalDate): void {
    if (date === this.date()) return;
    void this.load(date);
  }

  protected format(n: number): string {
    return n.toLocaleString();
  }

  protected saveDraft(): void {
    const n = this.draft();
    if (n === null || Number.isNaN(n)) return;
    void this.save(Math.round(n));
  }

  private async save(count: number): Promise<void> {
    const date = this.date();
    if (!date || this.busy()) return;
    if (count < 0 || count > 100_000) {
      this.toasts.show('Steps go from 0 to 100,000.', { tone: 'penalty' });
      return;
    }
    this.busy.set(true);
    try {
      const result = await firstValueFrom(this.api.set(date, count));
      this.steps.set(result.day.steps);
      this.target.set(result.day.target);
      this.earnsPoints.set(result.day.earnsPoints);
      this.draft.set(null);
      this.points.applyEnvelope(result.points);
      const delta = result.points.delta;
      this.toasts.show(
        delta > 0
          ? `Steps target hit! +${delta} pts`
          : delta < 0
            ? `Back under the steps target. ${delta} pts`
            : 'Steps saved.',
        { tone: delta < 0 ? 'penalty' : 'earned', heatStep: delta > 0 ? 1 : undefined },
      );
    } catch {
      this.toasts.show('That did not save. Check your connection and try again.', {
        tone: 'penalty',
      });
    } finally {
      this.busy.set(false);
    }
  }
}

function nowMinutes(): number {
  const d = new Date();
  return d.getHours() * 60 + d.getMinutes();
}
