import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

import { SessionNumbers, SessionSummary } from '../../../core/workouts/workouts.types';

interface Stat {
  label: string;
  value: string;
  /** Against the last time this plan day was trained: "+2", "−5 min"; null with nothing to compare. */
  change: string | null;
  /** More is better here (sets, volume), so a rise reads as good; for time it is neutral. */
  tone: 'up' | 'down' | 'neutral';
}

/** A finished session's numbers, compared with the last time this plan day was trained. */
@Component({
  selector: 'df-session-summary',
  templateUrl: './session-summary.component.html',
  styleUrl: './session-summary.component.scss',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class SessionSummaryComponent {
  readonly summary = input.required<SessionSummary>();

  protected readonly stats = computed<Stat[]>(() => {
    const { today, previous } = this.summary();
    return [
      stat('Sets', today.sets, previous?.sets, ''),
      stat('Volume', today.volumeKg, previous?.volumeKg, ' kg'),
      timeStat(today, previous),
    ];
  });

  protected readonly previousLabel = computed(() => {
    const prev = this.summary().previous;
    if (!prev) return null;
    const [y, m, d] = prev.date.split('-').map(Number);
    const date = new Date(Date.UTC(y, m - 1, d));
    return date.toLocaleDateString(undefined, { day: 'numeric', month: 'short', timeZone: 'UTC' });
  });
}

function fmt(n: number): string {
  return Math.round(n).toLocaleString();
}

function stat(label: string, now: number, before: number | undefined, unit: string): Stat {
  const value = `${fmt(now)}${unit}`;
  if (before == null) return { label, value, change: null, tone: 'neutral' };
  const diff = Math.round(now - before);
  if (diff === 0) return { label, value, change: 'same', tone: 'neutral' };
  return { label, value, change: `${diff > 0 ? '+' : '−'}${fmt(Math.abs(diff))}${unit}`, tone: diff > 0 ? 'up' : 'down' };
}

function timeStat(today: SessionNumbers, previous: SessionNumbers | null): Stat {
  const value = today.minutes == null ? '—' : `${today.minutes} min`;
  if (today.minutes == null || previous?.minutes == null) return { label: 'Time', value, change: null, tone: 'neutral' };
  const diff = today.minutes - previous.minutes;
  return {
    label: 'Time',
    value,
    change: diff === 0 ? 'same' : `${diff > 0 ? '+' : '−'}${Math.abs(diff)} min`,
    tone: 'neutral',
  };
}
