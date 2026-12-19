-- Treat meals (owner design 2026-12-19): earned by hitting both protein and calories on
-- 10 of 14 days, used within 7 days for 250 points and +700 kcal that day, postponed
-- once to the next week where 5 of 7 days keep it.
CREATE TABLE treat_meal (
    id         UUID    NOT NULL,
    user_id    UUID    NOT NULL,
    earned_on  DATE    NOT NULL,
    use_from   DATE    NOT NULL,
    use_by     DATE    NOT NULL,
    postponed  BOOLEAN NOT NULL DEFAULT FALSE,
    used_on    DATE,
    cost       INTEGER,
    extra_kcal INTEGER,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_treat_meal PRIMARY KEY (id),
    CONSTRAINT fk_treat_meal_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE
);
CREATE INDEX ix_treat_meal_user ON treat_meal (user_id, earned_on);

INSERT INTO points_rule_config (id, user_id, rule_code, config_json, enabled, description, created_at, updated_at) VALUES
('0b1f4a10-0000-4000-8000-000000001001', NULL, 'TREAT_MEAL', '{"points":250,"extraKcal":700}', TRUE,
 'A treat meal: its price in points and the extra calories it adds to that day.', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP);
