import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  signal,
} from '@angular/core';
import { FormsModule } from '@angular/forms';
import { firstValueFrom } from 'rxjs';

import { errorMessage } from '../../../core/http/server-message';
import { JournalApi, JournalWeek } from '../../../core/journal/journal.api';
import { LogicalDate, plusDays } from '../../../core/time/logical-date';
import { CollapseToggleComponent } from '../../../shared/ui/df-collapsible/collapse-toggle.component';
import { ToastService } from '../../../shared/ui/df-toast/toast.service';
import { MoodFlameComponent } from '../mood-flame/mood-flame.component';

/**
 * "Your week, in a page" (Sunday and Monday): the week's flames, a few lines worth
 * remembering, its wins, and one focus for the week ahead. Nothing to write.
 */
@Component({
  selector: 'df-journal-week',
  imports: [FormsModule, CollapseToggleComponent, MoodFlameComponent],
  template: `
    <section class="jw" aria-labelledby="jw-title">
      <div class="jm__head">
        <h2 class="jm__title" id="jw-title">Your week, in a page</h2>
        <df-collapse-toggle />
      </div>
      @if (week(); as w) {
        @if (w.pages === 0) {
          <p class="jm__muted">No pages that week yet. Tonight’s page is a good start.</p>
        } @else {
          <div class="jw__flames">
            @for (d of w.days; track d.date) {
              <div class="jw__day">
                @if (d.mood) {
                  <df-mood-flame [level]="d.mood" [size]="30" />
                } @else {
                  <span class="jw__none" aria-hidden="true"></span>
                }
                <span class="jm__muted">{{ d.label }}</span>
              </div>
            }
          </div>
          @if (w.moodLine) {
            <p class="jw__line">{{ w.moodLine }}</p>
          }
          @for (l of w.lines; track l) {
            <p class="jw__line">{{ l }}</p>
          }
          @if (w.wins.length) {
            <p class="jw__line">Wins: {{ winsText() }}</p>
          }
          @if (w.lastFocus) {
            <p class="jw__line">
              This week’s focus, “{{ w.lastFocus }}”: {{ w.lastFocusResult ?? 'answer on Sunday’s page' }}.
            </p>
          }
        }
        <h3 class="jw__ask">One thing for next week?</h3>
        <div class="jw__options">
          @for (o of w.focusOptions; track o) {
            <button
              type="button"
              class="jw__option"
              [class.jw__option--on]="w.focus === o"
              [attr.aria-pressed]="w.focus === o"
              (click)="pick(o)"
            >
              {{ o }}
            </button>
          }
        </div>
        <form class="jw__own" (submit)="$event.preventDefault(); pick(own())">
          <label class="jm__muted" for="jw-own">Or your own</label>
          <input
            id="jw-own"
            class="jw__input"
            maxlength="120"
            name="own"
            [ngModel]="own()"
            (ngModelChange)="own.set($event)"
            placeholder="e.g. Stretch every night"
          />
        </form>
        @if (w.focus) {
          <p class="jm__muted">Next Sunday’s page asks how “{{ w.focus }}” went.</p>
        }
      }
    </section>
  `,
  styleUrl: './journal-book.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class JournalWeekComponent {
  private readonly api = inject(JournalApi);
  private readonly toasts = inject(ToastService);

  /** Any day of the week to show; on a Monday, pass Sunday to see the week just gone. */
  readonly date = input.required<LogicalDate>();

  protected readonly week = signal<JournalWeek | null>(null);
  protected readonly own = signal('');
  protected readonly winsText = computed(() => (this.week()?.wins ?? []).map((w) => w.win).join(' · '));

  constructor() {
    effect(() => {
      const d = this.date();
      void this.load(d);
    });
  }

  private async load(date: LogicalDate): Promise<void> {
    try {
      this.week.set(await firstValueFrom(this.api.week(date)));
    } catch {
      this.week.set(null);
    }
  }

  protected async pick(focus: string): Promise<void> {
    const w = this.week();
    const text = focus.trim();
    if (!w || !text) return;
    const next = plusDays(w.weekStart, 7);
    const value = w.focus === text ? '' : text;
    try {
      await firstValueFrom(this.api.setFocus(next, value));
      this.week.set({ ...w, focus: value || null });
      this.own.set('');
    } catch (e) {
      this.toasts.show(errorMessage(e, 'That did not save. Try again.'), { tone: 'penalty' });
    }
  }
}
