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
  /** 1 (Ash) to 5 (On fire), or null. */
  mood: number | null;
  /** True once tonight's-page questions were answered and the page sealed. */
  guided: boolean;
  /** The sticker the sealed page earned, e.g. "Showed up anyway". */
  sticker: string | null;
}

export interface JournalQuestion {
  key: string;
  kind: string;
  tag: string;
  title: string;
  why: string;
  options: string[];
  hint: string;
}

export interface JournalTonight {
  date: LogicalDate;
  page: number;
  streak: number;
  winsInJar: number;
  /** What happened that day, e.g. "Push day · Bench Press 85 kg", "5.2 km run". */
  day: string[];
  questions: JournalQuestion[];
  wildcard: JournalQuestion;
  entry: JournalEntry | null;
}

export interface JournalAnswer {
  key: string;
  answer: string;
  note: string;
}

export interface JournalSealed {
  entry: JournalEntry;
  points: PointsEnvelope;
  sticker: string;
  page: number;
  streak: number;
  winsInJar: number;
}

export interface JournalMonthDay {
  date: LogicalDate;
  mood: number | null;
  sticker: string | null;
  preview: string;
}

export interface JournalWin {
  date: LogicalDate;
  win: string;
}

export interface JournalWord {
  text: string;
  count: number;
}

export interface JournalWeek {
  weekStart: LogicalDate;
  pages: number;
  days: { date: LogicalDate; label: string; mood: number | null }[];
  moodLine: string | null;
  lines: string[];
  wins: JournalWin[];
  /** Next week's focus, once picked. */
  focus: string | null;
  focusOptions: string[];
  lastFocus: string | null;
  lastFocusResult: string | null;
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

  tonight(date: LogicalDate): Observable<JournalTonight> {
    return this.http.get<JournalTonight>(`${this.base}/tonight`, { params: { date } });
  }

  /** The flame alone; pays nothing. */
  setMood(date: LogicalDate, mood: number): Observable<JournalEntry> {
    return this.http.put<JournalEntry>(`${this.base}/${date}/mood`, { mood });
  }

  seal(date: LogicalDate, mood: number, answers: JournalAnswer[]): Observable<JournalSealed> {
    return this.http.post<JournalSealed>(`${this.base}/${date}/seal`, { mood, answers });
  }

  /** `month` is YYYY-MM. */
  month(month: string): Observable<JournalMonthDay[]> {
    return this.http.get<JournalMonthDay[]>(`${this.base}/month`, { params: { month } });
  }

  wins(): Observable<JournalWin[]> {
    return this.http.get<JournalWin[]>(`${this.base}/wins`);
  }

  words(): Observable<JournalWord[]> {
    return this.http.get<JournalWord[]>(`${this.base}/words`);
  }

  week(date: LogicalDate): Observable<JournalWeek> {
    return this.http.get<JournalWeek>(`${this.base}/week`, { params: { date } });
  }

  setFocus(weekStart: LogicalDate, focus: string): Observable<void> {
    return this.http.put<void>(`${this.base}/week/focus`, { weekStart, focus });
  }
}
