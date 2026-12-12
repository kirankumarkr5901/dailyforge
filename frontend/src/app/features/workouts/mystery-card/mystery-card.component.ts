import { ChangeDetectionStrategy, Component, effect, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { Check, Gift, LucideAngularModule, Timer } from 'lucide-angular';

import { AdventureApi } from '../../../core/adventure/adventure.api';
import { MysteryCard } from '../../../core/adventure/adventure.types';
import { SessionStore } from '../../../core/auth/session.store';
import { PointsStore } from '../../../core/points/points.store';
import { DfButtonComponent } from '../../../shared/ui/df-button/df-button.component';
import { DfCardComponent } from '../../../shared/ui/df-card/df-card.component';
import { CollapseToggleComponent } from '../../../shared/ui/df-collapsible/collapse-toggle.component';
import { DfCollapsibleComponent } from '../../../shared/ui/df-collapsible/df-collapsible.component';
import { ToastService } from '../../../shared/ui/df-toast/toast.service';
import { runAction } from '../../../core/points/run-action';

/**
 * Mystery workout (fun idea 17): a sealed card on gym days. Open it at the gym for a
 * 5-10 minute finisher; mark it done for points. It starts as a one-line nudge; tapping
 * it shows the card, which can be folded away again for the day.
 */
@Component({
  selector: 'df-mystery-card',
  imports: [LucideAngularModule, DfButtonComponent, DfCardComponent, DfCollapsibleComponent, CollapseToggleComponent],
  template: `
    @if (card(); as c) {
      @if (c.gymDay) {
        <df-collapsible key="mystery" [label]="nudgeLabel(c)" hint="Open" [today]="c.date" [defaultCollapsed]="true">
        <df-card class="mc" [class.mc--sealed]="!c.opened">
          @if (!c.opened) {
            <div class="mc__sealed">
              <lucide-icon class="mc__icon" [img]="icons.Gift" [size]="28" aria-hidden="true" />
              <div class="mc__text">
                <div class="mc__head">
                  <p class="mc__title">Mystery finisher</p>
                  <df-collapse-toggle />
                </div>
                <p class="mc__sub">Sealed until you're at the gym. Open it after your last set.</p>
              </div>
            </div>
            <button dfButton type="button" variant="primary" [fullWidth]="true" [loading]="busy()" (click)="open()">Open the card</button>
          } @else if (c.finisher; as f) {
            <div class="mc__head">
              <p class="mc__eyebrow">Mystery finisher</p>
              <df-collapse-toggle />
            </div>
            <p class="mc__title">{{ f.title }}</p>
            <p class="mc__how">{{ f.how }}</p>
            <p class="mc__time">
              <lucide-icon [img]="icons.Timer" [size]="14" aria-hidden="true" /> About {{ f.minutes }} min
            </p>
            @if (c.done) {
              <p class="mc__done"><lucide-icon [img]="icons.Check" [size]="16" aria-hidden="true" /> Done</p>
            } @else {
              <button dfButton type="button" variant="primary" [fullWidth]="true" [loading]="busy()" (click)="done()">
                Done it (+{{ c.points }} pts)
              </button>
            }
          }
        </df-card>
        </df-collapsible>
      }
    }
  `,
  styles: `
    :host { display: block; }
    .mc--sealed { background: linear-gradient(135deg, var(--heat-fill-2), transparent); border: 1px dashed var(--heat-2); }
    .mc__sealed { display: flex; gap: var(--space-3); align-items: center; margin-bottom: var(--space-3); }
    .mc__icon { flex: none; color: var(--heat-ink-2); }
    .mc__text { display: grid; flex: 1; gap: 2px; min-width: 0; }
    .mc__head { display: flex; align-items: center; gap: var(--space-2); }
    .mc__eyebrow { margin: 0; color: var(--heat-ink-2); font-size: var(--text-xs); font-weight: 700; letter-spacing: 0.08em;
      text-transform: uppercase; }
    .mc__title { margin: 0; font-size: var(--text-lg); font-weight: 700; }
    .mc__sub { margin: 0; color: var(--ink-muted); font-size: var(--text-sm); }
    .mc__how { margin: var(--space-2) 0 0; line-height: 1.5; }
    .mc__time { display: flex; gap: var(--space-1); align-items: center; margin: var(--space-2) 0 var(--space-3);
      color: var(--ink-muted); font-size: var(--text-sm); }
    .mc__done { display: flex; gap: var(--space-1); align-items: center; margin: 0; color: var(--heat-ink-2); font-weight: 600; }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class MysteryCardComponent {
  private readonly api = inject(AdventureApi);
  private readonly toasts = inject(ToastService);
  private readonly points = inject(PointsStore);
  private readonly session = inject(SessionStore);

  protected readonly icons = { Check, Gift, Timer };
  protected readonly card = signal<MysteryCard | null>(null);

  /** What the one-line nudge says, by how far today's finisher has got. */
  protected nudgeLabel(c: MysteryCard): string {
    if (c.done) return 'Mystery finisher done';
    if (c.opened && c.finisher) return `Mystery finisher: ${c.finisher.title}`;
    return 'Mystery finisher waiting';
  }
  protected readonly busy = signal(false);

  constructor() {
    effect(() => {
      if (this.session.isAuthenticated()) {
        void firstValueFrom(this.api.mystery()).then(
          (c) => this.card.set(c),
          () => this.card.set(null),
        );
      }
    });
  }

  protected async open(): Promise<void> {
    this.busy.set(true);
    try {
      this.card.set(await firstValueFrom(this.api.openMystery()));
    } catch {
      this.toasts.show("Couldn't open it. Try again.", { tone: 'penalty' });
    } finally {
      this.busy.set(false);
    }
  }

  protected async done(): Promise<void> {
    this.busy.set(true);
    if (await runAction(this.toasts, this.points, () => firstValueFrom(this.api.mysteryDone()), 'Finisher done!', "Couldn't save it.")) {
      this.card.update((c) => (c ? { ...c, done: true } : c));
    }
    this.busy.set(false);
  }
}
