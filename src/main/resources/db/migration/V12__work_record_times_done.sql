-- How many times a task was done that day (for example dishes twice). It is only a record: it changes no pay.
-- Existing records mean once.
ALTER TABLE work_record ADD COLUMN times_done INTEGER NOT NULL DEFAULT 1 CHECK (times_done BETWEEN 1 AND 20);
