import { ChangeDetectionStrategy, Component, computed, effect, inject, input, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';

import { PointsStore } from '../../../core/points/points.store';
import { SpendApi } from '../../../core/spend/spend.api';
import { EnvelopeResponse, GymDay, GymStatus } from '../../../core/spend/spend.types';
import { formatLong } from '../../../core/time/logical-date';
import { DfCardComponent } from '../../../shared/ui/df-card/df-card.component';
import { ToastService } from '../../../shared/ui/df-toast/toast.service';

/**
 * Gym days for the coming week (points ideas 11 and 16): each picked day, whether it is
 * trained or skipped, and a Skip with its price (free while the week's rest swap is
 * unused). Hidden when no gym days are picked.
 */
@Component({
  selector: 'df-gym-week',
  imports: [DfCardComponent],
  templateUrl: './gym-week.component.html',
  styleUrl: './gym-week.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GymWeekComponent {
  private readonly api = inject(SpendApi);
  private readonly points = inject(PointsStore);
  private readonly toasts = inject(ToastService);

  /** Changes when the page reloads, so a workout logged there shows as trained. */
  readonly refreshKey = input<unknown>(null);

  protected readonly status = signal<GymStatus | null>(null);
  protected readonly busy = signal<string | null>(null);
  protected readonly gymDays = computed(() => this.status()?.week.filter((d) => d.gymDay) ?? []);

  constructor() {
    effect(() => {
      this.refreshKey();
      void this.load();
    });
  }

  private async load(): Promise<void> {
    try {
      this.status.set(await firstValueFrom(this.api.gymStatus()));
    } catch {
      this.status.set(null);
    }
  }

  protected label(day: GymDay): string {
    return day.date === this.status()?.week[0]?.date ? 'Today' : formatLong(day.date);
  }

  protected async skip(day: GymDay): Promise<void> {
    const done = day.skipCost === 0 ? 'Rest swap used. No points.' : `Skipped. ${day.skipCost} pts.`;
    await this.run(day, () => firstValueFrom(this.api.skipGymDay(day.date)), done);
  }

  protected async unskip(day: GymDay): Promise<void> {
    await this.run(day, () => firstValueFrom(this.api.unskipGymDay(day.date)), 'Skip taken back.');
  }

  private async run(day: GymDay, call: () => Promise<EnvelopeResponse>, done: string): Promise<void> {
    if (this.busy()) {
      return;
    }
    this.busy.set(day.date);
    try {
      const response = await call();
      this.points.applyEnvelope(response.points);
      this.toasts.show(done);
      await this.load();
    } catch (error) {
      const message = (error as { error?: { message?: string } })?.error?.message;
      this.toasts.show(message ?? 'That did not work. Try again.', { tone: 'penalty' });
    } finally {
      this.busy.set(null);
    }
  }
}
