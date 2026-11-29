import { HttpErrorResponse } from '@angular/common/http';
import { ChangeDetectionStrategy, Component, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { firstValueFrom } from 'rxjs';

import { AiStatusService } from '../../../core/ai/ai-status.service';
import { SyncStore } from '../../../core/sync/sync.store';
import { formatLong } from '../../../core/time/logical-date';
import { PlanFix, PlanFixApi, PlanFixes } from '../../../core/workouts/plan-fix.api';
import { WorkoutsApi } from '../../../core/workouts/workouts.api';
import { MuscleVolume, WeeklyVolume } from '../../../core/workouts/workouts.types';
import { DfButtonComponent } from '../../../shared/ui/df-button/df-button.component';
import { DfCardComponent } from '../../../shared/ui/df-card/df-card.component';
import { ToastService } from '../../../shared/ui/df-toast/toast.service';
import {
  BACK,
  BODY_OUTLINE,
  BodyShape,
  FRONT,
  MAIN_MUSCLES,
  MIRROR,
  MainMuscle,
} from './body-map-shapes';

type MuscleState = 'none' | 'low' | 'ok' | 'over';

interface MuscleRow {
  muscle: MainMuscle;
  sets: number;
  min: number;
  max: number;
  state: MuscleState;
}

let nextId = 0;

/**
 * The body map (owner request, on the Body screen): this week's sets per main muscle
 * drawn on a front and back figure, coloured by each muscle's own target range. Below
 * it, the muscles that were missed, are under target or are over their max, and "Suggest
 * plan changes": the AI's swaps and set changes for the active plan, applied one at a
 * time and kept in the plan for good (owner decision).
 *
 * Nothing is loaded until "Show my muscles" is tapped (owner request).
 *
 * The drawing is for looking; the muscle buttons under it carry the same facts as text,
 * so nothing depends on colour or on tapping a small shape.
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

  protected readonly front = FRONT;
  protected readonly back = BACK;
  protected readonly outline = BODY_OUTLINE;
  protected readonly mirror = MIRROR;
  protected readonly halves = [false, true] as const;

  /** SVG ids are page-wide, so each map gets its own. */
  private readonly uid = `bm${nextId++}`;
  /** `url(#id)` resolves against <base href>; pointing at this page keeps it working in every browser. */
  private readonly here = typeof location === 'undefined' ? '' : location.href.split('#')[0];
  protected readonly shadeId = `${this.uid}-shade`;
  protected readonly fibreId = `${this.uid}-fibre`;
  protected readonly shadeFill = `url(${this.here}#${this.shadeId})`;
  protected readonly fibreFill = `url(${this.here}#${this.fibreId})`;

  protected readonly volume = signal<WeeklyVolume | null>(null);
  protected readonly failed = signal(false);
  protected readonly selected = signal<MainMuscle | null>(null);

  protected readonly fixes = signal<PlanFixes | null>(null);
  protected readonly asking = signal(false);
  protected readonly fixError = signal<string | null>(null);
  /** planExerciseId → what happened to that suggestion. */
  protected readonly done = signal<Record<string, 'applied' | 'skipped' | 'busy'>>({});

  protected readonly rows = computed<MuscleRow[]>(() => {
    const v = this.volume();
    if (!v) return [];
    const byGroup = new Map<string, MuscleVolume>(v.muscles.map((m) => [m.group, m]));
    return MAIN_MUSCLES.map((muscle) => {
      const m = byGroup.get(muscle);
      const sets = m?.sets ?? 0;
      const min = m?.min ?? 0;
      const max = m?.max ?? 0;
      const state: MuscleState =
        sets === 0 ? 'none' : sets < min ? 'low' : max > 0 && sets > max ? 'over' : 'ok';
      return { muscle, sets, min, max, state };
    });
  });

  private readonly byMuscle = computed(() => new Map(this.rows().map((r) => [r.muscle, r])));

  protected readonly behind = computed(() =>
    this.rows().filter((r) => r.state === 'none' || r.state === 'low'),
  );
  protected readonly over = computed(() => this.rows().filter((r) => r.state === 'over'));
  protected readonly reached = computed(
    () => this.rows().filter((r) => r.sets >= r.min && r.min > 0).length,
  );

  protected readonly current = computed<MuscleRow | null>(() => {
    const m = this.selected();
    return m ? (this.byMuscle().get(m) ?? null) : null;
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
      const v = await firstValueFrom(this.api.weeklyVolume());
      this.volume.set(v);
      this.failed.set(false);
      if (!this.selected()) this.selected.set(this.behind()[0]?.muscle ?? 'chest');
    } catch {
      this.failed.set(true);
    } finally {
      this.loadingVolume.set(false);
    }
  }

  protected stateOf(m: BodyShape['m']): MuscleState | 'plain' {
    if (m === null || m === 'x') return 'plain';
    return this.byMuscle().get(m)?.state ?? 'none';
  }

  protected clipId(side: 'f' | 'b', index: number): string {
    return `${this.uid}-${side}${index}`;
  }

  protected clipUrl(side: 'f' | 'b', index: number): string {
    return `url(${this.here}#${this.clipId(side, index)})`;
  }

  protected fibreTransform(shape: BodyShape): string {
    return `rotate(${(shape.a ?? 90) - 90} 100 200)`;
  }

  protected tap(m: BodyShape['m']): void {
    if (m && m !== 'x') this.selected.set(m);
  }

  protected title(m: string): string {
    return m.charAt(0).toUpperCase() + m.slice(1);
  }

  protected stateLabel(s: MuscleState): string {
    return { none: 'Not trained', low: 'Below target', ok: 'In range', over: 'Over max' }[s];
  }

  /** The axis runs a little past the max so a muscle above it still fits. */
  protected scale(r: MuscleRow): number {
    return Math.max(r.max * 1.25, r.sets, 1);
  }

  protected detail(r: MuscleRow): string {
    const points = this.volume()?.pointsPerMuscle ?? 0;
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
