-- Flexible habits (owner decisions 2026-12-29).
-- "3 times a week": set for a weekly habit, NULL for one with fixed days.
ALTER TABLE habit ADD COLUMN times_per_week INTEGER;
ALTER TABLE habit ADD CONSTRAINT ck_habit_times_per_week CHECK (times_per_week IS NULL OR times_per_week BETWEEN 1 AND 6);

-- The target each week was played for, so changing it never rewrites weeks already lived.
CREATE TABLE habit_week_target (
    habit_id   UUID    NOT NULL,
    from_week  DATE    NOT NULL,
    times      INTEGER NOT NULL,
    CONSTRAINT pk_habit_week_target PRIMARY KEY (habit_id, from_week),
    CONSTRAINT fk_habit_week_target_habit FOREIGN KEY (habit_id) REFERENCES habit (id) ON DELETE CASCADE
);

-- Days off for one habit, or for all of them when habit_id is NULL.
CREATE TABLE habit_pause (
    id          UUID NOT NULL,
    user_id     UUID NOT NULL,
    habit_id    UUID,
    from_date   DATE NOT NULL,
    to_date     DATE NOT NULL,
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_habit_pause PRIMARY KEY (id),
    CONSTRAINT fk_habit_pause_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE,
    CONSTRAINT fk_habit_pause_habit FOREIGN KEY (habit_id) REFERENCES habit (id) ON DELETE CASCADE,
    CONSTRAINT ck_habit_pause_dates CHECK (to_date >= from_date)
);
CREATE INDEX ix_habit_pause_user ON habit_pause (user_id, to_date);
