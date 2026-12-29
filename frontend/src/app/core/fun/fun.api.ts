import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../../environments/environment';
import { LogicalDate } from '../time/logical-date';
import { Ember, FunTotals, Letter, OnThisDay, Wrapped } from './fun.types';

@Injectable({ providedIn: 'root' })
export class FunApi {
  private readonly http = inject(HttpClient);
  private readonly base = environment.apiBaseUrl;

  totals(month: LogicalDate): Observable<FunTotals> {
    return this.http.get<FunTotals>(`${this.base}/fun/totals`, { params: new HttpParams().set('month', month) });
  }

  /** Null (204) when neither a year nor a month ago has anything to compare. */
  onThisDay(): Observable<OnThisDay | null> {
    return this.http.get<OnThisDay | null>(`${this.base}/fun/on-this-day`);
  }

  ember(): Observable<Ember> {
    return this.http.get<Ember>(`${this.base}/fun/ember`);
  }

  wrapped(month: LogicalDate): Observable<Wrapped> {
    return this.http.get<Wrapped>(`${this.base}/fun/wrapped`, { params: new HttpParams().set('month', month) });
  }

  wrappedYear(year: number): Observable<Wrapped> {
    return this.http.get<Wrapped>(`${this.base}/fun/wrapped/year`, { params: new HttpParams().set('year', year) });
  }

  letters(): Observable<Letter[]> {
    return this.http.get<Letter[]>(`${this.base}/letters`);
  }

  readyLetters(): Observable<Letter[]> {
    return this.http.get<Letter[]>(`${this.base}/letters/ready`);
  }

  writeLetter(body: string, openOn: LogicalDate): Observable<Letter> {
    return this.http.post<Letter>(`${this.base}/letters`, { body, openOn });
  }

  openLetter(id: string): Observable<Letter> {
    return this.http.post<Letter>(`${this.base}/letters/${id}/open`, {});
  }

  deleteLetter(id: string): Observable<void> {
    return this.http.delete<void>(`${this.base}/letters/${id}`);
  }
}
