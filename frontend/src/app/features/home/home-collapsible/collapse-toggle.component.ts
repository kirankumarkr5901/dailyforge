import { ChangeDetectionStrategy, Component, inject } from '@angular/core';
import { ChevronUp, LucideAngularModule } from 'lucide-angular';

import { HomeCollapsibleComponent } from './home-collapsible.component';

/**
 * The "hide for today" button a read-once card puts in its title row. It renders only when
 * the card sits inside a `df-home-collapsible`, so the same card stays plain elsewhere.
 */
@Component({
  selector: 'df-collapse-toggle',
  imports: [LucideAngularModule],
  template: `
    @if (host) {
      <button
        type="button"
        class="ct"
        aria-expanded="true"
        [attr.aria-label]="'Hide ' + host.label() + ' for today'"
        (click)="host.setCollapsed(true)"
      >
        <lucide-icon [img]="icon" [size]="18" aria-hidden="true" />
      </button>
    }
  `,
  styles: `
    /* A 40px target that doesn't push the title row taller than its text. */
    :host { display: inline-flex; flex: none; margin: -10px -10px -10px auto; }
    .ct {
      display: grid; place-items: center; width: 40px; height: 40px; padding: 0; border: 0;
      border-radius: var(--radius-control); background: none; color: var(--ink-faint); cursor: pointer;
    }
    .ct:hover { color: var(--ink-muted); }
    .ct:focus-visible { outline: 2px solid var(--focus); outline-offset: -4px; }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CollapseToggleComponent {
  protected readonly host = inject(HomeCollapsibleComponent, { optional: true });
  protected readonly icon = ChevronUp;
}
