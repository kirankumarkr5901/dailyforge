import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { firstValueFrom } from 'rxjs';

import { AuthApi } from '../../../core/auth/auth.api';
import { SessionStore } from '../../../core/auth/session.store';
import { SpendApi } from '../../../core/spend/spend.api';
import { PointCost } from '../../../core/spend/spend.types';
import { DfStepperInputComponent } from '../../../shared/ui/df-stepper-input/df-stepper-input.component';
import { ToastService } from '../../../shared/ui/df-toast/toast.service';

/** The penalties and adventure payouts you can change (owner decision: start small, keep them editable). */
@Component({
  selector: 'df-point-costs-settings',
  imports: [FormsModule, DfStepperInputComponent],
  template: `
    <div class="costs">
      <df-stepper-input
        label="All habits done in a day"
        suffix="pts"
        hint="Paid when every habit due that day is ticked. 0 turns it off. Days already paid keep their points."
        [min]="0"
        [max]="1000"
        [step]="5"
        [disabled]="!session.editingEnabled()"
        [ngModel]="dayBonus()"
        (ngModelChange)="setDayBonus($event)"
      />
      @for (cost of costs(); track cost.ruleCode + cost.field) {
        <df-stepper-input
          [label]="cost.label"
          [suffix]="cost.unit || null"
          [hint]="cost.value === cost.defaultValue ? null : 'Default ' + cost.defaultValue"
          [min]="cost.min"
          [max]="cost.max"
          [disabled]="!session.editingEnabled()"
          [ngModel]="cost.value"
          (ngModelChange)="set(cost, $event)"
        />
      }
    </div>
  `,
  styles: `
    .costs {
      display: grid;
      gap: var(--space-4);
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PointCostsSettingsComponent {
  private readonly api = inject(SpendApi);
  private readonly toasts = inject(ToastService);
  protected readonly session = inject(SessionStore);

  protected readonly costs = signal<PointCost[]>([]);
  private readonly auth = inject(AuthApi);
  protected readonly dayBonus = signal(this.session.user()?.settings.commitmentBonus ?? 0);
  private readonly timers = new Map<string, ReturnType<typeof setTimeout>>();

  constructor() {
    void firstValueFrom(this.api.pointCosts()).then(
      (costs) => this.costs.set(costs),
      () => this.costs.set([]),
    );
  }

  protected setDayBonus(value: number): void {
    if (value === this.dayBonus()) {
      return;
    }
    this.dayBonus.set(value);
    clearTimeout(this.timers.get('dayBonus'));
    this.timers.set('dayBonus', setTimeout(() => {
      firstValueFrom(this.auth.updateSettings({ commitmentBonus: value }, this.session.user()?.settings.version)).then(
        (settings) => {
          const user = this.session.user();
          if (user) this.session.patchUser({ ...user, settings });
        },
        () => {
          this.dayBonus.set(this.session.user()?.settings.commitmentBonus ?? 0);
          this.toasts.show('Could not save that. Try again.', { tone: 'penalty' });
        },
      );
    }, 600));
  }

  /** Saved shortly after the last tap, so stepping 30 → 20 is one write, not ten. */
  protected set(cost: PointCost, value: number): void {
    if (value === cost.value) {
      return;
    }
    this.costs.update((all) => all.map((c) => (c === cost ? { ...c, value } : c)));
    const key = cost.ruleCode + ':' + cost.field;
    clearTimeout(this.timers.get(key));
    this.timers.set(key, setTimeout(() => {
      firstValueFrom(this.api.setPointCost(cost.ruleCode, cost.field, value)).then(
        (costs) => this.costs.set(costs),
        () => this.toasts.show('Could not save that. Try again.', { tone: 'penalty' }),
      );
    }, 600));
  }
}
