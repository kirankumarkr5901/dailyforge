import { ChangeDetectionStrategy, Component, computed, effect, inject, input, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { HttpErrorResponse } from '@angular/common/http';
import { firstValueFrom } from 'rxjs';

import { ApiError } from '../../../core/api/api.types';
import { RewardApi } from '../../../core/reward/reward.api';
import { Reward, RewardConditionMetric, RewardTier } from '../../../core/reward/reward.types';
import { BenchmarkApi } from '../../../core/goal/benchmark.api';
import { HabitsApi } from '../../../core/habits/habits.api';
import { WorkoutsApi } from '../../../core/workouts/workouts.api';
import { DfButtonComponent } from '../../../shared/ui/df-button/df-button.component';
import { DfInputComponent } from '../../../shared/ui/df-input/df-input.component';
import { DfSelectComponent, DfSelectOption } from '../../../shared/ui/df-select/df-select.component';
import { DfSheetComponent } from '../../../shared/ui/df-sheet/df-sheet.component';
import { DfStepperInputComponent } from '../../../shared/ui/df-stepper-input/df-stepper-input.component';
import { DfSwitchComponent } from '../../../shared/ui/df-switch/df-switch.component';

const TIER_OPTIONS: readonly DfSelectOption[] = [
  { value: 'MICRO', label: 'Micro — daily' },
  { value: 'WEEKLY', label: 'Weekly' },
  { value: 'MONTHLY', label: 'Monthly' },
];

const CONDITION_OPTIONS: readonly DfSelectOption[] = [
  { value: 'RUN_KM', label: 'Km run since last time' },
  { value: 'WORKOUTS', label: 'Workouts since last time' },
  { value: 'BENCHMARK', label: 'A benchmark target reached' },
  { value: 'HABIT_STREAK', label: 'A habit streak' },
  { value: 'BODY_WEIGHT', label: 'Body weight at or below' },
  { value: 'LIFT_1RM', label: 'A lift one-rep max' },
];

/** The unit each condition's number is in. */
export const CONDITION_UNITS: Record<RewardConditionMetric, string> = {
  RUN_KM: 'km',
  WORKOUTS: 'workouts',
  BENCHMARK: '',
  HABIT_STREAK: 'days',
  BODY_WEIGHT: 'kg',
  LIFT_1RM: 'kg',
};

/**
 * A reward — something points can be spent on (spec §8.9). Creates one, or edits an
 * existing one when `reward` is set (owner feedback: "Rewards also should be editable"),
 * because the alternative for a mistyped cost was archive-and-retype, which also buried
 * the redemption history under a second reward with the same name.
 */
@Component({
  selector: 'df-reward-form-sheet',
  imports: [
    FormsModule,
    DfButtonComponent,
    DfInputComponent,
    DfSelectComponent,
    DfSheetComponent,
    DfStepperInputComponent,
    DfSwitchComponent,
  ],
  templateUrl: './reward-form-sheet.component.html',
  styleUrl: './reward-form-sheet.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RewardFormSheetComponent {
  private readonly api = inject(RewardApi);
  private readonly benchmarksApi = inject(BenchmarkApi);
  private readonly habitsApi = inject(HabitsApi);
  private readonly workoutsApi = inject(WorkoutsApi);

  readonly open = input.required<boolean>();
  /** Null creates; set edits that reward in place. */
  readonly reward = input<Reward | null>(null);

  readonly closed = output<void>();
  readonly saved = output<Reward>();

  protected readonly tierOptions = TIER_OPTIONS;
  protected readonly isEditing = computed(() => this.reward() !== null);

  protected readonly name = signal('');
  protected readonly cost = signal(100);
  protected readonly tier = signal<RewardTier>('MICRO');
  protected readonly isRepeatable = signal(true);
  protected readonly hasStock = signal(false);
  protected readonly stock = signal(1);
  protected readonly saving = signal(false);
  /** Points idea 13: an achievement needed as well as the points. */
  protected readonly conditionOptions = CONDITION_OPTIONS;
  protected readonly hasCondition = signal(false);
  protected readonly conditionMetric = signal<RewardConditionMetric>('RUN_KM');
  protected readonly conditionTarget = signal(50);
  protected readonly conditionRef = signal<string | null>(null);
  protected readonly refOptions = signal<DfSelectOption[]>([]);
  protected readonly needsRef = computed(() =>
    ['BENCHMARK', 'HABIT_STREAK', 'LIFT_1RM'].includes(this.conditionMetric()),
  );
  protected readonly unit = computed(() => CONDITION_UNITS[this.conditionMetric()]);
  protected readonly error = signal<string | null>(null);

  constructor() {
    // Opening the sheet loads whatever it was opened for — an existing reward's own
    // values when editing, a clean form when creating.
    effect(() => {
      if (!this.open()) {
        return;
      }
      const existing = this.reward();
      if (existing) {
        this.name.set(existing.name);
        this.cost.set(existing.cost);
        this.tier.set(existing.tier);
        this.isRepeatable.set(existing.isRepeatable);
        this.hasStock.set(existing.stock !== null);
        this.stock.set(existing.stock ?? 1);
        this.hasCondition.set(existing.conditionMetric !== null);
        if (existing.conditionMetric) {
          this.conditionMetric.set(existing.conditionMetric);
          this.conditionTarget.set(existing.conditionTarget ?? 1);
          this.conditionRef.set(existing.conditionRef);
          void this.loadRefOptions(existing.conditionMetric, false);
        }
        this.error.set(null);
      } else {
        this.reset();
      }
    });
  }

  protected async save(): Promise<void> {
    if (this.saving() || !this.name().trim()) {
      return;
    }
    this.saving.set(true);
    this.error.set(null);
    try {
      const payload = {
        name: this.name().trim(),
        cost: this.cost(),
        icon: this.reward()?.icon ?? 'gift',
        tier: this.tier(),
        isRepeatable: this.isRepeatable(),
        stock: this.hasStock() ? this.stock() : undefined,
        conditionMetric: this.hasCondition() ? this.conditionMetric() : null,
        conditionTarget: this.hasCondition() && this.conditionMetric() !== 'BENCHMARK' ? this.conditionTarget() : null,
        conditionRef: this.hasCondition() && this.needsRef() ? this.conditionRef() : null,
      };
      const existing = this.reward();
      const reward = await firstValueFrom(
        existing ? this.api.update(existing.id, payload, existing.version) : this.api.create(payload),
      );
      this.saved.emit(reward);
      this.reset();
    } catch (error) {
      this.error.set(this.messageFor(error));
    } finally {
      this.saving.set(false);
    }
  }

  protected async setConditionMetric(metric: RewardConditionMetric): Promise<void> {
    this.conditionMetric.set(metric);
    this.conditionTarget.set({ RUN_KM: 50, WORKOUTS: 12, BENCHMARK: 1, HABIT_STREAK: 30, BODY_WEIGHT: 70, LIFT_1RM: 80 }[metric]);
    await this.loadRefOptions(metric, true);
  }

  /** What a condition can be about: habits, exercises or benchmark tests. */
  private async loadRefOptions(metric: RewardConditionMetric, pickFirst: boolean): Promise<void> {
    let options: DfSelectOption[] = [];
    try {
      if (metric === 'HABIT_STREAK') {
        options = (await firstValueFrom(this.habitsApi.list()))
          .filter((h) => !h.archived)
          .map((h) => ({ value: h.id, label: h.name }));
      } else if (metric === 'LIFT_1RM') {
        options = (await firstValueFrom(this.workoutsApi.searchExercises()))
          .filter((e) => e.kind === 'STRENGTH')
          .map((e) => ({ value: e.id, label: e.name }));
      } else if (metric === 'BENCHMARK') {
        options = (await firstValueFrom(this.benchmarksApi.list())).map((b) => ({ value: b.key, label: b.title }));
      }
    } catch {
      options = [];
    }
    this.refOptions.set(options);
    if (pickFirst || !this.conditionRef()) {
      this.conditionRef.set(options[0]?.value ?? null);
    }
  }

  protected close(): void {
    this.closed.emit();
  }

  private reset(): void {
    this.name.set('');
    this.cost.set(100);
    this.tier.set('MICRO');
    this.isRepeatable.set(true);
    this.hasStock.set(false);
    this.stock.set(1);
    this.hasCondition.set(false);
    this.conditionMetric.set('RUN_KM');
    this.conditionTarget.set(50);
    this.conditionRef.set(null);
  }

  private messageFor(error: unknown): string {
    if (error instanceof HttpErrorResponse) {
      const body = error.error as ApiError | null;
      return body?.message ?? 'That did not save. Check your connection and try again.';
    }
    return 'That did not save. Check your connection and try again.';
  }
}
