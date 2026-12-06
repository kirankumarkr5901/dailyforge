import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { BellRing, LucideAngularModule, Plus } from 'lucide-angular';

import { AuthSheetService } from '../../../core/auth/auth-sheet.service';
import { SessionStore } from '../../../core/auth/session.store';
import { PointsStore } from '../../../core/points/points.store';
import { PushService } from '../../../core/push/push.service';
import {
  Reminder,
  ReminderBoard,
  ReminderWrite,
  RemindersApi,
  reminderStatus,
} from '../../../core/reminders/reminders.api';
import { SyncStore } from '../../../core/sync/sync.store';
import { LogicalDate } from '../../../core/time/logical-date';
import { DfButtonComponent } from '../../../shared/ui/df-button/df-button.component';
import { DfCardComponent } from '../../../shared/ui/df-card/df-card.component';
import { DfEmptyStateComponent } from '../../../shared/ui/df-empty-state/df-empty-state.component';
import { DfSkeletonComponent } from '../../../shared/ui/df-skeleton/df-skeleton.component';
import { ToastService } from '../../../shared/ui/df-toast/toast.service';
import { ReminderFormSheetComponent } from '../reminder-form-sheet/reminder-form-sheet.component';

/**
 * Reminders (owner request): things to do now and then, like every weekday, every other
 * Sunday, the 2nd weekend of the month, or on a date. Due ones come first, with Done and
 * Skip; the rest show when they're next.
 */
@Component({
  selector: 'df-reminders-page',
  imports: [
    RouterLink,
    LucideAngularModule,
    DfButtonComponent,
    DfCardComponent,
    DfEmptyStateComponent,
    DfSkeletonComponent,
    ReminderFormSheetComponent,
  ],
  templateUrl: './reminders-page.component.html',
  styleUrl: './reminders-page.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RemindersPageComponent {
  private readonly api = inject(RemindersApi);
  private readonly toasts = inject(ToastService);
  private readonly points = inject(PointsStore);
  private readonly push = inject(PushService);
  private readonly sync = inject(SyncStore);
  private readonly authSheet = inject(AuthSheetService);
  protected readonly session = inject(SessionStore);

  protected readonly icon = BellRing;
  protected readonly addIcon = Plus;

  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);
  protected readonly reminders = signal<Reminder[] | null>(null);
  protected readonly busy = signal<string | null>(null);
  /** No device gets notifications yet, so say where to turn them on. */
  protected readonly noPush = signal(false);

  protected readonly formOpen = signal(false);
  protected readonly editing = signal<Reminder | null>(null);

  /** Today in the user's own time zone, from the server. */
  protected readonly today = signal<LogicalDate>('');

  protected readonly due = computed(() => (this.reminders() ?? []).filter((r) => r.dueOn));
  protected readonly later = computed(() =>
    (this.reminders() ?? [])
      .filter((r) => !r.dueOn)
      .sort((a, b) => (a.nextOn ?? '9999').localeCompare(b.nextOn ?? '9999')),
  );

  constructor() {
    let wasAuthenticated = false;
    effect(() => {
      const isAuthenticated = this.session.isAuthenticated();
      if (isAuthenticated && !wasAuthenticated) void this.load();
      if (!isAuthenticated && this.session.isResolved()) {
        this.reminders.set(null);
        this.loading.set(false);
      }
      wasAuthenticated = isAuthenticated;
    });
    this.sync.refreshes.pipe(takeUntilDestroyed()).subscribe(() => void this.load());
  }

  private async load(): Promise<void> {
    this.loading.set(true);
    this.error.set(null);
    try {
      this.show(await firstValueFrom(this.api.list()));
    } catch {
      this.error.set('Could not load your reminders. Check your connection and try again.');
    } finally {
      this.loading.set(false);
    }
    this.push
      .config()
      .then((c) => this.noPush.set(c.enabled && c.devices === 0))
      .catch(() => undefined);
  }

  protected status(r: Reminder): string {
    return reminderStatus(r, this.today());
  }

  protected add(): void {
    this.editing.set(null);
    this.formOpen.set(true);
  }

  protected edit(r: Reminder): void {
    this.editing.set(r);
    this.formOpen.set(true);
  }

  protected show(board: ReminderBoard): void {
    this.today.set(board.date);
    this.reminders.set(board.reminders);
  }

  protected done(r: Reminder): Promise<void> {
    return this.write(r.id, this.api.done(r.id));
  }

  protected skip(r: Reminder): Promise<void> {
    return this.write(r.id, this.api.skip(r.id));
  }

  private async write(id: string, call: ReturnType<RemindersApi['done']>): Promise<void> {
    if (this.busy()) return;
    this.busy.set(id);
    try {
      const result: ReminderWrite = await firstValueFrom(call);
      this.show(result.board);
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

  protected signIn(): void {
    this.authSheet.open('manual');
  }
}
