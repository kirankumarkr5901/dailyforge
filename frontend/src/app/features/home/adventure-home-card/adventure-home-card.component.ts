import { ChangeDetectionStrategy, Component, computed, effect, inject, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { ChevronRight, Dices, LucideAngularModule, Mountain } from 'lucide-angular';

import { AdventureApi } from '../../../core/adventure/adventure.api';
import { AdventureHomeCard } from '../../../core/adventure/adventure.types';
import { DfCardComponent } from '../../../shared/ui/df-card/df-card.component';

/**
 * Home's one Adventure card (owner decision 2026-12-12): this weekend's dare while it can
 * still be taken, and the countdown to the next adventure. Hidden when there's neither.
 */
@Component({
  selector: 'df-adventure-home-card',
  imports: [RouterLink, LucideAngularModule, DfCardComponent],
  template: `
    @if (visible()) {
      <df-card class="ahc">
        <a class="ahc__link" routerLink="/adventure">
          @if (dareText(); as text) {
            <span class="ahc__row">
              <lucide-icon class="ahc__icon" [img]="icons.Dices" [size]="18" aria-hidden="true" />
              <span class="ahc__text">
                <span class="ahc__label">{{ card()!.dare.status === 'ACCEPTED' ? 'Your dare this weekend' : 'New weekend dare' }}</span>
                <span class="ahc__main">{{ text }}</span>
              </span>
            </span>
          }
          @if (card()!.next; as a) {
            <span class="ahc__row">
              <lucide-icon class="ahc__icon" [img]="icons.Mountain" [size]="18" aria-hidden="true" />
              <span class="ahc__text">
                <span class="ahc__label">{{ a.name }}</span>
                <span class="ahc__main">{{ a.daysToGo === 0 ? 'Today!' : a.daysToGo + (a.daysToGo === 1 ? ' day' : ' days') + ' to go' }} · {{ a.readiness }}% ready</span>
              </span>
            </span>
          }
          <lucide-icon class="ahc__chev" [img]="icons.ChevronRight" [size]="18" aria-hidden="true" />
        </a>
      </df-card>
    }
  `,
  styles: `
    :host { display: block; }
    .ahc__link { position: relative; display: grid; gap: var(--space-3); padding-right: var(--space-5);
      color: inherit; text-decoration: none; }
    .ahc__link:focus-visible { outline: 2px solid var(--focus); outline-offset: 4px; border-radius: 4px; }
    .ahc__row { display: flex; gap: var(--space-3); align-items: flex-start; }
    .ahc__icon { flex: none; margin-top: 2px; color: var(--heat-ink-2); }
    .ahc__text { display: grid; gap: 2px; }
    .ahc__label { color: var(--ink-muted); font-size: var(--text-sm); }
    .ahc__main { font-weight: 600; }
    .ahc__chev { position: absolute; top: 50%; right: 0; color: var(--ink-faint); transform: translateY(-50%); }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AdventureHomeCardComponent {
  private readonly api = inject(AdventureApi);

  readonly today = input.required<string>();
  protected readonly icons = { ChevronRight, Dices, Mountain };
  protected readonly card = signal<AdventureHomeCard | null>(null);

  protected readonly dareText = computed(() => {
    const d = this.card()?.dare;
    return d && d.open && (d.status === 'OFFERED' || d.status === 'ACCEPTED') ? d.text : null;
  });
  protected readonly visible = computed(() => !!this.dareText() || !!this.card()?.next);

  constructor() {
    effect(() => {
      this.today();
      void firstValueFrom(this.api.home()).then(
        (c) => this.card.set(c),
        () => this.card.set(null),
      );
    });
  }
}
