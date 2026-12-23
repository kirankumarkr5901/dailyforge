import { ChangeDetectionStrategy, Component, computed, inject, signal, viewChild } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Observable, firstValueFrom } from 'rxjs';
import { ChevronDown, LucideAngularModule, Swords, Trash2 } from 'lucide-angular';

import { GauntletApi, GauntletResult, GauntletStatus } from '../../../core/adventure/gauntlet.api';
import { PointsStore } from '../../../core/points/points.store';
import { runAction } from '../../../core/points/run-action';
import { DfButtonComponent } from '../../../shared/ui/df-button/df-button.component';
import { DfCardComponent } from '../../../shared/ui/df-card/df-card.component';
import { DfSheetComponent } from '../../../shared/ui/df-sheet/df-sheet.component';
import { ToastService } from '../../../shared/ui/df-toast/toast.service';
import { GauntletTimerComponent } from './gauntlet-timer.component';
import { foldedHint, resultLine, scoreText, tally, trialLine } from './gauntlet.text';

/**
 * The Gauntlet (owner design 2026-12-23): a sealed, hard challenge on surprise days. One
 * folded line the rest of the time; it unfolds itself while there's something to answer.
 */
@Component({
  selector: 'df-gauntlet-card',
  imports: [FormsModule, LucideAngularModule, DfButtonComponent, DfCardComponent, DfSheetComponent, GauntletTimerComponent],
  template: `
    @if (status(); as s) {
      <df-card [class.gc--live]="live()">
        <button type="button" class="gc__head" [attr.aria-expanded]="open()" aria-controls="gc-body" (click)="toggled.set(!open())">
          <lucide-icon class="adv__icon" [img]="icons.Swords" [size]="20" aria-hidden="true" />
          <span class="gc__name">The Gauntlet</span>
          <span class="gc__hint">{{ live() ? 'Open today' : hint() }}</span>
          <lucide-icon class="gc__chev" [class.gc__chev--up]="open()" [img]="icons.ChevronDown" [size]="18" aria-hidden="true" />
        </button>

        @if (open()) {
          <div id="gc-body" class="gc__body">
            @if (s.card; as card) {
              @if (!card.opened) {
                <p class="gc__title">Something hard is in here.</p>
                <p class="adv__muted">Could be reps, a skill you avoid, or nothing to do with the gym. It's gone at midnight.</p>
                <div class="adv__actions">
                  <button dfButton type="button" variant="primary" [loading]="busy()" (click)="act('open')">Break the seal</button>
                </div>
              } @else if (card.status !== 'TRIAL' && card.challenge; as c) {
                @if (c.kind === 'HABIT') { <p class="adv__muted">Try a new habit for 7 days</p> }
                <p class="gc__title">{{ c.title }}</p>
                <p class="adv__muted">{{ c.how }}</p>
                @switch (card.status) {
                  @case ('DEALT') {
                    @if (card.best !== null) { <p class="adv__muted">Your best: {{ text(card.best, c.score) }}</p> }
                    @if (c.kind === 'HABIT') {
                      <p class="adv__muted">Accept, and it's on your Habits page for a week. Do it on 6 of the 7 days for {{ s.points }} pts, then keep it or drop it.</p>
                    }
                    <div class="adv__actions">
                      @if (c.kind === 'HABIT') {
                        <button dfButton type="button" variant="primary" [loading]="busy()" (click)="act('habit/accept', 'It is on your Habits page.')">Accept</button>
                      } @else if (tomorrow()) {
                        <p class="adv__muted gc__wait">Come back tomorrow and mark it done.</p>
                      } @else if (c.minutes > 0) {
                        <button dfButton type="button" variant="primary" [disabled]="busy()" (click)="timer()?.open()">Face it</button>
                      } @else {
                        <button dfButton type="button" variant="primary" [loading]="busy()" (click)="finish(null)">I did it</button>
                      }
                      @if (card.canSwap) {
                        <button dfButton type="button" variant="ghost" [disabled]="busy()" (click)="act('swap')">Swap once</button>
                      }
                      <button dfButton type="button" variant="ghost" [disabled]="busy()" (click)="act('dodge')">Dodge</button>
                    </div>
                    @if (c.minutes > 0) {
                      <df-gauntlet-timer [card]="card" [saving]="busy()" (finished)="finish($event)" />
                    }
                  }
                  @case ('DONE') {
                    <p class="gc__done">
                      {{ card.score === null ? 'Done. That took something.' : result(card.score, card.best, c.score) }}
                      @if (card.beatBest) { New best! }
                    </p>
                  }
                  @case ('DODGED') { <p class="adv__muted">Dodged. It will be back.</p> }
                  @case ('KEPT') { <p class="gc__done">Kept. It's one of your habits now.</p> }
                  @case ('DROPPED') { <p class="adv__muted">Dropped. No harm done.</p> }
                }
              }
            }

            @if (s.trial; as t) {
              <div class="gc__part">
                <p class="adv__muted">On trial</p>
                <p class="gc__title">{{ t.name }}</p>
                <p class="adv__muted">{{ trialText(t) }}</p>
                <div class="adv__actions">
                  @if (t.over) {
                    <button dfButton type="button" variant="primary" [loading]="busy()" (click)="decide(true)">Keep it</button>
                  }
                  <button dfButton type="button" variant="ghost" [disabled]="busy()" (click)="decide(false)">{{ t.over ? 'Drop it' : 'Drop it early' }}</button>
                </div>
              </div>
            }

            @if (!s.card && !s.trial) {
              <p class="adv__muted">Closed. It opens on one or two surprise days a week.</p>
            }
            <div class="gc__foot">
              <span class="adv__muted">{{ tallyText() }}</span>
              <button type="button" class="adv__link" (click)="managing.set(true)">Scores and your own</button>
            </div>
          </div>
        }
      </df-card>

      <df-sheet [open]="managing()" (openChange)="managing.set($event)" heading="The Gauntlet">
        <p class="adv__muted">Finishing pays {{ s.points }} pts, and beating your best {{ s.bestPoints }} more. Dodging costs nothing.</p>
        @if (s.bests.length > 0) {
          <p class="adv__label">Your bests</p>
          <ul class="adv__list gc__list">
            @for (b of s.bests; track b.title) {
              <li class="gc__row"><span>{{ b.title }}</span><strong>{{ text(b.score, b.unit) }}</strong></li>
            }
          </ul>
        }
        <label class="adv__label" for="gc-new">Add your own challenge</label>
        <div class="gc__add">
          <input id="gc-new" class="adv__field" maxlength="160" placeholder="e.g. Swim 20 lengths without stopping"
                 [ngModel]="draft()" (ngModelChange)="draft.set($event)" (keydown.enter)="add()" />
          <button dfButton type="button" variant="secondary" [disabled]="busy() || draft().trim().length < 3" (click)="add()">Add</button>
        </div>
        @if (s.own.length > 0) {
          <ul class="adv__list gc__list">
            @for (o of s.own; track o.id) {
              <li class="gc__row">
                <span>{{ o.text }}</span>
                <button type="button" class="adv__icon-btn" [attr.aria-label]="'Delete challenge: ' + o.text" [disabled]="busy()" (click)="remove(o.id)">
                  <lucide-icon [img]="icons.Trash2" [size]="16" aria-hidden="true" />
                </button>
              </li>
            }
          </ul>
        }
        <p class="adv__muted gc__note">About once a month the card is a small habit to try. Google Gemini suggests it from your habit names and a few
          counts, like workout days. Your journal is never sent.</p>
      </df-sheet>
    }
  `,
  styles: `
    @use '../adventure-shared';
    .gc--live { border: 1px solid var(--heat-2); }
    .gc__head { display: flex; gap: var(--space-2); align-items: center; width: 100%; min-height: 44px; margin: calc(-1 * var(--space-2)) 0;
      padding: 0; border: 0; background: transparent; color: var(--ink); font: inherit; text-align: left; cursor: pointer; }
    .gc__head:focus-visible { outline: 2px solid var(--focus); outline-offset: 2px; }
    .gc__name { flex: 1; font-size: var(--text-lg); font-weight: 700; white-space: nowrap; }
    .gc__hint { color: var(--ink-muted); font-size: var(--text-sm); text-align: right; }
    .gc__chev { flex: none; color: var(--ink-faint); transition: transform 0.2s ease; }
    .gc__chev--up { transform: rotate(180deg); }
    .gc__body { display: grid; gap: var(--space-2); margin-top: var(--space-4); }
    .gc__title { margin: 0; font-size: var(--text-lg); font-weight: 700; line-height: 1.3; }
    .gc__done { margin: 0; font-weight: 600; }
    .gc__wait { align-self: center; }
    .gc__part { display: grid; gap: var(--space-1); }
    .gc__foot { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: 0 var(--space-3);
      margin-top: var(--space-2); border-top: 1px solid var(--line); padding-top: var(--space-1); }
    .gc__add { display: flex; gap: var(--space-2); }
    .gc__list { gap: 0; }
    .gc__row { display: flex; align-items: center; justify-content: space-between; gap: var(--space-3); min-height: 44px;
      border-bottom: 1px solid var(--line); }
    .gc__note { margin-top: var(--space-4); }
    @media (prefers-reduced-motion: reduce) { .gc__chev { transition: none; } }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GauntletCardComponent {
  private readonly api = inject(GauntletApi);
  private readonly toasts = inject(ToastService);
  private readonly points = inject(PointsStore);

  protected readonly icons = { ChevronDown, Swords, Trash2 };
  protected readonly status = signal<GauntletStatus | null>(null);
  protected readonly busy = signal(false);
  protected readonly managing = signal(false);
  protected readonly draft = signal('');
  /** What the user last chose; null follows whether there's something to answer. */
  protected readonly toggled = signal<boolean | null>(null);
  protected readonly timer = viewChild(GauntletTimerComponent);

  protected readonly live = computed(() => this.status()?.card?.status === 'DEALT');
  protected readonly open = computed(() => this.toggled() ?? (this.live() || !!this.status()?.trial?.over));
  protected readonly hint = computed(() => foldedHint(this.status()!));
  protected readonly tallyText = computed(() => tally(this.status()!.faced, this.status()!.dodged));
  /** Dealt today for tomorrow. */
  protected readonly tomorrow = computed(() => {
    const card = this.status()?.card;
    return !!card && !card.doable;
  });

  protected readonly text = scoreText;
  protected readonly result = resultLine;
  protected readonly trialText = trialLine;

  constructor() {
    void this.load();
  }

  protected act(what: 'open' | 'swap' | 'dodge' | 'habit/accept', done: string | null = null): Promise<boolean> {
    return this.run(this.api.act(what), done);
  }

  protected async finish(score: number | null): Promise<void> {
    this.toggled.set(true); // keep the result in view
    // The clock closes first: showing the new state takes it off the page.
    await this.run(this.api.finish(score), 'Faced it.', () => this.timer()?.done());
  }

  protected decide(keep: boolean): Promise<boolean> {
    return this.run(this.api.decide(keep), keep ? "It's a habit now." : 'Dropped.');
  }

  protected async add(): Promise<void> {
    const text = this.draft().trim();
    if (text.length >= 3 && (await this.run(this.api.addOwn(text), 'Added to the mix.'))) {
      this.draft.set('');
    }
  }

  protected remove(id: string): Promise<boolean> {
    return this.run(this.api.deleteOwn(id), null);
  }

  /** Runs one action, then shows the state it returned (or reads it again). */
  private async run(work: Observable<unknown>, done: string | null, before?: () => void): Promise<boolean> {
    if (this.busy()) return false;
    this.busy.set(true);
    let next: GauntletStatus | null = null;
    const ok = await runAction(this.toasts, this.points, async () => {
      const r = (await firstValueFrom(work)) as GauntletStatus | GauntletResult | null;
      if (r && 'status' in r) next = r.status;
      else if (r && 'faced' in r) next = r;
      return r;
    }, done, "Couldn't do that. Try again.");
    if (ok) before?.();
    if (next) this.status.set(next);
    else await this.load();
    this.busy.set(false);
    return ok;
  }

  private async load(): Promise<void> {
    try {
      this.status.set(await firstValueFrom(this.api.status()));
    } catch {
      // The rest of the page still works; an earlier state stays up.
    }
  }
}
