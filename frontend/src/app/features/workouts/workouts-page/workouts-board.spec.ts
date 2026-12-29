import { describe, expect, it } from 'vitest';

import { ExerciseBoardEntry, WorkoutPlan, WorkoutSet } from '../../../core/workouts/workouts.types';
import {
  WARMUP_SECONDS,
  dayOptionsOf,
  dayProgress,
  filterByMuscle,
  muscleGroupSections,
  muscleGroupsOf,
  openExercises,
  sortByStatus,
  statusOf,
  statusSections,
  timeEstimate,
} from './workouts-board';

const set = {} as WorkoutSet;

function entry(id: string, over: Partial<ExerciseBoardEntry> = {}): ExerciseBoardEntry {
  return {
    exerciseId: id,
    name: id,
    muscleGroups: [],
    sets: [],
    completedAt: null,
    targetSets: null,
    targetReps: null,
    targetRepsMax: null,
    notes: null,
    restSeconds: null,
    supersetPartnerId: null,
    ...over,
  } as unknown as ExerciseBoardEntry;
}

describe('workouts board', () => {
  const todo = entry('todo');
  const started = entry('started', { sets: [set] });
  const done = entry('done', { sets: [set], completedAt: '2026-12-12T10:00:00Z' });

  it('knows where each exercise has got to', () => {
    expect(statusOf(todo)).toBe('todo');
    expect(statusOf(started)).toBe('in-progress');
    expect(statusOf(done)).toBe('done');
  });

  it('puts in progress first and finished last', () => {
    expect(sortByStatus([done, todo, started]).map((e) => e.exerciseId)).toEqual(['started', 'todo', 'done']);
  });

  it('drops empty sections and keeps superset partners together', () => {
    const a = entry('a', { supersetPartnerId: 'c' });
    const b = entry('b');
    const c = entry('c', { supersetPartnerId: 'a' });
    const sections = statusSections([a, b, c]);
    expect(sections.map((s) => s.status)).toEqual(['todo']);
    expect(sections[0].exercises.map((e) => e.exerciseId)).toEqual(['a', 'c', 'b']);
  });

  it('opens what is started, else the first one left, and folds the rest', () => {
    const none = () => false;
    const a = entry('a', { supersetPartnerId: 'c' });
    const b = entry('b');
    const c = entry('c', { supersetPartnerId: 'a' });
    expect([...openExercises([a, c, b, done], {}, none)]).toEqual(['a', 'c']);
    expect([...openExercises([started, a, c, b], {}, none)]).toEqual(['started']);
    expect([...openExercises([a, c, b], {}, (id) => id === 'b')]).toEqual(['b']);
    expect(openExercises([done], {}, none).size).toBe(0);
    // Tapped open or shut by hand, until that exercise moves on.
    expect([...openExercises([started, b], { b: { status: 'todo', open: true } }, none)]).toEqual(['started', 'b']);
    expect(openExercises([started], { started: { status: 'in-progress', open: false } }, none).size).toBe(0);
    expect(openExercises([done], { done: { status: 'todo', open: true } }, none).size).toBe(0);
  });

  it('filters and groups by muscle, with Other last', () => {
    const chest = entry('bench', { muscleGroups: ['chest', 'triceps'] });
    const none = entry('mystery');
    const arms = entry('curl', { muscleGroups: ['biceps'] });
    expect(muscleGroupsOf([chest, none, arms])).toEqual(['biceps', 'chest', 'triceps']);
    expect(filterByMuscle([chest, none, arms], 'triceps').map((e) => e.exerciseId)).toEqual(['bench']);
    expect(filterByMuscle([chest, none], null)).toHaveLength(2);
    expect(muscleGroupSections([none, chest, arms]).map((s) => s.group)).toEqual(['chest', 'biceps', 'Other']);
  });

  it('lists plan days with Spare last', () => {
    const plan = { dayLabels: ['Push', 'Pull'] } as WorkoutPlan;
    expect(dayOptionsOf(plan)).toEqual([
      { value: '1', label: 'Push' },
      { value: '2', label: 'Pull' },
      { value: '0', label: 'Spare' },
    ]);
    expect(dayOptionsOf(null)).toEqual([]);
  });

  it('counts finished exercises for progress', () => {
    const progress = dayProgress([todo, started, done]);
    expect(progress).toMatchObject({ done: 1, total: 3, percentLabel: '33%' });
    expect(progress.percent).toBeCloseTo(33.333, 2);
    expect(dayProgress([]).percent).toBe(0);
  });

  it('estimates the session, warm-up included until it starts', () => {
    expect(timeEstimate([], 90, true, 0)).toBeNull();
    // One exercise, 3 sets of 10: 3 x 50 s work + 2 x 90 s rest + 90 s changeover + warm-up.
    const fresh = timeEstimate([entry('x')], 90, false, 0)!;
    expect(fresh.totalMinutes).toBe(Math.round((WARMUP_SECONDS + 150 + 180 + 90) / 60));
    expect(fresh.leftMinutes).toBe(fresh.totalMinutes);
    expect(fresh.doneBy).toBeNull();
    const finished = timeEstimate([done], 90, true, 0)!;
    expect(finished.leftMinutes).toBe(0);
    expect(finished.doneBy).toBeNull();
  });
});
