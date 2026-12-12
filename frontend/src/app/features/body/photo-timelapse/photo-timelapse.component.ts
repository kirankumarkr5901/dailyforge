import {
  ChangeDetectionStrategy,
  Component,
  OnDestroy,
  computed,
  effect,
  input,
  signal,
} from '@angular/core';
import { LucideAngularModule, Pause, Play } from 'lucide-angular';

import { TimelapsePhoto, monthlyFrames } from './monthly-frames';


const FRAME_MS = 500;
const SHORT_MONTHS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec'];

/**
 * Progress photo timelapse (fun idea 9): one photo a month, played at two a second,
 * with a slider to scrub and pause on any month. Dragging the slider pauses playback.
 */
@Component({
  selector: 'df-photo-timelapse',
  imports: [LucideAngularModule],
  template: `
    @if (frames().length > 0) {
      <figure class="tl">
        <div class="tl__stage">
          @for (f of frames(); track f.takenOn; let i = $index) {
            <img
              class="tl__img"
              [class.tl__img--on]="i === index()"
              [src]="f.url"
              [attr.alt]="i === index() ? 'Progress photo, ' + label(f) : ''"
            />
          }
          <figcaption class="tl__caption">{{ label(frames()[index()]) }}</figcaption>
        </div>
        <div class="tl__controls">
          <button
            type="button"
            class="tl__play"
            [attr.aria-label]="playing() ? 'Pause' : 'Play'"
            (click)="toggle()"
          >
            <lucide-icon [img]="playing() ? icons.Pause : icons.Play" [size]="20" aria-hidden="true" />
          </button>
          <input
            class="tl__slider"
            type="range"
            min="0"
            [max]="frames().length - 1"
            step="1"
            aria-label="Month"
            [attr.aria-valuetext]="label(frames()[index()])"
            [value]="index()"
            (input)="scrub($event)"
          />
        </div>
        <p class="tl__count">{{ index() + 1 }} of {{ frames().length }} months</p>
      </figure>
    }
  `,
  styles: `
    :host { display: block; }
    .tl { margin: 0; }
    .tl__stage {
      position: relative; overflow: hidden; aspect-ratio: 3 / 4; border-radius: var(--radius-card);
      background: var(--surface-sunken);
    }
    .tl__img {
      position: absolute; inset: 0; width: 100%; height: 100%; object-fit: cover;
      opacity: 0; transition: opacity 0.15s linear;
    }
    .tl__img--on { opacity: 1; }
    .tl__caption {
      position: absolute; left: var(--space-3); bottom: var(--space-3);
      padding: var(--space-1) var(--space-3); border-radius: var(--radius-pill);
      background: rgb(0 0 0 / 60%); color: #fff; font-weight: 600; font-size: var(--text-sm);
    }
    .tl__controls { display: flex; gap: var(--space-3); align-items: center; margin-top: var(--space-3); }
    .tl__play {
      display: grid; flex: none; place-items: center; width: 44px; height: 44px; border: 1px solid var(--line);
      border-radius: var(--radius-pill); background: transparent; color: var(--ink); cursor: pointer;
    }
    .tl__play:focus-visible, .tl__slider:focus-visible { outline: 2px solid var(--focus); outline-offset: 2px; }
    .tl__slider { flex: 1; min-height: 44px; accent-color: var(--heat-2); }
    .tl__count { margin: var(--space-1) 0 0; color: var(--ink-muted); font-size: var(--text-sm); text-align: center; }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class PhotoTimelapseComponent implements OnDestroy {
  readonly photos = input.required<readonly TimelapsePhoto[]>();

  protected readonly icons = { Pause, Play };
  protected readonly frames = computed(() => monthlyFrames(this.photos()));
  protected readonly index = signal(0);
  /** Starts playing, unless the phone asks for reduced motion. */
  protected readonly playing = signal(
    typeof matchMedia === 'undefined' || !matchMedia('(prefers-reduced-motion: reduce)').matches,
  );
  private timer: ReturnType<typeof setInterval> | null = null;

  constructor() {
    effect(() => {
      this.frames();
      this.index.set(0);
    });
    effect(() => {
      const playing = this.playing();
      const count = this.frames().length;
      this.stop();
      if (playing && count > 1) {
        this.timer = setInterval(() => this.index.update((i) => (i + 1) % count), FRAME_MS);
      }
    });
  }

  ngOnDestroy(): void {
    this.stop();
  }

  protected label(f: TimelapsePhoto): string {
    const [y, m] = f.takenOn.split('-').map(Number);
    return `${SHORT_MONTHS[m - 1]} ${y}`;
  }

  protected toggle(): void {
    this.playing.update((p) => !p);
  }

  protected scrub(event: Event): void {
    this.playing.set(false);
    this.index.set(Number((event.target as HTMLInputElement).value));
  }

  private stop(): void {
    if (this.timer) {
      clearInterval(this.timer);
      this.timer = null;
    }
  }
}
