import { HttpClient } from '@angular/common/http';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
} from '@angular/core';
import { firstValueFrom } from 'rxjs';

import { environment } from '../../../../environments/environment';
import { SessionStore } from '../../../core/auth/session.store';
import { ProteinApi } from '../../../core/nutrition/protein.api';
import { ProteinDayWrite } from '../../../core/nutrition/protein.types';
import { LogicalDate, formatLong } from '../../../core/time/logical-date';
import { DfButtonComponent } from '../../../shared/ui/df-button/df-button.component';
import { ToastService } from '../../../shared/ui/df-toast/toast.service';

interface Suggestion {
  bmrKcal: number;
  readingDate: LogicalDate;
  activity: number;
  goal: 'LOSE_FAT' | 'BUILD_MUSCLE' | 'RECOMP' | 'MAINTAIN' | null;
  adjustment: number;
  kcal: number;
}

const DISMISSED_KEY = 'dailyforge.calorieSuggestion.dismissed';
const GOAL_LABEL: Record<NonNullable<Suggestion['goal']>, string> = {
  LOSE_FAT: 'lose fat',
  BUILD_MUSCLE: 'build muscle',
  RECOMP: 'recomp',
  MAINTAIN: 'maintain',
};

/**
 * "Based on your scale" (owner request): the latest smart-scale BMR × 1.55, adjusted
 * for the Body goal, offered as the calorie budget. The budget only changes on "Use
 * this"; "Not now" hides it until a new reading suggests something else.
 */
@Component({
  selector: 'df-calorie-suggestion',
  imports: [DfButtonComponent],
  template: `
    @if (visible(); as s) {
      <div class="suggest" role="status">
        <p class="suggest__text">
          <strong>Based on your scale: {{ s.kcal.toLocaleString() }} kcal a day.</strong>
          BMR {{ s.bmrKcal.toLocaleString() }} × {{ s.activity }} (training 3–5 days a week){{
            s.adjustment
              ? ', ' + (s.adjustment > 0 ? '+' : '−') + abs(s.adjustment) + ' to ' + goalLabel(s)
              : ''
          }}. From your reading on {{ formatLong(s.readingDate) }}.
        </p>
        <div class="suggest__actions">
          <button dfButton type="button" variant="primary" [disabled]="busy()" (click)="use(s)">
            Use this
          </button>
          <button dfButton type="button" variant="ghost" [disabled]="busy()" (click)="dismiss(s)">
            Not now
          </button>
        </div>
      </div>
    }
  `,
  styles: `
    :host {
      display: block;
    }
    .suggest {
      display: flex;
      flex-direction: column;
      gap: var(--space-2);
      padding: var(--space-3);
      border-radius: var(--radius-md, 10px);
      background: var(--surface-sunken);
    }
    .suggest__text {
      margin: 0;
      font-size: var(--text-sm);
    }
    .suggest__actions {
      display: flex;
      flex-wrap: wrap;
      gap: var(--space-2);
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CalorieSuggestionComponent {
  private readonly http = inject(HttpClient);
  private readonly api = inject(ProteinApi);
  private readonly toasts = inject(ToastService);
  private readonly session = inject(SessionStore);

  /** The budget now, so a suggestion already in place isn't offered. */
  readonly currentBudget = input.required<number>();
  readonly applied = output<ProteinDayWrite>();

  private readonly suggestion = signal<Suggestion | null>(null);
  private readonly dismissed = signal<string | null>(readDismissed());
  protected readonly busy = signal(false);

  protected readonly visible = computed(() => {
    const s = this.suggestion();
    if (!s || Math.abs(s.kcal - this.currentBudget()) < 50) return null;
    return this.dismissed() === keyOf(s) ? null : s;
  });

  constructor() {
    effect(() => {
      if (this.session.isAuthenticated()) untracked(() => void this.load());
    });
  }

  private async load(): Promise<void> {
    try {
      const s = await firstValueFrom(
        this.http.get<Suggestion | null>(
          `${environment.apiBaseUrl}/body-metrics/scale/calorie-suggestion`,
        ),
      );
      this.suggestion.set(s ?? null);
    } catch {
      this.suggestion.set(null);
    }
  }

  protected async use(s: Suggestion): Promise<void> {
    this.busy.set(true);
    try {
      const result = await firstValueFrom(this.api.setTargets({ calorieBudget: s.kcal }));
      this.applied.emit(result);
      this.toasts.show(`Calorie budget set to ${s.kcal.toLocaleString()} kcal.`, {
        tone: 'earned',
      });
    } catch {
      this.toasts.show('That did not save. Check your connection and try again.', {
        tone: 'penalty',
      });
    } finally {
      this.busy.set(false);
    }
  }

  protected dismiss(s: Suggestion): void {
    const key = keyOf(s);
    this.dismissed.set(key);
    try {
      localStorage.setItem(DISMISSED_KEY, key);
    } catch {
      // Storage blocked: hidden for this visit only.
    }
  }

  protected goalLabel(s: Suggestion): string {
    return s.goal ? GOAL_LABEL[s.goal] : '';
  }

  protected abs(n: number): number {
    return Math.abs(n);
  }

  protected readonly formatLong = formatLong;
}

/** "Not now" holds for this reading's suggestion; a new reading or goal asks again. */
function keyOf(s: Suggestion): string {
  return `${s.readingDate}|${s.kcal}`;
}

function readDismissed(): string | null {
  try {
    return localStorage.getItem(DISMISSED_KEY);
  } catch {
    return null;
  }
}
