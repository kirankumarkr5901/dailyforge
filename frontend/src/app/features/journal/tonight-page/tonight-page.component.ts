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

import { errorMessage } from '../../../core/http/server-message';
import {
  JournalAnswer,
  JournalApi,
  JournalEntry,
  JournalQuestion,
  JournalSealed,
  JournalTonight,
} from '../../../core/journal/journal.api';
import { PointsFeedback } from '../../../core/points/points-feedback';
import { LogicalDate, formatLong } from '../../../core/time/logical-date';
import { DfButtonComponent } from '../../../shared/ui/df-button/df-button.component';
import { DfSkeletonComponent } from '../../../shared/ui/df-skeleton/df-skeleton.component';
import { ToastService } from '../../../shared/ui/df-toast/toast.service';
import { MOODS } from '../mood-flame/mood';
import { MoodFlameComponent } from '../mood-flame/mood-flame.component';
import { SealedPageComponent } from '../sealed-page/sealed-page.component';

/** Remembers the night's one wildcard roll on this phone. */
const WILD_KEY = 'df.journal.wild';

/**
 * Tonight's page (owner decisions 2026-12-13): tap a flame, answer up to three questions
 * picked from the day with a tap (a line is optional), and the page writes itself. The
 * dice swaps one question for a fun one, once a night. Points come when it's sealed.
 */
@Component({
  selector: 'df-tonight-page',
  imports: [FormsModule, DfButtonComponent, DfSkeletonComponent, MoodFlameComponent, SealedPageComponent],
  templateUrl: './tonight-page.component.html',
  styleUrl: './tonight-page.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class TonightPageComponent {
  private readonly api = inject(JournalApi);
  private readonly points = inject(PointsFeedback);
  private readonly toasts = inject(ToastService);

  readonly date = input.required<LogicalDate>();
  /** Today's date, to say "tonight" or name the day. */
  readonly today = input.required<LogicalDate>();
  /** The page was sealed: the entry as written. */
  readonly written = output<JournalEntry>();
  /** "Keep writing" after sealing, or "Write freely instead". */
  readonly freeWrite = output<void>();

  protected readonly moods = MOODS;

  protected readonly data = signal<JournalTonight | null>(null);
  protected readonly failed = signal(false);
  protected readonly mood = signal<number | null>(null);
  /** 0: the flames; 1-3: a question; 4: sealed. */
  protected readonly step = signal(0);
  protected readonly answers = signal<Record<string, JournalAnswer>>({});
  /** The step the wildcard replaced, if rolled. */
  protected readonly wildOn = signal<number | null>(null);
  protected readonly rolledTonight = signal(false);
  protected readonly sealing = signal(false);
  protected readonly sealed = signal<JournalSealed | null>(null);

  protected readonly heading = computed(() =>
    this.date() === this.today() ? 'Tonight’s page' : `Page for ${formatLong(this.date())}`,
  );

  protected readonly question = computed<JournalQuestion | null>(() => {
    const d = this.data();
    const s = this.step();
    if (!d || s < 1 || s > 3) return null;
    return this.wildOn() === s ? d.wildcard : (d.questions[s - 1] ?? null);
  });

  protected readonly current = computed(() => {
    const q = this.question();
    return q ? this.answers()[q.key] : undefined;
  });

  protected readonly canRoll = computed(() => {
    const q = this.question();
    return !!q && q.kind !== 'WIN' && this.wildOn() === null && !this.rolledTonight();
  });

  /** The questions actually shown, in order, with what was answered. */
  private readonly shown = computed(() => {
    const d = this.data();
    if (!d) return [];
    return [1, 2, 3]
      .map((s) => (this.wildOn() === s ? d.wildcard : d.questions[s - 1]))
      .filter((q): q is JournalQuestion => !!q);
  });

  protected readonly answeredCount = computed(
    () =>
      this.shown().filter((q) => {
        const a = this.answers()[q.key];
        return !!a && (a.answer.trim() || a.note.trim());
      }).length,
  );

  constructor() {
    effect(() => {
      const date = this.date();
      this.reset();
      void this.load(date);
    });
  }

  private reset(): void {
    this.data.set(null);
    this.failed.set(false);
    this.step.set(0);
    this.answers.set({});
    this.wildOn.set(null);
    this.sealed.set(null);
  }

  private async load(date: LogicalDate): Promise<void> {
    this.rolledTonight.set(readRoll() === date);
    try {
      const t = await firstValueFrom(this.api.tonight(date));
      if (this.date() !== date) return;
      this.data.set(t);
      this.mood.set(t.entry?.mood ?? null);
    } catch {
      this.failed.set(true);
    }
  }

  protected pickMood(level: number): void {
    this.mood.set(level);
    this.api.setMood(this.date(), level).subscribe({ error: () => undefined });
  }

  protected begin(): void {
    if (this.mood()) this.step.set(1);
  }

  protected choose(option: string): void {
    const q = this.question();
    if (!q) return;
    const prev = this.answers()[q.key];
    const answer = prev?.answer === option ? '' : option;
    this.answers.update((a) => ({ ...a, [q.key]: { key: q.key, answer, note: prev?.note ?? '' } }));
  }

  protected setNote(note: string): void {
    const q = this.question();
    if (!q) return;
    const prev = this.answers()[q.key];
    this.answers.update((a) => ({ ...a, [q.key]: { key: q.key, answer: prev?.answer ?? '', note } }));
  }

  protected roll(): void {
    if (!this.canRoll()) return;
    this.wildOn.set(this.step());
    this.rolledTonight.set(true);
    writeRoll(this.date());
  }

  protected back(): void {
    this.step.update((s) => Math.max(0, s - 1));
  }

  protected async next(): Promise<void> {
    if (this.step() < 3) {
      this.step.update((s) => s + 1);
      return;
    }
    await this.seal();
  }

  private async seal(): Promise<void> {
    const mood = this.mood();
    if (!mood || this.sealing() || this.answeredCount() === 0) return;
    this.sealing.set(true);
    try {
      const list = this.shown()
        .map((q) => this.answers()[q.key])
        .filter((a): a is JournalAnswer => !!a && !!(a.answer.trim() || a.note.trim()));
      const result = await firstValueFrom(this.api.seal(this.date(), mood, list));
      this.points.apply(result.points);
      this.sealed.set(result);
      this.step.set(4);
      this.written.emit(result.entry);
    } catch (e) {
      this.toasts.show(errorMessage(e, 'Tonight’s page did not save. Check your connection and try again.'), {
        tone: 'penalty',
      });
    } finally {
      this.sealing.set(false);
    }
  }

  protected retry(): void {
    void this.load(this.date());
  }
}

function readRoll(): string | null {
  try {
    return localStorage.getItem(WILD_KEY);
  } catch {
    return null;
  }
}

function writeRoll(date: string): void {
  try {
    localStorage.setItem(WILD_KEY, date);
  } catch {
    /* private mode: the roll just isn't remembered */
  }
}
