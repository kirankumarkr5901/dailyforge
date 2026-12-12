/** How the ember looks and what it says, by days with points in the last 7 (fun idea 8). */
export interface EmberMood {
  min: number;
  name: 'Blazing' | 'Glowing' | 'Smouldering' | 'Cold';
  line: string;
}

export const EMBER_MOODS: readonly EmberMood[] = [
  { min: 6, name: 'Blazing', line: 'The forge is roaring.' },
  { min: 4, name: 'Glowing', line: 'Hot and steady.' },
  { min: 2, name: 'Smouldering', line: 'Still warm. Feed it.' },
  { min: 0, name: 'Cold', line: 'Gone grey. One thing today lights it.' },
];

export function emberMood(activeDays: number): EmberMood {
  return EMBER_MOODS.find((m) => activeDays >= m.min)!;
}

/** 0 for a cold forge, 1 for seven days out of seven. */
export function emberHeat(activeDays: number): number {
  return Math.max(0, Math.min(7, activeDays)) / 7;
}
