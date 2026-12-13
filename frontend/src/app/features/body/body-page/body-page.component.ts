import { ChangeDetectionStrategy, Component, effect, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { firstValueFrom } from 'rxjs';
import {
  ArrowDown,
  ArrowUp,
  LucideAngularModule,
  Minus,
  Plus,
  Scale,
  Trash2,
} from 'lucide-angular';
import { BodyMapComponent } from '../body-map/body-map.component';
import { ScaleCardComponent } from '../scale-card/scale-card.component';
import { ForecastCardComponent } from '../forecast-card/forecast-card.component';
import { BodyDirectionComponent } from '../body-direction/body-direction.component';

import { AuthApi } from '../../../core/auth/auth.api';
import { AuthSheetService } from '../../../core/auth/auth-sheet.service';
import { SessionStore } from '../../../core/auth/session.store';
import { SyncStore } from '../../../core/sync/sync.store';
import { BodyApi } from '../../../core/body/body.api';
import {
  BmiBand,
  BodyMetric,
  BodySummary,
  MEASUREMENT_GROUPS,
  MEASUREMENTS,
} from '../../../core/body/body.types';
import { LogicalDate, formatLong } from '../../../core/time/logical-date';
import { ExportApi } from '../../../core/export/export.api';
import { DfButtonComponent } from '../../../shared/ui/df-button/df-button.component';
import { DfCardComponent } from '../../../shared/ui/df-card/df-card.component';
import { DfEmptyStateComponent } from '../../../shared/ui/df-empty-state/df-empty-state.component';
import { DfIconButtonComponent } from '../../../shared/ui/df-icon-button/df-icon-button.component';
import { DfSkeletonComponent } from '../../../shared/ui/df-skeleton/df-skeleton.component';
import { ToastService } from '../../../shared/ui/df-toast/toast.service';
import { BodyLogSheetComponent } from '../body-log-sheet/body-log-sheet.component';
import { BodyWeightChartComponent } from '../body-weight-chart/body-weight-chart.component';
import { ProgressPhotosComponent } from '../progress-photos/progress-photos.component';
import { DfDisclosureComponent } from '../../../shared/ui/df-disclosure/df-disclosure.component';
import { fmt2, round2 } from '../../../core/format/decimals';

const BAND_LABELS: Record<BmiBand, string> = {
  UNDERWEIGHT: 'Underweight',
  NORMAL: 'Normal',
  OVERWEIGHT: 'Overweight',
  OBESE: 'Obese',
};

/**
 * Body metrics (spec §8.8). No points anywhere here. Deltas show direction with a
 * plain arrow, never colour — the spec is explicit that a weight gain is not a failure
 * (a bulking user is not failing), so nothing here moralises.
 */
@Component({
  selector: 'df-body-page',
  imports: [
    DfDisclosureComponent,
    BodyMapComponent,
    ScaleCardComponent,
    ForecastCardComponent,
    BodyDirectionComponent,
    LucideAngularModule,
    DfButtonComponent,
    DfCardComponent,
    DfEmptyStateComponent,
    DfIconButtonComponent,
    DfSkeletonComponent,
    BodyLogSheetComponent,
    BodyWeightChartComponent,
    ProgressPhotosComponent,
  ],
  templateUrl: './body-page.component.html',
  styleUrl: './body-page.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class BodyPageComponent {
  /** Two decimals, no trailing zeros (owner request). */
  protected readonly fmt2 = fmt2;
  private readonly api = inject(BodyApi);
  private readonly authApi = inject(AuthApi);
  private readonly toasts = inject(ToastService);
  private readonly exportApi = inject(ExportApi);
  protected readonly exporting = signal(false);

  private readonly sync = inject(SyncStore);
  protected readonly session = inject(SessionStore);
  protected readonly authSheet = inject(AuthSheetService);

  protected readonly plusIcon = Plus;
  protected readonly scaleIcon = Scale;
  protected readonly upIcon = ArrowUp;
  protected readonly downIcon = ArrowDown;
  protected readonly flatIcon = Minus;
  protected readonly deleteIcon = Trash2;
  protected readonly bandLabels = BAND_LABELS;
  protected readonly bandOrder: readonly BmiBand[] = [
    'UNDERWEIGHT',
    'NORMAL',
    'OVERWEIGHT',
    'OBESE',
  ];
  protected readonly formatLong = formatLong;

  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);
  protected readonly summary = signal<BodySummary | null>(null);
  protected readonly todayDate = signal<LogicalDate | null>(null);
  protected readonly logSheetOpen = signal(false);

  constructor() {
    let wasAuthenticated = false;
    effect(() => {
      const isAuthenticated = this.session.isAuthenticated();
      if (isAuthenticated && !wasAuthenticated) {
        void this.loadAll();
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
    this.sync.refreshes.pipe(takeUntilDestroyed()).subscribe(() => void this.loadAll());
  }

  private async loadAll(): Promise<void> {
    this.loading.set(true);
    this.error.set(null);
    try {
      const [today, summary] = await Promise.all([
        firstValueFrom(this.authApi.today()),
        firstValueFrom(this.api.summary()),
      ]);
      this.todayDate.set(today.date);
      this.summary.set(summary);
    } catch {
      this.error.set('Could not load your body metrics. Check your connection and try again.');
    } finally {
      this.loading.set(false);
    }
  }

  private async refresh(): Promise<void> {
    this.summary.set(await firstValueFrom(this.api.summary()));
  }

  protected openLogSheet(): void {
    this.logSheetOpen.set(true);
  }

  protected closeLogSheet(): void {
    this.logSheetOpen.set(false);
  }

  /** Bumped when a reading or weigh-in is saved, so "Where you're heading" looks again. */
  protected readonly forecastVersion = signal(0);

  protected refreshForecast(): void {
    this.forecastVersion.update((v) => v + 1);
  }

  /** Bumped when a weight is logged: the same day's scale reading shows the new weight. */
  protected readonly scaleVersion = signal(0);

  /** A scale reading with a weight is also the day's weight: the summary above changes. */
  protected async onScaleSaved(): Promise<void> {
    this.refreshForecast();
    await this.refresh();
  }

  protected async onLogged(): Promise<void> {
    this.scaleVersion.update((v) => v + 1);
    this.refreshForecast();
    this.closeLogSheet();
    await this.refresh();
    this.toasts.show('Weight logged.');
  }

  protected async deleteEntry(entry: BodyMetric): Promise<void> {
    try {
      await firstValueFrom(this.api.delete(entry.id));
      await this.refresh();
      this.refreshForecast();
      this.toasts.show('Entry removed.');
    } catch {
      this.toasts.show('Could not remove that entry. Try again.', { tone: 'penalty' });
    }
  }

  protected signIn(): void {
    this.authSheet.open('manual');
  }

  protected deltaIcon(value: number | null) {
    if (value === null || value === 0) return this.flatIcon;
    return value > 0 ? this.upIcon : this.downIcon;
  }

  /**
   * Each measurement's latest value, and how it moved since the time before it was
   * taken. Only measurements taken at least once appear.
   */
  protected measurementRows(entries: readonly BodyMetric[]) {
    const rows = MEASUREMENTS.map((m) => {
      const taken = entries.filter((e) => e[m.key] !== null && e[m.key] !== undefined);
      if (taken.length === 0) return null;
      const latest = taken[taken.length - 1];
      const previous = taken.length > 1 ? taken[taken.length - 2] : null;
      const value = Number(latest[m.key]);
      const change = previous ? round2(value - Number(previous[m.key])) : null;
      return {
        key: m.key,
        label: m.label,
        group: m.group,
        value,
        change,
        since: previous?.date ?? null,
      };
    }).filter((r) => r !== null);
    // Grouped Body, Arms, Legs, each group only when something in it was measured.
    return MEASUREMENT_GROUPS.map((group) => ({
      group,
      rows: rows.filter((r) => r.group === group),
    })).filter((g) => g.rows.length > 0);
  }

  protected deltaLabel(value: number | null): string {
    if (value === null) return 'no earlier log';
    const sign = value > 0 ? '+' : '';
    return `${sign}${fmt2(value)} kg`;
  }

  /** The analysis export: body, nutrition and training, for a spreadsheet or an AI chat. */
  protected async exportForAnalysis(): Promise<void> {
    this.exporting.set(true);
    try {
      await this.exportApi.downloadAnalysis(this.todayDate() ?? new Date().toISOString().slice(0, 10));
    } catch {
      this.toasts.show('The export did not download. Check your connection and try again.', {
        tone: 'penalty',
      });
    } finally {
      this.exporting.set(false);
    }
  }
}
