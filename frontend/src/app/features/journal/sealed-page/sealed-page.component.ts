import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { LogicalDate, formatLong } from '../../../core/time/logical-date';

/**
 * A sealed page as paper: its stamp, date, words and sticker. Shown right after sealing
 * and whenever the day is opened again.
 */
@Component({
  selector: 'df-sealed-page',
  template: `
    <article class="sp">
      <span class="sp__stamp">{{ page() ? 'Page ' + page() + ' sealed' : 'Sealed' }}</span>
      <span class="sp__date">{{ long() }}</span>
      <p class="sp__words">{{ note() || 'No words on this page.' }}</p>
      @if (win()) {
        <p class="sp__win">Win: {{ win() }}</p>
      }
      @if (sticker()) {
        <p class="sp__sticker">
          <svg width="28" height="28" viewBox="0 0 24 24" aria-hidden="true">
            <circle cx="12" cy="12" r="11" class="sp__badge" />
            <path d="M12 5.5l1.9 4 4.4.5-3.3 3 .9 4.4L12 15.2l-3.9 2.2.9-4.4-3.3-3 4.4-.5z" class="sp__star" />
          </svg>
          <span>Sticker: <strong>{{ sticker() }}</strong></span>
        </p>
      }
    </article>
  `,
  styles: `
    :host { display: block; }
    .sp {
      position: relative; display: flex; flex-direction: column; gap: var(--space-2);
      margin-top: var(--space-3); padding: var(--space-5) var(--space-4) var(--space-4) var(--space-6);
      border-radius: 6px var(--radius-card) var(--radius-card) 6px; background: #f1ece3; color: #1d2126;
      box-shadow: inset 3px 0 0 color-mix(in oklab, var(--heat-3) 55%, transparent);
    }
    .sp__stamp {
      position: absolute; top: -14px; right: var(--space-3); padding: 2px var(--space-2);
      border: 2px solid #b32d12; border-radius: 8px; background: #f1ece3; color: #b32d12;
      font-family: var(--font-display); font-size: var(--text-xs); font-weight: 800;
      letter-spacing: 0.06em; text-transform: uppercase; transform: rotate(6deg);
    }
    .sp__date { color: #5d6670; font-size: var(--text-xs); letter-spacing: 0.06em; text-transform: uppercase; }
    .sp__words { margin: 0; font-style: italic; line-height: 1.55; white-space: pre-line; }
    .sp__win { margin: 0; font-weight: 600; }
    .sp__sticker { display: flex; align-items: center; gap: var(--space-2); margin: 0; font-size: var(--text-sm); }
    .sp__badge { fill: #b32d12; }
    .sp__star { fill: #ffc24a; }
    @media (prefers-reduced-motion: no-preference) {
      .sp__stamp { animation: sp-stamp 360ms ease-out; }
      @keyframes sp-stamp { from { opacity: 0; transform: rotate(6deg) scale(1.8); } }
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SealedPageComponent {
  readonly date = input.required<LogicalDate>();
  readonly note = input('');
  readonly win = input('');
  readonly sticker = input<string | null>(null);
  /** The page number, when known (right after sealing). */
  readonly page = input<number | null>(null);

  protected readonly long = computed(() => formatLong(this.date()));
}
