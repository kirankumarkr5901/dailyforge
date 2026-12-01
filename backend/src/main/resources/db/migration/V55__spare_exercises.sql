-- Spare exercises (owner request): a plan's Extras become "Spare", shown on the workout
-- screen as "If you have time". Each spare exercise logged with at least one set on a day
-- earns a bonus, up to a few a day.
INSERT INTO points_rule_config (id, user_id, rule_code, config_json, enabled, description, created_at, updated_at) VALUES
('0b1f4a10-0000-4000-8000-0000000000e1', NULL, 'SPARE_EXERCISE',
 '{"points":3,"maxPerDay":3}', TRUE,
 'A spare exercise (from the plan''s Spare list, not that day''s) with at least one set; up to 3 a day.',
 CURRENT_TIMESTAMP, CURRENT_TIMESTAMP);
