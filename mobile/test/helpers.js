import initSqlJs from 'sql.js';
import { createDatabase } from '../src/core/db.js';
import { Household, fixedClock } from '../src/core/household.js';

export const SQL = await initSqlJs();

/** A fresh, empty household database with a fixed "today". */
export function household(today = '2026-04-10') {
    const db = createDatabase(SQL);
    const clock = { ...fixedClock(today), set(day) { this.today = () => day; } };
    return new Household(db, clock);
}

/** Adds a worker the way the Add staff page does. */
export function addWorker(h, name = 'Anita', start = '2026-03-01', job = 'Maid') {
    return h.addStaff({ name, jobName: job, phone: '', start, payNote: '5000 per month' }).workerId;
}

/** The marks for one day, as the Attendance form sends them: {slotId: 'came' | 'missed' | 'holiday' | ''}. */
export function marks(entries) {
    return new Map(Object.entries(entries).map(([id, state]) => [Number(id), state]));
}

/** Every timing of the day marked "came". */
export function allCame(h, id, date) {
    return marks(Object.fromEntries(h.tasksOn(id, date).flatMap((r) => r.slots.map((s) => [s.slot.id, 'came']))));
}
