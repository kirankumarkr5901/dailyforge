-- Exercise challenges and treadmill details (owner decisions 2026-12-12).
--
-- An exercise challenge is a 30-day challenge for any timed or rep exercise (plank, dead
-- hang, push-ups...). Day 1 is a max test; each later day has a target that climbs from
-- 50% to 150% of it. Days 7, 14, 21 and 28 are optional rest: training then counts like
-- any day, and skipping them never breaks the run. It still owns a daily
-- habit underneath (so the run and streak freezes work as for any challenge), but that
-- habit is hidden from the Habits board: a day only counts when the target is hit.

ALTER TABLE challenge ADD COLUMN kind VARCHAR(10) NOT NULL DEFAULT 'TICK';
ALTER TABLE challenge ADD COLUMN exercise_id UUID;
ALTER TABLE challenge ADD COLUMN unit VARCHAR(10);
ALTER TABLE challenge ADD CONSTRAINT fk_challenge_exercise FOREIGN KEY (exercise_id) REFERENCES exercise (id) ON DELETE SET NULL;
ALTER TABLE challenge ADD CONSTRAINT ck_challenge_unit CHECK (unit IS NULL OR unit IN ('SECONDS', 'REPS'));
ALTER TABLE challenge ADD COLUMN test_value INTEGER;
ALTER TABLE challenge ADD CONSTRAINT ck_challenge_kind CHECK (kind IN ('TICK', 'EXERCISE'));

ALTER TABLE habit ADD COLUMN hidden BOOLEAN NOT NULL DEFAULT FALSE;

-- The best hold (seconds) or reps logged for a challenge on a day, and the target then.
CREATE TABLE challenge_attempt (
    id            UUID        NOT NULL,
    challenge_id  UUID        NOT NULL,
    on_date       DATE        NOT NULL,
    day_number    INTEGER     NOT NULL,
    amount        INTEGER     NOT NULL,
    target        INTEGER,
    met           BOOLEAN     NOT NULL,
    created_at    TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at    TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_challenge_attempt PRIMARY KEY (id),
    CONSTRAINT fk_challenge_attempt_challenge FOREIGN KEY (challenge_id) REFERENCES challenge (id) ON DELETE CASCADE,
    CONSTRAINT uq_challenge_attempt_day UNIQUE (challenge_id, on_date),
    CONSTRAINT ck_challenge_attempt_value CHECK (amount >= 0)
);

INSERT INTO points_rule_config (id, user_id, rule_code, config_json, enabled, description, created_at, updated_at) VALUES
('0b1f4a10-0000-4000-8000-000000000f01', NULL, 'EXERCISE_CHALLENGE', '{"finishPoints":300}', TRUE,
 'Finishing a 30-day exercise challenge.', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP);

-- Treadmill details on a timed cardio set: all optional, typed from the machine's screen.
ALTER TABLE workout_set ADD COLUMN incline_pct NUMERIC(4, 1);
ALTER TABLE workout_set ADD COLUMN speed_kmh NUMERIC(4, 1);
ALTER TABLE workout_set ADD COLUMN distance_km NUMERIC(6, 2);
ALTER TABLE workout_set ADD CONSTRAINT ck_workout_set_cardio CHECK (
    (incline_pct IS NULL OR incline_pct BETWEEN 0 AND 40)
    AND (speed_kmh IS NULL OR speed_kmh BETWEEN 0 AND 30)
    AND (distance_km IS NULL OR distance_km BETWEEN 0 AND 200)
);
