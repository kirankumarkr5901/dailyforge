import { PointsEnvelope } from '../points/points.types';
import { LogicalDate } from '../time/logical-date';

export type AdventureKind = 'TREK' | 'RACE_5K' | 'RACE_10K' | 'RACE_HALF' | 'CLIMB';

export const ADVENTURE_KINDS: { value: AdventureKind; label: string }[] = [
  { value: 'TREK', label: 'Trek or hike' },
  { value: 'RACE_5K', label: '5K race' },
  { value: 'RACE_10K', label: '10K race' },
  { value: 'RACE_HALF', label: 'Half marathon' },
  { value: 'CLIMB', label: 'Climb' },
];

export interface ReadinessCheck {
  measure: string;
  label: string;
  current: number;
  goal: number;
  unit: string;
  met: boolean;
}

export interface Adventure {
  id: string;
  name: string;
  kind: AdventureKind;
  onDate: LogicalDate;
  daysToGo: number;
  past: boolean;
  readiness: number;
  checks: ReadinessCheck[];
  trainNext: string | null;
}

export interface BucketItem {
  id: string;
  title: string;
  doneOn: LogicalDate | null;
  photoId: string | null;
  photoUrl: string | null;
  note: string | null;
}

export type DareStatus = 'OFFERED' | 'ACCEPTED' | 'PASSED' | 'DONE';

export interface Dare {
  weekStart: LogicalDate;
  /** Null from Monday to Thursday when there was no dare last weekend. */
  text: string | null;
  status: DareStatus | null;
  doneOn: LogicalDate | null;
  /** Friday to Sunday. */
  open: boolean;
  nextOn: LogicalDate;
}

export interface OwnDare {
  id: string;
  text: string;
}

export interface CampaignChapter {
  number: number;
  title: string;
  /** Null for chapters not reached yet. */
  story: string | null;
  objective: string;
  target: number;
  goal: string;
  progress: number;
  finishedOn: LogicalDate | null;
  current: boolean;
}

/** What a finished chapter took: its days, and what was logged on them. */
export interface ChapterDetail {
  number: number;
  from: LogicalDate;
  to: LogicalDate;
  days: number;
  summary: string;
  lines: { date: LogicalDate; text: string }[];
}

export interface CampaignStatus {
  season: number;
  startedOn: LogicalDate;
  finishedOn: LogicalDate | null;
  chapters: CampaignChapter[];
  chapterPoints: number;
}

export interface LiveEvent {
  key: string;
  name: string;
  badge: string;
  goal: string;
  start: LogicalDate;
  end: LogicalDate;
  daysLeft: number;
  progress: number;
  target: number;
  finished: boolean;
}

export interface UpcomingEvent {
  key: string;
  name: string;
  goal: string;
  start: LogicalDate;
  end: LogicalDate;
}

export interface EventBadge {
  key: string;
  name: string;
  badge: string;
  year: number;
  finishedOn: LogicalDate;
}

export interface EventStatus {
  live: LiveEvent[];
  upcoming: UpcomingEvent[];
  badges: EventBadge[];
  points: number;
}

export type BountyMetric =
  | 'WORKOUTS' | 'VOLUME_KG' | 'RUN_KM' | 'MOBILITY' | 'STEPS'
  | 'PROTEIN_DAYS' | 'HABIT_TICKS' | 'JOURNAL_DAYS' | 'SKILL_DAYS';

export interface Bounty {
  id: string;
  slot: number;
  metric: BountyMetric;
  label: string;
  unit: string;
  target: number;
  progress: number;
  done: boolean;
}

export interface BountyWeek {
  weekStart: LogicalDate;
  weekEnd: LogicalDate;
  bounties: Bounty[];
  rerollUsed: boolean;
  pointsEach: number;
  pointsAll: number;
  allDone: boolean;
}

export type ComebackStepState = 'DONE' | 'TODAY' | 'UPCOMING' | 'MISSED';

export interface ComebackStep {
  day: number;
  on: LogicalDate;
  ask: string;
  state: ComebackStepState;
}

export interface ComebackQuest {
  id: string;
  startedOn: LogicalDate;
  status: 'ACTIVE' | 'DONE' | 'LAPSED';
  steps: ComebackStep[];
  points: number;
}

export interface AdventureOverview {
  today: LogicalDate;
  adventures: Adventure[];
  bucket: BucketItem[];
  dare: Dare;
  ownDares: OwnDare[];
  campaign: CampaignStatus;
  bounties: BountyWeek;
  comeback: ComebackQuest | null;
  events: EventStatus;
}

export interface OverviewResponse {
  overview: AdventureOverview;
  /** Set when something was reached since the last look. */
  points: PointsEnvelope | null;
}

export interface AdventureHomeCard {
  dare: Dare;
  next: Adventure | null;
  comeback: ComebackQuest | null;
  gauntlet: GauntletHomeLine | null;
}

/** Home's line for the Gauntlet: today's card, or a habit trial that needs an answer. */
export interface GauntletHomeLine {
  open: boolean;
  title: string | null;
  trialOver: string | null;
}

export interface Finisher {
  key: string;
  title: string;
  how: string;
  minutes: number;
}

export interface MysteryCard {
  date: LogicalDate;
  gymDay: boolean;
  opened: boolean;
  done: boolean;
  finisher: Finisher | null;
  points: number;
}

export interface EnvelopeResponse {
  points: PointsEnvelope;
}
