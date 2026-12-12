import { ChangeDetectionStrategy, Component, DestroyRef, Injectable, effect, inject, signal } from '@angular/core';
import { firstValueFrom } from 'rxjs';

import { SessionStore } from '../../../core/auth/session.store';
import { coachLine } from '../../../core/coach/coach-lines';
import { PlayApi } from '../../../core/play/play.api';
import { DfButtonComponent } from '../../ui/df-button/df-button.component';
import { DfCelebrationComponent } from '../../ui/df-celebration/df-celebration.component';
import { ToastService } from '../../ui/df-toast/toast.service';
import {
  isEarlyBird,
  konamiStep,
  logoTap,
  milestoneMessage,
  milestoneToShow,
  secretQuote,
  TRAINING_MILESTONES,
} from './easter-eggs.logic';

const KEY = 'df.egg.';

function readKey(name: string): string | null {
  try {
    return localStorage.getItem(KEY + name);
  } catch {
    return null;
  }
}

function writeKey(name: string, value: string): void {
  try {
    localStorage.setItem(KEY + name, value);
  } catch {
    /* storage full or blocked: the egg may show again, which is harmless */
  }
}

/** Holds the logo taps, so the wordmark in the shell can feed them in. */
@Injectable({ providedIn: 'root' })
export class EasterEggService {
  private taps: number[] = [];
  readonly message = signal<{ title: string; body: string } | null>(null);

  tapLogo(): void {
    const result = logoTap(this.taps, Date.now());
    this.taps = result.taps;
    if (result.hatched) {
      this.message.set({ title: 'You found a secret', body: secretQuote(Math.random()) });
    }
  }
}

/**
 * Easter eggs (fun idea F11, owner decision 2026-12-12): the birthday theme, the 100th,
 * 250th and 500th training-day message, the early-bird note, the Konami code on desktop
 * and the secret logo quote. Also the coach's missed-day toast, once a day. Each shows
 * once, remembered in this browser.
 */
@Component({
  selector: 'df-easter-eggs',
  imports: [DfButtonComponent, DfCelebrationComponent],
  template: `
    <df-celebration [trigger]="confetti()" [label]="confettiLabel()" />
    @if (eggs.message(); as m) {
      <div class="egg" role="dialog" aria-modal="true" [attr.aria-label]="m.title" (click)="close()">
        <div class="egg__panel" (click)="$event.stopPropagation()">
          <p class="egg__title">{{ m.title }}</p>
          <p class="egg__body">{{ m.body }}</p>
          <button dfButton type="button" variant="primary" [fullWidth]="true" (click)="close()">Nice</button>
        </div>
      </div>
    }
  `,
  styles: `
    .egg { position: fixed; inset: 0; z-index: var(--z-toast); display: grid; place-items: center;
      padding: var(--space-5); background: color-mix(in srgb, var(--surface-sunken, #000) 70%, transparent); }
    .egg__panel { display: grid; gap: var(--space-4); width: min(100%, 22rem); padding: var(--space-6) var(--space-5);
      border: 1px solid var(--heat-3); border-radius: var(--radius-lg, 16px); background: var(--surface-raised);
      text-align: center; }
    .egg__title { margin: 0; color: var(--heat-ink); font-size: var(--text-xl, 1.4rem); font-weight: 700; }
    .egg__body { margin: 0; font-size: var(--text-lg); line-height: 1.4; }
  `,
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class EasterEggsComponent {
  protected readonly eggs = inject(EasterEggService);
  private readonly session = inject(SessionStore);
  private readonly api = inject(PlayApi);
  private readonly toasts = inject(ToastService);

  protected readonly confetti = signal(0);
  protected readonly confettiLabel = signal('');
  private konami = 0;

  constructor() {
    let loaded = false;
    effect(() => {
      if (this.session.isAuthenticated() && !loaded) {
        loaded = true;
        void this.checkCoach();
      }
    });

    if (typeof window !== 'undefined' && window.matchMedia?.('(pointer: fine)').matches) {
      const onKey = (e: KeyboardEvent) => {
        const step = konamiStep(this.konami, e.key);
        this.konami = step.progress;
        if (step.done) {
          this.burst('Cheat code accepted');
          this.eggs.message.set({
            title: '+30 lives',
            body: "Sadly they don't count as points. You still have to do the reps.",
          });
        }
      };
      window.addEventListener('keydown', onKey);
      inject(DestroyRef).onDestroy(() => window.removeEventListener('keydown', onKey));
    }
  }

  protected close(): void {
    this.eggs.message.set(null);
  }

  private burst(label: string): void {
    this.confettiLabel.set(label);
    this.confetti.update((n) => n + 1);
  }

  private async checkCoach(): Promise<void> {
    let coach;
    try {
      coach = await firstValueFrom(this.api.coach());
    } catch {
      return;
    }
    const today = coach.date;

    if (coach.birthday && readKey('birthday') !== today.slice(0, 4)) {
      writeKey('birthday', today.slice(0, 4));
      document.documentElement.classList.add('df-birthday');
      this.burst('Happy birthday!');
      this.eggs.message.set({
        title: 'Happy birthday! 🎂',
        body: 'Another year stronger. Take the day, or take a PR. Your call.',
      });
      return;
    }
    if (coach.birthday) {
      document.documentElement.classList.add('df-birthday');
    }

    const seen = (readKey('milestones') ?? '').split(',').filter(Boolean).map(Number);
    const milestone = milestoneToShow(coach.trainingDays, seen);
    if (milestone) {
      // Earlier milestones count as seen too, so they never show late.
      writeKey('milestones', TRAINING_MILESTONES.filter((m) => m <= milestone).join(','));
      this.burst(`${milestone} days`);
      this.eggs.message.set({ title: `Day ${milestone}`, body: milestoneMessage(milestone) });
      return;
    }

    if (coach.missedYesterday && readKey('missed') !== today) {
      writeKey('missed', today);
      this.toasts.show(coachLine(coach.voice, 'missedDay'), { tone: 'neutral' });
    } else if (isEarlyBird(new Date()) && readKey('earlybird') !== today) {
      writeKey('earlybird', today);
      this.toasts.show('Early bird! The forge is lit before the sun is up.', { tone: 'earned' });
    }
  }
}
