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

import { ProteinApi } from '../../../core/nutrition/protein.api';
import { MealItem, MealPhotoDish, ProteinDayWrite } from '../../../core/nutrition/protein.types';
import { shrink } from '../../../core/photos/photos.api';
import { LogicalDate } from '../../../core/time/logical-date';
import { scaleDish } from './scale-dish';
import { PASTE_EXAMPLE, readPastedMeal } from './meal-paste';
import { DfButtonComponent } from '../../../shared/ui/df-button/df-button.component';
import { DfInputComponent } from '../../../shared/ui/df-input/df-input.component';
import { DfSheetComponent } from '../../../shared/ui/df-sheet/df-sheet.component';
import { DfStepperInputComponent } from '../../../shared/ui/df-stepper-input/df-stepper-input.component';
import { ToastService } from '../../../shared/ui/df-toast/toast.service';
import { round2 } from '../../../core/format/decimals';

/** A dish as the user reviews it: the estimate, the portion they set, and whether it goes in. */
interface Row {
  estimate: MealPhotoDish;
  name: string;
  portionG: number;
  include: boolean;
  /** Saved to the food list as it stands; a new name or portion can be saved again. */
  saved: boolean;
}

/** Gemini doesn't need a big photo to see a plate; a small one is quicker on a phone network. */
const PHOTO_SIDE = 1024;

/** A gallery photo sent as it is (one the phone can't shrink) must stay under the server's 12 MB. */
const MAX_ORIGINAL_BYTES = 11 * 1024 * 1024;

/**
 * "Log a meal": take or pick a photo (with an optional note on what it can't show) or
 * describe it, and the server asks Google Gemini; or paste nutrition from another app,
 * read on the phone, which works without the AI. Either way the dishes come to the same
 * review: each can be renamed, its portion changed (the nutrition scales with it) or
 * left out, then they're added to the day in one go.
 */
@Component({
  selector: 'df-meal-photo',
  imports: [
    FormsModule,
    DfButtonComponent,
    DfInputComponent,
    DfSheetComponent,
    DfStepperInputComponent,
  ],
  templateUrl: './meal-photo.component.html',
  styleUrl: './meal-photo.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class MealPhotoComponent {
  private readonly api = inject(ProteinApi);
  private readonly toasts = inject(ToastService);

  readonly open = input.required<boolean>();
  readonly date = input.required<LogicalDate>();
  /** The AI is set up and this user may use it; without it only pasting is offered. */
  readonly aiOn = input(true);
  readonly closed = output<void>();
  /** Dishes were added: the page applies the day and points. */
  readonly logged = output<ProteinDayWrite>();
  /** A dish was saved as a food: the page reloads its food list. */
  readonly foodSaved = output<void>();

  protected readonly status = signal<
    'pick' | 'photo' | 'describe' | 'paste' | 'reading' | 'review' | 'empty' | 'error'
  >('pick');
  /** The chosen photo, waiting for its note and "Read it". */
  private photo: Blob | null = null;
  /** What the photo can't show: "cooked in 1 tbsp oil, half the rice left". */
  protected readonly photoNote = signal('');
  /** Nutrition pasted from another app, one dish a line. */
  protected readonly pasted = signal('');
  protected readonly pasteExample = PASTE_EXAMPLE;
  protected readonly pasteError = signal(false);
  /** The review came from a paste: nothing was sent to Gemini. */
  protected readonly fromPaste = signal(false);
  /** "Describe it": what the user ate, typed or spoken with the keyboard's mic. */
  protected readonly description = signal('');
  protected readonly error = signal('');
  protected readonly preview = signal<string | null>(null);
  protected readonly rows = signal<Row[]>([]);
  protected readonly busy = signal(false);

  protected readonly chosen = computed(() => this.rows().filter((r) => r.include && r.name.trim()));
  protected readonly totals = computed(() => {
    const t = this.chosen()
      .map((r) => this.amounts(r))
      .reduce((a, b) => ({ grams: a.grams + b.grams, kcal: a.kcal + b.kcal }), {
        grams: 0,
        kcal: 0,
      });
    return { grams: round2(t.grams), kcal: Math.round(t.kcal) };
  });

  constructor() {
    // Each opening starts fresh.
    effect(() => {
      if (this.open()) untracked(() => this.reset());
    });
  }

  private reset(): void {
    this.status.set('pick');
    this.description.set('');
    this.photo = null;
    this.photoNote.set('');
    this.pasted.set('');
    this.pasteError.set(false);
    this.fromPaste.set(false);
    this.error.set('');
    this.setPreview(null);
    this.rows.set([]);
  }

  private setPreview(url: string | null): void {
    const old = this.preview();
    if (old) URL.revokeObjectURL(old);
    this.preview.set(url);
  }

  protected close(): void {
    this.setPreview(null);
    this.closed.emit();
  }

  protected async onFile(event: Event): Promise<void> {
    const inputEl = event.target as HTMLInputElement;
    const file = inputEl.files?.[0];
    inputEl.value = '';
    if (!file) return;
    try {
      this.photo = await shrink(file, PHOTO_SIDE);
      this.setPreview(URL.createObjectURL(this.photo));
    } catch (e) {
      // The browser can't open some gallery photos (HEIC on many Android phones), so it
      // can't shrink them; the server reads HEIC, PNG and WebP itself. No preview then.
      if ((e instanceof Error && e.message === 'too-large') || file.size > MAX_ORIGINAL_BYTES) {
        this.error.set(messageFor(new Error('too-large')));
        this.status.set('error');
        return;
      }
      this.photo = file;
    }
    // Owner request: a chance to add what the photo can't show before it's read.
    this.status.set('photo');
  }

  protected async readPhoto(): Promise<void> {
    const photo = this.photo;
    if (!photo) return;
    const note = this.photoNote().trim();
    await this.read(async () =>
      firstValueFrom(this.api.readMealPhoto(await toBase64(photo), note || undefined)),
    );
  }

  /** Pasted nutrition: read here, no AI, straight to the review. */
  protected readPaste(): void {
    const dishes = readPastedMeal(this.pasted());
    if (!dishes.length) {
      // Stays on the paste, so the text can be fixed rather than pasted again.
      this.pasteError.set(true);
      return;
    }
    this.fromPaste.set(true);
    this.show(dishes);
  }

  protected async readDescription(): Promise<void> {
    const text = this.description().trim();
    if (!text) return;
    await this.read(() => firstValueFrom(this.api.readMealText(text)));
  }

  /** Photo or words: the same estimates, the same review. */
  private async read(ask: () => Promise<{ dishes: MealPhotoDish[] }>): Promise<void> {
    this.status.set('reading');
    try {
      const { dishes } = await ask();
      this.show(dishes);
    } catch (e) {
      this.error.set(messageFor(e));
      this.status.set('error');
    }
  }

  private show(dishes: MealPhotoDish[]): void {
    this.rows.set(
      dishes.map((d) => ({
        estimate: d,
        name: d.name,
        portionG: Math.max(1, d.portionG || 100),
        include: true,
        saved: false,
      })),
    );
    this.status.set(dishes.length ? 'review' : 'empty');
  }

  protected update(index: number, change: Partial<Row>): void {
    // A new name or portion is a different food, so it can be saved again.
    const resave = 'name' in change || 'portionG' in change ? { saved: false } : {};
    this.rows.update((rows) =>
      rows.map((r, i) => (i === index ? { ...r, ...resave, ...change } : r)),
    );
  }

  /** Rows whose nutrition is being looked up again after a rename. */
  protected readonly refreshing = signal<ReadonlySet<number>>(new Set());

  /**
   * The name was corrected: ask again for this dish by its new name and portion, and
   * use the new numbers (owner request: a renamed dish kept the old dish's nutrition).
   */
  protected async refreshNutrition(index: number): Promise<void> {
    const row = this.rows()[index];
    if (!row || !row.name.trim() || this.refreshing().has(index)) return;
    this.refreshing.update((s) => new Set(s).add(index));
    try {
      const { dishes } = await firstValueFrom(
        this.api.readMealText(`${row.name.trim()}, ${row.portionG} g`),
      );
      const d = dishes[0];
      if (d) {
        this.update(index, {
          estimate: { ...d, name: row.name.trim(), portionG: d.portionG || row.portionG },
        });
      } else {
        this.toasts.show(`Couldn't find nutrition for "${row.name.trim()}".`, { tone: 'penalty' });
      }
    } catch (e) {
      this.toasts.show(messageFor(e), { tone: 'penalty' });
    } finally {
      this.refreshing.update((s) => {
        const next = new Set(s);
        next.delete(index);
        return next;
      });
    }
  }

  /** The name no longer matches what the numbers were estimated for. */
  protected renamed(row: Row): boolean {
    return row.name.trim().toLowerCase() !== row.estimate.name.trim().toLowerCase();
  }

  /** The estimate scaled to the portion the user set. */
  protected amounts(row: Row): MealItem {
    return scaleDish(row.estimate, row.name, row.portionG);
  }

  protected async addToToday(): Promise<void> {
    // An entry needs some protein, calories or fat; plain water or black tea has none.
    const items = this.chosen()
      .map((r) => this.amounts(r))
      .filter((a) => a.grams + a.kcal + a.fatG > 0);
    if (!items.length || this.busy()) return;
    this.busy.set(true);
    try {
      const result = await firstValueFrom(this.api.logMany(this.date(), items));
      this.logged.emit(result);
      this.close();
    } catch (e) {
      this.toasts.show(messageFor(e), { tone: 'penalty' });
    } finally {
      this.busy.set(false);
    }
  }

  /**
   * Saves a dish to the food list at the portion set, named with that portion
   * ("Chicken biryani 300 g"), so next time it's one tap.
   */
  protected async saveAsFood(index: number): Promise<void> {
    const row = this.rows()[index];
    if (!row || this.busy()) return;
    const a = this.amounts(row);
    if (!a.foodName || a.grams + a.kcal + a.fatG === 0) return;
    this.busy.set(true);
    try {
      const { foodName, ...amounts } = a;
      await firstValueFrom(
        this.api.addFood(`${foodName} ${row.portionG} g`.slice(0, 60), amounts, 'PHOTO'),
      );
      this.update(index, { saved: true });
      this.foodSaved.emit();
      this.toasts.show('Saved to your foods.');
    } catch {
      this.toasts.show('Could not save it as a food. Try again.', { tone: 'penalty' });
    } finally {
      this.busy.set(false);
    }
  }

  protected tryAgain(): void {
    this.reset();
  }
}

function toBase64(blob: Blob): Promise<string> {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () => resolve(String(reader.result));
    reader.onerror = () => reject(reader.error);
    reader.readAsDataURL(blob);
  });
}

function messageFor(e: unknown): string {
  if (e instanceof HttpErrorResponse) {
    if (e.status === 0) return 'No connection. Try again when you are online.';
    const message = e.error?.message;
    if (typeof message === 'string' && message) return message;
  }
  if (e instanceof Error && e.message === 'too-large')
    return 'That photo is too large. Try another one.';
  return "Couldn't read the photo. Try again.";
}
