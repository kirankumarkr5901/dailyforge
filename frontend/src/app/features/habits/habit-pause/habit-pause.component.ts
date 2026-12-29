import { ChangeDetectionStrategy, Component, computed, effect, inject, input, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { firstValueFrom } from 'rxjs';
import { CirclePause, LucideAngularModule } from 'lucide-angular';

import { SessionStore } from '../../../core/auth/session.store';
import { HabitsApi } from '../../../core/habits/habits.api';
import { Habit, HabitPause } from '../../../core/habits/habits.types';
import { LogicalDate } from '../../../core/time/logical-date';
import { DfButtonComponent } from '../../../shared/ui/df-button/df-button.component';
import { DfSelectComponent, DfSelectOption } from '../../../shared/ui/df-select/df-select.component';
import { DfSheetComponent } from '../../../shared/ui/df-sheet/df-sheet.component';
import { ToastService } from '../../../shared/ui/df-toast/toast.service';
import { pauseText, plusDays } from './pause-text';

/**
 * Days off for all habits or one (owner decision 2026-12-29). Running pauses are one line each
 * and can always be ended; starting one is an edit, so its button follows editing mode.
 */
@Component({
  selector: 'df-habit-pause',
  imports: [FormsModule, LucideAngularModule, DfButtonComponent, DfSelectComponent, DfSheetComponent],
  template: `
    @for (p of pauses(); track p.id) {
      <div class="pause__line">
        <lucide-icon class="pause__icon" [img]="icon" [size]="18" aria-hidden="true" />
        <span class="pause__text">{{ text(p) }}</span>
        <button dfButton type="button" variant="ghost" [disabled]="busy()" (click)="end(p)">
          {{ p.started ? 'End now' : 'Cancel' }}
        </button>
      </div>
    }
    @if (session.editingEnabled() && habits().length > 0) {
      <button dfButton type="button" variant="ghost" (click)="openFor(null)">
        <lucide-icon [img]="icon" [size]="16" aria-hidden="true" />
        Pause habits
      </button>
    }

    <df-sheet [open]="open()" (openChange)="open.set($event)" heading="Pause habits">
      <div class="pause__form">
        <p class="pause__note">
          For a holiday or an injury. Paused days don't break streaks, cost points or send reminders. Up to 30 days, and
          you can end it early.
        </p>
        <df-select label="What to pause" [options]="options()" [ngModel]="target()" (ngModelChange)="target.set($event)" />
        <label class="pause__field">
          <span>First day</span>
          <input class="pause__date" type="date" [min]="today()" [ngModel]="from()" (ngModelChange)="setFrom($event)" />
        </label>
        <label class="pause__field">
          <span>Last day</span>
          <input class="pause__date" type="date" [min]="from()" [max]="lastPossible()" [ngModel]="to()" (ngModelChange)="to.set($event)" />
        </label>
        @if (error(); as message) {
          <p class="pause__error" role="alert">{{ message }}</p>
        }
        <button dfButton type="button" variant="primary" [fullWidth]="true" [loading]="busy()" [disabled]="busy() || !from() || !to()" (click)="save()">
          Pause
        </button>
      </div>
    </df-sheet>
  `,
  styles: `
    :host {
      display: block;
      margin-bottom: var(--space-3);
    }
    .pause__line {
      display: flex;
      align-items: center;
      gap: var(--space-2);
      min-height: 48px;
      margin-bottom: var(--space-2);
      padding: 0 var(--space-1) 0 var(--space-4);
      border: 1px solid var(--line);
      border-radius: var(--radius-card);
      background: var(--surface-raised);
    }
    .pause__icon {
      flex: none;
      color: var(--ink-muted);
    }
    .pause__text {
      flex: 1;
      min-width: 0;
      font-size: var(--text-sm);
      overflow-wrap: anywhere;
    }
    .pause__form {
      display: grid;
      gap: var(--space-4);
    }
    .pause__note {
      margin: 0;
      color: var(--ink-muted);
      font-size: var(--text-sm);
    }
    .pause__field {
      display: grid;
      gap: var(--space-2);
      font-size: var(--text-sm);
      font-weight: 600;
    }
    .pause__date {
      width: 100%;
      min-height: 48px;
      padding: 0 var(--space-3);
      border: 1px solid var(--line-strong);
      border-radius: var(--radius-control);
      background: var(--surface-sunken);
      color: var(--ink);
      font: inherit;
      font-weight: 400;
    }
    .pause__date:focus-visible {
      outline: 2px solid var(--focus);
      outline-offset: 2px;
    }
    .pause__error {
      margin: 0;
      color: var(--penalty-ink);
      font-size: var(--text-sm);
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class HabitPauseComponent {
  private readonly api = inject(HabitsApi);
  private readonly toasts = inject(ToastService);
  protected readonly session = inject(SessionStore);

  readonly today = input.required<LogicalDate>();
  readonly habits = input.required<Habit[]>();
  readonly changed = output<void>();

  protected readonly icon = CirclePause;
  protected readonly text = pauseText;
  protected readonly pauses = signal<HabitPause[]>([]);
  protected readonly busy = signal(false);
  protected readonly open = signal(false);
  protected readonly error = signal<string | null>(null);
  /** A habit's id, or 'ALL'. */
  protected readonly target = signal('ALL');
  protected readonly from = signal<LogicalDate>('' as LogicalDate);
  protected readonly to = signal<LogicalDate>('' as LogicalDate);
  protected readonly lastPossible = computed(() => (this.from() ? plusDays(this.from(), 29) : ''));
  protected readonly options = computed<DfSelectOption[]>(() => [
    { value: 'ALL', label: 'All habits and challenges' },
    ...this.habits().map((h) => ({ value: h.id, label: h.name })),
  ]);

  constructor() {
    effect(() => {
      this.habits(); // the page reloaded
      void this.load();
    });
  }

  private async load(): Promise<void> {
    try {
      this.pauses.set(await firstValueFrom(this.api.pauses()));
    } catch {
      // The page still works without the line.
    }
  }

  /** Opens the sheet, for one habit or (null) all of them. */
  openFor(habitId: string | null): void {
    this.target.set(habitId ?? 'ALL');
    this.from.set(this.today());
    this.to.set(plusDays(this.today(), 6));
    this.error.set(null);
    this.open.set(true);
  }

  protected setFrom(date: LogicalDate): void {
    this.from.set(date);
    if (!date) return;
    if (this.to() < date || this.to() > plusDays(date, 29)) this.to.set(plusDays(date, 6));
  }

  protected async save(): Promise<void> {
    this.busy.set(true);
    this.error.set(null);
    try {
      const target = this.target();
      this.pauses.set(
        await firstValueFrom(this.api.pause({ habitId: target === 'ALL' ? null : target, from: this.from(), to: this.to() })),
      );
      this.open.set(false);
      this.changed.emit();
    } catch (e) {
      this.error.set((e as { error?: { message?: string } })?.error?.message ?? 'Could not save that. Try again.');
    } finally {
      this.busy.set(false);
    }
  }

  protected async end(p: HabitPause): Promise<void> {
    this.busy.set(true);
    try {
      this.pauses.set(await firstValueFrom(this.api.endPause(p.id)));
      this.toasts.show(p.started ? `${p.habitName ?? 'Your habits'}: back on from today.` : 'Pause cancelled.');
      this.changed.emit();
    } catch {
      this.toasts.show('Could not end that pause. Try again.', { tone: 'penalty' });
    } finally {
      this.busy.set(false);
    }
  }
}
