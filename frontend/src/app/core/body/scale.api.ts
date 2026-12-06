import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../../environments/environment';
import { LogicalDate } from '../time/logical-date';
import { Energy } from './energy.types';

/** One day's smart-scale reading (owner request); any figure may be missing. */
export interface ScaleReading {
  date: LogicalDate;
  weightKg: number | null;
  bodyFatPct: number | null;
  muscleMassKg: number | null;
  muscleRatePct: number | null;
  bodyWaterPct: number | null;
  boneMassKg: number | null;
  bmrKcal: number | null;
  proteinPct: number | null;
  visceralFat: number | null;
  subcutaneousFatPct: number | null;
  bodyAge: number | null;
}

export type ScaleField = Exclude<keyof ScaleReading, 'date'>;

/**
 * The figures, in the order they're shown. `better` says which way is good, for the
 * colour of a change: down for fat, up for muscle, none where it depends.
 */
export const SCALE_FIELDS: readonly {
  key: ScaleField;
  label: string;
  unit: string;
  min: number;
  max: number;
  step: number;
  decimals: number;
  better: 'up' | 'down' | null;
}[] = [
  {
    key: 'weightKg',
    label: 'Weight',
    unit: 'kg',
    min: 20,
    max: 400,
    step: 0.05,
    decimals: 2,
    better: null,
  },
  {
    key: 'bodyFatPct',
    label: 'Body fat',
    unit: '%',
    min: 2,
    max: 75,
    step: 0.1,
    decimals: 2,
    better: 'down',
  },
  {
    key: 'muscleMassKg',
    label: 'Muscle mass',
    unit: 'kg',
    min: 5,
    max: 200,
    step: 0.05,
    decimals: 2,
    better: 'up',
  },
  {
    key: 'muscleRatePct',
    label: 'Muscle rate',
    unit: '%',
    min: 5,
    max: 95,
    step: 0.1,
    decimals: 2,
    better: 'up',
  },
  {
    key: 'bodyWaterPct',
    label: 'Body water',
    unit: '%',
    min: 20,
    max: 85,
    step: 0.1,
    decimals: 2,
    better: null,
  },
  {
    key: 'boneMassKg',
    label: 'Bone mass',
    unit: 'kg',
    min: 0.5,
    max: 10,
    step: 0.1,
    decimals: 2,
    better: null,
  },
  {
    key: 'bmrKcal',
    label: 'BMR',
    unit: 'kcal',
    min: 500,
    max: 5000,
    step: 10,
    decimals: 0,
    better: null,
  },
  {
    key: 'proteinPct',
    label: 'Protein',
    unit: '%',
    min: 3,
    max: 40,
    step: 0.1,
    decimals: 2,
    better: null,
  },
  {
    key: 'visceralFat',
    label: 'Visceral fat',
    unit: '',
    min: 1,
    max: 60,
    step: 1,
    decimals: 0,
    better: 'down',
  },
  {
    key: 'subcutaneousFatPct',
    label: 'Subcutaneous fat',
    unit: '%',
    min: 1,
    max: 70,
    step: 0.1,
    decimals: 2,
    better: 'down',
  },
  {
    key: 'bodyAge',
    label: 'Body age',
    unit: 'yrs',
    min: 10,
    max: 120,
    step: 1,
    decimals: 0,
    better: 'down',
  },
];

export type ForecastStatus =
  'NOT_ENOUGH_DATA' | 'STALE' | 'REACHED' | 'ON_TRACK' | 'FLAT' | 'AWAY' | 'NO_TARGET';

/** "Where you're heading": one figure's trend and when it reaches its target. */
export interface Forecast {
  metric: 'BODY_FAT' | 'VISCERAL_FAT' | 'MUSCLE_MASS' | 'WEIGHT';
  label: string;
  unit: string;
  current: number | null;
  perWeek: number | null;
  target: number | null;
  /** The user's own target; false means the app's suggestion. */
  ownTarget: boolean;
  lowerIsBetter: boolean | null;
  status: ForecastStatus;
  reachBy: LogicalDate | null;
  in4Weeks: number | null;
  in12Weeks: number | null;
  readings: number;
}

/** Eating the calorie budget against the daily burn: the weekly change and when it reaches the goal. */
export interface BodyPlan {
  tdeeKcal: number;
  method: 'LEARNED' | 'ACTIVITY';
  budgetKcal: number;
  weightKg: number;
  kgPerWeek: number;
  goalWeightKg: number | null;
  goalBodyFatPct: number | null;
  reachBy: LogicalDate | null;
  energy: Energy;
}

export interface BodyTargets {
  bodyFatPct: number | null;
  weightKg: number | null;
  muscleMassKg: number | null;
  visceralFat: number | null;
}

@Injectable({ providedIn: 'root' })
export class ScaleApi {
  private readonly http = inject(HttpClient);
  private readonly base = `${environment.apiBaseUrl}/body-metrics/scale`;

  /** Newest first. */
  list(limit = 26): Observable<{ readings: ScaleReading[] }> {
    return this.http.get<{ readings: ScaleReading[] }>(this.base, { params: { limit } });
  }

  save(date: LogicalDate, figures: Partial<Record<ScaleField, number>>): Observable<ScaleReading> {
    return this.http.put<ScaleReading>(`${this.base}/${date}`, figures);
  }

  delete(date: LogicalDate): Observable<void> {
    return this.http.delete<void>(`${this.base}/${date}`);
  }

  forecast(): Observable<{
    forecasts: Forecast[];
    ownTargets: BodyTargets;
    plan: BodyPlan | null;
  }> {
    return this.http.get<{ forecasts: Forecast[]; ownTargets: BodyTargets; plan: BodyPlan | null }>(
      `${this.base}/forecast`,
    );
  }

  /** A null target goes back to the app's suggestion. */
  saveTargets(targets: BodyTargets): Observable<BodyTargets> {
    return this.http.put<BodyTargets>(`${this.base}/targets`, targets);
  }

  /** The figures on a scale app's screenshot, read by the AI; nothing is saved. */
  read(photo: string): Observable<ScaleReading> {
    return this.http.post<ScaleReading>(`${this.base}/read`, { photo });
  }
}
