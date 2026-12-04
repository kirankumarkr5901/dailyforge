import { ChangeDetectionStrategy, Component, input, model } from '@angular/core';
import { ChevronDown, LucideAngularModule } from 'lucide-angular';

let nextId = 0;

/**
 * A section that starts folded (owner request: less on screen until it's needed). The
 * heading is the button; a short summary stays visible while it's closed, so the key
 * number is still there at a glance. Opens again folded on the next visit.
 */
@Component({
  selector: 'df-disclosure',
  imports: [LucideAngularModule],
  template: `
    <h2 class="disclosure__heading">
      <button
        type="button"
        class="disclosure__toggle"
        [attr.aria-expanded]="open()"
        [attr.aria-controls]="bodyId"
        (click)="open.set(!open())"
      >
        <span class="disclosure__title">{{ heading() }}</span>
        @if (summary(); as s) {
          <span class="disclosure__summary">{{ s }}</span>
        }
        <lucide-icon
          class="disclosure__chevron"
          [class.disclosure__chevron--open]="open()"
          [img]="chevronIcon"
          [size]="18"
          aria-hidden="true"
        />
      </button>
    </h2>
    @if (open()) {
      <div class="disclosure__body" [id]="bodyId">
        <ng-content />
      </div>
    }
  `,
  styles: `
    :host {
      display: block;
      min-width: 0;
    }
    .disclosure__heading {
      margin: 0;
      font-size: var(--text-base);
    }
    .disclosure__toggle {
      display: flex;
      align-items: center;
      gap: var(--space-2);
      width: 100%;
      min-height: var(--tap-min);
      padding: 0;
      border: 0;
      background: none;
      color: var(--ink);
      font: inherit;
      font-weight: 600;
      text-align: left;
      cursor: pointer;
    }
    .disclosure__title {
      flex: none;
    }
    .disclosure__summary {
      flex: 1;
      min-width: 0;
      overflow: hidden;
      color: var(--ink-muted);
      font-size: var(--text-sm);
      font-weight: 400;
      text-align: right;
      text-overflow: ellipsis;
      white-space: nowrap;
    }
    .disclosure__chevron {
      flex: none;
      margin-left: auto;
      color: var(--ink-muted);
      transition: transform var(--duration-fast) var(--ease-out);
    }
    .disclosure__chevron--open {
      transform: rotate(180deg);
    }
    .disclosure__toggle:focus-visible {
      outline: 2px solid var(--focus);
      outline-offset: 2px;
      border-radius: 4px;
    }
    .disclosure__body {
      margin-top: var(--space-2);
    }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class DfDisclosureComponent {
  readonly heading = input.required<string>();
  /** Shown beside the heading, open or closed: "3 of 7 done". */
  readonly summary = input<string | null>(null);
  readonly open = model(false);

  protected readonly chevronIcon = ChevronDown;
  protected readonly bodyId = `df-disclosure-${nextId++}`;
}
