-- Targets for "where you're heading" (owner request). Empty means the app's suggested
-- healthy target is used; a value here is the user's own.
CREATE TABLE body_target (
    user_id          UUID          NOT NULL,
    body_fat_pct     NUMERIC(4, 1),
    weight_kg        NUMERIC(5, 1),
    muscle_mass_kg   NUMERIC(5, 1),
    visceral_fat     INTEGER,
    updated_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_body_target PRIMARY KEY (user_id),
    CONSTRAINT fk_body_target_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE,
    CONSTRAINT ck_body_target_ranges CHECK (
        (body_fat_pct IS NULL OR body_fat_pct BETWEEN 3 AND 60)
        AND (weight_kg IS NULL OR weight_kg BETWEEN 30 AND 300)
        AND (muscle_mass_kg IS NULL OR muscle_mass_kg BETWEEN 10 AND 150)
        AND (visceral_fat IS NULL OR visceral_fat BETWEEN 1 AND 30))
);
