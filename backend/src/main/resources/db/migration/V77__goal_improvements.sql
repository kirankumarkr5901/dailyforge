-- Goals round (owner request).

-- A weight goal's weight when it was set: below it means losing, above it gaining.
ALTER TABLE goal ADD COLUMN start_value NUMERIC(10, 2);
-- A habit goal that reached its streak stays reached (claimable) even if the streak
-- breaks or the end date passes before it is claimed.
ALTER TABLE goal ADD COLUMN reached_on DATE;
-- A custom goal's unit ("books"), when it counts something.
ALTER TABLE goal ADD COLUMN unit VARCHAR(20);
-- Which nutrition days a NUTRITION_DAYS goal counts.
ALTER TABLE goal ADD COLUMN nutrition_metric VARCHAR(10);
-- The day the "ends soon" push went out, so it goes once.
ALTER TABLE goal ADD COLUMN nudged_on DATE;

ALTER TABLE goal DROP CONSTRAINT ck_goal_kind;
ALTER TABLE goal ADD CONSTRAINT ck_goal_kind CHECK (kind IN (
    'HABIT_ADHERENCE', 'EXERCISE_TARGET', 'RUN_DISTANCE', 'BODY_METRIC', 'CUSTOM',
    'STEP_DAYS', 'NUTRITION_DAYS', 'WORKOUT_DAYS'));
ALTER TABLE goal ADD CONSTRAINT ck_goal_nutrition_metric
    CHECK (nutrition_metric IS NULL OR nutrition_metric IN ('PROTEIN', 'CALORIES'));

-- Running weight goals start from the weight they last read.
UPDATE goal SET start_value = current_value
    WHERE kind = 'BODY_METRIC' AND status = 'ACTIVE' AND current_value > 0;
-- Running habit goals already at their streak are reached from today.
UPDATE goal SET reached_on = CURRENT_DATE
    WHERE kind = 'HABIT_ADHERENCE' AND status = 'ACTIVE' AND target_value IS NOT NULL
      AND current_value >= target_value;
