-- The weekdays a task is done on now belong to the task (each of its timings), not to the worker.
-- Empty (NULL) means every day, which is what all earlier tasks did.
ALTER TABLE worker_routine_slot ADD COLUMN days TEXT;
