-- Diet breaks (owner request): after about 10 weeks of eating below your burn, two weeks
-- at maintenance. The saved calorie budget is never changed; while a break covers a day,
-- that day's budget is the maintenance figure stored here.
CREATE TABLE diet_break (
    id                UUID NOT NULL,
    user_id           UUID NOT NULL,
    starts_on         DATE NOT NULL,
    ends_on           DATE NOT NULL,
    maintenance_kcal  INTEGER NOT NULL,
    created_at        TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_diet_break PRIMARY KEY (id),
    CONSTRAINT fk_diet_break_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE,
    CONSTRAINT ck_diet_break_dates CHECK (ends_on >= starts_on),
    CONSTRAINT ck_diet_break_kcal CHECK (maintenance_kcal BETWEEN 800 AND 6000)
);
CREATE INDEX ix_diet_break_user ON diet_break (user_id, starts_on);

-- "Not now": the suggestion stays hidden until this date.
CREATE TABLE diet_break_snooze (
    user_id  UUID NOT NULL,
    snoozed_until  DATE NOT NULL,
    CONSTRAINT pk_diet_break_snooze PRIMARY KEY (user_id),
    CONSTRAINT fk_diet_break_snooze_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE
);
