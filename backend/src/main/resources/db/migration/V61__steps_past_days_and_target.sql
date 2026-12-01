-- Steps for a missed day can be filled in later (owner request), but only the day itself
-- or the day after earns the target's points. reached_on is the day the count first
-- reached the target (cleared if it drops below). Rows already at or over the target keep
-- their points: they count as reached on their own day.
ALTER TABLE daily_steps ADD COLUMN reached_on DATE;
UPDATE daily_steps SET reached_on = occurred_on WHERE steps >= 8000;

-- Each person's own daily steps target (owner request: changeable, like water).
ALTER TABLE user_settings ADD COLUMN steps_target INTEGER NOT NULL DEFAULT 8000;
ALTER TABLE user_settings ADD CONSTRAINT ck_user_settings_steps_target CHECK (steps_target BETWEEN 1000 AND 50000);

UPDATE points_rule_config
   SET description = 'Paid once a day when the day''s steps reach the person''s target (8,000 unless changed), entered that day or the next.',
       updated_at = CURRENT_TIMESTAMP
 WHERE rule_code = 'STEPS_TARGET' AND user_id IS NULL;
