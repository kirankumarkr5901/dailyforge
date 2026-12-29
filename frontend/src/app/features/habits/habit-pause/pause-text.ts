import { HabitPause } from '../../../core/habits/habits.types';
import { LogicalDate, formatLong } from '../../../core/time/logical-date';

/** Days are counted in UTC so a clock change can never add or lose one. */
export function plusDays(date: LogicalDate, days: number): LogicalDate {
  const [y, m, d] = date.split('-').map(Number);
  return new Date(Date.UTC(y, m - 1, d + days)).toISOString().slice(0, 10) as LogicalDate;
}

/** "All habits paused until Mon, 5 Jan" or "Run pauses from ... to ...". */
export function pauseText(p: HabitPause): string {
  const who = p.habitName ?? 'All habits';
  if (p.started) return `${who} paused until ${formatLong(p.to)}`;
  const verb = p.habitName ? 'pauses' : 'pause';
  return p.from === p.to ? `${who} ${verb} on ${formatLong(p.from)}` : `${who} ${verb} ${formatLong(p.from)} to ${formatLong(p.to)}`;
}
