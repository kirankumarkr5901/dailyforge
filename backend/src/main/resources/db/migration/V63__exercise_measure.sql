-- What a set counts (owner request): reps, seconds held, or metres covered. A set's reps
-- column holds the count in that unit; weight or added weight goes with any of them.
ALTER TABLE exercise ADD COLUMN measure VARCHAR(10) NOT NULL DEFAULT 'REPS';
ALTER TABLE exercise ADD CONSTRAINT ck_exercise_measure CHECK (measure IN ('REPS', 'TIME', 'DISTANCE'));

-- Holds are timed and carries are distances, shared or someone's own, by their usual names.
UPDATE exercise SET measure = 'TIME'
 WHERE search_name IN ('plank', 'side plank', 'dead hang', 'wall sit', 'hollow hold', 'hollow body hold',
                       'l-sit', 'l sit', 'copenhagen plank', 'reverse plank', 'bear crawl hold');
UPDATE exercise SET measure = 'DISTANCE'
 WHERE search_name IN ('farmer''s carry', 'farmers carry', 'farmer carry', 'suitcase carry', 'sled push', 'sled pull',
                       'yoke carry', 'overhead carry');
