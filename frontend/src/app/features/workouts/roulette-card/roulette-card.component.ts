import { ChangeDetectionStrategy, Component, effect, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { firstValueFrom } from 'rxjs';
import { Dices, LucideAngularModule, X } from 'lucide-angular';

import { SessionStore } from '../../../core/auth/session.store';
import { PlayApi } from '../../../core/play/play.api';
import { RouletteStatus } from '../../../core/play/play.types';
import { DfButtonComponent } from '../../../shared/ui/df-button/df-button.component';
import { DfCardComponent } from '../../../shared/ui/df-card/df-card.component';
import { DfInputComponent } from '../../../shared/ui/df-input/df-input.component';
import { ToastService } from '../../../shared/ui/df-toast/toast.service';

/**
 * Spare-day roulette (fun idea F4, owner decision 2026-12-12): on today's Spare day, spin
 * a wheel of five built-in ideas plus your own. One re-spin; the pick holds for the day.
 */
@Component({
  selector: 'df-roulette-card',
  imports: [FormsModule, LucideAngularModule, DfButtonComponent, DfCardComponent, DfInputComponent],
  template: `
    @if (status(); as s) {
      <df-card class="rc">
        <p class="rc__eyebrow">Spare-day roulette</p>
        @if (s.today; as t) {
          <p class="rc__title" [class.rc__title--spin]="spinning()">{{ spinning() ? rolling() : t.label }}</p>
          @if (t.how && !spinning()) {
            <p class="rc__how">{{ t.how }}</p>
          }
          @if (t.spinsLeft > 0) {
            <button dfButton type="button" variant="ghost" [loading]="busy()" (click)="spin()">
              Re-spin ({{ t.spinsLeft }} left)
            </button>
          }
        } @else {
          <p class="rc__sub">Not sure what to do today? Let the wheel pick.</p>
          @if (spinning()) {
            <p class="rc__title rc__title--spin">{{ rolling() }}</p>
          }
          <button dfButton type="button" variant="primary" [fullWidth]="true" [loading]="busy()" (click)="spin()">
            <lucide-icon [img]="icons.Dices" [size]="18" aria-hidden="true" /> Spin
          </button>
        }

        <details class="rc__options">
          <summary>On the wheel ({{ s.options.length }})</summary>
          <ul class="rc__list">
            @for (o of s.options; track o.id) {
              <li class="rc__item">
                <span>{{ o.label }}</span>
                @if (o.own) {
                  <button type="button" class="rc__remove" [attr.aria-label]="'Remove ' + o.label" (click)="remove(o.id)">
                    <lucide-icon [img]="icons.X" [size]="16" aria-hidden="true" />
                  </button>
                }
              </li>
            }
          </ul>
          <div class="rc__add">
            <df-input label="Add your own" placeholder="e.g. Swim 30 min" [ngModel]="draft()" (ngModelChange)="draft.set($event)" />
            <button dfButton type="button" variant="secondary" [disabled]="!draft().trim()" (click)="add()">Add</button>
          </div>
        </details>
      </df-card>
    }
  `,
  styles: `
    :host { display: block; }
    .rc { display: grid; gap: var(--space-2); }
    .rc__eyebrow { margin: 0; color: var(--heat-ink-2); font-size: var(--text-xs); font-weight: 700; letter-spacing: 0.08em;
      text-transform: uppercase; }
    .rc__title { margin: 0; font-size: var(--text-lg); font-weight: 700; }
    .rc__title--spin { color: var(--ink-muted); }
    .rc__sub, .rc__how { margin: 0; color: var(--ink-muted); line-height: 1.5; }
    .rc__options summary { cursor: pointer; color: var(--ink-muted); font-size: var(--text-sm); min-height: 44px;
      display: flex; align-items: center; }
    .rc__list { margin: 0; padding: 0; list-style: none; display: grid; gap: var(--space-1); }
    .rc__item { display: flex; justify-content: space-between; align-items: center; min-height: 36px; }
    .rc__remove { display: grid; place-items: center; width: 44px; height: 44px; border: 0; background: none;
      color: var(--ink-muted); cursor: pointer; }
    .rc__add { display: grid; grid-template-columns: 1fr auto; gap: var(--space-2); align-items: end; margin-top: var(--space-2); }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RouletteCardComponent {
  private readonly api = inject(PlayApi);
  private readonly toasts = inject(ToastService);
  private readonly session = inject(SessionStore);

  protected readonly icons = { Dices, X };
  protected readonly status = signal<RouletteStatus | null>(null);
  protected readonly busy = signal(false);
  protected readonly spinning = signal(false);
  protected readonly rolling = signal('');
  protected readonly draft = signal('');

  constructor() {
    effect(() => {
      if (this.session.isAuthenticated()) {
        void firstValueFrom(this.api.roulette()).then(
          (s) => this.status.set(s),
          () => this.status.set(null),
        );
      }
    });
  }

  protected async spin(): Promise<void> {
    this.busy.set(true);
    const request = firstValueFrom(this.api.spin());
    await this.animate();
    try {
      this.status.set(await request);
    } catch {
      this.toasts.show("Couldn't spin. Try again.", { tone: 'penalty' });
    } finally {
      this.spinning.set(false);
      this.busy.set(false);
    }
  }

  protected async add(): Promise<void> {
    const label = this.draft().trim();
    if (!label) return;
    try {
      this.status.set(await firstValueFrom(this.api.addOption(label)));
      this.draft.set('');
    } catch {
      this.toasts.show("Couldn't add it.", { tone: 'penalty' });
    }
  }

  protected async remove(id: string): Promise<void> {
    try {
      this.status.set(await firstValueFrom(this.api.deleteOption(id)));
    } catch {
      this.toasts.show("Couldn't remove it.", { tone: 'penalty' });
    }
  }

  /** A short flicker through the options, skipped when the phone asks for less motion. */
  private async animate(): Promise<void> {
    const labels = this.status()?.options.map((o) => o.label) ?? [];
    if (labels.length === 0 || window.matchMedia?.('(prefers-reduced-motion: reduce)').matches) return;
    this.spinning.set(true);
    for (let i = 0; i < 12; i++) {
      this.rolling.set(labels[Math.floor(Math.random() * labels.length)]);
      await new Promise((r) => setTimeout(r, 60 + i * 12));
    }
  }
}
