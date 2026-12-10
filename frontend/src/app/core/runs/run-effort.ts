/**
 * How hard a run felt, 1 to 5. "Light" words, not "easy", because Easy is a run type
 * (owner request). 1 and 2 count as easy running for the 80/20 share.
 */
export const EFFORT_LEVELS = [
  { value: 1, label: 'Very light' },
  { value: 2, label: 'Light' },
  { value: 3, label: 'Steady' },
  { value: 4, label: 'Hard' },
  { value: 5, label: 'All-out' },
] as const;

/** The level's word, or null when the run has none or an unknown one. */
export function effortLabel(effort: number | null | undefined): string | null {
  return EFFORT_LEVELS.find((l) => l.value === effort)?.label ?? null;
}

/** Counts as easy running (you could chat the whole way). */
export function isEasyEffort(effort: number | null | undefined): boolean {
  return effort != null && effort <= 2;
}
