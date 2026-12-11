import { ChangeDetectionStrategy, Component, computed, effect, input, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';

import { ExerciseBoardEntry } from '../../../core/workouts/workouts.types';
import { DfButtonComponent } from '../../../shared/ui/df-button/df-button.component';
import { DfSheetComponent } from '../../../shared/ui/df-sheet/df-sheet.component';
import { DfSwitchComponent } from '../../../shared/ui/df-switch/df-switch.component';

export interface SupersetChoice {
  partner: ExerciseBoardEntry;
  keepInPlan: boolean;
}

/**
 * Pairs this exercise with another on today's list as a superset: alternate a set of
 * each, and rest after the pair. Kept in the plan (every week) or for today only.
 */
@Component({
  selector: 'df-superset-sheet',
  imports: [FormsModule, DfButtonComponent, DfSheetComponent, DfSwitchComponent],
  templateUrl: './superset-sheet.component.html',
  styleUrl: './superset-sheet.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SupersetSheetComponent {
  /** The exercise being paired or unpaired; null when closed. */
  readonly entry = input<ExerciseBoardEntry | null>(null);
  /** Everything on today's list. */
  readonly exercises = input<readonly ExerciseBoardEntry[]>([]);
  /** "Enable edit" is on: a pair can be kept in the plan. */
  readonly editingEnabled = input(false);

  readonly closed = output<void>();
  readonly paired = output<SupersetChoice>();
  readonly unpaired = output<void>();

  protected readonly keepInPlan = signal(false);

  protected readonly partner = computed(() => {
    const id = this.entry()?.supersetPartnerId;
    return id ? (this.exercises().find((e) => e.exerciseId === id) ?? null) : null;
  });

  /** Exercises not yet in a pair, other than this one. */
  protected readonly candidates = computed(() =>
    this.exercises().filter((e) => e.exerciseId !== this.entry()?.exerciseId && !e.supersetPartnerId),
  );

  constructor() {
    effect(() => {
      if (this.entry()) this.keepInPlan.set(false);
    });
  }

  /** Both are plan exercises and editing is on: the pair can live in the plan. */
  protected canKeep(candidate: ExerciseBoardEntry): boolean {
    return this.editingEnabled() && !!this.entry()?.planExerciseId && !!candidate.planExerciseId;
  }

  protected readonly anyKeepable = computed(() => this.candidates().some((c) => this.canKeep(c)));

  protected choose(candidate: ExerciseBoardEntry): void {
    this.paired.emit({ partner: candidate, keepInPlan: this.keepInPlan() && this.canKeep(candidate) });
  }
}
