import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../../environments/environment';
import { LogicalDate } from '../time/logical-date';

/** One AI-suggested change to the active plan; applying it changes the plan for good. */
export interface PlanFix {
  type: 'SWAP' | 'SET_SETS' | 'REMOVE';
  planId: string;
  planExerciseId: string;
  dayIndex: number;
  dayLabel: string;
  currentName: string;
  currentSets: number | null;
  /** For a swap: null when the exercise isn't in the library yet (created on apply). */
  newExerciseId: string | null;
  newName: string | null;
  newMuscle: string | null;
  newEquipment: string | null;
  /** The new number of sets; null keeps the current number. */
  sets: number | null;
  /** The main muscle the change is about. */
  muscle: string;
  reason: string;
}

export interface PlanFixes {
  summary: string;
  planName: string;
  fixes: PlanFix[];
}

@Injectable({ providedIn: 'root' })
export class PlanFixApi {
  private readonly http = inject(HttpClient);
  private readonly base = `${environment.apiBaseUrl}/workouts/plan-fixes`;

  suggest(date: LogicalDate | null): Observable<PlanFixes> {
    return this.http.post<PlanFixes>(this.base, { date });
  }

  apply(fix: PlanFix): Observable<void> {
    return this.http.post<void>(`${this.base}/apply`, fix);
  }
}
