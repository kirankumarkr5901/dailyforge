import { LogicalDate } from '../time/logical-date';

export type FitnessTier = 'STARTING' | 'BUILDING' | 'FIT' | 'STRONG' | 'ADVANCED' | 'ELITE';

/** How a test's result reads: kg for a set of 5, reps, seconds held, or a 5 km time in seconds. */
export type FitnessUnit = 'kg' | 'reps' | 's' | 'time';

export interface FitnessTestScore {
  key: string;
  name: string;
  unit: FitnessUnit;
  result: number;
  /** The percentile among people of your age and sex, 0–100. */
  score: number;
  tier: FitnessTier;
}

export interface FitnessMilestone {
  key: string;
  test: string;
  unit: FitnessUnit;
  targetResult: number;
  targetTier: FitnessTier;
  projectedFitnessAge: number;
}

export interface FitnessTrend {
  /** Fitness age now minus then: negative is younger. */
  delta: number;
  sinceDate: LogicalDate;
}

export interface FitnessAge {
  actualAge: number | null;
  fitnessAge: number | null;
  overallScore: number | null;
  /** Highest score first. */
  tests: FitnessTestScore[];
  nextMilestone: FitnessMilestone | null;
  /** Every test is Elite: nothing to unlock, just keep it. */
  maintain: boolean;
  trend: FitnessTrend | null;
  /** What's needed before there's a number; null when there is one. */
  missing: 'BIRTH_DATE' | 'SEX' | 'TESTS' | null;
  testsDone: number;
  /** Fitness-age tests with no result yet. */
  untested: string[];
}

export type PredictionResult = 'EXACT' | 'CLOSE' | 'MISS';

export interface Prediction {
  weekStart: LogicalDate;
  workouts: number;
  km: number;
  actualWorkouts: number | null;
  actualKm: number | null;
  result: PredictionResult | null;
}

export interface PredictionStatus {
  weekStart: LogicalDate;
  canPredict: boolean;
  current: Prediction | null;
  workoutsSoFar: number;
  kmSoFar: number;
  last: Prediction | null;
  exactPoints: number;
  closePoints: number;
}

export interface RouletteOption {
  id: string;
  label: string;
  how: string | null;
  own: boolean;
}

export interface RouletteSpin {
  date: LogicalDate;
  label: string;
  how: string | null;
  spins: number;
  spinsLeft: number;
}

export interface RouletteStatus {
  options: RouletteOption[];
  today: RouletteSpin | null;
}

export type TrophyGroup = 'LIFT' | 'RUN' | 'BENCHMARK';

export interface TrophyMark {
  on: LogicalDate;
  value: number;
  text: string;
}

export interface Trophy {
  key: string;
  group: TrophyGroup;
  title: string;
  gold: TrophyMark;
  silver: TrophyMark | null;
}

export interface CoachToday {
  date: LogicalDate;
  voice: 'STANDARD' | 'SERGEANT' | 'ZEN' | 'SARCASTIC';
  missedYesterday: boolean;
  trainingDays: number;
  trainedToday: boolean;
  birthday: boolean;
}
