import { ChangeDetectionStrategy, Component, computed, effect, inject, input, output, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { LucideAngularModule, Snowflake } from 'lucide-angular';

import { SessionStore } from '../../core/auth/session.store';
import { PointsStore } from '../../core/points/points.store';
import { SpendApi } from '../../core/spend/spend.api';
import { FreezeKind, FreezeOffer, FreezeStatus } from '../../core/spend/spend.types';
import { DfButtonComponent } from '../ui/df-button/df-button.component';
import { DfCardComponent } from '../ui/df-card/df-card.component';
import { DfDisclosureComponent } from '../ui/df-disclosure/df-disclosure.component';
import { ToastService } from '../ui/df-toast/toast.service';

/**
 * "Save a streak" (points idea 3): streaks that can be frozen right now. A miss
 * yesterday is shown up front, since the streak is already gone without it; freezing
 * today ahead of a known miss sits behind a disclosure so it doesn't crowd the page.
 * The server says what can be frozen and what it costs; this only lists it.
 */
@Component({
  selector: 'df-streak-freeze-card',
  imports: [LucideAngularModule, DfButtonComponent, DfCardComponent, DfDisclosureComponent],
  templateUrl: './streak-freeze-card.component.html',
  styleUrl: './streak-freeze-card.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class StreakFreezeCardComponent {
  private readonly api = inject(SpendApi);
  protected readonly points = inject(PointsStore);
  private readonly toasts = inject(ToastService);
  private readonly session = inject(SessionStore);

  /** Which streaks this page shows. */
  readonly kinds = input<FreezeKind[]>(['HABIT']);
  /** Changes whenever the page reloads, so a tick made there is reflected here. */
  readonly refreshKey = input<unknown>(null);
  /** The yesterday date, to tell a missed day from today. */
  readonly today = input.required<string>();
  readonly frozen = output<void>();

  protected readonly icon = Snowflake;
  protected readonly status = signal<FreezeStatus | null>(null);
  protected readonly busy = signal<string | null>(null);

  private readonly offers = computed(() => {
    const status = this.status();
    const kinds = this.kinds();
    return status && status.enabled ? status.offers.filter((o) => kinds.includes(o.kind)) : [];
  });
  protected readonly missed = computed(() => this.offers().filter((o) => o.date !== this.today()));
  protected readonly forToday = computed(() => this.offers().filter((o) => o.date === this.today()));
  protected readonly left = computed(() => {
    const s = this.status();
    return s ? Math.max(0, s.perMonth - s.usedThisMonth) : 0;
  });

  constructor() {
    // Saving a streak is an edit, so the card shows only in editing mode (Settings),
    // like adding or changing habits.
    effect(() => {
      this.refreshKey();
      if (this.session.isAuthenticated() && this.session.editingEnabled()) {
        void this.load();
      } else {
        this.status.set(null);
      }
    });
  }

  private async load(): Promise<void> {
    try {
      this.status.set(await firstValueFrom(this.api.freezeStatus()));
    } catch {
      this.status.set(null);
    }
  }

  protected key(offer: FreezeOffer): string {
    return `${offer.kind}:${offer.targetId ?? ''}:${offer.date}`;
  }

  protected canAfford(): boolean {
    const s = this.status();
    return !!s && this.points.total() >= s.price;
  }

  protected async freeze(offer: FreezeOffer): Promise<void> {
    if (this.busy()) {
      return;
    }
    this.busy.set(this.key(offer));
    try {
      const response = await firstValueFrom(this.api.freeze(offer.kind, offer.targetId, offer.date));
      this.points.applyEnvelope(response.points);
      this.toasts.show(`${offer.name}: ${offer.streak}-day streak saved.`);
      await this.load();
      this.frozen.emit();
    } catch (error) {
      const message = (error as { error?: { message?: string } })?.error?.message;
      this.toasts.show(message ?? 'Could not freeze that streak. Try again.', { tone: 'penalty' });
    } finally {
      this.busy.set(null);
    }
  }
}
