import { ChangeDetectionStrategy, Component, computed, effect, inject, input, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { firstValueFrom } from 'rxjs';

import { PlayApi } from '../../../core/play/play.api';
import { Prediction, PredictionStatus } from '../../../core/play/play.types';
import { DfButtonComponent } from '../../../shared/ui/df-button/df-button.component';
import { DfCardComponent } from '../../../shared/ui/df-card/df-card.component';
import { DfStepperInputComponent } from '../../../shared/ui/df-stepper-input/df-stepper-input.component';
import { ToastService } from '../../../shared/ui/df-toast/toast.service';

/**
 * Fun idea F8, predict your week (owner decision 2026-12-12): on Monday or Tuesday guess
 * this week's workout days and km run; it's scored after Sunday. Within 10% pays the
 * "exact" amount, within 25% the "close" one, both editable in Settings.
 */
@Component({
  selector: 'df-predict-week',
  imports: [FormsModule, DfCardComponent, DfButtonComponent, DfStepperInputComponent],
  template: `
    @if (status(); as s) {
      @if (s.current; as c) {
        <df-card class="pw">
          <p class="pw__label">Your prediction this week</p>
          <p class="pw__main">{{ c.workouts }} workout days · {{ c.km }} km</p>
          <p class="pw__sub">So far: {{ s.workoutsSoFar }} days · {{ s.kmSoFar }} km</p>
          @if (s.last; as last) {
            <p class="pw__sub">{{ lastLine(last) }}</p>
          }
        </df-card>
      } @else if (s.canPredict) {
        <df-card class="pw">
          <p class="pw__label">Predict your week</p>
          <p class="pw__sub">Spot on pays +{{ s.exactPoints }}, close pays +{{ s.closePoints }}. Scored after Sunday.</p>
          <div class="pw__inputs">
            <df-stepper-input label="Workout days" [min]="0" [max]="7" [ngModel]="workouts()" (ngModelChange)="workouts.set($event)" />
            <df-stepper-input label="Km run" suffix="km" [min]="0" [max]="300" [ngModel]="km()" (ngModelChange)="km.set($event)" />
          </div>
          <button dfButton type="button" variant="primary" [fullWidth]="true" [loading]="saving()" (click)="save()">Lock it in</button>
          @if (s.last; as last) {
            <p class="pw__sub">{{ lastLine(last) }}</p>
          }
        </df-card>
      } @else if (s.last; as last) {
        @if (showLastOnly()) {
          <df-card class="pw">
            <p class="pw__label">Last week's prediction</p>
            <p class="pw__main">{{ lastLine(last) }}</p>
          </df-card>
        }
      }
    }
  `,
  styles: `
    :host { display: block; }
    .pw { display: grid; gap: var(--space-2); }
    .pw__label { margin: 0; color: var(--ink-muted); font-size: var(--text-sm); }
    .pw__main { margin: 0; font-weight: 600; }
    .pw__sub { margin: 0; color: var(--ink-muted); font-size: var(--text-sm); }
    .pw__inputs { display: grid; grid-template-columns: 1fr 1fr; gap: var(--space-3); }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PredictWeekComponent {
  private readonly api = inject(PlayApi);
  private readonly toasts = inject(ToastService);

  readonly today = input.required<string>();
  protected readonly status = signal<PredictionStatus | null>(null);
  protected readonly workouts = signal(4);
  protected readonly km = signal(10);
  protected readonly saving = signal(false);

  /** Last week's result shows alone only in the days right after it was scored. */
  protected readonly showLastOnly = computed(() => {
    const s = this.status();
    if (!s?.last?.result) return false;
    const days = (Date.parse(this.today()) - Date.parse(s.weekStart)) / 86_400_000;
    return days <= 2;
  });

  constructor() {
    effect(() => {
      this.today();
      void this.load();
    });
  }

  protected lastLine(p: Prediction): string {
    if (!p.result) return '';
    const actual = `${p.actualWorkouts ?? 0} days · ${p.actualKm ?? 0} km`;
    const guess = `you said ${p.workouts} · ${p.km} km`;
    const verdict = p.result === 'EXACT' ? 'Spot on!' : p.result === 'CLOSE' ? 'Close!' : 'Missed it.';
    return `Last week: ${actual} (${guess}). ${verdict}`;
  }

  protected async save(): Promise<void> {
    this.saving.set(true);
    try {
      this.status.set(await firstValueFrom(this.api.predict(this.workouts(), this.km())));
      this.toasts.show('Prediction locked in', { tone: 'neutral' });
    } catch {
      this.toasts.show("Couldn't save your prediction", { tone: 'penalty' });
    } finally {
      this.saving.set(false);
    }
  }

  private async load(): Promise<void> {
    try {
      this.status.set(await firstValueFrom(this.api.prediction()));
    } catch {
      this.status.set(null);
    }
  }
}
