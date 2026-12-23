/** A timed challenge in progress, kept on the phone so a reload or a locked screen doesn't lose it. */
export interface Run {
  /** The card's day and challenge. */
  id: string;
  /** When the clock hits zero; ignored while paused. */
  endsAt: number;
  /** Milliseconds left when paused, or null while running. */
  pausedLeft: number | null;
  /** Rounds or reps so far; for a hold, the longest in seconds. */
  count: number;
}

const KEY = 'df.gauntlet.run';

export function startRun(id: string, minutes: number, now: number): Run {
  return { id, endsAt: now + minutes * 60_000, pausedLeft: null, count: 0 };
}

export function msLeft(run: Run, now: number): number {
  return Math.max(0, run.pausedLeft ?? run.endsAt - now);
}

export function togglePause(run: Run, now: number): Run {
  return run.pausedLeft === null
    ? { ...run, pausedLeft: msLeft(run, now) }
    : { ...run, endsAt: now + run.pausedLeft, pausedLeft: null };
}

export function add(run: Run, by: number): Run {
  return { ...run, count: Math.max(0, run.count + by) };
}

/** A finished hold only counts if it's the longest so far. */
export function hold(run: Run, seconds: number): Run {
  return { ...run, count: Math.max(run.count, Math.floor(seconds)) };
}

export function saveRun(storage: Storage | null, run: Run | null): void {
  try {
    if (run) storage?.setItem(KEY, JSON.stringify(run));
    else storage?.removeItem(KEY);
  } catch {
    // Private mode: it lasts as long as the page does.
  }
}

/** The saved run, if it belongs to this card. */
export function readRun(storage: Storage | null, id: string): Run | null {
  try {
    const run = JSON.parse(storage?.getItem(KEY) ?? 'null') as Run | null;
    return run && run.id === id && Number.isFinite(run.endsAt) && Number.isFinite(run.count) ? run : null;
  } catch {
    return null;
  }
}
