import {
  ChangeDetectionStrategy,
  Component,
  effect,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { firstValueFrom } from 'rxjs';

import { formatLong } from '../../../core/time/logical-date';
import { Equipment, ExerciseHistoryEntry } from '../../../core/workouts/workouts.types';
import { ExerciseMeasure, cardioText, setText } from '../../../core/workouts/measure';
import { WorkoutsApi } from '../../../core/workouts/workouts.api';
import { DfDisclosureComponent } from '../../../shared/ui/df-disclosure/df-disclosure.component';
import { DfSheetComponent } from '../../../shared/ui/df-sheet/df-sheet.component';
import { DfSkeletonComponent } from '../../../shared/ui/df-skeleton/df-skeleton.component';
import { ProgressChartComponent } from './progress-chart/progress-chart.component';

/**
 * Every past set for one exercise, newest first — the "history" the M4 README once
 * disclosed as not yet built. A plain list, not a chart: a charting library is still
 * not part of the stack, and a dated list already answers "what did I lift last time".
 */
@Component({
  selector: 'df-exercise-history-sheet',
  imports: [DfDisclosureComponent, DfSheetComponent, DfSkeletonComponent, ProgressChartComponent],
  templateUrl: './exercise-history-sheet.component.html',
  styleUrl: './exercise-history-sheet.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ExerciseHistorySheetComponent {
  private readonly api = inject(WorkoutsApi);

  readonly open = input.required<boolean>();
  readonly exerciseId = input<string | null>(null);
  readonly exerciseName = input('');
  readonly equipment = input<Equipment>('BARBELL');
  readonly measure = input<ExerciseMeasure | null | undefined>('REPS');

  readonly closed = output<void>();

  protected readonly formatLong = formatLong;
  protected readonly loading = signal(false);
  protected readonly entries = signal<ExerciseHistoryEntry[]>([]);

  constructor() {
    effect(() => {
      const id = this.exerciseId();
      if (!this.open() || !id) {
        return;
      }
      void this.load(id);
    });
  }

  private async load(exerciseId: string): Promise<void> {
    this.loading.set(true);
    try {
      this.entries.set(await firstValueFrom(this.api.exerciseHistory(exerciseId)));
    } finally {
      this.loading.set(false);
    }
  }

  protected setLabel(entry: ExerciseHistoryEntry): string {
    const m = this.measure();
    const timed = m === 'TIME' || m === 'DISTANCE';
    let weight: string | null;
    if (this.equipment() === 'BODYWEIGHT') {
      // Only added weight counts for bodyweight (owner rule): body weight never enters it.
      const added = entry.set.addedWeight ?? 0;
      weight = added > 0 ? (timed ? `+${added} kg` : `BW + ${added} kg`) : timed ? null : 'BW';
    } else {
      weight = entry.set.totalWeightKg > 0 ? `${entry.set.totalWeightKg} kg` : null;
    }
    const text = setText(weight, entry.set.reps, m);
    const cardio = cardioText(entry.set);
    return cardio ? `${text} · ${cardio}` : text;
  }

  protected close(): void {
    this.closed.emit();
  }
}
