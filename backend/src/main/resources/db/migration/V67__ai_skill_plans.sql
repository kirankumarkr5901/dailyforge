-- AI skill plans (owner request): name a skill and the AI writes a beginner-to-advanced
-- path of 3 to 8 levels, each with drills and milestones to tick off on the way.

-- Up to 8 levels now (the built-in skills keep their 3).
ALTER TABLE skill_progress DROP CONSTRAINT ck_skill_progress_level;
ALTER TABLE skill_progress ADD CONSTRAINT ck_skill_progress_level CHECK (level BETWEEN 1 AND 8);

-- Room for 8 levels with drills and milestones.
ALTER TABLE custom_skill ALTER COLUMN levels_json SET DATA TYPE VARCHAR(16000);

-- A milestone ticked off: which skill, which level, which item of that level's list.
CREATE TABLE skill_milestone_done (
    user_id     UUID        NOT NULL,
    skill_code  VARCHAR(20) NOT NULL,
    level       INTEGER     NOT NULL,
    item        INTEGER     NOT NULL,
    done_on     DATE        NOT NULL,
    CONSTRAINT pk_skill_milestone_done PRIMARY KEY (user_id, skill_code, level, item),
    CONSTRAINT fk_skill_milestone_done_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE
);
