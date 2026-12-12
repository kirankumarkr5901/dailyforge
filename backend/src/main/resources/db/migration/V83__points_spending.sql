-- Ways to spend points (owner decision, 2026-12-12): stakes on a weekly goal, streak
-- freezes, saving toward a big reward, a mystery box, rewards with a condition, and
-- penalties for a missed gym day, a paid skip and a missed goal deadline.

-- One bet a week on a weekly goal. The stake leaves the balance when placed; hitting the
-- goal pays back double. metric: WORKOUTS (days trained), RUNS (runs logged), RUN_KM.
CREATE TABLE stake (
    id          UUID          NOT NULL,
    user_id     UUID          NOT NULL,
    week_start  DATE          NOT NULL,
    metric      VARCHAR(20)   NOT NULL,
    target      NUMERIC(8, 2) NOT NULL,
    amount      INTEGER       NOT NULL,
    status      VARCHAR(10)   NOT NULL,
    settled_on  DATE,
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_stake PRIMARY KEY (id),
    CONSTRAINT fk_stake_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE,
    CONSTRAINT uq_stake_week UNIQUE (user_id, week_start),
    CONSTRAINT ck_stake_metric CHECK (metric IN ('WORKOUTS', 'RUNS', 'RUN_KM')),
    CONSTRAINT ck_stake_status CHECK (status IN ('ACTIVE', 'WON', 'LOST')),
    CONSTRAINT ck_stake_amount CHECK (amount > 0)
);

-- A day a streak is protected on. kind HABIT covers challenges too (a challenge is a
-- habit underneath); kind FORGE is the Forge 66 streak and has no target.
CREATE TABLE streak_freeze (
    id          UUID          NOT NULL,
    user_id     UUID          NOT NULL,
    kind        VARCHAR(10)   NOT NULL,
    target_id   UUID,
    frozen_on   DATE          NOT NULL,
    cost        INTEGER       NOT NULL,
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_streak_freeze PRIMARY KEY (id),
    CONSTRAINT fk_streak_freeze_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE,
    CONSTRAINT ck_streak_freeze_kind CHECK (kind IN ('HABIT', 'FORGE'))
);
CREATE INDEX ix_streak_freeze_user ON streak_freeze (user_id, frozen_on);

-- Points set aside toward one reward: positive puts in, negative takes out. Entries are
-- marked with the redemption that used them, and freed again if it is refunded.
CREATE TABLE reward_saving (
    id             UUID          NOT NULL,
    reward_id      UUID          NOT NULL,
    user_id        UUID          NOT NULL,
    amount         INTEGER       NOT NULL,
    occurred_on    DATE          NOT NULL,
    redemption_id  UUID,
    created_at     TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_reward_saving PRIMARY KEY (id),
    CONSTRAINT fk_reward_saving_reward FOREIGN KEY (reward_id) REFERENCES reward (id) ON DELETE CASCADE,
    CONSTRAINT fk_reward_saving_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE
);
CREATE INDEX ix_reward_saving_reward ON reward_saving (reward_id, redemption_id);

-- A condition a reward needs as well as points, e.g. 150 km run since it was last taken.
ALTER TABLE reward ADD COLUMN condition_metric VARCHAR(20);
ALTER TABLE reward ADD COLUMN condition_target NUMERIC(8, 2);
ALTER TABLE reward ADD COLUMN condition_ref VARCHAR(60);

-- A mystery box pick, and how much of the price came out of savings.
ALTER TABLE reward_redemption ADD COLUMN is_mystery BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE reward_redemption ADD COLUMN from_savings INTEGER NOT NULL DEFAULT 0;

-- Gym weekdays (a schedule bitmask like habits'). A picked day with no workout logged
-- costs points, unless it was skipped. Only days from since_date on count.
CREATE TABLE gym_schedule (
    user_id     UUID          NOT NULL,
    days        INTEGER       NOT NULL,
    since_date  DATE          NOT NULL,
    updated_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_gym_schedule PRIMARY KEY (user_id),
    CONSTRAINT fk_gym_schedule_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE
);

-- A gym day skipped on purpose: free (one rest swap a week) or paid.
CREATE TABLE gym_skip_day (
    id          UUID          NOT NULL,
    user_id     UUID          NOT NULL,
    skip_date   DATE          NOT NULL,
    cost        INTEGER       NOT NULL,
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_gym_skip_day PRIMARY KEY (id),
    CONSTRAINT fk_gym_skip_day_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE,
    CONSTRAINT uq_gym_skip_day UNIQUE (user_id, skip_date)
);

-- What missing a goal's deadline costs, fixed when the goal is created.
ALTER TABLE goal ADD COLUMN miss_penalty INTEGER NOT NULL DEFAULT 0;

INSERT INTO points_rule_config (id, user_id, rule_code, config_json, enabled, description, created_at, updated_at) VALUES
('0b1f4a10-0000-4000-8000-000000000c01', NULL, 'STAKE',
 '{"minAmount":10,"payoutMultiplier":2}', TRUE,
 'A bet on this week''s goal, placed Monday or Tuesday. Hit it and get double back; miss it and lose the stake.',
 CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
('0b1f4a10-0000-4000-8000-000000000c02', NULL, 'STREAK_FREEZE',
 '{"points":150,"perMonth":2}', TRUE,
 'Protects one streak for one day (today or yesterday). At most 2 a month.',
 CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
('0b1f4a10-0000-4000-8000-000000000c03', NULL, 'MYSTERY_BOX',
 '{"points":60}', TRUE,
 'A random reward from your own list, for a set price.',
 CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
('0b1f4a10-0000-4000-8000-000000000c04', NULL, 'GYM_MISSED',
 '{"points":30}', TRUE,
 'A picked gym weekday with no workout logged and no skip.',
 CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
('0b1f4a10-0000-4000-8000-000000000c05', NULL, 'GYM_SKIP',
 '{"points":10,"freePerWeek":1}', TRUE,
 'Skipping a picked gym day on purpose. The first skip each week is a free rest swap.',
 CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
('0b1f4a10-0000-4000-8000-000000000c06', NULL, 'GOAL_MISSED',
 '{"percent":5}', TRUE,
 'A goal whose deadline passes undone costs this share of its payout, fixed when the goal is made.',
 CURRENT_TIMESTAMP, CURRENT_TIMESTAMP);
