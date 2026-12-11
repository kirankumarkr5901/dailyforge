import { ChangeDetectionStrategy, Component, computed, effect, inject, input, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { firstValueFrom } from 'rxjs';

import { WorkoutsApi } from '../../../core/workouts/workouts.api';
import { Exercise, ExerciseBoardEntry } from '../../../core/workouts/workouts.types';
import { DfChipComponent } from '../../../shared/ui/df-chip/df-chip.component';
import { DfInputComponent } from '../../../shared/ui/df-input/df-input.component';
import { DfSheetComponent } from '../../../shared/ui/df-sheet/df-sheet.component';
import { equipmentLabel, equipmentTone } from '../equipment-tone';
import { muscleLabel } from '../muscle-groups';

/**
 * "Swap for today": another exercise takes this one's place and targets for this session
 * only. Exercises for the same main muscle come first, then everything else.
 */
@Component({
  selector: 'df-swap-exercise-sheet',
  imports: [FormsModule, DfChipComponent, DfInputComponent, DfSheetComponent],
  templateUrl: './swap-exercise-sheet.component.html',
  styleUrl: './swap-exercise-sheet.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SwapExerciseSheetComponent {
  private readonly api = inject(WorkoutsApi);

  /** The planned exercise being swapped; null when closed. */
  readonly entry = input<ExerciseBoardEntry | null>(null);
  /** Exercises already on today's list: not offered. */
  readonly onBoard = input<readonly string[]>([]);

  readonly closed = output<void>();
  readonly picked = output<Exercise>();

  protected readonly query = signal('');
  private readonly all = signal<Exercise[]>([]);
  protected readonly loading = signal(false);
  protected readonly equipmentTone = equipmentTone;
  protected readonly equipmentLabel = equipmentLabel;

  private readonly mainMuscle = computed(() => this.entry()?.muscleGroups[0] ?? null);
  protected readonly mainMuscleLabel = computed(() => (this.mainMuscle() ? muscleLabel(this.mainMuscle()!) : null));

  private readonly candidates = computed(() => {
    const q = this.query().trim().toLowerCase();
    const skip = new Set([...this.onBoard(), this.entry()?.exerciseId]);
    return this.all().filter(
      (e) => !e.archived && e.kind === 'STRENGTH' && !skip.has(e.id) && (!q || e.name.toLowerCase().includes(q)),
    );
  });

  protected readonly sameMuscle = computed(() => {
    const m = this.mainMuscle();
    return m ? this.candidates().filter((e) => e.muscleGroups[0] === m) : [];
  });

  protected readonly others = computed(() => {
    const m = this.mainMuscle();
    return this.candidates().filter((e) => !m || e.muscleGroups[0] !== m).slice(0, 40);
  });

  constructor() {
    effect(() => {
      if (this.entry()) {
        this.query.set('');
        void this.load();
      }
    });
  }

  private async load(): Promise<void> {
    if (this.all().length > 0) return;
    this.loading.set(true);
    try {
      this.all.set(await firstValueFrom(this.api.searchExercises()));
    } catch {
      this.all.set([]);
    } finally {
      this.loading.set(false);
    }
  }

  protected muscles(e: Exercise): string {
    return e.muscleGroups.map(muscleLabel).join(', ');
  }
}
