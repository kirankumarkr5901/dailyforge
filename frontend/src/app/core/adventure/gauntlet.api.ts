import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

import { environment } from '../../../environments/environment';
import { PointsEnvelope } from '../points/points.types';
import { LogicalDate } from '../time/logical-date';

export type GauntletKind = 'REPS' | 'ROUNDS' | 'SKILL' | 'LIFE' | 'OWN' | 'HABIT';
export type GauntletScore = 'ROUNDS' | 'REPS' | 'SECONDS' | 'NONE';

export interface GauntletChallenge {
  key: string;
  kind: GauntletKind;
  title: string;
  how: string;
  /** 0: no clock. */
  minutes: number;
  score: GauntletScore;
  /** What one tap of the big button adds. */
  tap: number;
  nextDay: boolean;
}

export interface GauntletCard {
  onDate: LogicalDate;
  closesOn: LogicalDate;
  /** False until the day it's for (an alarm set tonight for tomorrow). */
  doable: boolean;
  opened: boolean;
  status: 'DEALT' | 'DONE' | 'DODGED' | 'TRIAL' | 'KEPT' | 'DROPPED';
  canSwap: boolean;
  /** Null while the card is sealed. */
  challenge: GauntletChallenge | null;
  best: number | null;
  score: number | null;
  beatBest: boolean;
}

export interface GauntletTrial {
  name: string;
  from: LogicalDate;
  day: number;
  days: number;
  ticks: number;
  needed: number;
  over: boolean;
}

export interface GauntletStatus {
  card: GauntletCard | null;
  trial: GauntletTrial | null;
  faced: number;
  dodged: number;
  bests: { title: string; score: number; unit: GauntletScore; times: number }[];
  own: { id: string; text: string }[];
  points: number;
  bestPoints: number;
}

export interface GauntletResult {
  status: GauntletStatus;
  points: PointsEnvelope;
}

/** The Gauntlet: a hard challenge on surprise days. */
@Injectable({ providedIn: 'root' })
export class GauntletApi {
  private readonly http = inject(HttpClient);
  private readonly base = `${environment.apiBaseUrl}/adventure/gauntlet`;

  status(): Observable<GauntletStatus> {
    return this.http.get<GauntletStatus>(this.base);
  }

  act(what: 'open' | 'swap' | 'dodge' | 'habit/accept'): Observable<GauntletStatus> {
    return this.http.post<GauntletStatus>(`${this.base}/${what}`, {});
  }

  finish(score: number | null): Observable<GauntletResult> {
    return this.http.post<GauntletResult>(`${this.base}/finish`, { score });
  }

  decide(keep: boolean): Observable<GauntletResult> {
    return this.http.post<GauntletResult>(`${this.base}/habit/decision`, { keep });
  }

  addOwn(text: string): Observable<{ id: string; text: string }> {
    return this.http.post<{ id: string; text: string }>(`${this.base}/own`, { text });
  }

  deleteOwn(id: string): Observable<void> {
    return this.http.delete<void>(`${this.base}/own/${id}`);
  }
}
