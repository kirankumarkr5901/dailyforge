/**
 * Keeps the server's "Rest is over" push in step with the timer, and doesn't take one lost
 * request for an answer. A phone locked right after logging a set can freeze the page before
 * its request leaves, and that rest then only rang once the app was opened again.
 *
 * Only the latest wish counts: a new rest, +30 s or Done replaces whatever was still being
 * sent, and requests go out one at a time, so an old one can't arrive last. Kept free of
 * Angular so it can be tested on its own.
 */
export const RETRY_DELAYS_MS = [500, 1_000, 2_000, 4_000, 8_000, 15_000];

export class RestPushSync {
  /** When the rest ends (epoch ms), or null for "no rest: don't ring". */
  private endsAt: number | null = null;
  private wish = 0;
  private confirmed = 0;
  private running = false;
  private wake: (() => void) | null = null;

  /** {@code send}: seconds until the ring, or null to cancel it. True when the server has it. */
  constructor(private readonly send: (seconds: number | null) => Promise<boolean>) {}

  set(endsAt: number | null): void {
    this.endsAt = endsAt;
    this.wish++;
    this.nudge();
  }

  /** The app is being hidden or shown again: don't sit out a pause between two tries. */
  nudge(): void {
    this.wake?.();
    void this.run();
  }

  private async run(): Promise<void> {
    if (this.running) return;
    this.running = true;
    let tries = 0;
    let current = this.wish;
    while (this.confirmed !== this.wish) {
      if (current !== this.wish) {
        current = this.wish;
        tries = 0;
      }
      const seconds = this.endsAt === null ? null : Math.round((this.endsAt - Date.now()) / 1000);
      // Over already: the app itself rings, a push now would only repeat it.
      const ok = seconds !== null && seconds < 1 ? true : await this.send(seconds).catch(() => false);
      if (ok) {
        this.confirmed = current;
      } else if (current === this.wish) {
        if (tries >= RETRY_DELAYS_MS.length) break;
        await this.pause(RETRY_DELAYS_MS[tries++]);
      }
    }
    this.running = false;
  }

  private pause(ms: number): Promise<void> {
    return new Promise((resolve) => {
      const timer = setTimeout(done, ms);
      const self = this;
      function done(): void {
        clearTimeout(timer);
        self.wake = null;
        resolve();
      }
      this.wake = done;
    });
  }
}
