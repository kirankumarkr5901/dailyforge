import { ChangeDetectionStrategy, Component, effect, inject, input, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { Dumbbell, Footprints, LucideAngularModule, Sparkles } from 'lucide-angular';

import { FunApi } from '../../../core/fun/fun.api';
import { FunTotals, Wrapped } from '../../../core/fun/fun.types';
import { DfButtonComponent } from '../../../shared/ui/df-button/df-button.component';
import { DfCardComponent } from '../../../shared/ui/df-card/df-card.component';
import { ToastService } from '../../../shared/ui/df-toast/toast.service';
import { WrappedStoryComponent } from '../../../shared/wrapped-story/wrapped-story.component';

/**
 * Under a month's recap: the month's lifting and running in fun-sized units (fun idea 2),
 * and a button to play that month as Wrapped story cards (fun idea 5).
 */
@Component({
  selector: 'df-fun-month',
  imports: [LucideAngularModule, DfButtonComponent, DfCardComponent, WrappedStoryComponent],
  template: `
    <df-card class="fm">
      @if (totals(); as t) {
        @if (t.volumeLine || t.distanceLine) {
          <ul class="fm__lines">
            @if (t.volumeLine) {
              <li>
                <lucide-icon class="fm__icon" [img]="icons.Dumbbell" [size]="18" aria-hidden="true" />
                <span>{{ t.volumeLine }}</span>
              </li>
            }
            @if (t.distanceLine) {
              <li>
                <lucide-icon class="fm__icon" [img]="icons.Footprints" [size]="18" aria-hidden="true" />
                <span>{{ t.distanceLine }}</span>
              </li>
            }
          </ul>
        }
      }
      <button dfButton type="button" variant="secondary" [fullWidth]="true" [loading]="busy()" (click)="play()">
        <lucide-icon [img]="icons.Sparkles" [size]="18" aria-hidden="true" />
        Play {{ monthName() }} Wrapped
      </button>
    </df-card>
    <df-wrapped-story [wrapped]="story()" (closed)="story.set(null)" />
  `,
  styles: `
    :host { display: block; }
    .fm__lines { display: grid; gap: var(--space-2); margin: 0 0 var(--space-3); padding: 0; list-style: none; }
    .fm__lines li { display: flex; gap: var(--space-2); align-items: flex-start; }
    .fm__icon { flex: none; margin-top: 2px; color: var(--heat-ink-2); }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class FunMonthComponent {
  private readonly api = inject(FunApi);
  private readonly toasts = inject(ToastService);

  /** The month's first day. */
  readonly month = input.required<string>();
  readonly monthName = input.required<string>();

  protected readonly icons = { Dumbbell, Footprints, Sparkles };
  protected readonly totals = signal<FunTotals | null>(null);
  protected readonly story = signal<Wrapped | null>(null);
  protected readonly busy = signal(false);

  constructor() {
    effect(() => {
      const month = this.month();
      this.totals.set(null);
      void firstValueFrom(this.api.totals(month)).then(
        (t) => {
          if (t.month === month) this.totals.set(t);
        },
        () => this.totals.set(null),
      );
    });
  }

  protected async play(): Promise<void> {
    this.busy.set(true);
    try {
      this.story.set(await firstValueFrom(this.api.wrapped(this.month())));
    } catch {
      this.toasts.show("Couldn't load that Wrapped. Try again.", { tone: 'penalty' });
    } finally {
      this.busy.set(false);
    }
  }
}
