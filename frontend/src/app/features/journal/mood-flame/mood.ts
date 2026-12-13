/** The five flames of tonight's page, from a grey ember to a bright blaze. */
export interface Mood {
  level: number;
  name: string;
}

export const MOODS: readonly Mood[] = [
  { level: 1, name: 'Ash' },
  { level: 2, name: 'Low' },
  { level: 3, name: 'Okay' },
  { level: 4, name: 'Good' },
  { level: 5, name: 'On fire' },
];

export function moodName(level: number | null | undefined): string {
  return MOODS.find((m) => m.level === level)?.name ?? 'No page';
}
