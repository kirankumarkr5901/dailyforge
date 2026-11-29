import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../../environments/environment';
import { PointsEnvelope } from '../points/points.types';
import { LogicalDate } from '../time/logical-date';

/** One day's entry. Private: the server never sends the journal to the AI. */
export interface JournalEntry {
  date: LogicalDate;
  note: string;
  win: string;
  grateful: string;
  /** True when this entry earned its points (written on its day or the day after). */
  earned: boolean;
  updatedAt: string | null;
}

export interface JournalSave {
  /** Null when the save emptied the day, which deletes the entry. */
  entry: JournalEntry | null;
  points: PointsEnvelope;
}

@Injectable({ providedIn: 'root' })
export class JournalApi {
  private readonly http = inject(HttpClient);
  private readonly base = `${environment.apiBaseUrl}/journal`;

  /** Newest first, before `before` (exclusive), optionally matching `q`. */
  list(
    options: { before?: LogicalDate; q?: string; limit?: number } = {},
  ): Observable<{ entries: JournalEntry[] }> {
    let params = new HttpParams().set('limit', options.limit ?? 20);
    if (options.before) params = params.set('before', options.before);
    if (options.q) params = params.set('q', options.q);
    return this.http.get<{ entries: JournalEntry[] }>(this.base, { params });
  }

  /** 404 when the day has no entry. */
  get(date: LogicalDate): Observable<JournalEntry> {
    return this.http.get<JournalEntry>(`${this.base}/${date}`);
  }

  save(
    date: LogicalDate,
    entry: { note: string; win: string; grateful: string },
  ): Observable<JournalSave> {
    return this.http.put<JournalSave>(`${this.base}/${date}`, entry);
  }

  delete(date: LogicalDate): Observable<PointsEnvelope> {
    return this.http.delete<PointsEnvelope>(`${this.base}/${date}`);
  }
}
