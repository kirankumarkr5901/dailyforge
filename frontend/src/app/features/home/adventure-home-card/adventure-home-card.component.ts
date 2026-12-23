import { ChangeDetectionStrategy, Component, computed, effect, inject, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { firstValueFrom } from 'rxjs';
import { ChevronRight, Dices, LucideAngularModule, Mountain, RotateCcw, Swords } from 'lucide-angular';

import { AdventureApi } from '../../../core/adventure/adventure.api';
import { AdventureHomeCard } from '../../../core/adventure/adventure.types';
import { homeLine } from '../../adventure/gauntlet/gauntlet.text';
import { DfCardComponent } from '../../../shared/ui/df-card/df-card.component';
import { CollapseToggleComponent } from '../../../shared/ui/df-collapsible/collapse-toggle.component';

/**
 * Home's one Adventure card (owner decision 2026-12-12): this weekend's dare while it can
 * still be taken, and the countdown to the next adventure. Hidden when there's neither.
 */
@Component({
  selector: 'df-adventure-home-card',
  imports: [RouterLink, LucideAngularModule, DfCardComponent, CollapseToggleComponent],
  template: `
    @if (visible()) {
      <df-card class="ahc">
        <df-collapse-toggle class="ahc__toggle" />
        <a class="ahc__link" routerLink="/adventure">
          @if (gauntletLine(); as line) {
            <span class="ahc__row">
              <lucide-icon class="ahc__icon" [img]="icons.Swords" [size]="18" aria-hidden="true" />
              <span class="ahc__text">
                <span class="ahc__label">The Gauntlet</span>
                <span class="ahc__main">{{ line }}</span>
              </span>
            </span>
          }
          @if (comebackLine(); as line) {
            <span class="ahc__row">
              <lucide-icon class="ahc__icon" [img]="icons.RotateCcw" [size]="18" aria-hidden="true" />
              <span class="ahc__text">
                <span class="ahc__label">Comeback quest</span>
                <span class="ahc__main">{{ line }}</span>
              </span>
            </span>
          }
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
    .ahc { position: relative; }
    .ahc__toggle { position: absolute; top: var(--space-1); right: var(--space-1); z-index: 1; margin: 0; }
    .ahc__link { position: relative; display: grid; gap: var(--space-3); padding-right: var(--space-6);
      color: inherit; text-decoration: none; }
    .ahc__link:focus-visible { outline: 2px solid var(--focus); outline-offset: 4px; border-radius: 4px; }
    .ahc__row { display: flex; gap: var(--space-3); align-items: flex-start; }
    .ahc__icon { flex: none; margin-top: 2px; color: var(--heat-ink-2); }
    .ahc__text { display: grid; gap: 2px; }
    .ahc__label { color: var(--ink-muted); font-size: var(--text-sm); }
    .ahc__main { font-weight: 600; }
    /* Bottom-right, clear of the collapse button in the top-right corner. */
    .ahc__chev { position: absolute; right: 0; bottom: 0; color: var(--ink-faint); }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AdventureHomeCardComponent {
  private readonly api = inject(AdventureApi);

  readonly today = input.required<string>();
  protected readonly icons = { ChevronRight, Dices, Mountain, RotateCcw, Swords };
  protected readonly card = signal<AdventureHomeCard | null>(null);

  protected readonly dareText = computed(() => {
    const d = this.card()?.dare;
    return d && d.open && (d.status === 'OFFERED' || d.status === 'ACCEPTED') ? d.text : null;
  });
  /** One line while a comeback quest runs: today's step, or that it's finished. */
  protected readonly comebackLine = computed(() => {
    const q = this.card()?.comeback;
    if (!q) return null;
    if (q.status === 'DONE') return 'Complete! +' + q.points + ' pts';
    const step = q.steps.find((s) => s.state === 'TODAY');
    return step ? `Day ${step.day} of 3 · ${step.ask}` : null;
  });
  protected readonly gauntletLine = computed(() => homeLine(this.card()?.gauntlet ?? null));
  protected readonly visible = computed(() => !!this.gauntletLine() || !!this.dareText() || !!this.card()?.next || !!this.comebackLine());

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
