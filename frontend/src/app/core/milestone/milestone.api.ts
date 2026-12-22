import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../../environments/environment';
import { LogicalDate } from '../time/logical-date';
import { Badge, BadgeClaimResponse } from './badge.types';
import { MilestoneRecap, RecapPeriod } from './milestone.types';

@Injectable({ providedIn: 'root' })
export class MilestoneApi {
  private readonly http = inject(HttpClient);
  private readonly base = environment.apiBaseUrl;

  /** Omit `date` to anchor on "today" as the server resolves it, same contract as every other board. */
  /** {@code days}: only the period's first this-many days, to compare like with like. */
  recap(period: RecapPeriod, date?: LogicalDate, days?: number): Observable<MilestoneRecap> {
    let params = new HttpParams().set('period', period);
    if (date) {
      params = params.set('date', date);
    }
    if (days) {
      params = params.set('days', days);
    }
    return this.http.get<MilestoneRecap>(`${this.base}/milestones/recap`, { params });
  }

  /** Every badge for a period, with this user's progress against each. */
  badges(period: RecapPeriod, date?: LogicalDate): Observable<Badge[]> {
    let params = new HttpParams().set('period', period);
    if (date) {
      params = params.set('date', date);
    }
    return this.http.get<Badge[]>(`${this.base}/badges`, { params });
  }

  /**
   * Take the points for an earned badge. A POST because it is an event, not an edit:
   * it writes a ledger entry, and asking twice is refused rather than paying again.
   */
  claimBadge(code: string, date?: LogicalDate): Observable<BadgeClaimResponse> {
    let params = new HttpParams();
    if (date) {
      params = params.set('date', date);
    }
    return this.http.post<BadgeClaimResponse>(`${this.base}/badges/${code}/claim`, {}, { params });
  }

  /** The card collection (points idea 21): four sets, each earning a title when full. */
  collection(): Observable<CardSet[]> {
    return this.http.get<CardSet[]>(`${this.base}/milestones/collection`);
  }

  /** The ghost of last month: this month so far against last month to the same day. */
  ghost(): Observable<Ghost> {
    return this.http.get<Ghost>(`${this.base}/milestones/ghost`);
  }
}

export interface CollectionCard {
  key: string;
  label: string;
  unlocked: boolean;
  unlockedOn: LogicalDate | null;
}

export interface CardSet {
  key: string;
  name: string;
  title: string;
  complete: boolean;
  cards: CollectionCard[];
}

export interface GhostLine {
  key: string;
  label: string;
  unit: string;
  now: number;
  then: number;
}

export interface Ghost {
  monthStart: LogicalDate;
  lastMonthStart: LogicalDate;
  day: number;
  lines: GhostLine[];
  ahead: number;
}
