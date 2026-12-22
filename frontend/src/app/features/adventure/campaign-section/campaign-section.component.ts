import { ChangeDetectionStrategy, Component, computed, inject, input, output, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { BookOpen, Check, Lock, LucideAngularModule } from 'lucide-angular';

import { AdventureApi } from '../../../core/adventure/adventure.api';
import { CampaignChapter, CampaignStatus, ChapterDetail } from '../../../core/adventure/adventure.types';
import { shortDate } from '../../../core/goal/goal-story';
import { PointsStore } from '../../../core/points/points.store';
import { formatLong } from '../../../core/time/logical-date';
import { DfButtonComponent } from '../../../shared/ui/df-button/df-button.component';
import { DfCardComponent } from '../../../shared/ui/df-card/df-card.component';
import { ToastService } from '../../../shared/ui/df-toast/toast.service';
import { runAction } from '../../../core/points/run-action';

/** Campaign mode (fun idea 15): "The Forge Road", eight chapters opened by real objectives. */
@Component({
  selector: 'df-campaign-section',
  imports: [LucideAngularModule, DfButtonComponent, DfCardComponent],
  template: `
    <section aria-labelledby="camp-title">
      <div class="adv__head">
        <h2 class="adv__title" id="camp-title">
          <lucide-icon class="adv__icon" [img]="icons.BookOpen" [size]="20" aria-hidden="true" />
          The Forge Road
        </h2>
        <span class="adv__muted">Season {{ status().season }}</span>
      </div>

      <df-card>
        @if (current(); as c) {
          <p class="camp__eyebrow">Chapter {{ c.number }} of {{ status().chapters.length }}</p>
          <p class="camp__chapter">{{ c.title }}</p>
          <p class="camp__story">{{ c.story }}</p>
          <div class="camp__goal">
            <span>{{ c.goal }}</span>
            <strong>{{ num(c.progress) }} / {{ c.target }}</strong>
          </div>
          <div class="adv__bar" role="progressbar" [attr.aria-label]="c.goal" [attr.aria-valuenow]="c.progress"
               aria-valuemin="0" [attr.aria-valuemax]="c.target">
            <div class="adv__fill" [style.width.%]="(c.progress / c.target) * 100"></div>
          </div>
          <p class="adv__muted camp__reward">Finishing it earns {{ status().chapterPoints }} pts and opens the next chapter tomorrow.</p>
        } @else {
          <p class="camp__chapter">Season {{ status().season }} complete</p>
          <p class="camp__story">The blade is forged. The road goes on, a little steeper each season.</p>
          <div class="adv__actions">
            <button dfButton type="button" variant="primary" [loading]="busy()" (click)="nextSeason()">
              Start season {{ status().season + 1 }}
            </button>
          </div>
        }

        <ol class="camp__path" aria-label="Chapters">
          @for (c of status().chapters; track c.number) {
            <li class="camp__step" [class.camp__step--done]="c.finishedOn" [class.camp__step--now]="c.current">
              <span class="camp__dot" aria-hidden="true">
                @if (c.finishedOn) {
                  <lucide-icon [img]="icons.Check" [size]="12" />
                } @else if (!c.current) {
                  <lucide-icon [img]="icons.Lock" [size]="10" />
                } @else {
                  {{ c.number }}
                }
              </span>
              @if (c.finishedOn) {
                <div class="camp__step-text">
                  <button type="button" class="camp__open" [attr.aria-expanded]="opened() === c.number" (click)="toggle(c.number)">
                    <span class="camp__step-title">{{ c.title }}</span>
                    <span class="adv__muted">Finished {{ date(c.finishedOn) }} · {{ opened() === c.number ? 'Hide' : 'What it took' }}</span>
                  </button>
                  @if (opened() === c.number) {
                    @if (detail(); as d) {
                      <div class="camp__detail">
                        <p class="camp__took">{{ d.summary }} in {{ d.days }} {{ d.days === 1 ? 'day' : 'days' }}</p>
                        <p class="adv__muted">{{ c.goal }}, from {{ short(d.from) }} to {{ short(d.to) }}</p>
                        <ul class="camp__lines">
                          @for (line of d.lines; track $index) {
                            <li><span class="camp__when">{{ c.objective === 'HABIT_STREAK' ? 'From ' : '' }}{{ short(line.date) }}</span> {{ line.text }}</li>
                          }
                        </ul>
                      </div>
                    } @else {
                      <p class="adv__muted">Loading…</p>
                    }
                  }
                </div>
              } @else {
                <span class="camp__step-text">
                  <span class="camp__step-title">{{ c.current ? c.title : 'Chapter ' + c.number }}</span>
                  <span class="adv__muted">{{ c.goal }}</span>
                </span>
              }
            </li>
          }
        </ol>
      </df-card>
    </section>
  `,
  styles: `
    @use '../adventure-shared';
    .camp__eyebrow { margin: 0; color: var(--heat-ink-2); font-size: var(--text-xs); font-weight: 700;
      letter-spacing: 0.08em; text-transform: uppercase; }
    .camp__chapter { margin: var(--space-1) 0 0; font-size: var(--text-xl); font-weight: 800; }
    .camp__story { margin: var(--space-2) 0 var(--space-3); font-style: italic; line-height: 1.5; }
    .camp__goal { display: flex; justify-content: space-between; margin-bottom: var(--space-1); font-size: var(--text-sm); }
    .camp__reward { margin-top: var(--space-2); }
    .camp__path { display: grid; gap: 0; margin: var(--space-4) 0 0; padding: 0; list-style: none; }
    .camp__step { position: relative; display: flex; gap: var(--space-3); padding-bottom: var(--space-3); }
    .camp__step:not(:last-child)::before { content: ''; position: absolute; top: 24px; bottom: 0; left: 11px;
      width: 2px; background: var(--line); }
    .camp__step--done:not(:last-child)::before { background: var(--heat-2); }
    .camp__dot { display: grid; flex: none; place-items: center; width: 24px; height: 24px; border: 2px solid var(--line);
      border-radius: 50%; color: var(--ink-faint); font-size: var(--text-xs); font-weight: 700; }
    .camp__step--done .camp__dot { border-color: var(--heat-2); background: var(--heat-2); color: #fff; }
    .camp__step--now .camp__dot { border-color: var(--heat-2); color: var(--heat-ink-2); }
    .camp__step-text { display: grid; gap: 2px; padding-top: 2px; }
    .camp__step-title { font-weight: 600; }
    .camp__step-text { flex: 1; min-width: 0; }
    .camp__open { display: grid; gap: 2px; width: 100%; min-height: var(--tap-min); padding: 0; border: 0; background: none;
      color: inherit; font: inherit; text-align: left; cursor: pointer; }
    .camp__open:focus-visible { outline: 2px solid var(--focus); outline-offset: 2px; border-radius: 4px; }
    .camp__detail { padding: var(--space-2) 0; }
    .camp__took { margin: 0; font-weight: 600; }
    .camp__lines { display: grid; gap: var(--space-1); margin: var(--space-2) 0 0; padding: 0; list-style: none;
      font-size: var(--text-sm); overflow-wrap: anywhere; }
    .camp__when { color: var(--ink-muted); margin-right: var(--space-2); }
    .camp__step:not(.camp__step--done):not(.camp__step--now) .camp__step-title { color: var(--ink-muted); }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CampaignSectionComponent {
  private readonly api = inject(AdventureApi);
  private readonly toasts = inject(ToastService);
  private readonly points = inject(PointsStore);

  readonly status = input.required<CampaignStatus>();
  readonly changed = output<void>();

  protected readonly icons = { BookOpen, Check, Lock };
  protected readonly busy = signal(false);
  protected readonly current = computed<CampaignChapter | null>(() => this.status().chapters.find((c) => c.current) ?? null);

  /** The finished chapter whose detail is open. */
  protected readonly opened = signal<number | null>(null);
  protected readonly detail = signal<ChapterDetail | null>(null);
  protected readonly short = shortDate;

  protected async toggle(number: number): Promise<void> {
    if (this.opened() === number) {
      this.opened.set(null);
      return;
    }
    this.opened.set(number);
    this.detail.set(null);
    try {
      const detail = await firstValueFrom(this.api.chapter(number));
      if (this.opened() === number) this.detail.set(detail);
    } catch {
      if (this.opened() === number) this.opened.set(null);
      this.toasts.show("Couldn't load that chapter. Try again.", { tone: 'penalty' });
    }
  }

  protected date(d: string): string {
    return formatLong(d);
  }

  protected num(v: number): string {
    return String(Math.round(v * 10) / 10);
  }

  protected async nextSeason(): Promise<void> {
    this.busy.set(true);
    if (await runAction(this.toasts, this.points, () => firstValueFrom(this.api.nextSeason()), 'A new season begins.', "Couldn't start it.")) {
      this.changed.emit();
    }
    this.busy.set(false);
  }
}
