import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../../environments/environment';
import { PointsEnvelope } from '../points/points.types';
import { LogicalDate } from '../time/logical-date';

/** One day's steps (owner request), against the daily target. */
export interface StepsDay {
  date: LogicalDate;
  steps: number;
  /** The person's own target (Settings), 8,000 unless changed. */
  target: number;
  /** Today and yesterday can still earn the target's points; older days can't. */
  earnsPoints: boolean;
}

@Injectable({ providedIn: 'root' })
export class StepsApi {
  private readonly http = inject(HttpClient);
  private readonly base = `${environment.apiBaseUrl}/steps`;

  /** Today's steps when no date is given. */
  get(date?: LogicalDate): Observable<StepsDay> {
    return this.http.get<StepsDay>(this.base, date ? { params: { date } } : {});
  }

  /** Sets the day's count (the phone's number for that day, not an addition). */
  set(date: LogicalDate, steps: number): Observable<{ day: StepsDay; points: PointsEnvelope }> {
    return this.http.put<{ day: StepsDay; points: PointsEnvelope }>(`${this.base}/${date}`, {
      steps,
    });
  }
}
