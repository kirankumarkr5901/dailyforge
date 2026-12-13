import { ChangeDetectionStrategy, Component, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';

import { JournalApi, JournalWin } from '../../../core/journal/journal.api';
import { formatLong } from '../../../core/time/logical-date';
import { DfButtonComponent } from '../../../shared/ui/df-button/df-button.component';
import { CollapseToggleComponent } from '../../../shared/ui/df-collapsible/collapse-toggle.component';

/** Every win picked on a page drops in here; pull one out on a low day. */
@Component({
  selector: 'df-wins-jar',
  imports: [DfButtonComponent, CollapseToggleComponent],
  template: `
    <section class="wj" aria-labelledby="wj-title">
      <div class="jm__head">
        <h2 class="jm__title" id="wj-title">Wins jar · {{ wins().length }}</h2>
        <df-collapse-toggle />
      </div>
      @if (shown(); as w) {
        <blockquote class="wj__win">
          <p>{{ w.win }}</p>
          <cite>{{ long(w.date) }}</cite>
        </blockquote>
      } @else {
        <p class="jm__muted">
          {{
            wins().length
              ? 'Pull one out when you need a reminder of what you can do.'
              : 'Every win you pick on tonight’s page goes in here.'
          }}
        </p>
      }
      @if (wins().length) {
        <button dfButton type="button" variant="secondary" (click)="pull()">Pull out a win</button>
      }
    </section>
  `,
  styleUrl: './journal-book.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class WinsJarComponent {
  private readonly api = inject(JournalApi);

  protected readonly wins = signal<JournalWin[]>([]);
  protected readonly shown = signal<JournalWin | null>(null);

  constructor() {
    void this.load();
  }

  private async load(): Promise<void> {
    try {
      this.wins.set(await firstValueFrom(this.api.wins()));
    } catch {
      this.wins.set([]);
    }
  }

  /** A random win, never the same one twice in a row. */
  protected pull(): void {
    const all = this.wins();
    if (!all.length) return;
    const others = all.length > 1 ? all.filter((w) => w !== this.shown()) : all;
    this.shown.set(others[Math.floor(Math.random() * others.length)]);
  }

  protected long(date: string): string {
    return formatLong(date as never);
  }
}
