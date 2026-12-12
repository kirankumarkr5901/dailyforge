-- Third batch of fun ideas (owner decisions 2026-12-12): a birth date for fitness age and
-- the birthday theme, a coach voice, predict your week and the
-- spare-day roulette.

ALTER TABLE user_settings ADD COLUMN birth_date DATE;
ALTER TABLE user_settings ADD COLUMN coach_voice VARCHAR(10) NOT NULL DEFAULT 'STANDARD';
ALTER TABLE user_settings ADD CONSTRAINT ck_user_settings_coach_voice
    CHECK (coach_voice IN ('STANDARD', 'SERGEANT', 'ZEN', 'SARCASTIC'));

-- A Monday/Tuesday prediction of the week's workout days and km, scored after Sunday.
CREATE TABLE week_prediction (
    user_id          UUID          NOT NULL,
    week_start       DATE          NOT NULL,
    workouts         INTEGER       NOT NULL,
    km               NUMERIC(6, 1) NOT NULL,
    actual_workouts  INTEGER,
    actual_km        NUMERIC(6, 1),
    result           VARCHAR(6),
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_week_prediction PRIMARY KEY (user_id, week_start),
    CONSTRAINT fk_week_prediction_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE,
    CONSTRAINT ck_week_prediction_result CHECK (result IS NULL OR result IN ('EXACT', 'CLOSE', 'MISS'))
);

-- Options the user added to the spare-day wheel, and the day's spin.
CREATE TABLE roulette_option (
    id          UUID          NOT NULL,
    user_id     UUID          NOT NULL,
    label       VARCHAR(80)   NOT NULL,
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_roulette_option PRIMARY KEY (id),
    CONSTRAINT fk_roulette_option_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE
);

CREATE TABLE roulette_spin (
    user_id     UUID          NOT NULL,
    on_date     DATE          NOT NULL,
    label       VARCHAR(80)   NOT NULL,
    how         VARCHAR(200),
    spins       INTEGER       NOT NULL,
    CONSTRAINT pk_roulette_spin PRIMARY KEY (user_id, on_date),
    CONSTRAINT fk_roulette_spin_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE
);

INSERT INTO points_rule_config (id, user_id, rule_code, config_json, enabled, description, created_at, updated_at) VALUES
('0b1f4a10-0000-4000-8000-000000000e01', NULL, 'PREDICT_WEEK', '{"exactPoints":40,"closePoints":15}', TRUE,
 'A Monday prediction of the week''s workout days and km: spot on pays more, close pays a little.',
 CURRENT_TIMESTAMP, CURRENT_TIMESTAMP);
