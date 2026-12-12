import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../../environments/environment';
import { LogicalDate } from '../time/logical-date';
import {
  EnvelopeResponse,
  FreezeKind,
  FreezeStatus,
  GymStatus,
  PointCost,
  StakeMetric,
  StakeStatus,
} from './spend.types';

/** Streak freezes, stakes, gym days and the editable point costs. */
@Injectable({ providedIn: 'root' })
export class SpendApi {
  private readonly http = inject(HttpClient);
  private readonly base = environment.apiBaseUrl;

  freezeStatus(): Observable<FreezeStatus> {
    return this.http.get<FreezeStatus>(`${this.base}/streak-freezes`);
  }

  freeze(kind: FreezeKind, targetId: string | null, date: LogicalDate): Observable<EnvelopeResponse> {
    return this.http.post<EnvelopeResponse>(`${this.base}/streak-freezes`, { kind, targetId, date });
  }

  stakeStatus(): Observable<StakeStatus> {
    return this.http.get<StakeStatus>(`${this.base}/stakes`);
  }

  placeStake(metric: StakeMetric, target: number, amount: number): Observable<EnvelopeResponse> {
    return this.http.post<EnvelopeResponse>(`${this.base}/stakes`, { metric, target, amount });
  }

  gymStatus(): Observable<GymStatus> {
    return this.http.get<GymStatus>(`${this.base}/gym-days`);
  }

  setGymDays(days: number): Observable<GymStatus> {
    return this.http.put<GymStatus>(`${this.base}/gym-days`, { days });
  }

  skipGymDay(date: LogicalDate): Observable<EnvelopeResponse> {
    return this.http.post<EnvelopeResponse>(`${this.base}/gym-days/skips`, { date });
  }

  unskipGymDay(date: LogicalDate): Observable<EnvelopeResponse> {
    return this.http.delete<EnvelopeResponse>(`${this.base}/gym-days/skips/${date}`);
  }

  pointCosts(): Observable<PointCost[]> {
    return this.http.get<PointCost[]>(`${this.base}/point-costs`);
  }

  setPointCost(ruleCode: string, field: string, value: number): Observable<PointCost[]> {
    return this.http.put<PointCost[]>(`${this.base}/point-costs/${ruleCode}`, { field, value });
  }
}
