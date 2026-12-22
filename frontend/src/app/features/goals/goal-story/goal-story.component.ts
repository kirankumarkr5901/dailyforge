import { ChangeDetectionStrategy, Component, ElementRef, HostListener, computed, effect, input, output, signal, viewChild } from '@angular/core';
import { LucideAngularModule, X } from 'lucide-angular';

import { MISS_REASONS, goalStory } from '../../../core/goal/goal-story';
import { Goal, GoalMissReason } from '../../../core/goal/goal.types';

export interface GoalStoryEnd {
  goal: Goal;
  reason: GoalMissReason | null;
  /** Open the form with the suggested next goal. */
  setNext: boolean;
}

/**
 * How a goal ended, full screen like the monthly Wrapped: tap the right side for the next
 * card, the left for the one before. Shown once by itself, then from History.
 */
@Component({
  selector: 'df-goal-story',
  imports: [LucideAngularModule],
  template: `
    @if (goal(); as g) {
      <div class="story" role="dialog" aria-modal="true" [attr.aria-label]="'How it went: ' + g.title">
        <div class="story__bars" aria-hidden="true">
          @for (c of cards(); track c.key; let i = $index) {
            <span class="story__bar"><span class="story__bar-fill" [class.story__bar-fill--done]="i <= index()"></span></span>
          }
        </div>
        <div class="story__top">
          <span class="story__title">{{ g.status === 'COMPLETED' ? 'Goal finished' : 'Goal ended' }}</span>
          <button #close type="button" class="story__close" aria-label="Close" (click)="end(false)">
            <lucide-icon [img]="closeIcon" [size]="22" aria-hidden="true" />
          </button>
        </div>

        @if (card(); as c) {
          <div class="story__card" [attr.data-step]="(index() % 4) + 1" aria-live="polite" (click)="onTap($event)">
            <p class="story__eyebrow">{{ c.eyebrow }}</p>
            <p class="story__headline">{{ c.headline }}</p>
            @if (c.detail) {
              <p class="story__detail">{{ c.detail }}</p>
            }
            @if (c.key === 'reason') {
              <div class="story__choices">
                @for (r of reasons; track r.value) {
                  <button
                    type="button"
                    class="story__choice"
                    [class.story__choice--on]="reason() === r.value"
                    [attr.aria-pressed]="reason() === r.value"
                    (click)="pick(r.value, $event)"
                  >
                    {{ r.label }}
                  </button>
                }
              </div>
            }
            @if (c.key === 'next') {
              @if (reason() === 'INJURY') {
                <p class="story__detail">Recover first. There's no hurry.</p>
              }
              <div class="story__choices">
                @if (canSet()) {
                  <button type="button" class="story__choice story__choice--on" (click)="end(true, $event)">Set this goal</button>
                }
                <button type="button" class="story__choice" (click)="end(false, $event)">{{ canSet() ? 'Not now' : 'Done' }}</button>
              </div>
              @if (!canSet()) {
                <p class="story__detail">To set it, turn on "Enable edit" in Settings.</p>
              }
            }
            <p class="story__hint">{{ index() + 1 }} of {{ cards().length }}{{ last() ? '' : ' · Tap for next' }}</p>
          </div>
        }
      </div>
    }
  `,
  styleUrls: ['../../../shared/wrapped-story/wrapped-story.component.scss', './goal-story.component.scss'],
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GoalStoryComponent {
  readonly goal = input<Goal | null>(null);
  /** Whether a new goal can be made now (editing is on). */
  readonly canSet = input(false);
  readonly ended = output<GoalStoryEnd>();

  protected readonly closeIcon = X;
  protected readonly reasons = MISS_REASONS;
  protected readonly index = signal(0);
  protected readonly reason = signal<GoalMissReason | null>(null);
  protected readonly cards = computed(() => {
    const goal = this.goal();
    return goal ? goalStory(goal) : [];
  });
  protected readonly card = computed(() => this.cards()[this.index()] ?? null);
  protected readonly last = computed(() => this.index() >= this.cards().length - 1);

  private readonly closeButton = viewChild<ElementRef<HTMLButtonElement>>('close');

  constructor() {
    effect(() => {
      const goal = this.goal();
      this.index.set(0);
      this.reason.set(goal?.missReason ?? null);
      if (goal) queueMicrotask(() => this.closeButton()?.nativeElement.focus());
    });
  }

  protected onTap(event: MouseEvent): void {
    const card = event.currentTarget as HTMLElement;
    const x = event.clientX - card.getBoundingClientRect().left;
    this.step(x < card.clientWidth / 3 ? -1 : 1);
  }

  protected pick(reason: GoalMissReason, event: Event): void {
    event.stopPropagation();
    this.reason.set(reason);
    this.step(1);
  }

  protected end(setNext: boolean, event?: Event): void {
    event?.stopPropagation();
    const goal = this.goal();
    if (goal) this.ended.emit({ goal, reason: this.reason(), setNext });
  }

  /** Stops at either end: the last card closes by its buttons, so a stray tap never skips the offer. */
  private step(by: number): void {
    this.index.update((i) => Math.max(0, Math.min(this.cards().length - 1, i + by)));
  }

  @HostListener('document:keydown', ['$event'])
  protected onKey(event: KeyboardEvent): void {
    if (!this.goal()) return;
    if (event.key === 'Escape') this.end(false);
    else if (event.key === 'ArrowRight') this.step(1);
    else if (event.key === 'ArrowLeft') this.step(-1);
  }
}
