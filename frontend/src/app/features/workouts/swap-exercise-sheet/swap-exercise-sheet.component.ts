import { ChangeDetectionStrategy, Component, computed, effect, inject, input, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { firstValueFrom } from 'rxjs';

import { WorkoutsApi } from '../../../core/workouts/workouts.api';
import { Exercise } from '../../../core/workouts/workouts.types';
import { DfChipComponent } from '../../../shared/ui/df-chip/df-chip.component';
import { DfInputComponent } from '../../../shared/ui/df-input/df-input.component';
import { DfSheetComponent } from '../../../shared/ui/df-sheet/df-sheet.component';
import { equipmentLabel, equipmentTone } from '../equipment-tone';
import { muscleLabel } from '../muscle-groups';

/** The exercise being swapped or replaced. */
export interface SwapTarget {
  exerciseId: string;
  name: string;
  muscleGroups: string[];
  /** The plan's stand-ins, closest first. */
  swaps: string[];
}

/**
 * "Swap for today" (another exercise takes this one's place and targets for this session
 * only) or, in plan mode, "Replace in plan". The plan's own swaps come first, then
 * exercises for the same main muscle, then everything else. A plan swap not in the library
 * yet is created on pick, made like the original.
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

  /** The exercise being swapped; null when closed. */
  readonly entry = input<SwapTarget | null>(null);
  /** Today only, or a change to the plan. */
  readonly mode = input<'today' | 'plan'>('today');
  /** Exercises already on today's list (or the plan day): not offered. */
  readonly onBoard = input<readonly string[]>([]);

  readonly closed = output<void>();
  readonly picked = output<Exercise>();

  protected readonly query = signal('');
  private readonly all = signal<Exercise[]>([]);
  protected readonly loading = signal(false);
  /** The plan swap being looked up or created. */
  protected readonly resolving = signal<string | null>(null);
  protected readonly error = signal<string | null>(null);

  protected readonly heading = computed(() =>
    this.mode() === 'plan' ? `Replace ${this.entry()?.name ?? ''}` : `Swap ${this.entry()?.name ?? ''} for today`,
  );

  /** The plan's swaps, unless the search hides them. */
  protected readonly planSwaps = computed(() => {
    const q = this.query().trim().toLowerCase();
    const self = this.entry()?.name.toLowerCase();
    return (this.entry()?.swaps ?? []).filter((n) => n.toLowerCase() !== self && (!q || n.toLowerCase().includes(q)));
  });
  protected readonly equipmentTone = equipmentTone;
  protected readonly equipmentLabel = equipmentLabel;

  private readonly mainMuscle = computed(() => this.entry()?.muscleGroups[0] ?? null);
  protected readonly mainMuscleLabel = computed(() => (this.mainMuscle() ? muscleLabel(this.mainMuscle()!) : null));

  private readonly candidates = computed(() => {
    const q = this.query().trim().toLowerCase();
    const skip = new Set([...this.onBoard(), this.entry()?.exerciseId]);
    // Named above already, so not listed twice.
    const swaps = new Set((this.entry()?.swaps ?? []).map((n) => n.toLowerCase()));
    return this.all().filter(
      (e) =>
        !e.archived &&
        e.kind === 'STRENGTH' &&
        !skip.has(e.id) &&
        !swaps.has(e.name.toLowerCase()) &&
        (!q || e.name.toLowerCase().includes(q)),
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
        this.error.set(null);
        this.resolving.set(null);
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

  /** A plan swap: found in the library, or made like the original the first time. */
  protected async pickSwap(name: string): Promise<void> {
    const target = this.entry();
    if (!target || this.resolving()) return;
    this.resolving.set(name);
    this.error.set(null);
    try {
      const exercise = await firstValueFrom(this.api.resolveExercise(name, target.exerciseId));
      if (this.onBoard().includes(exercise.id)) {
        this.error.set(`${exercise.name} is already on ${this.mode() === 'plan' ? 'this day' : "today's list"}.`);
        return;
      }
      this.picked.emit(exercise);
    } catch {
      this.error.set('Could not find that exercise. Try again.');
    } finally {
      this.resolving.set(null);
    }
  }

  protected muscles(e: Exercise): string {
    return e.muscleGroups.map(muscleLabel).join(', ');
  }
}
