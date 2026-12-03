-- A worker's routine: for each task, the timings it happens at (Morning, Evening, ...), and a tick for each timing on
-- each day. This is a plain record of who did what and when; it is not used to work out any pay.
--
-- A timing is never rewritten when it is taken away: it gets an end date, so earlier days still show it. A timing
-- that was never ticked is simply deleted.

CREATE TABLE worker_routine_slot (
    id         INTEGER PRIMARY KEY AUTOINCREMENT,
    worker_id  INTEGER NOT NULL REFERENCES worker (id),
    task_id    INTEGER NOT NULL REFERENCES task (id),
    name       TEXT    NOT NULL CHECK (length(trim(name)) BETWEEN 1 AND 40),
    sort_order INTEGER NOT NULL DEFAULT 0,
    from_date  TEXT    NOT NULL CHECK (date(from_date) IS from_date),
    to_date    TEXT    CHECK (to_date IS NULL OR (date(to_date) IS to_date AND to_date >= from_date)),
    created_at TEXT    NOT NULL
);

CREATE INDEX idx_routine_slot_worker ON worker_routine_slot (worker_id, task_id);

CREATE TABLE routine_check (
    id        INTEGER PRIMARY KEY AUTOINCREMENT,
    slot_id   INTEGER NOT NULL REFERENCES worker_routine_slot (id),
    work_date TEXT    NOT NULL CHECK (date(work_date) IS work_date),
    done      INTEGER NOT NULL CHECK (done IN (0, 1)),
    saved_at  TEXT    NOT NULL,
    UNIQUE (slot_id, work_date)
);

CREATE INDEX idx_routine_check_date ON routine_check (work_date);
