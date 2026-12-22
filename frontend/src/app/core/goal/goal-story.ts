import { formatLong } from '../time/logical-date';
import { goalNumber, goalUnit } from './goal-format';
import { Goal, GoalMissReason } from './goal.types';

export interface GoalStoryCard {
  key: 'result' | 'way' | 'time' | 'reason' | 'next';
  eyebrow: string;
  headline: string;
  detail: string;
}

export const MISS_REASONS: readonly { value: GoalMissReason; label: string }[] = [
  { value: 'TOO_BIG', label: 'Too big' },
  { value: 'NO_TIME', label: 'No time' },
  { value: 'INJURY', label: 'Injury or illness' },
  { value: 'LOST_INTEREST', label: 'Lost interest' },
];

function dayNumber(date: string): number {
  return Math.round(Date.parse(`${date}T00:00:00Z`) / 86_400_000);
}

function days(n: number): string {
  return `${n} ${n === 1 ? 'day' : 'days'}`;
}

/** "90 kg", "30-day streak", "14 books", "20" for a count with no unit. */
export function goalAmount(goal: Goal, value: number): string {
  return `${goalNumber(value)}${goalUnit(goal)}`;
}

/** How a finished or missed goal went, as full-screen cards; the last one offers the next step. */
export function goalStory(goal: Goal): GoalStoryCard[] {
  return goal.status === 'COMPLETED' ? finished(goal) : missed(goal);
}

function finished(goal: Goal): GoalStoryCard[] {
  const cards: GoalStoryCard[] = [
    {
      key: 'result',
      eyebrow: 'Goal finished',
      headline: goal.title,
      detail: [goal.rewardPoints > 0 ? `+${goal.rewardPoints} points.` : '', goal.why ? `You wanted this because: ${goal.why}` : '']
        .filter(Boolean)
        .join(' '),
    },
  ];
  if (goal.targetValue != null) {
    const end = goal.currentValue > 0 ? goal.currentValue : goal.targetValue;
    cards.push({
      key: 'way',
      eyebrow: 'Start to finish',
      headline:
        goal.kind === 'HABIT_ADHERENCE' ? goalAmount(goal, end) : `${goalNumber(goal.startValue ?? 0)} → ${goalAmount(goal, end)}`,
      detail: `You aimed for ${goalAmount(goal, goal.targetValue)}.`,
    });
  }
  if (goal.endedOn) {
    const took = Math.max(1, dayNumber(goal.endedOn) - dayNumber(goal.startDate) + 1);
    const early = goal.endDate ? dayNumber(goal.endDate) - dayNumber(goal.endedOn) : 0;
    cards.push({
      key: 'time',
      eyebrow: 'It took you',
      headline: days(took),
      detail:
        `${formatLong(goal.startDate)} to ${formatLong(goal.endedOn)}.` + (early > 0 ? ` ${days(early)} before the deadline.` : ''),
    });
  }
  cards.push({
    key: 'next',
    eyebrow: 'What next?',
    headline: goal.nextTarget != null ? `Go for ${goalAmount(goal, goal.nextTarget)}?` : 'Set the next one?',
    detail: goal.nextTarget != null ? 'You can change the number before saving.' : '',
  });
  return cards;
}

function missed(goal: Goal): GoalStoryCard[] {
  const total = goal.endDate ? ` in ${days(dayNumber(goal.endDate) - dayNumber(goal.startDate) + 1)}` : '';
  let detail = '';
  if (goal.targetValue != null) {
    detail =
      goal.kind === 'BODY_METRIC'
        ? goal.currentValue > 0
          ? `You went from ${goalNumber(goal.startValue ?? 0)} to ${goalAmount(goal, goal.currentValue)}${total}, aiming for ${goalAmount(goal, goal.targetValue)}.`
          : ''
        : `You reached ${goalNumber(goal.currentValue)} of ${goalAmount(goal, goal.targetValue)}${total}.`;
  }
  return [
    { key: 'result', eyebrow: 'Not this time', headline: goal.title, detail },
    {
      key: 'reason',
      eyebrow: 'Looking back',
      headline: 'What got in the way?',
      detail: goal.why ? `You wanted this because: ${goal.why}` : '',
    },
    {
      key: 'next',
      eyebrow: 'What next?',
      headline: goal.nextTarget != null ? `Try ${goalAmount(goal, goal.nextTarget)} instead?` : 'Set a new one?',
      detail: goal.nextTarget != null ? 'Within reach, going by what you managed. You can change it before saving.' : '',
    },
  ];
}

/** The old title with its number swapped for the new one: "Run 50 km" becomes "Run 35 km". */
export function nextGoalTitle(goal: Goal, target: number | null): string {
  if (goal.targetValue == null || target == null) return goal.title;
  const old = goalNumber(goal.targetValue).replace('.', '\\.');
  return goal.title.replace(new RegExp(`(?<![\\d.])${old}(?![\\d]|\\.\\d)`), goalNumber(target));
}

/** The year whose goals can be set now: next year's in December, this year's in January. */
export function yearToPlan(today: string | null): number | null {
  if (!today) return null;
  const year = Number(today.slice(0, 4));
  const month = Number(today.slice(5, 7));
  return month === 12 ? year + 1 : month === 1 ? year : null;
}

/** The next checkpoint still to reach: "150 km by 31 March"; null when none is left. */
export function nextCheckpoint(goal: Goal): string | null {
  const c = goal.checkpoints.find((x) => !x.reachedOn && !x.missed);
  return c ? `${goalAmount(goal, c.target)} by ${shortDate(c.dueOn)}` : null;
}

export function shortDate(date: string): string {
  return new Date(`${date}T00:00:00Z`).toLocaleDateString('en-GB', { day: 'numeric', month: 'short', timeZone: 'UTC' });
}
