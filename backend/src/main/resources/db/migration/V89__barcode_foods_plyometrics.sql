-- Barcode foods and plyometric exercises (owner decisions 2026-12-14).
--
-- Many Indian packs are missing from Open Food Facts, or are there without nutrition. The
-- values read off a pack's nutrition table (by the meal-photo AI, then checked by the user)
-- are kept against its barcode, per user, so the next scan fills in from here first.
CREATE TABLE barcode_food (
    user_id     UUID          NOT NULL,
    code        VARCHAR(14)   NOT NULL,
    name        VARCHAR(60)   NOT NULL,
    protein_g   NUMERIC(6, 2) NOT NULL,
    kcal        NUMERIC(6, 1) NOT NULL,
    fat_g       NUMERIC(6, 2) NOT NULL,
    carbs_g     NUMERIC(6, 2) NOT NULL,
    fiber_g     NUMERIC(6, 2) NOT NULL,
    sugar_g     NUMERIC(6, 2) NOT NULL,
    serving_g   NUMERIC(7, 2),
    pack_g      NUMERIC(7, 2),
    updated_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_barcode_food PRIMARY KEY (user_id, code),
    CONSTRAINT fk_barcode_food_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE,
    CONSTRAINT ck_barcode_food_values CHECK (
        protein_g BETWEEN 0 AND 100 AND kcal BETWEEN 0 AND 950 AND fat_g BETWEEN 0 AND 100
        AND carbs_g BETWEEN 0 AND 100 AND fiber_g BETWEEN 0 AND 100 AND sugar_g BETWEEN 0 AND 100)
);

-- Explosive warm-ups for Push and Legs days, counted in reps. "Per side" is in the name of
-- the two that are done on each side.
INSERT INTO exercise (id, owner_user_id, name, search_name, kind, equipment, muscle_groups, secondary_muscles,
                      measure, is_elite, created_at, updated_at) VALUES
('0c2f5b20-0000-4000-8000-0000000b0001', NULL, 'Burpees', 'burpees', 'STRENGTH', 'BODYWEIGHT',
 'quads,chest', 'glutes,front_delts,triceps,abs,calves', 'REPS', FALSE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
('0c2f5b20-0000-4000-8000-0000000b0002', NULL, 'Speed skaters (per side)', 'speed skaters per side', 'STRENGTH', 'BODYWEIGHT',
 'glutes,glute_med', 'quads,adductors,calves', 'REPS', FALSE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
('0c2f5b20-0000-4000-8000-0000000b0003', NULL, 'Reverse lunge to knee drive (per side)', 'reverse lunge to knee drive per side',
 'STRENGTH', 'BODYWEIGHT', 'quads,glutes', 'hip_flexors,hamstrings,calves', 'REPS', FALSE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
('0c2f5b20-0000-4000-8000-0000000b0004', NULL, 'Broad jumps', 'broad jumps', 'STRENGTH', 'BODYWEIGHT',
 'glutes,quads', 'hamstrings,calves', 'REPS', FALSE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP);

-- What kind of movement each exercise is, shown as a tag (owner request, 2026-12-14).
-- The keyword rules mirror ExerciseType.guess, so old and new exercises are tagged alike.
ALTER TABLE exercise ADD COLUMN exercise_type VARCHAR(12) NOT NULL DEFAULT 'COMPOUND';
ALTER TABLE exercise ADD CONSTRAINT ck_exercise_type
    CHECK (exercise_type IN ('COMPOUND', 'ISOLATION', 'ISOMETRIC', 'EXPLOSIVE', 'CARDIO'));

UPDATE exercise SET exercise_type = CASE
    WHEN kind = 'CARDIO' THEN 'CARDIO'
    WHEN search_name LIKE '%jump%' OR search_name LIKE '%burpee%' OR search_name LIKE '%skater%'
      OR search_name LIKE '%plyo%' OR search_name LIKE '%clap%' OR search_name LIKE '%slam%'
      OR search_name LIKE '%bound%' OR search_name LIKE '%knee drive%' OR search_name LIKE '%sprint%'
      OR search_name LIKE '%power clean%' OR search_name LIKE '%hang clean%' OR search_name LIKE '%snatch%'
      OR search_name LIKE '%swing%' OR search_name LIKE '%throw%' THEN 'EXPLOSIVE'
    WHEN measure = 'TIME' OR search_name LIKE '%plank%' OR search_name LIKE '%hold%'
      OR search_name LIKE '%dead hang%' OR search_name LIKE '%wall sit%' OR search_name LIKE '%l-sit%'
      OR search_name LIKE '%l sit%' THEN 'ISOMETRIC'
    WHEN search_name LIKE '%curl%' OR search_name LIKE '%extension%' OR search_name LIKE '%raise%'
      OR search_name LIKE '%fly%' OR search_name LIKE '%flye%' OR search_name LIKE '%kickback%'
      OR search_name LIKE '%pushdown%' OR search_name LIKE '%pressdown%' OR search_name LIKE '%shrug%'
      OR search_name LIKE '%calf%' OR search_name LIKE '%crunch%' OR search_name LIKE '%pec deck%'
      OR search_name LIKE '%pullover%' OR search_name LIKE '%face pull%' OR search_name LIKE '%adduct%'
      OR search_name LIKE '%abduct%' OR search_name LIKE '%wrist%' THEN 'ISOLATION'
    ELSE 'COMPOUND'
END;
