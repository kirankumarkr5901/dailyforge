-- Spare exercises now have a day of their own in the day picker and earn points like
-- any other day (owner decision), so the separate spare bonus from V55 is switched off.
UPDATE points_rule_config SET enabled = FALSE, updated_at = CURRENT_TIMESTAMP
 WHERE rule_code = 'SPARE_EXERCISE' AND user_id IS NULL;
