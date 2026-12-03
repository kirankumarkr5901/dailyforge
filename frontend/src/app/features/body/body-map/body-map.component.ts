import { HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { firstValueFrom } from 'rxjs';

import { AiStatusService } from '../../../core/ai/ai-status.service';
import { SyncStore } from '../../../core/sync/sync.store';
import { formatLong } from '../../../core/time/logical-date';
import { PlanFix, PlanFixApi, PlanFixes } from '../../../core/workouts/plan-fix.api';
import { WorkoutsApi } from '../../../core/workouts/workouts.api';
import {
  MuscleVolume,
  PlanExercise,
  WeeklyVolume,
  WorkoutPlan,
} from '../../../core/workouts/workouts.types';
import { DfButtonComponent } from '../../../shared/ui/df-button/df-button.component';
import { DfCardComponent } from '../../../shared/ui/df-card/df-card.component';
import { ToastService } from '../../../shared/ui/df-toast/toast.service';
import { MUSCLES, muscleLabel } from '../../workouts/muscle-groups';
import { ANATOMY, BACK, BASE, DAY_COLOURS, FRONT, MIRROR, Shape } from './body-map-shapes';

/** Where a muscle is this week: none, below target, in range, over max, or no target at all. */
type MuscleState = 'none' | 'low' | 'ok' | 'over' | 'free';

interface MuscleRow {
  muscle: string;
  sets: number;
  min: number;
  max: number;
  state: MuscleState;
}

/** A plan exercise as the map shows it: where it sits, and the muscles it trains. */
interface PlanLine {
  id: string;
  name: string;
  day: number;
  dayLabel: string;
  colour: string;
  setsReps: string;
  rest: number | null;
  main: string[];
  helps: string[];
}

/**
 * The body map on the Body screen (owner request, drawn like their 5-day plan's map): a
 * front and back figure with all 22 muscles, shaded by this week's direct sets against
 * each muscle's target. Tap a muscle to see its sets and every plan exercise that trains
 * it (main or helps); tap a plan day or an exercise to light up what it hits. Below:
 * the muscles missed, under target or over their max, and "Suggest plan changes".
 *
 * Nothing is loaded until "Show my muscles" is tapped (owner request). The figure is for
 * looking; the muscle buttons under it carry the same facts as text.
 */
@Component({
  selector: 'df-body-map',
  imports: [DfButtonComponent, DfCardComponent],
  templateUrl: './body-map.component.html',
  styleUrl: './body-map.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class BodyMapComponent {
  private readonly api = inject(WorkoutsApi);
  private readonly fixApi = inject(PlanFixApi);
  private readonly toasts = inject(ToastService);
  protected readonly ai = inject(AiStatusService);

  protected readonly base = BASE;
  protected readonly front = FRONT;
  protected readonly back = BACK;
  protected readonly mirror = MIRROR;
  protected readonly label = muscleLabel;

  protected readonly volume = signal<WeeklyVolume | null>(null);
  protected readonly plan = signal<WorkoutPlan | null>(null);
  protected readonly failed = signal(false);
  protected readonly selected = signal<string | null>(null);
  /** A plan day (1-based) or an exercise lit up on the figure; null for this week's sets. */
  protected readonly day = signal<number | null>(null);
  protected readonly exercise = signal<string | null>(null);

  protected readonly fixes = signal<PlanFixes | null>(null);
  protected readonly asking = signal(false);
  protected readonly fixError = signal<string | null>(null);
  /** planExerciseId → what happened to that suggestion. */
  protected readonly done = signal<Record<string, 'applied' | 'skipped' | 'busy'>>({});

  protected readonly rows = computed<MuscleRow[]>(() => {
    const v = this.volume();
    if (!v) return [];
    const byGroup = new Map<string, MuscleVolume>(v.muscles.map((m) => [m.group, m]));
    return MUSCLES.map(({ key }) => {
      const m = byGroup.get(key);
      const sets = m?.sets ?? 0;
      const min = m?.min ?? 0;
      const max = m?.max ?? 0;
      const state: MuscleState =
        min <= 0
          ? max > 0 && sets > max
            ? 'over'
            : 'free'
          : sets === 0
            ? 'none'
            : sets < min
              ? 'low'
              : max > 0 && sets > max
                ? 'over'
                : 'ok';
      return { muscle: key, sets, min, max, state };
    });
  });

  private readonly byMuscle = computed(() => new Map(this.rows().map((r) => [r.muscle, r])));

  protected readonly behind = computed(() =>
    this.rows().filter((r) => r.state === 'none' || r.state === 'low'),
  );
  protected readonly over = computed(() => this.rows().filter((r) => r.state === 'over'));
  protected readonly targeted = computed(() => this.rows().filter((r) => r.min > 0));
  protected readonly reached = computed(
    () => this.targeted().filter((r) => r.sets >= r.min).length,
  );

  /** The active plan's exercises, in day order, with their muscles. */
  protected readonly lines = computed<PlanLine[]>(() => {
    const p = this.plan();
    if (!p) return [];
    return [...p.exercises]
      .filter((e) => e.dayIndex >= 1)
      .sort((a, b) => a.dayIndex - b.dayIndex || a.sortOrder - b.sortOrder)
      .map((e) => this.lineOf(p, e));
  });

  protected readonly days = computed(() => {
    const p = this.plan();
    if (!p) return [];
    return Array.from({ length: p.dayCount }, (_, i) => ({
      index: i + 1,
      label: p.dayLabels[i] || `Day ${i + 1}`,
      colour: DAY_COLOURS[i % DAY_COLOURS.length],
    }));
  });

  /** Main and helper muscles lit up by the chosen day or exercise, with its colour. */
  private readonly highlight = computed<{
    main: Set<string>;
    helps: Set<string>;
    colour: string;
    title: string;
  } | null>(() => {
    const id = this.exercise();
    if (id) {
      const line = this.lines().find((l) => l.id === id);
      if (line)
        return {
          main: new Set(line.main),
          helps: new Set(line.helps),
          colour: line.colour,
          title: line.name,
        };
    }
    const d = this.day();
    if (d !== null) {
      const today = this.lines().filter((l) => l.day === d);
      const info = this.days().find((x) => x.index === d);
      return {
        main: new Set(today.flatMap((l) => l.main)),
        helps: new Set(today.flatMap((l) => l.helps)),
        colour: info?.colour ?? DAY_COLOURS[0],
        title: info ? `Day ${d}: ${info.label}` : `Day ${d}`,
      };
    }
    return null;
  });

  protected readonly mode = computed(
    () => this.highlight()?.title ?? 'This week, by sets against target',
  );
  protected readonly highlightColour = computed(() => this.highlight()?.colour ?? null);

  protected readonly current = computed<MuscleRow | null>(() => {
    const m = this.selected();
    return m ? (this.byMuscle().get(m) ?? null) : null;
  });

  /** For the chosen muscle: plan exercises that train it directly, then those that help. */
  protected readonly trainedBy = computed(() => {
    const m = this.selected();
    if (!m) return { main: [] as PlanLine[], helps: [] as PlanLine[] };
    return {
      main: this.lines().filter((l) => l.main.includes(m)),
      helps: this.lines().filter((l) => l.helps.includes(m)),
    };
  });

  protected readonly weekLabel = computed(() => {
    const v = this.volume();
    return v ? `${formatLong(v.weekStart)} – ${formatLong(v.weekEnd)}` : '';
  });

  /** Nothing is fetched until asked (owner request): the map opens folded. */
  protected readonly requested = signal(false);
  protected readonly loadingVolume = signal(false);

  constructor() {
    // Once shown, sets logged on another device (or before the tab slept) show when the app catches up.
    inject(SyncStore)
      .refreshes.pipe(takeUntilDestroyed())
      .subscribe(() => {
        if (this.requested()) void this.load();
      });
  }

  protected show(): void {
    if (this.requested()) return;
    this.requested.set(true);
    void this.ai.load();
    void this.load();
  }

  protected retry(): void {
    void this.load();
  }

  private async load(): Promise<void> {
    this.loadingVolume.set(true);
    try {
      const [v, plans] = await Promise.all([
        firstValueFrom(this.api.weeklyVolume()),
        firstValueFrom(this.api.plans()).catch(() => [] as WorkoutPlan[]),
      ]);
      this.volume.set(v);
      this.plan.set(plans.find((p) => p.isActive) ?? null);
      this.failed.set(false);
      if (!this.selected()) this.selected.set(this.behind()[0]?.muscle ?? 'chest');
    } catch {
      this.failed.set(true);
    } finally {
      this.loadingVolume.set(false);
    }
  }

  private lineOf(p: WorkoutPlan, e: PlanExercise): PlanLine {
    const sets = e.targetSets ?? 3;
    const reps =
      e.targetReps === null
        ? ''
        : e.targetRepsMax !== null && e.targetRepsMax > e.targetReps
          ? `${e.targetReps}–${e.targetRepsMax}`
          : `${e.targetReps}`;
    return {
      id: e.id,
      name: e.exerciseName,
      day: e.dayIndex,
      dayLabel: p.dayLabels[e.dayIndex - 1] || `Day ${e.dayIndex}`,
      colour: DAY_COLOURS[(e.dayIndex - 1) % DAY_COLOURS.length],
      setsReps: reps ? `${sets} × ${reps}` : `${sets} sets`,
      rest: e.restSeconds,
      main: e.muscleGroups,
      helps: e.secondaryMuscles ?? [],
    };
  }

  /** A muscle's colour: lit by the chosen day/exercise, or by this week's sets against its target. */
  protected fill(muscle: string): string {
    const h = this.highlight();
    if (h) {
      if (h.main.has(muscle)) return h.colour;
      if (h.helps.has(muscle)) return `color-mix(in srgb, ${h.colour} 40%, var(--bm-body))`;
      return 'var(--bm-body)';
    }
    const r = this.byMuscle().get(muscle);
    if (!r) return 'var(--bm-body)';
    switch (r.state) {
      case 'free':
        return 'var(--bm-free)';
      case 'none':
        return 'var(--bm-none)';
      case 'ok':
        return 'var(--bm-ok)';
      case 'over':
        return 'var(--bm-over)';
      case 'low':
        return `color-mix(in srgb, var(--bm-low) ${Math.round(30 + (70 * r.sets) / r.min)}%, var(--bm-body))`;
    }
  }

  protected ellipseTransform(s: Shape, flip: boolean): string | null {
    const rot = s.e?.[4] ?? 0;
    const parts: string[] = [];
    if (flip) parts.push(MIRROR);
    if (rot) parts.push(`rotate(${rot} ${s.e![0]} ${s.e![1]})`);
    return parts.length ? parts.join(' ') : null;
  }

  protected halves(s: Shape): boolean[] {
    return s.m ? [false, true] : [false];
  }

  protected pickMuscle(m: string): void {
    this.selected.set(m);
    this.exercise.set(null);
  }

  protected keyPick(event: KeyboardEvent, m: string): void {
    if (event.key === 'Enter' || event.key === ' ') {
      event.preventDefault();
      this.pickMuscle(m);
    }
  }

  protected pickDay(d: number): void {
    this.day.set(this.day() === d ? null : d);
    this.exercise.set(null);
  }

  protected pickExercise(line: PlanLine): void {
    const off = this.exercise() === line.id;
    this.exercise.set(off ? null : line.id);
    if (!off) this.selected.set(line.main[0] ?? this.selected());
  }

  protected wholeWeek(): void {
    this.day.set(null);
    this.exercise.set(null);
  }

  protected anatomy(m: string): string {
    return ANATOMY[m] ?? '';
  }

  protected stateLabel(s: MuscleState): string {
    return {
      none: 'Not trained',
      low: 'Below target',
      ok: 'In range',
      over: 'Over max',
      free: 'No target',
    }[s];
  }

  /** The axis runs a little past the max so a muscle above it still fits. */
  protected scale(r: MuscleRow): number {
    return Math.max(r.max * 1.25, r.sets, 1);
  }

  protected detail(r: MuscleRow): string {
    const points = this.volume()?.pointsPerMuscle ?? 0;
    if (r.state === 'free') return 'Your plan only helps this muscle, so it has no weekly target.';
    if (r.state === 'ok') return `Target reached${points ? `, +${points} pts` : ''}.`;
    if (r.state === 'over') return 'Over your max. More sets here eat into recovery.';
    return `${r.min - r.sets} more to reach the target${points ? ` and +${points} pts` : ''}.`;
  }

  protected async suggest(): Promise<void> {
    if (this.asking()) return;
    this.asking.set(true);
    this.fixError.set(null);
    try {
      this.fixes.set(await firstValueFrom(this.fixApi.suggest(null)));
      this.done.set({});
    } catch (e) {
      this.fixError.set(serverMessage(e) ?? 'Could not get suggestions just now. Try again.');
    } finally {
      this.asking.set(false);
    }
  }

  protected fixTitle(f: PlanFix): string {
    switch (f.type) {
      case 'SWAP':
        return `Swap ${f.currentName} for ${f.newName}`;
      case 'SET_SETS':
        return `${f.currentName}: ${f.currentSets ?? 3} → ${f.sets} sets`;
      case 'REMOVE':
        return `Remove ${f.currentName}`;
    }
  }

  protected fixWhere(f: PlanFix): string {
    const sets = f.type === 'SWAP' && f.sets !== null ? ` · ${f.sets} sets` : '';
    const added = f.type === 'SWAP' && f.newExerciseId === null ? ' · new to your library' : '';
    return `${f.dayLabel || 'Day ' + f.dayIndex}${sets}${added}`;
  }

  protected async apply(f: PlanFix): Promise<void> {
    if (this.done()[f.planExerciseId]) return;
    this.mark(f, 'busy');
    try {
      await firstValueFrom(this.fixApi.apply(f));
      this.mark(f, 'applied');
      this.toasts.show('Plan updated.', { tone: 'earned' });
      void this.load();
    } catch (e) {
      this.mark(f, null);
      this.toasts.show(serverMessage(e) ?? 'That did not save. Try again.', { tone: 'penalty' });
    }
  }

  protected skip(f: PlanFix): void {
    this.mark(f, 'skipped');
  }

  private mark(f: PlanFix, state: 'applied' | 'skipped' | 'busy' | null): void {
    this.done.update((d) => {
      const next = { ...d };
      if (state) next[f.planExerciseId] = state;
      else delete next[f.planExerciseId];
      return next;
    });
  }
}

function serverMessage(e: unknown): string | null {
  return e instanceof HttpErrorResponse && typeof e.error?.message === 'string'
    ? e.error.message
    : null;
}
