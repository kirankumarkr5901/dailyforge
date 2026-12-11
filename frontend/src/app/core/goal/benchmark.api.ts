import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../../environments/environment';
import { PointsEnvelope } from '../points/points.types';
import { LogicalDate } from '../time/logical-date';

export interface BenchmarkResult {
  on: LogicalDate;
  value: number;
}

/** One of the plan doc's benchmark tests; mirrors BenchmarkController.BenchmarkResponse. */
export interface Benchmark {
  key: string;
  title: string;
  how: string;
  /** kg (for 5 reps), reps, s, cm, or time (seconds, shown as m:ss). */
  unit: 'kg' | 'reps' | 's' | 'cm' | 'time';
  /** Entered by hand; the others fill in from logged sets and runs. */
  manual: boolean;
  lowerIsBetter: boolean;
  everyDays: number;
  /** Best in the last 4 weeks, or the latest there is. */
  best: BenchmarkResult | null;
  /** Best in the 4 weeks before. */
  previous: BenchmarkResult | null;
  lastDone: LogicalDate | null;
  dueOn: LogicalDate | null;
  target: string;
}

@Injectable({ providedIn: 'root' })
export class BenchmarkApi {
  private readonly http = inject(HttpClient);
  private readonly base = environment.apiBaseUrl;

  list(): Observable<Benchmark[]> {
    return this.http.get<Benchmark[]>(`${this.base}/benchmarks`);
  }

  /** Saves a hand-entered result; the envelope carries any benchmark points it earned. */
  record(key: string, value: number): Observable<PointsEnvelope> {
    return this.http.post<PointsEnvelope>(`${this.base}/benchmarks/${key}/results`, { value });
  }

  /**
   * Brings benchmark points up to date: results from before the rewards existed, or a body
   * weight logged since that moves a target. Sets and runs already do this as they're logged.
   */
  sync(): Observable<PointsEnvelope> {
    return this.http.post<PointsEnvelope>(`${this.base}/benchmarks/sync`, {});
  }
}
