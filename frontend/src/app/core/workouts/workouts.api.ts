import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../../environments/environment';
import { ifMatch } from '../sync/if-match';
import { LogicalDate } from '../time/logical-date';
import { PointsEnvelope } from '../points/points.types';
import {
  SkipReason,
  CreateExercisePayload,
  DeleteSetResponse,
  Exercise,
  ExerciseHistoryEntry,
  LogSetPayload,
  PlanExercise,
  SetWriteResponse,
  UpdateExercisePayload,
  UpdateSetPayload,
  WorkoutPlan,
  WorkoutSession,
  WeeklyVolume,
} from './workouts.types';

@Injectable({ providedIn: 'root' })
export class WorkoutsApi {
  private readonly http = inject(HttpClient);
  private readonly base = environment.apiBaseUrl;

  searchExercises(query?: string): Observable<Exercise[]> {
    let params = new HttpParams();
    if (query) {
      params = params.set('q', query);
    }
    return this.http.get<Exercise[]>(`${this.base}/exercises`, { params });
  }

  createExercise(payload: CreateExercisePayload): Observable<Exercise> {
    return this.http.post<Exercise>(`${this.base}/exercises`, payload);
  }

  /**
   * Edits an exercise you own. `version` is the copy being edited — the server refuses
   * the write if another device has changed it since (see StaleWrite on the backend).
   */
  updateExercise(
    id: string,
    payload: UpdateExercisePayload,
    version?: number,
  ): Observable<Exercise> {
    return this.http.patch<Exercise>(`${this.base}/exercises/${id}`, payload, ifMatch(version));
  }

  deleteExercise(id: string): Observable<void> {
    return this.http.delete<void>(`${this.base}/exercises/${id}`);
  }

  exerciseHistory(id: string): Observable<ExerciseHistoryEntry[]> {
    return this.http.get<ExerciseHistoryEntry[]>(`${this.base}/exercises/${id}/history`);
  }

  /** Marks the week containing `date` as a deload, or takes it back. Works with editing off. */
  setDeload(
    date: LogicalDate,
    deload: boolean,
  ): Observable<{ weekStart: LogicalDate; deload: boolean }> {
    return this.http.put<{ weekStart: LogicalDate; deload: boolean }>(
      `${this.base}/workouts/deload`,
      { date, deload },
    );
  }

  /** Sets per muscle for the week containing `date`; omit it for this week. */
  /** A muscle's own weekly target range; the AI's monthly check never overwrites it. */
  setMuscleTarget(muscle: string, min: number, max: number): Observable<WeeklyVolume> {
    return this.http.put<WeeklyVolume>(`${this.base}/workouts/muscle-targets/${muscle}`, {
      min,
      max,
    });
  }

  weeklyVolume(date?: LogicalDate): Observable<WeeklyVolume> {
    const params = date ? new HttpParams().set('date', date) : undefined;
    return this.http.get<WeeklyVolume>(`${this.base}/workouts/weekly-volume`, { params });
  }

  /**
   * The plan day to preselect: the day trained on `date` if any, else the one after
   * the last day trained. Without a date the server uses today and says which day that is.
   */
  suggestedDay(
    planId: string,
    date?: LogicalDate,
  ): Observable<{ dayIndex: number; date: LogicalDate }> {
    const params = date ? new HttpParams().set('date', date) : undefined;
    return this.http.get<{ dayIndex: number; date: LogicalDate }>(
      `${this.base}/workout-plans/${planId}/suggested-day`,
      { params },
    );
  }

  plans(): Observable<WorkoutPlan[]> {
    return this.http.get<WorkoutPlan[]>(`${this.base}/workout-plans`);
  }

  archivedPlans(): Observable<WorkoutPlan[]> {
    return this.http.get<WorkoutPlan[]>(`${this.base}/workout-plans/archived`);
  }

  unarchivePlan(id: string): Observable<WorkoutPlan> {
    return this.http.post<WorkoutPlan>(`${this.base}/workout-plans/${id}/unarchive`, {});
  }

  createPlan(name: string, dayCount: number): Observable<WorkoutPlan> {
    return this.http.post<WorkoutPlan>(`${this.base}/workout-plans`, { name, dayCount });
  }

  updatePlan(id: string, patch: { name?: string; isActive?: boolean }): Observable<WorkoutPlan> {
    return this.http.patch<WorkoutPlan>(`${this.base}/workout-plans/${id}`, patch);
  }

  /** Makes it the plan Workouts opens on. No editing mode needed. */
  activatePlan(id: string): Observable<WorkoutPlan> {
    return this.http.post<WorkoutPlan>(`${this.base}/workout-plans/${id}/activate`, {});
  }

  archivePlan(id: string): Observable<void> {
    return this.http.delete<void>(`${this.base}/workout-plans/${id}`);
  }

  relabelDay(planId: string, dayIndex: number, label: string): Observable<WorkoutPlan> {
    return this.http.patch<WorkoutPlan>(`${this.base}/workout-plans/${planId}/days/${dayIndex}`, {
      label,
    });
  }

  addPlanExercise(
    planId: string,
    exerciseId: string,
    dayIndex: number,
    targetSets?: number | null,
    targetReps?: number | null,
  ): Observable<PlanExercise> {
    return this.http.post<PlanExercise>(`${this.base}/workout-plans/${planId}/exercises`, {
      exerciseId,
      dayIndex,
      targetSets,
      targetReps,
    });
  }

  removePlanExercise(planId: string, planExerciseId: string): Observable<void> {
    return this.http.delete<void>(
      `${this.base}/workout-plans/${planId}/exercises/${planExerciseId}`,
    );
  }

  moveExercise(
    planId: string,
    planExerciseId: string,
    toDayIndex: number,
  ): Observable<PlanExercise> {
    return this.http.post<PlanExercise>(
      `${this.base}/workout-plans/${planId}/exercises/${planExerciseId}/move`,
      {
        toDayIndex,
      },
    );
  }

  updatePlanExercise(
    planId: string,
    planExerciseId: string,
    patch: {
      targetSets?: number | null;
      targetReps?: number | null;
      targetRepsMax?: number | null;
      notes?: string | null;
      restSeconds?: number | null;
    },
  ): Observable<PlanExercise> {
    return this.http.patch<PlanExercise>(
      `${this.base}/workout-plans/${planId}/exercises/${planExerciseId}`,
      patch,
    );
  }

  /** The order exercises are worked through on one day of a plan. */
  reorderDay(
    planId: string,
    dayIndex: number,
    orderedPlanExerciseIds: string[],
  ): Observable<PlanExercise[]> {
    return this.http.patch<PlanExercise[]>(
      `${this.base}/workout-plans/${planId}/days/${dayIndex}/exercises/order`,
      { orderedPlanExerciseIds },
    );
  }

  session(
    date: LogicalDate,
    planId?: string | null,
    dayIndex?: number | null,
  ): Observable<WorkoutSession> {
    let params = new HttpParams().set('date', date);
    if (planId) {
      params = params.set('planId', planId);
    }
    if (dayIndex != null) {
      params = params.set('dayIndex', dayIndex);
    }
    return this.http.get<WorkoutSession>(`${this.base}/workouts/session`, { params });
  }

  /** "I am finished with this exercise for this session." Carries no points. */
  /** Can finish the whole session; the envelope then carries that celebration. */
  completeExercise(sessionId: string, exerciseId: string): Observable<{ points: PointsEnvelope }> {
    return this.http.post<{ points: PointsEnvelope }>(
      `${this.base}/workouts/sessions/${sessionId}/exercises/${exerciseId}/complete`,
      {},
    );
  }

  /**
   * Skips an exercise for this session only: it counts toward finishing the session.
   * Undone with {@link reopenExercise}. At most half the day's exercises.
   */
  skipExercise(sessionId: string, exerciseId: string, reason: SkipReason | null): Observable<{ points: PointsEnvelope }> {
    return this.http.post<{ points: PointsEnvelope }>(
      `${this.base}/workouts/sessions/${sessionId}/exercises/${exerciseId}/skip`,
      { reason },
    );
  }

  /** Swaps a planned exercise for another, for this session only. */
  swapExercise(sessionId: string, exerciseId: string, substituteExerciseId: string): Observable<void> {
    return this.http.post<void>(`${this.base}/workouts/sessions/${sessionId}/exercises/${exerciseId}/swap`, {
      substituteExerciseId,
    });
  }

  /** A plan swap's exercise by name: theirs, the shared one, or a new one made like the original. */
  resolveExercise(name: string, likeExerciseId: string): Observable<Exercise> {
    return this.http.post<Exercise>(`${this.base}/exercises/resolve`, { name, likeExerciseId });
  }

  /** A plan exercise's two stand-ins, closest first. */
  setPlanSwaps(planId: string, planExerciseId: string, swaps: string[]): Observable<PlanExercise> {
    return this.http.put<PlanExercise>(`${this.base}/workout-plans/${planId}/exercises/${planExerciseId}/swaps`, { swaps });
  }

  /** Replaces the exercise in the plan, in place; the old one becomes the closest swap. */
  replacePlanExercise(planId: string, planExerciseId: string, exerciseId: string): Observable<PlanExercise> {
    return this.http.post<PlanExercise>(`${this.base}/workout-plans/${planId}/exercises/${planExerciseId}/replace`, {
      exerciseId,
    });
  }

  /** Takes a swap back (by the planned or the swapped-in exercise). */
  unswapExercise(sessionId: string, exerciseId: string): Observable<void> {
    return this.http.delete<void>(`${this.base}/workouts/sessions/${sessionId}/exercises/${exerciseId}/swap`);
  }

  /** Pairs two exercises as a superset for this session only. */
  pairForToday(sessionId: string, firstExerciseId: string, secondExerciseId: string): Observable<void> {
    return this.http.post<void>(`${this.base}/workouts/sessions/${sessionId}/supersets`, { firstExerciseId, secondExerciseId });
  }

  unpairForToday(sessionId: string, exerciseId: string): Observable<void> {
    return this.http.delete<void>(`${this.base}/workouts/sessions/${sessionId}/supersets/${exerciseId}`);
  }

  /** Pairs two exercises of a plan day, kept in the plan; null unpairs. */
  setPlanSuperset(planId: string, planExerciseId: string, partnerPlanExerciseId: string | null): Observable<void> {
    return this.http.post<void>(`${this.base}/workout-plans/${planId}/exercises/${planExerciseId}/superset`, {
      partnerPlanExerciseId,
    });
  }

  /** Takes the mark back. */
  reopenExercise(sessionId: string, exerciseId: string): Observable<void> {
    return this.http.delete<void>(
      `${this.base}/workouts/sessions/${sessionId}/exercises/${exerciseId}/complete`,
    );
  }

  logSet(payload: LogSetPayload): Observable<SetWriteResponse> {
    return this.http.post<SetWriteResponse>(`${this.base}/workouts/sets`, payload);
  }

  updateSet(id: string, payload: UpdateSetPayload, version?: number): Observable<SetWriteResponse> {
    return this.http.patch<SetWriteResponse>(
      `${this.base}/workouts/sets/${id}`,
      payload,
      ifMatch(version),
    );
  }

  deleteSet(id: string): Observable<DeleteSetResponse> {
    return this.http.delete<DeleteSetResponse>(`${this.base}/workouts/sets/${id}`);
  }
}
