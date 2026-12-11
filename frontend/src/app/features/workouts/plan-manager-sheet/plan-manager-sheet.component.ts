import { NgTemplateOutlet } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { FormsModule } from '@angular/forms';
import { firstValueFrom } from 'rxjs';
import {
  ArchiveRestore,
  GripVertical,
  LucideAngularModule,
  Plus,
  Repeat,
  Settings2,
  SquarePen,
  Star,
  Trash2,
} from 'lucide-angular';
import { AiPlanBuilderComponent } from '../ai-plan-builder/ai-plan-builder.component';
import { AiStatusService } from '../../../core/ai/ai-status.service';
import { SessionStore } from '../../../core/auth/session.store';
import { DfEditingNoteComponent } from '../../../shared/ui/df-editing-note/df-editing-note.component';

import {
  CdkDrag,
  CdkDragDrop,
  CdkDragHandle,
  CdkDragPlaceholder,
  CdkDropList,
  moveItemInArray,
} from '@angular/cdk/drag-drop';

import { WorkoutsApi } from '../../../core/workouts/workouts.api';
import { fieldOf, rangeText } from '../../../core/workouts/measure';
import { Exercise, PlanExercise, WorkoutPlan } from '../../../core/workouts/workouts.types';
import { DfButtonComponent } from '../../../shared/ui/df-button/df-button.component';
import { DfCardComponent } from '../../../shared/ui/df-card/df-card.component';
import { DfIconButtonComponent } from '../../../shared/ui/df-icon-button/df-icon-button.component';
import { DfInputComponent } from '../../../shared/ui/df-input/df-input.component';
import {
  DfSelectComponent,
  DfSelectOption,
} from '../../../shared/ui/df-select/df-select.component';
import { DfSheetComponent } from '../../../shared/ui/df-sheet/df-sheet.component';
import { DfStepperInputComponent } from '../../../shared/ui/df-stepper-input/df-stepper-input.component';
import { ToastService } from '../../../shared/ui/df-toast/toast.service';
import { ExercisePickerSheetComponent } from '../exercise-picker-sheet/exercise-picker-sheet.component';
import { SwapExerciseSheetComponent, SwapTarget } from '../swap-exercise-sheet/swap-exercise-sheet.component';

/**
 * Plans and days (spec §8.2). Day 0 is rendered as "Spare" (owner request: done if there's time) — the bucket for exercises
 * attached to a plan but not yet placed on a real day.
 *
 * Exercises within a day are drag-reordered by their handle, and that order is what the
 * workout board then works through. This is the only place the order can be edited, and
 * deliberately so: the board itself re-sorts as you log (finished exercises sink to the
 * bottom), so dragging there would fight the list every time a set landed. Order is a
 * property of the plan, so it is edited where the plan is.
 *
 * (An earlier version of this comment claimed reordering was up/down buttons "rather
 * than drag-and-drop". Neither existed — the comment described a decision nobody had
 * implemented.)
 */
@Component({
  selector: 'df-plan-manager-sheet',
  imports: [
    DfEditingNoteComponent,
    AiPlanBuilderComponent,
    CdkDrag,
    CdkDragHandle,
    CdkDragPlaceholder,
    CdkDropList,
    FormsModule,
    NgTemplateOutlet,
    LucideAngularModule,
    DfButtonComponent,
    DfCardComponent,
    DfIconButtonComponent,
    DfInputComponent,
    DfSelectComponent,
    DfSheetComponent,
    DfStepperInputComponent,
    ExercisePickerSheetComponent,
    SwapExerciseSheetComponent,
  ],
  templateUrl: './plan-manager-sheet.component.html',
  styleUrl: './plan-manager-sheet.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PlanManagerSheetComponent {
  private readonly api = inject(WorkoutsApi);
  private readonly toasts = inject(ToastService);

  readonly open = input.required<boolean>();
  readonly closed = output<void>();
  readonly changed = output<void>();

  protected readonly plusIcon = Plus;
  /** Templates cannot call the global String() directly. */
  protected readonly String = String;
  protected readonly rangeText = rangeText;
  protected readonly fieldOf = fieldOf;
  protected readonly deleteIcon = Trash2;
  protected readonly editIcon = SquarePen;
  protected readonly restoreIcon = ArchiveRestore;
  protected readonly eliteIcon = Star;
  protected readonly targetsIcon = Settings2;
  protected readonly replaceIcon = Repeat;

  protected readonly gripIcon = GripVertical;
  protected readonly plans = signal<WorkoutPlan[]>([]);
  protected readonly archivedPlans = signal<WorkoutPlan[]>([]);
  protected readonly showArchived = signal(false);
  protected readonly selectedPlanId = signal<string | null>(null);
  protected readonly newPlanName = signal('');
  protected readonly newPlanDays = signal(3);
  protected readonly creating = signal(false);
  protected readonly pickerOpen = signal(false);
  protected readonly pickerDayIndex = signal(0);

  /** The one day label (or the plan name, index -1) currently being edited inline. */
  protected readonly editingDayIndex = signal<number | null>(null);
  protected readonly dayLabelDraft = signal('');
  protected readonly editingPlanName = signal(false);
  protected readonly planNameDraft = signal('');

  protected readonly selectedPlan = computed(
    () => this.plans().find((p) => p.id === this.selectedPlanId()) ?? null,
  );

  /** Every place an exercise can be moved to — Extras plus every real day — for the
   * "Move to" select on each plan-exercise row. */
  protected readonly moveOptions = computed<readonly DfSelectOption[]>(() => {
    const plan = this.selectedPlan();
    if (!plan) {
      return [];
    }
    return [
      { value: '0', label: 'Spare' },
      ...plan.dayLabels.map((label, i) => ({ value: String(i + 1), label })),
    ];
  });

  protected readonly editingExerciseId = signal<string | null>(null);
  /** 0 means "no target set" — df-stepper-input has no notion of null, and a target of
   * literally zero sets or reps would be meaningless anyway. */
  protected readonly targetSetsDraft = signal(0);
  protected readonly targetRepsDraft = signal(0);
  /** Top of the rep range; 0 = a single number. */
  protected readonly targetRepsMaxDraft = signal(0);
  /** 0 = use the default rest; the plan manager keeps it simple. */
  protected readonly restDraft = signal(0);
  protected readonly notesDraft = signal('');
  protected readonly swap1Draft = signal('');
  protected readonly swap2Draft = signal('');

  /** The plan exercise being replaced, and its plan. */
  private readonly replacing = signal<{ planId: string; pe: PlanExercise } | null>(null);
  protected readonly replaceTarget = computed<SwapTarget | null>(() => {
    const r = this.replacing();
    return r
      ? { exerciseId: r.pe.exerciseId, name: r.pe.exerciseName, muscleGroups: r.pe.muscleGroups, swaps: r.pe.swaps ?? [] }
      : null;
  });
  /** Exercises already on that day: not offered. */
  protected readonly replaceDayIds = computed(() => {
    const r = this.replacing();
    const plan = r ? this.plans().find((p) => p.id === r.planId) : null;
    return plan && r ? plan.exercises.filter((e) => e.dayIndex === r.pe.dayIndex).map((e) => e.exerciseId) : [];
  });

  protected readonly planOptions = computed<readonly DfSelectOption[]>(() =>
    this.plans().map((p) => ({ value: p.id, label: p.name + (p.isActive ? ' (active)' : '') })),
  );

  constructor() {
    void this.ai.load();
    effect(() => {
      if (this.open()) {
        void this.refresh();
      }
    });
  }

  private async refresh(): Promise<void> {
    const [list, archived] = await Promise.all([
      firstValueFrom(this.api.plans()),
      firstValueFrom(this.api.archivedPlans()),
    ]);
    this.plans.set(list);
    this.archivedPlans.set(archived);
    if (!this.selectedPlanId() && list.length > 0) {
      this.selectedPlanId.set(list.find((p) => p.isActive)?.id ?? list[0].id);
    }
  }

  protected extrasFor(plan: WorkoutPlan): PlanExercise[] {
    return plan.exercises.filter((e) => e.dayIndex === 0);
  }

  protected exercisesForDay(plan: WorkoutPlan, dayIndex: number): PlanExercise[] {
    return plan.exercises.filter((e) => e.dayIndex === dayIndex);
  }

  /**
   * Optimistic, like the habit board's own reorder: the row moves under the finger and
   * the order is sent afterwards, because a drag that waits on a cold API feels broken.
   * A failure reloads the plans, which puts the row back where it came from.
   */
  protected async onExerciseDropped(
    event: CdkDragDrop<{ plan: WorkoutPlan; dayIndex: number }>,
  ): Promise<void> {
    const { plan, dayIndex } = event.container.data;
    if (event.previousIndex === event.currentIndex) {
      return;
    }

    const inDay = this.exercisesForDay(plan, dayIndex);
    const reordered = [...inDay];
    moveItemInArray(reordered, event.previousIndex, event.currentIndex);

    // The plan holds every day in one array, so the moved day's slice is spliced back
    // in place rather than the whole list being rebuilt.
    const others = plan.exercises.filter((e) => e.dayIndex !== dayIndex);
    const updated: WorkoutPlan = { ...plan, exercises: [...others, ...reordered] };
    this.plans.update((plans) => plans.map((p) => (p.id === plan.id ? updated : p)));

    try {
      await firstValueFrom(
        this.api.reorderDay(
          plan.id,
          dayIndex,
          reordered.map((e) => e.id),
        ),
      );
      this.changed.emit();
    } catch {
      this.toasts.show('Could not save that order. Putting it back.', { tone: 'penalty' });
      await this.refresh();
    }
  }

  protected readonly ai = inject(AiStatusService);
  protected readonly session = inject(SessionStore);

  /** An AI plan was saved: show it, so it can be checked and made active. */
  protected async onAiPlanCreated(plan: { id: string }): Promise<void> {
    await this.refresh();
    this.selectedPlanId.set(plan.id);
    this.changed.emit();
  }

  protected async createPlan(): Promise<void> {
    if (this.creating() || !this.newPlanName().trim()) {
      return;
    }
    this.creating.set(true);
    try {
      const plan = await firstValueFrom(
        this.api.createPlan(this.newPlanName().trim(), this.newPlanDays()),
      );
      this.newPlanName.set('');
      this.newPlanDays.set(3);
      await this.refresh();
      this.selectedPlanId.set(plan.id);
      this.changed.emit();
    } finally {
      this.creating.set(false);
    }
  }

  protected async activate(planId: string): Promise<void> {
    await firstValueFrom(this.api.updatePlan(planId, { isActive: true }));
    await this.refresh();
    this.changed.emit();
  }

  protected async archive(planId: string): Promise<void> {
    await firstValueFrom(this.api.archivePlan(planId));
    if (this.selectedPlanId() === planId) {
      this.selectedPlanId.set(null);
    }
    await this.refresh();
    this.changed.emit();
  }

  protected async restore(planId: string): Promise<void> {
    await firstValueFrom(this.api.unarchivePlan(planId));
    await this.refresh();
    this.selectedPlanId.set(planId);
    this.changed.emit();
  }

  protected startRenamingDay(dayIndex: number, currentLabel: string): void {
    this.editingDayIndex.set(dayIndex);
    this.dayLabelDraft.set(currentLabel);
  }

  protected cancelRenamingDay(): void {
    this.editingDayIndex.set(null);
  }

  protected async saveDayLabel(planId: string): Promise<void> {
    const dayIndex = this.editingDayIndex();
    const label = this.dayLabelDraft().trim();
    if (dayIndex === null || !label) {
      return;
    }
    await firstValueFrom(this.api.relabelDay(planId, dayIndex, label));
    this.editingDayIndex.set(null);
    await this.refresh();
    this.changed.emit();
  }

  protected startRenamingPlan(currentName: string): void {
    this.editingPlanName.set(true);
    this.planNameDraft.set(currentName);
  }

  protected cancelRenamingPlan(): void {
    this.editingPlanName.set(false);
  }

  protected async savePlanName(planId: string): Promise<void> {
    const name = this.planNameDraft().trim();
    if (!name) {
      return;
    }
    await firstValueFrom(this.api.updatePlan(planId, { name }));
    this.editingPlanName.set(false);
    await this.refresh();
    this.changed.emit();
  }

  protected openPickerForDay(dayIndex: number): void {
    this.pickerDayIndex.set(dayIndex);
    this.pickerOpen.set(true);
  }

  protected async onExercisePicked(exercise: Exercise): Promise<void> {
    const plan = this.selectedPlan();
    this.pickerOpen.set(false);
    if (!plan) {
      return;
    }
    await firstValueFrom(this.api.addPlanExercise(plan.id, exercise.id, this.pickerDayIndex()));
    await this.refresh();
    this.changed.emit();
  }

  protected async removeExercise(planId: string, planExerciseId: string): Promise<void> {
    await firstValueFrom(this.api.removePlanExercise(planId, planExerciseId));
    await this.refresh();
    this.changed.emit();
  }

  protected async moveToDay(
    planId: string,
    planExerciseId: string,
    dayIndex: string,
  ): Promise<void> {
    await firstValueFrom(this.api.moveExercise(planId, planExerciseId, Number(dayIndex)));
    await this.refresh();
    this.changed.emit();
  }

  protected startReplacing(planId: string, pe: PlanExercise): void {
    this.replacing.set({ planId, pe });
  }

  protected cancelReplacing(): void {
    this.replacing.set(null);
  }

  protected async replaceWith(exercise: Exercise): Promise<void> {
    const r = this.replacing();
    this.replacing.set(null);
    if (!r) return;
    try {
      await firstValueFrom(this.api.replacePlanExercise(r.planId, r.pe.id, exercise.id));
      this.toasts.show(`${exercise.name} replaces ${r.pe.exerciseName}. ${r.pe.exerciseName} is now its closest swap.`);
    } catch {
      this.toasts.show('Could not replace that. Try again.', { tone: 'penalty' });
    }
    await this.refresh();
    this.changed.emit();
  }

  protected swapsText(pe: PlanExercise): string {
    return (pe.swaps ?? []).join(', ');
  }

  protected startEditingExercise(pe: PlanExercise): void {
    this.editingExerciseId.set(pe.id);
    this.targetSetsDraft.set(pe.targetSets ?? 0);
    this.targetRepsDraft.set(pe.targetReps ?? 0);
    this.targetRepsMaxDraft.set(pe.targetRepsMax ?? 0);
    this.restDraft.set(pe.restSeconds ?? 0);
    this.notesDraft.set(pe.notes ?? '');
    this.swap1Draft.set(pe.swaps?.[0] ?? '');
    this.swap2Draft.set(pe.swaps?.[1] ?? '');
  }

  protected cancelEditingExercise(): void {
    this.editingExerciseId.set(null);
  }

  protected async saveExerciseTargets(planId: string): Promise<void> {
    const planExerciseId = this.editingExerciseId();
    if (!planExerciseId) {
      return;
    }
    await firstValueFrom(
      this.api.updatePlanExercise(planId, planExerciseId, {
        targetSets: this.targetSetsDraft() || null,
        targetReps: this.targetRepsDraft() || null,
        targetRepsMax:
          this.targetRepsDraft() && this.targetRepsMaxDraft() > this.targetRepsDraft()
            ? this.targetRepsMaxDraft()
            : null,
        notes: this.notesDraft().trim() || null,
        restSeconds: this.restDraft() || null,
      }),
    );
    const swaps = [this.swap1Draft().trim(), this.swap2Draft().trim()].filter((s) => s.length > 0);
    const pe = this.plans().flatMap((p) => p.exercises).find((e) => e.id === planExerciseId);
    if (pe && swaps.join('|') !== (pe.swaps ?? []).join('|')) {
      await firstValueFrom(this.api.setPlanSwaps(planId, planExerciseId, swaps));
    }
    this.editingExerciseId.set(null);
    await this.refresh();
    this.changed.emit();
  }

  protected toggleArchivedView(): void {
    this.showArchived.update((v) => !v);
  }

  protected close(): void {
    this.closed.emit();
  }
}
