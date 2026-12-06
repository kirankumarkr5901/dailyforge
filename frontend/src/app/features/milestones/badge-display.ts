import {
  Apple,
  Beef,
  Check,
  Dumbbell,
  Flame,
  Footprints,
  LucideIconData,
  Medal,
  Route,
  Scale,
  Swords,
  Target,
  Trophy,
} from 'lucide-angular';

import { Badge, BadgeMetric } from '../../core/milestone/badge.types';
import { fmt2 } from '../../core/format/decimals';

/**
 * The icon each badge row names. Kept as a lookup rather than sent from the server:
 * the server has no business knowing which icon set this client draws with, and an
 * unknown name falling back to a medal is better than a blank square.
 */
const ICONS: Record<string, LucideIconData> = {
  dumbbell: Dumbbell,
  check: Check,
  footprints: Footprints,
  flame: Flame,
  target: Target,
  trophy: Trophy,
  route: Route,
  apple: Apple,
  beef: Beef,
  scale: Scale,
  swords: Swords,
};

export const TIER_NAMES = ['', 'Bronze', 'Silver', 'Gold'];

/** "Iron Month · Silver". */
export function badgeTitle(badge: Badge): string {
  return badge.tier ? `${badge.name} · ${TIER_NAMES[badge.tier] ?? ''}` : badge.name;
}

/** One badge and its levels, as the page shows it. */
export interface BadgeFamily {
  family: string;
  /** Bronze, Silver, Gold in order. */
  levels: Badge[];
  /** The level to show: one waiting to be claimed, else the next unclaimed, else Gold. */
  current: Badge;
  /** The highest level claimed, 0 for none. */
  topClaimed: number;
  complete: boolean;
}

export function groupBadges(badges: readonly Badge[]): BadgeFamily[] {
  const byFamily = new Map<string, Badge[]>();
  for (const b of badges) {
    const key = b.family ?? b.code;
    byFamily.set(key, [...(byFamily.get(key) ?? []), b]);
  }
  return [...byFamily.entries()].map(([family, all]) => {
    const levels = [...all].sort((a, b) => (a.tier ?? 0) - (b.tier ?? 0));
    const current =
      levels.find((b) => b.claimable) ??
      levels.find((b) => !b.claimed) ??
      levels[levels.length - 1];
    const claimed = levels.filter((b) => b.claimed);
    return {
      family,
      levels,
      current,
      topClaimed: claimed.length ? Math.max(...claimed.map((b) => b.tier ?? 0)) : 0,
      complete: levels.every((b) => b.claimed),
    };
  });
}

export function badgeIcon(name: string): LucideIconData {
  return ICONS[name] ?? Medal;
}

/**
 * Progress in the metric's own units, because "12 of 15 workout days" tells you what to
 * do tonight and "80%" does not.
 *
 * Distance is the one metric stored in units nobody thinks in — metres — so it is shown
 * in kilometres, at one decimal place while it still matters and whole once it does not.
 */
export function badgeProgressLabel(badge: Badge): string {
  if (badge.metric === 'RUN_DISTANCE_METERS') {
    return `${km(badge.value)} of ${km(badge.threshold)} km`;
  }
  if (badge.metric === 'LONGEST_RUN_METERS') {
    return badge.value >= badge.threshold
      ? `Longest run ${km(badge.value)} km`
      : `Longest run ${km(badge.value)} of ${km(badge.threshold)} km`;
  }
  return `${badge.value.toLocaleString()} of ${badge.threshold.toLocaleString()} ${unitFor(badge.metric, badge.threshold)}`;
}

function km(metres: number): string {
  const value = metres / 1000;
  return value >= 100 ? String(Math.round(value)) : fmt2(value);
}

function unitFor(metric: BadgeMetric, count: number): string {
  switch (metric) {
    case 'TOTAL_POINTS':
      return 'points';
    case 'WORKOUT_DAYS':
      return count === 1 ? 'workout day' : 'workout days';
    case 'RUN_DAYS':
      return count === 1 ? 'run day' : 'run days';
    case 'HABITS_COMPLETED':
      return count === 1 ? 'habit tick' : 'habit ticks';
    case 'GOALS_COMPLETED':
      return count === 1 ? 'goal' : 'goals';
    case 'PRS_SET':
      return count === 1 ? 'personal record' : 'personal records';
    case 'CALORIE_DAYS':
      return count === 1 ? 'day on budget' : 'days on budget';
    case 'PROTEIN_DAYS':
      return count === 1 ? 'protein day' : 'protein days';
    case 'WEIGH_INS':
      return count === 1 ? 'weigh-in' : 'weigh-ins';
    case 'LONGEST_STREAK_DAYS':
      return count === 1 ? 'day in a row' : 'days in a row';
    case 'FORGE_QUESTS':
      return count === 1 ? 'Forge quest' : 'Forge quests';
    default:
      return '';
  }
}

/** How full the bar is. Capped, because overshooting a badge does not overflow it. */
export function badgeProgressPercent(badge: Badge): number {
  if (badge.threshold <= 0) {
    return 0;
  }
  return Math.min(100, Math.max(0, (badge.value / badge.threshold) * 100));
}

/** What is left: "6 workout days to go", in the metric's own units; null once earned. */
export function badgeToGo(badge: Badge): string | null {
  const left = badge.threshold - badge.value;
  if (badge.earned || left <= 0) {
    return null;
  }
  if (badge.metric === 'RUN_DISTANCE_METERS') {
    return `${km(left)} km to go`;
  }
  if (badge.metric === 'LONGEST_RUN_METERS') {
    return null;
  }
  return `${left.toLocaleString()} ${unitFor(badge.metric, left)} to go`;
}
