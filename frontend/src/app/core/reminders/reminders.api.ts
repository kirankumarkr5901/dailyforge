import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../../environments/environment';
import { PointsEnvelope } from '../points/points.types';
import { LogicalDate } from '../time/logical-date';

/**
 * How a reminder repeats. DAYS: chosen weekdays (bit 0 = Monday) every 1-4 weeks;
 * MONTH_DATE: a day of the month; MONTH_NTH: the 1st-4th or last (5) weekday (1 = Monday,
 * 0 = the weekend) of the month; YEARLY: a date every year; ONCE: one date.
 */
export type ReminderKind = 'DAYS' | 'MONTH_DATE' | 'MONTH_NTH' | 'YEARLY' | 'ONCE';

export interface ReminderRule {
  kind: ReminderKind;
  daysMask: number | null;
  everyWeeks: number | null;
  monthDay: number | null;
  nth: number | null;
  weekday: number | null;
  yearMonth: number | null;
  onDate: LogicalDate | null;
  startDate: LogicalDate;
}

export interface ReminderPayload extends ReminderRule {
  title: string;
  notes: string | null;
  /** 'HH:mm'. */
  remindAt: string;
  /** Paid when it's done on time: 0 to 20, 3 unless set. */
  points: number;
}

/** Mirrors the backend's ReminderResponse. */
export interface Reminder extends ReminderPayload {
  id: string;
  /** "Every other Sunday", "2nd weekend of every month"... */
  repeats: string;
  /** The latest due date not yet done or skipped; null when nothing is due. */
  dueOn: LogicalDate | null;
  /** The oldest one still waiting, when more than one was missed. */
  dueSince: LogicalDate | null;
  /** Past its on-time window: done now, it pays no points. */
  overdue: boolean;
  /** Done (not skipped) today. */
  doneToday: boolean;
  /** The next due date after today; null for a past one-off. */
  nextOn: LogicalDate | null;
}

/** The reminders on `date`: the user's today, as the server sees it. */
export interface ReminderBoard {
  date: LogicalDate;
  reminders: Reminder[];
}

export interface ReminderWrite {
  board: ReminderBoard;
  points: PointsEnvelope;
}

@Injectable({ providedIn: 'root' })
export class RemindersApi {
  private readonly http = inject(HttpClient);
  private readonly base = `${environment.apiBaseUrl}/reminders`;

  list(): Observable<ReminderBoard> {
    return this.http.get<ReminderBoard>(this.base);
  }

  create(payload: ReminderPayload): Observable<ReminderBoard> {
    return this.http.post<ReminderBoard>(this.base, payload);
  }

  update(id: string, payload: ReminderPayload): Observable<ReminderBoard> {
    return this.http.put<ReminderBoard>(`${this.base}/${id}`, payload);
  }

  delete(id: string): Observable<ReminderBoard> {
    return this.http.delete<ReminderBoard>(`${this.base}/${id}`);
  }

  /** Done: handles the latest due date (and older missed ones); pays when on time. */
  done(id: string): Observable<ReminderWrite> {
    return this.http.post<ReminderWrite>(`${this.base}/${id}/done`, {});
  }

  skip(id: string): Observable<ReminderWrite> {
    return this.http.post<ReminderWrite>(`${this.base}/${id}/skip`, {});
  }

  /** Takes back today's done, and its points. */
  undo(id: string): Observable<ReminderWrite> {
    return this.http.delete<ReminderWrite>(`${this.base}/${id}/done`);
  }
}

/** "Sun 13 Dec": short, for status lines. */
export function shortDate(date: LogicalDate): string {
  const [y, m, d] = date.split('-').map(Number);
  return new Date(Date.UTC(y, m - 1, d)).toLocaleDateString('en-GB', {
    weekday: 'short',
    day: 'numeric',
    month: 'short',
    timeZone: 'UTC',
  });
}

/** One line on where a reminder stands: due, overdue, or when it's next. */
export function reminderStatus(r: Reminder, today: LogicalDate): string {
  if (r.dueOn) {
    if (r.overdue) return `Overdue since ${shortDate(r.dueSince ?? r.dueOn)}`;
    if (r.dueOn !== today) return `Due since ${shortDate(r.dueOn)}`;
    return r.dueSince ? `Due today · waiting since ${shortDate(r.dueSince)}` : 'Due today';
  }
  if (r.doneToday) return r.nextOn ? `Done · next ${shortDate(r.nextOn)}` : 'Done';
  return r.nextOn ? `Next: ${shortDate(r.nextOn)}` : 'No more dates';
}
