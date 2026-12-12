-- Adventure (fun ideas 11-15, 17, 18; owner decisions 2026-12-12): a planner for real
-- adventures, a bucket list, a weekend dare, expeditions, a campaign, a mystery finisher
-- and seasonal events. Dares, expeditions, chapters, finishers and events are defined in
-- code; these tables only hold what the user did with them.

-- A real adventure on a date. kind sets the targets for the weeks before it.
CREATE TABLE adventure (
    id          UUID          NOT NULL,
    user_id     UUID          NOT NULL,
    name        VARCHAR(80)   NOT NULL,
    kind        VARCHAR(12)   NOT NULL,
    on_date     DATE          NOT NULL,
    created_on  DATE          NOT NULL,
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_adventure PRIMARY KEY (id),
    CONSTRAINT fk_adventure_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE,
    CONSTRAINT ck_adventure_kind CHECK (kind IN ('TREK', 'RACE_5K', 'RACE_10K', 'RACE_HALF', 'CLIMB'))
);
CREATE INDEX ix_adventure_user ON adventure (user_id, on_date);

-- A life adventure; done_on set when ticked off, with an optional progress photo.
CREATE TABLE bucket_item (
    id          UUID          NOT NULL,
    user_id     UUID          NOT NULL,
    title       VARCHAR(120)  NOT NULL,
    done_on     DATE,
    photo_id    UUID,
    note        VARCHAR(1000),
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_bucket_item PRIMARY KEY (id),
    CONSTRAINT fk_bucket_item_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE
);
CREATE INDEX ix_bucket_item_user ON bucket_item (user_id);

-- Dares the user wrote, added to the built-in list.
CREATE TABLE user_dare (
    id          UUID          NOT NULL,
    user_id     UUID          NOT NULL,
    text        VARCHAR(160)  NOT NULL,
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_user_dare PRIMARY KEY (id),
    CONSTRAINT fk_user_dare_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE
);

-- One dare a week, dealt on Friday (week_start is that Friday).
CREATE TABLE dare_week (
    user_id     UUID          NOT NULL,
    week_start  DATE          NOT NULL,
    dare_text   VARCHAR(160)  NOT NULL,
    status      VARCHAR(10)   NOT NULL,
    done_on     DATE,
    CONSTRAINT pk_dare_week PRIMARY KEY (user_id, week_start),
    CONSTRAINT fk_dare_week_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE,
    CONSTRAINT ck_dare_week_status CHECK (status IN ('OFFERED', 'ACCEPTED', 'PASSED', 'DONE'))
);

-- Metres climbed by hand (stairs, a hike). Incline treadmill walks are counted from sets.
CREATE TABLE climb_log (
    id           UUID          NOT NULL,
    user_id      UUID          NOT NULL,
    occurred_on  DATE          NOT NULL,
    metres       INTEGER       NOT NULL,
    note         VARCHAR(80),
    created_at   TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_climb_log PRIMARY KEY (id),
    CONSTRAINT fk_climb_log_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE,
    CONSTRAINT ck_climb_log_metres CHECK (metres BETWEEN 1 AND 5000)
);
CREATE INDEX ix_climb_log_user ON climb_log (user_id, occurred_on);

-- An expedition under way or finished. Only one ACTIVE at a time.
CREATE TABLE expedition_run (
    id              UUID         NOT NULL,
    user_id         UUID         NOT NULL,
    expedition_key  VARCHAR(30)  NOT NULL,
    started_on      DATE         NOT NULL,
    finished_on     DATE,
    status          VARCHAR(10)  NOT NULL,
    created_at      TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_expedition_run PRIMARY KEY (id),
    CONSTRAINT fk_expedition_run_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE,
    CONSTRAINT ck_expedition_run_status CHECK (status IN ('ACTIVE', 'DONE', 'ABANDONED'))
);
CREATE INDEX ix_expedition_run_user ON expedition_run (user_id, status);

-- A campaign season, and the day each chapter was finished.
CREATE TABLE campaign_season (
    id           UUID      NOT NULL,
    user_id      UUID      NOT NULL,
    season       INTEGER   NOT NULL,
    started_on   DATE      NOT NULL,
    finished_on  DATE,
    created_at   TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT pk_campaign_season PRIMARY KEY (id),
    CONSTRAINT fk_campaign_season_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE,
    CONSTRAINT uq_campaign_season UNIQUE (user_id, season)
);

CREATE TABLE campaign_chapter (
    season_id    UUID      NOT NULL,
    chapter      INTEGER   NOT NULL,
    finished_on  DATE      NOT NULL,
    CONSTRAINT pk_campaign_chapter PRIMARY KEY (season_id, chapter),
    CONSTRAINT fk_campaign_chapter_season FOREIGN KEY (season_id) REFERENCES campaign_season (id) ON DELETE CASCADE
);

-- Today's sealed finisher: dealt on a gym day, opened at the gym, marked done.
CREATE TABLE mystery_finisher (
    user_id       UUID         NOT NULL,
    on_date       DATE         NOT NULL,
    finisher_key  VARCHAR(30)  NOT NULL,
    opened_at     TIMESTAMP WITH TIME ZONE,
    done_at       TIMESTAMP WITH TIME ZONE,
    CONSTRAINT pk_mystery_finisher PRIMARY KEY (user_id, on_date),
    CONSTRAINT fk_mystery_finisher_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE
);

-- A seasonal event finished in a given year; its badge.
CREATE TABLE event_finish (
    user_id      UUID         NOT NULL,
    event_key    VARCHAR(30)  NOT NULL,
    event_year   INTEGER      NOT NULL,
    finished_on  DATE         NOT NULL,
    CONSTRAINT pk_event_finish PRIMARY KEY (user_id, event_key, event_year),
    CONSTRAINT fk_event_finish_user FOREIGN KEY (user_id) REFERENCES app_user (id) ON DELETE CASCADE
);

INSERT INTO points_rule_config (id, user_id, rule_code, config_json, enabled, description, created_at, updated_at) VALUES
('0b1f4a10-0000-4000-8000-000000000d01', NULL, 'DARE_DONE', '{"points":30}', TRUE,
 'An accepted weekend dare, done by Sunday.', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
('0b1f4a10-0000-4000-8000-000000000d02', NULL, 'EXPEDITION_CAMP', '{"points":50}', TRUE,
 'Reaching a base camp on an expedition.', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
('0b1f4a10-0000-4000-8000-000000000d03', NULL, 'EXPEDITION_SUMMIT', '{"points":200}', TRUE,
 'Reaching an expedition''s summit.', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
('0b1f4a10-0000-4000-8000-000000000d04', NULL, 'CAMPAIGN_CHAPTER', '{"points":100}', TRUE,
 'Finishing a campaign chapter.', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
('0b1f4a10-0000-4000-8000-000000000d05', NULL, 'BUCKET_DONE', '{"points":100}', TRUE,
 'Ticking off a bucket list item.', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
('0b1f4a10-0000-4000-8000-000000000d06', NULL, 'EVENT_DONE', '{"points":150}', TRUE,
 'Finishing a seasonal event.', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
('0b1f4a10-0000-4000-8000-000000000d07', NULL, 'MYSTERY_FINISHER', '{"points":20}', TRUE,
 'Doing the day''s mystery finisher.', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP);
