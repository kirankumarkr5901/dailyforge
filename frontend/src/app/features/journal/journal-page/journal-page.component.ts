import { HttpErrorResponse } from '@angular/common/http';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  signal,
} from '@angular/core';
import { FormsModule } from '@angular/forms';
import { LucideAngularModule, NotebookPen, Search } from 'lucide-angular';
import { firstValueFrom } from 'rxjs';

import { AuthApi } from '../../../core/auth/auth.api';
import { AuthSheetService } from '../../../core/auth/auth-sheet.service';
import { SessionStore } from '../../../core/auth/session.store';
import { JournalApi, JournalEntry } from '../../../core/journal/journal.api';
import { PointsStore } from '../../../core/points/points.store';
import { LogicalDate, compare, formatLong, plusDays } from '../../../core/time/logical-date';
import { DfButtonComponent } from '../../../shared/ui/df-button/df-button.component';
import { DfCardComponent } from '../../../shared/ui/df-card/df-card.component';
import { DfDateStepperComponent } from '../../../shared/ui/df-date-stepper/df-date-stepper.component';
import { DfEmptyStateComponent } from '../../../shared/ui/df-empty-state/df-empty-state.component';
import { DfSkeletonComponent } from '../../../shared/ui/df-skeleton/df-skeleton.component';
import { ToastService } from '../../../shared/ui/df-toast/toast.service';
import { FutureLettersComponent } from '../future-letters/future-letters.component';

/** A different question each day for the free note; picked by date, so it stays put all day. */
const PROMPTS = [
  'How did today go?',
  'What took most of your energy today?',
  'What did you learn today?',
  'What would you do differently tomorrow?',
  'What are you looking forward to?',
  'What felt hard today, and why?',
  'Where did you make progress today?',
  'What is on your mind right now?',
  'Who made your day better?',
  'What did your body tell you today?',
];

/** Must match the server's JOURNAL_DAY minimum. */
const MIN_CHARS = 20;
const PAGE = 20;

/**
 * The journal (owner request): one entry a day, a free note with a daily question, plus
 * "One win today?" and a gratitude line. Private: nothing here goes to the AI. Writing
 * today or yesterday earns points once; older days can be written without points.
 */
@Component({
  selector: 'df-journal-page',
  imports: [
    FutureLettersComponent,
    FormsModule,
    LucideAngularModule,
    DfButtonComponent,
    DfCardComponent,
    DfDateStepperComponent,
    DfEmptyStateComponent,
    DfSkeletonComponent,
  ],
  templateUrl: './journal-page.component.html',
  styleUrl: './journal-page.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class JournalPageComponent {
  protected readonly session = inject(SessionStore);
  private readonly authSheet = inject(AuthSheetService);
  private readonly authApi = inject(AuthApi);
  private readonly api = inject(JournalApi);
  private readonly points = inject(PointsStore);
  private readonly toasts = inject(ToastService);

  protected readonly icon = NotebookPen;
  protected readonly searchIcon = Search;
  protected readonly maxNote = 5000;
  protected readonly maxLine = 300;

  protected readonly today = signal<LogicalDate | null>(null);
  protected readonly date = signal<LogicalDate | null>(null);
  protected readonly loadingEntry = signal(false);
  protected readonly saving = signal(false);
  protected readonly saved = signal<JournalEntry | null>(null);

  protected readonly note = signal('');
  protected readonly win = signal('');
  protected readonly grateful = signal('');

  protected readonly entries = signal<JournalEntry[]>([]);
  protected readonly listLoaded = signal(false);
  protected readonly more = signal(false);
  protected readonly query = signal('');
  protected readonly error = signal<string | null>(null);

  protected readonly prompt = computed(() => {
    const d = this.date();
    if (!d) return PROMPTS[0];
    const [y, m, day] = d.split('-').map(Number);
    return PROMPTS[(y * 372 + m * 31 + day) % PROMPTS.length];
  });

  protected readonly length = computed(
    () => this.note().trim().length + this.win().trim().length + this.grateful().trim().length,
  );

  protected readonly dirty = computed(() => {
    const s = this.saved();
    return (
      this.note() !== (s?.note ?? '') ||
      this.win() !== (s?.win ?? '') ||
      this.grateful() !== (s?.grateful ?? '')
    );
  });

  /** Today and yesterday earn points; older days don't. */
  protected readonly inPointsWindow = computed(() => {
    const d = this.date();
    const t = this.today();
    return !!d && !!t && compare(d, plusDays(t, -1)) >= 0;
  });

  protected readonly status = computed(() => {
    const s = this.saved();
    if (s?.earned) return 'Points earned for this day.';
    if (!this.inPointsWindow()) return 'Older days can be written, but don’t earn points.';
    const left = MIN_CHARS - this.length();
    return left > 0 ? `Write ${left} more characters to earn points.` : 'Save to earn points.';
  });

  constructor() {
    let started = false;
    effect(() => {
      if (this.session.isAuthenticated() && !started) {
        started = true;
        void this.start();
      }
    });
  }

  private async start(): Promise<void> {
    try {
      const today = (await firstValueFrom(this.authApi.today())).date;
      this.today.set(today);
      await Promise.all([this.open(today), this.loadList(true)]);
    } catch {
      this.error.set('Couldn’t load your journal. Check your connection and try again.');
    }
  }

  protected signIn(): void {
    this.authSheet.open();
  }

  /** Switching days saves what was typed first, so nothing is lost. */
  protected async changeDate(next: LogicalDate): Promise<void> {
    if (next === this.date()) return;
    if (this.dirty() && !(await this.save())) return;
    await this.open(next);
  }

  protected async open(date: LogicalDate): Promise<void> {
    this.date.set(date);
    this.loadingEntry.set(true);
    try {
      this.fill(await firstValueFrom(this.api.get(date)));
    } catch (e) {
      if (e instanceof HttpErrorResponse && e.status === 404) {
        this.fill(null);
      } else {
        this.error.set('Couldn’t load that day. Try again.');
      }
    } finally {
      this.loadingEntry.set(false);
    }
  }

  private fill(entry: JournalEntry | null): void {
    this.saved.set(entry);
    this.note.set(entry?.note ?? '');
    this.win.set(entry?.win ?? '');
    this.grateful.set(entry?.grateful ?? '');
  }

  protected async save(): Promise<boolean> {
    const date = this.date();
    if (!date || this.saving()) return false;
    this.saving.set(true);
    try {
      const result = await firstValueFrom(
        this.api.save(date, { note: this.note(), win: this.win(), grateful: this.grateful() }),
      );
      this.fill(result.entry);
      this.points.applyEnvelope(result.points);
      const delta = result.points.delta;
      if (delta > 0) {
        this.toasts.show(`Journal written. +${delta} pts`, { tone: 'earned', heatStep: 1 });
      } else if (delta < 0) {
        this.toasts.show(`Entry removed. ${delta} pts`, { tone: 'penalty' });
      } else {
        this.toasts.show(result.entry ? 'Saved.' : 'Entry removed.', { tone: 'earned' });
      }
      this.merge(date, result.entry);
      return true;
    } catch (e) {
      const message =
        e instanceof HttpErrorResponse && typeof e.error?.message === 'string'
          ? e.error.message
          : null;
      this.toasts.show(message ?? 'That did not save. Check your connection and try again.', {
        tone: 'penalty',
      });
      return false;
    } finally {
      this.saving.set(false);
    }
  }

  protected async clear(): Promise<void> {
    this.note.set('');
    this.win.set('');
    this.grateful.set('');
    await this.save();
  }

  /** Keeps the list below in step with a save, without reloading it. */
  private merge(date: LogicalDate, entry: JournalEntry | null): void {
    if (this.query().trim()) return;
    this.entries.update((list) => {
      const rest = list.filter((e) => e.date !== date);
      return entry ? [...rest, entry].sort((a, b) => compare(b.date, a.date)) : rest;
    });
  }

  protected async search(): Promise<void> {
    await this.loadList(true);
  }

  protected async loadList(reset: boolean): Promise<void> {
    const before = reset ? undefined : this.entries().at(-1)?.date;
    try {
      const page = await firstValueFrom(
        this.api.list({ before, q: this.query().trim() || undefined, limit: PAGE }),
      );
      this.entries.set(reset ? page.entries : [...this.entries(), ...page.entries]);
      this.more.set(page.entries.length === PAGE);
      this.listLoaded.set(true);
    } catch {
      this.error.set('Couldn’t load your past entries. Try again.');
    }
  }

  protected async pick(entry: JournalEntry): Promise<void> {
    await this.changeDate(entry.date);
    if (typeof window !== 'undefined') window.scrollTo({ top: 0, behavior: 'smooth' });
  }

  protected dayLabel(date: LogicalDate): string {
    const t = this.today();
    if (date === t) return 'Today';
    if (t && date === plusDays(t, -1)) return 'Yesterday';
    return formatLong(date);
  }

  protected preview(e: JournalEntry): string {
    const text = e.note.trim() || e.win.trim() || e.grateful.trim();
    return text.length > 140 ? `${text.slice(0, 140).trimEnd()}…` : text;
  }
}
