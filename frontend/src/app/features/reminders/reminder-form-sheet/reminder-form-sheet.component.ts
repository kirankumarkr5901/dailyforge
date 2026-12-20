import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  model,
  output,
  signal,
  untracked,
} from '@angular/core';
import { FormsModule } from '@angular/forms';
import { firstValueFrom } from 'rxjs';

import {
  Reminder,
  ReminderBoard,
  ReminderPayload,
  RemindersApi,
} from '../../../core/reminders/reminders.api';
import { LogicalDate } from '../../../core/time/logical-date';
import { DfButtonComponent } from '../../../shared/ui/df-button/df-button.component';
import { DfInputComponent } from '../../../shared/ui/df-input/df-input.component';
import {
  DfSelectComponent,
  DfSelectOption,
} from '../../../shared/ui/df-select/df-select.component';
import { DfSheetComponent } from '../../../shared/ui/df-sheet/df-sheet.component';
import { DfStepperInputComponent } from '../../../shared/ui/df-stepper-input/df-stepper-input.component';

/** What the "Repeats" picker offers; each maps onto one backend kind. */
type Pattern = 'DAILY' | 'WEEKDAYS' | 'WEEKLY' | 'MONTH_NTH' | 'MONTH_DATE' | 'YEARLY' | 'ONCE';

const WEEKDAY_LABELS = ['M', 'T', 'W', 'T', 'F', 'S', 'S'];
const WEEKDAY_NAMES = [
  'Monday',
  'Tuesday',
  'Wednesday',
  'Thursday',
  'Friday',
  'Saturday',
  'Sunday',
];
const EVERY_DAY = 127;
const WEEKDAYS = 0b001_1111;

/** The weekday bit (Monday = 0) of a 'YYYY-MM-DD' date. */
function weekdayBit(date: LogicalDate): number {
  const [y, m, d] = date.split('-').map(Number);
  return (new Date(Date.UTC(y, m - 1, d)).getUTCDay() + 6) % 7;
}

/**
 * Add or edit a reminder: what, how often, and at what time. The repeat picker covers
 * every day, weekdays, chosen days every 1-4 weeks, the nth weekday or weekend of the
 * month, a day of the month, a date every year, or just once.
 */
@Component({
  selector: 'df-reminder-form-sheet',
  imports: [
    FormsModule,
    DfButtonComponent,
    DfInputComponent,
    DfSelectComponent,
    DfSheetComponent,
    DfStepperInputComponent,
  ],
  templateUrl: './reminder-form-sheet.component.html',
  styleUrl: './reminder-form-sheet.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ReminderFormSheetComponent {
  private readonly api = inject(RemindersApi);

  readonly open = model.required<boolean>();
  /** The reminder to edit; null adds a new one. */
  readonly reminder = input<Reminder | null>(null);
  readonly today = input.required<LogicalDate>();
  /** The saved board, after a save or a delete. */
  readonly saved = output<ReminderBoard>();

  protected readonly weekdayLabels = WEEKDAY_LABELS;
  protected readonly weekdayNames = WEEKDAY_NAMES;

  protected readonly patternOptions: readonly DfSelectOption[] = [
    { value: 'DAILY', label: 'Every day' },
    { value: 'WEEKDAYS', label: 'Every weekday (Mon–Fri)' },
    { value: 'WEEKLY', label: 'Chosen days of the week' },
    { value: 'MONTH_NTH', label: 'A weekday or weekend of the month' },
    { value: 'MONTH_DATE', label: 'A date every month' },
    { value: 'YEARLY', label: 'A date every year' },
    { value: 'ONCE', label: 'Just once' },
  ];
  protected readonly everyWeeksOptions: readonly DfSelectOption[] = [
    { value: '1', label: 'Every week' },
    { value: '2', label: 'Every other week' },
    { value: '3', label: 'Every 3 weeks' },
    { value: '4', label: 'Every 4 weeks' },
  ];
  protected readonly nthOptions: readonly DfSelectOption[] = [
    { value: '1', label: '1st' },
    { value: '2', label: '2nd' },
    { value: '3', label: '3rd' },
    { value: '4', label: '4th' },
    { value: '5', label: 'Last' },
  ];
  protected readonly weekdayOptions: readonly DfSelectOption[] = [
    { value: '0', label: 'Weekend (Sat + Sun)' },
    ...WEEKDAY_NAMES.map((name, i) => ({ value: String(i + 1), label: name })),
  ];
  protected readonly monthDayOptions: readonly DfSelectOption[] = Array.from(
    { length: 31 },
    (_, i) => ({
      value: String(i + 1),
      label: i === 30 ? '31st (or the last day)' : ordinal(i + 1),
    }),
  );

  protected readonly title = signal('');
  protected readonly notes = signal('');
  protected readonly pattern = signal<Pattern>('WEEKLY');
  protected readonly daysMask = signal(0);
  /** Saturday and Sunday only, which the server treats as one weekend (Recurrence.java). */
  protected readonly weekendMask = 0b110_0000;
  protected readonly everyWeeks = signal('1');
  protected readonly nth = signal('2');
  protected readonly weekday = signal('0');
  protected readonly monthDay = signal('1');
  /** The date for YEARLY and ONCE. */
  protected readonly date = signal<LogicalDate>('');
  protected readonly startDate = signal<LogicalDate>('');
  protected readonly remindAt = signal('09:00');
  /** Paid when done on time; 3 unless changed. */
  protected readonly points = signal(3);

  protected readonly saving = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly armedDelete = signal(false);

  protected readonly isEditing = computed(() => this.reminder() !== null);

  constructor() {
    effect(() => {
      if (!this.open()) return;
      const r = this.reminder();
      untracked(() => this.fill(r));
    });
  }

  private fill(r: Reminder | null): void {
    const today = this.today();
    this.error.set(null);
    this.armedDelete.set(false);
    this.title.set(r?.title ?? '');
    this.notes.set(r?.notes ?? '');
    this.remindAt.set(r?.remindAt?.slice(0, 5) ?? '09:00');
    this.points.set(r?.points ?? 3);
    this.startDate.set(r?.startDate ?? today);
    this.daysMask.set(r?.daysMask ?? 1 << weekdayBit(today));
    this.everyWeeks.set(String(r?.everyWeeks ?? 1));
    this.nth.set(String(r?.nth ?? 2));
    this.weekday.set(String(r?.weekday ?? 0));
    this.monthDay.set(String(r?.monthDay ?? Number(today.slice(8))));
    this.date.set(
      r?.onDate ??
        (r?.kind === 'YEARLY'
          ? `${today.slice(0, 4)}-${pad(r.yearMonth!)}-${pad(r.monthDay!)}`
          : today),
    );
    if (!r) {
      this.pattern.set('WEEKLY');
    } else if (r.kind === 'DAYS' && r.everyWeeks === 1 && r.daysMask === EVERY_DAY) {
      this.pattern.set('DAILY');
    } else if (r.kind === 'DAYS' && r.everyWeeks === 1 && r.daysMask === WEEKDAYS) {
      this.pattern.set('WEEKDAYS');
    } else {
      this.pattern.set(r.kind === 'DAYS' ? 'WEEKLY' : r.kind);
    }
  }

  protected setPattern(value: string): void {
    this.pattern.set(value as Pattern);
  }

  protected toggleDay(bit: number): void {
    this.daysMask.update((mask) => {
      const next = mask ^ (1 << bit);
      return next === 0 ? mask : next; // at least one day
    });
  }

  protected isDayOn(bit: number): boolean {
    return (this.daysMask() & (1 << bit)) !== 0;
  }

  private payload(): ReminderPayload | null {
    const title = this.title().trim();
    if (!title) {
      this.error.set('Say what to remind you about.');
      return null;
    }
    if (!/^\d{2}:\d{2}/.test(this.remindAt())) {
      this.error.set('Pick a time.');
      return null;
    }
    const base: ReminderPayload = {
      title,
      notes: this.notes().trim() || null,
      remindAt: this.remindAt().slice(0, 5),
      points: Math.max(0, Math.min(20, Math.round(Number(this.points()) || 0))),
      kind: 'DAYS',
      daysMask: null,
      everyWeeks: null,
      monthDay: null,
      nth: null,
      weekday: null,
      yearMonth: null,
      onDate: null,
      startDate: this.startDate() || this.today(),
    };
    const date = this.date();
    switch (this.pattern()) {
      case 'DAILY':
        return { ...base, daysMask: EVERY_DAY, everyWeeks: 1 };
      case 'WEEKDAYS':
        return { ...base, daysMask: WEEKDAYS, everyWeeks: 1 };
      case 'WEEKLY':
        return { ...base, daysMask: this.daysMask(), everyWeeks: Number(this.everyWeeks()) };
      case 'MONTH_NTH':
        return {
          ...base,
          kind: 'MONTH_NTH',
          nth: Number(this.nth()),
          weekday: Number(this.weekday()),
        };
      case 'MONTH_DATE':
        return { ...base, kind: 'MONTH_DATE', monthDay: Number(this.monthDay()) };
      case 'YEARLY':
      case 'ONCE':
        if (!/^\d{4}-\d{2}-\d{2}$/.test(date)) {
          this.error.set('Pick the date.');
          return null;
        }
        return this.pattern() === 'ONCE'
          ? { ...base, kind: 'ONCE', onDate: date }
          : {
              ...base,
              kind: 'YEARLY',
              yearMonth: Number(date.slice(5, 7)),
              monthDay: Number(date.slice(8)),
            };
    }
  }

  protected async save(): Promise<void> {
    if (this.saving()) return;
    this.error.set(null);
    const payload = this.payload();
    if (!payload) return;
    this.saving.set(true);
    try {
      const r = this.reminder();
      const board = await firstValueFrom(
        r ? this.api.update(r.id, payload) : this.api.create(payload),
      );
      this.saved.emit(board);
      this.open.set(false);
    } catch (e) {
      this.error.set(messageOf(e) ?? 'That did not save. Check your connection and try again.');
    } finally {
      this.saving.set(false);
    }
  }

  protected async remove(): Promise<void> {
    const r = this.reminder();
    if (!r || this.saving()) return;
    this.saving.set(true);
    try {
      this.saved.emit(await firstValueFrom(this.api.delete(r.id)));
      this.open.set(false);
    } catch {
      this.error.set('That did not delete. Check your connection and try again.');
    } finally {
      this.saving.set(false);
    }
  }
}

function pad(n: number): string {
  return String(n).padStart(2, '0');
}

function ordinal(n: number): string {
  const suffix =
    n % 100 >= 11 && n % 100 <= 13 ? 'th' : ({ 1: 'st', 2: 'nd', 3: 'rd' }[n % 10] ?? 'th');
  return n + suffix;
}

function messageOf(e: unknown): string | null {
  const body = (e as { error?: { message?: unknown } } | null)?.error;
  return typeof body?.message === 'string' ? body.message : null;
}
