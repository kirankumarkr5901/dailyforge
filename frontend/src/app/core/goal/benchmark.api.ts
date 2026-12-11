import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../../environments/environment';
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

  record(key: string, value: number): Observable<void> {
    return this.http.post<void>(`${this.base}/benchmarks/${key}/results`, { value });
  }
}
