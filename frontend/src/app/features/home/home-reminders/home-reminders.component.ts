import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  signal,
  untracked,
} from '@angular/core';
import { RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { BellRing, Circle, CircleCheck, LucideAngularModule } from 'lucide-angular';

import { SessionStore } from '../../../core/auth/session.store';
import { PointsStore } from '../../../core/points/points.store';
import {
  Reminder,
  ReminderWrite,
  RemindersApi,
  reminderStatus,
} from '../../../core/reminders/reminders.api';
import { LogicalDate } from '../../../core/time/logical-date';
import { DfCardComponent } from '../../../shared/ui/df-card/df-card.component';
import { ToastService } from '../../../shared/ui/df-toast/toast.service';

/**
 * Reminders due today or still waiting, at the top of Home (owner request), always open.
 * Tick to mark one done, or skip it this time; ones done today stay, ticked, while
 * others are still due. Once every due one is done or skipped, the card goes away.
 */
@Component({
  selector: 'df-home-reminders',
  imports: [RouterLink, LucideAngularModule, DfCardComponent],
  templateUrl: './home-reminders.component.html',
  styleUrl: './home-reminders.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class HomeRemindersComponent {
  private readonly api = inject(RemindersApi);
  private readonly points = inject(PointsStore);
  private readonly toasts = inject(ToastService);
  private readonly session = inject(SessionStore);

  /** Home's day; reminders show only when it is the server's today. */
  readonly date = input.required<LogicalDate>();

  protected readonly icon = BellRing;
  protected readonly doneIcon = CircleCheck;
  protected readonly openIcon = Circle;

  private readonly today = signal<LogicalDate | null>(null);
  private readonly all = signal<Reminder[]>([]);
  protected readonly busy = signal<string | null>(null);

  /** Due (or overdue) first, then the ones done today. */
  protected readonly items = computed(() => {
    if (this.today() !== this.date()) return [];
    // Once nothing is left to do or skip, the card goes away (owner request).
    if (!this.all().some((r) => r.dueOn)) return [];
    const list = this.all().filter((r) => r.dueOn || r.doneToday);
    return [...list.filter((r) => r.overdue), ...list.filter((r) => !r.overdue)];
  });
  protected readonly openCount = computed(() => this.items().filter((r) => r.dueOn).length);

  constructor() {
    effect(() => {
      this.date();
      untracked(() => void this.load());
    });
  }

  private async load(): Promise<void> {
    if (!this.session.featureEnabled('REMINDERS')) {
      this.all.set([]);
      return;
    }
    try {
      const board = await firstValueFrom(this.api.list());
      this.today.set(board.date);
      this.all.set(board.reminders);
    } catch {
      // Home stays usable without this card; the Reminders page shows the error.
    }
  }

  protected status(r: Reminder): string {
    return r.dueOn ? reminderStatus(r, this.date()) : 'Done';
  }

  protected toggle(r: Reminder): Promise<void> {
    return this.write(r.id, r.dueOn ? this.api.done(r.id) : this.api.undo(r.id));
  }

  protected skip(r: Reminder): Promise<void> {
    return this.write(r.id, this.api.skip(r.id));
  }

  private async write(id: string, call: ReturnType<RemindersApi['done']>): Promise<void> {
    if (this.busy()) return;
    this.busy.set(id);
    try {
      const result: ReminderWrite = await firstValueFrom(call);
      this.today.set(result.board.date);
      this.all.set(result.board.reminders);
      this.points.applyEnvelope(result.points);
      const delta = result.points.delta;
      if (delta !== 0) {
        this.toasts.show(`${delta > 0 ? '+' : ''}${delta} pts`, {
          tone: delta > 0 ? 'earned' : 'penalty',
          heatStep: 1,
        });
      }
    } catch {
      this.toasts.show('That did not save. Check your connection and try again.', {
        tone: 'penalty',
      });
    } finally {
      this.busy.set(null);
    }
  }
}
