-- Reminders (owner request): things to do now and then, like every weekday, every other
-- Sunday, the 2nd weekend of the month, or on a date. Each one sends a push at its own
-- time and shows on Home until it is done; ticking it off on its day pays a few points.

CREATE TABLE reminder (
    id              UUID         NOT NULL,
    user_id         UUID         NOT NULL,
    title           VARCHAR(80)  NOT NULL,
    notes           VARCHAR(300),
    -- DAYS: chosen weekdays every N weeks; MONTH_DATE: a day of the month;
    -- MONTH_NTH: the 1st-4th or last weekday (or weekend) of the month;
    -- YEARLY: a date every year; ONCE: one date.
    kind            VARCHAR(12)  NOT NULL,
    days_mask       INTEGER,
    every_weeks     INTEGER,
    month_day       INTEGER,
    nth             INTEGER,
    weekday         INTEGER,
    year_month      INTEGER,
    on_date         DATE,
    start_date      DATE         NOT NULL,
    remind_at       TIME         NOT NULL,
    last_pushed_on  DATE,
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_reminder PRIMARY KEY (id),
    CONSTRAINT fk_reminder_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE,
    CONSTRAINT ck_reminder_kind CHECK (kind IN ('DAYS', 'MONTH_DATE', 'MONTH_NTH', 'YEARLY', 'ONCE'))
);

CREATE INDEX ix_reminder_user ON reminder (user_id);

-- One row per occurrence handled: done (on done_on) or skipped. Everything up to the
-- latest handled occurrence counts as handled.
CREATE TABLE reminder_done (
    id           UUID     NOT NULL,
    reminder_id  UUID     NOT NULL,
    user_id      UUID     NOT NULL,
    due_on       DATE     NOT NULL,
    done_on      DATE     NOT NULL,
    skipped      BOOLEAN  NOT NULL,
    created_at   TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_reminder_done PRIMARY KEY (id),
    CONSTRAINT fk_reminder_done_reminder FOREIGN KEY (reminder_id) REFERENCES reminder (id) ON DELETE CASCADE,
    CONSTRAINT fk_reminder_done_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE,
    CONSTRAINT uq_reminder_done_due UNIQUE (reminder_id, due_on)
);

INSERT INTO points_rule_config (id, user_id, rule_code, config_json, enabled, description, created_at, updated_at) VALUES
('0b1f4a10-0000-4000-8000-0000000000f7', NULL, 'REMINDER_DONE',
 '{"points":3}', TRUE,
 'Paid when a reminder is done on its day (or that weekend, for a weekend reminder).',
 CURRENT_TIMESTAMP, CURRENT_TIMESTAMP);
