import { ChangeDetectionStrategy, Component, computed, inject, input, signal } from '@angular/core';
import { Observable, firstValueFrom } from 'rxjs';
import { LucideAngularModule, Sparkles } from 'lucide-angular';

import { FunApi } from '../../../core/fun/fun.api';
import { Wrapped } from '../../../core/fun/fun.types';
import { ToastService } from '../../../shared/ui/df-toast/toast.service';
import { WrappedStoryComponent } from '../../../shared/wrapped-story/wrapped-story.component';

const MONTHS = [
  'January', 'February', 'March', 'April', 'May', 'June',
  'July', 'August', 'September', 'October', 'November', 'December',
];

/** First day of a month only: last month's Wrapped, one tap away (fun idea 5). On 1 January, the year's too. */
@Component({
  selector: 'df-wrapped-banner',
  imports: [LucideAngularModule, WrappedStoryComponent],
  template: `
    @if (lastMonth(); as m) {
      @if (m.newYear) {
        <button type="button" class="wb wb--year" [disabled]="busy()" (click)="playYear(m.year)">
          <lucide-icon class="wb__icon" [img]="icon" [size]="28" aria-hidden="true" />
          <span class="wb__text">
            <span class="wb__title">Your {{ m.year }} Wrapped</span>
            <span class="wb__sub">{{ busy() ? 'Loading…' : 'Happy New Year! Tap to play your year' }}</span>
          </span>
        </button>
      }
      <button type="button" class="wb" [disabled]="busy()" (click)="play(m.start)">
        <lucide-icon class="wb__icon" [img]="icon" [size]="22" aria-hidden="true" />
        <span class="wb__text">
          <span class="wb__title">Your {{ m.name }} Wrapped</span>
          <span class="wb__sub">{{ busy() ? 'Loading…' : 'Tap to play your month' }}</span>
        </span>
      </button>
      <df-wrapped-story [wrapped]="story()" (closed)="story.set(null)" />
    }
  `,
  styles: `
    :host { display: block; }
    .wb {
      display: flex; gap: var(--space-3); align-items: center; width: 100%; min-height: 64px;
      padding: var(--space-3) var(--space-4); border: 0; border-radius: var(--radius-card);
      background: linear-gradient(120deg, var(--heat-4), var(--heat-2)); color: #fff8f0;
      text-align: left; cursor: pointer;
    }
    .wb--year { min-height: 96px; margin-bottom: var(--space-3); }
    .wb:focus-visible { outline: 2px solid var(--focus); outline-offset: 2px; }
    .wb:disabled { opacity: 0.8; cursor: progress; }
    .wb__text { display: grid; gap: 2px; }
    .wb__title { font-weight: 700; font-size: var(--text-lg); }
    .wb__sub { font-size: var(--text-sm); opacity: 0.9; }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class WrappedBannerComponent {
  private readonly api = inject(FunApi);
  private readonly toasts = inject(ToastService);

  readonly today = input.required<string>();
  protected readonly icon = Sparkles;
  protected readonly busy = signal(false);
  protected readonly story = signal<Wrapped | null>(null);

  /** Last month's start and name, only while today is the 1st. */
  protected readonly lastMonth = computed(() => {
    const [y, m, d] = this.today().split('-').map(Number);
    if (d !== 1) {
      return null;
    }
    const year = m === 1 ? y - 1 : y;
    const month = m === 1 ? 12 : m - 1;
    return { start: `${year}-${String(month).padStart(2, '0')}-01`, name: MONTHS[month - 1], year, newYear: m === 1 };
  });

  protected play(month: string): Promise<void> {
    return this.open(this.api.wrapped(month));
  }

  protected playYear(year: number): Promise<void> {
    return this.open(this.api.wrappedYear(year));
  }

  private async open(story: Observable<Wrapped>): Promise<void> {
    this.busy.set(true);
    try {
      this.story.set(await firstValueFrom(story));
    } catch {
      this.toasts.show("Couldn't load your Wrapped. Try again.", { tone: 'penalty' });
    } finally {
      this.busy.set(false);
    }
  }
}
