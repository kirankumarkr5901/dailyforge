import { Injectable, computed, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';

import { HomeApi } from '../../../core/home/home.api';
import { monthsAgoStart } from '../../../core/time/calendar-grid';
import { LogicalDate } from '../../../core/time/logical-date';
import { WorkoutsApi } from '../../../core/workouts/workouts.api';
import { WorkoutPlan, WorkoutSession } from '../../../core/workouts/workouts.types';
import { ToastService } from '../../../shared/ui/df-toast/toast.service';

/** Where a plan day picked by hand is remembered, for the date it was picked on. */
const DAY_PICK_KEY = 'dailyforge.workout-day-pick';

/**
 * The Workouts page's day (provided by the page, one per visit): the plans, which date
 * and plan day are showing, that day's session, and the history calendar's marked days,
 * with how each of them loads. The page component re-exposes these signals under the
 * same names, so its template reads them directly.
 */
@Injectable()
export class WorkoutDayStore {
  private readonly api = inject(WorkoutsApi);
  private readonly homeApi = inject(HomeApi);
  private readonly toasts = inject(ToastService);

  readonly loading = signal(true);
  readonly error = signal<string | null>(null);
  readonly plans = signal<WorkoutPlan[]>([]);
  readonly todayDate = signal<LogicalDate | null>(null);
  readonly viewedDate = signal<LogicalDate | null>(null);
  readonly selectedPlanId = signal<string | null>(null);
  readonly selectedDayIndex = signal<number>(1);
  readonly workoutSession = signal<WorkoutSession | null>(null);
  /** Days with a logged workout and their workout points, for the history calendar. */
  readonly workoutDates = signal<ReadonlyMap<LogicalDate, number>>(new Map());

  readonly selectedPlan = computed(() => this.plans().find((p) => p.id === this.selectedPlanId()) ?? null);

  async loadWorkoutDates(today: LogicalDate): Promise<void> {
    try {
      const summaries = await firstValueFrom(
        this.homeApi.heatmap(monthsAgoStart(today, 11), today),
      );
      // The day's workout points stand in for "how much was logged" — they scale with
      // the sets actually done, and they are exactly what the day sheet then itemises,
      // so the shade and the sheet can never tell different stories.
      this.workoutDates.set(
        new Map(
          summaries
            .filter((s) => s.hasWorkout)
            .map((s) => [s.date, s.pointsByCategory.WORKOUT ?? 0]),
        ),
      );
    } catch {
      // The calendar just shows nothing marked; the rest of the page still works.
    }
  }

  async loadAll(): Promise<void> {
    this.loading.set(true);
    this.error.set(null);
    try {
      const plans = await firstValueFrom(this.api.plans());
      this.plans.set(plans);
      const active = plans.find((p) => p.isActive) ?? plans[0] ?? null;
      this.selectedPlanId.set(active?.id ?? null);
      await this.resolveDay(this.viewedDate() ?? undefined);
      await this.refreshSession();
      if (this.todayDate()) {
        void this.loadWorkoutDates(this.todayDate()!);
      }
    } catch {
      this.error.set('Could not load your workouts. Check your connection and try again.');
    } finally {
      this.loading.set(false);
    }
  }

  async refreshSession(date?: LogicalDate): Promise<void> {
    const plan = this.selectedPlan();
    try {
      const session = await firstValueFrom(
        this.api.session(
          date ?? this.viewedDate() ?? '',
          plan?.id ?? null,
          plan ? this.selectedDayIndex() : null,
        ),
      );
      this.workoutSession.set(session);
      if (this.todayDate() === null) {
        this.todayDate.set(session.date);
      }
      this.viewedDate.set(session.date);
    } catch {
      this.toasts.show('Could not load this session. Check your connection.', { tone: 'penalty' });
    }
  }

  /**
   * Deload this week: every target on the board halves. The board is reloaded rather
   * than patched, since the server owns the halving and the auto-complete that follows it.
   */
  async setDeload(on: boolean): Promise<void> {
    const session = this.workoutSession();
    if (!session) {
      return;
    }
    this.workoutSession.set({ ...session, deload: on });
    try {
      await firstValueFrom(this.api.setDeload(session.date, on));
      await this.refreshSession();
    } catch {
      this.workoutSession.set({ ...session, deload: !on });
      this.toasts.show('That did not save. Check your connection and try again.');
    }
  }

  /**
   * Which plan day to show (owner request): a day picked by hand stays picked for that
   * date; otherwise the server's suggestion, the day trained that date or the one after
   * the last day trained. Rest days have no logs, so they never move it.
   */
  async resolveDay(date?: LogicalDate): Promise<void> {
    const plan = this.selectedPlan();
    if (!plan) return;
    try {
      const suggestion = await firstValueFrom(this.api.suggestedDay(plan.id, date));
      const pick = this.readDayPick();
      const day =
        pick && pick.planId === plan.id && pick.date === suggestion.date
          ? pick.dayIndex
          : suggestion.dayIndex;
      // The Spare day (0) is only ever picked by hand, never suggested.
      this.selectedDayIndex.set(day === 0 ? 0 : Math.min(Math.max(1, day), plan.dayCount));
    } catch {
      // No suggestion (offline): keep whatever day is showing.
    }
  }

  private readDayPick(): { date: LogicalDate; planId: string; dayIndex: number } | null {
    try {
      const raw = localStorage.getItem(DAY_PICK_KEY);
      return raw ? JSON.parse(raw) : null;
    } catch {
      return null;
    }
  }

  saveDayPick(dayIndex: number): void {
    const date = this.viewedDate();
    const planId = this.selectedPlanId();
    if (!date || !planId) return;
    try {
      localStorage.setItem(DAY_PICK_KEY, JSON.stringify({ date, planId, dayIndex }));
    } catch {
      // Storage blocked: the pick still holds for this visit.
    }
  }
}
