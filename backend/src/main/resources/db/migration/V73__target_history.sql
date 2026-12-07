-- Each change to a daily target, so the nutrition history shows every day against the
-- target it had then, not today's (owner request). A row holds the value from
-- effective_on until the next row. The first change also stores the value it replaced,
-- dated 2000-01-01, so the days before keep their old target. Before any change there
-- are no rows, and every day uses the current target.
CREATE TABLE target_history (
    user_id       UUID        NOT NULL,
    metric        VARCHAR(10) NOT NULL,
    effective_on  DATE        NOT NULL,
    target_value  INTEGER     NOT NULL,
    CONSTRAINT pk_target_history PRIMARY KEY (user_id, metric, effective_on),
    CONSTRAINT fk_target_history_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE,
    CONSTRAINT ck_target_history_metric CHECK (metric IN ('CALORIES', 'PROTEIN', 'WATER', 'STEPS'))
);
