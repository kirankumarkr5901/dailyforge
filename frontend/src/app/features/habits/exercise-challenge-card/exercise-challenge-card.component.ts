import { ChangeDetectionStrategy, Component, DestroyRef, computed, inject, input, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { firstValueFrom } from 'rxjs';
import { CircleCheck, Moon, Play, Square, LucideAngularModule } from 'lucide-angular';

import { Challenge, ChallengesApi } from '../../../core/challenges/challenges.api';
import { PointsStore } from '../../../core/points/points.store';
import { DfButtonComponent } from '../../../shared/ui/df-button/df-button.component';
import { DfStepperInputComponent } from '../../../shared/ui/df-stepper-input/df-stepper-input.component';
import { ToastService } from '../../../shared/ui/df-toast/toast.service';
import { finalTarget, formatAmount } from './exercise-challenge';

/**
 * The daily part of a 30-day exercise challenge (owner decisions 2026-12-12): day 1 is a
 * max test, then each day has a target. Holds use a timer (or a typed time); reps a
 * counter. Logging again keeps the best of the day. Rest days are optional: training
 * then counts like any day, and skipping never breaks the run.
 */
@Component({
  selector: 'df-exercise-challenge-card',
  imports: [FormsModule, LucideAngularModule, DfButtonComponent, DfStepperInputComponent],
  template: `
    @let c = challenge();
    @if (c.restToday && !c.doneToday) {
      <p class="ecc__rest"><lucide-icon [img]="icons.Moon" [size]="16" aria-hidden="true" /> Optional rest day: skip it and the run carries on, or train if you like.</p>
    }
      <p class="ecc__goal">
        @if (c.testValue == null) {
          <strong>Day 1: max test.</strong> {{ c.unit === 'REPS' ? 'Do as many good reps as you can.' : 'Hold as long as you can.' }}
          Your plan builds from this.
        } @else {
          Today: <strong>{{ amount(c.targetToday ?? 0) }}</strong>
          @if (c.todayValue != null) {
            · best today {{ amount(c.todayValue) }}
          }
        }
      </p>

      @if (c.doneToday) {
        <p class="ecc__done"><lucide-icon [img]="icons.CircleCheck" [size]="16" aria-hidden="true" /> Done for today</p>
      } @else if (c.unit === 'SECONDS') {
        <div class="ecc__timer" role="timer" aria-live="off">{{ amount(elapsed()) }}</div>
        @if (running()) {
          <button dfButton type="button" variant="primary" [fullWidth]="true" [loading]="busy()" (click)="stop()">
            <lucide-icon [img]="icons.Square" [size]="16" aria-hidden="true" /> Stop and log
          </button>
        } @else {
          <button dfButton type="button" variant="primary" [fullWidth]="true" [disabled]="busy()" (click)="start()">
            <lucide-icon [img]="icons.Play" [size]="16" aria-hidden="true" /> Start timer
          </button>
          <details class="ecc__manual">
            <summary>Type the time instead</summary>
            <div class="ecc__row">
              <df-stepper-input label="Seconds" suffix="s" [min]="1" [max]="3600" [step]="5" [ngModel]="typed()" (ngModelChange)="typed.set($event)" />
              <button dfButton type="button" variant="secondary" [loading]="busy()" (click)="log(typed())">Log</button>
            </div>
          </details>
        }
      } @else {
        <div class="ecc__row">
          <df-stepper-input label="Reps" [min]="1" [max]="500" [ngModel]="typed()" (ngModelChange)="typed.set($event)" />
          <button dfButton type="button" variant="primary" [loading]="busy()" (click)="log(typed())">Log</button>
        </div>
      }
    @if (c.testValue != null) {
      <p class="ecc__line">Day 1 test: {{ amount(c.testValue) }} → day 30: {{ amount(final()) }}</p>
    }
  `,
  styles: `
    :host { display: grid; gap: var(--space-2); }
    .ecc__goal, .ecc__line, .ecc__rest, .ecc__done { margin: 0; }
    .ecc__goal { line-height: 1.5; }
    .ecc__line { color: var(--ink-muted); font-size: var(--text-sm); }
    .ecc__rest, .ecc__done { display: flex; gap: var(--space-2); align-items: center; color: var(--heat-ink-2); font-weight: 600; }
    .ecc__timer { font-size: 2.5rem; font-weight: 700; font-variant-numeric: tabular-nums; text-align: center; }
    .ecc__row { display: grid; grid-template-columns: 1fr auto; gap: var(--space-2); align-items: end; }
    .ecc__manual summary { min-height: 44px; display: flex; align-items: center; color: var(--ink-muted); font-size: var(--text-sm);
      cursor: pointer; }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ExerciseChallengeCardComponent {
  private readonly api = inject(ChallengesApi);
  private readonly points = inject(PointsStore);
  private readonly toasts = inject(ToastService);

  readonly challenge = input.required<Challenge>();
  /** Logged: the section reloads. */
  readonly changed = output<void>();

  protected readonly icons = { CircleCheck, Moon, Play, Square };
  protected readonly running = signal(false);
  protected readonly elapsed = signal(0);
  protected readonly busy = signal(false);
  protected readonly typed = signal(30);
  protected readonly final = computed(() => finalTarget(this.challenge().unit, this.challenge().testValue ?? 0));

  private startedAt = 0;
  private tick: ReturnType<typeof setInterval> | null = null;

  constructor() {
    inject(DestroyRef).onDestroy(() => this.clear());
  }

  protected amount(v: number): string {
    return formatAmount(this.challenge().unit, v);
  }

  protected start(): void {
    this.startedAt = Date.now();
    this.elapsed.set(0);
    this.running.set(true);
    // Worked out from the clock, not counted, so a backgrounded tab still gets it right.
    this.tick = setInterval(() => this.elapsed.set(Math.floor((Date.now() - this.startedAt) / 1000)), 250);
  }

  protected async stop(): Promise<void> {
    const seconds = Math.floor((Date.now() - this.startedAt) / 1000);
    this.clear();
    this.running.set(false);
    this.elapsed.set(seconds);
    if (seconds < 1) return;
    await this.log(seconds);
  }

  protected async log(value: number): Promise<void> {
    if (!value || value < 1 || this.busy()) return;
    const c = this.challenge();
    const wasTest = c.testValue == null;
    this.busy.set(true);
    try {
      const result = await firstValueFrom(this.api.logAttempt(c.id, value));
      this.points.applyEnvelope(result.points);
      if (wasTest) {
        this.toasts.show(`Test logged: ${this.amount(value)}. Your 30-day plan is set.`, { tone: 'earned' });
      } else if (result.met) {
        this.toasts.show(`${this.amount(value)}. Target hit!`, { tone: 'earned', heatStep: 2 });
      } else {
        this.toasts.show(`${this.amount(value)}. ${this.amount(result.challenge.targetToday ?? 0)} needed today; try again.`, {
          tone: 'neutral',
        });
      }
      this.changed.emit();
    } catch {
      this.toasts.show('That did not save. Check your connection and try again.', { tone: 'penalty' });
    } finally {
      this.busy.set(false);
    }
  }

  private clear(): void {
    if (this.tick) clearInterval(this.tick);
    this.tick = null;
  }
}
