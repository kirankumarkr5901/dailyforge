-- The Gauntlet (owner design 2026-12-23): on one or two surprise days a week a sealed card
-- holds a hard challenge, gone at midnight. About once a month it holds a habit to try for 7 days.
CREATE TABLE gauntlet_day (
    user_id       UUID         NOT NULL,
    on_date       DATE         NOT NULL,
    closes_on     DATE         NOT NULL,
    challenge_key VARCHAR(60)  NOT NULL,
    title         VARCHAR(160),
    how           VARCHAR(300),
    icon          VARCHAR(40),
    status        VARCHAR(10)  NOT NULL DEFAULT 'DEALT',
    opened        BOOLEAN      NOT NULL DEFAULT FALSE,
    swapped       BOOLEAN      NOT NULL DEFAULT FALSE,
    pushed        BOOLEAN      NOT NULL DEFAULT FALSE,
    score         INTEGER,
    beat_best     BOOLEAN      NOT NULL DEFAULT FALSE,
    habit_id      UUID,
    trial_from    DATE,
    CONSTRAINT pk_gauntlet_day PRIMARY KEY (user_id, on_date),
    CONSTRAINT fk_gauntlet_day_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE,
    CONSTRAINT fk_gauntlet_day_habit FOREIGN KEY (habit_id) REFERENCES habit (id) ON DELETE SET NULL,
    CONSTRAINT ck_gauntlet_day_status CHECK (status IN ('DEALT', 'DONE', 'DODGED', 'TRIAL', 'KEPT', 'DROPPED'))
);

-- The user's own challenges, mixed in with the built-in ones.
CREATE TABLE user_gauntlet (
    id         UUID         NOT NULL,
    user_id    UUID         NOT NULL,
    text       VARCHAR(160) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_user_gauntlet PRIMARY KEY (id),
    CONSTRAINT fk_user_gauntlet_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE
);
CREATE INDEX ix_user_gauntlet_user ON user_gauntlet (user_id);

INSERT INTO points_rule_config (id, user_id, rule_code, config_json, enabled, description, created_at, updated_at) VALUES
('0b1f4a10-0000-4000-8000-000000001401', NULL, 'GAUNTLET_DONE', '{"points":50}', TRUE,
 'A Gauntlet challenge finished, or a habit trial seen through.', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
('0b1f4a10-0000-4000-8000-000000001402', NULL, 'GAUNTLET_BEST', '{"points":50}', TRUE,
 'Beating your own best on a Gauntlet challenge.', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP);
