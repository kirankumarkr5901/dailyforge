import { ChangeDetectionStrategy, Component, computed, inject, input, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { firstValueFrom } from 'rxjs';
import { LucideAngularModule, MountainSnow, Trash2 } from 'lucide-angular';

import { AdventureApi } from '../../../core/adventure/adventure.api';
import { Climb, ExpeditionStatus, Mountain } from '../../../core/adventure/adventure.types';
import { PointsStore } from '../../../core/points/points.store';
import { LogicalDate, formatLong, plusDays } from '../../../core/time/logical-date';
import { DfButtonComponent } from '../../../shared/ui/df-button/df-button.component';
import { DfCardComponent } from '../../../shared/ui/df-card/df-card.component';
import { DfDisclosureComponent } from '../../../shared/ui/df-disclosure/df-disclosure.component';
import { DfSheetComponent } from '../../../shared/ui/df-sheet/df-sheet.component';
import { ToastService } from '../../../shared/ui/df-toast/toast.service';
import { runAction } from '../../../core/points/run-action';

/**
 * Expeditions (fun idea 14): climb a mountain's height. Incline treadmill walks count by
 * themselves; stairs and hikes are logged here. Base camps and the summit pay points.
 */
@Component({
  selector: 'df-expedition-section',
  imports: [FormsModule, LucideAngularModule, DfButtonComponent, DfCardComponent, DfDisclosureComponent, DfSheetComponent],
  template: `
    <section aria-labelledby="exp-title">
      <div class="adv__head">
        <h2 class="adv__title" id="exp-title">
          <lucide-icon class="adv__icon" [img]="icons.MountainSnow" [size]="20" aria-hidden="true" />
          Expedition
        </h2>
        @if (status().active) {
          <button dfButton type="button" variant="secondary" (click)="startLogging()">Log a climb</button>
        }
      </div>

      @if (status().active; as a) {
        <df-card>
          <div class="exp">
            <div class="exp__mountain" aria-hidden="true">
              <div class="exp__track">
                <div class="exp__climbed" [style.height.%]="a.percent"></div>
                @for (c of a.mountain.camps; track c.name) {
                  <span class="exp__camp" [class.exp__camp--reached]="a.climbed >= c.metres"
                        [style.bottom.%]="(c.metres / a.mountain.metres) * 100"></span>
                }
              </div>
            </div>
            <div class="exp__info">
              <p class="exp__name">{{ a.mountain.name }}</p>
              <p class="exp__metres">
                <strong>{{ a.climbed.toLocaleString() }} m</strong> of {{ a.mountain.metres.toLocaleString() }} m
              </p>
              <p class="adv__muted">Day {{ a.days }} · {{ a.percent }}%</p>
              <ul class="exp__camps">
                @for (c of a.mountain.camps; track c.name) {
                  <li [class.exp__camps-item--reached]="a.climbed >= c.metres">
                    {{ c.name }} <span class="adv__muted">{{ c.metres.toLocaleString() }} m</span>
                  </li>
                }
                <li [class.exp__camps-item--reached]="a.climbed >= a.mountain.metres">
                  Summit <span class="adv__muted">{{ a.mountain.metres.toLocaleString() }} m</span>
                </li>
              </ul>
              @if (a.nextCamp; as next) {
                <p class="exp__next">{{ (next.metres - a.climbed).toLocaleString() }} m to {{ next.name }}</p>
              } @else {
                <p class="exp__next">{{ (a.mountain.metres - a.climbed).toLocaleString() }} m to the summit</p>
              }
            </div>
          </div>
          <p class="adv__muted exp__how">
            Incline treadmill walks count {{ status().metresPerMinute }} m a minute by themselves.
            Log stairs or a hike with the button above.
          </p>
          <div class="adv__actions">
            <button type="button" class="adv__link" (click)="abandon()">Leave this expedition</button>
          </div>
        </df-card>
      } @else {
        <p class="adv__muted exp__pick-intro">Pick a mountain and climb its height, one incline walk or stair session at a time.</p>
        <ul class="adv__list">
          @for (m of status().mountains; track m.key) {
            <li>
              <df-card>
                <div class="exp__pick">
                  <div>
                    <p class="exp__name">{{ m.name }} <span class="adv__muted">{{ m.metres.toLocaleString() }} m</span></p>
                    <p class="adv__muted">{{ m.blurb }}</p>
                    @if (summits(m.key) > 0) {
                      <p class="exp__summited">Summited {{ summits(m.key) === 1 ? 'once' : summits(m.key) + ' times' }}</p>
                    }
                  </div>
                  <button dfButton type="button" variant="secondary" [loading]="busy() === m.key" (click)="start(m)">Start</button>
                </div>
              </df-card>
            </li>
          }
        </ul>
      }

      @if (status().recentClimbs.length > 0) {
        <df-disclosure heading="Climbs you logged" [summary]="status().recentClimbs.length + ''">
        <ul class="exp__log">
          @for (c of status().recentClimbs; track c.id) {
            <li>
              <span>{{ date(c.on) }} · {{ c.metres }} m{{ c.note ? ' · ' + c.note : '' }}</span>
              <button type="button" class="adv__icon-btn" [attr.aria-label]="'Delete climb of ' + c.metres + ' m'" (click)="removeClimb(c)">
                <lucide-icon [img]="icons.Trash2" [size]="16" aria-hidden="true" />
              </button>
            </li>
          }
        </ul>
        </df-disclosure>
      }
    </section>

    <df-sheet [open]="logging()" (openChange)="logging.set($event)" heading="Log a climb">
      <label class="adv__label" for="climb-m">Metres climbed</label>
      <input id="climb-m" class="adv__field" type="number" inputmode="numeric" min="1" max="5000"
             [ngModel]="metres()" (ngModelChange)="metres.set(+$event)" />
      <p class="adv__muted">One floor of stairs is about 3 m.</p>
      <label class="adv__label" for="climb-on">Day</label>
      <input id="climb-on" class="adv__field" type="date" [min]="minDay()" [max]="today()"
             [ngModel]="on()" (ngModelChange)="on.set($event)" />
      <label class="adv__label" for="climb-note">What was it? (optional)</label>
      <input id="climb-note" class="adv__field" maxlength="80" placeholder="e.g. Office stairs"
             [ngModel]="note()" (ngModelChange)="note.set($event)" />
      <div sheetActions class="exp__sheet-actions">
        <button dfButton type="button" variant="primary" [fullWidth]="true" [disabled]="!canLog()" [loading]="saving()" (click)="logClimb()">
          Add climb
        </button>
      </div>
    </df-sheet>
  `,
  styles: `
    @use '../adventure-shared';
    .exp { display: flex; gap: var(--space-4); }
    .exp__mountain { flex: none; width: 28px; }
    .exp__track { position: relative; overflow: visible; width: 12px; height: 100%; min-height: 180px; margin: 0 auto;
      border-radius: var(--radius-pill); background: var(--line); }
    .exp__climbed { position: absolute; bottom: 0; left: 0; width: 100%; border-radius: inherit;
      background: linear-gradient(to top, var(--heat-3), var(--heat-1)); transition: height 0.4s ease; }
    .exp__camp { position: absolute; left: 50%; width: 14px; height: 14px; border: 2px solid var(--line);
      border-radius: 50%; background: var(--surface, #fff); transform: translate(-50%, 50%); }
    .exp__camp--reached { border-color: var(--heat-3); background: var(--heat-2); }
    .exp__info { flex: 1; min-width: 0; }
    .exp__name { margin: 0; font-size: var(--text-lg); font-weight: 700; }
    .exp__metres { margin: var(--space-1) 0 0; }
    .exp__camps { display: grid; gap: var(--space-1); margin: var(--space-3) 0 0; padding: 0; list-style: none;
      font-size: var(--text-sm); color: var(--ink-muted); }
    .exp__camps-item--reached { color: var(--ink); font-weight: 600; text-decoration: line-through;
      text-decoration-color: var(--heat-2); }
    .exp__next { margin: var(--space-3) 0 0; font-weight: 600; }
    .exp__how { margin-top: var(--space-3); }
    .exp__pick-intro { margin-bottom: var(--space-3); }
    .exp__pick { display: flex; align-items: center; justify-content: space-between; gap: var(--space-3); }
    .exp__summited { margin: var(--space-1) 0 0; color: var(--heat-ink-2); font-size: var(--text-sm); font-weight: 600; }
    .exp__log { margin: 0; padding: 0; list-style: none; font-size: var(--text-sm); }
    .exp__log li { display: flex; align-items: center; justify-content: space-between; border-bottom: 1px solid var(--line); }
    .exp__sheet-actions { width: 100%; }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ExpeditionSectionComponent {
  private readonly api = inject(AdventureApi);
  private readonly toasts = inject(ToastService);
  private readonly points = inject(PointsStore);

  readonly status = input.required<ExpeditionStatus>();
  readonly today = input.required<LogicalDate>();
  readonly changed = output<void>();

  protected readonly icons = { MountainSnow, Trash2 };
  protected readonly busy = signal<string | null>(null);
  protected readonly logging = signal(false);
  protected readonly saving = signal(false);
  protected readonly metres = signal(30);
  protected readonly on = signal<LogicalDate>('');
  protected readonly note = signal('');
  protected readonly minDay = computed(() => plusDays(this.today(), -30));
  protected readonly canLog = computed(
    () => this.metres() >= 1 && this.metres() <= 5000 && !!this.on() && this.on() <= this.today() && this.on() >= this.minDay(),
  );

  protected date(d: LogicalDate): string {
    return formatLong(d);
  }

  protected summits(key: string): number {
    return this.status().finished.filter((f) => f.key === key).length;
  }

  protected async start(m: Mountain): Promise<void> {
    this.busy.set(m.key);
    if (await runAction(this.toasts, this.points, () => firstValueFrom(this.api.startExpedition(m.key)),
      `${m.name} expedition started.`, "Couldn't start it.")) {
      this.changed.emit();
    }
    this.busy.set(null);
  }

  protected async abandon(): Promise<void> {
    if (!confirm('Leave this expedition? Camps you reached keep their points, but the climb starts over if you begin again.')) return;
    if (await runAction(this.toasts, this.points, () => firstValueFrom(this.api.abandonExpedition()), 'Expedition left.', "Couldn't leave it.")) {
      this.changed.emit();
    }
  }

  protected startLogging(): void {
    this.metres.set(30);
    this.on.set(this.today());
    this.note.set('');
    this.logging.set(true);
  }

  protected async logClimb(): Promise<void> {
    this.saving.set(true);
    const ok = await runAction(this.toasts, this.points,
      () => firstValueFrom(this.api.logClimb(this.on(), this.metres(), this.note().trim())),
      `${this.metres()} m added.`, "Couldn't add the climb.");
    this.saving.set(false);
    if (ok) {
      this.logging.set(false);
      this.changed.emit();
    }
  }

  protected async removeClimb(c: Climb): Promise<void> {
    if (await runAction(this.toasts, this.points, () => firstValueFrom(this.api.deleteClimb(c.id)), null, "Couldn't delete it.")) {
      this.changed.emit();
    }
  }
}
