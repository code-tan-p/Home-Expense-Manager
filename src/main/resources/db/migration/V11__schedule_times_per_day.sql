-- How many times a day a scheduled task is expected (for example dishes twice a day). It is shown on the
-- Pay sheet and on the Today screen as the expectation. It does not change any pay. Existing rows mean once a day.
ALTER TABLE schedule_entry ADD COLUMN times_per_day INTEGER NOT NULL DEFAULT 1 CHECK (times_per_day BETWEEN 1 AND 20);
