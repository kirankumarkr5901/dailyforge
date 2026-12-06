import { HttpErrorResponse } from '@angular/common/http';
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
import { FormsModule } from '@angular/forms';
import { firstValueFrom } from 'rxjs';

import { SessionStore } from '../../../core/auth/session.store';
import { BodyPlan, BodyTargets, Forecast, ScaleApi } from '../../../core/body/scale.api';
import { energyExplained } from '../../../core/body/energy.types';
import { formatLong } from '../../../core/time/logical-date';
import { DfButtonComponent } from '../../../shared/ui/df-button/df-button.component';
import { DfCardComponent } from '../../../shared/ui/df-card/df-card.component';
import { DfSheetComponent } from '../../../shared/ui/df-sheet/df-sheet.component';
import { DfStepperInputComponent } from '../../../shared/ui/df-stepper-input/df-stepper-input.component';
import { ToastService } from '../../../shared/ui/df-toast/toast.service';
import { DfDisclosureComponent } from '../../../shared/ui/df-disclosure/df-disclosure.component';
import { round2 } from '../../../core/format/decimals';

type TargetKey = keyof BodyTargets;

/** Which target each figure uses, and its stepper. */
const TARGET_FIELDS: readonly {
  key: TargetKey;
  metric: Forecast['metric'];
  label: string;
  unit: string;
  max: number;
  step: number;
  decimals: number;
}[] = [
  {
    key: 'bodyFatPct',
    metric: 'BODY_FAT',
    label: 'Body fat',
    unit: '%',
    max: 60,
    step: 0.5,
    decimals: 2,
  },
  {
    key: 'visceralFat',
    metric: 'VISCERAL_FAT',
    label: 'Visceral fat',
    unit: '',
    max: 30,
    step: 1,
    decimals: 0,
  },
  {
    key: 'muscleMassKg',
    metric: 'MUSCLE_MASS',
    label: 'Muscle mass',
    unit: 'kg',
    max: 150,
    step: 0.5,
    decimals: 2,
  },
  {
    key: 'weightKg',
    metric: 'WEIGHT',
    label: 'Weight',
    unit: 'kg',
    max: 300,
    step: 0.5,
    decimals: 2,
  },
];

/**
 * "Where you're heading" on the Body screen (owner request): body fat, visceral fat,
 * muscle mass and weight, each with its weekly trend and when it reaches its target at
 * that rate. Targets are healthy suggestions until the user sets their own.
 */
@Component({
  selector: 'df-forecast-card',
  imports: [
    DfDisclosureComponent,
    FormsModule,
    DfButtonComponent,
    DfCardComponent,
    DfSheetComponent,
    DfStepperInputComponent,
  ],
  templateUrl: './forecast-card.component.html',
  styleUrl: './forecast-card.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ForecastCardComponent {
  private readonly api = inject(ScaleApi);
  private readonly toasts = inject(ToastService);
  private readonly session = inject(SessionStore);

  /** Bumped by the page when a reading or weigh-in is saved, to look again. */
  readonly version = input(0);

  protected readonly forecasts = signal<Forecast[] | null>(null);
  private readonly own = signal<BodyTargets | null>(null);

  /** Shown once there is anything to say: a weigh-in or a scale reading. */
  /** Eating the budget against the daily burn (owner request: count what's really done). */
  protected readonly plan = signal<BodyPlan | null>(null);

  protected burnText(p: BodyPlan): string {
    return energyExplained(p.energy);
  }

  /** "Eating 1,930 a day: −0.45 kg a week, 68.5 kg (15% body fat) around 14 Mar." */
  protected planText(p: BodyPlan): string {
    const rate = Math.round(p.kgPerWeek * 100) / 100;
    const pace = rate === 0 ? 'about steady' : `${rate > 0 ? '+' : '−'}${Math.abs(rate)} kg a week`;
    let text = `At your budget of ${p.budgetKcal.toLocaleString()} kcal: ${pace}`;
    if (p.goalWeightKg !== null) {
      const goal = `${p.goalWeightKg} kg${p.goalBodyFatPct !== null ? ` (${p.goalBodyFatPct}% body fat)` : ''}`;
      text += p.reachBy
        ? `, reaching ${goal} around ${formatLong(p.reachBy)}`
        : `; ${goal} isn't reached at this pace`;
    }
    return text + '.';
  }

  /** "6,500 steps a day · 5 workouts and 5 km of running a week." */
  protected activityText(p: BodyPlan): string {
    const e = p.energy;
    const bits: string[] = [];
    if (e.stepDays > 0)
      bits.push(`${e.avgSteps.toLocaleString()} steps a day (${e.stepDays} days entered)`);
    const week: string[] = [];
    if (e.workoutSessionsPerWeek > 0) week.push(`${e.workoutSessionsPerWeek} workouts`);
    if (e.runKmPerWeek > 0) week.push(`${e.runKmPerWeek} km of running`);
    if (week.length) bits.push(`${week.join(' and ')} a week`);
    return bits.length ? `Last 4 weeks: ${bits.join(' · ')}.` : '';
  }

  protected readonly visible = computed(() =>
    (this.forecasts() ?? []).some((f) => f.current !== null),
  );

  protected readonly fields = TARGET_FIELDS;
  protected readonly editing = signal(false);
  protected readonly drafts = signal<Record<TargetKey, number>>({
    bodyFatPct: 0,
    weightKg: 0,
    muscleMassKg: 0,
    visceralFat: 0,
  });
  protected readonly saving = signal(false);

  constructor() {
    effect(() => {
      this.version();
      if (this.session.isAuthenticated()) untracked(() => void this.load());
    });
  }

  private async load(): Promise<void> {
    try {
      const r = await firstValueFrom(this.api.forecast());
      this.forecasts.set(r.forecasts);
      this.own.set(r.ownTargets);
      this.plan.set(r.plan);
    } catch {
      this.forecasts.set([]);
    }
  }

  protected value(n: number | null, unit: string): string {
    if (n === null) return '—';
    const shown = round2(n);
    return unit ? `${shown} ${unit}` : String(shown);
  }

  protected rate(f: Forecast): string {
    if (f.perWeek === null) return '';
    const r = Math.round(f.perWeek * 100) / 100;
    const sign = r > 0 ? '+' : r < 0 ? '−' : '±';
    return `${sign}${Math.abs(r)}${f.unit ? ' ' + f.unit : ''} a week`;
  }

  /** Whether the trend is going the good way, for its colour. */
  protected tone(f: Forecast): 'good' | 'bad' | 'flat' {
    if (f.status === 'ON_TRACK' || f.status === 'REACHED') return 'good';
    if (f.status === 'AWAY') return 'bad';
    return 'flat';
  }

  protected targetText(f: Forecast): string {
    if (f.target === null) return '';
    return `${this.value(f.target, f.unit)}${f.ownTarget ? '' : ' (suggested)'}`;
  }

  protected line(f: Forecast): string {
    const target = this.targetText(f);
    switch (f.status) {
      case 'NOT_ENOUGH_DATA':
        return `Needs 3 readings over 2 weeks or more (${f.readings} so far).`;
      case 'STALE':
        return 'Last reading is over 4 weeks old. Add a new one to see where you’re heading.';
      case 'REACHED':
        return `At your target of ${target}.`;
      case 'ON_TRACK':
        return f.reachBy
          ? `${target} around ${formatLong(f.reachBy)} at this rate.`
          : `Heading for ${target}, but more than 2 years away at this rate.`;
      case 'FLAT':
        return `Holding steady. Target ${target}.`;
      case 'AWAY':
        return `Moving away from ${target}.`;
      case 'NO_TARGET':
        return f.in12Weeks !== null
          ? `About ${this.value(f.in12Weeks, f.unit)} in 12 weeks at this rate.`
          : '';
    }
  }

  protected startEdit(): void {
    const own = this.own();
    this.drafts.set({
      bodyFatPct: own?.bodyFatPct ?? 0,
      weightKg: own?.weightKg ?? 0,
      muscleMassKg: own?.muscleMassKg ?? 0,
      visceralFat: own?.visceralFat ?? 0,
    });
    this.editing.set(true);
  }

  protected suggestionFor(metric: Forecast['metric']): string {
    const f = this.forecasts()?.find((x) => x.metric === metric);
    if (!f || f.ownTarget || f.target === null) return '0 = the app suggests one';
    return `0 = suggested ${this.value(f.target, f.unit)}`;
  }

  protected setDraft(key: TargetKey, v: number): void {
    this.drafts.update((d) => ({ ...d, [key]: v }));
  }

  protected async saveTargets(): Promise<void> {
    if (this.saving()) return;
    this.saving.set(true);
    const d = this.drafts();
    const orNull = (v: number) => (v > 0 ? v : null);
    try {
      await firstValueFrom(
        this.api.saveTargets({
          bodyFatPct: orNull(d.bodyFatPct),
          weightKg: orNull(d.weightKg),
          muscleMassKg: orNull(d.muscleMassKg),
          visceralFat: orNull(d.visceralFat),
        }),
      );
      this.editing.set(false);
      this.toasts.show('Targets saved.');
      await this.load();
    } catch (e) {
      const message =
        e instanceof HttpErrorResponse && typeof e.error?.message === 'string'
          ? e.error.message
          : null;
      this.toasts.show(message ?? 'That did not save. Try again.', { tone: 'penalty' });
    } finally {
      this.saving.set(false);
    }
  }
}
