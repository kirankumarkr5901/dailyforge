import { HttpErrorResponse } from '@angular/common/http';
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
import { firstValueFrom } from 'rxjs';

import { AiStatusService } from '../../../core/ai/ai-status.service';
import { SessionStore } from '../../../core/auth/session.store';
import { SCALE_FIELDS, ScaleApi, ScaleField, ScaleReading } from '../../../core/body/scale.api';
import { shrink } from '../../../core/photos/photos.api';
import { LogicalDate, formatLong } from '../../../core/time/logical-date';
import { DfButtonComponent } from '../../../shared/ui/df-button/df-button.component';
import { DfCardComponent } from '../../../shared/ui/df-card/df-card.component';
import { DfDateStepperComponent } from '../../../shared/ui/df-date-stepper/df-date-stepper.component';
import { DfSheetComponent } from '../../../shared/ui/df-sheet/df-sheet.component';
import { DfStepperInputComponent } from '../../../shared/ui/df-stepper-input/df-stepper-input.component';
import { ToastService } from '../../../shared/ui/df-toast/toast.service';
import { DfDisclosureComponent } from '../../../shared/ui/df-disclosure/df-disclosure.component';

type Figures = Record<ScaleField, number>;

function emptyFigures(): Figures {
  return Object.fromEntries(SCALE_FIELDS.map((f) => [f.key, 0])) as Figures;
}

/** A screenshot the phone can't shrink (HEIC) goes as it is, under the server's 12 MB. */
const MAX_ORIGINAL_BYTES = 11 * 1024 * 1024;

/**
 * Smart-scale readings on the Body screen (owner request): the latest figures and how
 * each moved since the reading before, and a sheet to add one, typed or read from a
 * screenshot of the scale's app by the AI and checked before saving.
 */
@Component({
  selector: 'df-scale-card',
  imports: [
    DfDisclosureComponent,
    FormsModule,
    DfButtonComponent,
    DfCardComponent,
    DfDateStepperComponent,
    DfSheetComponent,
    DfStepperInputComponent,
  ],
  templateUrl: './scale-card.component.html',
  styleUrl: './scale-card.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ScaleCardComponent {
  private readonly api = inject(ScaleApi);
  private readonly toasts = inject(ToastService);
  protected readonly session = inject(SessionStore);
  protected readonly ai = inject(AiStatusService);

  readonly today = input.required<LogicalDate>();
  /** Changes when a weight was logged elsewhere on the page: read the readings again. */
  readonly version = input(0);
  /** A reading was saved: the page refreshes what depends on it. */
  readonly saved = output<void>();

  protected readonly fields = SCALE_FIELDS;
  protected readonly readings = signal<ScaleReading[] | null>(null);

  protected readonly latest = computed(() => this.readings()?.[0] ?? null);
  protected readonly previous = computed(() => this.readings()?.[1] ?? null);

  /** A week or more since the last reading: time for this week's. */
  protected readonly due = computed(() => {
    const last = this.latest();
    if (!last) return false;
    const days = (Date.parse(this.today()) - Date.parse(last.date)) / 86_400_000;
    return days >= 7;
  });

  protected readonly tiles = computed(() => {
    const last = this.latest();
    if (!last) return [];
    const before = this.previous();
    return SCALE_FIELDS.filter((f) => last[f.key] !== null).map((f) => {
      const value = Number(last[f.key]);
      const was = before?.[f.key];
      const change =
        was === null || was === undefined
          ? null
          : Math.round((value - Number(was)) * 10 ** f.decimals) / 10 ** f.decimals + 0;
      const tone =
        change === null || change === 0 || !f.better
          ? 'flat'
          : change > 0 === (f.better === 'up')
            ? 'good'
            : 'bad';
      return { ...f, value, change, tone };
    });
  });

  // The sheet.
  protected readonly open = signal(false);
  protected readonly date = signal<LogicalDate | null>(null);
  protected readonly figures = signal<Figures>(emptyFigures());
  protected readonly reading = signal(false);
  protected readonly saving = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly filled = computed(() => Object.values(this.figures()).some((v) => v > 0));

  constructor() {
    effect(() => {
      this.version();
      if (this.session.isAuthenticated()) {
        untracked(() => {
          void this.load();
          void this.ai.load();
        });
      }
    });
  }

  private async load(): Promise<void> {
    try {
      this.readings.set((await firstValueFrom(this.api.list())).readings);
    } catch {
      this.readings.set([]);
    }
  }

  protected startAdd(): void {
    this.date.set(this.today());
    this.figures.set(emptyFigures());
    this.error.set(null);
    this.open.set(true);
  }

  protected setFigure(key: ScaleField, value: number): void {
    this.figures.update((f) => ({ ...f, [key]: value }));
  }

  protected async onScreenshot(event: Event): Promise<void> {
    const inputEl = event.target as HTMLInputElement;
    const file = inputEl.files?.[0];
    inputEl.value = '';
    if (!file || this.reading()) return;
    this.reading.set(true);
    this.error.set(null);
    try {
      let image: Blob;
      try {
        // Screenshots are text: keep them sharp enough for the small numbers.
        image = await shrink(file, 1600);
      } catch {
        if (file.size > MAX_ORIGINAL_BYTES) throw new Error('too-large');
        image = file;
      }
      const read = await firstValueFrom(this.api.read(await toBase64(image)));
      const next = { ...this.figures() };
      let found = 0;
      for (const f of SCALE_FIELDS) {
        const v = read[f.key];
        if (v !== null && v !== undefined) {
          next[f.key] = Number(v);
          found++;
        }
      }
      this.figures.set(next);
      this.error.set(
        found === 0
          ? 'No scale figures found in that picture. Type them in, or try a clearer screenshot.'
          : null,
      );
      if (found > 0) this.toasts.show(`Read ${found} figures. Check them, then save.`);
    } catch (e) {
      this.error.set(
        messageFor(e, 'Could not read that screenshot. Type the figures in, or try again.'),
      );
    } finally {
      this.reading.set(false);
    }
  }

  protected async save(): Promise<void> {
    const date = this.date();
    if (!date || this.saving() || !this.filled()) return;
    this.saving.set(true);
    this.error.set(null);
    try {
      const figures = Object.fromEntries(Object.entries(this.figures()).filter(([, v]) => v > 0));
      await firstValueFrom(this.api.save(date, figures));
      this.toasts.show('Scale reading saved.', { tone: 'earned' });
      this.open.set(false);
      await this.load();
      this.saved.emit();
    } catch (e) {
      this.error.set(messageFor(e, 'That did not save. Check your connection and try again.'));
    } finally {
      this.saving.set(false);
    }
  }

  protected format(value: number, decimals: number): string {
    return String(Number(value.toFixed(decimals)));
  }

  protected changeLabel(change: number, decimals: number, unit: string): string {
    const sign = change > 0 ? '+' : '';
    return `${sign}${Number(change.toFixed(decimals))}${unit && unit !== 'yrs' ? ' ' + unit : ''}`;
  }

  protected readonly formatLong = formatLong;
}

function toBase64(blob: Blob): Promise<string> {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () => resolve(String(reader.result));
    reader.onerror = () => reject(reader.error);
    reader.readAsDataURL(blob);
  });
}

function messageFor(e: unknown, fallback: string): string {
  if (e instanceof Error && e.message === 'too-large') {
    return 'That picture is too large. Try a screenshot instead of a photo.';
  }
  if (e instanceof HttpErrorResponse && typeof e.error?.message === 'string') {
    return e.error.message;
  }
  return fallback;
}
