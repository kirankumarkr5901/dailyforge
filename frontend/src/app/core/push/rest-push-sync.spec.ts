import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { RETRY_DELAYS_MS, RestPushSync } from './rest-push-sync';

describe('RestPushSync', () => {
  beforeEach(() => vi.useFakeTimers());
  afterEach(() => vi.useRealTimers());

  /** Answers each request from the list, then yes. */
  function recorder(answers: boolean[] = []) {
    const sent: (number | null)[] = [];
    const sync = new RestPushSync((s) => {
      sent.push(s);
      return Promise.resolve(answers.shift() ?? true);
    });
    return { sent, sync };
  }

  it('sends once when it works', async () => {
    const { sent, sync } = recorder();
    sync.set(Date.now() + 90_000);
    await vi.advanceTimersByTimeAsync(60_000);
    expect(sent).toEqual([90]);
  });

  it('tries again with the time that is left', async () => {
    const { sent, sync } = recorder([false, false, true]);
    sync.set(Date.now() + 90_000);
    await vi.advanceTimersByTimeAsync(10_000);
    expect(sent).toEqual([90, 90, 89]);
  });

  it('does not wait out the pause when the phone is being locked', async () => {
    const { sent, sync } = recorder([false, false, false, true]);
    sync.set(Date.now() + 90_000);
    await vi.advanceTimersByTimeAsync(1_600);
    expect(sent).toHaveLength(3);
    sync.nudge();
    await vi.advanceTimersByTimeAsync(0);
    expect(sent).toHaveLength(4);
  });

  it('sends only the latest wish after one in flight, in order', async () => {
    const sent: (number | null)[] = [];
    let answer: (ok: boolean) => void = () => {};
    const sync = new RestPushSync((s) => {
      sent.push(s);
      return new Promise((r) => (answer = r));
    });
    sync.set(Date.now() + 60_000);
    sync.set(Date.now() + 90_000);
    sync.set(null);
    expect(sent).toEqual([60]);
    answer(true);
    await vi.advanceTimersByTimeAsync(0);
    expect(sent).toEqual([60, null]);
    answer(true);
    await vi.advanceTimersByTimeAsync(60_000);
    expect(sent).toEqual([60, null]);
  });

  it('gives up in the end, and starts fresh for the next rest', async () => {
    const { sent, sync } = recorder(Array(RETRY_DELAYS_MS.length + 1).fill(false));
    sync.set(Date.now() + 600_000);
    await vi.advanceTimersByTimeAsync(120_000);
    expect(sent).toHaveLength(RETRY_DELAYS_MS.length + 1);
    sync.set(Date.now() + 30_000);
    await vi.advanceTimersByTimeAsync(0);
    expect(sent.at(-1)).toBe(30);
  });

  it('does not ask for a ring once the rest is over', async () => {
    const { sent, sync } = recorder([false]);
    sync.set(Date.now() + 900);
    await vi.advanceTimersByTimeAsync(5_000);
    expect(sent).toEqual([1]);
  });
});
