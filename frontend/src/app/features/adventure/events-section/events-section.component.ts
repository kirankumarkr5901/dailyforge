import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { Award, CalendarRange, LucideAngularModule } from 'lucide-angular';

import { EventStatus, LiveEvent } from '../../../core/adventure/adventure.types';
import { formatLong } from '../../../core/time/logical-date';
import { DfCardComponent } from '../../../shared/ui/df-card/df-card.component';

/** Seasonal events (fun idea 18): what's on now, what's coming, and the badges earned. */
@Component({
  selector: 'df-events-section',
  imports: [LucideAngularModule, DfCardComponent],
  template: `
    <section aria-labelledby="ev-title">
      <div class="adv__head">
        <h2 class="adv__title" id="ev-title">
          <lucide-icon class="adv__icon" [img]="icons.CalendarRange" [size]="20" aria-hidden="true" />
          Seasonal events
        </h2>
      </div>

      @if (status().live.length > 0) {
        <ul class="adv__list">
          @for (e of status().live; track e.key) {
            <li>
              <df-card [class.ev--done]="e.finished">
                <div class="ev__top">
                  <p class="ev__name">{{ e.name }}</p>
                  <span class="ev__left">{{ e.finished ? 'Finished' : daysLeft(e) }}</span>
                </div>
                <p class="adv__muted">{{ e.goal }} · {{ short(e.start) }} to {{ short(e.end) }}</p>
                <div class="ev__progress">
                  <span>{{ e.finished ? 'Badge earned: ' + e.badge : 'Badge: ' + e.badge }}</span>
                  <strong>{{ num(e.progress) }} / {{ num(e.target) }}</strong>
                </div>
                <div class="adv__bar" role="progressbar" [attr.aria-label]="e.goal" [attr.aria-valuenow]="e.progress"
                     aria-valuemin="0" [attr.aria-valuemax]="e.target">
                  <div class="adv__fill" [style.width.%]="pct(e)"></div>
                </div>
                @if (!e.finished) {
                  <p class="adv__muted ev__pay">Finish it for {{ status().points }} pts and the badge.</p>
                }
              </df-card>
            </li>
          }
        </ul>
      } @else {
        <df-card><p class="adv__muted">Nothing on right now.</p></df-card>
      }

      @if (status().upcoming.length > 0) {
        <p class="adv__label">Coming up</p>
        <ul class="ev__upcoming">
          @for (u of status().upcoming; track u.key) {
            <li><strong>{{ u.name }}</strong> <span class="adv__muted">from {{ short(u.start) }} · {{ u.goal }}</span></li>
          }
        </ul>
      }

      @if (status().badges.length > 0) {
        <p class="adv__label">Event badges</p>
        <ul class="ev__badges">
          @for (b of status().badges; track b.key + b.year) {
            <li class="ev__badge" [attr.aria-label]="b.badge + ', ' + b.name + ' ' + b.year">
              <lucide-icon class="ev__badge-icon" [img]="icons.Award" [size]="22" aria-hidden="true" />
              <span class="ev__badge-name">{{ b.badge }}</span>
              <span class="adv__muted">{{ b.year }}</span>
            </li>
          }
        </ul>
      }
    </section>
  `,
  styles: `
    @use '../adventure-shared';
    .ev--done { border: 1px solid var(--heat-2); }
    .ev__top { display: flex; align-items: baseline; justify-content: space-between; gap: var(--space-2); }
    .ev__name { margin: 0; font-size: var(--text-lg); font-weight: 700; }
    .ev__left { flex: none; color: var(--heat-ink-2); font-size: var(--text-sm); font-weight: 600; }
    .ev__progress { display: flex; justify-content: space-between; gap: var(--space-2); margin: var(--space-3) 0 var(--space-1);
      font-size: var(--text-sm); }
    .ev__pay { margin-top: var(--space-2); }
    .ev__upcoming { display: grid; gap: var(--space-2); margin: 0; padding: 0; list-style: none; }
    /* The name on its own line: Angular drops the space before the date, so inline they ran together. */
    .ev__upcoming strong { display: block; }
    .ev__badges { display: grid; grid-template-columns: repeat(auto-fill, minmax(96px, 1fr)); gap: var(--space-2);
      margin: 0; padding: 0; list-style: none; }
    .ev__badge { display: grid; justify-items: center; gap: 2px; padding: var(--space-3) var(--space-2);
      border-radius: var(--radius-card); background: var(--heat-fill-2); text-align: center; }
    .ev__badge-icon { color: var(--heat-ink-2); }
    .ev__badge-name { font-size: var(--text-sm); font-weight: 700; }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EventsSectionComponent {
  readonly status = input.required<EventStatus>();

  protected readonly icons = { Award, CalendarRange };

  protected short(d: string): string {
    return formatLong(d).replace(/ \d{4}$/, '');
  }

  protected daysLeft(e: LiveEvent): string {
    return e.daysLeft === 0 ? 'Last day' : `${e.daysLeft} days left`;
  }

  protected num(v: number): string {
    return v >= 1000 ? Math.round(v).toLocaleString() : String(Math.round(v * 10) / 10);
  }

  protected pct(e: LiveEvent): number {
    return Math.min(100, (e.progress / e.target) * 100);
  }
}
