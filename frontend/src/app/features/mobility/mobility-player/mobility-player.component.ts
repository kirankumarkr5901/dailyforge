import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { LucideAngularModule, Volume2, VolumeX } from 'lucide-angular';

import { MobilityApi, MobilityCompletion, MobilityFlow } from '../../../core/mobility/mobility.api';
import { DfButtonComponent } from '../../../shared/ui/df-button/df-button.component';
import { spokenName } from './spoken-name';

const VOICE_KEY = 'df.mobility.voice';
/** Seconds before the first move and between moves, to get into position (owner request). */
const SWITCH_SECONDS = 5;

/**
 * The guided flow player: one move at a time, a countdown, what to feel, and a beep at
 * each switch. Each move's name and cue are read out (owner request), so the screen can
 * stay on the floor; the voice can be muted and the choice is remembered. Timing comes from a deadline, not from counting ticks, so a throttled
 * background tab cannot stretch a 30-second hold into a minute. Playing the last move
 * to its end records the flow (and its points) for today.
 */
@Component({
  selector: 'df-mobility-player',
  imports: [DfButtonComponent, LucideAngularModule],
  templateUrl: './mobility-player.component.html',
  styleUrl: './mobility-player.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { '(document:keydown.escape)': 'close()' },
})
export class MobilityPlayerComponent {
  private readonly api = inject(MobilityApi);

  /** The flow to play; null keeps the player closed. */
  readonly flow = input<MobilityFlow | null>(null);
  readonly closed = output<void>();
  /** Emitted once the finished flow has been recorded, with what it paid. */
  readonly completed = output<MobilityCompletion>();

  protected readonly index = signal(0);
  protected readonly secondsLeft = signal(0);
  protected readonly paused = signal(false);
  /** The break between moves: time to switch sides or get into position (owner request). */
  protected readonly switching = signal(false);
  protected readonly finished = signal(false);
  protected readonly saveFailed = signal(false);
  /** Read each move out loud. Hidden where the browser can't speak. */
  protected readonly voiceOn = signal(readVoicePref());
  protected readonly canSpeak = typeof window !== 'undefined' && 'speechSynthesis' in window;
  protected readonly voiceIcon = Volume2;
  protected readonly mutedIcon = VolumeX;

  protected readonly move = computed(() => this.flow()?.moves[this.index()] ?? null);
  protected readonly next = computed(() => this.flow()?.moves[this.index() + 1] ?? null);
  protected readonly progress = computed(() => {
    const flow = this.flow();
    if (!flow) return 0;
    if (this.finished()) return 100;
    const before = flow.moves.slice(0, this.index()).reduce((a, m) => a + m.seconds, 0);
    const current = this.move()?.seconds ?? 0;
    const done = this.switching() ? 0 : current - this.secondsLeft();
    return ((before + done) / flow.totalSeconds) * 100;
  });

  private readonly pauseButton = viewChild<ElementRef<HTMLButtonElement>>('pauseButton');
  private endsAt = 0;
  private timer: ReturnType<typeof setInterval> | null = null;
  private audio: AudioContext | null = null;
  private lastFocus: HTMLElement | null = null;
  /** Keeps the screen on while a flow plays, so the phone doesn't lock mid-stretch. */
  private wakeLock: WakeLockSentinel | null = null;

  constructor() {
    effect(() => {
      const flow = this.flow();
      untracked(() => (flow ? this.start() : this.stop()));
    });
    // The browser drops the wake lock whenever the page is hidden; take it back on return.
    const onVisible = () => {
      if (document.visibilityState === 'visible' && this.flow() && !this.finished()) {
        void this.keepAwake();
      }
    };
    document.addEventListener('visibilitychange', onVisible);
    inject(DestroyRef).onDestroy(() => {
      document.removeEventListener('visibilitychange', onVisible);
      this.stop();
    });
  }

  private start(): void {
    this.lastFocus = document.activeElement as HTMLElement | null;
    this.finished.set(false);
    this.saveFailed.set(false);
    this.paused.set(false);
    // A "Get ready" countdown before the first move too, to get into position (owner
    // request); its end beeps and starts the move, like every switch.
    this.loadSwitch(0);
    void this.keepAwake();
    this.announce(0);
    this.stopTimer();
    this.timer = setInterval(() => this.tick(), 250);
    setTimeout(() => this.pauseButton()?.nativeElement.focus());
  }

  private stop(): void {
    this.stopTimer();
    this.letSleep();
    this.silence();
    this.lastFocus?.focus?.();
    this.lastFocus = null;
  }

  private stopTimer(): void {
    if (this.timer) clearInterval(this.timer);
    this.timer = null;
  }

  private load(i: number): void {
    const move = this.flow()!.moves[i];
    this.index.set(i);
    this.switching.set(false);
    this.secondsLeft.set(move.seconds);
    this.endsAt = Date.now() + move.seconds * 1000;
  }

  /** Shows the next move with a short countdown of its own, so there's time to switch. */
  private loadSwitch(i: number): void {
    this.index.set(i);
    this.switching.set(true);
    this.secondsLeft.set(SWITCH_SECONDS);
    this.endsAt = Date.now() + SWITCH_SECONDS * 1000;
  }

  private tick(): void {
    if (this.paused() || this.finished() || !this.flow()) return;
    const left = Math.max(0, Math.ceil((this.endsAt - Date.now()) / 1000));
    if (left !== this.secondsLeft()) {
      this.secondsLeft.set(left);
      if (left > 0 && left <= 3 && !this.switching()) this.beep(520, 0.08);
    }
    if (left === 0) {
      if (this.switching()) this.begin();
      else this.advance();
    }
  }

  /** A move's time is up: the switch break before the next one, or the end. */
  private advance(): void {
    const flow = this.flow()!;
    if (this.index() < flow.moves.length - 1) {
      this.beep(780, 0.2);
      this.loadSwitch(this.index() + 1);
      this.announce(400);
    } else {
      void this.finish();
    }
  }

  /** The switch break is over: the move's own countdown starts, marked by a beep. */
  private begin(): void {
    this.beep(660, 0.15);
    this.load(this.index());
  }

  private async finish(): Promise<void> {
    this.finished.set(true);
    this.stopTimer();
    this.letSleep();
    this.beep(990, 0.35);
    this.say('Flow done. Nice work.', 400);
    try {
      this.completed.emit(await firstValueFrom(this.api.complete(this.flow()!.code)));
    } catch {
      this.saveFailed.set(true);
    }
  }

  protected retrySave(): void {
    this.saveFailed.set(false);
    void this.finish();
  }

  protected togglePause(): void {
    if (this.finished()) return;
    if (this.paused()) {
      // Resume where it stopped: the deadline moves by however long the pause lasted.
      this.endsAt = Date.now() + this.secondsLeft() * 1000;
    }
    this.paused.update((p) => !p);
    if (this.paused()) this.silence();
    else this.announce(0);
  }

  /** Skips the switch break, or the rest of the move. */
  protected skip(): void {
    if (this.finished()) return;
    if (this.switching()) this.begin();
    else this.advance();
  }

  protected back(): void {
    if (!this.finished() && this.index() > 0) {
      this.load(this.index() - 1);
      this.announce(0);
    }
  }

  protected toggleVoice(): void {
    const on = !this.voiceOn();
    this.voiceOn.set(on);
    try {
      localStorage.setItem(VOICE_KEY, on ? 'on' : 'off');
    } catch {
      // Private mode: the choice lasts for this visit only.
    }
    if (on) this.announce(0);
    else this.silence();
  }

  /** Reads out the current move's name and cue, after {@code delayMs} so the beep is heard first. */
  private announce(delayMs: number): void {
    const move = this.move();
    if (move) this.say(`${spokenName(move.name)}. ${move.cue}`, delayMs);
  }

  private speakTimer: ReturnType<typeof setTimeout> | null = null;

  private say(text: string, delayMs: number): void {
    if (!this.canSpeak || !this.voiceOn()) return;
    this.silence();
    const speak = () => {
      try {
        const utterance = new SpeechSynthesisUtterance(text);
        utterance.rate = 1;
        speechSynthesis.speak(utterance);
      } catch {
        // No voice available: the screen still shows the move.
      }
    };
    if (delayMs <= 0) speak();
    else this.speakTimer = setTimeout(speak, delayMs);
  }

  private silence(): void {
    if (this.speakTimer) clearTimeout(this.speakTimer);
    this.speakTimer = null;
    if (this.canSpeak) speechSynthesis.cancel();
  }

  protected close(): void {
    if (this.flow()) this.closed.emit();
  }

  private async keepAwake(): Promise<void> {
    if (this.wakeLock || !('wakeLock' in navigator)) return;
    try {
      const lock = await navigator.wakeLock.request('screen');
      // The flow may have closed while the request was pending.
      if (!this.flow() || this.finished()) {
        void lock.release();
        return;
      }
      this.wakeLock = lock;
      lock.addEventListener('release', () => {
        if (this.wakeLock === lock) this.wakeLock = null;
      });
    } catch {
      // Refused (battery saver, or not allowed): the flow still plays; the screen may lock.
    }
  }

  private letSleep(): void {
    const lock = this.wakeLock;
    this.wakeLock = null;
    lock?.release().catch(() => undefined);
  }

  private beep(freq: number, seconds: number): void {
    try {
      this.audio ??= new AudioContext();
      const osc = this.audio.createOscillator();
      const gain = this.audio.createGain();
      osc.frequency.value = freq;
      osc.connect(gain);
      gain.connect(this.audio.destination);
      gain.gain.setValueAtTime(0.18, this.audio.currentTime);
      gain.gain.exponentialRampToValueAtTime(0.001, this.audio.currentTime + seconds);
      osc.start();
      osc.stop(this.audio.currentTime + seconds);
    } catch {
      // No audio (blocked or unsupported): the countdown still works silently.
    }
  }
}

function readVoicePref(): boolean {
  try {
    return localStorage.getItem(VOICE_KEY) !== 'off';
  } catch {
    return true;
  }
}
