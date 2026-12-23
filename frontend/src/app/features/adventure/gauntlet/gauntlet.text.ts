import { GauntletHomeLine } from '../../../core/adventure/adventure.types';
import { GauntletScore, GauntletStatus, GauntletTrial } from '../../../core/adventure/gauntlet.api';

/** 754 → "12:34". */
export function clock(seconds: number): string {
  const s = Math.max(0, Math.ceil(seconds));
  return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, '0')}`;
}

export function scoreText(n: number, unit: GauntletScore): string {
  switch (unit) {
    case 'ROUNDS': return `${n} ${n === 1 ? 'round' : 'rounds'}`;
    case 'REPS': return `${n} ${n === 1 ? 'rep' : 'reps'}`;
    case 'SECONDS': return n < 60 ? `${n} s` : `${clock(n)} min`;
    default: return '';
  }
}

export function resultLine(score: number, best: number | null, unit: GauntletScore): string {
  const today = `Today: ${scoreText(score, unit)}`;
  return best === null ? `${today}. That's the one to beat.` : `Best: ${scoreText(best, unit)}. ${today}.`;
}

export function tally(faced: number, dodged: number): string {
  return faced + dodged === 0 ? 'Opens on surprise days' : `Faced ${faced}, dodged ${dodged}`;
}

/** The end of the folded line: what's most worth knowing without opening it. */
export function foldedHint(s: GauntletStatus): string {
  if (s.trial) return s.trial.over ? 'Keep it or drop it?' : `Habit day ${s.trial.day} of ${s.trial.days}`;
  return tally(s.faced, s.dodged);
}

export function trialLine(t: GauntletTrial): string {
  if (!t.over) return `Day ${t.day} of ${t.days}, ticked ${t.ticks}. Tick it on your Habits page.`;
  return t.ticks >= t.needed ? `You did it on ${t.ticks} of ${t.days} days.` : `You did it on ${t.ticks} of ${t.days} days. ${t.needed} were needed for the points.`;
}

export function homeLine(g: GauntletHomeLine | null): string | null {
  if (!g) return null;
  if (g.open) return g.title ?? 'Open today. Break the seal.';
  return g.trialOver ? `Keep "${g.trialOver}"?` : null;
}

/** A typed score, or null when it isn't a whole number from 1 to 5,000. */
export function parseScore(text: string): number | null {
  const t = text.trim();
  if (!/^\d{1,4}$/.test(t)) return null;
  const n = Number(t);
  return n >= 1 && n <= 5000 ? n : null;
}
