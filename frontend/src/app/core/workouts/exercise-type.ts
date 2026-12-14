/** What kind of movement an exercise is, shown as a tag. Mirrors ExerciseType.java. */
export type ExerciseType = 'COMPOUND' | 'ISOLATION' | 'ISOMETRIC' | 'EXPLOSIVE' | 'CARDIO';

export const EXERCISE_TYPE_OPTIONS = [
  { value: 'COMPOUND', label: 'Compound' },
  { value: 'ISOLATION', label: 'Isolation' },
  { value: 'ISOMETRIC', label: 'Isometric' },
  { value: 'EXPLOSIVE', label: 'Explosive' },
  { value: 'CARDIO', label: 'Cardio' },
] as const;

/** "Explosive"; empty when the server didn't send a tag. */
export function typeLabel(type: ExerciseType | null | undefined): string {
  return EXERCISE_TYPE_OPTIONS.find((o) => o.value === type)?.label ?? '';
}
