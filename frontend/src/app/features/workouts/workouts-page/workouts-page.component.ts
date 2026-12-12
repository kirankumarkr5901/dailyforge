import { HttpErrorResponse } from '@angular/common/http';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { firstValueFrom } from 'rxjs';
import { LucideAngularModule, Plus, Settings2, Target, TimerReset } from 'lucide-angular';
import { WorkoutCoachComponent } from '../workout-coach/workout-coach.component';
import { muscleLabel } from '../muscle-groups';
import { ExerciseMeasure } from '../../../core/workouts/measure';
import { AiStatusService } from '../../../core/ai/ai-status.service';

import { AuthSheetService } from '../../../core/auth/auth-sheet.service';
import { PendingActionService } from '../../../core/auth/pending-action.service';
import { SessionStore } from '../../../core/auth/session.store';
import { SyncStore } from '../../../core/sync/sync.store';
import { HomeApi } from '../../../core/home/home.api';
import { PointsStore } from '../../../core/points/points.store';
import { Celebration, PointsCategory } from '../../../core/points/points.types';
import { monthsAgoStart } from '../../../core/time/calendar-grid';
import { LogicalDate } from '../../../core/time/logical-date';
import { WorkoutsApi } from '../../../core/workouts/workouts.api';
import {
  Equipment,
  Exercise,
  ExerciseBoardEntry,
  SetWriteResponse,
  SkipReason,
  WorkoutPlan,
  WorkoutSession,
  WorkoutSet,
} from '../../../core/workouts/workouts.types';
import { SwapExerciseSheetComponent } from '../swap-exercise-sheet/swap-exercise-sheet.component';
import { SupersetChoice, SupersetSheetComponent } from '../superset-sheet/superset-sheet.component';
import { SessionSummaryComponent } from '../session-summary/session-summary.component';
import { DfSheetComponent } from '../../../shared/ui/df-sheet/df-sheet.component';
import { DayDetailSheetComponent } from '../../../shared/day-detail-sheet/day-detail-sheet.component';
import { DfButtonComponent } from '../../../shared/ui/df-button/df-button.component';
import { DfDateStepperComponent } from '../../../shared/ui/df-date-stepper/df-date-stepper.component';
import { DfEmptyStateComponent } from '../../../shared/ui/df-empty-state/df-empty-state.component';
import {
  DfSelectComponent,
  DfSelectOption,
} from '../../../shared/ui/df-select/df-select.component';
import { DfSwitchComponent } from '../../../shared/ui/df-switch/df-switch.component';
import { DfSkeletonComponent } from '../../../shared/ui/df-skeleton/df-skeleton.component';
import { DfCardComponent } from '../../../shared/ui/df-card/df-card.component';
import { DfCelebrationComponent } from '../../../shared/ui/df-celebration/df-celebration.component';
import { DfMonthCalendarComponent } from '../../../shared/ui/df-month-calendar/df-month-calendar.component';
import { ToastService } from '../../../shared/ui/df-toast/toast.service';
import { ExerciseCardComponent } from '../exercise-card/exercise-card.component';
import { WarmupStep, warmupFor } from '../warmup';
import {
  ExerciseEditSheetComponent,
  ExerciseEditTarget,
} from '../exercise-edit-sheet/exercise-edit-sheet.component';
import { ExerciseHistorySheetComponent } from '../exercise-history-sheet/exercise-history-sheet.component';
import { ExercisePickerSheetComponent } from '../exercise-picker-sheet/exercise-picker-sheet.component';
import { LogSetSheetComponent } from '../log-set-sheet/log-set-sheet.component';
import { PlanManagerSheetComponent } from '../plan-manager-sheet/plan-manager-sheet.component';
import {
  ExerciseTargetsSheetComponent,
  TargetsContext,
} from '../exercise-targets-sheet/exercise-targets-sheet.component';
import { RestTimerComponent } from '../rest-timer/rest-timer.component';
import { RestTimerService } from '../rest-timer/rest-timer.service';
import { GymWeekComponent } from '../gym-week/gym-week.component';
import { MysteryCardComponent } from '../mystery-card/mystery-card.component';
import { CoachService } from '../../../core/coach/coach.service';
import { RouletteCardComponent } from '../roulette-card/roulette-card.component';
import {
  PendingSet,
  WorkoutOutboxService,
  isOffline,
} from '../../../core/workouts/workout-outbox.service';

/** Where an exercise has got to today. */
type ExerciseStatus = 'todo' | 'in-progress' | 'done';

/**
 * Sets logged says the work started; only an explicit mark says it finished. No set
 * count can stand in for that — three sets is a full job for one lift and a warm-up for
 * another.
 */
function statusOf(entry: ExerciseBoardEntry): ExerciseStatus {
  if (entry.completedAt) {
    return 'done';
  }
  return entry.sets.length > 0 ? 'in-progress' : 'todo';
}

/** A superset's second exercise moves up to sit right after its partner (within one list). */
function keepPairsTogether(list: ExerciseBoardEntry[]): ExerciseBoardEntry[] {
  const out: ExerciseBoardEntry[] = [];
  const placed = new Set<string>();
  for (const e of list) {
    if (placed.has(e.exerciseId)) continue;
    out.push(e);
    placed.add(e.exerciseId);
    const partner = e.supersetPartnerId ? list.find((p) => p.exerciseId === e.supersetPartnerId) : undefined;
    if (partner && !placed.has(partner.exerciseId)) {
      out.push(partner);
      placed.add(partner.exerciseId);
    }
  }
  return out;
}

/** In progress first, then what is left, then what is finished. */
const RANK: Record<ExerciseStatus, number> = { 'in-progress': 0, todo: 1, done: 2 };

/**
 * The workout tracker (spec §8.3): a date, a plan day, and every exercise scheduled
 * for it as a log card. The board's own data decides everything shown — PRs, sets,
 * completion — this component only renders it and issues the writes.
 */
/** Where a plan day picked by hand is remembered, for the date it was picked on. */
const DAY_PICK_KEY = 'dailyforge.workout-day-pick';

/** The warm-up before the first set: 8 minutes, as the plans ask. */
const WARMUP_SECONDS = 8 * 60;
/** Moving to the next station and setting it up, once per exercise. */
const CHANGEOVER_SECONDS = 90;

/**
 * How long one set takes to do: about 4 s a rep plus 10 s to get set, the held time for a
 * timed set, and twice that when the note says it's done per side, leg or arm.
 */
function workSeconds(e: ExerciseBoardEntry): number {
  const low = e.targetReps ?? 10;
  const amount = e.targetRepsMax ? (low + e.targetRepsMax) / 2 : low;
  const sides = /per (side|leg|arm)/i.test(e.notes ?? '') ? 2 : 1;
  switch (e.measure) {
    case 'TIME':
      return amount * sides + 10;
    case 'DISTANCE':
      return 45;
    default:
      return Math.max(20, amount * 4) * sides + 10;
  }
}

@Component({
  selector: 'df-workouts-page',
  imports: [
    GymWeekComponent,
    MysteryCardComponent,
    RouletteCardComponent,
    WorkoutCoachComponent,
    FormsModule,
    LucideAngularModule,
    DayDetailSheetComponent,
    DfButtonComponent,
    DfCardComponent,
    DfCelebrationComponent,
    DfDateStepperComponent,
    DfEmptyStateComponent,
    DfMonthCalendarComponent,
    DfSelectComponent,
    DfSkeletonComponent,
    ExerciseCardComponent,
    ExerciseEditSheetComponent,
    ExerciseHistorySheetComponent,
    ExercisePickerSheetComponent,
    LogSetSheetComponent,
    PlanManagerSheetComponent,
    ExerciseTargetsSheetComponent,
    DfSwitchComponent,
    RestTimerComponent,
    SwapExerciseSheetComponent,
    SupersetSheetComponent,
    SessionSummaryComponent,
    DfSheetComponent,
  ],
  templateUrl: './workouts-page.component.html',
  styleUrl: './workouts-page.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class WorkoutsPageComponent {
  private readonly api = inject(WorkoutsApi);
  private readonly homeApi = inject(HomeApi);
  private readonly points = inject(PointsStore);
  private readonly toasts = inject(ToastService);
  protected readonly restTimer = inject(RestTimerService);
  private readonly pendingAction = inject(PendingActionService);

  private readonly sync = inject(SyncStore);
  protected readonly ai = inject(AiStatusService);
  protected readonly session = inject(SessionStore);
  protected readonly authSheet = inject(AuthSheetService);

  protected readonly plusIcon = Plus;
  protected readonly settingsIcon = Settings2;
  protected readonly timerIcon = TimerReset;
  protected readonly targetIcon = Target;
  protected readonly muscleLabel = muscleLabel;
  /** Templates cannot call the global String() directly. */
  protected readonly String = String;

  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);
  protected readonly plans = signal<WorkoutPlan[]>([]);
  protected readonly targetsContext = signal<TargetsContext | null>(null);
  private readonly outbox = inject(WorkoutOutboxService);

  /** Labels of this exercise's sets waiting on the phone for the day on screen. */
  protected pendingFor(exerciseId: string): string[] {
    const date = this.viewedDate();
    return this.outbox
      .pending()
      .filter(
        (p): p is PendingSet =>
          p.kind === 'set' && p.payload.exerciseId === exerciseId && p.payload.date === date,
      )
      .map((p) => p.label);
  }

  /** No signal: the sets wait on the phone. The rest timer still starts. */
  /** The card whose "Same again" is saving. */
  protected readonly sameAgainBusy = signal<string | null>(null);

  /** Logs today's last set of this exercise once more, without the sheet. */
  protected async sameAgain(entry: ExerciseBoardEntry): Promise<void> {
    const last = entry.sets[entry.sets.length - 1];
    const date = this.viewedDate();
    if (!last || !date || this.sameAgainBusy()) return;
    this.sameAgainBusy.set(entry.exerciseId);
    this.editingSet.set(null);
    // The saved/queued handlers read which exercise was logged from here.
    this.logSheetContext.set({ id: entry.exerciseId, name: entry.name, equipment: entry.equipment, measure: entry.measure });
    const bodyweight = entry.equipment === 'BODYWEIGHT';
    const clientId = this.outbox.newId();
    const payload = {
      date,
      exerciseId: entry.exerciseId,
      planId: this.selectedPlan()?.id ?? null,
      dayIndex: this.selectedPlan() ? this.selectedDayIndex() : null,
      enteredWeight: bodyweight ? undefined : last.enteredWeight,
      weightMode: last.weightMode,
      addedWeight: bodyweight ? (last.addedWeight ?? 0) : undefined,
      reps: last.reps,
      clientId,
      inclinePct: last.inclinePct ?? null,
      speedKmh: last.speedKmh ?? null,
      distanceKm: last.distanceKm ?? null,
    };
    try {
      const response = await firstValueFrom(this.api.logSet(payload));
      await this.onSetSaved([response]);
    } catch (error) {
      if (isOffline(error)) {
        this.outbox.enqueue({ kind: 'set', clientId, payload, label: `${entry.name}: same as last set` });
        this.onSetsQueued(1);
      } else {
        this.logSheetContext.set(null);
        this.toasts.show(this.serverMessage(error) ?? 'That did not save. Try again.', { tone: 'penalty' });
      }
    } finally {
      this.sameAgainBusy.set(null);
    }
  }

  /**
   * The warm-up ramp goes on the day's first weighted lift, in plan order (the plan doc:
   * "2–3 lighter sets on the first lift"). Not on a freeform session or the Spare day.
   */
  protected readonly warmupExerciseId = computed(() => {
    const session = this.workoutSession();
    const plan = this.selectedPlan();
    if (!session?.planId || !plan || !session.dayIndex) return null;
    const order = new Map(
      plan.exercises.filter((e) => e.dayIndex === session.dayIndex).map((e) => [e.id, e.sortOrder] as const),
    );
    const first = session.exercises
      .filter((e) => e.planExerciseId && order.has(e.planExerciseId) && e.equipment !== 'BODYWEIGHT' && !e.skipped)
      .sort((a, b) => order.get(a.planExerciseId!)! - order.get(b.planExerciseId!)!)[0];
    return first?.exerciseId ?? null;
  });

  protected warmupFor(entry: ExerciseBoardEntry): WarmupStep[] | null {
    return entry.exerciseId === this.warmupExerciseId() ? warmupFor(entry) : null;
  }

  /** Ticked warm-up steps, per session and exercise; kept on this phone only. */
  private readonly warmupTicks = signal<Record<string, number[]>>(loadWarmupTicks());

  protected warmupDone(entry: ExerciseBoardEntry): number[] {
    return this.warmupTicks()[`${this.workoutSession()?.id}:${entry.exerciseId}`] ?? [];
  }

  protected toggleWarmup(entry: ExerciseBoardEntry, step: number): void {
    const key = `${this.workoutSession()?.id}:${entry.exerciseId}`;
    this.warmupTicks.update((all) => {
      const now = all[key] ?? [];
      const next = { ...all, [key]: now.includes(step) ? now.filter((i) => i !== step) : [...now, step] };
      try {
        localStorage.setItem('dailyforge.warmups', JSON.stringify(next));
      } catch {
        // Ticks are a convenience; without storage they last until the page reloads.
      }
      return next;
    });
  }

  protected onSetsQueued(count: number): void {
    const entry = this.workoutSession()?.exercises.find(
      (e) => e.exerciseId === this.logSheetContext()?.id,
    );
    this.closeLogSheet();
    this.restTimer.start(typeof entry?.restSeconds === 'number' ? entry.restSeconds : undefined);
    this.toasts.show(
      count === 1
        ? 'No signal. Saved on this phone; it sends when you are back online.'
        : `No signal. ${count} sets saved on this phone; they send when you are back online.`,
    );
  }
  protected readonly todayDate = signal<LogicalDate | null>(null);
  protected readonly viewedDate = signal<LogicalDate | null>(null);
  protected readonly selectedPlanId = signal<string | null>(null);
  protected readonly selectedDayIndex = signal<number>(1);
  protected readonly workoutSession = signal<WorkoutSession | null>(null);
  /** Lifts on today's board with no gain in 4 weeks; two or more offer a deload week. */
  protected readonly stalledNames = computed(() =>
    (this.workoutSession()?.exercises ?? []).filter((e) => e.stalled).map((e) => e.name),
  );

  protected readonly planManagerOpen = signal(false);
  protected readonly pickerOpen = signal(false);
  protected readonly logSheetOpen = signal(false);
  protected readonly logSheetContext = signal<{
    id: string;
    name: string;
    equipment: Equipment;
    measure?: ExerciseMeasure;
  } | null>(null);
  protected readonly editingSet = signal<WorkoutSet | null>(null);
  /** What the log sheet is pre-filled from when logging fresh — see openLogSheetForCard. */
  protected readonly lastSetForSheet = signal<WorkoutSet | null>(null);
  protected readonly celebrationTrigger = signal(0);
  protected readonly prTrigger = signal(0);
  private readonly coach = inject(CoachService);
  /** The exercise whose edit sheet is open, or null when none is. */
  protected readonly editingExercise = signal<ExerciseEditTarget | null>(null);
  protected readonly historySheetOpen = signal(false);
  protected readonly historyContext = signal<{
    id: string;
    name: string;
    equipment: Equipment;
    measure?: ExerciseMeasure;
  } | null>(null);
  /** null means "every muscle group" — the default, unfiltered view. */
  protected readonly muscleFilter = signal<string | null>(null);

  protected readonly selectedPlan = computed(
    () => this.plans().find((p) => p.id === this.selectedPlanId()) ?? null,
  );

  protected readonly dayOptions = computed<readonly DfSelectOption[]>(() => {
    const plan = this.selectedPlan();
    if (!plan) {
      return [];
    }
    // Spare (day 0) last (owner request): the plan's extras, logged like any day but
    // never a plan day, so it doesn't move the rotation.
    return [
      ...plan.dayLabels.map((label, i) => ({ value: String(i + 1), label })),
      { value: '0', label: 'Spare' },
    ];
  });

  protected readonly planOptions = computed<readonly DfSelectOption[]>(() =>
    this.plans().map((p) => ({ value: p.id, label: p.name })),
  );

  /**
   * How much of the day is done: exercises with at least one set logged, out of every
   * exercise scheduled. Counted per exercise rather than per set because the plan names
   * exercises, not set totals — "4 of 6 exercises" is a fact, "12 of ? sets" is not.
   */
  protected readonly dayProgress = computed(() => {
    const exercises = this.workoutSession()?.exercises ?? [];
    // Finished, not merely started: the bar answers "how much of today is behind me",
    // and an exercise you are one set into is not behind you.
    const done = exercises.filter((e) => statusOf(e) === 'done').length;
    const percent = exercises.length ? (done / exercises.length) * 100 : 0;
    return { done, total: exercises.length, percent, percentLabel: `${Math.round(percent)}%` };
  });

  /**
   * How long the day's lifting takes, the Cut Block way: each set is about 40 seconds of
   * work plus that exercise's rest (its own rest time, or the default). An exercise with
   * no target sets counts as 3. "Left" counts only the sets not yet logged on exercises
   * not yet finished, and "done by" appears only while looking at today.
   */
  protected readonly timeEstimate = computed(() => {
    const exercises = this.workoutSession()?.exercises ?? [];
    if (exercises.length === 0) {
      return null;
    }
    const defaultRest = this.restTimer.defaultSeconds();
    const rest = (e: ExerciseBoardEntry) =>
      typeof e.restSeconds === 'number' ? e.restSeconds : defaultRest;
    const planned = (e: ExerciseBoardEntry) => e.targetSets ?? 3;
    // The whole session, not just the rests (owner request): each set's own time, the rests
    // between sets, changing stations after each exercise, and the warm-up once.
    const exerciseSeconds = (e: ExerciseBoardEntry, sets: number) =>
      sets <= 0 ? 0 : sets * workSeconds(e) + (sets - 1) * rest(e) + CHANGEOVER_SECONDS;
    const started = exercises.some((e) => e.sets.length > 0 || e.completedAt);
    const total =
      WARMUP_SECONDS + exercises.reduce((sum, e) => sum + exerciseSeconds(e, planned(e)), 0);
    const left =
      (started ? 0 : WARMUP_SECONDS) +
      exercises
        .filter((e) => !e.completedAt)
        .reduce((sum, e) => sum + exerciseSeconds(e, Math.max(0, planned(e) - e.sets.length)), 0);
    const minutes = (s: number) => Math.max(1, Math.round(s / 60));
    let doneBy: string | null = null;
    if (left > 0 && this.viewedDate() !== null && this.viewedDate() === this.todayDate()) {
      const end = new Date(Date.now() + left * 1000);
      doneBy = end.toLocaleTimeString([], { hour: 'numeric', minute: '2-digit' });
    }
    return { totalMinutes: minutes(total), leftMinutes: left > 0 ? minutes(left) : 0, doneBy };
  });

  /** Unfinished cards first, done ones sink to the bottom (spec §8.3). */
  /**
   * The order the board is worked through: what you are in the middle of, then what is
   * left, then what is finished (owner request).
   *
   * This used to be "anything with a set sinks to the bottom", which put the card you
   * were actively working on at the very bottom the moment you logged your first set —
   * exactly the wrong end. In progress now rises to the top and stays there until you
   * say you are done with it.
   */
  protected readonly sortedExercises = computed<ExerciseBoardEntry[]>(() => {
    const exercises = this.workoutSession()?.exercises ?? [];
    return [...exercises].sort((a, b) => RANK[statusOf(a)] - RANK[statusOf(b)]);
  });

  /** The three buckets, in working order, each dropped when it holds nothing. */
  protected readonly statusSections = computed<
    { status: ExerciseStatus; label: string; exercises: ExerciseBoardEntry[] }[]
  >(() => {
    const filtered = this.filteredExercises();
    return [
      { status: 'in-progress' as const, label: 'In progress' },
      { status: 'todo' as const, label: 'To do' },
      { status: 'done' as const, label: 'Completed' },
    ]
      .map((section) => ({
        ...section,
        exercises: keepPairsTogether(filtered.filter((e) => statusOf(e) === section.status)),
      }))
      .filter((section) => section.exercises.length > 0);
  });

  /** Every muscle group any exercise on today's board targets, for the filter chips —
   * membership, not just an exercise's primary (grouping) group, so filtering by
   * "triceps" still finds a chest-primary exercise that also works triceps. */
  protected readonly availableMuscleGroups = computed<string[]>(() => {
    const groups = new Set<string>();
    for (const entry of this.sortedExercises()) {
      for (const group of entry.muscleGroups) {
        groups.add(group);
      }
    }
    return [...groups].sort();
  });

  protected readonly filteredExercises = computed<ExerciseBoardEntry[]>(() => {
    const filter = this.muscleFilter();
    const exercises = this.sortedExercises();
    return filter ? exercises.filter((entry) => entry.muscleGroups.includes(filter)) : exercises;
  });

  /** Grouped by primary muscle group (spec §11's "exercises grouped by muscle group,
   * each as a log card") — an exercise with several targets groups under its first one,
   * so it appears exactly once rather than being duplicated across sections. Ungrouped
   * exercises (no muscle data at all) land in a trailing "Other" section instead of
   * scattering wherever they first appear. Done-sinks-to-bottom is preserved within
   * each group, since the grouping only buckets the already-sorted list. */
  protected readonly muscleGroupSections = computed<
    { group: string; exercises: ExerciseBoardEntry[] }[]
  >(() => {
    const order: string[] = [];
    const buckets = new Map<string, ExerciseBoardEntry[]>();
    for (const entry of this.filteredExercises()) {
      const group = entry.muscleGroups[0] ?? 'Other';
      if (!buckets.has(group)) {
        buckets.set(group, []);
        order.push(group);
      }
      buckets.get(group)!.push(entry);
    }
    const otherIndex = order.indexOf('Other');
    if (otherIndex !== -1 && otherIndex !== order.length - 1) {
      order.splice(otherIndex, 1);
      order.push('Other');
    }
    return order.map((group) => ({ group, exercises: buckets.get(group)! }));
  });

  protected setMuscleFilter(group: string | null): void {
    this.muscleFilter.set(group);
  }

  /** Days with a logged workout, for the page's own history calendar (owner feedback:
   * "Workout calendar is not built in the workout page") — the same daily-summary data
   * the Home heatmap already reads, just filtered to hasWorkout and rendered as plain
   * marked/unmarked instead of the heatmap's multi-state colouring. */
  protected readonly workoutDates = signal<ReadonlyMap<LogicalDate, number>>(new Map());

  /** Which day the history calendar has open, if any — its own sheet, not the page date. */
  protected readonly historyDay = signal<LogicalDate | null>(null);
  protected readonly workoutCategories: readonly PointsCategory[] = ['WORKOUT'];

  private async loadWorkoutDates(today: LogicalDate): Promise<void> {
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

  protected openHistoryDay(date: LogicalDate): void {
    this.historyDay.set(date);
  }

  protected closeHistoryDay(): void {
    this.historyDay.set(null);
  }

  constructor() {
    void this.ai.load();
    let wasAuthenticated = false;
    effect(() => {
      const isAuthenticated = this.session.isAuthenticated();
      if (isAuthenticated && !wasAuthenticated) {
        void this.loadAll();
      }
      if (!isAuthenticated && this.session.isResolved()) {
        this.plans.set([]);
        this.workoutSession.set(null);
        this.loading.set(false);
      }
      wasAuthenticated = isAuthenticated;
    });

    // Re-read whenever this device may be behind: the tab came back after a while,
    // the network returned, a session was restored, or the server just refused a
    // write as stale (SyncStore).
    this.sync.refreshes.pipe(takeUntilDestroyed()).subscribe((reason) => {
      if (reason === 'conflict') {
        this.closeLogSheet();
      }
      void this.loadAll();
    });

    // Sets saved offline have reached the server: show them as real sets.
    this.outbox.flushed.pipe(takeUntilDestroyed()).subscribe(() => void this.refreshSession());
  }

  private async loadAll(): Promise<void> {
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

  private async refreshSession(date?: LogicalDate): Promise<void> {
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
  protected async setDeload(on: boolean): Promise<void> {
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
  private async resolveDay(date?: LogicalDate): Promise<void> {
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

  private saveDayPick(dayIndex: number): void {
    const date = this.viewedDate();
    const planId = this.selectedPlanId();
    if (!date || !planId) return;
    try {
      localStorage.setItem(DAY_PICK_KEY, JSON.stringify({ date, planId, dayIndex }));
    } catch {
      // Storage blocked: the pick still holds for this visit.
    }
  }

  protected async changeDate(date: LogicalDate): Promise<void> {
    this.viewedDate.set(date);
    this.muscleFilter.set(null);
    await this.resolveDay(date);
    await this.refreshSession(date);
  }

  protected async changePlan(planId: string): Promise<void> {
    this.selectedPlanId.set(planId || null);
    this.selectedDayIndex.set(1);
    this.muscleFilter.set(null);
    await this.resolveDay(this.viewedDate() ?? undefined);
    await this.refreshSession();
  }

  /** Picked by hand: it stays for this date, whatever the suggestion says. */
  protected async changeDay(dayIndex: string): Promise<void> {
    this.selectedDayIndex.set(Number(dayIndex));
    this.saveDayPick(Number(dayIndex));
    this.muscleFilter.set(null);
    await this.refreshSession();
  }

  /**
   * Opens the log sheet pre-filled with the last thing logged for this exercise.
   *
   * Nobody's numbers change much between sets, or between sessions: the sheet used to
   * open on 0 kg × 8 every time, which meant re-entering the same weight for every set
   * of every exercise (owner feedback). Today's most recent set wins when there is one;
   * otherwise the last set from any earlier day, fetched from history. The sheet opens
   * at once either way — a seed that arrives a moment late fills a still-untouched form,
   * and one that never arrives leaves the old defaults.
   */
  protected async openLogSheetForCard(entry: ExerciseBoardEntry): Promise<void> {
    this.editingSet.set(null);
    this.logSheetContext.set({
      id: entry.exerciseId,
      name: entry.name,
      equipment: entry.equipment,
      measure: entry.measure,
    });

    const today = entry.sets[entry.sets.length - 1] ?? null;
    this.lastSetForSheet.set(today);
    this.logSheetOpen.set(true);

    if (today) {
      return;
    }
    try {
      const history = await firstValueFrom(this.api.exerciseHistory(entry.exerciseId));
      // Only if the sheet is still open for this same exercise — the user may have
      // closed it or moved to another card while the request was out.
      if (this.logSheetOpen() && this.logSheetContext()?.id === entry.exerciseId) {
        this.lastSetForSheet.set(history[0]?.set ?? null);
      }
    } catch {
      // History is a convenience; the sheet works without it.
    }
  }

  protected openEditSheet(entry: ExerciseBoardEntry, set: WorkoutSet): void {
    this.editingSet.set(set);
    this.logSheetContext.set({
      id: entry.exerciseId,
      name: entry.name,
      equipment: entry.equipment,
      measure: entry.measure,
    });
    this.logSheetOpen.set(true);
  }

  protected openHistorySheet(entry: ExerciseBoardEntry): void {
    this.historyContext.set({
      id: entry.exerciseId,
      name: entry.name,
      equipment: entry.equipment,
      measure: entry.measure,
    });
    this.historySheetOpen.set(true);
  }

  /**
   * Marks an exercise finished, moving its card to the Completed section.
   *
   * Applied to the local board first so the card moves under the finger rather than
   * after a round trip; a failure puts it back and says so. No points change hands —
   * the work was already paid for when the sets were logged.
   */
  /** Finishing an exercise starts the default rest: the break before the next one. */
  protected async completeExercise(entry: ExerciseBoardEntry): Promise<void> {
    this.restTimer.start();
    await this.setCompletion(entry, new Date().toISOString());
  }

  protected openTargets(entry: ExerciseBoardEntry): void {
    const planId = this.workoutSession()?.planId;
    if (planId && entry.planExerciseId) {
      this.targetsContext.set({ planId, entry });
    }
  }

  protected async onTargetsSaved(): Promise<void> {
    this.targetsContext.set(null);
    await this.refreshSession();
    this.toasts.show('Targets saved.');
  }

  /**
   * "Skip today" is offered on a plan-day exercise not started yet, while fewer than half
   * the day's exercises (rounded down) are skipped. The server checks the same rule.
   */
  protected canSkip(entry: ExerciseBoardEntry): boolean {
    const session = this.workoutSession();
    if (!session || !session.planId || !session.dayIndex || !entry.planExerciseId) {
      return false;
    }
    const planned = session.exercises.filter((e) => e.planExerciseId);
    const skipped = planned.filter((e) => e.skipped).length;
    return skipped < Math.floor(planned.length / 2);
  }

  // ------------------------------------------------------------ session summary

  /** The summary pop-up, opened when the session completes. */
  protected readonly summaryOpen = signal(false);

  /** The session just completed: celebrate, then show its summary. */
  private async onSessionComplete(): Promise<void> {
    this.celebrationTrigger.update((n) => n + 1);
    await this.refreshSession();
    if (this.workoutSession()?.summary) {
      this.summaryOpen.set(true);
    }
  }

  // ------------------------------------------------------------ swap for today

  /** The planned exercise being swapped; null when the sheet is closed. */
  protected readonly swapContext = signal<ExerciseBoardEntry | null>(null);

  protected readonly swapTarget = computed(() => {
    const e = this.swapContext();
    return e ? { exerciseId: e.exerciseId, name: e.name, muscleGroups: e.muscleGroups, swaps: e.planSwaps ?? [] } : null;
  });

  protected readonly onBoardIds = computed(() => (this.workoutSession()?.exercises ?? []).map((e) => e.exerciseId));

  /** A planned exercise not started yet (no sets, not finished) and not already a swap. */
  protected canSwap(entry: ExerciseBoardEntry): boolean {
    const session = this.workoutSession();
    return (
      !!session?.planId &&
      !!session.dayIndex &&
      !!entry.planExerciseId &&
      !entry.swappedFromId &&
      !entry.completedAt &&
      entry.sets.length === 0
    );
  }

  protected async swap(substitute: Exercise): Promise<void> {
    const session = this.workoutSession();
    const entry = this.swapContext();
    this.swapContext.set(null);
    if (!session || !entry) return;
    try {
      await firstValueFrom(this.api.swapExercise(session.id, entry.exerciseId, substitute.id));
      await this.refreshSession();
      this.toasts.show(`${substitute.name} instead of ${entry.name}, just for today.`);
    } catch (error) {
      this.toasts.show(this.serverMessage(error) ?? 'Could not swap that. Try again.', { tone: 'penalty' });
    }
  }

  protected async unswap(entry: ExerciseBoardEntry): Promise<void> {
    const session = this.workoutSession();
    if (!session) return;
    try {
      await firstValueFrom(this.api.unswapExercise(session.id, entry.exerciseId));
      await this.refreshSession();
      this.toasts.show(`Back to ${entry.swappedFromName}.`);
    } catch (error) {
      this.toasts.show(this.serverMessage(error) ?? 'Could not undo the swap. Try again.', { tone: 'penalty' });
    }
  }

  // ------------------------------------------------------------ supersets

  /** The exercise being paired or unpaired; null when the sheet is closed. */
  protected readonly supersetContext = signal<ExerciseBoardEntry | null>(null);

  /** Pairs need a session with a plan day, or at least two exercises on the board. */
  protected readonly canPair = computed(() => (this.workoutSession()?.exercises.length ?? 0) >= 2);

  protected partnerName(entry: ExerciseBoardEntry): string | null {
    if (!entry.supersetPartnerId) return null;
    return this.workoutSession()?.exercises.find((e) => e.exerciseId === entry.supersetPartnerId)?.name ?? null;
  }

  protected async pair(choice: SupersetChoice): Promise<void> {
    const session = this.workoutSession();
    const entry = this.supersetContext();
    this.supersetContext.set(null);
    if (!session || !entry) return;
    try {
      if (choice.keepInPlan && session.planId) {
        await firstValueFrom(this.api.setPlanSuperset(session.planId, entry.planExerciseId!, choice.partner.planExerciseId!));
      } else {
        await firstValueFrom(this.api.pairForToday(session.id, entry.exerciseId, choice.partner.exerciseId));
      }
      await this.refreshSession();
      this.toasts.show(
        `${entry.name} + ${choice.partner.name}: superset${choice.keepInPlan ? ' in the plan' : ' for today'}.`,
      );
    } catch (error) {
      this.toasts.show(this.serverMessage(error) ?? 'Could not pair those. Try again.', { tone: 'penalty' });
    }
  }

  protected async unpair(): Promise<void> {
    const session = this.workoutSession();
    const entry = this.supersetContext();
    this.supersetContext.set(null);
    if (!session || !entry) return;
    try {
      if (entry.supersetInPlan && session.planId) {
        await firstValueFrom(this.api.setPlanSuperset(session.planId, entry.planExerciseId!, null));
      } else {
        await firstValueFrom(this.api.unpairForToday(session.id, entry.exerciseId));
      }
      await this.refreshSession();
      this.toasts.show('Superset removed.');
    } catch (error) {
      this.toasts.show(this.serverMessage(error) ?? 'Could not unpair. Try again.', { tone: 'penalty' });
    }
  }

  private serverMessage(error: unknown): string | null {
    return error instanceof HttpErrorResponse ? ((error.error as { message?: string } | null)?.message ?? null) : null;
  }

  /** Skips it for this session only; it counts toward finishing the session. */
  protected async skipExercise(entry: ExerciseBoardEntry, reason: SkipReason | null): Promise<void> {
    const session = this.workoutSession();
    if (!session) {
      return;
    }
    this.patchEntry(entry.exerciseId, new Date().toISOString(), { skipped: true, skipReason: reason });
    try {
      const result = await firstValueFrom(this.api.skipExercise(session.id, entry.exerciseId, reason));
      this.points.applyEnvelope(result.points);
      if (result.points.celebrations.some((c) => c.type === 'WORKOUT_COMPLETE')) {
        this.toasts.show(this.coach.line('sessionDone'), { tone: 'earned' });
        void this.onSessionComplete();
      } else {
        this.toasts.show(`${entry.name} skipped for today.`);
      }
    } catch (error) {
      this.patchEntry(entry.exerciseId, null, { skipped: false, skipReason: null });
      const message = error instanceof HttpErrorResponse ? (error.error as { message?: string } | null)?.message : null;
      this.toasts.show(message ?? 'That did not save. Check your connection and try again.', { tone: 'penalty' });
    }
  }

  protected async reopenExercise(entry: ExerciseBoardEntry): Promise<void> {
    await this.setCompletion(entry, null);
  }

  private async setCompletion(
    entry: ExerciseBoardEntry,
    completedAt: string | null,
  ): Promise<void> {
    const session = this.workoutSession();
    if (!session) {
      return;
    }
    const previous = entry.completedAt;
    this.patchEntry(entry.exerciseId, completedAt);
    try {
      if (completedAt) {
        const result = await firstValueFrom(
          this.api.completeExercise(session.id, entry.exerciseId),
        );
        this.points.applyEnvelope(result.points);
        // The last exercise marked complete finishes the session.
        if (result.points.celebrations.some((c) => c.type === 'WORKOUT_COMPLETE')) {
          this.toasts.show(this.coach.line('sessionDone'), { tone: 'earned' });
          void this.onSessionComplete();
        }
      } else {
        await firstValueFrom(this.api.reopenExercise(session.id, entry.exerciseId));
      }
    } catch (error) {
      if (completedAt && isOffline(error)) {
        // No signal: keep it marked here and send the mark when the signal returns.
        this.outbox.enqueue({
          kind: 'complete',
          clientId: this.outbox.newId(),
          sessionId: session.id,
          exerciseId: entry.exerciseId,
          date: session.date,
        });
        this.toasts.show(
          'No signal. Marked complete on this phone; it sends when you are back online.',
        );
        return;
      }
      this.patchEntry(entry.exerciseId, previous);
      this.toasts.show('That did not save. Check your connection and try again.');
    }
  }

  private patchEntry(
    exerciseId: string,
    completedAt: string | null,
    skip: Pick<ExerciseBoardEntry, 'skipped' | 'skipReason'> = { skipped: false, skipReason: null },
  ): void {
    this.workoutSession.update((session) =>
      session
        ? {
            ...session,
            exercises: session.exercises.map((e) =>
              e.exerciseId === exerciseId ? { ...e, completedAt, ...skip } : e,
            ),
          }
        : session,
    );
  }

  protected openExerciseEdit(entry: ExerciseBoardEntry): void {
    this.editingExercise.set({
      id: entry.exerciseId,
      name: entry.name,
      kind: entry.kind,
      equipment: entry.equipment,
      muscleGroups: entry.muscleGroups,
      secondaryMuscles: entry.secondaryMuscles,
      measure: entry.measure,
      isElite: entry.isElite,
      version: entry.version,
    });
  }

  /**
   * A renamed or recategorised exercise changes the board itself — its card, and the
   * muscle-group sections it is filed under — so the session is reloaded rather than
   * patched in place.
   */
  protected async onExerciseSaved(): Promise<void> {
    this.editingExercise.set(null);
    await this.refreshSession();
    this.toasts.show('Exercise updated.');
  }

  protected closeHistorySheet(): void {
    this.historySheetOpen.set(false);
  }

  protected openAddExercise(): void {
    if (!this.session.isAuthenticated()) {
      this.pendingAction.capture({
        description: 'Sign in to add an exercise.',
        run: () => this.pickerOpen.set(true),
      });
      this.authSheet.open('write');
      return;
    }
    this.pickerOpen.set(true);
  }

  protected onExercisePicked(exercise: {
    id: string;
    name: string;
    equipment: Equipment;
    measure?: ExerciseMeasure;
  }): void {
    this.pickerOpen.set(false);
    this.editingSet.set(null);
    this.logSheetContext.set({
      id: exercise.id,
      name: exercise.name,
      equipment: exercise.equipment,
      measure: exercise.measure,
    });
    this.logSheetOpen.set(true);
  }

  protected closeLogSheet(): void {
    this.logSheetOpen.set(false);
    this.editingSet.set(null);
    this.logSheetContext.set(null);
  }

  protected async onSetSaved(responses: SetWriteResponse[]): Promise<void> {
    for (const response of responses) {
      this.points.applyEnvelope(response.points);
    }
    const wasEditing = this.editingSet() !== null;
    const loggedExerciseId = this.logSheetContext()?.id ?? null;
    this.closeLogSheet();
    await this.refreshSession();
    if (this.todayDate()) {
      void this.loadWorkoutDates(this.todayDate()!);
    }

    // Between sets, each exercise rests for its own time when it has one. A set that
    // reached the target finished the exercise, and finishing rests for the default,
    // the same as pressing Complete.
    if (!wasEditing) {
      const entry = this.workoutSession()?.exercises.find((e) => e.exerciseId === loggedExerciseId);
      const own = typeof entry?.restSeconds === 'number' ? entry.restSeconds : undefined;
      // In a superset, a set of the first exercise goes straight to its partner: rest only
      // once the partner has caught up (the pair's round is done).
      const partner = entry?.supersetPartnerId
        ? this.workoutSession()?.exercises.find((e) => e.exerciseId === entry.supersetPartnerId)
        : undefined;
      const partnerBehind = !!partner && !partner.completedAt && partner.sets.length < (entry?.sets.length ?? 0);
      if (partnerBehind) {
        this.toasts.show(`Superset: straight on to ${partner!.name}.`);
      } else {
        this.restTimer.start(entry?.completedAt ? undefined : own);
      }
    }

    const delta = responses.reduce((sum, r) => sum + r.points.delta, 0);
    const celebrations = responses.flatMap((r) => r.points.celebrations);
    const note = this.celebrationNote(celebrations);
    let message =
      responses.length > 1
        ? `${responses.length} sets logged. ${delta >= 0 ? '+' : ''}${delta} pts`
        : delta > 0
          ? this.coach.line('points', delta)
          : `${delta >= 0 ? '+' : ''}${delta} pts`;
    if (note) {
      message += ` — ${note}`;
    }
    this.toasts.show(message, {
      tone: delta > 0 ? 'earned' : delta < 0 ? 'penalty' : 'neutral',
      heatStep: delta !== 0 ? this.heatStepFor(Math.abs(delta)) : undefined,
    });

    if (celebrations.some((c) => c.type === 'PR')) {
      // Fun idea F11: plate-shaped confetti for a new personal record.
      this.prTrigger.update((n) => n + 1);
    }
    if (celebrations.some((c) => c.type === 'WORKOUT_COMPLETE')) {
      void this.onSessionComplete();
    }
  }

  protected async deleteSet(set: WorkoutSet): Promise<void> {
    try {
      const response = await firstValueFrom(this.api.deleteSet(set.id));
      this.points.applyEnvelope(response.points);
      await this.refreshSession();
      this.toasts.show(`Set removed. ${response.points.delta} pts`, {
        tone: response.points.delta < 0 ? 'penalty' : 'neutral',
        actionLabel: undefined,
      });
    } catch {
      this.toasts.show('Could not remove that set. Try again.', { tone: 'penalty' });
    }
  }

  /**
   * A rest asked for rather than triggered by logging a set.
   *
   * The first press is also where notification permission is requested — a press is a
   * real gesture and the intent is unmistakable ("tell me when this ends"), which is
   * the moment a permission prompt is least likely to be dismissed out of hand. Asking
   * on page load instead would get it denied permanently, and the denial cannot be
   * reversed from script.
   */
  protected async startRest(): Promise<void> {
    this.restTimer.start();

    if (this.restTimer.notificationPermission() === 'default') {
      const outcome = await this.restTimer.requestNotificationPermission();
      if (outcome === 'granted') {
        this.toasts.show('You will be notified when a rest ends.');
      }
    }
  }

  protected openPlanManager(): void {
    this.planManagerOpen.set(true);
  }

  protected async onPlansChanged(): Promise<void> {
    const plans = await firstValueFrom(this.api.plans());
    this.plans.set(plans);
    if (!plans.some((p) => p.id === this.selectedPlanId())) {
      this.selectedPlanId.set(plans.find((p) => p.isActive)?.id ?? plans[0]?.id ?? null);
    }
    await this.refreshSession();
  }

  protected signIn(): void {
    this.authSheet.open('manual');
  }

  private heatStepFor(amount: number): 1 | 2 | 3 | 4 {
    if (amount >= 100) return 4;
    if (amount >= 50) return 3;
    if (amount >= 20) return 2;
    return 1;
  }

  private celebrationNote(celebrations: Celebration[]): string | null {
    if (celebrations.some((c) => c.type === 'PR')) {
      return this.coach.line('pr');
    }
    if (celebrations.some((c) => c.type === 'WORKOUT_COMPLETE')) {
      return this.coach.voice() === 'STANDARD' ? 'session complete!' : this.coach.line('sessionDone');
    }
    return null;
  }
}

/** Ticks from earlier today survive a reload; only the latest 10 exercises are kept. */
function loadWarmupTicks(): Record<string, number[]> {
  try {
    const all = JSON.parse(localStorage.getItem('dailyforge.warmups') ?? '{}') as Record<string, number[]>;
    return Object.fromEntries(Object.entries(all).slice(-10));
  } catch {
    return {};
  }
}
