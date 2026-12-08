-- Fat, carbs, fiber and sugar join the nutrition history (owner request), so their target
-- changes are kept by date too.
ALTER TABLE target_history DROP CONSTRAINT ck_target_history_metric;
ALTER TABLE target_history ADD CONSTRAINT ck_target_history_metric
    CHECK (metric IN ('CALORIES', 'PROTEIN', 'WATER', 'STEPS', 'FAT', 'CARBS', 'FIBER', 'SUGAR'));
