-- Smart-scale readings (owner request): what a body-composition scale measures, logged
-- weekly or so, one per day. Figures the scale only works out from these (BMI, fat mass,
-- lean mass, standard weight) are not stored.
CREATE TABLE body_scale_reading (
    user_id               UUID          NOT NULL,
    measured_on           DATE          NOT NULL,
    weight_kg             NUMERIC(5, 2),
    body_fat_pct          NUMERIC(4, 1),
    muscle_mass_kg        NUMERIC(5, 2),
    muscle_rate_pct       NUMERIC(4, 1),
    body_water_pct        NUMERIC(4, 1),
    bone_mass_kg          NUMERIC(4, 2),
    bmr_kcal              INTEGER,
    protein_pct           NUMERIC(4, 1),
    visceral_fat          INTEGER,
    subcutaneous_fat_pct  NUMERIC(4, 1),
    body_age              INTEGER,
    created_at            TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at            TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_body_scale_reading PRIMARY KEY (user_id, measured_on),
    CONSTRAINT fk_body_scale_reading_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE
);
