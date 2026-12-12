import { goalEndingText } from '../../../core/goal/goal-format';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { firstValueFrom } from 'rxjs';
import { LucideAngularModule, Quote as QuoteIcon, Target } from 'lucide-angular';
import { ToastService } from '../../../shared/ui/df-toast/toast.service';

import { AuthSheetService } from '../../../core/auth/auth-sheet.service';
import { SessionStore } from '../../../core/auth/session.store';
import { SyncStore } from '../../../core/sync/sync.store';
import { Goal } from '../../../core/goal/goal.types';
import { HomeApi } from '../../../core/home/home.api';
import { HomeSummary } from '../../../core/home/home.types';
import { PointsStore } from '../../../core/points/points.store';
import { LedgerEntry, PointsCategory } from '../../../core/points/points.types';
import { LogicalDate, formatLong } from '../../../core/time/logical-date';
import { DfButtonComponent } from '../../../shared/ui/df-button/df-button.component';
import { DfCardComponent } from '../../../shared/ui/df-card/df-card.component';
import { DfEmptyStateComponent } from '../../../shared/ui/df-empty-state/df-empty-state.component';
import { DfSkeletonComponent } from '../../../shared/ui/df-skeleton/df-skeleton.component';
import { DayDetailSheetComponent } from '../../../shared/day-detail-sheet/day-detail-sheet.component';
import { HeatmapComponent } from '../heatmap/heatmap.component';
import { WorkoutsApi } from '../../../core/workouts/workouts.api';
import { WeeklyVolume } from '../../../core/workouts/workouts.types';
import { WeeklyVolumeCardComponent } from '../../workouts/weekly-volume-card/weekly-volume-card.component';
import { HomeRemindersComponent } from '../home-reminders/home-reminders.component';
import { WaterCardComponent } from '../water-card/water-card.component';
import { JournalNudgeComponent } from '../journal-nudge/journal-nudge.component';
import { ScaleNudgeComponent } from '../scale-nudge/scale-nudge.component';
import { StepsCardComponent } from '../steps-card/steps-card.component';
import { WeekReviewComponent } from '../week-review/week-review.component';
import { FutureYouComponent } from '../future-you/future-you.component';
import { CollapseToggleComponent } from '../../../shared/ui/df-collapsible/collapse-toggle.component';
import { DfCollapsibleComponent } from '../../../shared/ui/df-collapsible/df-collapsible.component';
import { FunForecastComponent } from '../fun-forecast/fun-forecast.component';
import { OnThisDayComponent } from '../on-this-day/on-this-day.component';
import { LettersReadyComponent } from '../letters-ready/letters-ready.component';
import { WrappedBannerComponent } from '../wrapped-banner/wrapped-banner.component';
import { AdventureHomeCardComponent } from '../adventure-home-card/adventure-home-card.component';
import { PredictWeekComponent } from '../predict-week/predict-week.component';
import { DfDisclosureComponent } from '../../../shared/ui/df-disclosure/df-disclosure.component';

type Period = 'today' | 'thisWeek' | 'thisMonth';

const CATEGORY_LABELS: Record<PointsCategory, string> = {
  WORKOUT: 'Workout',
  RUN: 'Run',
  HABIT: 'Habit',
  ACTIVITY: 'Activity',
  GOAL: 'Goal',
  JOB: 'Job',
  REWARD: 'Reward',
  BADGE: 'Badge',
  FORGE: 'Forge 66',
  NUTRITION: 'Nutrition',
  JOURNAL: 'Journal',
  ADJUSTMENT: 'Adjustment',
};

interface DayGroup {
  date: LogicalDate;
  entries: LedgerEntry[];
}

/**
 * Home (spec §8.1). Job metrics are still omitted entirely (spec's own "hidden entirely
 * when none exist" rule, which an absent field already accomplishes); active goals are
 * now shown, the one owner feedback specifically named as missing.
 *
 * The score card no longer repeats the total the header pill already shows — today,
 * this week, and this month are each clickable, switching which one's own category
 * breakdown renders below (owner feedback: "It's category score split should be shown
 * in the below" for whichever period is selected, not always the month).
 */
@Component({
  selector: 'df-home-page',
  imports: [
    DfDisclosureComponent,
    LucideAngularModule,
    DfButtonComponent,
    DfCardComponent,
    DfEmptyStateComponent,
    DfSkeletonComponent,
    DayDetailSheetComponent,
    HeatmapComponent,
    WeeklyVolumeCardComponent,
    WaterCardComponent,
    JournalNudgeComponent,
    ScaleNudgeComponent,
    StepsCardComponent,
    WeekReviewComponent,
    FutureYouComponent,
    DfCollapsibleComponent,
    CollapseToggleComponent,
    FunForecastComponent,
    OnThisDayComponent,
    LettersReadyComponent,
    WrappedBannerComponent,
    AdventureHomeCardComponent,
    PredictWeekComponent,
    HomeRemindersComponent,
  ],
  templateUrl: './home-page.component.html',
  styleUrl: './home-page.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class HomePageComponent {
  private readonly api = inject(HomeApi);
  private readonly workouts = inject(WorkoutsApi);
  /** Sets per muscle for the current Monday-to-Sunday week. */
  protected readonly weeklyVolume = signal<WeeklyVolume | null>(null);

  private readonly sync = inject(SyncStore);
  protected readonly session = inject(SessionStore);
  protected readonly authSheet = inject(AuthSheetService);
  protected readonly points = inject(PointsStore);

  protected readonly quoteIcon = QuoteIcon;
  protected readonly targetIcon = Target;
  protected readonly categoryLabels = CATEGORY_LABELS;
  protected readonly formatLong = formatLong;

  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);
  protected readonly summary = signal<HomeSummary | null>(null);
  protected readonly selectedDay = signal<LogicalDate | null>(null);
  // Today first: the home screen is opened to answer "how am I doing right now", and a
  // month total cannot answer that — it barely moves from one visit to the next.
  protected readonly selectedPeriod = signal<Period>('today');

  /** "3 days left · 12 km to go" on a goal ending soon and still short. */
  protected readonly goalEndingText = goalEndingText;
  protected readonly activeGoals = computed<Goal[]>(() => this.summary()?.activeGoals ?? []);

  protected readonly categoryBreakdown = computed(() => {
    const score = this.summary()?.score;
    if (!score) {
      return [];
    }
    const byCategory =
      this.selectedPeriod() === 'today'
        ? score.byCategoryToday
        : this.selectedPeriod() === 'thisWeek'
          ? score.byCategoryWeek
          : score.byCategory;
    return (Object.entries(byCategory) as [PointsCategory, number][])
      .filter(([, value]) => value !== 0)
      .sort((a, b) => b[1] - a[1]);
  });

  protected readonly maxCategoryValue = computed(() =>
    Math.max(1, ...this.categoryBreakdown().map(([, value]) => Math.abs(value))),
  );

  protected readonly dayGroups = computed<DayGroup[]>(() => {
    const entries = this.summary()?.recentLedger ?? [];
    const groups: DayGroup[] = [];
    for (const entry of entries) {
      const last = groups[groups.length - 1];
      if (last && last.date === entry.occurredOn) {
        last.entries.push(entry);
      } else {
        groups.push({ date: entry.occurredOn, entries: [entry] });
      }
    }
    return groups;
  });

  constructor() {
    let wasAuthenticated = false;
    effect(() => {
      const isAuthenticated = this.session.isAuthenticated();
      if (isAuthenticated && !wasAuthenticated) {
        void this.load();
      }
      if (!isAuthenticated && this.session.isResolved()) {
        this.summary.set(null);
        this.loading.set(false);
      }
      wasAuthenticated = isAuthenticated;
    });

    // Re-read whenever this device may be behind: the tab came back after a while,
    // the network returned, a session was restored, or the server just refused a
    // write as stale (SyncStore).
    this.sync.refreshes.pipe(takeUntilDestroyed()).subscribe(() => void this.load());
  }

  private async load(): Promise<void> {
    this.loading.set(true);
    this.error.set(null);
    try {
      this.summary.set(await firstValueFrom(this.api.summary()));
      void this.loadWeeklyVolume();
      // The header pill and this page's own score card must never disagree — both read
      // the shared store now, refreshed here so a stale header pill self-corrects the
      // moment the visitor lands on Home.
      void this.points.refresh();
    } catch {
      this.error.set('Could not load your home page. Check your connection and try again.');
    } finally {
      this.loading.set(false);
    }
  }

  /** A side panel: if it fails to load, the rest of Home still works without it. */
  private async loadWeeklyVolume(): Promise<void> {
    try {
      this.weeklyVolume.set(await firstValueFrom(this.workouts.weeklyVolume()));
    } catch {
      this.weeklyVolume.set(null);
    }
  }

  protected setPeriod(period: Period): void {
    this.selectedPeriod.set(period);
  }

  protected readonly periodLabel = computed(() => {
    switch (this.selectedPeriod()) {
      case 'today':
        return 'Today';
      case 'thisWeek':
        return 'This week';
      default:
        return 'This month';
    }
  });

  protected openDay(date: LogicalDate): void {
    this.selectedDay.set(date);
  }

  protected closeDay(): void {
    this.selectedDay.set(null);
  }

  protected signIn(): void {
    this.authSheet.open('manual');
  }

  protected readonly demoBusy = signal(false);
  private readonly toasts = inject(ToastService);

  /** One tap into the shared demo account: a filled sample week, reset every night. */
  protected async tryDemo(): Promise<void> {
    if (this.demoBusy()) return;
    this.demoBusy.set(true);
    try {
      await this.session.loginDemo();
    } catch {
      this.toasts.show('The demo could not be opened. Check your connection and try again.', {
        tone: 'penalty',
      });
    } finally {
      this.demoBusy.set(false);
    }
  }

  protected barWidth(value: number): string {
    return `${Math.min(100, (Math.abs(value) / this.maxCategoryValue()) * 100)}%`;
  }
}
