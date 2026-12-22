-- Goals round (owner request 2026-12-22): a "why" line, an ending shown once, why a goal was
-- missed, lift goals measured from the starting best, and year goals with quarterly checkpoints.

ALTER TABLE goal ADD COLUMN why VARCHAR(200);
ALTER TABLE goal ADD COLUMN ended_on DATE;
ALTER TABLE goal ADD COLUMN ending_seen BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE goal ADD COLUMN miss_reason VARCHAR(20);
ALTER TABLE goal ADD COLUMN year_goal BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE goal ADD CONSTRAINT ck_goal_miss_reason
    CHECK (miss_reason IS NULL OR miss_reason IN ('TOO_BIG', 'NO_TIME', 'INJURY', 'LOST_INTEREST'));

-- Goals that ended before this never pop up a story; it can still be opened from History.
UPDATE goal SET ending_seen = TRUE WHERE status <> 'ACTIVE';
UPDATE goal SET ended_on = CAST(completed_at AS DATE) WHERE completed_at IS NOT NULL;
UPDATE goal SET ended_on = end_date WHERE status = 'FAILED';

-- Running lift goals get the best lift from before they started, so their bar is honest too.
UPDATE goal SET start_value = (
    SELECT MAX(s.total_weight_kg) FROM workout_set s JOIN workout_session sess ON sess.id = s.session_id
    WHERE sess.user_id = goal.user_id AND s.exercise_id = goal.exercise_id AND s.deleted_at IS NULL
      AND sess.occurred_on < goal.start_date)
WHERE kind = 'EXERCISE_TARGET' AND status = 'ACTIVE' AND start_value IS NULL;

-- Only the checkpoints reached; their dates and targets are worked out from the goal.
CREATE TABLE goal_checkpoint (
    goal_id     UUID     NOT NULL,
    quarter     INTEGER  NOT NULL,
    reached_on  DATE     NOT NULL,
    CONSTRAINT pk_goal_checkpoint PRIMARY KEY (goal_id, quarter),
    CONSTRAINT fk_goal_checkpoint_goal FOREIGN KEY (goal_id) REFERENCES goal (id) ON DELETE CASCADE,
    CONSTRAINT ck_goal_checkpoint_quarter CHECK (quarter BETWEEN 1 AND 4)
);

INSERT INTO points_rule_config (id, user_id, rule_code, config_json, enabled, description, created_at, updated_at) VALUES
('0b1f4a10-0000-4000-8000-000000001201', NULL, 'GOAL_CHECKPOINT', '{"points":50}', TRUE,
 'A year goal''s quarterly checkpoint reached by its date.', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP);
