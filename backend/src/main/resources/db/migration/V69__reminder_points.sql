-- Points per reminder (owner request): 3 unless set otherwise, from 0 to 20.
ALTER TABLE reminder ADD COLUMN points INTEGER NOT NULL DEFAULT 3;
ALTER TABLE reminder ADD CONSTRAINT ck_reminder_points CHECK (points BETWEEN 0 AND 20);
