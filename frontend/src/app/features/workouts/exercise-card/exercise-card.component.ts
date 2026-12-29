import { ChangeDetectionStrategy, Component, computed, input, output, inject, signal } from '@angular/core';
import {
  ChevronDown,
  CircleCheck,
  Crosshair,
  History,
  Link2,
  Repeat,
  Repeat1,
  Flame,
  LucideAngularModule,
  Plus,
  RotateCcw,
  SkipForward,
  SquarePen,
  Trash2,
  TrendingUp,
} from 'lucide-angular';

import { ExerciseBoardEntry, SKIP_REASON_LABELS, SkipReason, WorkoutSet } from '../../../core/workouts/workouts.types';
import { amount, cardioText, rangeText, setText } from '../../../core/workouts/measure';
import { DfButtonComponent } from '../../../shared/ui/df-button/df-button.component';
import { DfCardComponent } from '../../../shared/ui/df-card/df-card.component';
import { DfChipComponent } from '../../../shared/ui/df-chip/df-chip.component';
import { DfIconButtonComponent } from '../../../shared/ui/df-icon-button/df-icon-button.component';
import { equipmentLabel, equipmentTone } from '../equipment-tone';
import { typeLabel } from '../../../core/workouts/exercise-type';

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

  /** One line instead of the whole card; tapping the name switches. */
  readonly folded = input(false);
  readonly foldToggled = output<void>();
  protected readonly chevronIcon = ChevronDown;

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
  /** Whether this exercise may be skipped today: a plan-day exercise, within the day's skip limit. */
  readonly canSkip = input(false);
  /** Skip it for this session, with an optional reason. */
  readonly skipRequested = output<SkipReason | null>();
  /** Whether "Swap for today" is offered: a planned exercise not started and not already swapped. */
  readonly canSwap = input(false);
  /** Whether the superset button shows: today's session can hold pairs. */
  readonly canPair = input(false);
  /** Its superset partner's name today, or null. */
  readonly supersetPartnerName = input<string | null>(null);
  readonly swapRequested = output<void>();
  readonly unswapRequested = output<void>();
  readonly supersetRequested = output<void>();
  protected readonly swapIcon = Repeat;
  protected readonly againIcon = Repeat1;
  protected readonly warmupIcon = Flame;

  /** "Same again": logs the last set of today once more. */
  readonly sameAgainRequested = output<void>();
  /** True while that set is saving, so a double tap logs one set. */
  readonly sameAgainBusy = input(false);
  /** The warm-up ramp for the day's first lift; null on every other card. */
  readonly warmup = input<readonly { label: string }[] | null>(null);
  /** Which warm-up steps are ticked (indexes). */
  readonly warmupDone = input<readonly number[]>([]);
  readonly warmupToggled = output<number>();

  /** Today's last set, for "Same again". */
  protected readonly lastSet = computed(() => {
    const sets = this.entry().sets;
    return sets.length > 0 ? sets[sets.length - 1] : null;
  });
  protected readonly pairIcon = Link2;

  protected readonly skipIcon = SkipForward;
  /** The reason chips are open, after "Skip today". */
  protected readonly choosingSkip = signal(false);
  protected readonly skipReasons = Object.entries(SKIP_REASON_LABELS) as [SkipReason, string][];
  protected readonly skipLabel = computed(() => {
    const reason = this.entry().skipReason;
    return reason ? `Skipped · ${SKIP_REASON_LABELS[reason]}` : 'Skipped today';
  });

  protected skip(reason: SkipReason | null): void {
    this.choosingSkip.set(false);
    this.skipRequested.emit(reason);
  }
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
  protected readonly typeLabel = typeLabel;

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
      parts.push(rangeText(targetReps, targetRepsMax, this.entry().measure));
    }
    if (rest !== null) parts.push(`rest ${this.restLabel(rest)}`);
    return parts.join(' · ');
  });

  /** The folded line: "0 / 3 · 8–12 reps", or how a finished one ended. */
  protected readonly foldedSummary = computed(() => {
    const { targetSets, targetReps, targetRepsMax, skipped, measure } = this.entry();
    if (skipped) return 'Skipped';
    const done = this.setCount();
    if (this.state() === 'done') return `${done} ${done === 1 ? 'set' : 'sets'}`;
    const sets = targetSets ? `${done} / ${targetSets}` : done > 0 ? `${done} ${done === 1 ? 'set' : 'sets'}` : '';
    return [sets, targetReps ? rangeText(targetReps, targetRepsMax, measure) : ''].filter(Boolean).join(' · ');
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
    const m = entry.measure;
    const last = `Last time ${p.lastSets} sets of ${amount(p.lastReps, m)} at ${label(p.lastWeightKg)}`;
    // A hold or a carry gets more time or distance first, then weight (owner decision).
    if (p.suggestedAmount) {
      return `${last}, on target. Try ${amount(p.suggestedAmount, m)} at the same weight.`;
    }
    return `${last}, most sets at the top. Try ${label(p.suggestedWeightKg)}.`;
  });

  private weightLabel(kg: number): string {
    return this.entry().equipment === 'BODYWEIGHT'
      ? kg > 0
        ? `BW + ${kg} kg`
        : 'bodyweight'
      : `${kg} kg`;
  }

  /**
   * The weight part of a set or record. Bodyweight counts only what's added (a record
   * compares added weight, never body weight); a hold with nothing added shows no weight.
   */
  private weightPart(totalKg: number, perHand: boolean, added: number | null): string | null {
    const m = this.entry().measure;
    if (this.entry().equipment === 'BODYWEIGHT') {
      const kg = added ?? totalKg;
      if (kg > 0) return m && m !== 'REPS' ? `+${kg} kg` : `BW + ${kg} kg`;
      return m && m !== 'REPS' ? null : 'BW';
    }
    // Per hand (owner request): "(2 × 10 kg)", not the 20 kg total the record compares.
    if (perHand) return perHandLabel(totalKg / 2);
    return totalKg > 0 ? `${totalKg} kg` : null;
  }

  protected prLabel(pr: { totalWeightKg: number; reps: number; perHand?: boolean } | null): string {
    if (!pr) {
      return '—';
    }
    return setText(
      this.weightPart(pr.totalWeightKg, !!pr.perHand, null),
      pr.reps,
      this.entry().measure,
    );
  }

  protected setLabel(set: WorkoutSet): string {
    const perHand = set.weightMode === 'SINGLE' && this.entry().equipment !== 'BODYWEIGHT';
    const total = perHand ? set.enteredWeight * 2 : set.totalWeightKg;
    const text = setText(
      this.weightPart(total, perHand, set.addedWeight),
      set.reps,
      this.entry().measure,
    );
    const cardio = cardioText(set);
    return cardio ? `${text} · ${cardio}` : text;
  }
}

/** One hand's weight, written as both hands: "(2 × 10 kg)". */
function perHandLabel(eachHandKg: number): string {
  return `(2 × ${Math.round(eachHandKg * 100) / 100} kg)`;
}
