import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  signal,
} from '@angular/core';
import { firstValueFrom } from 'rxjs';
import {
  Apple,
  ArrowDown,
  ArrowUp,
  Award,
  Beef,
  Sparkles,
  ChevronLeft,
  ChevronRight,
  Dumbbell,
  Flame,
  Footprints,
  LucideAngularModule,
  LucideIconData,
  Minus,
  PartyPopper,
  Route,
  Scale,
  Target,
  Trophy,
} from 'lucide-angular';

import { HomeApi } from '../../../core/home/home.api';
import { MilestoneApi } from '../../../core/milestone/milestone.api';
import { Badge } from '../../../core/milestone/badge.types';
import { MilestoneRecap, RecapPeriod } from '../../../core/milestone/milestone.types';
import { SessionStore } from '../../../core/auth/session.store';
import { PointsStore } from '../../../core/points/points.store';
import { BadgeSheetComponent } from '../badge-sheet/badge-sheet.component';
import { BadgeTileComponent } from '../badge-tile/badge-tile.component';
import { CollectionSectionComponent } from '../collection-section/collection-section.component';
import { GhostCardComponent } from '../ghost-card/ghost-card.component';
import { TrophyShelfComponent } from '../trophy-shelf/trophy-shelf.component';
import {
  BadgeFamily,
  TIER_NAMES,
  badgeIcon,
  badgeProgressPercent,
  groupBadges,
} from '../badge-display';
import { PointsCategory } from '../../../core/points/points.types';
import { FunApi } from '../../../core/fun/fun.api';
import { Wrapped } from '../../../core/fun/fun.types';
import { DfButtonComponent } from '../../../shared/ui/df-button/df-button.component';
import { WrappedStoryComponent } from '../../../shared/wrapped-story/wrapped-story.component';
import { FunMonthComponent } from '../fun-month/fun-month.component';
import { monthsAgoStart, yearsAgoStart } from '../../../core/time/calendar-grid';
import { LogicalDate } from '../../../core/time/logical-date';
import { DfCardComponent } from '../../../shared/ui/df-card/df-card.component';
import { DfEmptyStateComponent } from '../../../shared/ui/df-empty-state/df-empty-state.component';
import { DfIconButtonComponent } from '../../../shared/ui/df-icon-button/df-icon-button.component';
import { DfSkeletonComponent } from '../../../shared/ui/df-skeleton/df-skeleton.component';
import { ToastService } from '../../../shared/ui/df-toast/toast.service';
import { fmt2, round2 } from '../../../core/format/decimals';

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

const SHORT_MONTHS = [
  'Jan',
  'Feb',
  'Mar',
  'Apr',
  'May',
  'Jun',
  'Jul',
  'Aug',
  'Sep',
  'Oct',
  'Nov',
  'Dec',
];

interface StatTile {
  key: string;
  icon: LucideIconData;
  value: string;
  label: string;
  /** Change from the previous period in the same units, or null when it doesn't apply. */
  delta: number | null;
}

interface Highlight {
  key: string;
  icon: LucideIconData;
  title: string;
  text: string;
}

const MONTH_NAMES = [
  'January',
  'February',
  'March',
  'April',
  'May',
  'June',
  'July',
  'August',
  'September',
  'October',
  'November',
  'December',
];

/**
 * Item 7 of the second feedback round — "milestones for every month, yearly" — the
 * auto-generated-recap half of the owner's "both" answer (the other half, user-defined
 * milestone goals, is the new YEAR option on the existing Goals feature rather than a
 * parallel screen here). Assembles nothing itself: every number on this page is read
 * straight from `MilestoneApi.recap()`, which in turn only reads what each tracker
 * already logged.
 */
@Component({
  selector: 'df-milestones-page',
  imports: [
    CollectionSectionComponent,
    GhostCardComponent,
    TrophyShelfComponent,
    FunMonthComponent,
    DfButtonComponent,
    WrappedStoryComponent,
    LucideAngularModule,
    DfCardComponent,
    DfEmptyStateComponent,
    DfIconButtonComponent,
    DfSkeletonComponent,
    BadgeSheetComponent,
    BadgeTileComponent,
  ],
  templateUrl: './milestones-page.component.html',
  styleUrl: './milestones-page.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class MilestonesPageComponent {
  private readonly api = inject(MilestoneApi);
  private readonly homeApi = inject(HomeApi);
  private readonly toasts = inject(ToastService);
  private readonly points = inject(PointsStore);
  private readonly session = inject(SessionStore);
  /** Forge 66 switched off in Settings → Features: none of it shows here (owner request). */
  protected readonly forgeOn = computed(() => this.session.featureEnabled('FORGE'));

  protected readonly icons = {
    PartyPopper,
    Award,
    Dumbbell,
    Footprints,
    Target,
    ChevronLeft,
    ChevronRight,
    ArrowUp,
    ArrowDown,
    Minus,
    Sparkles,
  };
  protected readonly badgeIcon = badgeIcon;

  protected readonly period = signal<RecapPeriod>('MONTH');
  protected readonly stepsBack = signal(0);
  protected readonly todayDate = signal<LogicalDate | null>(null);
  protected readonly recap = signal<MilestoneRecap | null>(null);
  /** The period before, for "vs November"; null until loaded or if it failed. */
  protected readonly previous = signal<MilestoneRecap | null>(null);
  /** Set when the previous period is cut to the days elapsed so far in this one. */
  private readonly previousDays = signal<number | null>(null);
  protected readonly loading = signal(true);
  protected readonly categoryLabels = CATEGORY_LABELS;
  /** "November", for the Wrapped button under a month's recap. */
  protected readonly recapMonthName = computed(() => {
    const r = this.recap();
    return r ? MONTH_NAMES[Number(r.startDate.slice(5, 7)) - 1] : '';
  });

  private readonly fun = inject(FunApi);
  protected readonly yearStory = signal<Wrapped | null>(null);
  protected readonly yearBusy = signal(false);

  protected async playYear(start: LogicalDate): Promise<void> {
    this.yearBusy.set(true);
    try {
      this.yearStory.set(await firstValueFrom(this.fun.wrappedYear(Number(start.slice(0, 4)))));
    } catch {
      this.toasts.show("Couldn't load that Wrapped. Try again.", { tone: 'penalty' });
    } finally {
      this.yearBusy.set(false);
    }
  }

  protected readonly badges = signal<Badge[]>([]);
  /** The badges shown: a switched-off feature's are left out. */
  protected readonly shownBadges = computed(() =>
    this.forgeOn() ? this.badges() : this.badges().filter((b) => b.metric !== 'FORGE_QUESTS'),
  );
  /** The badge whose sheet is open, or null. */
  protected readonly openBadge = signal<Badge | null>(null);

  protected readonly tierNames = TIER_NAMES;

  /**
   * One tile per badge, at its next level: anything ready to claim first, then closest.
   * A badge with every level claimed leaves the list and lives on the shelf.
   */
  protected readonly families = computed<BadgeFamily[]>(() =>
    groupBadges(this.shownBadges())
      .filter((f) => !f.complete)
      .sort(
        (a, b) =>
          Number(b.current.claimable) - Number(a.current.claimable) ||
          badgeProgressPercent(b.current) - badgeProgressPercent(a.current),
      ),
  );

  /** The closest few, so the page stays short; the rest are one tap away. */
  protected readonly FIRST_BADGES = 5;
  protected readonly showAllBadges = signal(false);
  protected readonly visibleFamilies = computed(() =>
    this.showAllBadges() ? this.families() : this.families().slice(0, this.FIRST_BADGES),
  );

  /** The shelf: each badge once, in the metal of its highest claimed level. */
  protected readonly shelf = computed<BadgeFamily[]>(() =>
    groupBadges(this.shownBadges())
      .filter((f) => f.topClaimed > 0)
      .sort((a, b) => b.topClaimed - a.topClaimed),
  );

  protected shelfBadge(f: BadgeFamily): Badge {
    return f.levels.find((l) => l.tier === f.topClaimed) ?? f.current;
  }

  protected readonly claimableCount = computed(
    () => this.shownBadges().filter((b) => b.claimable).length,
  );

  protected readonly anchor = computed<LogicalDate | null>(() => {
    const today = this.todayDate();
    if (!today) {
      return null;
    }
    return this.period() === 'YEAR'
      ? yearsAgoStart(today, this.stepsBack())
      : monthsAgoStart(today, this.stepsBack());
  });

  protected readonly canGoNewer = computed(() => this.stepsBack() > 0);

  protected readonly periodLabel = computed(() => {
    const recap = this.recap();
    if (!recap) {
      return '';
    }
    if (this.period() === 'YEAR') {
      return recap.startDate.slice(0, 4);
    }
    const [year, month] = recap.startDate.split('-').map(Number);
    return `${MONTH_NAMES[month - 1]} ${year}`;
  });

  /** "Nov", or "Nov 1–5" while this month is under way; "2025", or "2025 to 5 Dec". */
  protected readonly previousLabel = computed(() => {
    const prev = this.previous();
    if (!prev) return '';
    const cut = this.previousDays() !== null;
    if (this.period() === 'YEAR') {
      if (!cut) return prev.startDate.slice(0, 4);
      const [, em, ed] = prev.endDate.split('-').map(Number);
      return `${prev.startDate.slice(0, 4)} to ${ed} ${SHORT_MONTHS[em - 1]}`;
    }
    const month = SHORT_MONTHS[Number(prev.startDate.slice(5, 7)) - 1];
    if (!cut) return month;
    const endDay = Number(prev.endDate.slice(8, 10));
    return endDay === 1 ? `${month} 1` : `${month} 1–${endDay}`;
  });

  /** "▲ 18% vs Nov", or the plain difference when last period earned nothing. */
  protected readonly pointsChange = computed(() => {
    const r = this.recap();
    const prev = this.previous();
    if (!r || !prev) return null;
    const diff = r.totalPoints - prev.totalPoints;
    const text =
      prev.totalPoints === 0
        ? this.deltaText(diff)
        : diff === 0
          ? `Same as ${this.previousLabel()}`
          : `${Math.abs(Math.round((diff / prev.totalPoints) * 100))}% ${diff > 0 ? 'more' : 'less'} than ${this.previousLabel()}`;
    return { diff, text };
  });

  protected readonly highlights = computed<Highlight[]>(() => {
    const r = this.recap();
    if (!r) return [];
    const h = r.highlights;
    const out: Highlight[] = [];
    if (h.prsSet > 0) {
      out.push({
        key: 'pr',
        icon: Trophy,
        title: h.prsSet === 1 ? '1 personal record' : `${h.prsSet} personal records`,
        text: 'Heavier or more reps than ever before',
      });
    }
    if (h.longestRunMeters > 0) {
      out.push({
        key: 'run',
        icon: Route,
        title: `Longest run ${this.distanceLabel(h.longestRunMeters)}`,
        text: `${this.distanceLabel(r.runDistanceMeters)} in all`,
      });
    }
    if (r.bestDay && r.bestDayPoints > 0) {
      const [, m, d] = r.bestDay.split('-').map(Number);
      out.push({
        key: 'day',
        icon: Sparkles,
        title: `Best day: ${d} ${SHORT_MONTHS[m - 1]}`,
        text: `${r.bestDayPoints.toLocaleString()} points in one day`,
      });
    }
    if (h.longestStreak && h.longestStreak.days >= 2) {
      out.push({
        key: 'streak',
        icon: Flame,
        title: `${h.longestStreak.days} days in a row`,
        text: `${h.longestStreak.habit}, your longest habit streak`,
      });
    }
    return out;
  });

  protected readonly stats = computed<StatTile[]>(() => {
    const r = this.recap();
    if (!r) return [];
    const p = this.previous();
    const h = r.highlights;
    const delta = (now: number, before: number | undefined) =>
      p && before !== undefined ? now - before : null;
    const tiles: StatTile[] = [
      {
        key: 'workout',
        icon: Dumbbell,
        value: String(r.workoutDays),
        label: r.workoutDays === 1 ? 'workout day' : 'workout days',
        delta: delta(r.workoutDays, p?.workoutDays),
      },
      {
        key: 'run',
        icon: Footprints,
        value: String(r.runDays),
        label: `${r.runDays === 1 ? 'run day' : 'run days'} · ${this.distanceLabel(r.runDistanceMeters)}`,
        delta: delta(r.runDays, p?.runDays),
      },
      {
        key: 'habit',
        icon: Target,
        value: String(r.habitsCompleted),
        label: r.habitsCompleted === 1 ? 'habit tick' : 'habit ticks',
        delta: delta(r.habitsCompleted, p?.habitsCompleted),
      },
      {
        key: 'goal',
        icon: Award,
        value: String(r.goalsCompleted),
        label: `${r.goalsCompleted === 1 ? 'goal' : 'goals'} completed`,
        delta: delta(r.goalsCompleted, p?.goalsCompleted),
      },
      {
        key: 'calories',
        icon: Apple,
        value: String(h.caloriesOnTargetDays),
        label: `days on calorie budget · ${h.foodLoggedDays} logged`,
        delta: delta(h.caloriesOnTargetDays, p?.highlights?.caloriesOnTargetDays),
      },
      {
        key: 'protein',
        icon: Beef,
        value: String(h.proteinOnTargetDays),
        label: h.proteinOnTargetDays === 1 ? 'day protein target hit' : 'days protein target hit',
        delta: delta(h.proteinOnTargetDays, p?.highlights?.proteinOnTargetDays),
      },
      ...(this.forgeOn()
        ? [
            {
              key: 'forge',
              icon: Flame,
              value: String(h.forgeQuestsDone),
              label: `Forge 66 ${h.forgeQuestsDone === 1 ? 'quest' : 'quests'} · ${h.forgeActiveDays} ${h.forgeActiveDays === 1 ? 'day' : 'days'}`,
              delta: delta(h.forgeQuestsDone, p?.highlights?.forgeQuestsDone),
            },
          ]
        : []),
    ];
    // Weight: the change across the period, never judged (a gain is not a failure).
    if (h.weightStartKg !== null && h.weightEndKg !== null) {
      const change = round2(h.weightEndKg - h.weightStartKg);
      tiles.push({
        key: 'weight',
        icon: Scale,
        value: `${change > 0 ? '+' : change < 0 ? '−' : ''}${fmt2(Math.abs(change))} kg`,
        label: `weight · now ${h.weightEndKg} kg`,
        delta: null,
      });
    }
    return tiles;
  });

  /** "3 more than Nov 1–4", "2 fewer than Nov 1–4", "Same as Nov 1–4": in words, not signs. */
  protected deltaText(delta: number): string {
    const label = this.previousLabel();
    if (delta === 0) return `Same as ${label}`;
    return `${Math.abs(delta).toLocaleString()} ${delta > 0 ? 'more' : 'fewer'} than ${label}`;
  }

  protected readonly categoryBreakdown = computed(() => {
    const recap = this.recap();
    if (!recap) {
      return [];
    }
    return (Object.entries(recap.byCategory) as [PointsCategory, number][])
      .filter(([category, amount]) => amount !== 0 && (category !== 'FORGE' || this.forgeOn()))
      .sort((a, b) => b[1] - a[1]);
  });

  protected readonly isEmpty = computed(() => {
    const recap = this.recap();
    if (!recap) {
      return false;
    }
    return (
      recap.totalPoints === 0 &&
      recap.workoutDays === 0 &&
      recap.runDays === 0 &&
      recap.habitsCompleted === 0 &&
      recap.goalsCompleted === 0 &&
      (recap.highlights?.foodLoggedDays ?? 0) === 0 &&
      (!this.forgeOn() || (recap.highlights?.forgeQuestsDone ?? 0) === 0) &&
      recap.highlights?.weightEndKg == null
    );
  });

  constructor() {
    effect(() => {
      const anchor = this.anchor();
      const period = this.period();
      if (!anchor) {
        return;
      }
      void this.loadRecap(period, anchor);
      void this.loadPrevious(period, this.stepsBack());
      void this.loadBadges(period, anchor);
    });

    void this.init();
  }

  private async init(): Promise<void> {
    try {
      const summary = await firstValueFrom(this.homeApi.summary());
      this.todayDate.set(summary.date);
    } catch {
      this.toasts.show('Could not load milestones. Check your connection.', { tone: 'penalty' });
    }
  }

  private async loadRecap(period: RecapPeriod, anchor: LogicalDate): Promise<void> {
    this.loading.set(true);
    try {
      this.recap.set(await firstValueFrom(this.api.recap(period, anchor)));
    } catch {
      this.toasts.show('Could not load that recap. Check your connection.', { tone: 'penalty' });
    } finally {
      this.loading.set(false);
    }
  }

  /**
   * The period before, for the comparisons; its failure only hides them. While this
   * period is still under way it is compared with the same number of days at the start
   * of the one before (owner request): Dec 1–5 against Nov 1–5, never all of November.
   */
  private async loadPrevious(period: RecapPeriod, stepsBack: number): Promise<void> {
    const today = this.todayDate();
    if (!today) return;
    const anchor =
      period === 'YEAR'
        ? yearsAgoStart(today, stepsBack + 1)
        : monthsAgoStart(today, stepsBack + 1);
    const days = stepsBack === 0 ? this.daysSoFar(period, today) : undefined;
    this.previous.set(null);
    this.previousDays.set(days ?? null);
    try {
      const prev = await firstValueFrom(this.api.recap(period, anchor, days));
      if (period === this.period() && stepsBack === this.stepsBack()) this.previous.set(prev);
    } catch {
      this.previous.set(null);
    }
  }

  /** Days of the current month or year so far, today included. */
  private daysSoFar(period: RecapPeriod, today: LogicalDate): number {
    const [y, m, d] = today.split('-').map(Number);
    if (period === 'MONTH') return d;
    return Math.round((Date.UTC(y, m - 1, d) - Date.UTC(y, 0, 1)) / 86_400_000) + 1;
  }

  /**
   * Badges load separately from the recap and are allowed to fail on their own.
   *
   * A frontend deploy reaches the CDN minutes before the backend finishes building, so
   * a newly added endpoint is briefly missing in production. Folding this into the
   * recap's own load would mean that window took the whole recap down with it — which
   * is exactly what happened when the referral list was added, and is not a mistake
   * worth making twice.
   */
  private async loadBadges(period: RecapPeriod, anchor: LogicalDate): Promise<void> {
    try {
      this.badges.set(await firstValueFrom(this.api.badges(period, anchor)));
    } catch {
      this.badges.set([]);
    }
  }

  protected onBadgeOpened(badge: Badge): void {
    this.openBadge.set(badge);
  }

  /**
   * A claim moves the score, so the shared store is refreshed rather than left to
   * disagree with the header pill until the next navigation.
   */
  protected async onBadgeClaimed(claimed: Badge): Promise<void> {
    this.badges.update((all) => all.map((b) => (b.code === claimed.code ? claimed : b)));
    this.openBadge.set(null);
    this.toasts.show(`${claimed.name} claimed — +${claimed.points} points.`);
    void this.points.refresh();
    const anchor = this.anchor();
    if (anchor) {
      void this.loadRecap(this.period(), anchor);
    }
  }

  /**
   * A signed amount with the right glyph. Rewards are spent, so their category total is
   * negative, and a template that prefixed "+" to everything printed "+-50" for them.
   * The minus is a real minus sign, not a hyphen, so it is the same width as the plus.
   */
  protected signed(amount: number): string {
    return amount < 0 ? `−${Math.abs(amount).toLocaleString()}` : `+${amount.toLocaleString()}`;
  }

  protected setPeriod(period: RecapPeriod): void {
    if (this.period() === period) {
      return;
    }
    this.period.set(period);
    this.stepsBack.set(0);
  }

  protected older(): void {
    this.stepsBack.update((n) => n + 1);
  }

  protected newer(): void {
    if (!this.canGoNewer()) {
      return;
    }
    this.stepsBack.update((n) => n - 1);
  }

  protected distanceLabel(distanceMeters: number): string {
    return `${fmt2(distanceMeters / 1000)} km`;
  }
}
