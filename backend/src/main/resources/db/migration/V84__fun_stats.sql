-- Letters to future you (fun idea 7): written now, locked until open_on. notified_on is
-- the day the "a letter is ready" push went out; opened_at the first time it was read.
CREATE TABLE future_letter (
    id           UUID          NOT NULL,
    user_id      UUID          NOT NULL,
    body         VARCHAR(5000) NOT NULL,
    written_on   DATE          NOT NULL,
    open_on      DATE          NOT NULL,
    notified_on  DATE,
    opened_at    TIMESTAMP WITH TIME ZONE,
    created_at   TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_future_letter PRIMARY KEY (id),
    CONSTRAINT fk_future_letter_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE
);
CREATE INDEX ix_future_letter_user ON future_letter (user_id, open_on);

-- The monthly "time for your progress photo" push (fun idea 9), at most once a month.
CREATE TABLE photo_reminder_sent (
    user_id     UUID  NOT NULL,
    month_start DATE  NOT NULL,
    CONSTRAINT pk_photo_reminder_sent PRIMARY KEY (user_id, month_start),
    CONSTRAINT fk_photo_reminder_sent_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE
);
