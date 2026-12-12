import { ChangeDetectionStrategy, Component, effect, inject, input, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { firstValueFrom } from 'rxjs';
import { Benchmark, BenchmarkApi } from '../../../core/goal/benchmark.api';
import { PointsStore } from '../../../core/points/points.store';
import { PointsEnvelope } from '../../../core/points/points.types';
import { LogicalDate } from '../../../core/time/logical-date';
import { DfButtonComponent } from '../../../shared/ui/df-button/df-button.component';
import { DfCardComponent } from '../../../shared/ui/df-card/df-card.component';
import { DfInputComponent } from '../../../shared/ui/df-input/df-input.component';
import { ToastService } from '../../../shared/ui/df-toast/toast.service';
import { signedPoints } from '../../../core/points/points-text';

function days(from: LogicalDate, to: LogicalDate): number {
  return Math.round((Date.parse(to) - Date.parse(from)) / 86_400_000);
}

/**
 * The plan doc's benchmarks: test every 4 weeks (the 5 km every 8) to see progress instead
 * of guessing. Lifts, pull-ups, the hang and the 5 km read from what you log; the two
 * mobility tests are entered here. Recording a test is logging, so it works while editing
 * is locked.
 */
@Component({
  selector: 'df-benchmarks',
  imports: [FormsModule, DfButtonComponent, DfCardComponent, DfInputComponent],
  templateUrl: './benchmarks.component.html',
  styleUrl: './benchmarks.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class BenchmarksComponent {
  private readonly api = inject(BenchmarkApi);
  private readonly toasts = inject(ToastService);
  private readonly points = inject(PointsStore);

  readonly today = input<LogicalDate | null>(null);

  protected readonly items = signal<Benchmark[]>([]);
  protected readonly loaded = signal(false);
  protected readonly recording = signal<string | null>(null);
  protected readonly draft = signal('');
  protected readonly saving = signal(false);

  constructor() {
    effect(() => {
      if (this.today()) void this.syncThenLoad();
    });
  }

  private async syncThenLoad(): Promise<void> {
    try {
      this.award(await firstValueFrom(this.api.sync()), null);
    } catch {
      // Points catch up on the next set, run or visit; the list still loads.
    }
    await this.load();
  }

  /** Applies the envelope and says what it earned (or took back), if anything. */
  private award(envelope: PointsEnvelope, saved: string | null): void {
    this.points.applyEnvelope(envelope);
    const delta = envelope.delta;
    const target = envelope.celebrations?.some((c) => c.type === 'MILESTONE');
    if (delta === 0) {
      if (saved) this.toasts.show(saved);
      return;
    }
    const pts = signedPoints(delta);
    const text = target ? `Benchmark target reached! ${pts}` : `${pts} — benchmarks`;
    this.toasts.show(saved ? `${saved} ${text}` : text, {
      tone: delta > 0 ? 'earned' : 'penalty',
      heatStep: target ? 4 : delta >= 20 ? 2 : 1,
    });
  }

  private async load(): Promise<void> {
    try {
      this.items.set(await firstValueFrom(this.api.list()));
    } catch {
      this.items.set([]);
    } finally {
      this.loaded.set(true);
    }
  }

  /** "72.5 kg × 5", "8 reps", "45 s", "9 cm", "26:40". */
  protected value(b: Benchmark, v: number): string {
    switch (b.unit) {
      case 'kg':
        return `${v} kg × 5`;
      case 'reps':
        return `${v} reps`;
      case 'time': {
        const s = Math.round(v);
        return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, '0')}`;
      }
      default:
        return `${v} ${b.unit}`;
    }
  }

  /** "+5 kg on 4 weeks before", "0:40 faster", or null when there's nothing to compare. */
  protected change(b: Benchmark): { text: string; up: boolean } | null {
    if (!b.best || !b.previous) return null;
    const diff = b.best.value - b.previous.value;
    if (diff === 0) return { text: 'Same as the 4 weeks before', up: false };
    const better = b.lowerIsBetter ? diff < 0 : diff > 0;
    const size = Math.abs(Math.round(diff * 100) / 100);
    const amount =
      b.unit === 'time'
        ? `${Math.floor(size / 60)}:${String(Math.round(size % 60)).padStart(2, '0')} ${better ? 'faster' : 'slower'}`
        : `${diff > 0 ? '+' : '−'}${size} ${b.unit === 'reps' ? 'reps' : b.unit}`;
    return { text: `${amount} on the 4 weeks before`, up: better };
  }

  protected due(b: Benchmark): { text: string; now: boolean } {
    const today = this.today();
    if (!b.dueOn || !today) return { text: 'Not tested yet', now: true };
    const left = days(today, b.dueOn);
    if (left <= 0) return { text: 'Due now', now: true };
    return { text: left === 1 ? 'Due tomorrow' : `Due in ${left} days`, now: false };
  }

  protected startRecording(b: Benchmark): void {
    this.recording.set(b.key);
    this.draft.set('');
  }

  protected async save(b: Benchmark): Promise<void> {
    const value = Number(this.draft());
    if (!Number.isFinite(value) || value <= 0 || this.saving()) return;
    this.saving.set(true);
    try {
      const envelope = await firstValueFrom(this.api.record(b.key, value));
      this.recording.set(null);
      this.award(envelope, `${b.title}: ${this.value(b, value)} saved.`);
      await this.load();
    } catch {
      this.toasts.show('That did not save. Try again.', { tone: 'penalty' });
    } finally {
      this.saving.set(false);
    }
  }
}
