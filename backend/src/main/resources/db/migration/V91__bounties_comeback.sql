-- Weekly bounties and the comeback quest (owner request 2026-12-21). The ghost of last month
-- is read from existing data and needs no table.

-- One row per user and week: whether the week's single reroll has been used.
CREATE TABLE bounty_week (
    user_id     UUID    NOT NULL,
    week_start  DATE    NOT NULL,
    rerolled    BOOLEAN NOT NULL DEFAULT FALSE,
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_bounty_week PRIMARY KEY (user_id, week_start),
    CONSTRAINT fk_bounty_week_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE
);

-- The week's three bounties. The target is fixed when the week is made, from the four weeks before.
CREATE TABLE bounty (
    id          UUID        NOT NULL,
    user_id     UUID        NOT NULL,
    week_start  DATE        NOT NULL,
    slot        INTEGER     NOT NULL,
    metric      VARCHAR(20) NOT NULL,
    target      INTEGER     NOT NULL,
    done_on     DATE,
    CONSTRAINT pk_bounty PRIMARY KEY (id),
    CONSTRAINT fk_bounty_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE,
    CONSTRAINT uq_bounty_slot UNIQUE (user_id, week_start, slot),
    CONSTRAINT ck_bounty_slot CHECK (slot BETWEEN 1 AND 3),
    CONSTRAINT ck_bounty_target CHECK (target > 0)
);

-- A three-day comeback after three days without movement.
CREATE TABLE comeback_quest (
    id          UUID        NOT NULL,
    user_id     UUID        NOT NULL,
    started_on  DATE        NOT NULL,
    status      VARCHAR(10) NOT NULL,
    ended_on    DATE,
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_comeback_quest PRIMARY KEY (id),
    CONSTRAINT fk_comeback_quest_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE,
    CONSTRAINT ck_comeback_quest_status CHECK (status IN ('ACTIVE', 'DONE', 'LAPSED'))
);
CREATE INDEX ix_comeback_quest_user ON comeback_quest (user_id, started_on);

INSERT INTO points_rule_config (id, user_id, rule_code, config_json, enabled, description, created_at, updated_at) VALUES
('0b1f4a10-0000-4000-8000-000000001101', NULL, 'BOUNTY', '{"points":40}', TRUE,
 'A weekly bounty done.', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
('0b1f4a10-0000-4000-8000-000000001102', NULL, 'BOUNTY_ALL', '{"points":60}', TRUE,
 'All three of a week''s bounties done.', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
('0b1f4a10-0000-4000-8000-000000001103', NULL, 'COMEBACK', '{"points":100}', TRUE,
 'A comeback quest finished.', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP);
