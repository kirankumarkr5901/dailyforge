-- Journal (owner request): one entry per day, a free note plus two optional prompts
-- ("One win today?" and a gratitude line). Private: never sent to the AI.
CREATE TABLE journal_entry (
    user_id          UUID          NOT NULL,
    entry_date       DATE          NOT NULL,
    note             VARCHAR(5000) NOT NULL,
    win              VARCHAR(300)  NOT NULL,
    grateful         VARCHAR(300)  NOT NULL,
    -- The user's day when the entry first counted (20+ characters). Points are paid only
    -- for an entry written on its day or the day after, so back-filling old days is free.
    first_written_on DATE,
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_journal_entry PRIMARY KEY (user_id, entry_date),
    CONSTRAINT fk_journal_entry_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE
);

ALTER TABLE points_entry DROP CONSTRAINT ck_points_entry_category;
ALTER TABLE points_entry ADD CONSTRAINT ck_points_entry_category CHECK (category IN
    ('WORKOUT', 'RUN', 'HABIT', 'ACTIVITY', 'GOAL', 'JOB', 'REWARD', 'BADGE', 'FORGE', 'NUTRITION', 'JOURNAL', 'ADJUSTMENT'));

INSERT INTO points_rule_config (id, user_id, rule_code, config_json, enabled, description, created_at, updated_at) VALUES
('0b1f4a10-0000-4000-8000-0000000000d1', NULL, 'JOURNAL_DAY',
 '{"points":5,"minChars":20}', TRUE,
 'A journal entry of 20+ characters, written on its day or the day after.',
 CURRENT_TIMESTAMP, CURRENT_TIMESTAMP);
