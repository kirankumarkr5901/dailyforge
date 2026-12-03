/**
 * The 22 tracked muscles (owner request: the muscles of their 5-day plan, exact), as the
 * server stores them (MainMuscles.java), with what people read. Exercises have main
 * (direct) muscles, which count for weekly sets, and helper (indirect) ones, which don't.
 *
 * Shared by the picker, the edit sheet, the board's filter and the body map, so they can
 * never drift into different lists.
 */
export const MUSCLES = [
  { key: 'chest', label: 'Chest' },
  { key: 'front_delts', label: 'Front delts' },
  { key: 'side_delts', label: 'Side delts' },
  { key: 'rear_delts', label: 'Rear delts' },
  { key: 'rotator_cuff', label: 'Rotator cuff' },
  { key: 'upper_traps', label: 'Upper traps' },
  { key: 'mid_back', label: 'Mid back' },
  { key: 'lats', label: 'Lats' },
  { key: 'lower_back', label: 'Lower back' },
  { key: 'biceps', label: 'Biceps' },
  { key: 'triceps', label: 'Triceps' },
  { key: 'forearms', label: 'Forearms' },
  { key: 'abs', label: 'Abs' },
  { key: 'obliques', label: 'Obliques' },
  { key: 'hip_flexors', label: 'Hip flexors' },
  { key: 'quads', label: 'Quads' },
  { key: 'adductors', label: 'Inner thighs' },
  { key: 'glutes', label: 'Glutes' },
  { key: 'glute_med', label: 'Outer hips' },
  { key: 'hamstrings', label: 'Hamstrings' },
  { key: 'calves', label: 'Calves' },
  { key: 'tibialis', label: 'Shins' },
] as const;

export type MuscleKey = (typeof MUSCLES)[number]['key'];

export const MUSCLE_GROUPS: readonly string[] = MUSCLES.map((m) => m.key);

const LABELS: Record<string, string> = Object.fromEntries(MUSCLES.map((m) => [m.key, m.label]));

/** What people read for a muscle key ("glute_med" -> "Outer hips"). */
export function muscleLabel(key: string): string {
  return LABELS[key] ?? key.replace(/_/g, ' ');
}

/** A muscle's role on an exercise being edited: main (counts for sets), helps, or none. */
export type MuscleRole = 'main' | 'helps' | null;

/** Tapping a muscle chip cycles it: off -> main -> helps -> off. */
export function cycleMuscle(
  main: readonly string[],
  helps: readonly string[],
  key: string,
): { main: string[]; helps: string[] } {
  if (main.includes(key)) {
    return { main: main.filter((m) => m !== key), helps: [...helps, key] };
  }
  if (helps.includes(key)) {
    return { main: [...main], helps: helps.filter((m) => m !== key) };
  }
  return { main: [...main, key], helps: [...helps] };
}

export const KIND_OPTIONS = [
  { value: 'STRENGTH', label: 'Strength' },
  { value: 'CARDIO', label: 'Cardio' },
] as const;

export const EQUIPMENT_OPTIONS = [
  { value: 'BARBELL', label: 'Barbell' },
  { value: 'DUMBBELL', label: 'Dumbbell' },
  { value: 'MACHINE', label: 'Machine' },
  { value: 'CABLE', label: 'Cable' },
  { value: 'BODYWEIGHT', label: 'Bodyweight' },
  { value: 'NONE', label: 'None' },
] as const;
