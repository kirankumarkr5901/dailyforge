import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../../environments/environment';
import { PointsEnvelope } from '../points/points.types';
import { LogicalDate } from '../time/logical-date';

export type ChallengeStatus = 'ACTIVE' | 'REACHED' | 'COMPLETED' | 'ABANDONED';
export type ChallengeKind = 'TICK' | 'EXERCISE';
export type ChallengeUnit = 'SECONDS' | 'REPS';

/** Quick picks at the top of the start form; any timed or rep exercise works. */
export const CHALLENGE_QUICK_PICKS = ['Plank', 'Dead hang', 'Wall sit', 'Hyperextension'] as const;

/** Mirrors ChallengeService.View: already settled for today by the server. */
export interface Challenge {
  id: string;
  /** The daily habit that is this challenge's tick. */
  habitId: string;
  title: string;
  icon: string;
  lengthDays: number;
  bonusPoints: number;
  startedOn: LogicalDate;
  runStart: LogicalDate;
  /** How many times a missed day sent it back to day 1. */
  restarts: number;
  status: ChallengeStatus;
  dayNumber: number;
  doneInARow: number;
  doneToday: boolean;
  kind: ChallengeKind;
  /** Exercise challenges only; null on a tick challenge. */
  exerciseId: string | null;
  unit: ChallengeUnit | null;
  /** The day-1 max test; null until it's done. */
  testValue: number | null;
  /** Today's target; null on the test day or a tick challenge. */
  targetToday: number | null;
  /** Day 7, 14, 21 or 28: training counts, skipping doesn't break the run. */
  restToday: boolean;
  /** The best logged today. */
  todayValue: number | null;
}

export interface CreateChallengePayload {
  title: string;
  lengthDays: number;
  habitPoints: number;
  bonusPoints: number;
}

@Injectable({ providedIn: 'root' })
export class ChallengesApi {
  private readonly http = inject(HttpClient);
  private readonly base = environment.apiBaseUrl;

  list(): Observable<Challenge[]> {
    return this.http.get<Challenge[]>(`${this.base}/challenges`);
  }

  /** Structural: needs "Enable edit". Creates the challenge's daily habit too. */
  create(payload: CreateChallengePayload): Observable<Challenge> {
    return this.http.post<Challenge>(`${this.base}/challenges`, payload);
  }

  /** Structural: needs "Enable edit". A 30-day challenge for one timed or rep exercise. */
  createExercise(exerciseId: string): Observable<Challenge> {
    return this.http.post<Challenge>(`${this.base}/challenges/exercise`, { exerciseId });
  }

  /** Today's hold (seconds) or reps; the first one is the max test. */
  logAttempt(id: string, value: number): Observable<{ challenge: Challenge; met: boolean; points: PointsEnvelope }> {
    return this.http.post<{ challenge: Challenge; met: boolean; points: PointsEnvelope }>(
      `${this.base}/challenges/${id}/attempts`,
      { value },
    );
  }

  claim(id: string): Observable<{ challenge: Challenge; points: PointsEnvelope }> {
    return this.http.post<{ challenge: Challenge; points: PointsEnvelope }>(
      `${this.base}/challenges/${id}/claim`,
      {},
    );
  }

  /** Structural: needs "Enable edit". The habit and its history stay. */
  abandon(id: string): Observable<Challenge> {
    return this.http.delete<Challenge>(`${this.base}/challenges/${id}`);
  }
}
