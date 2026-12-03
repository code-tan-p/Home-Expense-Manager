// The household's records for the daily-use screens: workers, their tasks and timings, and the daily ticks.
//
// This is a port of the computer program's Java services (WorkerService, CatalogService, ScheduleService,
// RoutineService and the Staff, Attendance, Overview and Reports pages). Rules, messages and audit entries are kept the same, so
// a database moved between the phone and the computer reads the same on both. Nothing here works out any pay.
import { BusinessRuleError } from './errors.js';
import * as d from './dates.js';

export const MAX_TIMINGS = 12;
const EARLIEST_DATE = '2000-01-01';
const FAR_FUTURE = '9999-12-31';
const DEFAULT_TASK = 'Daily work';

/** The phone's clock. Tests pass a fixed one. */
export function systemClock() {
    return { today: () => d.localDate(), now: () => d.instant() };
}

export function fixedClock(today, now = today + 'T09:00:00.000Z') {
    return { today: () => today, now: () => now };
}

// ------------------------------------------------------------------ text rules (WorkerService, InputRules)

export function requireText(value, missingMessage, maxLength) {
    if (value === null || value === undefined || String(value).trim() === '') {
        throw new BusinessRuleError(missingMessage);
    }
    const trimmed = String(value).trim();
    if (trimmed.length > maxLength) {
        throw new BusinessRuleError("'" + trimmed + "' is too long. Use at most " + maxLength + ' characters.');
    }
    return trimmed;
}

export function blankToNull(value) {
    return value === null || value === undefined || String(value).trim() === '' ? null : String(value).trim();
}

/** A day from 1 January 2000 up to one year after {@code today}. */
export function requireDate(date, today) {
    if (date === null || date === undefined || date === '') {
        throw new BusinessRuleError('Choose a date.');
    }
    if (!d.isDate(date) || date < EARLIEST_DATE || date > d.plusYears(today, 1)) {
        throw new BusinessRuleError('Choose a date between 2000 and next year.');
    }
    return date;
}

export function requireName(text) {
    const name = text === null || text === undefined ? '' : String(text).trim();
    if (name === '') {
        throw new BusinessRuleError("Enter the worker's name.");
    }
    if (name.length > 100) {
        throw new BusinessRuleError('The name is too long. Use at most 100 characters.');
    }
    return name;
}

export function optionalPhone(text) {
    const phone = text === null || text === undefined ? '' : String(text).trim();
    if (phone.length > 30) {
        throw new BusinessRuleError('The phone number is too long. Use at most 30 characters.');
    }
    return phone;
}

export function limited(text, max, what) {
    const clean = text === null || text === undefined ? '' : String(text).trim();
    if (clean.length > max) {
        throw new BusinessRuleError('Please keep ' + what + ' to ' + max + ' characters or fewer.');
    }
    return clean;
}

/** Java's String.equalsIgnoreCase for the names used here. */
function sameText(a, b) {
    return String(a).toLowerCase() === String(b).toLowerCase();
}

/** Java's String.compareTo: plain code-unit order. */
function compare(a, b) {
    return a < b ? -1 : a > b ? 1 : 0;
}

/** ₹5500.00, as Money.format on the computer. */
export function formatPaise(paise) {
    const negative = paise < 0;
    const abs = Math.abs(paise);
    const text = '₹' + Math.floor(abs / 100) + '.' + String(abs % 100).padStart(2, '0');
    return negative ? '-' + text : text;
}

export class Household {
    constructor(db, clock = systemClock()) {
        this.db = db;
        this.clock = clock;
    }

    today() {
        return this.clock.today();
    }

    audit(workerId, entityType, entityId, action, details) {
        this.db.run('INSERT INTO audit_event (occurred_at, worker_id, entity_type, entity_id, action, details) '
            + 'VALUES (?, ?, ?, ?, ?, ?)', [this.clock.now(), workerId, entityType, entityId, action, details]);
    }

    // ============================================================== worker types (WorkerService)

    listWorkerTypes() {
        return this.db.all('SELECT id, name, built_in FROM worker_type ORDER BY name ASC');
    }

    addWorkerType(name) {
        const trimmed = requireText(name, 'Enter a name for the worker type.', 50);
        if (this.db.get('SELECT id FROM worker_type WHERE name = ?', [trimmed])) {
            throw new BusinessRuleError("A worker type named '" + trimmed + "' already exists.");
        }
        const { lastId } = this.db.run('INSERT INTO worker_type (name, built_in) VALUES (?, 0)', [trimmed]);
        this.audit(null, 'WORKER_TYPE', lastId, 'CREATE', 'name=' + trimmed);
        return { id: lastId, name: trimmed };
    }

    /** The job with this name (any letter case), added to the list the first time it is used. */
    jobNamed(job) {
        const found = this.listWorkerTypes().find((type) => sameText(type.name, job));
        return found ? found.id : this.addWorkerType(job).id;
    }

    // ============================================================== workers (WorkerService)

    getWorker(workerId) {
        if (workerId === null || workerId === undefined) {
            throw new BusinessRuleError('Choose a worker.');
        }
        const worker = this.db.get('SELECT w.id, w.name, w.worker_type_id, w.phone, w.notes, w.created_at, t.name AS type_name '
            + 'FROM worker w JOIN worker_type t ON t.id = w.worker_type_id WHERE w.id = ?', [workerId]);
        if (!worker) {
            throw new BusinessRuleError('Worker #' + workerId + ' was not found.');
        }
        return worker;
    }

    listAllWorkers() {
        return this.db.all('SELECT w.id, w.name, w.worker_type_id, w.phone, w.notes, t.name AS type_name FROM worker w '
            + 'JOIN worker_type t ON t.id = w.worker_type_id ORDER BY w.name ASC, w.id ASC');
    }

    workersEmployedOn(date) {
        return this.db.all('SELECT w.id, w.name, w.worker_type_id, w.phone, w.notes, t.name AS type_name FROM worker w '
            + 'JOIN worker_type t ON t.id = w.worker_type_id WHERE w.id IN (SELECT p.worker_id FROM employment_period p '
            + 'WHERE p.start_date <= ? AND (p.end_date IS NULL OR p.end_date >= ?)) ORDER BY w.name ASC, w.id ASC', [date, date]);
    }

    employmentHistory(workerId) {
        return this.db.all('SELECT id, start_date, end_date, end_reason FROM employment_period WHERE worker_id = ? '
            + 'ORDER BY start_date ASC', [workerId]);
    }

    isEmployedOn(workerId, date) {
        return this.db.value('SELECT COUNT(*) FROM employment_period WHERE worker_id = ? AND start_date <= ? '
            + 'AND (end_date IS NULL OR end_date >= ?)', [workerId, date, date]) > 0;
    }

    isActiveToday(workerId) {
        return this.isEmployedOn(workerId, this.today());
    }

    /** The first day the worker ever started, or null. */
    startedOn(workerId) {
        return this.db.value('SELECT MIN(start_date) FROM employment_period WHERE worker_id = ?', [workerId]);
    }

    createWorker({ name, workerTypeId, phone, notes, employmentStart }) {
        const clean = requireText(name, "Enter the worker's name.", 100);
        if (workerTypeId === null || workerTypeId === undefined) {
            throw new BusinessRuleError('Choose a worker type.');
        }
        const type = this.db.get('SELECT id, name FROM worker_type WHERE id = ?', [workerTypeId]);
        if (!type) {
            throw new BusinessRuleError('The chosen worker type does not exist.');
        }
        if (!employmentStart) {
            throw new BusinessRuleError('Enter the date ' + clean + ' started working.');
        }
        const warnings = this.db.all('SELECT id, name FROM worker WHERE upper(name) = upper(?)', [clean]).map((existing) =>
            "Another worker named '" + existing.name + "' already exists (worker #" + existing.id
            + '). Check that this is not a duplicate entry.');
        const { lastId: workerId } = this.db.run('INSERT INTO worker (name, worker_type_id, phone, notes, created_at) '
            + 'VALUES (?, ?, ?, ?, ?)', [clean, type.id, blankToNull(phone), blankToNull(notes), this.clock.now()]);
        this.db.run('INSERT INTO employment_period (worker_id, start_date) VALUES (?, ?)', [workerId, employmentStart]);
        this.audit(workerId, 'WORKER', workerId, 'CREATE',
            'name=' + clean + '; type=' + type.name + '; employmentStart=' + employmentStart);
        return { workerId, warnings };
    }

    updateDetails(workerId, name, phone, notes) {
        const worker = this.getWorker(workerId);
        const cleanName = requireText(name, "Enter the worker's name.", 100);
        const before = 'name=' + worker.name + '; phone=' + worker.phone + '; notes=' + worker.notes;
        const newPhone = blankToNull(phone);
        const newNotes = blankToNull(notes);
        this.db.run('UPDATE worker SET name = ?, phone = ?, notes = ? WHERE id = ?', [cleanName, newPhone, newNotes, workerId]);
        this.audit(workerId, 'WORKER', workerId, 'UPDATE', 'was: ' + before + '; now: name=' + cleanName
            + '; phone=' + newPhone + '; notes=' + newNotes);
    }

    changeJob(workerId, typeId) {
        const worker = this.getWorker(workerId);
        const type = this.db.get('SELECT id, name FROM worker_type WHERE id = ?', [typeId]);
        if (!type) {
            throw new BusinessRuleError('Choose a job from the list.');
        }
        if (type.id === worker.worker_type_id) {
            return;
        }
        this.db.run('UPDATE worker SET worker_type_id = ? WHERE id = ?', [type.id, workerId]);
        this.audit(workerId, 'WORKER', workerId, 'UPDATE', 'job was: ' + worker.type_name + '; now: ' + type.name);
    }

    /** Moves the first day of the worker's earliest employment. Returns the old first day. */
    changeStartDate(workerId, newStart) {
        this.getWorker(workerId);
        if (!newStart || newStart > this.today()) {
            throw new BusinessRuleError('Choose a start date that is today or earlier.');
        }
        const first = this.employmentHistory(workerId)[0];
        if (!first) {
            throw new BusinessRuleError('This person has no start date.');
        }
        if (first.end_date !== null && newStart > first.end_date) {
            throw new BusinessRuleError('The start date cannot be after the last working day.');
        }
        const old = first.start_date;
        this.db.run('UPDATE employment_period SET start_date = ? WHERE id = ?', [newStart, first.id]);
        this.audit(workerId, 'WORKER', workerId, 'CHANGE_START', 'from ' + old + ' to ' + newStart);
        return old;
    }

    /** True if finalized earnings (made on the computer) reach {@code date} or later. */
    hasEarningsOnOrAfter(workerId, date) {
        return this.db.value("SELECT COUNT(*) FROM earning_run r WHERE r.worker_id = ? AND r.status = 'FINALIZED' "
            + 'AND r.period_end >= ? AND NOT EXISTS (SELECT 1 FROM earning_run_supersession s WHERE s.superseded_run_id = r.id)',
        [workerId, date]) > 0;
    }

    currentWorkBetween(workerId, from, to) {
        return this.db.all('SELECT id, work_date FROM work_record WHERE worker_id = ? AND voided_at IS NULL '
            + 'AND work_date >= ? AND work_date <= ? ORDER BY work_date, id', [workerId, from, to]);
    }

    /** Ends the worker's current employment on {@code lastWorkingDay} (inclusive). */
    deactivate(workerId, lastWorkingDay, reason = null) {
        const worker = this.getWorker(workerId);
        if (!lastWorkingDay) {
            throw new BusinessRuleError('Enter ' + worker.name + "'s last working day.");
        }
        const open = this.employmentHistory(workerId).find((p) => p.end_date === null);
        if (!open) {
            throw new BusinessRuleError(worker.name + ' is not currently active.');
        }
        if (lastWorkingDay < open.start_date) {
            throw new BusinessRuleError('The last working day cannot be before ' + worker.name + ' started ('
                + open.start_date + ').');
        }
        const dayAfter = d.plusDays(lastWorkingDay, 1);
        if (this.hasEarningsOnOrAfter(workerId, dayAfter)) {
            throw new BusinessRuleError(worker.name + ' has earnings recorded after ' + lastWorkingDay
                + '. Choose a later last working day, or correct those earnings first.');
        }
        const later = this.currentWorkBetween(workerId, dayAfter, FAR_FUTURE);
        if (later.length > 0) {
            throw new BusinessRuleError('Work is recorded for ' + worker.name + ' on ' + later[later.length - 1].work_date
                + ', after ' + lastWorkingDay + '. Choose a later last working day, or void those records first.');
        }
        const cleanReason = blankToNull(reason);
        this.db.run('UPDATE employment_period SET end_date = ?, end_reason = ? WHERE id = ?', [lastWorkingDay, cleanReason, open.id]);
        this.audit(workerId, 'WORKER', workerId, 'DEACTIVATE',
            'lastWorkingDay=' + lastWorkingDay + (cleanReason === null ? '' : '; reason=' + cleanReason));
    }

    // ============================================================== tasks (CatalogService)

    activeTasks() {
        return this.db.all('SELECT id, name FROM task WHERE active = 1 ORDER BY name ASC');
    }

    addTask(name) {
        const trimmed = requireText(name, 'Enter a name for the task.', 100);
        if (this.db.get('SELECT id FROM task WHERE name = ?', [trimmed])) {
            throw new BusinessRuleError("A task named '" + trimmed + "' already exists.");
        }
        const { lastId } = this.db.run('INSERT INTO task (name, active) VALUES (?, 1)', [trimmed]);
        this.audit(null, 'TASK', lastId, 'CREATE', 'name=' + trimmed);
        return { id: lastId, name: trimmed };
    }

    /** The active task with this name, or a new one when there is none yet. */
    findOrAddTask(name) {
        const trimmed = requireText(name, 'Enter a name for the task.', 100);
        const found = this.db.get('SELECT id, name, active FROM task WHERE name = ?', [trimmed]);
        if (found && found.active === 1) {
            return { id: found.id, name: found.name };
        }
        return this.addTask(trimmed);
    }

    getActiveTask(taskId) {
        const task = this.db.get('SELECT id, name, active FROM task WHERE id = ?', [taskId]);
        if (!task) {
            throw new BusinessRuleError('Task #' + taskId + ' was not found.');
        }
        if (task.active !== 1) {
            throw new BusinessRuleError("The task '" + task.name + "' is no longer in use.");
        }
        return task;
    }

    // ============================================================== weekly schedule (ScheduleService)

    scheduleVersions(workerId) {
        return this.db.all('SELECT id, effective_from, effective_to FROM work_schedule WHERE worker_id = ? '
            + 'ORDER BY effective_from ASC', [workerId]);
    }

    /**
     * Adds a schedule version from {@code effectiveFrom}. Entries are {day: 1..7, taskId, timesPerDay}. Existing
     * versions are never rewritten; the one in effect on that date ends the day before.
     */
    addScheduleVersion(workerId, effectiveFrom, entries, note = null) {
        const worker = this.getWorker(workerId);
        if (!effectiveFrom) {
            throw new BusinessRuleError('Enter the date the schedule starts.');
        }
        const seen = new Set();
        for (const entry of entries) {
            const key = entry.day + '|' + entry.taskId;
            if (seen.has(key)) {
                throw new BusinessRuleError('The same activity is listed twice on ' + d.DAY_NAMES[entry.day - 1]
                    + '. Different tasks, shifts or start times on one day are fine.');
            }
            seen.add(key);
        }
        const versions = this.scheduleVersions(workerId);
        const description = 'A schedule version for ' + worker.name;
        if (versions.some((v) => v.effective_from === effectiveFrom)) {
            throw new BusinessRuleError(description + ' already starts on ' + effectiveFrom
                + '. Existing versions are not replaced in place; choose a different start date.');
        }
        const containing = versions.find((v) => v.effective_from < effectiveFrom
            && (v.effective_to === null || v.effective_to >= effectiveFrom)) || null;
        let newEnd;
        if (containing) {
            newEnd = containing.effective_to;
        } else {
            const nextStart = versions.map((v) => v.effective_from).filter((s) => s > effectiveFrom).sort()[0];
            newEnd = nextStart === undefined ? null : d.plusDays(nextStart, -1);
        }
        if (this.hasEarningsOnOrAfter(workerId, effectiveFrom)) {
            throw new BusinessRuleError(worker.name + ' has earnings recorded on or after ' + effectiveFrom
                + '. Changing the schedule from that date is not supported yet; choose a later date.');
        }
        const affected = this.currentWorkBetween(workerId, effectiveFrom, newEnd === null ? FAR_FUTURE : newEnd);
        if (affected.length > 0) {
            const last = affected[affected.length - 1].work_date;
            throw new BusinessRuleError('Work is already recorded for ' + worker.name + ' between ' + affected[0].work_date
                + ' and ' + last + '. A schedule change from ' + effectiveFrom
                + ' would change what was expected on those days. Start the new schedule after ' + last
                + ', or void those records first.');
        }
        for (const entry of entries) {
            if (!entry.day) {
                throw new BusinessRuleError('Each schedule entry needs a day of the week.');
            }
            if (!entry.taskId) {
                throw new BusinessRuleError('Each schedule entry needs a task, a shift, or both.');
            }
            this.getActiveTask(entry.taskId);
            const times = entry.timesPerDay ?? 1;
            if (times < 1 || times > 20) {
                throw new BusinessRuleError('A task can be done between 1 and 20 times a day.');
            }
        }
        // Shorten first so the overlap trigger never sees two versions covering the same day.
        if (containing) {
            const end = d.plusDays(effectiveFrom, -1);
            this.db.run('UPDATE work_schedule SET effective_to = ? WHERE id = ?', [end, containing.id]);
            this.audit(workerId, 'WORK_SCHEDULE', containing.id, 'END', 'effectiveTo=' + end);
        }
        const { lastId: scheduleId } = this.db.run('INSERT INTO work_schedule (worker_id, effective_from, effective_to, note) '
            + 'VALUES (?, ?, ?, ?)', [workerId, effectiveFrom, newEnd, blankToNull(note)]);
        for (const entry of entries) {
            this.db.run('INSERT INTO schedule_entry (schedule_id, day_of_week, task_id, times_per_day) VALUES (?, ?, ?, ?)',
                [scheduleId, entry.day, entry.taskId, entry.timesPerDay ?? 1]);
        }
        this.audit(workerId, 'WORK_SCHEDULE', scheduleId, 'CREATE', 'effectiveFrom=' + effectiveFrom + '; effectiveTo='
            + newEnd + '; entries=' + entries.length);
        return scheduleId;
    }

    /** The "Daily work" task used when only weekdays are chosen. */
    defaultTask() {
        return this.activeTasks().find((task) => sameText(task.name, DEFAULT_TASK)) || this.addTask(DEFAULT_TASK);
    }

    // ============================================================== pay text (PayService, read only)

    /** "₹5500.00 a month" from a pay rate set on the computer, or "No pay set yet". */
    payText(workerId, date) {
        const arrangement = this.db.get('SELECT primary_model FROM pay_arrangement WHERE worker_id = ? AND effective_from <= ? '
            + 'AND (effective_to IS NULL OR effective_to >= ?) ORDER BY effective_from ASC', [workerId, date, date]);
        if (!arrangement) {
            return 'No pay set yet';
        }
        const rate = this.db.get('SELECT amount_paise FROM pay_rate WHERE worker_id = ? AND rate_type = ? AND task_id IS NULL '
            + 'AND shift_id IS NULL AND effective_from <= ? AND (effective_to IS NULL OR effective_to >= ?)',
        [workerId, arrangement.primary_model, date, date]);
        if (!rate) {
            return 'No pay set yet';
        }
        const per = {
            MONTHLY_SALARY: 'a month', PER_DAY: 'a day', HOURLY: 'an hour', PER_UNIT: 'per litre', PER_TASK: 'per task',
        }[arrangement.primary_model] || arrangement.primary_model.toLowerCase().replaceAll('_', ' ');
        return formatPaise(rate.amount_paise) + ' ' + per;
    }

    /** What the Staff and worker pages show as the pay: the typed note, else the rate from the computer. */
    payShown(worker) {
        return worker.notes !== null && String(worker.notes).trim() !== '' ? worker.notes : this.payText(worker.id, this.today());
    }

    // ============================================================== routine (RoutineService)

    slotsOf(workerId) {
        return this.db.all('SELECT s.id, s.worker_id, s.task_id, s.name, s.sort_order, s.from_date, s.to_date, s.days, '
            + 't.name AS task_name FROM worker_routine_slot s JOIN task t ON t.id = s.task_id WHERE s.worker_id = ? ORDER BY s.id ASC',
        [workerId]);
    }

    /**
     * The worker's tasks and timings that apply on a date (the timing exists then and the task is done on that weekday),
     * each with its saved mark: done is true, false, or null for not saved; holiday for a day off.
     */
    tasksOn(workerId, date) {
        const onDate = this.slotsOf(workerId).filter((s) => appliesOn(s, date));
        const saved = new Map();
        const off = new Set();
        if (onDate.length > 0) {
            const marks = onDate.map(() => '?').join(', ');
            this.db.all('SELECT slot_id, done, holiday FROM routine_check WHERE work_date = ? AND slot_id IN (' + marks + ')',
                [date, ...onDate.map((s) => s.id)]).forEach((c) => {
                saved.set(c.slot_id, c.done === 1);
                if (c.holiday === 1) {
                    off.add(c.slot_id);
                }
            });
        }
        return groupByTask(onDate, (s) => ({ slot: s, done: saved.has(s.id) ? saved.get(s.id) : null, holiday: off.has(s.id) }));
    }

    /** The tasks a worker has now, whatever the weekday, for the worker page. */
    currentTasks(workerId) {
        return groupByTask(this.slotsOf(workerId).filter((s) => s.to_date === null), (s) => ({ slot: s, done: null, holiday: false }));
    }

    /** After a worker's start date changes, the timings that began on the old start date begin on the new one. */
    moveStart(workerId, oldStart, newStart) {
        this.db.run('UPDATE worker_routine_slot SET from_date = ? WHERE worker_id = ? AND from_date = ?', [newStart, workerId, oldStart]);
    }

    /** Days between two dates that have anything saved. */
    savedDays(workerId, from, to) {
        return new Set(this.db.all('SELECT DISTINCT c.work_date FROM routine_check c JOIN worker_routine_slot s ON s.id = c.slot_id '
            + 'WHERE s.worker_id = ? AND c.work_date BETWEEN ? AND ?', [workerId, from, to]).map((r) => r.work_date));
    }

    /**
     * Saves each timing of a day as one of "came", "missed", "holiday" or "" (not saved: any saved mark is cleared).
     * {@code states} maps a timing's id to its mark. A day still to come can only be given a holiday. Returns how many changed.
     */
    saveDay(workerId, date, states) {
        const worker = this.getWorker(workerId);
        if (!date) {
            throw new BusinessRuleError('Choose a date.');
        }
        const future = date > this.today();
        if (!this.isEmployedOn(workerId, date) && !(future && this.isActiveToday(workerId))) {
            throw new BusinessRuleError(worker.name + ' was not working here on ' + date + '.');
        }
        const onDate = this.slotsOf(workerId).filter((s) => appliesOn(s, date));
        if (onDate.length === 0) {
            throw new BusinessRuleError('No work is set up for ' + worker.name + ' on that day. Use Add work first.');
        }
        const wanted = states instanceof Map ? states : new Map(Object.entries(states || {}).map(([k, v]) => [Number(k), v]));
        let changed = 0;
        for (const slot of onDate) {
            let state = wanted.get(slot.id) ?? '';
            if (!['', 'came', 'missed', 'holiday'].includes(state)) {
                state = '';
            }
            if (future && (state === 'came' || state === 'missed')) {
                throw new BusinessRuleError(date + ' is still to come. Only a holiday can be marked ahead.');
            }
            const existing = this.db.get('SELECT id, done, holiday FROM routine_check WHERE slot_id = ? AND work_date = ?', [slot.id, date]);
            const before = existing === null ? '' : existing.holiday === 1 ? 'holiday' : existing.done === 1 ? 'came' : 'missed';
            if (before === state) {
                continue;
            }
            if (state === '') {
                this.db.run('DELETE FROM routine_check WHERE id = ?', [existing.id]);
            } else {
                const done = state === 'came' ? 1 : 0;
                const holiday = state === 'holiday' ? 1 : 0;
                if (existing === null) {
                    this.db.run('INSERT INTO routine_check (slot_id, work_date, done, holiday, saved_at) VALUES (?, ?, ?, ?, ?)',
                        [slot.id, date, done, holiday, this.clock.now()]);
                } else {
                    this.db.run('UPDATE routine_check SET done = ?, holiday = ?, saved_at = ? WHERE id = ?',
                        [done, holiday, this.clock.now(), existing.id]);
                }
            }
            changed += 1;
            this.audit(workerId, 'ROUTINE', slot.id, 'CHECK', date + ' ' + slot.task_name + ' ' + slot.name + ': '
                + (state === '' ? 'cleared' : state));
        }
        return changed;
    }

    /**
     * Gives the worker a new task with its timings, done on the given weekdays (DAY_NAMES; null or all seven: every
     * day). A task the worker already has is edited, not added again.
     */
    addWork(workerId, taskName, timings, days = null) {
        const worker = this.getWorker(workerId);
        const name = requireText(taskName, 'Enter the name of the work, for example Cook.', 100);
        const clean = cleanTimings(timings);
        if (clean.length === 0) {
            throw new BusinessRuleError('Add at least one timing, for example Morning.');
        }
        const task = this.findOrAddTask(name);
        if (this.slotsOf(workerId).some((s) => s.to_date === null && s.task_id === task.id)) {
            throw new BusinessRuleError(worker.name + ' already has ' + task.name + '. Change its timings with Edit tasks.');
        }
        const dayText = daysText(days);
        const from = this.startOf(workerId);
        clean.forEach((timing, order) => {
            const { lastId } = this.db.run('INSERT INTO worker_routine_slot (worker_id, task_id, name, sort_order, from_date, created_at, days) '
                + 'VALUES (?, ?, ?, ?, ?, ?, ?)', [workerId, task.id, timing, order, from, this.clock.now(), dayText]);
            this.audit(workerId, 'ROUTINE', lastId, 'ADD', task.name + ': ' + timing + (dayText === null ? '' : ' on ' + dayText));
        });
        return task;
    }

    addTiming(workerId, taskId, timing) {
        const worker = this.getWorker(workerId);
        const mine = this.activeFor(workerId, taskId);
        if (mine.length === 0) {
            throw new BusinessRuleError('That work is not set up for ' + worker.name + '.');
        }
        const name = cleanTiming(timing);
        requireFree(mine, name, null);
        const order = Math.max(...mine.map((s) => s.sort_order)) + 1;
        if (mine.length >= MAX_TIMINGS) {
            throw new BusinessRuleError('A task can have at most ' + MAX_TIMINGS + ' timings.');
        }
        const { lastId } = this.db.run('INSERT INTO worker_routine_slot (worker_id, task_id, name, sort_order, from_date, created_at, days) '
            + 'VALUES (?, ?, ?, ?, ?, ?, ?)', [workerId, mine[0].task_id, name, order, this.startOf(workerId), this.clock.now(), mine[0].days]);
        this.audit(workerId, 'ROUTINE', lastId, 'ADD', mine[0].task_name + ': ' + name);
    }

    renameTiming(workerId, slotId, timing) {
        const slot = this.ownSlot(workerId, slotId);
        const name = cleanTiming(timing);
        requireFree(this.activeFor(workerId, slot.task_id), name, slot.id);
        this.db.run('UPDATE worker_routine_slot SET name = ? WHERE id = ?', [name, slot.id]);
        this.audit(workerId, 'ROUTINE', slot.id, 'RENAME', slot.task_name + ': ' + slot.name + ' -> ' + name);
    }

    deleteTiming(workerId, slotId) {
        const slot = this.ownSlot(workerId, slotId);
        if (this.activeFor(workerId, slot.task_id).length <= 1) {
            throw new BusinessRuleError('This is the only timing of ' + slot.task_name + '. Delete the whole task instead.');
        }
        this.end(slot);
    }

    /** New weekdays for a task: every one of its timings. */
    setTaskDays(workerId, taskId, days) {
        const mine = this.activeFor(workerId, taskId);
        if (mine.length === 0) {
            throw new BusinessRuleError('That work is not set up for this person.');
        }
        const text = daysText(days);
        mine.forEach((slot) => this.db.run('UPDATE worker_routine_slot SET days = ? WHERE id = ?', [text, slot.id]));
        this.audit(workerId, 'ROUTINE', mine[0].id, 'DAYS', mine[0].task_name + ': ' + (text === null ? 'every day' : text));
    }

    deleteTask(workerId, taskId) {
        const mine = this.activeFor(workerId, taskId);
        if (mine.length === 0) {
            throw new BusinessRuleError('That work is not set up for this person.');
        }
        mine.forEach((slot) => this.end(slot));
    }

    /** A timing that was ticked gets an end date (yesterday), so earlier days keep it; one never ticked is removed. */
    end(slot) {
        const what = slot.task_name + ': ' + slot.name;
        if (this.db.value('SELECT COUNT(*) FROM routine_check WHERE slot_id = ?', [slot.id]) > 0) {
            const last = d.plusDays(this.today(), -1);
            this.db.run('UPDATE worker_routine_slot SET to_date = ? WHERE id = ?', [last < slot.from_date ? slot.from_date : last, slot.id]);
            this.audit(slot.worker_id, 'ROUTINE', slot.id, 'END', what);
        } else {
            this.audit(slot.worker_id, 'ROUTINE', slot.id, 'REMOVE', what);
            this.db.run('DELETE FROM worker_routine_slot WHERE id = ?', [slot.id]);
        }
    }

    activeFor(workerId, taskId) {
        return this.slotsOf(workerId).filter((s) => s.to_date === null && s.task_id === Number(taskId));
    }

    ownSlot(workerId, slotId) {
        const slot = this.slotsOf(workerId).find((s) => s.id === Number(slotId));
        if (!slot || slot.to_date !== null) {
            throw new BusinessRuleError('That timing was not found.');
        }
        return slot;
    }

    /** New timings count from the day the worker first started, so earlier days can be filled in too. */
    startOf(workerId) {
        return this.startedOn(workerId) ?? this.today();
    }

    // ============================================================== screens

    /** Staff > Add staff (StaffController.add). The days now belong to each task (Add work), not to the person. */
    addStaff({ name, jobName, phone, start, payNote }) {
        return this.db.tx(() => {
            const job = jobName === null || jobName === undefined || String(jobName).trim() === ''
                ? 'House help' : limited(String(jobName).trim(), 50, 'the type of worker');
            const typeId = this.jobNamed(job);
            const cleanName = requireName(name);
            const cleanPhone = optionalPhone(phone);
            const note = payNote === null || payNote === undefined || String(payNote).trim() === ''
                ? null : limited(String(payNote).trim(), 100, 'the pay');
            requireDate(start, this.today());
            const created = this.createWorker({ name: cleanName, workerTypeId: typeId, phone: cleanPhone, notes: note, employmentStart: start });
            return { workerId: created.workerId, name: cleanName, duplicate: created.warnings.length > 0 };
        });
    }

    /** Edit details on the worker page: name, type of worker, phone, pay (as typed) and start date, all or nothing. */
    editDetails(workerId, { name, jobName, phone, payNote, start }) {
        return this.db.tx(() => {
            const cleanName = requireName(name);
            const cleanPhone = optionalPhone(phone);
            const job = limited(jobName === null || jobName === undefined ? '' : String(jobName).trim(), 50, 'the type of worker');
            const note = payNote === null || payNote === undefined || String(payNote).trim() === ''
                ? null : limited(String(payNote).trim(), 100, 'the pay');
            requireDate(start, this.today());
            this.updateDetails(workerId, cleanName, cleanPhone, note);
            this.changeJob(workerId, this.jobNamed(job));
            const oldStart = this.startedOn(workerId) ?? start;
            if (oldStart !== start) {
                this.changeStartDate(workerId, start);
                this.moveStart(workerId, oldStart, start);
            }
        });
    }

    /** Remove staff: the employment ends (yesterday, or today for someone who started today). Everything is kept. */
    removeStaff(workerId) {
        return this.db.tx(() => {
            const today = this.today();
            const latestStart = this.db.value('SELECT MAX(start_date) FROM employment_period WHERE worker_id = ?', [workerId]) ?? today;
            const lastDay = latestStart < today ? d.plusDays(today, -1) : today;
            this.deactivate(workerId, lastDay, null);
            return this.getWorker(workerId).name;
        });
    }

    /** Bring back (WorkerService.reactivate): a new employment from {@code startDate}, after the last one ended. */
    reactivate(workerId, startDate = this.today()) {
        const worker = this.getWorker(workerId);
        if (!startDate) {
            throw new BusinessRuleError('Enter the date ' + worker.name + ' starts working again.');
        }
        const history = this.employmentHistory(workerId);
        if (history.some((p) => p.end_date === null)) {
            throw new BusinessRuleError(worker.name + ' is already active.');
        }
        const latest = history.reduce((a, b) => (a === null || b.start_date > a.start_date ? b : a), null);
        if (latest !== null && !(startDate > latest.end_date)) {
            throw new BusinessRuleError(worker.name + "'s previous employment ended on " + latest.end_date
                + '. The new start date must be after that.');
        }
        this.db.run('INSERT INTO employment_period (worker_id, start_date) VALUES (?, ?)', [workerId, startDate]);
        this.audit(workerId, 'WORKER', workerId, 'REACTIVATE', 'startDate=' + startDate);
        return worker.name;
    }

    /** Staff > View staff: the people working here today. */
    staffList() {
        return this.listAllWorkers().filter((w) => this.isActiveToday(w.id)).map((w) => ({
            worker: w, active: true, payText: this.payShown(w),
        }));
    }

    /** Attendance: everyone employed on the day and still working here today, with their work for that day. */
    todayView(date) {
        return this.workersEmployedOn(date).filter((worker) => this.isActiveToday(worker.id))
            .map((worker) => ({ worker, rows: this.tasksOn(worker.id, date) }));
    }

    /** The small month calendar: Monday-first weeks, null for the empty cells. */
    calendar(month, selected) {
        return { month, weeks: weeksOf(month), today: this.today(), selected, previous: d.plusMonths(month, -1), next: d.plusMonths(month, 1) };
    }

    /**
     * Overview (DashboardController). Day view: what each worker had marked on the picked day. Month view: per task and
     * timing, the shifts came, missed and given as holiday on days that have ended (counts are final at midnight).
     * Removed staff are listed apart, and only for a day or month they were working here.
     */
    overview({ month = null, date = null, view = 'day', year = null } = {}) {
        const today = this.today();
        const day = date ?? today;
        const shown = month ?? d.monthOf(day);
        const first = d.firstOfMonth(shown);
        const lastOfMonth = d.lastOfMonth(shown);
        const yesterday = d.plusDays(today, -1);
        const last = d.min(lastOfMonth, yesterday);
        const byMonth = view === 'month';
        const periodFrom = byMonth ? first : day;
        const periodTo = byMonth ? lastOfMonth : day;
        const cards = [];
        const removedCards = [];
        for (const worker of this.listAllWorkers()) {
            const activeNow = this.isActiveToday(worker.id);
            const history = this.employmentHistory(worker.id);
            if (!activeNow && !history.some((e) => e.start_date <= periodTo && (e.end_date === null || e.end_date >= periodFrom))) {
                continue;
            }
            const started = history.map((e) => e.start_date).sort()[0] ?? first;
            const monthNote = started > lastOfMonth ? worker.name + ' had not started working yet.' : null;
            const startedNote = started > first && started <= lastOfMonth ? 'Started from ' + d.dayShortDate(started) : null;
            const from = started > first ? started : first;
            const slots = this.slotsOf(worker.id);
            const saved = new Map();
            const off = new Set();
            this.db.all('SELECT c.slot_id, c.work_date, c.done, c.holiday FROM routine_check c JOIN worker_routine_slot s ON s.id = c.slot_id '
                + 'WHERE s.worker_id = ? AND c.work_date BETWEEN ? AND ?', [worker.id, first, last]).forEach((c) => {
                saved.set(c.slot_id + '|' + c.work_date, c.done === 1);
                if (c.holiday === 1) {
                    off.add(c.slot_id + '|' + c.work_date);
                }
            });
            const perTask = new Map();
            const counter = (slot) => {
                if (!perTask.has(slot.task_name)) {
                    perTask.set(slot.task_name, new Map());
                }
                const bySlot = perTask.get(slot.task_name);
                if (!bySlot.has(slot.name)) {
                    bySlot.set(slot.name, [0, 0, 0]);
                }
                return bySlot.get(slot.name);
            };
            for (const slot of slots) {
                if (slot.to_date === null || slot.to_date >= first) {
                    counter(slot);
                }
            }
            for (let at = from; at <= last; at = d.plusDays(at, 1)) {
                for (const slot of slots) {
                    // every shift counts from the 1st of the month until the timing is removed
                    if ((slot.to_date !== null && at > slot.to_date) || !worksOn(slot, at)) {
                        continue;
                    }
                    const c = counter(slot);
                    // a holiday is neither came nor missed
                    if (off.has(slot.id + '|' + at)) {
                        c[2] += 1;
                        continue;
                    }
                    c[1] += 1;
                    if (saved.get(slot.id + '|' + at) === true) {
                        c[0] += 1;
                    }
                }
            }
            let tasks = [...perTask.entries()].sort((a, b) => compare(a[0], b[0])).map(([task, bySlot]) => {
                const slotCounts = [...bySlot.entries()].map(([name, c]) => ({ name, came: c[0], total: c[1], holiday: c[2], missed: c[1] - c[0] }));
                const came = slotCounts.reduce((n, s) => n + s.came, 0);
                const total = slotCounts.reduce((n, s) => n + s.total, 0);
                const holiday = slotCounts.reduce((n, s) => n + s.holiday, 0);
                return { task, came, total, missed: total - came, holiday, percent: total === 0 ? 0 : Math.round((came * 100) / total), slots: slotCounts };
            });
            if (monthNote !== null) {
                tasks = [];
            }
            const dayPart = this.dayCard(worker, history, day, today);
            (activeNow ? cards : removedCards).push({ worker, tasks, ...dayPart, monthNote, startedNote });
        }
        const pickerYear = year ?? Number(shown.slice(0, 4));
        return {
            month: shown, day, monthView: byMonth, cards, removedCards,
            calendar: this.calendar(shown, day),
            pickerYear,
            pickerMonths: Array.from({ length: 12 }, (_, i) => String(pickerYear).padStart(4, '0') + '-' + String(i + 1).padStart(2, '0')),
            thisMonth: d.monthOf(today),
            recordedTill: shown === d.monthOf(today)
                ? (d.dayOfMonth(today) === 1 ? 'Nothing recorded yet this month' : 'Recorded till ' + d.dayShortDate(yesterday))
                : null,
        };
    }

    /** What the picked day says for one worker: not started, a holiday, still to come, nothing recorded, or the saved ticks. */
    dayCard(worker, history, day, today) {
        const started = history.map((e) => e.start_date).sort()[0] ?? null;
        if (started !== null && day < started) {
            return { dayNote: worker.name + ' had not started working yet.', dayRows: [] };
        }
        const rows = this.tasksOn(worker.id, day);
        if (holidayDay(rows)) {
            return { dayNote: 'Holiday — ' + worker.name + (day > today ? ' has' : ' had') + ' the day off.', dayRows: [] };
        }
        if (day > today) {
            return { dayNote: 'This day has not come yet.', dayRows: [] };
        }
        if (!rows.some((r) => r.slots.some((s) => s.done !== null))) {
            return { dayNote: 'Work has not been recorded for this day.', dayRows: [] };
        }
        return { dayNote: null, dayRows: rows };
    }

    /** Everything the worker page shows: details, and the tasks as they are now with their days and timings. */
    workerPage(workerId) {
        const worker = this.getWorker(workerId);
        return {
            worker,
            active: this.isActiveToday(workerId),
            payText: this.payShown(worker),
            started: this.startedOn(workerId),
            rows: this.currentTasks(workerId),
        };
    }

    /** Reports: everyone, working staff first, then removed staff. */
    reports() {
        const rows = this.listAllWorkers().map((worker) => {
            const history = this.employmentHistory(worker.id);
            return {
                worker,
                active: this.isActiveToday(worker.id),
                started: history.map((e) => e.start_date).sort()[0] ?? null,
                lastDay: history.length === 0 ? null : history[history.length - 1].end_date,
            };
        });
        rows.sort((a, b) => (a.active === b.active ? compare(a.worker.name.toLowerCase(), b.worker.name.toLowerCase()) : a.active ? -1 : 1));
        const today = this.today();
        const years = [];
        for (let y = Number(today.slice(0, 4)); y >= 2020; y--) {
            years.push(y);
        }
        return { rows, years, thisYear: Number(today.slice(0, 4)), thisMonth: Number(today.slice(5, 7)) };
    }

    /**
     * The month as a grid for a report: days down the side (up to today), tasks across the top with their timings
     * below, ✓ came, ✗ missed, H holiday or blank in each cell, then the Came, Missed and Holiday totals.
     */
    attendance(workerId, month) {
        const today = this.today();
        const columns = new Map();
        const days = [];
        for (let at = d.firstOfMonth(month); at <= d.lastOfMonth(month) && at <= today; at = d.plusDays(at, 1)) {
            const cells = new Map();
            for (const row of this.tasksOn(workerId, at)) {
                if (!columns.has(row.task.name)) {
                    columns.set(row.task.name, new Map());
                }
                const bySlot = columns.get(row.task.name);
                for (const s of row.slots) {
                    if (!bySlot.has(s.slot.name)) {
                        bySlot.set(s.slot.name, [0, 0, 0]);
                    }
                    const c = bySlot.get(s.slot.name);
                    const key = row.task.name + '|' + s.slot.name;
                    if (s.holiday) {
                        cells.set(key, 'H');
                        c[2] += 1;
                    } else if (s.done === null) {
                        cells.set(key, '');
                    } else if (s.done) {
                        cells.set(key, '✓');
                        c[0] += 1;
                    } else {
                        cells.set(key, '✗');
                        c[1] += 1;
                    }
                }
            }
            days.push([at, cells]);
        }
        const groups = [];
        const spans = [];
        const subHeads = [];
        const keys = [];
        columns.forEach((bySlot, task) => {
            groups.push(task);
            spans.push(bySlot.size);
            bySlot.forEach((_, name) => {
                subHeads.push(name);
                keys.push(task + '|' + name);
            });
        });
        const rows = days.map(([at, cells]) => [d.dayOfMonth(at) + ' ' + d.shortDayName(d.dayName(at)), ...keys.map((k) => cells.get(k) ?? '')]);
        const totals = (label, i) => [label, ...[...columns.values()].flatMap((bySlot) => [...bySlot.values()].map((c) => String(c[i])))];
        rows.push(totals('Came', 0), totals('Missed', 1), totals('Holiday', 2));
        return { groups, spans, subHeads, rows };
    }

    /** Why there is nothing to download for that month, or null when there is something. */
    emptyReport(workerId, month) {
        const worker = this.getWorker(workerId);
        const name = d.monthTitle(month);
        if (d.firstOfMonth(month) > this.today()) {
            return name + ' has not come yet.';
        }
        const started = this.startedOn(workerId);
        if (started !== null && started > d.lastOfMonth(month)) {
            return worker.name + ' had not started working yet in ' + name + '.';
        }
        const cameOnce = this.attendance(workerId, month).rows.some((r) => r.includes('✓'));
        return cameOnce ? null : worker.name + ' did not work a single day in ' + name + '.';
    }
}

/** True when every timing of every task that day is a holiday. */
export function holidayDay(rows) {
    return rows.length > 0 && rows.every((r) => r.slots.every((s) => s.holiday));
}

/** Timings grouped by task: tasks by name, timings in the order they were added. */
function groupByTask(slots, view) {
    const byTask = new Map();
    [...slots].sort((a, b) => a.sort_order - b.sort_order || a.id - b.id).forEach((s) => {
        if (!byTask.has(s.task_id)) {
            byTask.set(s.task_id, { task: { id: s.task_id, name: s.task_name }, slots: [] });
        }
        byTask.get(s.task_id).slots.push(view(s));
    });
    return [...byTask.values()].sort((a, b) => compare(a.task.name.toLowerCase(), b.task.name.toLowerCase()));
}

function weeksOf(month) {
    const weeks = [];
    let week = [];
    const firstDay = d.firstOfMonth(month);
    for (let i = 1; i < d.dayOfWeek(firstDay); i++) {
        week.push(null);
    }
    for (let day = firstDay; day <= d.lastOfMonth(month); day = d.plusDays(day, 1)) {
        week.push(day);
        if (week.length === 7) {
            weeks.push(week);
            week = [];
        }
    }
    if (week.length > 0) {
        while (week.length < 7) {
            week.push(null);
        }
        weeks.push(week);
    }
    return weeks;
}

/** The task is done on that date's weekday. An empty list of days means every day. */
export function worksOn(slot, date) {
    return worksOnDay(slot, d.dayName(date));
}

export function worksOnDay(slot, dayName) {
    return slot.days === null || slot.days === undefined || String(slot.days).trim() === '' || String(slot.days).split(',').includes(dayName);
}

/** "Every day", "Mon–Sat", or the days, such as "Mon, Wed, Fri" (RoutineSlot.daysLabel). */
export function daysLabel(slot) {
    const set = d.DAY_NAMES.filter((day) => worksOnDay(slot, day));
    if (set.length === 7) {
        return 'Every day';
    }
    if (set.length === 6 && !set.includes('SUNDAY')) {
        return 'Mon–Sat';
    }
    return set.map((day) => d.shortDayName(day)).join(', ');
}

/** "MONDAY,TUESDAY" for some days; null for every day. At least one day is needed. */
function daysText(days) {
    if (days === null || days === undefined) {
        return null;
    }
    const set = d.DAY_NAMES.filter((day) => [...days].includes(day));
    if (set.length === 0) {
        throw new BusinessRuleError('Tick at least one day the work is done on.');
    }
    return set.length === 7 ? null : set.join(',');
}

function appliesOn(slot, date) {
    return covers(slot, date) && worksOn(slot, date);
}

function covers(slot, date) {
    return date >= slot.from_date && (slot.to_date === null || date <= slot.to_date);
}

function cleanTiming(timing) {
    return requireText(timing, 'Type a timing, for example Morning.', 40);
}

function cleanTimings(timings) {
    const clean = [];
    for (const timing of timings || []) {
        if (timing === null || timing === undefined || String(timing).trim() === '') {
            continue;
        }
        const name = cleanTiming(timing);
        if (!clean.some((c) => sameText(c, name))) {
            clean.push(name);
        }
    }
    if (clean.length > MAX_TIMINGS) {
        throw new BusinessRuleError('A task can have at most ' + MAX_TIMINGS + ' timings.');
    }
    return clean;
}

function requireFree(mine, name, except) {
    if (mine.some((s) => s.id !== except && sameText(s.name, name))) {
        throw new BusinessRuleError("There is already a timing called '" + name + "'.");
    }
}
