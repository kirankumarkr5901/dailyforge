-- Every tape measurement, both sides for limbs (owner request): "arm" and "thigh" didn't say
-- which side, or biceps vs forearm. The old single arm and thigh become the right side,
-- so anything already logged carries on; biceps are measured flexed.
ALTER TABLE body_metric DROP CONSTRAINT ck_body_metric_measurements;
ALTER TABLE body_metric RENAME COLUMN arm_cm TO biceps_right_cm;
ALTER TABLE body_metric RENAME COLUMN thigh_cm TO thigh_right_cm;
ALTER TABLE body_metric ADD COLUMN shoulders_cm NUMERIC(5, 1);
ALTER TABLE body_metric ADD COLUMN biceps_left_cm NUMERIC(5, 1);
ALTER TABLE body_metric ADD COLUMN forearm_left_cm NUMERIC(5, 1);
ALTER TABLE body_metric ADD COLUMN forearm_right_cm NUMERIC(5, 1);
ALTER TABLE body_metric ADD COLUMN thigh_left_cm NUMERIC(5, 1);
ALTER TABLE body_metric ADD COLUMN calf_left_cm NUMERIC(5, 1);
ALTER TABLE body_metric ADD COLUMN calf_right_cm NUMERIC(5, 1);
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
