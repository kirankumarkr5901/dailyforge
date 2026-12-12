import { ChangeDetectionStrategy, Component, computed, effect, inject, input, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { firstValueFrom } from 'rxjs';

import { PointsStore } from '../../../core/points/points.store';
import { SpendApi } from '../../../core/spend/spend.api';
import { Stake, StakeMetric, StakeStatus } from '../../../core/spend/spend.types';
import { DfButtonComponent } from '../../../shared/ui/df-button/df-button.component';
import { DfCardComponent } from '../../../shared/ui/df-card/df-card.component';
import { DfSelectComponent, DfSelectOption } from '../../../shared/ui/df-select/df-select.component';
import { DfStepperInputComponent } from '../../../shared/ui/df-stepper-input/df-stepper-input.component';
import { ToastService } from '../../../shared/ui/df-toast/toast.service';

const METRIC_OPTIONS: readonly DfSelectOption[] = [
  { value: 'WORKOUTS', label: 'Workouts' },
  { value: 'RUNS', label: 'Runs' },
  { value: 'RUN_KM', label: 'Km run' },
];

/**
 * Stakes (points idea 2): bet points on this week's goal on Monday or Tuesday. Hit it
 * and get double back; miss it and the stake is gone. The server settles and pays; this
 * shows the bet, its progress, and the form while bets are open.
 */
@Component({
  selector: 'df-stake-card',
  imports: [FormsModule, DfButtonComponent, DfCardComponent, DfSelectComponent, DfStepperInputComponent],
  templateUrl: './stake-card.component.html',
  styleUrl: './stake-card.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class StakeCardComponent {
  private readonly api = inject(SpendApi);
  private readonly toasts = inject(ToastService);
  protected readonly points = inject(PointsStore);

  readonly refreshKey = input<unknown>(null);

  protected readonly metricOptions = METRIC_OPTIONS;
  protected readonly status = signal<StakeStatus | null>(null);
  protected readonly metric = signal<StakeMetric>('WORKOUTS');
  protected readonly target = signal(4);
  protected readonly amount = signal(100);
  protected readonly placing = signal(false);

  protected readonly lastResult = computed(() => this.status()?.recent[0] ?? null);

  constructor() {
    effect(() => {
      this.refreshKey();
      void this.load();
    });
  }

  private async load(): Promise<void> {
    try {
      const status = await firstValueFrom(this.api.stakeStatus());
      this.status.set(status);
      if (this.amount() < status.minAmount) {
        this.amount.set(status.minAmount);
      }
    } catch {
      this.status.set(null);
    }
  }

  protected describe(stake: Pick<Stake, 'metric' | 'target'>): string {
    const n = stake.target;
    switch (stake.metric) {
      case 'WORKOUTS':
        return `${n} ${n === 1 ? 'workout' : 'workouts'}`;
      case 'RUNS':
        return `${n} ${n === 1 ? 'run' : 'runs'}`;
      default:
        return `${n} km run`;
    }
  }

  protected percent(stake: Stake): number {
    return Math.min(100, Math.round((stake.progress / stake.target) * 100));
  }

  protected targetMax(): number {
    return this.metric() === 'WORKOUTS' ? 7 : this.metric() === 'RUNS' ? 14 : 300;
  }

  protected setMetric(metric: StakeMetric): void {
    this.metric.set(metric);
    this.target.set(metric === 'WORKOUTS' ? 4 : metric === 'RUNS' ? 3 : 15);
  }

  protected async place(): Promise<void> {
    if (this.placing()) {
      return;
    }
    this.placing.set(true);
    try {
      const response = await firstValueFrom(this.api.placeStake(this.metric(), this.target(), this.amount()));
      this.points.applyEnvelope(response.points);
      this.toasts.show(`Bet placed: ${this.describe({ metric: this.metric(), target: this.target() })} this week.`);
      await this.load();
    } catch (error) {
      const message = (error as { error?: { message?: string } })?.error?.message;
      this.toasts.show(message ?? 'Could not place that bet. Try again.', { tone: 'penalty' });
    } finally {
      this.placing.set(false);
    }
  }
}
