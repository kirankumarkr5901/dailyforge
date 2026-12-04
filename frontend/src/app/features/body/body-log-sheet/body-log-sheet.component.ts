import {
  ChangeDetectionStrategy,
  Component,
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
import { BodyApi } from '../../../core/body/body.api';
import {
  BodyMetric,
  MEASUREMENT_GROUPS,
  MEASUREMENTS,
  MeasurementKey,
} from '../../../core/body/body.types';

/** Every measurement at 0, meaning "not measured". */
function emptyTape(): Record<MeasurementKey, number> {
  return Object.fromEntries(MEASUREMENTS.map((m) => [m.key, 0])) as Record<MeasurementKey, number>;
}
import { LogicalDate } from '../../../core/time/logical-date';
import { DfButtonComponent } from '../../../shared/ui/df-button/df-button.component';
import { DfInputComponent } from '../../../shared/ui/df-input/df-input.component';
import { DfSheetComponent } from '../../../shared/ui/df-sheet/df-sheet.component';
import { DfStepperInputComponent } from '../../../shared/ui/df-stepper-input/df-stepper-input.component';

/** Weight (and optional body fat), with a date — height comes from Settings unless overridden here (spec §8.8). */
@Component({
  selector: 'df-body-log-sheet',
  imports: [
    FormsModule,
    DfButtonComponent,
    DfInputComponent,
    DfSheetComponent,
    DfStepperInputComponent,
  ],
  templateUrl: './body-log-sheet.component.html',
  styleUrl: './body-log-sheet.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class BodyLogSheetComponent {
  private readonly api = inject(BodyApi);

  readonly open = input.required<boolean>();
  readonly date = input<LogicalDate | null>(null);
  /** Past logs, oldest first: the sheet starts from the latest figures (owner request). */
  readonly entries = input<readonly BodyMetric[]>([]);

  readonly closed = output<void>();
  readonly saved = output<BodyMetric>();

  protected readonly weightKg = signal(70);
  protected readonly heightCm = signal(0);
  protected readonly bodyFatPct = signal(0);
  protected readonly note = signal('');
  /** Folded by default: most days are a weigh-in only. 0 means "not measured". */
  protected readonly showTape = signal(false);
  /** Grouped Body, Arms, Legs so thirteen numbers stay easy to find on a phone. */
  protected readonly groups = MEASUREMENT_GROUPS.map((group) => ({
    group,
    sites: MEASUREMENTS.filter((m) => m.group === group),
  }));
  protected readonly tape = signal<Record<MeasurementKey, number>>(emptyTape());

  /**
   * What the sheet was filled with. A measurement is sent only when it differs from this,
   * so carrying last week's waist over doesn't log it again as measured today.
   */
  private prefilledTape: Record<MeasurementKey, number> = emptyTape();
  private prefilledFat = { value: 0, date: null as LogicalDate | null };

  constructor() {
    effect(() => {
      if (this.open()) untracked(() => this.prefill());
    });
  }

  /** The latest weight, height override, body fat and each measurement, from earlier logs. */
  private prefill(): void {
    const newestFirst = [...this.entries()].reverse();
    const latest = newestFirst[0];
    if (latest) this.weightKg.set(latest.weightKg);
    this.heightCm.set(newestFirst.find((e) => e.heightCm !== null)?.heightCm ?? 0);
    const fat = newestFirst.find((e) => e.bodyFatPct !== null);
    this.prefilledFat = { value: fat?.bodyFatPct ?? 0, date: fat?.date ?? null };
    this.bodyFatPct.set(this.prefilledFat.value);
    const tape = emptyTape();
    for (const key of Object.keys(tape) as MeasurementKey[]) {
      tape[key] = newestFirst.find((e) => e[key] !== null)?.[key] ?? 0;
    }
    this.prefilledTape = { ...tape };
    this.tape.set(tape);
  }

  protected setTape(key: MeasurementKey, value: number): void {
    this.tape.update((t) => ({ ...t, [key]: value }));
  }
  protected readonly saving = signal(false);
  protected readonly error = signal<string | null>(null);

  protected async save(): Promise<void> {
    if (this.saving()) {
      return;
    }
    this.saving.set(true);
    this.error.set(null);
    try {
      const metric = await firstValueFrom(
        this.api.log({
          date: this.date()!,
          weightKg: this.weightKg(),
          heightCm: this.heightCm() > 0 ? this.heightCm() : undefined,
          // Sent when changed, or when it was this same day's figure (so a re-log keeps it).
          bodyFatPct:
            this.bodyFatPct() > 0 &&
            (this.bodyFatPct() !== this.prefilledFat.value ||
              this.prefilledFat.date === this.date())
              ? this.bodyFatPct()
              : undefined,
          note: this.note().trim() || undefined,
          ...Object.fromEntries(
            Object.entries(this.tape()).filter(
              ([k, v]) => v > 0 && v !== this.prefilledTape[k as MeasurementKey],
            ),
          ),
        }),
      );
      this.saved.emit(metric);
      this.note.set('');
      this.tape.set(emptyTape());
      this.showTape.set(false);
    } catch (error) {
      this.error.set(this.messageFor(error));
    } finally {
      this.saving.set(false);
    }
  }

  protected close(): void {
    this.closed.emit();
  }

  private messageFor(error: unknown): string {
    if (error instanceof HttpErrorResponse) {
      const body = error.error as ApiError | null;
      return body?.message ?? 'That did not save. Check your connection and try again.';
    }
    return 'That did not save. Check your connection and try again.';
  }
}
