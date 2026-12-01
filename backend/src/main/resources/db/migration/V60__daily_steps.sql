-- Daily steps (owner request): typed in from the phone's own step counter, one number a
-- day. They feed the daily burn estimate, and reaching the target pays like water does.
CREATE TABLE daily_steps (
    user_id      UUID    NOT NULL,
    occurred_on  DATE    NOT NULL,
    steps        INTEGER NOT NULL,
    updated_at   TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_daily_steps PRIMARY KEY (user_id, occurred_on),
    CONSTRAINT fk_daily_steps_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE,
    CONSTRAINT ck_daily_steps CHECK (steps BETWEEN 0 AND 100000)
);

INSERT INTO points_rule_config (id, user_id, rule_code, config_json, enabled, description, created_at, updated_at) VALUES
('0b1f4a10-0000-4000-8000-0000000000f1', NULL, 'STEPS_TARGET',
 '{"points":15,"target":8000}', TRUE,
 'Paid once a day when the day''s steps reach the target (8,000).',
 CURRENT_TIMESTAMP, CURRENT_TIMESTAMP);
