import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
} from '@angular/core';
import { FormsModule } from '@angular/forms';
import { HttpErrorResponse } from '@angular/common/http';
import { firstValueFrom } from 'rxjs';

import { ApiError } from '../../../core/api/api.types';
import { LogicalDate } from '../../../core/time/logical-date';
import { WorkoutsApi } from '../../../core/workouts/workouts.api';
import {
  Equipment,
  SetWriteResponse,
  WeightMode,
  WorkoutSet,
} from '../../../core/workouts/workouts.types';
import { ExerciseMeasure, cardioText, fieldOf, isTreadmill, setText, splitSeconds } from '../../../core/workouts/measure';
import { DfButtonComponent } from '../../../shared/ui/df-button/df-button.component';
import { DfSheetComponent } from '../../../shared/ui/df-sheet/df-sheet.component';
import { DfStepperInputComponent } from '../../../shared/ui/df-stepper-input/df-stepper-input.component';
import { WorkoutOutboxService, isOffline } from '../../../core/workouts/workout-outbox.service';

/**
 * Weight / reps / mode, prefilled from the most recent log of the exercise (spec §8.3).
 * Editing an existing set reuses the same form, PATCHing instead of POSTing.
 */
@Component({
  selector: 'df-log-set-sheet',
  imports: [FormsModule, DfButtonComponent, DfSheetComponent, DfStepperInputComponent],
  templateUrl: './log-set-sheet.component.html',
  styleUrl: './log-set-sheet.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class LogSetSheetComponent {
  private readonly api = inject(WorkoutsApi);

  readonly open = input.required<boolean>();
  readonly exerciseId = input<string | null>(null);
  readonly exerciseName = input('');
  readonly equipment = input<Equipment>('BARBELL');
  /** Reps, seconds or metres: what the count field asks for (owner request). */
  readonly measure = input<ExerciseMeasure | null | undefined>('REPS');
  protected readonly field = computed(() => fieldOf(this.measure()));
  readonly date = input<LogicalDate | null>(null);
  readonly planId = input<string | null>(null);
  readonly dayIndex = input<number | null>(null);
  /** Set to edit in place, or null when logging a brand new set. */
  readonly editingSet = input<WorkoutSet | null>(null);
  /** Seeds sensible defaults from the last set logged for this exercise. */
  readonly lastSet = input<WorkoutSet | null>(null);

  readonly closed = output<void>();
  /** One entry per set actually written — always one when editing, possibly several
   * when logging fresh sets at once. */
  readonly saved = output<SetWriteResponse[]>();
  /** Sets saved on this phone because there was no signal; they send when it returns. */
  readonly queued = output<number>();

  private readonly outbox = inject(WorkoutOutboxService);

  protected readonly weight = signal(0);
  protected readonly weightMode = signal<WeightMode>('COMBINED');
  protected readonly addedWeight = signal(0);
  protected readonly reps = signal(8);
  /** How many identical sets to log in one go — logging is one tap per exercise, not
   * one tap per set, the same way a gym-goer says "three sets of eight" once. Always 1
   * when editing an existing set, since that always edits exactly the one set. */
  protected readonly setCount = signal(1);
  protected readonly saving = signal(false);
  protected readonly error = signal<string | null>(null);

  protected readonly isBodyweight = computed(() => this.equipment() === 'BODYWEIGHT');
  /** Timed sets take minutes and seconds (owner request 2026-12-12); reps holds the total seconds. */
  protected readonly isTimed = computed(() => this.measure() === 'TIME');
  protected readonly minutes = computed(() => splitSeconds(this.reps()).min);
  protected readonly secondsPart = computed(() => splitSeconds(this.reps()).sec);
  /** Treadmill or incline exercises also take incline, speed and distance, all optional. */
  protected readonly treadmill = computed(() => isTreadmill(this.exerciseName(), this.measure()));
  protected readonly incline = signal<number | null>(null);
  protected readonly speed = signal<number | null>(null);
  protected readonly distance = signal<number | null>(null);

  protected setMinutes(min: number): void {
    this.reps.set(Math.max(0, Math.round(min || 0)) * 60 + this.secondsPart());
  }

  protected setSeconds(sec: number): void {
    this.reps.set(this.minutes() * 60 + Math.min(59, Math.max(0, Math.round(sec || 0))));
  }

  /** Zero reads as "not entered", so an untouched field sends nothing. */
  private cardio(): { inclinePct: number | null; speedKmh: number | null; distanceKm: number | null } {
    if (!this.treadmill()) return { inclinePct: null, speedKmh: null, distanceKm: null };
    const v = (n: number | null) => (n == null || n <= 0 ? null : n);
    return { inclinePct: v(this.incline()), speedKmh: v(this.speed()), distanceKm: v(this.distance()) };
  }
  protected readonly isEditing = computed(() => this.editingSet() !== null);

  protected readonly computedTotal = computed(() => {
    if (this.isBodyweight()) {
      return this.addedWeight();
    }
    return this.weightMode() === 'SINGLE' ? this.weight() * 2 : this.weight();
  });

  /**
   * What the form last held when this component filled it, so a seed arriving late —
   * history is fetched after the sheet opens — can tell "still as I left it" from "the
   * user has started typing" and only overwrite the former.
   */
  private lastFilled: {
    weight: number;
    weightMode: WeightMode;
    addedWeight: number;
    reps: number;
  } | null = null;

  constructor() {
    effect(() => {
      if (!this.open()) {
        this.lastFilled = null;
        return;
      }
      this.error.set(null);
      const editing = this.editingSet();
      const seed = editing ?? this.lastSet();

      if (this.lastFilled && !untracked(() => this.isUntouched())) {
        // The user has already changed something; a late seed must not undo it.
        return;
      }

      const next = seed
        ? {
            weight: seed.enteredWeight,
            weightMode: seed.weightMode,
            addedWeight: seed.addedWeight ?? 0,
            reps: seed.reps,
          }
        : {
            weight: 0,
            weightMode: 'COMBINED' as WeightMode,
            addedWeight: 0,
            // A first hold starts at 30 s (a treadmill at 20 min) and a first carry at 20 m, not "8".
            reps: this.measure() === 'TIME' ? (this.treadmill() ? 1200 : 30) : this.measure() === 'DISTANCE' ? 20 : 8,
          };
      this.weight.set(next.weight);
      this.weightMode.set(next.weightMode);
      this.addedWeight.set(next.addedWeight);
      this.reps.set(next.reps);
      this.setCount.set(1);
      this.incline.set(seed?.inclinePct ?? null);
      this.speed.set(seed?.speedKmh ?? null);
      this.distance.set(editing ? (editing.distanceKm ?? null) : null);
      this.lastFilled = next;
    });
  }

  private isUntouched(): boolean {
    const f = this.lastFilled;
    return (
      f !== null &&
      this.weight() === f.weight &&
      this.weightMode() === f.weightMode &&
      this.addedWeight() === f.addedWeight &&
      this.reps() === f.reps &&
      this.setCount() === 1
    );
  }

  protected async save(): Promise<void> {
    if (this.saving()) {
      return;
    }
    this.saving.set(true);
    this.error.set(null);
    try {
      const editing = this.editingSet();
      if (editing) {
        const response = await firstValueFrom(
          this.api.updateSet(
            editing.id,
            {
              enteredWeight: this.isBodyweight() ? undefined : this.weight(),
              weightMode: this.weightMode(),
              addedWeight: this.isBodyweight() ? this.addedWeight() : undefined,
              reps: this.reps(),
              ...this.cardio(),
            },
            editing.version,
          ),
        );
        this.saved.emit([response]);
      } else {
        // Sequential, not parallel: each write reconciles PRs against the ones before
        // it in the same request (the backend has no bulk endpoint), so a second set
        // that beats the first as this exercise's new PR has to see the first already
        // landed. Whatever lands is emitted even if a later one in the batch fails —
        // sets already saved on the server must not silently vanish from the UI.
        const responses: SetWriteResponse[] = [];
        let queued = 0;
        try {
          for (let i = 0; i < this.setCount(); i++) {
            const clientId = this.outbox.newId();
            const payload = {
              date: this.date()!,
              exerciseId: this.exerciseId()!,
              planId: this.planId(),
              dayIndex: this.dayIndex(),
              enteredWeight: this.isBodyweight() ? undefined : this.weight(),
              weightMode: this.weightMode(),
              addedWeight: this.isBodyweight() ? this.addedWeight() : undefined,
              reps: this.reps(),
              clientId,
              ...this.cardio(),
            };
            // Once one set has gone to the queue, the rest follow it there, so they
            // reach the server in the order they were done.
            if (queued > 0) {
              this.outbox.enqueue({ kind: 'set', clientId, payload, label: this.pendingLabel() });
              queued++;
              continue;
            }
            try {
              responses.push(await firstValueFrom(this.api.logSet(payload)));
            } catch (error) {
              if (!isOffline(error)) throw error;
              this.outbox.enqueue({ kind: 'set', clientId, payload, label: this.pendingLabel() });
              queued++;
            }
          }
        } finally {
          if (responses.length > 0) {
            this.saved.emit(responses);
          }
          if (queued > 0) {
            this.queued.emit(queued);
          }
        }
      }
    } catch (error) {
      this.error.set(this.messageFor(error));
    } finally {
      this.saving.set(false);
    }
  }

  protected close(): void {
    this.closed.emit();
  }

  /** "60 kg × 8" or "+10 kg · 45 s", the way the card labels a set. */
  private pendingLabel(): string {
    const m = this.measure();
    const timed = !!m && m !== 'REPS';
    if (this.isBodyweight()) {
      const added = this.addedWeight();
      return setText(
        added > 0 ? (timed ? `+${added} kg` : `BW + ${added} kg`) : timed ? null : 'BW',
        this.reps(),
        m,
      );
    }
    const total = this.weightMode() === 'SINGLE' ? this.weight() * 2 : this.weight();
    const text = setText(timed && total === 0 ? null : `${total} kg`, this.reps(), m);
    const cardio = cardioText(this.cardio());
    return cardio ? `${text} · ${cardio}` : text;
  }

  private messageFor(error: unknown): string {
    if (error instanceof HttpErrorResponse) {
      const body = error.error as ApiError | null;
      if (body?.code === 'ENTRY_LOCKED') {
        return 'This day can no longer be changed.';
      }
      if (body?.code === 'OUT_OF_RANGE') {
        return body.message || 'That looks out of range. Check the value.';
      }
      if (body?.code === 'DAILY_CAP_REACHED') {
        return "You've reached today's cap for workouts. It resets tomorrow.";
      }
      return body?.message ?? 'That did not save. Check your connection and try again.';
    }
    return 'That did not save. Check your connection and try again.';
  }
}
