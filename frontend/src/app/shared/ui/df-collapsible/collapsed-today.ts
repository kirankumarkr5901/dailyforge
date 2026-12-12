/**
 * Which collapsible cards were switched away from their default (collapsed, or opened for
 * one that starts collapsed), and on which day. It lasts only that day, so tomorrow's
 * content is never missed. Kept per browser.
 */
const STORAGE_KEY = 'df.home.collapsed';

export type CollapsedMap = Record<string, string>;

export function readCollapsed(storage: Pick<Storage, 'getItem'> | null): CollapsedMap {
  try {
    const parsed: unknown = JSON.parse(storage?.getItem(STORAGE_KEY) ?? '{}');
    return parsed && typeof parsed === 'object' && !Array.isArray(parsed) ? (parsed as CollapsedMap) : {};
  } catch {
    return {};
  }
}

/** The new map after collapsing (or opening) `key` on `today`; other days' entries are dropped. */
export function withCollapsed(map: CollapsedMap, key: string, today: string, collapsed: boolean): CollapsedMap {
  const next: CollapsedMap = {};
  for (const [k, day] of Object.entries(map)) {
    if (day === today && k !== key) {
      next[k] = day;
    }
  }
  if (collapsed) {
    next[key] = today;
  }
  return next;
}

export function writeCollapsed(storage: Pick<Storage, 'setItem'> | null, map: CollapsedMap): void {
  try {
    storage?.setItem(STORAGE_KEY, JSON.stringify(map));
  } catch {
    // Private mode or a full quota: the card still collapses for this visit.
  }
}
