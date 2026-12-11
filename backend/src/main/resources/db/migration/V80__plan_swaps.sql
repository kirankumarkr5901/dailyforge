-- Two stand-ins per plan exercise (the plan doc's "Swap 1" and "Swap 2"), by name:
-- an exercise that isn't in the library yet is created the first time it's picked.
ALTER TABLE plan_exercise ADD COLUMN swap_1 VARCHAR(80);
ALTER TABLE plan_exercise ADD COLUMN swap_2 VARCHAR(80);
