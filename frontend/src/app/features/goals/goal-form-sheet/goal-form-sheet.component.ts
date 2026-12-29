import { ChangeDetectionStrategy, Component, computed, effect, inject, input, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { firstValueFrom } from 'rxjs';

import { GoalApi } from '../../../core/goal/goal.api';
import { Goal, GoalKind, GoalNutritionMetric, GoalPeriodType } from '../../../core/goal/goal.types';
import { BodyApi } from '../../../core/body/body.api';
import { HabitsApi } from '../../../core/habits/habits.api';
import { nextGoalTitle } from '../../../core/goal/goal-story';
import { LogicalDate, plusDays } from '../../../core/time/logical-date';
import { WorkoutsApi } from '../../../core/workouts/workouts.api';
import { DfButtonComponent } from '../../../shared/ui/df-button/df-button.component';
import { DfInputComponent } from '../../../shared/ui/df-input/df-input.component';
import { DfSelectComponent, DfSelectOption } from '../../../shared/ui/df-select/df-select.component';
import { DfSheetComponent } from '../../../shared/ui/df-sheet/df-sheet.component';
import { DfStepperInputComponent } from '../../../shared/ui/df-stepper-input/df-stepper-input.component';
import { DfSwitchComponent } from '../../../shared/ui/df-switch/df-switch.component';
import { ToastService } from '../../../shared/ui/df-toast/toast.service';
import { errorMessage } from '../../../core/http/server-message';

const KIND_OPTIONS: readonly DfSelectOption[] = [
  { value: 'HABIT_ADHERENCE', label: 'Habit streak' },
  { value: 'EXERCISE_TARGET', label: 'Exercise target' },
  { value: 'RUN_DISTANCE', label: 'Run distance' },
  { value: 'BODY_METRIC', label: 'Body weight' },
  { value: 'WORKOUT_DAYS', label: 'Workout sessions' },
  { value: 'STEP_DAYS', label: 'Step days' },
  { value: 'NUTRITION_DAYS', label: 'Nutrition days' },
  { value: 'CUSTOM', label: 'Custom' },
];

const NUTRITION_OPTIONS: readonly DfSelectOption[] = [
  { value: 'PROTEIN', label: 'Days I reach my protein target' },
  { value: 'CALORIES', label: 'Days I stay within my calorie budget' },
];

/** Kinds whose target is a number of days inside the goal. */
const DAY_COUNT_KINDS: readonly GoalKind[] = ['STEP_DAYS', 'NUTRITION_DAYS', 'WORKOUT_DAYS'];

const PERIOD_OPTIONS: readonly DfSelectOption[] = [
  { value: 'WEEK', label: 'This week' },
  { value: 'MONTH', label: 'This month' },
  { value: 'YEAR', label: 'This year' },
  { value: 'TARGET_DATE', label: 'By a target date' },
];

/** What a new goal starts from: the one that just ended, a suggested target, or a year goal. */
export interface GoalPreset {
  from?: Goal;
  targetValue?: number | null;
  /** Set for a year goal: it runs from 1 January to 31 December of this year. */
  year?: number;
}

/** A new goal (spec §8.6) — the target fields shown depend on which kind is picked. */
@Component({
  selector: 'df-goal-form-sheet',
  imports: [FormsModule, DfButtonComponent, DfInputComponent, DfSelectComponent, DfSheetComponent, DfStepperInputComponent, DfSwitchComponent],
  templateUrl: './goal-form-sheet.component.html',
  styleUrl: './goal-form-sheet.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GoalFormSheetComponent {
  private readonly api = inject(GoalApi);
  private readonly habitsApi = inject(HabitsApi);
  private readonly workoutsApi = inject(WorkoutsApi);
  private readonly bodyApi = inject(BodyApi);
  private readonly toasts = inject(ToastService);

  readonly open = input.required<boolean>();
  readonly date = input<LogicalDate | null>(null);
  /**
   * The goal being edited, or null to create one. Editing locks kind, period, start
   * date and the habit/exercise it measures: those decide what the progress so far
   * *means*, and the backend refuses to change them for the same reason.
   */
  readonly editing = input<Goal | null>(null);

  /** Fills a new goal in ahead; ignored when editing. */
  readonly preset = input<GoalPreset | null>(null);

  readonly closed = output<void>();
  readonly saved = output<Goal>();

  protected readonly year = computed(() => (this.editing() ? null : (this.preset()?.year ?? null)));
  /** A year goal is checked every quarter, so it needs something to count. */
  protected readonly kindOptions = computed(() =>
    this.year() ? KIND_OPTIONS.filter((k) => k.value !== 'HABIT_ADHERENCE') : KIND_OPTIONS,
  );
  protected readonly heading = computed(() =>
    this.isEditing() ? 'Edit goal' : this.year() ? `New ${this.year()} goal` : 'New goal',
  );
  private readonly startDate = computed(() => (this.year() ? `${this.year()}-01-01` : this.date()));
  protected readonly periodOptions = PERIOD_OPTIONS;
  protected readonly nutritionOptions = NUTRITION_OPTIONS;

  protected readonly title = signal('');
  protected readonly kind = signal<GoalKind>('CUSTOM');
  protected readonly periodType = signal<GoalPeriodType>('WEEK');
  protected readonly targetDate = signal('');
  protected readonly rewardPoints = signal(100);
  protected readonly habitId = signal('');
  protected readonly exerciseId = signal('');
  protected readonly targetValue = signal(1);
  protected readonly nutritionMetric = signal<GoalNutritionMetric>('PROTEIN');
  /** A custom goal that counts towards a number, rather than a plain "Mark complete". */
  protected readonly customCounted = signal(false);
  protected readonly unit = signal('');
  protected readonly why = signal('');
  /** The latest logged weight: a weight goal below it is a loss. Null until loaded, or none logged. */
  protected readonly currentWeight = signal<number | null>(null);
  protected readonly saving = signal(false);
  protected readonly error = signal<string | null>(null);

  protected readonly habitOptions = signal<DfSelectOption[]>([]);
  protected readonly exerciseOptions = signal<DfSelectOption[]>([]);
  protected readonly optionsLoading = signal(false);

  protected readonly showsTarget = computed(() => this.kind() !== 'CUSTOM' || this.customCounted());
  protected readonly wholeNumbers = computed(
    () => this.kind() === 'HABIT_ADHERENCE' || this.kind() === 'CUSTOM' || DAY_COUNT_KINDS.includes(this.kind()),
  );

  /** The goal's length in days, for a day-count target; null when the end is not known yet. */
  private readonly periodDays = computed(() => {
    const start = this.editing()?.startDate ?? this.startDate();
    if (!start) return null;
    const [y, m, d] = start.split('-').map(Number);
    const from = Date.UTC(y, m - 1, d);
    let to: number | null = null;
    switch (this.periodType()) {
      case 'WEEK':
        to = from + 6 * 86_400_000;
        break;
      case 'MONTH':
        to = Date.UTC(y, m, 0);
        break;
      case 'YEAR':
        to = Date.UTC(y, 11, 31);
        break;
      case 'TARGET_DATE': {
        const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(this.targetDate());
        to = match ? Date.UTC(+match[1], +match[2] - 1, +match[3]) : null;
        break;
      }
    }
    return to == null || to < from ? null : Math.round((to - from) / 86_400_000) + 1;
  });

  protected readonly maxTarget = computed(() =>
    DAY_COUNT_KINDS.includes(this.kind()) ? (this.periodDays() ?? 366) : this.kind() === 'CUSTOM' || this.kind() === 'RUN_DISTANCE' ? 10_000 : 1000,
  );

  /** The weight it starts from: the goal's own when editing, else the latest logged. */
  private readonly startWeight = computed(() => this.editing()?.startValue ?? this.currentWeight());

  protected readonly targetValueLabel = computed(() => {
    switch (this.kind()) {
      case 'HABIT_ADHERENCE':
        return 'Streak length (days)';
      case 'EXERCISE_TARGET':
        return 'Target weight (kg)';
      case 'RUN_DISTANCE':
        return 'Target distance (km)';
      case 'BODY_METRIC': {
        const start = this.startWeight();
        if (start == null || this.targetValue() === start) return 'Target weight (kg)';
        return this.targetValue() < start ? 'Lose to (kg)' : 'Gain to (kg)';
      }
      case 'WORKOUT_DAYS':
        return 'Days with a workout';
      case 'STEP_DAYS':
        return 'Days at your step target';
      case 'NUTRITION_DAYS':
        return this.nutritionMetric() === 'CALORIES' ? 'Days within your calorie budget' : 'Days at your protein target';
      case 'CUSTOM':
        return this.unit().trim() ? `How many ${this.unit().trim()}` : 'How many';
    }
  });

  protected readonly targetHint = computed(() => {
    const kind = this.kind();
    if (kind === 'HABIT_ADHERENCE') {
      return 'Consecutive days, not just days logged anywhere in the goal period.';
    }
    if (kind === 'BODY_METRIC') {
      const start = this.startWeight();
      if (start == null) return 'Log your weight on the Body page first, so the goal knows where you start.';
      const gap = Math.round(Math.abs(this.targetValue() - start) * 10) / 10;
      if (gap === 0) return `You're at ${start} kg already.`;
      return `From ${start} kg: ${this.targetValue() < start ? 'lose' : 'gain'} ${gap} kg.`;
    }
    if (DAY_COUNT_KINDS.includes(kind)) {
      const days = this.periodDays();
      return `Counted from the goal's start${days ? `, out of ${days} days` : ''}.`;
    }
    if (kind === 'EXERCISE_TARGET') {
      return 'Only lifts from the goal\u2019s start count.';
    }
    return null;
  });

  protected readonly isEditing = computed(() => this.editing() !== null);

  constructor() {
    effect(() => {
      if (!this.open()) {
        return;
      }
      this.reset();
      const goal = this.editing();
      if (goal) {
        this.title.set(goal.title);
        this.kind.set(goal.kind);
        this.periodType.set(goal.periodType);
        this.targetDate.set(goal.endDate ?? '');
        this.rewardPoints.set(goal.rewardPoints);
        this.habitId.set(goal.habitId ?? '');
        this.exerciseId.set(goal.exerciseId ?? '');
        this.targetValue.set(goal.targetValue ?? 1);
        this.nutritionMetric.set(goal.nutritionMetric ?? 'PROTEIN');
        this.customCounted.set(goal.kind === 'CUSTOM' && goal.targetValue != null);
        this.unit.set(goal.unit ?? '');
        this.why.set(goal.why ?? '');
      } else {
        this.applyPreset(this.preset());
      }
      void this.loadOptions();
      void this.loadWeight();
    });
  }

  private applyPreset(preset: GoalPreset | null): void {
    if (preset?.year) {
      this.kind.set('RUN_DISTANCE');
      this.periodType.set('YEAR');
      this.customCounted.set(true);
      this.rewardPoints.set(500);
      this.targetValue.set(100);
    }
    const from = preset?.from;
    if (!from) {
      return;
    }
    this.title.set(nextGoalTitle(from, preset.targetValue ?? null));
    this.kind.set(from.kind);
    this.rewardPoints.set(from.rewardPoints);
    this.habitId.set(from.habitId ?? '');
    this.exerciseId.set(from.exerciseId ?? '');
    this.nutritionMetric.set(from.nutritionMetric ?? 'PROTEIN');
    this.customCounted.set(from.targetValue != null);
    this.unit.set(from.unit ?? '');
    this.why.set(from.why ?? '');
    if (from.targetValue != null) {
      this.targetValue.set(preset.targetValue ?? from.targetValue);
    }
    if (!preset.year) {
      this.periodType.set(from.periodType);
      const today = this.date();
      if (from.periodType === 'TARGET_DATE' && from.endDate && today) {
        // As long as the last one had, from today.
        const length = Math.round((Date.parse(from.endDate) - Date.parse(from.startDate)) / 86_400_000);
        this.targetDate.set(plusDays(today, length));
      }
    }
  }

  /**
   * Habits and exercises load independently: one failing must not empty the other's
   * dropdown, and the message says which one it was.
   */
  private async loadOptions(): Promise<void> {
    this.optionsLoading.set(true);
    const [habits, exercises] = await Promise.allSettled([
      firstValueFrom(this.habitsApi.list()),
      firstValueFrom(this.workoutsApi.searchExercises()),
    ]);
    if (habits.status === 'fulfilled') {
      this.habitOptions.set(habits.value.filter((h) => h.timesPerWeek === null).map((h) => ({ value: h.id, label: h.name })));
    }
    if (exercises.status === 'fulfilled') {
      this.exerciseOptions.set(exercises.value.map((e) => ({ value: e.id, label: e.name })));
    }
    const failed = [habits.status === 'rejected' ? 'habits' : null, exercises.status === 'rejected' ? 'exercises' : null]
      .filter(Boolean)
      .join(' and ');
    if (failed) {
      this.toasts.show(`Could not load your ${failed}. Check your connection.`, { tone: 'penalty' });
    }
    this.optionsLoading.set(false);
  }

  /** Picking a weight goal starts its target at the current weight, a sensible place to step from. */
  protected onKind(kind: GoalKind): void {
    this.kind.set(kind);
    const weight = this.currentWeight();
    if (kind === 'BODY_METRIC' && weight != null) {
      this.targetValue.set(Math.round(weight));
    } else if (this.targetValue() > this.maxTarget()) {
      this.targetValue.set(Math.min(this.targetValue(), this.maxTarget()));
    }
  }

  private async loadWeight(): Promise<void> {
    try {
      const summary = await firstValueFrom(this.bodyApi.summary());
      this.currentWeight.set(summary.currentWeightKg);
      if (!this.editing() && this.preset()?.targetValue == null && summary.currentWeightKg != null && this.kind() === 'BODY_METRIC') {
        this.targetValue.set(Math.round(summary.currentWeightKg));
      }
    } catch {
      this.currentWeight.set(null);
    }
  }

  protected async save(): Promise<void> {
    if (this.saving() || !this.title().trim()) {
      return;
    }
    this.saving.set(true);
    this.error.set(null);
    try {
      const editing = this.editing();
      const goal = await firstValueFrom(
        editing
          ? this.api.update(editing.id, {
              title: this.title().trim(),
              targetDate: this.periodType() === 'TARGET_DATE' ? this.targetDate() : undefined,
              rewardPoints: this.rewardPoints(),
              targetValue: this.showsTarget() ? this.targetValue() : undefined,
              why: this.why().trim().slice(0, 200),
            })
          : this.api.create({
              title: this.title().trim(),
              kind: this.kind(),
              periodType: this.periodType(),
              startDate: this.startDate()!,
              targetDate: this.periodType() === 'TARGET_DATE' ? this.targetDate() : undefined,
              rewardPoints: this.rewardPoints(),
              habitId: this.kind() === 'HABIT_ADHERENCE' ? this.habitId() : undefined,
              exerciseId: this.kind() === 'EXERCISE_TARGET' ? this.exerciseId() : undefined,
              targetValue: this.showsTarget() ? this.targetValue() : undefined,
              unit: this.kind() === 'CUSTOM' && this.customCounted() && this.unit().trim() ? this.unit().trim() : undefined,
              nutritionMetric: this.kind() === 'NUTRITION_DAYS' ? this.nutritionMetric() : undefined,
              why: this.why().trim().slice(0, 200) || undefined,
              yearGoal: this.year() ? true : undefined,
            }),
      );
      this.saved.emit(goal);
    } catch (error) {
      this.error.set(this.messageFor(error));
    } finally {
      this.saving.set(false);
    }
  }

  protected close(): void {
    this.closed.emit();
  }

  private reset(): void {
    this.title.set('');
    this.kind.set('CUSTOM');
    this.periodType.set('WEEK');
    this.targetDate.set('');
    this.rewardPoints.set(100);
    this.habitId.set('');
    this.exerciseId.set('');
    this.targetValue.set(1);
    this.nutritionMetric.set('PROTEIN');
    this.customCounted.set(false);
    this.unit.set('');
    this.why.set('');
    this.error.set(null);
  }

  private messageFor(error: unknown): string {
    return errorMessage(error);
  }
}
