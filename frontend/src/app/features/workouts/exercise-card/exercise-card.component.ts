import { ChangeDetectionStrategy, Component, computed, input, output, inject } from '@angular/core';
import {
  CircleCheck,
  Crosshair,
  History,
  LucideAngularModule,
  Plus,
  RotateCcw,
  SquarePen,
  Trash2,
  TrendingUp,
} from 'lucide-angular';

import { ExerciseBoardEntry, WorkoutSet } from '../../../core/workouts/workouts.types';
import { DfButtonComponent } from '../../../shared/ui/df-button/df-button.component';
import { DfCardComponent } from '../../../shared/ui/df-card/df-card.component';
import { DfChipComponent } from '../../../shared/ui/df-chip/df-chip.component';
import { DfIconButtonComponent } from '../../../shared/ui/df-icon-button/df-icon-button.component';
import { equipmentLabel, equipmentTone } from '../equipment-tone';

import { SessionStore } from '../../../core/auth/session.store';
/**
 * One exercise's log card (spec §8.3): PRs, logged sets, and the Log action. A card
 * with at least one set gets the "done" treatment — the parent is what actually moves
 * it to the bottom of the list, since ordering is a property of the whole board, not
 * of one card.
 */
@Component({
  selector: 'df-exercise-card',
  imports: [
    LucideAngularModule,
    DfButtonComponent,
    DfCardComponent,
    DfChipComponent,
    DfIconButtonComponent,
  ],
  templateUrl: './exercise-card.component.html',
  styleUrl: './exercise-card.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { '[class]': '"exercise-card--" + state()' },
})
export class ExerciseCardComponent {
  protected readonly session = inject(SessionStore);
  readonly entry = input.required<ExerciseBoardEntry>();
  /** Sets logged with no signal for this card, waiting on the phone to be sent. */
  readonly pendingSets = input<readonly string[]>([]);

  /** Sets on the server plus the ones waiting on the phone. */
  private readonly setCount = computed(() => this.entry().sets.length + this.pendingSets().length);

  readonly logRequested = output<void>();
  readonly editSetRequested = output<WorkoutSet>();
  readonly deleteSetRequested = output<WorkoutSet>();
  readonly historyRequested = output<void>();
  /** Only ever emitted for an exercise the viewer owns; the template guards it. */
  readonly editRequested = output<void>();
  /** "I am finished with this one." */
  readonly completeRequested = output<void>();
  /** Taking that back. */
  readonly reopenRequested = output<void>();
  /** Edit this exercise's target sets, reps and rest. Only offered on a planned day with editing on. */
  readonly targetsRequested = output<void>();

  protected readonly plusIcon = Plus;
  protected readonly editIcon = SquarePen;
  protected readonly deleteIcon = Trash2;
  protected readonly doneIcon = CircleCheck;
  protected readonly historyIcon = History;
  protected readonly reopenIcon = RotateCcw;
  protected readonly upIcon = TrendingUp;
  protected readonly targetsIcon = Crosshair;

  protected readonly equipmentTone = equipmentTone;
  protected readonly equipmentLabel = equipmentLabel;

  /**
   * Three states, and the middle one is the point.
   *
   * "Done" used to mean "has at least one set", which conflated an exercise you are
   * halfway through with one you have finished — and sank the card you were actively
   * working on to the bottom the moment you logged your first set.
   */
  protected readonly state = computed<'todo' | 'in-progress' | 'done'>(() => {
    const entry = this.entry();
    if (entry.completedAt) {
      return 'done';
    }
    return this.setCount() > 0 ? 'in-progress' : 'todo';
  });

  protected readonly done = computed(() => this.state() === 'done');

  /**
   * One bubble per planned set, filled as sets are logged. Extra sets past the target
   * get their own filled bubbles, so the row never under-reports what was done.
   */
  protected readonly bubbles = computed<boolean[] | null>(() => {
    const { targetSets } = this.entry();
    const done = this.setCount();
    if (!targetSets) {
      return null;
    }
    return Array.from({ length: Math.max(targetSets, done) }, (_, i) => i < done);
  });

  protected readonly targetLabel = computed<string | null>(() => {
    const { targetSets, targetReps, targetRepsMax } = this.entry();
    const sets = { length: this.setCount() };
    // `!= null` and a number check, not `!== null`: a server without rest times sends no
    // field at all, and formatting `undefined` is how the card once showed "NaN:NaN".
    const rest = typeof this.entry().restSeconds === 'number' ? this.entry().restSeconds : null;
    if (!targetSets && !targetReps && rest === null) {
      return null;
    }
    const parts = [targetSets ? `${sets.length} / ${targetSets} sets` : `${sets.length} sets`];
    if (targetReps) {
      parts.push(
        targetRepsMax && targetRepsMax > targetReps
          ? `${targetReps}–${targetRepsMax} reps`
          : `${targetReps} reps`,
      );
    }
    if (rest !== null) parts.push(`rest ${this.restLabel(rest)}`);
    return parts.join(' · ');
  });

  private restLabel(seconds: number): string {
    return seconds < 60
      ? `${seconds}s`
      : `${Math.floor(seconds / 60)}:${String(seconds % 60).padStart(2, '0')}`;
  }

  /** Shown until work on the exercise starts; once you are lifting, it has done its job. */
  protected readonly hint = computed<string | null>(() => {
    const entry = this.entry();
    const p = entry.progression;
    if (!p || entry.sets.length > 0 || entry.completedAt) {
      return null;
    }
    // Per hand (owner request): "(2 × 10 kg)", like the sets, not the 20 kg total.
    const label = (kg: number) => (p.perHand ? perHandLabel(kg / 2) : this.weightLabel(kg));
    return `Last time ${p.lastSets} × ${p.lastReps} at ${label(p.lastWeightKg)}, every set on target. Try ${label(p.suggestedWeightKg)}.`;
  });

  private weightLabel(kg: number): string {
    return this.entry().equipment === 'BODYWEIGHT'
      ? kg > 0
        ? `BW + ${kg} kg`
        : 'bodyweight'
      : `${kg} kg`;
  }

  protected prLabel(pr: { totalWeightKg: number; reps: number; perHand?: boolean } | null): string {
    if (!pr) {
      return '—';
    }
    if (this.entry().equipment === 'BODYWEIGHT') {
      return pr.totalWeightKg > 0 ? `BW + ${pr.totalWeightKg} kg × ${pr.reps}` : `BW × ${pr.reps}`;
    }
    if (pr.perHand) {
      return `${perHandLabel(pr.totalWeightKg / 2)} × ${pr.reps}`;
    }
    return `${pr.totalWeightKg} kg × ${pr.reps}`;
  }

  protected setLabel(set: WorkoutSet): string {
    if (this.entry().equipment === 'BODYWEIGHT') {
      const added = set.addedWeight ?? 0;
      return added > 0 ? `BW + ${added} kg × ${set.reps}` : `BW × ${set.reps}`;
    }
    // Per hand (owner request): "(2 × 10 kg)", not the 20 kg total the record compares.
    if (set.weightMode === 'SINGLE') {
      return `${perHandLabel(set.enteredWeight)} × ${set.reps}`;
    }
    return `${set.totalWeightKg} kg × ${set.reps}`;
  }
}

/** One hand's weight, written as both hands: "(2 × 10 kg)". */
function perHandLabel(eachHandKg: number): string {
  return `(2 × ${Math.round(eachHandKg * 100) / 100} kg)`;
}
