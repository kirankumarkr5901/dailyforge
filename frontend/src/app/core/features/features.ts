/**
 * Features a user can switch off for now (Settings → Features). Off means hidden from
 * the menu, Home and reminders, with their automatic points paused; the data stays and
 * comes back when switched on. Home, Workout and Settings are never switchable.
 */
export type FeatureCode =
  | 'NUTRITION'
  | 'GOALS'
  | 'FORGE'
  | 'JOBS'
  | 'SKILLS'
  | 'MOBILITY'
  | 'JOURNAL'
  | 'ASSISTANT'
  | 'REMINDERS';

export const FEATURES: readonly { code: FeatureCode; label: string; hint: string }[] = [
  {
    code: 'NUTRITION',
    label: 'Nutrition',
    hint: 'Protein, calories and macros; calorie-budget points.',
  },
  { code: 'GOALS', label: 'Goals', hint: 'Goals and their rewards.' },
  { code: 'FORGE', label: 'Forge 66', hint: 'The 66-day program.' },
  { code: 'JOBS', label: 'Jobs', hint: 'The job application tracker.' },
  { code: 'SKILLS', label: 'Skills', hint: 'Handstand, crow + L-sit, flips and AI skill plans.' },
  {
    code: 'REMINDERS',
    label: 'Reminders',
    hint: 'Things to do now and then, with a notification at their time.',
  },
  { code: 'MOBILITY', label: 'Mobility', hint: 'Guided flows and the Warm-up button.' },
  {
    code: 'JOURNAL',
    label: 'Journal',
    hint: 'The daily journal and its evening reminder on Home.',
  },
  {
    code: 'ASSISTANT',
    label: 'Ask DailyForge',
    hint: 'The AI chat button on every screen.',
  },
];
