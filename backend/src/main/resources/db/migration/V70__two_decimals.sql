-- Two decimals everywhere (owner request): every value stored with one decimal (grams of
-- protein, fat, carbs, fiber and sugar; body measurements in cm; height; body fat and the
-- scale's percentages; body targets) now keeps two. Values already stored don't change.
-- The checks are dropped and added back around the type change, since a column a check
-- refers to can't change type on H2. The checks themselves are the same as before.

ALTER TABLE protein_food DROP CONSTRAINT ck_protein_food_amounts;
ALTER TABLE protein_food DROP CONSTRAINT ck_protein_food_more;
ALTER TABLE protein_log DROP CONSTRAINT ck_protein_log_amounts;
ALTER TABLE protein_log DROP CONSTRAINT ck_protein_log_more;
ALTER TABLE body_metric DROP CONSTRAINT ck_body_metric_body_fat;
ALTER TABLE body_metric DROP CONSTRAINT ck_body_metric_neck;
ALTER TABLE body_metric DROP CONSTRAINT ck_body_metric_measurements;
ALTER TABLE body_target DROP CONSTRAINT ck_body_target_ranges;

ALTER TABLE protein_food ALTER COLUMN grams SET DATA TYPE NUMERIC(7, 2);
ALTER TABLE protein_food ALTER COLUMN fat_g SET DATA TYPE NUMERIC(7, 2);
ALTER TABLE protein_food ALTER COLUMN carbs_g SET DATA TYPE NUMERIC(7, 2);
ALTER TABLE protein_food ALTER COLUMN fiber_g SET DATA TYPE NUMERIC(7, 2);
ALTER TABLE protein_food ALTER COLUMN sugar_g SET DATA TYPE NUMERIC(7, 2);

ALTER TABLE protein_log ALTER COLUMN grams SET DATA TYPE NUMERIC(7, 2);
ALTER TABLE protein_log ALTER COLUMN fat_g SET DATA TYPE NUMERIC(7, 2);
ALTER TABLE protein_log ALTER COLUMN carbs_g SET DATA TYPE NUMERIC(7, 2);
ALTER TABLE protein_log ALTER COLUMN fiber_g SET DATA TYPE NUMERIC(7, 2);
ALTER TABLE protein_log ALTER COLUMN sugar_g SET DATA TYPE NUMERIC(7, 2);

ALTER TABLE meal_item ALTER COLUMN grams SET DATA TYPE NUMERIC(7, 2);
ALTER TABLE meal_item ALTER COLUMN fat_g SET DATA TYPE NUMERIC(7, 2);
ALTER TABLE meal_item ALTER COLUMN carbs_g SET DATA TYPE NUMERIC(7, 2);
ALTER TABLE meal_item ALTER COLUMN fiber_g SET DATA TYPE NUMERIC(7, 2);
ALTER TABLE meal_item ALTER COLUMN sugar_g SET DATA TYPE NUMERIC(7, 2);

ALTER TABLE user_settings ALTER COLUMN height_cm SET DATA TYPE NUMERIC(6, 2);
ALTER TABLE body_metric ALTER COLUMN height_cm SET DATA TYPE NUMERIC(6, 2);
ALTER TABLE body_metric ALTER COLUMN body_fat_pct SET DATA TYPE NUMERIC(5, 2);
ALTER TABLE body_metric ALTER COLUMN neck_cm SET DATA TYPE NUMERIC(6, 2);
ALTER TABLE body_metric ALTER COLUMN shoulders_cm SET DATA TYPE NUMERIC(6, 2);
ALTER TABLE body_metric ALTER COLUMN chest_cm SET DATA TYPE NUMERIC(6, 2);
ALTER TABLE body_metric ALTER COLUMN waist_cm SET DATA TYPE NUMERIC(6, 2);
ALTER TABLE body_metric ALTER COLUMN hips_cm SET DATA TYPE NUMERIC(6, 2);
ALTER TABLE body_metric ALTER COLUMN biceps_left_cm SET DATA TYPE NUMERIC(6, 2);
ALTER TABLE body_metric ALTER COLUMN biceps_right_cm SET DATA TYPE NUMERIC(6, 2);
ALTER TABLE body_metric ALTER COLUMN forearm_left_cm SET DATA TYPE NUMERIC(6, 2);
ALTER TABLE body_metric ALTER COLUMN forearm_right_cm SET DATA TYPE NUMERIC(6, 2);
ALTER TABLE body_metric ALTER COLUMN thigh_left_cm SET DATA TYPE NUMERIC(6, 2);
ALTER TABLE body_metric ALTER COLUMN thigh_right_cm SET DATA TYPE NUMERIC(6, 2);
ALTER TABLE body_metric ALTER COLUMN calf_left_cm SET DATA TYPE NUMERIC(6, 2);
ALTER TABLE body_metric ALTER COLUMN calf_right_cm SET DATA TYPE NUMERIC(6, 2);

ALTER TABLE body_scale_reading ALTER COLUMN body_fat_pct SET DATA TYPE NUMERIC(5, 2);
ALTER TABLE body_scale_reading ALTER COLUMN muscle_rate_pct SET DATA TYPE NUMERIC(5, 2);
ALTER TABLE body_scale_reading ALTER COLUMN body_water_pct SET DATA TYPE NUMERIC(5, 2);
ALTER TABLE body_scale_reading ALTER COLUMN protein_pct SET DATA TYPE NUMERIC(5, 2);
ALTER TABLE body_scale_reading ALTER COLUMN subcutaneous_fat_pct SET DATA TYPE NUMERIC(5, 2);

ALTER TABLE body_target ALTER COLUMN body_fat_pct SET DATA TYPE NUMERIC(5, 2);
ALTER TABLE body_target ALTER COLUMN weight_kg SET DATA TYPE NUMERIC(6, 2);
ALTER TABLE body_target ALTER COLUMN muscle_mass_kg SET DATA TYPE NUMERIC(6, 2);

ALTER TABLE protein_food ADD CONSTRAINT ck_protein_food_amounts CHECK (
    grams BETWEEN 0 AND 200 AND kcal BETWEEN 0 AND 3000 AND fat_g BETWEEN 0 AND 300
    AND (grams > 0 OR kcal > 0 OR fat_g > 0));
ALTER TABLE protein_food ADD CONSTRAINT ck_protein_food_more CHECK (
    carbs_g BETWEEN 0 AND 500 AND fiber_g BETWEEN 0 AND 100 AND sugar_g BETWEEN 0 AND 300);
ALTER TABLE protein_log ADD CONSTRAINT ck_protein_log_amounts CHECK (
    grams BETWEEN 0 AND 200 AND kcal BETWEEN 0 AND 3000 AND fat_g BETWEEN 0 AND 300
    AND (grams > 0 OR kcal > 0 OR fat_g > 0));
ALTER TABLE protein_log ADD CONSTRAINT ck_protein_log_more CHECK (
    carbs_g BETWEEN 0 AND 500 AND fiber_g BETWEEN 0 AND 100 AND sugar_g BETWEEN 0 AND 300);
ALTER TABLE body_metric ADD CONSTRAINT ck_body_metric_body_fat CHECK (body_fat_pct IS NULL OR body_fat_pct BETWEEN 0 AND 100);
ALTER TABLE body_metric ADD CONSTRAINT ck_body_metric_neck CHECK (neck_cm IS NULL OR neck_cm BETWEEN 15 AND 80);
ALTER TABLE body_metric ADD CONSTRAINT ck_body_metric_measurements CHECK (
    (shoulders_cm IS NULL OR shoulders_cm BETWEEN 50 AND 250)
    AND (chest_cm IS NULL OR chest_cm BETWEEN 20 AND 250)
    AND (waist_cm IS NULL OR waist_cm BETWEEN 20 AND 250)
    AND (hips_cm IS NULL OR hips_cm BETWEEN 20 AND 250)
    AND (biceps_left_cm IS NULL OR biceps_left_cm BETWEEN 10 AND 100)
    AND (biceps_right_cm IS NULL OR biceps_right_cm BETWEEN 10 AND 100)
    AND (forearm_left_cm IS NULL OR forearm_left_cm BETWEEN 10 AND 80)
    AND (forearm_right_cm IS NULL OR forearm_right_cm BETWEEN 10 AND 80)
    AND (thigh_left_cm IS NULL OR thigh_left_cm BETWEEN 10 AND 150)
    AND (thigh_right_cm IS NULL OR thigh_right_cm BETWEEN 10 AND 150)
    AND (calf_left_cm IS NULL OR calf_left_cm BETWEEN 10 AND 100)
    AND (calf_right_cm IS NULL OR calf_right_cm BETWEEN 10 AND 100));
ALTER TABLE body_target ADD CONSTRAINT ck_body_target_ranges CHECK (
    (body_fat_pct IS NULL OR body_fat_pct BETWEEN 3 AND 60)
    AND (weight_kg IS NULL OR weight_kg BETWEEN 30 AND 300)
    AND (muscle_mass_kg IS NULL OR muscle_mass_kg BETWEEN 10 AND 150)
    AND (visceral_fat IS NULL OR visceral_fat BETWEEN 1 AND 30));
