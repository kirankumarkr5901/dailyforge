import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  signal,
} from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { CircleCheck, Circle, LucideAngularModule } from 'lucide-angular';

import { RunsApi } from '../../../core/runs/runs.api';
import { RunPlan, RunPlanSession } from '../../../core/runs/runs.types';
import { DfCardComponent } from '../../../shared/ui/df-card/df-card.component';

const DAYS = ['Mon', 'Tue', 'Wed', 'Thu', 'Fri', 'Sat', 'Sun'];
const MONTHS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];

/**
 * This week's two runs from the 4+2 plan (owner request): Thursday's tempo or intervals and
 * Saturday's long easy run, from the 8-week build. Hidden for anyone without that plan; the
 * runs are logged on this page as usual, and a logged run ticks its row.
 */
@Component({
  selector: 'df-run-plan-card',
  imports: [LucideAngularModule, DfCardComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (plan(); as p) {
      <df-card class="run-plan">
        <div class="run-plan__head">
          <h2 class="run-plan__title">
            {{ p.week === 0 ? "Next week's runs" : "This week's runs" }}
          </h2>
          <span class="run-plan__week">{{ weekLabel() }}</span>
        </div>
        <ul class="run-plan__list">
          @for (s of [p.thursday, p.saturday]; track s.date) {
            <li class="run-plan__row" [class.run-plan__row--done]="s.done">
              <lucide-icon
                class="run-plan__tick"
                [img]="s.done ? doneIcon : todoIcon"
                [size]="20"
                [attr.aria-label]="s.done ? 'Run logged' : 'Not run yet'"
              />
              <div class="run-plan__body">
                <span class="run-plan__when">{{ dayLabel(s) }}</span>
                <span class="run-plan__name">{{ s.title }}</span>
                <span class="run-plan__detail">{{ s.detail }}</span>
                <span class="run-plan__effort">Effort {{ s.effort }}</span>
              </div>
            </li>
          }
        </ul>
        <p class="run-plan__foot">
          About {{ p.weekKm }} km this week.
          @if (p.deload) {
            Deload week: everything easy, so the build's fatigue clears.
          } @else {
            Sore legs or poor sleep on Thursday? Run it easy instead.
          }
        </p>
      </df-card>
    }
  `,
  styles: `
    :host {
      display: block;
    }
    .run-plan {
      display: flex;
      flex-direction: column;
      gap: var(--space-3);
      margin-bottom: var(--space-4);
    }
    .run-plan__head {
      display: flex;
      align-items: baseline;
      justify-content: space-between;
      gap: var(--space-3);
    }
    .run-plan__title {
      margin: 0;
      font-size: var(--text-base);
      font-weight: 600;
    }
    .run-plan__week {
      color: var(--ink-muted);
      font-size: var(--text-xs);
      text-align: right;
    }
    .run-plan__list {
      display: flex;
      flex-direction: column;
      gap: var(--space-3);
      margin: 0;
      padding: 0;
      list-style: none;
    }
    .run-plan__row {
      display: flex;
      gap: var(--space-3);
      align-items: flex-start;
    }
    .run-plan__tick {
      flex: none;
      margin-top: 2px;
      color: var(--ink-faint);
    }
    .run-plan__row--done .run-plan__tick {
      color: var(--done);
    }
    .run-plan__body {
      display: flex;
      flex-direction: column;
      gap: 2px;
      min-width: 0;
    }
    .run-plan__when {
      color: var(--ink-muted);
      font-size: var(--text-xs);
    }
    .run-plan__name {
      color: var(--ink);
      font-size: var(--text-sm);
      font-weight: 600;
    }
    .run-plan__detail,
    .run-plan__effort,
    .run-plan__foot {
      color: var(--ink-muted);
      font-size: var(--text-xs);
    }
    .run-plan__foot {
      margin: 0;
    }
  `,
})
export class RunPlanCardComponent {
  private readonly api = inject(RunsApi);

  /** Bumped by the page when a run is saved, so the rows tick. */
  readonly version = input(0);

  protected readonly doneIcon = CircleCheck;
  protected readonly todoIcon = Circle;
  protected readonly plan = signal<RunPlan | null>(null);

  protected readonly weekLabel = computed(() => {
    const p = this.plan();
    if (!p) return '';
    if (p.week === 0) return `4+2 plan · starts ${this.date(p.startsOn)}`;
    if (p.finished) return '4+2 plan · 8-week build done, same pattern';
    return `4+2 plan · week ${p.week} of ${p.weeks}${p.deload ? ' · deload' : ''}`;
  });

  constructor() {
    effect(() => {
      this.version();
      void this.load();
    });
  }

  /** Extra on this page: if it fails or the plan is missing, the card just isn't shown. */
  private async load(): Promise<void> {
    try {
      this.plan.set(await firstValueFrom(this.api.plan()));
    } catch {
      this.plan.set(null);
    }
  }

  protected dayLabel(s: RunPlanSession): string {
    const d = new Date(`${s.date}T00:00:00`);
    return `${DAYS[(d.getDay() + 6) % 7]} ${this.date(s.date)}`;
  }

  private date(iso: string): string {
    const [, m, d] = iso.split('-').map(Number);
    return `${d} ${MONTHS[m - 1]}`;
  }
}
