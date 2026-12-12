import { LogicalDate } from '../time/logical-date';

export interface FitnessAgePart {
  key: string;
  title: string;
  matchedAge: number;
}

export interface FitnessAge {
  age: number | null;
  fitnessAge: number | null;
  parts: FitnessAgePart[];
  /** What's needed before there's a number; null when there is one. */
  missing: 'BIRTH_DATE' | 'SEX' | 'TESTS' | null;
  testsDone: number;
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
