-- Skipping one exercise of a plan day (owner request): it counts toward finishing the
-- session, without any sets. At most half the day's exercises can be skipped.
ALTER TABLE workout_exercise_completion ADD COLUMN skipped BOOLEAN NOT NULL DEFAULT FALSE;
-- Optional: why it was skipped.
ALTER TABLE workout_exercise_completion ADD COLUMN skip_reason VARCHAR(20);
ALTER TABLE workout_exercise_completion ADD CONSTRAINT ck_workout_exercise_completion_skip_reason
    CHECK (skip_reason IS NULL OR skip_reason IN ('MACHINE_TAKEN', 'PAIN', 'NO_TIME', 'NOT_TODAY'));
