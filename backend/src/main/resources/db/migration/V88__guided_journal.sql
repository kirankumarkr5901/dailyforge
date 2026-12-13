-- Guided journal (owner decisions 2026-12-13).
--
-- Tonight's page: a mood (1 Ash .. 5 On fire), then up to three questions picked from the
-- day, answered with a tap and an optional line. Finishing them writes the entry's note
-- from the answers and pays the usual JOURNAL_DAY points; the mood alone pays nothing.
-- A sticker is picked from the day when the page is finished.

ALTER TABLE journal_entry ADD COLUMN mood SMALLINT;
ALTER TABLE journal_entry ADD CONSTRAINT ck_journal_entry_mood CHECK (mood IS NULL OR mood BETWEEN 1 AND 5);
ALTER TABLE journal_entry ADD COLUMN guided_done BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE journal_entry ADD COLUMN sticker VARCHAR(20);

-- One row per answered question, kept so the Sunday page can spot patterns
-- ("Reading skipped 3 times, twice because you were tired").
CREATE TABLE journal_answer (
    user_id     UUID          NOT NULL,
    entry_date  DATE          NOT NULL,
    position    INTEGER       NOT NULL,
    kind        VARCHAR(12)   NOT NULL,
    subject     VARCHAR(120),
    question    VARCHAR(200)  NOT NULL,
    answer      VARCHAR(80)   NOT NULL,
    note        VARCHAR(300),
    CONSTRAINT pk_journal_answer PRIMARY KEY (user_id, entry_date, position),
    CONSTRAINT fk_journal_answer_entry FOREIGN KEY (user_id, entry_date)
        REFERENCES journal_entry (user_id, entry_date) ON DELETE CASCADE
);

-- "One thing for next week?", picked on the Sunday page; the next Sunday's page asks how it went.
CREATE TABLE journal_week_focus (
    user_id     UUID          NOT NULL,
    week_start  DATE          NOT NULL,
    focus       VARCHAR(120)  NOT NULL,
    result      VARCHAR(20),
    updated_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_journal_week_focus PRIMARY KEY (user_id, week_start),
    CONSTRAINT fk_journal_week_focus_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE
);
