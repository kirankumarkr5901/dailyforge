import { ChangeDetectionStrategy, Component, computed, input, signal } from '@angular/core';

import { Equipment, ExerciseHistoryEntry } from '../../../../core/workouts/workouts.types';
import { ExerciseMeasure, amount, setText } from '../../../../core/workouts/measure';
import { LogicalDate } from '../../../../core/time/logical-date';

interface Point {
  date: LogicalDate;
  value: number;
  reps: number;
  /** The set behind the point (its weight), for the estimated max's readout. */
  weight: number;
  x: number;
  y: number;
}

const W = 320;
const H = 150;
const PAD = { top: 16, right: 12, bottom: 22, left: 36 };

function shortDate(date: LogicalDate): string {
  const [y, m, d] = date.split('-').map(Number);
  return new Date(Date.UTC(y, m - 1, d)).toLocaleDateString(undefined, {
    day: 'numeric',
    month: 'short',
    timeZone: 'UTC',
  });
}

/**
 * Best set per session over time: one point per day, the heaviest set that day (ties go
 * to more reps). Bodyweight work with no added weight plots best reps instead, since its
 * weight would be a flat zero. A single series, so no legend; the history list under it
 * is the table view. Tap a point to read it.
 *
 * Weighted rep work can instead plot the estimated one-rep max (Epley: weight × (1 + reps
 * ÷ 30)) of each session's best set, which shows strength rising even when the reps
 * change: 80 kg × 5 and 75 kg × 8 are both about 93 kg.
 */
@Component({
  selector: 'df-progress-chart',
  templateUrl: './progress-chart.component.html',
  styleUrl: './progress-chart.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ProgressChartComponent {
  readonly entries = input.required<readonly ExerciseHistoryEntry[]>();
  readonly equipment = input<Equipment>('BARBELL');
  readonly measure = input<ExerciseMeasure | null | undefined>('REPS');

  protected readonly W = W;
  protected readonly H = H;
  protected readonly PAD = PAD;

  protected readonly selected = signal<number | null>(null);
  /** What the line shows: the estimated one-rep max (default, where it applies) or the heaviest set. */
  protected readonly mode = signal<'e1rm' | 'heaviest'>('e1rm');

  /** Only weighted rep work has a one-rep max: not holds, carries or plain bodyweight. */
  protected readonly e1rmAvailable = computed(
    () => !this.byReps() && (this.measure() ?? 'REPS') === 'REPS' && this.equipment() !== 'BODYWEIGHT',
  );
  protected readonly showE1rm = computed(() => this.e1rmAvailable() && this.mode() === 'e1rm');

  protected setMode(mode: 'e1rm' | 'heaviest'): void {
    this.mode.set(mode);
    this.selected.set(null);
  }

  /**
   * Reps, seconds or metres when no set carries weight (plain bodyweight, an unweighted
   * hold); otherwise the weight.
   */
  protected readonly byReps = computed(() =>
    this.entries().every((e) =>
      this.equipment() === 'BODYWEIGHT'
        ? (e.set.addedWeight ?? 0) === 0
        : e.set.totalWeightKg === 0,
    ),
  );

  /** The plotted value in words: "12 reps", "45 s", "40 m", "60 kg". */
  private valueText(v: number): string {
    if (!this.byReps()) return `${v} kg`;
    const m = this.measure();
    return m && m !== 'REPS' ? amount(v, m) : `${v} reps`;
  }

  private readonly best = computed(() => {
    const e1rm = this.showE1rm();
    const perDay = new Map<LogicalDate, { value: number; reps: number; weight: number }>();
    for (const e of this.entries()) {
      const value = e1rm
        ? estimatedMax(e.set.totalWeightKg, e.set.reps)
        : this.byReps()
          ? e.set.reps
          : e.set.totalWeightKg;
      const current = perDay.get(e.date);
      if (
        !current ||
        value > current.value ||
        (value === current.value && e.set.reps > current.reps)
      ) {
        perDay.set(e.date, { value, reps: e.set.reps, weight: e.set.totalWeightKg });
      }
    }
    return [...perDay.entries()]
      .sort(([a], [b]) => (a < b ? -1 : 1))
      .map(([date, v]) => ({ date, ...v }));
  });

  protected readonly scale = computed(() => {
    const values = this.best().map((p) => p.value);
    let min = Math.min(...values);
    let max = Math.max(...values);
    if (min === max) {
      min = Math.max(0, min - 5);
      max = max + 5;
    }
    const pad = (max - min) * 0.1;
    return { min: Math.max(0, min - pad), max: max + pad };
  });

  protected readonly points = computed<Point[]>(() => {
    const best = this.best();
    const { min, max } = this.scale();
    const innerW = W - PAD.left - PAD.right;
    const innerH = H - PAD.top - PAD.bottom;
    return best.map((p, i) => ({
      ...p,
      x: PAD.left + (best.length === 1 ? innerW / 2 : (i / (best.length - 1)) * innerW),
      y: PAD.top + (1 - (p.value - min) / (max - min)) * innerH,
    }));
  });

  protected readonly path = computed(() =>
    this.points()
      .map((p, i) => `${i === 0 ? 'M' : 'L'}${p.x.toFixed(1)},${p.y.toFixed(1)}`)
      .join(' '),
  );

  /** Three horizontal guides: bottom, middle, top of the scale. */
  protected readonly gridlines = computed(() => {
    const { min, max } = this.scale();
    const innerH = H - PAD.top - PAD.bottom;
    return [0, 0.5, 1].map((f) => ({
      y: PAD.top + (1 - f) * innerH,
      label: String(Math.round(min + f * (max - min))),
    }));
  });

  protected readonly summary = computed(() => {
    const pts = this.points();
    if (pts.length < 2) return '';
    const first = pts[0];
    const last = pts[pts.length - 1];
    if (this.showE1rm()) {
      return `Estimated one-rep max per session, from ${first.value} kg on ${shortDate(first.date)} to ${last.value} kg on ${shortDate(last.date)}.`;
    }
    return `Best set per session, from ${this.valueText(first.value)} on ${shortDate(first.date)} to ${this.valueText(last.value)} on ${shortDate(last.date)}.`;
  });

  protected readonly firstLabel = computed(() =>
    this.points().length ? shortDate(this.points()[0].date) : '',
  );
  protected readonly lastLabel = computed(() => {
    const pts = this.points();
    return pts.length ? shortDate(pts[pts.length - 1].date) : '';
  });

  protected label(p: Point): string {
    if (this.showE1rm()) {
      return `≈ ${p.value} kg max · from ${p.weight} kg × ${p.reps} · ${shortDate(p.date)}`;
    }
    const m = this.measure();
    const timed = !!m && m !== 'REPS';
    const value = this.byReps()
      ? this.valueText(p.value)
      : this.equipment() === 'BODYWEIGHT'
        ? setText(timed ? `+${p.value} kg` : `BW + ${p.value} kg`, p.reps, m)
        : setText(`${p.value} kg`, p.reps, m);
    return `${value} · ${shortDate(p.date)}`;
  }

  protected toggle(i: number): void {
    this.selected.update((s) => (s === i ? null : i));
  }
}

/** Epley's estimate, to the nearest half kilo. One rep is the weight itself. */
export function estimatedMax(weightKg: number, reps: number): number {
  const est = reps <= 1 ? weightKg : weightKg * (1 + reps / 30);
  return Math.round(est * 2) / 2;
}
