import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';

import { SessionStore } from '../../../core/auth/session.store';
import { SpendApi } from '../../../core/spend/spend.api';
import { GymStatus } from '../../../core/spend/spend.types';
import { ToastService } from '../../../shared/ui/df-toast/toast.service';

const LABELS = ['M', 'T', 'W', 'T', 'F', 'S', 'S'];
const NAMES = ['Monday', 'Tuesday', 'Wednesday', 'Thursday', 'Friday', 'Saturday', 'Sunday'];

/**
 * Gym weekdays (points ideas 11 and 16). A picked day that ends with no workout logged
 * costs points unless it was skipped; days not picked are rest days. Saved on each tap.
 */
@Component({
  selector: 'df-gym-days-settings',
  templateUrl: './gym-days-settings.component.html',
  styleUrl: './gym-days-settings.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GymDaysSettingsComponent {
  private readonly api = inject(SpendApi);
  private readonly toasts = inject(ToastService);
  protected readonly session = inject(SessionStore);

  protected readonly labels = LABELS;
  protected readonly names = NAMES;
  protected readonly status = signal<GymStatus | null>(null);
  protected readonly saving = signal(false);

  constructor() {
    void this.load();
  }

  private async load(): Promise<void> {
    try {
      this.status.set(await firstValueFrom(this.api.gymStatus()));
    } catch {
      this.status.set(null);
    }
  }

  protected isOn(bit: number): boolean {
    return ((this.status()?.days ?? 0) & (1 << bit)) !== 0;
  }

  protected async toggle(bit: number): Promise<void> {
    if (this.saving() || !this.session.editingEnabled()) {
      return;
    }
    const days = (this.status()?.days ?? 0) ^ (1 << bit);
    this.saving.set(true);
    try {
      this.status.set(await firstValueFrom(this.api.setGymDays(days)));
    } catch (error) {
      const message = (error as { error?: { message?: string } })?.error?.message;
      this.toasts.show(message ?? 'Could not save your gym days.', { tone: 'penalty' });
    } finally {
      this.saving.set(false);
    }
  }
}
