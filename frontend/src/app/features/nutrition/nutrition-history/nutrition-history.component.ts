import { HttpClient, HttpParams } from '@angular/common/http';
import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  computed,
  effect,
  inject,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { firstValueFrom } from 'rxjs';

import { environment } from '../../../../environments/environment';
import { SessionStore } from '../../../core/auth/session.store';
import { DfDisclosureComponent } from '../../../shared/ui/df-disclosure/df-disclosure.component';

type Metric = 'CALORIES' | 'PROTEIN' | 'WATER' | 'STEPS';
type Period = 'DAY' | 'WEEK' | 'MONTH';

interface Point {
  start: string;
  end: string;
  value: number | null;
  target: number | null;
  daysLogged: number;
  days: number;
}

interface History {
  metric: Metric;
  period: Period;
  unit: string;
  /** Calories: the target is a ceiling, so going over is the miss. */
  targetIsLimit: boolean;
  points: Point[];
}

const METRICS: { value: Metric; label: string }[] = [
  { value: 'CALORIES', label: 'Calories' },
  { value: 'PROTEIN', label: 'Protein' },
  { value: 'WATER', label: 'Water' },
  { value: 'STEPS', label: 'Steps' },
];
const PERIODS: { value: Period; label: string }[] = [
  { value: 'DAY', label: 'Day' },
  { value: 'WEEK', label: 'Week' },
  { value: 'MONTH', label: 'Month' },
];
const MONTHS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];

/** Width of one bar's slot: wide enough that its label never collides on a phone. */
const SLOT: Record<Period, number> = { DAY: 30, WEEK: 52, MONTH: 52 };
const PLOT_H = 150;
const TOP = 8;
const LABEL_H = 34;

/**
 * Calories, protein, water and steps over time against their targets (owner request), by
 * day, week or month. Bars scroll sideways with the newest on the right, so every label
 * has room; the y-axis stays put. A week or month is the total of the days logged, and
 * its target is the daily target for each of those days (the server works it out).
 */
@Component({
  selector: 'df-nutrition-history',
  imports: [DfDisclosureComponent],
  templateUrl: './nutrition-history.component.html',
  styleUrl: './nutrition-history.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class NutritionHistoryComponent {
  private readonly http = inject(HttpClient);
  private readonly session = inject(SessionStore);

  protected readonly metrics = METRICS;
  protected readonly periods = PERIODS;
  protected readonly plotH = PLOT_H;
  protected readonly top = TOP;
  protected readonly labelH = LABEL_H;

  protected readonly open = signal(false);
  protected readonly metric = signal<Metric>('CALORIES');
  protected readonly period = signal<Period>('DAY');
  protected readonly history = signal<History | null>(null);
  protected readonly loading = signal(false);
  protected readonly failed = signal(false);
  protected readonly selected = signal<number | null>(null);

  private readonly scroller = viewChild<ElementRef<HTMLElement>>('scroller');

  protected readonly slot = computed(() => SLOT[this.period()]);

  /** The top of the scale: the biggest bar or target, with a little headroom. */
  private readonly max = computed(() => {
    const pts = this.history()?.points ?? [];
    const top = Math.max(1, ...pts.map((p) => Math.max(p.value ?? 0, p.target ?? 0)));
    return top * 1.1;
  });

  protected readonly ticks = computed(() => {
    const max = this.max();
    return [0, 0.5, 1].map((f) => ({
      y: this.y((max * f) / 1.1),
      label: this.short((max * f) / 1.1),
    }));
  });

  protected readonly width = computed(() => (this.history()?.points.length ?? 0) * this.slot());

  protected readonly bars = computed(() => {
    const h = this.history();
    if (!h) return [];
    const slot = this.slot();
    const barW = Math.min(slot - 8, 28);
    return h.points.map((p, i) => {
      const x = i * slot + (slot - barW) / 2;
      const top = p.value === null ? null : this.y(p.value);
      const met =
        p.value === null || p.target === null
          ? null
          : h.targetIsLimit
            ? p.value <= p.target
            : p.value >= p.target;
      return {
        i,
        x,
        w: barW,
        top,
        height: top === null ? 0 : TOP + PLOT_H - top,
        met,
        partial: i === h.points.length - 1 && p.days < this.lengthOf(p),
        label: this.label(p, i, h.points),
        center: i * slot + slot / 2,
      };
    });
  });

  /** The target as a step line: one level per bar, joined, gaps where nothing was logged. */
  protected readonly targetPath = computed(() => {
    const h = this.history();
    if (!h) return '';
    const slot = this.slot();
    let d = '';
    let drawing = false;
    h.points.forEach((p, i) => {
      if (p.target === null) {
        drawing = false;
        return;
      }
      const y = this.y(p.target);
      d += `${drawing ? 'L' : 'M'}${i * slot + 2},${y} L${(i + 1) * slot - 2},${y} `;
      drawing = true;
    });
    return d.trim();
  });

  protected readonly detail = computed(() => {
    const h = this.history();
    const i = this.selected();
    if (!h || i === null || !h.points[i]) return null;
    const p = h.points[i];
    const when = this.when(p, h.period);
    if (p.value === null) return `${when}: nothing logged.`;
    const logged = h.period === 'DAY' ? '' : ` · ${p.daysLogged} of ${p.days} days logged`;
    return `${when}: ${this.format(p.value, h.unit)} · target ${this.format(p.target ?? 0, h.unit)}${logged}`;
  });

  constructor() {
    // Loads once it's opened, and again when the measure or period changes.
    effect(() => {
      const open = this.open();
      const metric = this.metric();
      const period = this.period();
      if (open && this.session.isAuthenticated()) {
        untracked(() => void this.load(metric, period));
      }
    });
  }

  private async load(metric: Metric, period: Period): Promise<void> {
    this.loading.set(true);
    this.failed.set(false);
    try {
      const params = new HttpParams().set('metric', metric).set('period', period);
      const h = await firstValueFrom(
        this.http.get<History>(`${environment.apiBaseUrl}/nutrition/history`, { params }),
      );
      if (metric !== this.metric() || period !== this.period()) return;
      this.history.set(h);
      this.selected.set(h.points.length - 1);
      // Newest on the right, in view.
      setTimeout(() => {
        const el = this.scroller()?.nativeElement;
        if (el) el.scrollLeft = el.scrollWidth;
      });
    } catch {
      this.failed.set(true);
    } finally {
      this.loading.set(false);
    }
  }

  protected setMetric(m: Metric): void {
    this.metric.set(m);
  }

  protected setPeriod(p: Period): void {
    this.period.set(p);
  }

  protected select(i: number): void {
    this.selected.set(i);
  }

  private y(v: number): number {
    return TOP + PLOT_H - (v / this.max()) * PLOT_H;
  }

  private lengthOf(p: Point): number {
    return Math.round((Date.parse(p.end) - Date.parse(p.start)) / 86_400_000) + 1;
  }

  /** Day: the date, with the month on the 1st and the first bar. Week: "24 Nov". Month: "Nov", the year in January. */
  private label(p: Point, i: number, all: Point[]): { top: string; bottom: string } {
    const [y, m, d] = p.start.split('-').map(Number);
    switch (this.period()) {
      case 'DAY':
        return { top: String(d), bottom: d === 1 || i === 0 ? MONTHS[m - 1] : '' };
      case 'WEEK':
        return {
          top: `${d} ${MONTHS[m - 1]}`,
          bottom: i === 0 || all[i - 1].start.slice(0, 4) !== p.start.slice(0, 4) ? String(y) : '',
        };
      default:
        return { top: MONTHS[m - 1], bottom: m === 1 || i === 0 ? String(y) : '' };
    }
  }

  private when(p: Point, period: Period): string {
    const [y, m, d] = p.start.split('-').map(Number);
    if (period === 'DAY') return `${d} ${MONTHS[m - 1]}`;
    if (period === 'WEEK') return `Week of ${d} ${MONTHS[m - 1]}`;
    return `${MONTHS[m - 1]} ${y}`;
  }

  protected format(v: number, unit: string): string {
    if (unit === 'ml')
      return `${(v / 1000).toLocaleString(undefined, { maximumFractionDigits: 1 })} L`;
    if (unit === 'g') return `${Math.round(v).toLocaleString()} g`;
    if (unit === 'steps') return `${Math.round(v).toLocaleString()} steps`;
    return `${Math.round(v).toLocaleString()} kcal`;
  }

  /** Axis labels: "2.4k", "150", "3 L". */
  private short(v: number): string {
    const unit = this.history()?.unit;
    if (unit === 'ml') return `${(v / 1000).toFixed(v >= 10_000 ? 0 : 1)} L`;
    if (v >= 1000) return `${(v / 1000).toFixed(v >= 10_000 ? 0 : 1)}k`;
    return String(Math.round(v));
  }
}
