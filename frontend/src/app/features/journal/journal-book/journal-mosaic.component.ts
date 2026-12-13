import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { ChevronLeft, ChevronRight, LucideAngularModule } from 'lucide-angular';
import { firstValueFrom } from 'rxjs';

import { JournalApi, JournalMonthDay } from '../../../core/journal/journal.api';
import { LogicalDate, compare, formatLong, plusMonths } from '../../../core/time/logical-date';
import { CollapseToggleComponent } from '../../../shared/ui/df-collapsible/collapse-toggle.component';
import { MOODS, moodName } from '../mood-flame/mood';

interface Tile {
  date: LogicalDate | null;
  day: number;
  mood: number | null;
  sticker: boolean;
  written: boolean;
  future: boolean;
}

/** A month of nights as tiles coloured by mood; tap one to read its line. */
@Component({
  selector: 'df-journal-mosaic',
  imports: [LucideAngularModule, CollapseToggleComponent],
  template: `
    <section class="jm" aria-labelledby="jm-title">
      <div class="jm__head">
        <h2 class="jm__title" id="jm-title">Mood mosaic</h2>
        <df-collapse-toggle />
      </div>
      <div class="jm__month">
        <button type="button" class="jm__nav" aria-label="Previous month" (click)="shift(-1)">
          <lucide-icon [img]="prev" [size]="18" aria-hidden="true" />
        </button>
        <span class="jm__label">{{ monthLabel() }} · {{ written() }} page{{ written() === 1 ? '' : 's' }}</span>
        <button
          type="button"
          class="jm__nav"
          aria-label="Next month"
          [disabled]="isThisMonth()"
          (click)="shift(1)"
        >
          <lucide-icon [img]="next" [size]="18" aria-hidden="true" />
        </button>
      </div>
      <div class="jm__grid">
        @for (h of heads; track $index) {
          <span class="jm__dow" aria-hidden="true">{{ h }}</span>
        }
        @for (t of tiles(); track $index) {
          @if (t.date) {
            <button
              type="button"
              class="jm__tile"
              [attr.data-mood]="t.mood ?? 0"
              [class.jm__tile--blank]="!t.written"
              [class.jm__tile--on]="t.date === selected()"
              [disabled]="t.future"
              [attr.aria-label]="tileLabel(t)"
              (click)="selected.set(t.date)"
            >
              {{ t.day }}
              @if (t.sticker) {
                <span class="jm__dot" aria-hidden="true"></span>
              }
            </button>
          } @else {
            <span aria-hidden="true"></span>
          }
        }
      </div>
      <p class="jm__legend">
        @for (m of moods; track m.level) {
          <span><i [attr.data-mood]="m.level"></i>{{ m.name }}</span>
        }
      </p>
      @if (picked(); as p) {
        <div class="jm__line">
          <span class="jm__muted">{{ long(p.date) }} · {{ moodLabel(p.mood) }}</span>
          <p class="jm__text">{{ p.preview || 'No words that night.' }}</p>
          <button type="button" class="jm__open" (click)="open.emit(p.date)">Open this page</button>
        </div>
      }
    </section>
  `,
  styleUrl: './journal-book.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class JournalMosaicComponent {
  private readonly api = inject(JournalApi);

  readonly today = input.required<LogicalDate>();
  readonly open = output<LogicalDate>();

  protected readonly moods = MOODS;
  protected readonly prev = ChevronLeft;
  protected readonly next = ChevronRight;
  protected readonly heads = ['M', 'T', 'W', 'T', 'F', 'S', 'S'];

  /** First of the month shown. */
  protected readonly month = signal<LogicalDate | null>(null);
  protected readonly days = signal<JournalMonthDay[]>([]);
  protected readonly selected = signal<LogicalDate | null>(null);

  protected readonly isThisMonth = computed(() => this.month() === firstOf(this.today()));
  protected readonly written = computed(() => this.days().length);
  protected readonly monthLabel = computed(() => {
    const m = this.month();
    if (!m) return '';
    return new Date(`${m}T12:00:00`).toLocaleDateString('en-GB', { month: 'long', year: 'numeric' });
  });

  protected readonly tiles = computed<Tile[]>(() => {
    const m = this.month();
    if (!m) return [];
    const byDate = new Map(this.days().map((d) => [d.date, d]));
    const [y, mo] = m.split('-').map(Number);
    const count = new Date(y, mo, 0).getDate();
    const lead = (new Date(y, mo - 1, 1).getDay() + 6) % 7; // Monday first
    const tiles: Tile[] = Array.from({ length: lead }, () => ({
      date: null,
      day: 0,
      mood: null,
      sticker: false,
      written: false,
      future: false,
    }));
    for (let d = 1; d <= count; d++) {
      const date = `${m.slice(0, 8)}${String(d).padStart(2, '0')}` as LogicalDate;
      const e = byDate.get(date);
      tiles.push({
        date,
        day: d,
        mood: e?.mood ?? null,
        sticker: !!e?.sticker,
        written: !!e,
        future: compare(date, this.today()) > 0,
      });
    }
    return tiles;
  });

  protected readonly picked = computed(() => {
    const s = this.selected();
    if (!s) return null;
    return this.days().find((d) => d.date === s) ?? { date: s, mood: null, sticker: null, preview: '' };
  });

  constructor() {
    effect(() => {
      const t = this.today();
      if (!this.month()) this.month.set(firstOf(t));
    });
    effect(() => {
      const m = this.month();
      if (m) void this.load(m);
    });
  }

  private async load(month: LogicalDate): Promise<void> {
    try {
      const days = await firstValueFrom(this.api.month(month.slice(0, 7)));
      if (this.month() === month) this.days.set(days);
    } catch {
      this.days.set([]);
    }
  }

  protected shift(by: number): void {
    const m = this.month();
    if (!m) return;
    this.selected.set(null);
    this.month.set(plusMonths(m, by));
  }

  protected tileLabel(t: Tile): string {
    return `${formatLong(t.date!)}${t.written ? `, ${moodName(t.mood)}` : ', no page'}${t.sticker ? ', sticker' : ''}`;
  }

  protected moodLabel(mood: number | null): string {
    return mood ? moodName(mood) : 'No mood';
  }

  protected long(date: LogicalDate): string {
    return formatLong(date);
  }
}

function firstOf(date: LogicalDate): LogicalDate {
  return `${date.slice(0, 8)}01` as LogicalDate;
}
