import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

/** A flame drawn for a mood level: bigger and brighter as the level rises. Decorative. */
@Component({
  selector: 'df-mood-flame',
  template: `
    <svg
      [attr.width]="px()"
      [attr.height]="px()"
      viewBox="0 0 24 28"
      aria-hidden="true"
      [attr.data-level]="level()"
    >
      <path
        class="mf__outer"
        d="M12 1c1.5 5 8 7.5 8 15a8 8 0 0 1-16 0c0-4 2.5-6.5 4-9 0 2.5 1.2 4 2.8 4C10.5 7 10 4 12 1z"
      />
      <path
        class="mf__core"
        d="M12 13c.8 2.5 4 3.8 4 7.5a4 4 0 0 1-8 0c0-2 1.2-3.2 2-4.5 0 1.2.6 2 1.4 2 0-1.5-.4-3 .6-5z"
      />
    </svg>
  `,
  styles: `
    :host { display: inline-flex; line-height: 0; }
    svg[data-level='1'] .mf__outer { fill: var(--ink-faint); }
    svg[data-level='1'] .mf__core { fill: var(--line-strong); }
    svg[data-level='2'] .mf__outer { fill: var(--heat-4); }
    svg[data-level='2'] .mf__core { fill: var(--heat-3); }
    svg[data-level='3'] .mf__outer { fill: var(--heat-3); }
    svg[data-level='3'] .mf__core { fill: var(--heat-2); }
    svg[data-level='4'] .mf__outer { fill: var(--heat-2); }
    svg[data-level='4'] .mf__core { fill: var(--heat-1); }
    svg[data-level='5'] .mf__outer { fill: var(--heat-1); }
    svg[data-level='5'] .mf__core { fill: #fff1c9; }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class MoodFlameComponent {
  readonly level = input.required<number>();
  /** Size at level 5; lower levels draw smaller. */
  readonly size = input(40);
  /** Same size whatever the level (for small marks). */
  readonly fixed = input(false);

  protected readonly px = computed(() =>
    this.fixed() ? this.size() : Math.round(this.size() * (0.6 + 0.1 * this.level())),
  );
}
