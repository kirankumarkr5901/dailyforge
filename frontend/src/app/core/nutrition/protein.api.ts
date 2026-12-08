import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { environment } from '../../../environments/environment';
import { LogicalDate } from '../time/logical-date';
import {
  BarcodeProduct,
  Meal,
  MealIdea,
  MealItem,
  MealPhotoDish,
  ProteinSuggestion,
  NutritionAmounts,
  ProteinDay,
  ProteinDayWrite,
  ProteinFood,
} from './protein.types';

@Injectable({ providedIn: 'root' })
export class ProteinApi {
  private readonly http = inject(HttpClient);
  private readonly base = environment.apiBaseUrl;

  /** Omit `date` for today in the user's own time zone. */
  day(date?: LogicalDate): Observable<ProteinDay> {
    const params = date ? new HttpParams().set('date', date) : undefined;
    return this.http.get<ProteinDay>(`${this.base}/protein/day`, { params });
  }

  log(date: LogicalDate, foodName: string, amounts: NutritionAmounts): Observable<ProteinDayWrite> {
    return this.http.post<ProteinDayWrite>(`${this.base}/protein/logs`, {
      date,
      foodName,
      ...amounts,
    });
  }

  /** Several entries in one write, e.g. the dishes from a meal photo. */
  logMany(date: LogicalDate, items: MealItem[]): Observable<ProteinDayWrite> {
    return this.http.post<ProteinDayWrite>(`${this.base}/protein/logs/many`, { date, items });
  }

  /** Whether "Snap a meal" is set up on the server (it needs a Gemini key). */
  mealPhotoStatus(): Observable<{ enabled: boolean }> {
    return this.http.get<{ enabled: boolean }>(`${this.base}/protein/meal-photo`);
  }

  /** Two or three options that fit what's left of the day's protein and calories. */
  /** `exclude`: what was already shown, so asking again brings new ideas. */
  suggestions(
    date: LogicalDate,
    exclude: string[] = [],
  ): Observable<{ suggestions: ProteinSuggestion[] }> {
    return this.http.post<{ suggestions: ProteinSuggestion[] }>(
      `${this.base}/protein/suggestions`,
      { date, exclude },
    );
  }

  /** "Fill my day": one meal that closes today's protein, fiber and calorie gaps. */
  fillDay(date: LogicalDate, exclude: string[] = []): Observable<MealIdea> {
    return this.http.post<MealIdea>(`${this.base}/protein/fill-day`, { date, exclude });
  }

  /** What the user ate, in their own words; the answer is estimates, nothing is logged. */
  readMealText(description: string): Observable<{ dishes: MealPhotoDish[] }> {
    return this.http.post<{ dishes: MealPhotoDish[] }>(`${this.base}/protein/meal-text`, {
      description,
    });
  }

  /** A JPEG as base64; the answer is estimates, nothing is logged. */
  readMealPhoto(photo: string, note?: string): Observable<{ dishes: MealPhotoDish[] }> {
    return this.http.post<{ dishes: MealPhotoDish[] }>(`${this.base}/protein/meal-photo`, {
      photo,
      note,
    });
  }

  deleteLog(id: string): Observable<ProteinDayWrite> {
    return this.http.delete<ProteinDayWrite>(`${this.base}/protein/logs/${id}`);
  }

  /** Any of the three; a target left out stays as it is. */
  setTargets(targets: {
    targetG?: number;
    calorieBudget?: number;
    fatTargetG?: number;
    carbsTargetG?: number;
    fiberTargetG?: number;
    sugarLimitG?: number;
    waterTargetMl?: number;
  }): Observable<ProteinDayWrite> {
    return this.http.put<ProteinDayWrite>(`${this.base}/protein/target`, targets);
  }

  /** Food list changes are structural: they need "Enable edit". */
  /** `source`: PHOTO or BARCODE when saved from a meal photo or a scan; the list otherwise. */
  addFood(
    name: string,
    amounts: NutritionAmounts,
    source?: 'PHOTO' | 'BARCODE',
  ): Observable<ProteinFood> {
    return this.http.post<ProteinFood>(`${this.base}/protein/foods`, { name, ...amounts, source });
  }

  updateFood(
    id: string,
    patch: { name?: string } & Partial<NutritionAmounts>,
  ): Observable<ProteinFood> {
    return this.http.patch<ProteinFood>(`${this.base}/protein/foods/${id}`, patch);
  }

  /** +250, +500, or -250 to undo a tap. Pays points the day the target is reached. */
  addWater(date: LogicalDate, deltaMl: number): Observable<ProteinDayWrite> {
    return this.http.post<ProteinDayWrite>(`${this.base}/protein/water`, { date, deltaMl });
  }

  /** A packaged food by barcode (Open Food Facts, via the server). 404 when unknown. */
  barcode(code: string): Observable<BarcodeProduct> {
    return this.http.get<BarcodeProduct>(
      `${this.base}/protein/barcode/${encodeURIComponent(code)}`,
    );
  }

  meals(): Observable<Meal[]> {
    return this.http.get<Meal[]>(`${this.base}/protein/meals`);
  }

  /** Structural, like a food: needs "Enable edit". */
  createMeal(name: string, items: MealItem[]): Observable<Meal> {
    return this.http.post<Meal>(`${this.base}/protein/meals`, { name, items });
  }

  deleteMeal(id: string): Observable<void> {
    return this.http.delete<void>(`${this.base}/protein/meals/${id}`);
  }

  /** Logs every item of the meal as its own entry. */
  logMeal(id: string, date: LogicalDate): Observable<ProteinDayWrite> {
    return this.http.post<ProteinDayWrite>(`${this.base}/protein/meals/${id}/log`, { date });
  }

  deleteFood(id: string): Observable<void> {
    return this.http.delete<void>(`${this.base}/protein/foods/${id}`);
  }
}
