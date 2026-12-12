import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../../environments/environment';
import {
  CoachToday,
  FitnessAge,
  PredictionStatus,
  RouletteStatus,
  Trophy,
} from './play.types';

/** Fitness age, predict your week, the spare-day roulette, trophies and the coach. */
@Injectable({ providedIn: 'root' })
export class PlayApi {
  private readonly http = inject(HttpClient);
  private readonly base = `${environment.apiBaseUrl}/play`;

  fitnessAge(): Observable<FitnessAge> {
    return this.http.get<FitnessAge>(`${this.base}/fitness-age`);
  }

  prediction(): Observable<PredictionStatus> {
    return this.http.get<PredictionStatus>(`${this.base}/prediction`);
  }

  predict(workouts: number, km: number): Observable<PredictionStatus> {
    return this.http.post<PredictionStatus>(`${this.base}/prediction`, { workouts, km });
  }

  roulette(): Observable<RouletteStatus> {
    return this.http.get<RouletteStatus>(`${this.base}/roulette`);
  }

  spin(): Observable<RouletteStatus> {
    return this.http.post<RouletteStatus>(`${this.base}/roulette/spin`, {});
  }

  addOption(label: string): Observable<RouletteStatus> {
    return this.http.post<RouletteStatus>(`${this.base}/roulette/options`, { label });
  }

  deleteOption(id: string): Observable<RouletteStatus> {
    return this.http.delete<RouletteStatus>(`${this.base}/roulette/options/${id}`);
  }

  trophies(): Observable<Trophy[]> {
    return this.http.get<Trophy[]>(`${this.base}/trophies`);
  }

  coach(): Observable<CoachToday> {
    return this.http.get<CoachToday>(`${this.base}/coach`);
  }
}
