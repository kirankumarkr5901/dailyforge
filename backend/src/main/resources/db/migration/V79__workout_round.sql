-- Workout round (owner request): swap an exercise for one session, supersets.

-- A plan-day exercise replaced by another for one session only: the substitute takes
-- its slot and targets; the plan is unchanged.
CREATE TABLE workout_session_swap (
    session_id            UUID NOT NULL,
    planned_exercise_id   UUID NOT NULL,
    substitute_exercise_id UUID NOT NULL,
    created_at            TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_workout_session_swap PRIMARY KEY (session_id, planned_exercise_id),
    CONSTRAINT uq_workout_session_swap_substitute UNIQUE (session_id, substitute_exercise_id),
    CONSTRAINT fk_workout_session_swap_session FOREIGN KEY (session_id) REFERENCES workout_session (id) ON DELETE CASCADE,
    CONSTRAINT fk_workout_session_swap_planned FOREIGN KEY (planned_exercise_id) REFERENCES exercise (id) ON DELETE CASCADE,
    CONSTRAINT fk_workout_session_swap_substitute FOREIGN KEY (substitute_exercise_id) REFERENCES exercise (id) ON DELETE CASCADE
);

-- A superset kept in the plan: the two plan rows of one day share a key.
ALTER TABLE plan_exercise ADD COLUMN superset_key UUID;

-- A superset for one session only, between two exercises on that day's board.
CREATE TABLE workout_session_superset (
    id                 UUID NOT NULL,
    session_id         UUID NOT NULL,
    first_exercise_id  UUID NOT NULL,
    second_exercise_id UUID NOT NULL,
    CONSTRAINT pk_workout_session_superset PRIMARY KEY (id),
    CONSTRAINT uq_workout_session_superset_first UNIQUE (session_id, first_exercise_id),
    CONSTRAINT uq_workout_session_superset_second UNIQUE (session_id, second_exercise_id),
    CONSTRAINT fk_workout_session_superset_session FOREIGN KEY (session_id) REFERENCES workout_session (id) ON DELETE CASCADE
);
