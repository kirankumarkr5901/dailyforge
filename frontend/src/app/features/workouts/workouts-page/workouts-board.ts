import { WorkoutPlan, ExerciseBoardEntry } from '../../../core/workouts/workouts.types';

/**
 * The Workouts board's rules, free of Angular so they can be tested on their own: the
 * order cards are worked through, the sections and filters, how far the day has got and
 * how long it will take.
 */

/** Where an exercise has got to today. */
export type ExerciseStatus = 'todo' | 'in-progress' | 'done';

/**
 * Sets logged says the work started; only an explicit mark says it finished. No set
 * count can stand in for that — three sets is a full job for one lift and a warm-up for
 * another.
 */
export function statusOf(entry: ExerciseBoardEntry): ExerciseStatus {
  if (entry.completedAt) {
    return 'done';
  }
  return entry.sets.length > 0 ? 'in-progress' : 'todo';
}

/** A superset's second exercise moves up to sit right after its partner (within one list). */
export function keepPairsTogether(list: ExerciseBoardEntry[]): ExerciseBoardEntry[] {
  const out: ExerciseBoardEntry[] = [];
  const placed = new Set<string>();
  for (const e of list) {
    if (placed.has(e.exerciseId)) continue;
    out.push(e);
    placed.add(e.exerciseId);
    const partner = e.supersetPartnerId ? list.find((p) => p.exerciseId === e.supersetPartnerId) : undefined;
    if (partner && !placed.has(partner.exerciseId)) {
      out.push(partner);
      placed.add(partner.exerciseId);
    }
  }
  return out;
}

/** In progress first, then what is left, then what is finished. */
const RANK: Record<ExerciseStatus, number> = { 'in-progress': 0, todo: 1, done: 2 };

/**
 * The order the board is worked through: what you are in the middle of, then what is
 * left, then what is finished (owner request). In progress rises to the top and stays
 * there until you say you are done with it.
 */
export function sortByStatus(exercises: readonly ExerciseBoardEntry[]): ExerciseBoardEntry[] {
  return [...exercises].sort((a, b) => RANK[statusOf(a)] - RANK[statusOf(b)]);
}

/** The three buckets, in working order, each dropped when it holds nothing. */
export function statusSections(
  filtered: readonly ExerciseBoardEntry[],
): { status: ExerciseStatus; label: string; exercises: ExerciseBoardEntry[] }[] {
  return [
    { status: 'in-progress' as const, label: 'In progress' },
    { status: 'todo' as const, label: 'To do' },
    { status: 'done' as const, label: 'Completed' },
  ]
    .map((section) => ({
      ...section,
      exercises: keepPairsTogether(filtered.filter((e) => statusOf(e) === section.status)),
    }))
    .filter((section) => section.exercises.length > 0);
}

/** A card opened or folded by hand. It holds only while the exercise stays in that status. */
export type FoldChoices = Readonly<Record<string, { status: ExerciseStatus; open: boolean }>>;

/**
 * Which cards are open; the rest are one line (owner decision 2026-12-29: less scrolling).
 * Whatever is started stays open, with its superset partner. With nothing started, that's the
 * first one left. `shown` is in board order; `queued` says whether a card has sets waiting for signal.
 */
export function openExercises(
  shown: readonly ExerciseBoardEntry[],
  choices: FoldChoices,
  queued: (exerciseId: string) => boolean,
): Set<string> {
  const left = shown.filter((e) => statusOf(e) !== 'done');
  const started = left.filter((e) => statusOf(e) === 'in-progress' || queued(e.exerciseId));
  const current = started.length > 0 ? started : left.slice(0, 1);
  const open = new Set(current.map((e) => e.exerciseId));
  for (const e of left) {
    if (e.supersetPartnerId && current.some((c) => c.exerciseId === e.supersetPartnerId)) open.add(e.exerciseId);
  }
  for (const e of shown) {
    const choice = choices[e.exerciseId];
    if (!choice || choice.status !== statusOf(e)) continue;
    if (choice.open) open.add(e.exerciseId);
    else open.delete(e.exerciseId);
  }
  return open;
}

/** Every muscle group any exercise targets, for the filter chips: membership, not just
 * the primary group, so "triceps" still finds a chest-primary exercise that works triceps. */
export function muscleGroupsOf(exercises: readonly ExerciseBoardEntry[]): string[] {
  const groups = new Set<string>();
  for (const entry of exercises) {
    for (const group of entry.muscleGroups) {
      groups.add(group);
    }
  }
  return [...groups].sort();
}

export function filterByMuscle(exercises: ExerciseBoardEntry[], filter: string | null): ExerciseBoardEntry[] {
  return filter ? exercises.filter((entry) => entry.muscleGroups.includes(filter)) : exercises;
}

/** Grouped by primary muscle group (spec §11): an exercise appears once, under its first
 * group; exercises with no muscle data land in a trailing "Other". Order within a group
 * is the already-sorted order. */
export function muscleGroupSections(
  exercises: readonly ExerciseBoardEntry[],
): { group: string; exercises: ExerciseBoardEntry[] }[] {
  const order: string[] = [];
  const buckets = new Map<string, ExerciseBoardEntry[]>();
  for (const entry of exercises) {
    const group = entry.muscleGroups[0] ?? 'Other';
    if (!buckets.has(group)) {
      buckets.set(group, []);
      order.push(group);
    }
    buckets.get(group)!.push(entry);
  }
  const otherIndex = order.indexOf('Other');
  if (otherIndex !== -1 && otherIndex !== order.length - 1) {
    order.splice(otherIndex, 1);
    order.push('Other');
  }
  return order.map((group) => ({ group, exercises: buckets.get(group)! }));
}

/** The plan's days for the Day picker, with Spare (day 0) last (owner request). */
export function dayOptionsOf(plan: WorkoutPlan | null): { value: string; label: string }[] {
  if (!plan) {
    return [];
  }
  return [...plan.dayLabels.map((label, i) => ({ value: String(i + 1), label })), { value: '0', label: 'Spare' }];
}

/**
 * How much of the day is done: exercises finished, not merely started, out of every
 * exercise scheduled ("how much of today is behind me").
 */
export function dayProgress(exercises: readonly ExerciseBoardEntry[]): {
  done: number;
  total: number;
  percent: number;
  percentLabel: string;
} {
  const done = exercises.filter((e) => statusOf(e) === 'done').length;
  const percent = exercises.length ? (done / exercises.length) * 100 : 0;
  return { done, total: exercises.length, percent, percentLabel: `${Math.round(percent)}%` };
}

/** The warm-up before the first set: 8 minutes, as the plans ask. */
export const WARMUP_SECONDS = 8 * 60;
/** Moving to the next station and setting it up, once per exercise. */
export const CHANGEOVER_SECONDS = 90;

/**
 * How long one set takes to do: about 4 s a rep plus 10 s to get set, the held time for a
 * timed set, and twice that when the note says it's done per side, leg or arm.
 */
export function workSeconds(e: ExerciseBoardEntry): number {
  const low = e.targetReps ?? 10;
  const amount = e.targetRepsMax ? (low + e.targetRepsMax) / 2 : low;
  const sides = /per (side|leg|arm)/i.test(e.notes ?? '') ? 2 : 1;
  switch (e.measure) {
    case 'TIME':
      return amount * sides + 10;
    case 'DISTANCE':
      return 45;
    default:
      return Math.max(20, amount * 4) * sides + 10;
  }
}

/**
 * How long the day's session takes: each set's own time, the rests between sets,
 * changing stations after each exercise, and the warm-up once (owner request). An
 * exercise with no target sets counts as 3. "Left" counts only sets not yet logged on
 * exercises not yet finished; "done by" is given only while looking at today.
 */
export function timeEstimate(
  exercises: readonly ExerciseBoardEntry[],
  defaultRest: number,
  isToday: boolean,
  nowMs: number,
): { totalMinutes: number; leftMinutes: number; doneBy: string | null } | null {
  if (exercises.length === 0) {
    return null;
  }
  const rest = (e: ExerciseBoardEntry) => (typeof e.restSeconds === 'number' ? e.restSeconds : defaultRest);
  const planned = (e: ExerciseBoardEntry) => e.targetSets ?? 3;
  const exerciseSeconds = (e: ExerciseBoardEntry, sets: number) =>
    sets <= 0 ? 0 : sets * workSeconds(e) + (sets - 1) * rest(e) + CHANGEOVER_SECONDS;
  const started = exercises.some((e) => e.sets.length > 0 || e.completedAt);
  const total = WARMUP_SECONDS + exercises.reduce((sum, e) => sum + exerciseSeconds(e, planned(e)), 0);
  const left =
    (started ? 0 : WARMUP_SECONDS) +
    exercises
      .filter((e) => !e.completedAt)
      .reduce((sum, e) => sum + exerciseSeconds(e, Math.max(0, planned(e) - e.sets.length)), 0);
  const minutes = (s: number) => Math.max(1, Math.round(s / 60));
  let doneBy: string | null = null;
  if (left > 0 && isToday) {
    const end = new Date(nowMs + left * 1000);
    doneBy = end.toLocaleTimeString([], { hour: 'numeric', minute: '2-digit' });
  }
  return { totalMinutes: minutes(total), leftMinutes: left > 0 ? minutes(left) : 0, doneBy };
}
