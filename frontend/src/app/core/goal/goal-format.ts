import { Goal } from './goal.types';

/** Up to one decimal, no trailing zero: 12, 12.5. */
export function goalNumber(value: number): string {
  return String(Math.round(value * 10) / 10);
}

/** The unit after a goal's numbers, with a leading space, or '' when it has none. */
export function goalUnit(goal: Goal): string {
  switch (goal.kind) {
    case 'RUN_DISTANCE':
      return ' km';
    case 'BODY_METRIC':
    case 'EXERCISE_TARGET':
      return ' kg';
    case 'HABIT_ADHERENCE':
      return '-day streak';
    case 'STEP_DAYS':
    case 'NUTRITION_DAYS':
    case 'WORKOUT_DAYS':
      return ' days';
    case 'CUSTOM':
      return goal.unit ? ` ${goal.unit}` : '';
  }
}

/** "12 / 30 km", "Now 76 kg · lose to 70 kg"; null for a custom goal with no number. */
export function goalProgressText(goal: Goal): string | null {
  if (goal.targetValue == null) {
    return null;
  }
  const unit = goalUnit(goal);
  if (goal.kind === 'BODY_METRIC') {
    const verb = goal.lowering ? 'Lose' : 'Gain';
    const now = goal.currentValue > 0 ? `Now ${goalNumber(goal.currentValue)} kg · ` : '';
    return `${now}${now ? verb.toLowerCase() : verb} to ${goalNumber(goal.targetValue)} kg`;
  }
  if (goal.kind === 'HABIT_ADHERENCE') {
    return `${goalNumber(goal.currentValue)} / ${goalNumber(goal.targetValue)} day streak`;
  }
  if (goal.kind === 'EXERCISE_TARGET' && goal.startValue != null && goal.startValue < goal.targetValue) {
    const way = `from ${goalNumber(goal.startValue)} to ${goalNumber(goal.targetValue)} kg`;
    return goal.currentValue > 0 ? `Now ${goalNumber(goal.currentValue)} kg · ${way}` : `F${way.slice(1)}`;
  }
  return `${goalNumber(goal.currentValue)} / ${goalNumber(goal.targetValue)}${unit}`;
}

/** The user's own reason, but only when it helps: behind pace, or running out of days. */
export function goalWhyText(goal: Goal): string | null {
  return goal.why && (goalPaceText(goal)?.includes('behind') || isEndingShort(goal)) ? goal.why : null;
}

/**
 * Against an even pace: "On pace", "2 km ahead of pace", "1.5 days behind pace".
 * Null where pace means nothing (the server sends no expected value).
 */
export function goalPaceText(goal: Goal): string | null {
  if (goal.expectedValue == null || goal.targetValue == null) {
    return null;
  }
  if (goal.kind === 'BODY_METRIC' && goal.currentValue <= 0) {
    return null;
  }
  // Positive is ahead: more done, or for a loss, a lower weight.
  const diff = goal.lowering ? goal.expectedValue - goal.currentValue : goal.currentValue - goal.expectedValue;
  const unit = goal.kind === 'BODY_METRIC' ? ' kg' : goalUnit(goal);
  const size = Math.round(Math.abs(diff) * 10) / 10;
  if (size < 0.5 && goal.kind !== 'BODY_METRIC') {
    return 'On pace';
  }
  if (size < 0.1) {
    return 'On pace';
  }
  const singular = size === 1 && unit === ' days' ? ' day' : unit;
  return `${goalNumber(size)}${singular} ${diff > 0 ? 'ahead of' : 'behind'} pace`;
}

/** What is still missing: "12 km to go", "2 kg to lose", "3 more days"; null when done or unmeasured. */
export function goalToGo(goal: Goal): string | null {
  if (goal.targetValue == null || goal.reached || goal.progressFraction >= 1) {
    return null;
  }
  // A lift goal with nothing lifted yet still starts from its earlier best.
  const from = goal.kind === 'EXERCISE_TARGET' && goal.currentValue <= 0 ? (goal.startValue ?? 0) : goal.currentValue;
  const gap = Math.abs(goal.lowering ? from - goal.targetValue : goal.targetValue - from);
  const n = goalNumber(gap);
  switch (goal.kind) {
    case 'BODY_METRIC':
      return goal.currentValue > 0 ? `${n} kg to ${goal.lowering ? 'lose' : 'gain'}` : null;
    case 'EXERCISE_TARGET':
      return `${n} kg more to lift`;
    case 'HABIT_ADHERENCE':
      return `${n} more streak ${n === '1' ? 'day' : 'days'}`;
    case 'STEP_DAYS':
    case 'NUTRITION_DAYS':
    case 'WORKOUT_DAYS':
      return `${n} more ${n === '1' ? 'day' : 'days'}`;
    default:
      return `${n}${goalUnit(goal)} to go`;
  }
}

/** In a goal's last three days while still short: "3 days left · 12 km to go". */
export function goalEndingText(goal: Goal): string | null {
  if (!isEndingShort(goal)) {
    return null;
  }
  const when = goal.daysLeft === 1 ? 'Last day' : `${goal.daysLeft} days left`;
  const togo = goalToGo(goal);
  return togo ? `${when} · ${togo}` : when;
}

/** Active, in its last three days, and not there yet: the moment for "Extend a week". */
export function isEndingShort(goal: Goal): boolean {
  return (
    goal.status === 'ACTIVE' &&
    goal.daysLeft != null &&
    goal.daysLeft >= 1 &&
    goal.daysLeft <= 3 &&
    !goal.reached &&
    goal.progressFraction < 1
  );
}
