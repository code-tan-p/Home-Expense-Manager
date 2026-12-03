-- A day given off (a holiday): the timing is neither came nor missed. Saved with done = 0 and holiday = 1.
ALTER TABLE routine_check ADD COLUMN holiday INTEGER NOT NULL DEFAULT 0 CHECK (holiday IN (0, 1));
