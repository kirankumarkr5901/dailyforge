-- Want list (owner design 2026-12-23): write down what you feel like buying, wait 7, 14 or
-- 30 days by price, then decide. Prices are whole rupees.
CREATE TABLE reward_want (
    id          UUID         NOT NULL,
    user_id     UUID         NOT NULL,
    name        VARCHAR(120) NOT NULL,
    price       INTEGER      NOT NULL,
    added_on    DATE         NOT NULL,
    ask_on      DATE         NOT NULL,
    status      VARCHAR(10)  NOT NULL DEFAULT 'WAITING',
    decided_on  DATE,
    reward_id   UUID,
    notified_on DATE,
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_reward_want PRIMARY KEY (id),
    CONSTRAINT fk_reward_want_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE,
    CONSTRAINT fk_reward_want_reward FOREIGN KEY (reward_id) REFERENCES reward (id) ON DELETE SET NULL,
    CONSTRAINT ck_reward_want_price CHECK (price > 0),
    CONSTRAINT ck_reward_want_status CHECK (status IN ('WAITING', 'DROPPED', 'BOUGHT', 'EARNING'))
);
CREATE INDEX ix_reward_want_user ON reward_want (user_id, status, ask_on);

INSERT INTO points_rule_config (id, user_id, rule_code, config_json, enabled, description, created_at, updated_at) VALUES
('0b1f4a10-0000-4000-8000-000000001301', NULL, 'WANT_RATE', '{"rupeesPerPoint":10}', TRUE,
 'Want list: how many rupees one point stands for when a want becomes a reward.', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP);
