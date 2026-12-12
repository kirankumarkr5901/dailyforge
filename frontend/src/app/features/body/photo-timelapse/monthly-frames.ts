import { LogicalDate } from '../../../core/time/logical-date';

export interface TimelapsePhoto {
  takenOn: LogicalDate;
  url: string;
}

/** The last photo of each month, oldest first. */
export function monthlyFrames(photos: readonly TimelapsePhoto[]): TimelapsePhoto[] {
  const byMonth = new Map<string, TimelapsePhoto>();
  for (const p of photos) {
    const key = p.takenOn.slice(0, 7);
    const kept = byMonth.get(key);
    if (!kept || p.takenOn > kept.takenOn) byMonth.set(key, p);
  }
  return [...byMonth.values()].sort((a, b) => a.takenOn.localeCompare(b.takenOn));
}
