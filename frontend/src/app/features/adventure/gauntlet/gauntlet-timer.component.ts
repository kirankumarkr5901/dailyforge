import { DOCUMENT } from '@angular/common';
import { ChangeDetectionStrategy, Component, DestroyRef, ElementRef, computed, inject, input, output, signal, viewChild } from '@angular/core';
import { FormsModule } from '@angular/forms';

import { GauntletCard } from '../../../core/adventure/gauntlet.api';
import { DfButtonComponent } from '../../../shared/ui/df-button/df-button.component';
import { Run, add, hold, msLeft, readRun, saveRun, startRun, togglePause } from './gauntlet-run';
import { clock, parseScore, resultLine, scoreText } from './gauntlet.text';

/**
 * The full-screen clock for a timed challenge (owner decision 2026-12-23): one big button,
 * tapped after each round or set. For a hold, the button starts and stops a stopwatch and
 * the longest one counts. The score can be corrected before it's saved.
 */
@Component({
  selector: 'df-gauntlet-timer',
  imports: [FormsModule, DfButtonComponent],
  template: `
    <dialog #dialog class="gt" aria-labelledby="gt-title" (close)="onClosed()">
      @if (card().challenge; as c) {
        <div class="gt__in">
          <header>
            <h2 class="gt__title" id="gt-title">{{ c.title }}</h2>
            <p class="gt__how">{{ c.how }}</p>
          </header>

          @if (ended()) {
            <div class="gt__mid">
              <p class="gt__how">Time. How did it go?</p>
              <label class="gt__label" for="gt-score">{{ scoreLabel() }}</label>
              <input id="gt-score" class="gt__score" inputmode="numeric" maxlength="4" [ngModel]="typed()" (ngModelChange)="typed.set($event)" />
              <p class="gt__how">{{ preview() }}</p>
            </div>
            <div class="gt__foot">
              <button dfButton type="button" variant="primary" [loading]="saving()" [disabled]="score() === null" (click)="save()">Save score</button>
              <button dfButton type="button" variant="ghost" (click)="close()">Close</button>
            </div>
          } @else if (run(); as r) {
            <p class="gt__clock" role="timer" [class.gt__clock--low]="left() <= 60">{{ time() }}</p>
            <button type="button" class="gt__tap" [class.gt__tap--on]="holdFrom() !== null" [disabled]="r.pausedLeft !== null" (click)="tap()">
              <span class="gt__count">{{ bigNumber() }}</span>
              <span>{{ tapLabel() }}</span>
            </button>
            <p class="gt__how gt__center">{{ card().best === null ? 'First time. Set the mark.' : 'Your best: ' + text(card().best!) }}</p>
            <div class="gt__foot">
              <button dfButton type="button" variant="secondary" (click)="pause()">{{ r.pausedLeft === null ? 'Pause' : 'Resume' }}</button>
              @if (c.score !== 'SECONDS') {
                <button dfButton type="button" variant="ghost" [disabled]="r.count === 0" (click)="undo()">Undo</button>
              }
              <button dfButton type="button" variant="ghost" (click)="end()">Finish now</button>
            </div>
          } @else {
            <div class="gt__mid"><p class="gt__clock">{{ c.minutes }}:00</p></div>
            <div class="gt__foot">
              <button dfButton type="button" variant="primary" (click)="start()">Start the clock</button>
              <button dfButton type="button" variant="ghost" (click)="close()">Not yet</button>
            </div>
          }
        </div>
      }
    </dialog>
  `,
  styles: `
    .gt { width: 100vw; max-width: none; height: 100dvh; max-height: none; margin: 0; padding: 0; border: 0;
      background: var(--surface); color: var(--ink); }
    .gt__in { display: flex; flex-direction: column; gap: var(--space-4); box-sizing: border-box; max-width: 480px; min-height: 100%;
      margin: 0 auto; padding: calc(var(--space-5) + env(safe-area-inset-top)) var(--space-4) calc(var(--space-5) + env(safe-area-inset-bottom)); }
    .gt__title { margin: 0 0 var(--space-1); font-size: var(--text-xl); }
    .gt__how { margin: 0; color: var(--ink-muted); }
    .gt__center { text-align: center; }
    .gt__clock { margin: 0; font-size: 4.5rem; font-weight: 800; font-variant-numeric: tabular-nums; line-height: 1; text-align: center; }
    .gt__clock--low { color: var(--heat-ink-2); }
    .gt__mid { display: grid; flex: 1; align-content: center; gap: var(--space-3); text-align: center; }
    .gt__tap { display: grid; flex: 1; place-content: center; gap: var(--space-2); min-height: 200px; border: 3px solid var(--heat-2);
      border-radius: 28px; background: var(--surface-raised); color: var(--ink); font: inherit; font-weight: 600; text-align: center;
      cursor: pointer; touch-action: manipulation; user-select: none; -webkit-user-select: none; }
    .gt__tap:active, .gt__tap--on { background: var(--surface-sunken); }
    .gt__tap:disabled { opacity: 0.5; }
    .gt__tap:focus-visible { outline: 3px solid var(--focus); outline-offset: 3px; }
    .gt__count { font-size: 6rem; font-weight: 800; font-variant-numeric: tabular-nums; line-height: 1; }
    .gt__label { font-weight: 600; }
    .gt__score { width: 6ch; margin: 0 auto; padding: var(--space-2); border: 1px solid var(--line); border-radius: 12px;
      background: var(--surface-sunken); color: var(--ink); font: inherit; font-size: 3rem; font-weight: 800; text-align: center; }
    .gt__score:focus-visible { outline: 2px solid var(--focus); outline-offset: 2px; }
    .gt__foot { display: flex; flex-wrap: wrap; justify-content: center; gap: var(--space-2); }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GauntletTimerComponent {
  readonly card = input.required<GauntletCard>();
  readonly saving = input(false);
  readonly finished = output<number>();

  private readonly document = inject(DOCUMENT);
  private readonly storage = this.document.defaultView?.localStorage ?? null;
  private readonly dialog = viewChild.required<ElementRef<HTMLDialogElement>>('dialog');

  protected readonly run = signal<Run | null>(null);
  protected readonly now = signal(Date.now());
  protected readonly ended = signal(false);
  protected readonly typed = signal('');
  /** When the current hold began. */
  protected readonly holdFrom = signal<number | null>(null);

  private timer: ReturnType<typeof setInterval> | null = null;
  private wakeLock: WakeLockSentinel | null = null;
  private audio: AudioContext | null = null;

  protected readonly left = computed(() => {
    const r = this.run();
    return r ? msLeft(r, this.now()) / 1000 : 0;
  });
  protected readonly time = computed(() => clock(this.left()));
  protected readonly bigNumber = computed(() => {
    const from = this.holdFrom();
    return from === null ? (this.run()?.count ?? 0) : Math.floor(Math.max(0, this.now() - from) / 1000);
  });
  protected readonly tapLabel = computed(() => {
    const c = this.card().challenge!;
    if (this.run()?.pausedLeft != null) return 'Paused';
    if (c.score === 'SECONDS') return this.holdFrom() === null ? 'seconds, longest hold. Tap to start one' : 'Tap when you come down';
    if (c.kind === 'SKILL') return 'reps, best set. Tap for each rep of a new best';
    return c.score === 'ROUNDS' ? 'rounds. Tap after each one' : c.tap === 1 ? 'reps. Tap after each one' : `reps. Tap after every ${c.tap}`;
  });
  protected readonly score = computed(() => parseScore(this.typed()));
  protected readonly preview = computed(() => {
    const s = this.score();
    return s === null ? 'Enter a whole number.' : resultLine(s, this.card().best, this.card().challenge!.score);
  });

  constructor() {
    const onVisible = () => {
      if (this.document.visibilityState === 'visible' && this.timer) void this.keepAwake();
    };
    this.document.addEventListener('visibilitychange', onVisible);
    inject(DestroyRef).onDestroy(() => {
      this.document.removeEventListener('visibilitychange', onVisible);
      this.stop();
    });
  }

  /** Opens the clock, carrying on with this card's run if one was left. */
  open(): void {
    const saved = readRun(this.storage, this.id());
    this.ended.set(false);
    this.holdFrom.set(null);
    this.run.set(saved);
    this.dialog().nativeElement.showModal();
    if (saved) this.tick(true);
  }

  close(): void {
    this.dialog().nativeElement.close();
  }

  /** The score was saved: nothing to carry on with. */
  done(): void {
    this.run.set(null);
    saveRun(this.storage, null);
    this.close();
  }

  protected start(): void {
    this.set(startRun(this.id(), this.card().challenge!.minutes, Date.now()));
    this.tick(true);
  }

  protected tap(): void {
    const c = this.card().challenge!;
    if (c.score !== 'SECONDS') {
      this.set(add(this.run()!, c.tap));
    } else if (this.holdFrom() === null) {
      this.now.set(Date.now());
      this.holdFrom.set(Date.now());
    } else {
      this.endHold();
    }
    navigator.vibrate?.(30);
  }

  protected undo(): void {
    this.set(add(this.run()!, -this.card().challenge!.tap));
  }

  protected pause(): void {
    this.endHold();
    this.set(togglePause(this.run()!, Date.now()));
    this.now.set(Date.now());
  }

  protected end(): void {
    this.endHold();
    this.stop();
    const count = this.run()?.count ?? 0;
    this.typed.set(count > 0 ? String(count) : '');
    this.ended.set(true);
  }

  protected save(): void {
    const s = this.score();
    if (s !== null) this.finished.emit(s);
  }

  protected onClosed(): void {
    this.endHold();
    this.stop();
  }

  protected scoreLabel(): string {
    const c = this.card().challenge!;
    if (c.score === 'SECONDS') return 'Longest hold, in seconds';
    return c.score === 'ROUNDS' ? 'Full rounds' : c.kind === 'SKILL' ? 'Best set, in reps' : 'Total reps';
  }

  protected text(n: number): string {
    return scoreText(n, this.card().challenge!.score);
  }

  private id(): string {
    return `${this.card().onDate}:${this.card().challenge?.key}`;
  }

  private set(run: Run): void {
    this.run.set(run);
    saveRun(this.storage, run);
  }

  private endHold(): void {
    const from = this.holdFrom();
    const r = this.run();
    if (from === null || !r) return;
    // A hold still going when the clock ran out stops there.
    this.set(hold(r, (Math.min(Date.now(), r.endsAt) - from) / 1000));
    this.holdFrom.set(null);
  }

  private tick(begin = false): void {
    if (begin) {
      this.stop();
      this.timer = setInterval(() => this.tick(), 250);
      void this.keepAwake();
    }
    this.now.set(Date.now());
    const r = this.run();
    if (r && msLeft(r, this.now()) <= 0) {
      this.end();
      if (!begin) this.beep();
    }
  }

  private stop(): void {
    if (this.timer) clearInterval(this.timer);
    this.timer = null;
    this.wakeLock?.release().catch(() => undefined);
    this.wakeLock = null;
  }

  private async keepAwake(): Promise<void> {
    if (this.wakeLock || !('wakeLock' in navigator)) return;
    try {
      const lock = await navigator.wakeLock.request('screen');
      if (!this.timer) {
        void lock.release();
        return;
      }
      this.wakeLock = lock;
      lock.addEventListener('release', () => {
        if (this.wakeLock === lock) this.wakeLock = null;
      });
    } catch {
      // Refused (battery saver): the clock still counts.
    }
  }

  private beep(): void {
    navigator.vibrate?.([200, 100, 200]);
    try {
      this.audio ??= new AudioContext();
      const osc = this.audio.createOscillator();
      const gain = this.audio.createGain();
      osc.frequency.value = 880;
      osc.connect(gain);
      gain.connect(this.audio.destination);
      gain.gain.setValueAtTime(0.2, this.audio.currentTime);
      gain.gain.exponentialRampToValueAtTime(0.001, this.audio.currentTime + 0.8);
      osc.start();
      osc.stop(this.audio.currentTime + 0.8);
    } catch {
      // No audio: the screen still changes.
    }
  }
}
