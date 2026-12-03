-- 22 tracked muscles with main and helper muscles per exercise (owner request: the muscles
-- of their 5-day plan, exact). muscle_groups keeps the main (direct) muscles; the new
-- secondary_muscles holds the helpers, which are shown but never counted for sets.
ALTER TABLE exercise ADD COLUMN secondary_muscles VARCHAR(200) NOT NULL DEFAULT '';

-- The shared catalogue, re-tagged exactly. People's own exercises keep their names and are
-- read through MainMuscles' aliases (back -> lats, shoulders -> front delts, core -> abs ...).
UPDATE exercise SET muscle_groups = 'chest', secondary_muscles = 'front_delts,triceps'
 WHERE owner_user_id IS NULL AND search_name = 'bench press';
UPDATE exercise SET muscle_groups = 'quads', secondary_muscles = 'glutes,adductors,lower_back'
 WHERE owner_user_id IS NULL AND search_name = 'squat';
UPDATE exercise SET muscle_groups = 'glutes,hamstrings', secondary_muscles = 'lower_back,quads,forearms,upper_traps'
 WHERE owner_user_id IS NULL AND search_name = 'deadlift';
UPDATE exercise SET muscle_groups = 'front_delts', secondary_muscles = 'side_delts,triceps,upper_traps'
 WHERE owner_user_id IS NULL AND search_name = 'overhead press';
UPDATE exercise SET muscle_groups = 'biceps', secondary_muscles = 'forearms'
 WHERE owner_user_id IS NULL AND search_name = 'dumbbell curl';
UPDATE exercise SET muscle_groups = 'front_delts', secondary_muscles = 'side_delts,triceps,upper_traps'
 WHERE owner_user_id IS NULL AND search_name = 'dumbbell shoulder press';
UPDATE exercise SET muscle_groups = 'chest', secondary_muscles = 'front_delts,triceps'
 WHERE owner_user_id IS NULL AND search_name = 'incline dumbbell press';
UPDATE exercise SET muscle_groups = 'lats', secondary_muscles = 'biceps,mid_back'
 WHERE owner_user_id IS NULL AND search_name = 'lat pulldown';
UPDATE exercise SET muscle_groups = 'quads', secondary_muscles = 'glutes'
 WHERE owner_user_id IS NULL AND search_name = 'leg press';
UPDATE exercise SET muscle_groups = 'mid_back', secondary_muscles = 'lats,rear_delts,biceps'
 WHERE owner_user_id IS NULL AND search_name = 'seated cable row';
UPDATE exercise SET muscle_groups = 'triceps', secondary_muscles = 'chest,front_delts'
 WHERE owner_user_id IS NULL AND search_name = 'dip';
UPDATE exercise SET muscle_groups = 'abs', secondary_muscles = 'obliques'
 WHERE owner_user_id IS NULL AND search_name = 'plank';
UPDATE exercise SET muscle_groups = 'quads', secondary_muscles = 'hamstrings,calves'
 WHERE owner_user_id IS NULL AND search_name = 'treadmill run';
UPDATE exercise SET muscle_groups = 'lats', secondary_muscles = 'mid_back,quads'
 WHERE owner_user_id IS NULL AND search_name = 'rowing machine';
UPDATE exercise SET muscle_groups = 'quads', secondary_muscles = 'hamstrings,calves'
 WHERE owner_user_id IS NULL AND search_name = 'stationary bike';

-- Weekly targets for the old broad groups give way to their muscles' own targets.
DELETE FROM muscle_target WHERE muscle IN ('back', 'shoulders', 'core');

-- A muscle the plan only helps (upper traps, lower back, hip flexors) has no target: min 0.
ALTER TABLE muscle_target DROP CONSTRAINT ck_muscle_target_range;
ALTER TABLE muscle_target ADD CONSTRAINT ck_muscle_target_range
    CHECK (min_sets BETWEEN 0 AND 40 AND max_sets BETWEEN min_sets AND 50 AND max_sets >= 1);

-- The owner's 5-day plan is given once per invited user (owner request); this remembers who has it.
CREATE TABLE starter_plan_given (
    user_id   UUID         NOT NULL,
    code      VARCHAR(40)  NOT NULL,
    given_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_starter_plan_given PRIMARY KEY (user_id, code),
    CONSTRAINT fk_starter_plan_given_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE
);
