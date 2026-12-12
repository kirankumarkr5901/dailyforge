import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  input,
  signal,
  untracked,
} from '@angular/core';
import { firstValueFrom } from 'rxjs';

import { HomeApi } from '../../../core/home/home.api';
import { WeekReview, WeeklyCoachReview } from '../../../core/home/home.types';
import { AiStatusService } from '../../../core/ai/ai-status.service';
import { LogicalDate } from '../../../core/time/logical-date';
import { DfCardComponent } from '../../../shared/ui/df-card/df-card.component';
import { CollapseToggleComponent } from '../../../shared/ui/df-collapsible/collapse-toggle.component';
import { SessionStore } from '../../../core/auth/session.store';
import { round2 } from '../../../core/format/decimals';

function utcDay(date: LogicalDate): Date {
  const [y, m, d] = date.split('-').map(Number);
  return new Date(Date.UTC(y, m - 1, d));
}

/** Sunday from this hour, the week as it finishes (owner request). */
const SUNDAY_FROM_HOUR = 18;
/** Monday until this hour, the week just gone (owner request). */
const MONDAY_UNTIL_HOUR = 12;

/**
 * The weekly review, shown on Home from Sunday 6 pm (this week, as it finishes) to
 * Monday noon (last week, looking back), and hidden the rest of the week (owner request). Plain numbers, no chart:
 * a handful of facts reads faster on a phone than any plot of them.
 */
@Component({
  selector: 'df-week-review',
  imports: [DfCardComponent, CollapseToggleComponent],
  templateUrl: './week-review.component.html',
  styleUrl: './week-review.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class WeekReviewComponent {
  private readonly api = inject(HomeApi);
  protected readonly session = inject(SessionStore);

  /** Today, in the user's own time zone. */
  readonly today = input.required<LogicalDate>();

  private readonly ai = inject(AiStatusService);

  protected readonly review = signal<WeekReview | null>(null);
  /** The AI coach's words on the week, under the numbers. */
  protected readonly coach = signal<WeeklyCoachReview | null>(null);

  /**
   * The phone's hour, checked each minute so the review comes and goes on time while Home
   * stays open. The hour is only a "which part of the day" hint, as for the journal nudge.
   */
  private readonly hour = signal(new Date().getHours());

  /** Sunday evening reviews this week; Monday morning reviews last week; otherwise nothing. */
  private readonly target = computed<{ date: LogicalDate; title: string } | null>(() => {
    const d = utcDay(this.today());
    const dow = d.getUTCDay();
    const hour = this.hour();
    if (dow === 0 && hour >= SUNDAY_FROM_HOUR) return { date: this.today(), title: 'This week' };
    if (dow === 1 && hour < MONDAY_UNTIL_HOUR) {
      d.setUTCDate(d.getUTCDate() - 7);
      return { date: d.toISOString().slice(0, 10) as LogicalDate, title: 'Last week' };
    }
    return null;
  });

  protected readonly title = computed(() => this.target()?.title ?? '');

  constructor() {
    const timer = setInterval(() => this.hour.set(new Date().getHours()), 60_000);
    inject(DestroyRef).onDestroy(() => clearInterval(timer));
    effect(() => {
      const target = this.target();
      untracked(() => void this.load(target?.date ?? null));
    });
  }

  private async load(date: LogicalDate | null): Promise<void> {
    this.review.set(null);
    this.coach.set(null);
    if (!date) return;
    try {
      this.review.set(await firstValueFrom(this.api.week(date)));
    } catch {
      // A review is a nice-to-have; Home works without it.
      return;
    }
    if (await this.ai.load()) {
      try {
        this.coach.set(await firstValueFrom(this.api.coach(date)));
      } catch {
        // The numbers stand on their own.
      }
    }
  }

  protected range(r: WeekReview): string {
    const fmt = (s: LogicalDate) =>
      utcDay(s).toLocaleDateString(undefined, { day: 'numeric', month: 'short', timeZone: 'UTC' });
    return `${fmt(r.weekStart)} – ${fmt(r.weekEnd)}`;
  }

  protected weight(r: WeekReview): string {
    if (r.weightChangeKg === null) return '—';
    const v = round2(r.weightChangeKg);
    return `${v > 0 ? '+' : ''}${v} kg`;
  }
}
