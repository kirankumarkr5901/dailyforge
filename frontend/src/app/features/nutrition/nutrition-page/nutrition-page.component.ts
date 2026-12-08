import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { Observable, firstValueFrom } from 'rxjs';
import { Beef, LucideAngularModule, Trash2 } from 'lucide-angular';
import { AiStatusService } from '../../../core/ai/ai-status.service';

import { AuthSheetService } from '../../../core/auth/auth-sheet.service';
import { SessionStore } from '../../../core/auth/session.store';
import { ProteinApi } from '../../../core/nutrition/protein.api';
import {
  Meal,
  NutritionAmounts,
  ProteinDay,
  ProteinDayWrite,
  ProteinEntry,
} from '../../../core/nutrition/protein.types';
import { DfSheetComponent } from '../../../shared/ui/df-sheet/df-sheet.component';
import { BarcodeScannerComponent } from '../barcode-scanner/barcode-scanner.component';
import { FoodListComponent, FoodTap } from '../food-list/food-list.component';
import { portionName, scaleAmounts } from '../scale-amounts';
import { DfDateStepperComponent } from '../../../shared/ui/df-date-stepper/df-date-stepper.component';
import { DfStepperInputComponent } from '../../../shared/ui/df-stepper-input/df-stepper-input.component';
import { LogicalDate, formatLong, plusDays } from '../../../core/time/logical-date';
import { CalorieSuggestionComponent } from '../calorie-suggestion/calorie-suggestion.component';
import { DietBreakComponent } from '../diet-break/diet-break.component';
import { NutritionHistoryComponent } from '../nutrition-history/nutrition-history.component';
import { MealPhotoComponent } from '../meal-photo/meal-photo.component';
import { PointsStore } from '../../../core/points/points.store';
import { SyncStore } from '../../../core/sync/sync.store';
import { DfButtonComponent } from '../../../shared/ui/df-button/df-button.component';
import { DfCardComponent } from '../../../shared/ui/df-card/df-card.component';
import { DfEmptyStateComponent } from '../../../shared/ui/df-empty-state/df-empty-state.component';
import { DfIconButtonComponent } from '../../../shared/ui/df-icon-button/df-icon-button.component';
import { DfInputComponent } from '../../../shared/ui/df-input/df-input.component';
import { DfSkeletonComponent } from '../../../shared/ui/df-skeleton/df-skeleton.component';
import { ToastService } from '../../../shared/ui/df-toast/toast.service';
import { DfDisclosureComponent } from '../../../shared/ui/df-disclosure/df-disclosure.component';
import { round2 } from '../../../core/format/decimals';
import { litres } from '../../../core/nutrition/litres';

/** How far back a day can be opened and changed: the server's edit window for food logs. */
const DAYS_BACK = 7;

/**
 * The nutrition meter: tap what you eat, and see protein climb toward its target,
 * calories against the day's budget, and fat against its target. Reaching the protein
 * target pays points once a day; a day that ends within the calorie budget pays once it
 * is over. The targets and the food list live in Settings.
 */
@Component({
  selector: 'df-nutrition-page',
  imports: [
    DfDisclosureComponent,
    DfDateStepperComponent,
    DfStepperInputComponent,
    FormsModule,
    RouterLink,
    LucideAngularModule,
    DfButtonComponent,
    DfCardComponent,
    DfEmptyStateComponent,
    DfIconButtonComponent,
    DfInputComponent,
    DfSkeletonComponent,
    DfSheetComponent,
    BarcodeScannerComponent,
    MealPhotoComponent,
    FoodListComponent,
    CalorieSuggestionComponent,
    DietBreakComponent,
    NutritionHistoryComponent,
  ],
  templateUrl: './nutrition-page.component.html',
  styleUrl: './nutrition-page.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class NutritionPageComponent {
  private readonly api = inject(ProteinApi);
  protected readonly ai = inject(AiStatusService);
  private readonly toasts = inject(ToastService);
  private readonly points = inject(PointsStore);
  private readonly sync = inject(SyncStore);
  protected readonly session = inject(SessionStore);
  private readonly authSheet = inject(AuthSheetService);

  protected readonly foodIcon = Beef;
  protected readonly deleteIcon = Trash2;

  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);
  protected readonly day = signal<ProteinDay | null>(null);
  /** One write at a time, so a quick double tap cannot log the same food twice. */
  protected readonly busy = signal(false);

  protected readonly meals = signal<Meal[]>([]);
  protected readonly scannerOpen = signal(false);
  /** Photo and describe in Log a meal need the server's Gemini key; pasting works without it. */
  protected readonly mealPhotoEnabled = signal(false);
  protected readonly mealPhotoOpen = signal(false);

  /** The scale's suggested budget was taken (owner request). */
  /** A diet break is running: the budget suggestion stays out of the way. */
  protected readonly dietBreakActive = signal(false);

  /** A break started or ended: today's budget changed, so read the day again. */
  protected onDietBreakChanged(): void {
    void this.load();
  }

  protected onBudgetApplied(result: ProteinDayWrite): void {
    this.day.set(result.day);
    this.points.applyEnvelope(result.points);
  }

  /** A scanned product was added: same bookkeeping as any other write. */
  protected onScanned(result: ProteinDayWrite): void {
    this.day.set(result.day);
    this.points.applyEnvelope(result.points);
    if (result.points.delta > 0) {
      this.toasts.show(`Protein target hit! +${result.points.delta} pts`, {
        tone: 'earned',
        heatStep: 1,
      });
    } else {
      this.toasts.show('Added.');
    }
  }

  protected reload(): void {
    void this.load();
  }

  /** "Save as a meal": which of today's entries go in, and its name. */
  protected readonly mealSheetOpen = signal(false);
  protected readonly mealName = signal('');
  protected readonly mealPicks = signal<ReadonlySet<string>>(new Set());

  /** The user's today, from the server; the page opens on it. */
  protected readonly today = signal<LogicalDate | null>(null);
  /** The day being looked at (owner request: a forgotten meal can go in later); null is today. */
  private readonly picked = signal<LogicalDate | null>(null);
  protected readonly isToday = computed(() => {
    const d = this.day();
    return !d || d.date === this.today();
  });
  /** The oldest day that can still be changed. */
  protected readonly oldest = computed(() => {
    const t = this.today();
    return t ? plusDays(t, -DAYS_BACK) : null;
  });
  /** "today", "yesterday" or "Mon 7 Dec", for headings and messages. */
  protected nameOf(date: LogicalDate | undefined): string {
    const t = this.today();
    if (!date || !t || date === t) return 'today';
    if (date === plusDays(t, -1)) return 'yesterday';
    return formatLong(date);
  }

  /** The same, to follow a verb: "today", "yesterday" or "on Mon 7 Dec". */
  protected whenOf(date: LogicalDate | undefined): string {
    const name = this.nameOf(date);
    return name === 'today' || name === 'yesterday' ? name : `on ${name}`;
  }

  protected pickDay(date: LogicalDate): void {
    this.picked.set(date === this.today() ? null : date);
    void this.load();
  }

  /** Calories against the budget: what is left, or how far over. */
  protected readonly calories = computed(() => {
    const d = this.day();
    if (!d) return null;
    const left = d.calorieBudget - d.totalKcal;
    return {
      percent: d.calorieBudget > 0 ? Math.min(100, (d.totalKcal / d.calorieBudget) * 100) : 0,
      over: left < 0,
      // A past day is over: under or over its budget, not "left".
      label: this.isToday()
        ? left >= 0
          ? `${left.toLocaleString()} kcal left`
          : `${(-left).toLocaleString()} kcal over`
        : left >= 0
          ? `Within budget, ${left.toLocaleString()} kcal under`
          : `${(-left).toLocaleString()} kcal over budget`,
    };
  });

  /**
   * Fat, carbs, fiber and sugar, drawn the same way. Fat, carbs and fiber are targets;
   * sugar is a limit, so going over it turns the bar to the warning tone and says so.
   */
  protected readonly macroRows = computed(() => {
    const d = this.day();
    if (!d) return [];
    const row = (name: string, total: number, target: number, limit = false) => ({
      name,
      total,
      target,
      limit,
      over: limit && total > target,
      percent: target > 0 ? Math.min(100, (total / target) * 100) : 0,
    });
    return [
      row('Fat', d.totalFatG, d.fatTargetG),
      row('Carbs', d.totalCarbsG, d.carbsTargetG),
      row('Fiber', d.totalFiberG, d.fiberTargetG),
      row('Sugar', d.totalSugarG, d.sugarLimitG, true),
    ];
  });

  protected foodLabel(f: {
    grams: number;
    kcal: number;
    fatG: number;
    carbsG: number;
    fiberG: number;
    sugarG: number;
  }): string {
    const parts: string[] = [];
    if (f.grams) parts.push(`${f.grams} g protein`);
    if (f.kcal) parts.push(`${f.kcal} kcal`);
    if (f.carbsG) parts.push(`${f.carbsG} g carbs`);
    if (f.fatG) parts.push(`${f.fatG} g fat`);
    if (f.fiberG) parts.push(`${f.fiberG} g fiber`);
    if (f.sugarG) parts.push(`${f.sugarG} g sugar`);
    return parts.join(' · ');
  }

  protected readonly percent = computed(() => {
    const d = this.day();
    return d && d.targetG > 0 ? Math.min(100, (d.totalG / d.targetG) * 100) : 0;
  });

  protected readonly reached = computed(() => {
    const d = this.day();
    return !!d && d.totalG >= d.targetG;
  });

  protected readonly message = computed(() => {
    const d = this.day();
    if (!d) return '';
    // One decimal, without floating-point crumbs (120 - 100.7 = 19.3, not 19.299999).
    const left = round2(d.targetG - d.totalG);
    if (!this.isToday()) {
      // A past day is over: say how it ended, not what to eat next.
      if (d.totalG === 0) return `Nothing logged ${this.whenOf(d.date)}.`;
      return left <= 0 ? 'Protein target hit.' : `${left} g short of the target.`;
    }
    if (d.totalG === 0) return 'Nothing yet today. Eggs or curd at breakfast is an easy start.';
    if (left <= 0) return 'Target hit for today.';
    if (d.totalG < d.targetG / 2) return 'Good start. Make sure lunch has a solid protein source.';
    if (left > 20) return `${left} g to go. A whey scoop or paneer will close the gap.`;
    return `Almost there, just ${left} g left.`;
  });

  constructor() {
    let wasAuthenticated = false;
    effect(() => {
      const isAuthenticated = this.session.isAuthenticated();
      if (isAuthenticated && !wasAuthenticated) {
        void this.load();
      }
      if (!isAuthenticated && this.session.isResolved()) {
        this.day.set(null);
        this.loading.set(false);
      }
      wasAuthenticated = isAuthenticated;
    });
    this.sync.refreshes.pipe(takeUntilDestroyed()).subscribe(() => void this.load());
  }

  private async load(): Promise<void> {
    this.loading.set(true);
    this.error.set(null);
    try {
      const date = this.picked();
      const day = await firstValueFrom(this.api.day(date ?? undefined));
      // A quick tap through the days: only the day still wanted is shown.
      if (date !== this.picked()) return;
      if (date === null) this.today.set(day.date);
      this.day.set(day);
      void this.loadMeals();
      void this.loadMealPhotoStatus();
    } catch {
      this.error.set('Could not load this day. Check your connection and try again.');
    } finally {
      this.loading.set(false);
    }
  }

  private async loadMealPhotoStatus(): Promise<void> {
    try {
      this.mealPhotoEnabled.set(await this.ai.load());
    } catch {
      // Without it the button just stays hidden.
    }
  }

  /** Dishes from a meal photo were added. */
  protected onMealPhoto(result: ProteinDayWrite): void {
    this.onScanned(result);
  }

  private async loadMeals(): Promise<void> {
    try {
      this.meals.set(await firstValueFrom(this.api.meals()));
    } catch {
      // Meals are a shortcut; the foods below still work without them.
    }
  }

  protected addWater(deltaMl: number): Promise<boolean> {
    return this.write(() => this.api.addWater(this.day()!.date, deltaMl));
  }

  protected litres(ml: number): string {
    return litres(ml);
  }

  protected logMeal(meal: Meal): Promise<boolean> {
    return this.write(() => this.api.logMeal(meal.id, this.day()!.date));
  }

  protected openMealSheet(): void {
    const entries = this.day()?.entries ?? [];
    this.mealName.set('');
    this.mealPicks.set(new Set(entries.map((e) => e.id)));
    this.mealSheetOpen.set(true);
  }

  protected toggleMealPick(id: string): void {
    this.mealPicks.update((set) => {
      const next = new Set(set);
      if (next.has(id)) next.delete(id);
      else next.add(id);
      return next;
    });
  }

  protected async saveMeal(): Promise<void> {
    const name = this.mealName().trim();
    const items = (this.day()?.entries ?? [])
      .filter((e) => this.mealPicks().has(e.id))
      .map((e) => ({
        foodName: e.foodName,
        grams: e.grams,
        kcal: e.kcal,
        fatG: e.fatG,
        carbsG: e.carbsG,
        fiberG: e.fiberG,
        sugarG: e.sugarG,
      }));
    if (!name || items.length === 0) {
      this.toasts.show(
        !name ? 'Give the meal a name, e.g. "My breakfast".' : 'Pick at least one item.',
      );
      return;
    }
    try {
      await firstValueFrom(this.api.createMeal(name, items));
      this.mealSheetOpen.set(false);
      await this.loadMeals();
      this.toasts.show(`Saved "${name}". Tap it under Meals to log it again.`);
    } catch {
      this.toasts.show('Could not save that meal. Try again.', { tone: 'penalty' });
    }
  }

  /** A food from the list, at the portion chosen above it (½, 1, 1½ or 2 servings). */
  protected eat({ food, portion }: FoodTap): Promise<boolean> {
    return this.write(() =>
      this.api.log(this.day()!.date, portionName(food.name, portion), scaleAmounts(food, portion)),
    );
  }

  // ------------------------------------------------------------------ edit an entry

  /** The entry being corrected (owner request): its name and every amount. */
  protected readonly editing = signal<ProteinEntry | null>(null);
  protected readonly editName = signal('');
  protected readonly editAmounts = signal<NutritionAmounts>({
    grams: 0,
    kcal: 0,
    fatG: 0,
    carbsG: 0,
    fiberG: 0,
    sugarG: 0,
  });

  protected openEdit(entry: ProteinEntry): void {
    this.editing.set(entry);
    this.editName.set(entry.foodName);
    this.editAmounts.set(scaleAmounts(entry, 1));
  }

  protected setEditAmount(key: keyof NutritionAmounts, value: number): void {
    this.editAmounts.update((a) => ({ ...a, [key]: value ?? 0 }));
  }

  /** ½×, 1½× or 2×: every amount at once, from what's in the fields now. */
  protected scaleEdit(factor: number): void {
    this.editAmounts.update((a) => scaleAmounts(a, factor));
  }

  protected async saveEdit(): Promise<void> {
    const entry = this.editing();
    const name = this.editName().trim();
    const a = this.editAmounts();
    if (!entry) return;
    if (!name) {
      this.toasts.show('Give it a name.');
      return;
    }
    if (a.grams + a.kcal + a.fatG === 0) {
      this.toasts.show('Enter at least one of protein, calories or fat.');
      return;
    }
    if (await this.write(() => this.api.updateLog(entry.id, name, a))) {
      this.editing.set(null);
    }
  }

  protected async removeEditing(): Promise<void> {
    const entry = this.editing();
    if (entry && (await this.remove(entry))) this.editing.set(null);
  }

  // ------------------------------------------------------------------ same as yesterday

  /** The day before the one shown, its entries, and which of them to add (all, to start). */
  protected readonly copyOpen = signal(false);
  protected readonly copyFrom = signal<ProteinDay | null>(null);
  protected readonly copyPicks = signal<ReadonlySet<string>>(new Set());
  protected readonly copyLabel = computed(() =>
    this.isToday() ? 'Same as yesterday' : 'Same as the day before',
  );

  protected async openCopy(): Promise<void> {
    const d = this.day();
    if (!d || this.busy()) return;
    try {
      const before = await firstValueFrom(this.api.day(plusDays(d.date, -1)));
      if (before.entries.length === 0) {
        this.toasts.show(`Nothing was logged on ${formatLong(before.date)}.`);
        return;
      }
      this.copyFrom.set(before);
      this.copyPicks.set(new Set(before.entries.map((e) => e.id)));
      this.copyOpen.set(true);
    } catch {
      this.toasts.show('Could not load that day. Try again.', { tone: 'penalty' });
    }
  }

  protected toggleCopyPick(id: string): void {
    this.copyPicks.update((set) => {
      const next = new Set(set);
      if (next.has(id)) next.delete(id);
      else next.add(id);
      return next;
    });
  }

  protected async addCopy(): Promise<void> {
    const items = (this.copyFrom()?.entries ?? [])
      .filter((e) => this.copyPicks().has(e.id))
      .map((e) => ({
        foodName: e.foodName,
        grams: e.grams,
        kcal: e.kcal,
        fatG: e.fatG,
        carbsG: e.carbsG,
        fiberG: e.fiberG,
        sugarG: e.sugarG,
      }));
    if (items.length === 0) return;
    if (await this.write(() => this.api.logMany(this.day()!.date, items))) {
      this.copyOpen.set(false);
      this.toasts.show(items.length === 1 ? 'Added 1 item.' : `Added ${items.length} items.`);
    }
  }

  protected remove(entry: ProteinEntry): Promise<boolean> {
    return this.write(() => this.api.deleteLog(entry.id));
  }

  private async write(call: () => Observable<ProteinDayWrite>): Promise<boolean> {
    if (this.busy() || !this.day()) {
      return false;
    }
    this.busy.set(true);
    try {
      const result = await firstValueFrom(call());
      this.day.set(result.day);
      this.points.applyEnvelope(result.points);
      const delta = result.points.delta;
      if (delta > 0) {
        this.toasts.show(`Target hit! +${delta} pts`, { tone: 'earned', heatStep: 1 });
      } else if (delta < 0) {
        this.toasts.show(`Back under a target. ${delta} pts`, { tone: 'penalty' });
      }
      return true;
    } catch {
      this.toasts.show('That did not save. Check your connection and try again.', {
        tone: 'penalty',
      });
      return false;
    } finally {
      this.busy.set(false);
    }
  }

  protected signIn(): void {
    this.authSheet.open('manual');
  }
}
