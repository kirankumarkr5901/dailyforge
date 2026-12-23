-- Buying a want before its wait is over costs points (owner decision 2026-12-23): what it took.
ALTER TABLE reward_want ADD COLUMN charged INTEGER NOT NULL DEFAULT 0;
