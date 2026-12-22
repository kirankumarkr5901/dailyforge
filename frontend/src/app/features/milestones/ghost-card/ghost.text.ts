import { Ghost, GhostLine } from '../../../core/milestone/milestone.api';

/** Numbers as the ghost card shows them: Indian grouping, one decimal at most. */
export function ghostNumber(n: number): string {
  return n.toLocaleString('en-IN', { maximumFractionDigits: 1 });
}

/** "Ahead by 3", "Behind by 1.5 km" or "Level". */
export function ghostGap(l: GhostLine): string {
  const d = Math.round((l.now - l.then) * 10) / 10;
  const unit = l.unit ? ' ' + l.unit : '';
  if (d > 0) return `Ahead by ${ghostNumber(d)}${unit}`;
  if (d < 0) return `Behind by ${ghostNumber(-d)}${unit}`;
  return 'Level';
}

/** The folded one-liner. */
export function ghostSummary(g: Ghost): string {
  return `Ahead on ${g.ahead} of ${g.lines.length}`;
}
