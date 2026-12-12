import { ChangeDetectionStrategy, Component, computed, inject, input, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { firstValueFrom } from 'rxjs';
import { CalendarClock, Check, LucideAngularModule, Plus, Trash2 } from 'lucide-angular';

import { AdventureApi } from '../../../core/adventure/adventure.api';
import { ADVENTURE_KINDS, Adventure, AdventureKind } from '../../../core/adventure/adventure.types';
import { PointsStore } from '../../../core/points/points.store';
import { LogicalDate, formatLong, plusDays } from '../../../core/time/logical-date';
import { DfButtonComponent } from '../../../shared/ui/df-button/df-button.component';
import { DfCardComponent } from '../../../shared/ui/df-card/df-card.component';
import { DfSheetComponent } from '../../../shared/ui/df-sheet/df-sheet.component';
import { ToastService } from '../../../shared/ui/df-toast/toast.service';
import { runAction } from '../../../core/points/run-action';

/**
 * Adventure planner (fun idea 11): real adventures with a countdown, a readiness score
 * from the last weeks of training, and the one thing to train next.
 */
@Component({
  selector: 'df-planner-section',
  imports: [FormsModule, LucideAngularModule, DfButtonComponent, DfCardComponent, DfSheetComponent],
  template: `
    <section aria-labelledby="planner-title">
      <div class="adv__head">
        <h2 class="adv__title" id="planner-title">
          <lucide-icon class="adv__icon" [img]="icons.CalendarClock" [size]="20" aria-hidden="true" />
          Adventures ahead
        </h2>
        <button dfButton type="button" variant="secondary" (click)="startAdding()">
          <lucide-icon [img]="icons.Plus" [size]="16" aria-hidden="true" />
          Plan one
        </button>
      </div>

      @if (upcoming().length === 0) {
        <df-card>
          <p class="adv__muted">A trek, a 10K, a climb up Nandi Hills: put a real date on it and see how ready you are.</p>
        </df-card>
      } @else {
        <ul class="adv__list">
          @for (a of upcoming(); track a.id) {
            <li>
              <df-card>
                <div class="plan__top">
                  <div>
                    <p class="plan__name">{{ a.name }}</p>
                    <p class="adv__muted">{{ kindLabel(a.kind) }} · {{ date(a.onDate) }}</p>
                  </div>
                  <div class="plan__count" [attr.aria-label]="countdown(a)">
                    <span class="plan__days">{{ a.daysToGo }}</span>
                    <span class="plan__days-label">{{ a.daysToGo === 1 ? 'day' : 'days' }}</span>
                  </div>
                </div>

                <div class="plan__ready">
                  <span>Readiness</span>
                  <strong>{{ a.readiness }}%</strong>
                </div>
                <div class="adv__bar" role="progressbar" aria-label="Readiness" [attr.aria-valuenow]="a.readiness"
                     aria-valuemin="0" aria-valuemax="100">
                  <div class="adv__fill" [style.width.%]="a.readiness"></div>
                </div>

                @if (a.trainNext) {
                  <p class="plan__next">{{ a.trainNext }}</p>
                }

                <ul class="plan__checks">
                  @for (c of a.checks; track c.measure) {
                    <li [class.plan__check--met]="c.met">
                      @if (c.met) {
                        <lucide-icon [img]="icons.Check" [size]="14" aria-label="Met" />
                      }
                      <span class="plan__check-label">{{ c.label }}</span>
                      <span class="plan__check-value">{{ num(c.current) }} / {{ num(c.goal) }} {{ c.unit }}</span>
                    </li>
                  }
                </ul>

                <div class="adv__actions plan__foot">
                  <button type="button" class="adv__icon-btn" [attr.aria-label]="'Delete ' + a.name" (click)="remove(a)">
                    <lucide-icon [img]="icons.Trash2" [size]="16" aria-hidden="true" />
                  </button>
                </div>
              </df-card>
            </li>
          }
        </ul>
      }

      @if (pastLine(); as line) {
        <p class="adv__muted plan__past">Done: {{ line }}</p>
      }
    </section>

    <df-sheet [open]="adding()" (openChange)="adding.set($event)" heading="Plan an adventure">
      <label class="adv__label" for="plan-name">What is it?</label>
      <input id="plan-name" class="adv__field" maxlength="80" placeholder="e.g. Kudremukh trek"
             [ngModel]="name()" (ngModelChange)="name.set($event)" />

      <p class="adv__label" id="plan-kind">Type</p>
      <div class="plan__kinds" role="radiogroup" aria-labelledby="plan-kind">
        @for (k of kinds; track k.value) {
          <button type="button" role="radio" class="plan__kind" [class.plan__kind--on]="kind() === k.value"
                  [attr.aria-checked]="kind() === k.value" (click)="kind.set(k.value)">{{ k.label }}</button>
        }
      </div>
      <p class="adv__muted">The type sets what readiness looks for: long runs for races, climbing and leg days for treks.</p>

      <label class="adv__label" for="plan-date">Date</label>
      <input id="plan-date" class="adv__field" type="date" [min]="today()" [max]="maxDate()"
             [ngModel]="onDate()" (ngModelChange)="onDate.set($event)" />

      <div sheetActions class="plan__sheet-actions">
        <button dfButton type="button" variant="primary" [fullWidth]="true" [disabled]="!canSave()" [loading]="saving()" (click)="save()">
          Add adventure
        </button>
      </div>
    </df-sheet>
  `,
  styles: `
    @use '../adventure-shared';
    .plan__top { display: flex; justify-content: space-between; gap: var(--space-3); margin-bottom: var(--space-3); }
    .plan__name { margin: 0; font-size: var(--text-lg); font-weight: 700; }
    .plan__count { display: grid; flex: none; place-items: center; min-width: 64px; padding: var(--space-2);
      border-radius: var(--radius-card); background: var(--heat-fill-2); color: var(--heat-ink-2); }
    .plan__days { font-size: var(--text-2xl); font-weight: 800; line-height: 1; }
    .plan__days-label { font-size: var(--text-xs); }
    .plan__ready { display: flex; justify-content: space-between; margin-bottom: var(--space-1); font-size: var(--text-sm); }
    .plan__next { margin: var(--space-3) 0 0; font-weight: 600; }
    .plan__checks { display: grid; gap: var(--space-1); margin: var(--space-3) 0 0; padding: 0; list-style: none;
      font-size: var(--text-sm); color: var(--ink-muted); }
    .plan__checks li { display: flex; gap: var(--space-2); align-items: center; }
    .plan__check-label { flex: 1; }
    .plan__check-value { font-variant-numeric: tabular-nums; }
    .plan__check--met { color: var(--ink); }
    .plan__foot { justify-content: flex-end; margin-top: var(--space-1); }
    .plan__past { margin-top: var(--space-3); }
    .plan__kinds { display: flex; flex-wrap: wrap; gap: var(--space-2); }
    .plan__kind { min-height: 44px; padding: 0 var(--space-3); border: 1px solid var(--line); border-radius: var(--radius-pill);
      background: transparent; color: var(--ink); font: inherit; font-size: var(--text-sm); cursor: pointer; }
    .plan__kind--on { border-color: var(--heat-2); background: var(--heat-fill-2); color: var(--heat-ink-2); font-weight: 600; }
    .plan__kind:focus-visible { outline: 2px solid var(--focus); outline-offset: 2px; }
    .plan__sheet-actions { width: 100%; }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PlannerSectionComponent {
  private readonly api = inject(AdventureApi);
  private readonly toasts = inject(ToastService);
  private readonly points = inject(PointsStore);

  readonly adventures = input<Adventure[]>([]);
  readonly today = input.required<LogicalDate>();
  readonly changed = output<void>();

  protected readonly icons = { CalendarClock, Check, Plus, Trash2 };
  protected readonly kinds = ADVENTURE_KINDS;
  protected readonly upcoming = computed(() => this.adventures().filter((a) => !a.past));
  protected readonly pastLine = computed(() =>
    this.adventures()
      .filter((a) => a.past)
      .slice(0, 5)
      .map((a) => `${a.name} (${formatLong(a.onDate)})`)
      .join(', '),
  );

  protected readonly adding = signal(false);
  protected readonly saving = signal(false);
  protected readonly name = signal('');
  protected readonly kind = signal<AdventureKind>('TREK');
  protected readonly onDate = signal<LogicalDate>('');
  protected readonly maxDate = computed(() => plusDays(this.today(), 730));
  protected readonly canSave = computed(
    () => this.name().trim().length > 0 && !!this.onDate() && this.onDate() >= this.today() && this.onDate() <= this.maxDate(),
  );

  protected kindLabel(k: AdventureKind): string {
    return this.kinds.find((x) => x.value === k)?.label ?? k;
  }

  protected date(d: LogicalDate): string {
    return formatLong(d);
  }

  protected countdown(a: Adventure): string {
    return a.daysToGo === 0 ? 'Today' : `${a.daysToGo} days to go`;
  }

  protected num(v: number): string {
    return v >= 1000 ? Math.round(v).toLocaleString() : String(Math.round(v * 10) / 10);
  }

  protected startAdding(): void {
    this.name.set('');
    this.kind.set('TREK');
    this.onDate.set(plusDays(this.today(), 56));
    this.adding.set(true);
  }

  protected async save(): Promise<void> {
    this.saving.set(true);
    const ok = await runAction(this.toasts, this.points,
      () => firstValueFrom(this.api.addAdventure(this.name().trim(), this.kind(), this.onDate())),
      'Adventure planned.', "Couldn't add it. Try again.");
    this.saving.set(false);
    if (ok) {
      this.adding.set(false);
      this.changed.emit();
    }
  }

  protected async remove(a: Adventure): Promise<void> {
    if (!confirm(`Delete ${a.name}?`)) return;
    if (await runAction(this.toasts, this.points, () => firstValueFrom(this.api.deleteAdventure(a.id)), null, "Couldn't delete it.")) {
      this.changed.emit();
    }
  }
}
