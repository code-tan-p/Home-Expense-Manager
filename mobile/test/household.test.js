// The daily-use rules, ported from the computer program's StaffPagesTest and WorkerPageTest, and the rules for weekdays,
// holidays, the Overview and Reports that came after.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { household, addWorker, marks, allCame } from './helpers.js';
import { BusinessRuleError } from '../src/core/errors.js';
import { daysLabel } from '../src/core/household.js';

const MON_SAT = ['MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY', 'SATURDAY'];

function rejects(fn, text) {
    assert.throws(fn, (e) => e instanceof BusinessRuleError && e.message.includes(text), 'expected: ' + text);
}

function slotIds(h, id, date, task = null) {
    const rows = h.tasksOn(id, date);
    return (task === null ? rows[0] : rows.find((r) => r.task.name === task)).slots.map((s) => s.slot.id);
}

test('adding staff creates the worker, the start date and the job; days now belong to each task', () => {
    const h = household();
    const id = addWorker(h, 'Anita', '2026-03-15', 'Maid');
    const w = h.getWorker(id);
    assert.equal(w.name, 'Anita');
    assert.equal(w.type_name, 'Maid');
    assert.equal(w.notes, '5000 per month');
    assert.equal(w.phone, null);
    assert.deepEqual(h.employmentHistory(id).map((p) => p.start_date), ['2026-03-15']);
    assert.equal(h.scheduleVersions(id).length, 0, 'no weekly schedule for the person');
    assert.equal(h.db.value("SELECT COUNT(*) FROM audit_event WHERE entity_type = 'WORKER' AND action = 'CREATE'"), 1);
});

test('a new type of worker is added to the list the first time, and reused in any letter case', () => {
    const h = household();
    addWorker(h, 'Raju', '2026-03-01', 'Night guard');
    addWorker(h, 'Shyam', '2026-03-01', 'night GUARD');
    assert.equal(h.listWorkerTypes().filter((t) => t.name.toLowerCase() === 'night guard').length, 1);
    const blank = h.addStaff({ name: 'Mina', jobName: '  ', start: '2026-03-01' }).workerId;
    assert.equal(h.getWorker(blank).type_name, 'House help');
});

test('adding staff checks the name, the date and the job, and saves nothing when one is wrong', () => {
    const h = household();
    rejects(() => h.addStaff({ name: ' ', jobName: 'Cook', start: '2026-03-01' }), "Enter the worker's name.");
    rejects(() => h.addStaff({ name: 'A', jobName: 'Cook', start: '1999-12-31' }), 'Choose a date between 2000');
    rejects(() => h.addStaff({ name: 'A', jobName: 'x'.repeat(51), start: '2026-03-01' }), 'the type of worker');
    rejects(() => h.addStaff({ name: 'A', jobName: 'Cook', phone: '1'.repeat(31), start: '2026-03-01' }), 'phone number is too long');
    assert.equal(h.db.value('SELECT COUNT(*) FROM worker'), 0);
    assert.equal(h.db.value("SELECT COUNT(*) FROM worker_type WHERE name = 'Cook'"), 1, 'the built-in Cook only');
});

test('a second worker with the same name is added with a warning', () => {
    const h = household();
    addWorker(h, 'Anita');
    assert.equal(h.addStaff({ name: 'anita', jobName: 'Maid', start: '2026-03-01' }).duplicate, true);
});

test('each timing is saved as came, missed, holiday or cleared (Attendance)', () => {
    const h = household('2026-04-10');
    const id = addWorker(h);
    h.addWork(id, 'Cook', ['Morning', 'Evening']);
    const rows = h.tasksOn(id, '2026-04-06');
    assert.deepEqual(rows[0].slots.map((s) => s.slot.name), ['Morning', 'Evening']);
    assert.deepEqual(rows[0].slots.map((s) => s.done), [null, null], 'nothing saved yet');
    const [morning, evening] = slotIds(h, id, '2026-04-06');
    assert.equal(h.saveDay(id, '2026-04-06', marks({ [morning]: 'came', [evening]: 'missed' })), 2);
    assert.deepEqual(h.tasksOn(id, '2026-04-06')[0].slots.map((s) => [s.done, s.holiday]), [[true, false], [false, false]]);
    assert.equal(h.saveDay(id, '2026-04-06', marks({ [morning]: 'came', [evening]: 'missed' })), 0, 'the same again changes nothing');
    h.saveDay(id, '2026-04-06', marks({ [morning]: 'holiday', [evening]: '' }));
    assert.deepEqual(h.tasksOn(id, '2026-04-06')[0].slots.map((s) => [s.done, s.holiday]), [[false, true], [null, false]]);
    assert.equal(h.db.value('SELECT COUNT(*) FROM routine_check'), 1, 'a cleared timing is not kept');
    const log = h.db.all("SELECT details FROM audit_event WHERE action = 'CHECK' ORDER BY id").map((r) => r.details);
    assert.deepEqual(log.slice(-2), ['2026-04-06 Cook Morning: holiday', '2026-04-06 Cook Evening: cleared']);
    rejects(() => h.addWork(id, 'cook', ['Night']), 'already has Cook');
    rejects(() => h.addWork(id, 'Dust', []), 'Add at least one timing');
    rejects(() => h.addWork(id, ' ', ['Morning']), 'Enter the name of the work');
});

test('a day still to come can only be given a holiday', () => {
    const h = household('2026-04-10');
    const id = addWorker(h);
    h.addWork(id, 'Cook', ['Morning']);
    const [morning] = slotIds(h, id, '2026-04-20');
    rejects(() => h.saveDay(id, '2026-04-20', marks({ [morning]: 'came' })), 'Only a holiday can be marked ahead');
    assert.equal(h.saveDay(id, '2026-04-20', marks({ [morning]: 'holiday' })), 1);
    assert.equal(h.tasksOn(id, '2026-04-20')[0].slots[0].holiday, true);
});

test('a task is done on its own weekdays; a day it is not done shows nothing', () => {
    const h = household('2026-04-10');
    const id = addWorker(h);
    const task = h.addWork(id, 'Cook', ['Morning'], MON_SAT);
    h.addWork(id, 'Garden', ['Evening'], ['SUNDAY']);
    // 2026-04-05 is a Sunday, 2026-04-06 a Monday
    assert.deepEqual(h.tasksOn(id, '2026-04-05').map((r) => r.task.name), ['Garden']);
    assert.deepEqual(h.tasksOn(id, '2026-04-06').map((r) => r.task.name), ['Cook']);
    const rows = h.currentTasks(id);
    assert.deepEqual(rows.map((r) => [r.task.name, daysLabel(r.slots[0].slot)]), [['Cook', 'Mon–Sat'], ['Garden', 'Sun']]);
    h.addTiming(id, task.id, 'Night');
    assert.equal(h.slotsOf(id).find((s) => s.name === 'Night').days, MON_SAT.join(','), 'a new timing keeps the task days');
    h.setTaskDays(id, task.id, ['MONDAY', 'WEDNESDAY', 'FRIDAY']);
    assert.equal(daysLabel(h.currentTasks(id)[0].slots[0].slot), 'Mon, Wed, Fri');
    rejects(() => h.saveDay(id, '2026-04-07', marks({})), 'No work is set up');
    h.setTaskDays(id, task.id, [...MON_SAT, 'SUNDAY']);
    assert.equal(h.slotsOf(id)[0].days, null, 'all seven days is every day');
    assert.equal(daysLabel(h.currentTasks(id)[0].slots[0].slot), 'Every day');
    rejects(() => h.setTaskDays(id, task.id, []), 'Tick at least one day');
    rejects(() => h.addWork(id, 'Dust', ['Morning'], []), 'Tick at least one day');
});

test('a day before the worker started, or a day with no work, cannot be saved', () => {
    const h = household('2026-04-10');
    const id = addWorker(h, 'Anita', '2026-04-01');
    rejects(() => h.saveDay(id, '2026-04-02', marks({})), 'No work is set up');
    h.addWork(id, 'Cook', ['Morning']);
    rejects(() => h.saveDay(id, '2026-03-31', marks({})), 'was not working here on 2026-03-31');
    assert.deepEqual(h.tasksOn(id, '2026-03-31'), [], 'timings start on the first working day');
});

test('timings can be renamed, added and deleted; days already saved keep what was ticked (WorkerPageTest)', () => {
    const h = household('2026-04-10');
    const id = addWorker(h);
    const other = addWorker(h, 'Bina');
    const task = h.addWork(id, 'Iron', ['Morning', 'Evening']);
    const [morning, evening] = slotIds(h, id, '2026-04-06');
    h.saveDay(id, '2026-04-06', marks({ [morning]: 'came', [evening]: 'came' }));
    h.renameTiming(id, morning, 'Early');
    h.addTiming(id, task.id, 'Night');
    rejects(() => h.addTiming(id, task.id, 'night'), 'already a timing');
    h.deleteTiming(id, evening);
    assert.deepEqual(h.tasksOn(id, '2026-04-06')[0].slots.map((s) => s.slot.name), ['Early', 'Evening', 'Night']);
    assert.deepEqual(h.tasksOn(id, '2026-04-10')[0].slots.map((s) => s.slot.name), ['Early', 'Night']);
    rejects(() => h.renameTiming(other, morning, 'Hacked'), 'not found');
    h.deleteTask(id, task.id);
    assert.deepEqual(h.tasksOn(id, '2026-04-10'), []);
    assert.equal(h.tasksOn(id, '2026-04-06').length, 1, 'the saved day still shows the task');
    assert.equal(h.db.value("SELECT COUNT(*) FROM worker_routine_slot WHERE name = 'Night'"), 0);
    assert.equal(h.db.value("SELECT COUNT(*) FROM worker_routine_slot WHERE to_date = '2026-04-09'"), 2);
});

test('the only timing of a task cannot be deleted on its own, and a task can have at most 12 timings', () => {
    const h = household();
    const id = addWorker(h);
    const task = h.addWork(id, 'Cook', ['Morning']);
    const [slot] = slotIds(h, id, '2026-04-10');
    rejects(() => h.deleteTiming(id, slot), 'Delete the whole task instead');
    for (let i = 2; i <= 12; i++) {
        h.addTiming(id, task.id, 'T' + i);
    }
    rejects(() => h.addTiming(id, task.id, 'T13'), 'at most 12 timings');
    rejects(() => h.addWork(id, 'Dust', Array.from({ length: 13 }, (_, i) => 'T' + i)), 'at most 12 timings');
});

test('tasks are listed by name, timings in the order they were added', () => {
    const h = household();
    const id = addWorker(h);
    h.addWork(id, 'sweep', ['Evening', 'Morning']);
    h.addWork(id, 'Cook', ['Night']);
    const rows = h.tasksOn(id, '2026-04-10');
    assert.deepEqual(rows.map((r) => r.task.name), ['Cook', 'sweep']);
    assert.deepEqual(rows[1].slots.map((s) => s.slot.name), ['Evening', 'Morning']);
});

test('edit details changes name, job, phone, pay and start date together; timings move with the start', () => {
    const h = household('2026-04-10');
    const id = addWorker(h, 'Anita', '2026-03-01');
    h.addWork(id, 'Cook', ['Morning']);
    h.editDetails(id, { name: 'Anita Devi', jobName: 'Cook', phone: '98100 00000', payNote: '', start: '2026-02-15' });
    const w = h.getWorker(id);
    assert.equal(w.name, 'Anita Devi');
    assert.equal(w.type_name, 'Cook');
    assert.equal(w.phone, '98100 00000');
    assert.equal(w.notes, null);
    assert.equal(h.startedOn(id), '2026-02-15');
    assert.equal(h.slotsOf(id)[0].from_date, '2026-02-15');
    rejects(() => h.editDetails(id, { name: 'X', jobName: 'Cook', start: '2026-05-01' }), 'today or earlier');
    assert.equal(h.getWorker(id).name, 'Anita Devi', 'a rejected edit changes nothing');
});

test('remove staff ends the employment yesterday and keeps everything; bring back starts again today', () => {
    const h = household('2026-04-10');
    const id = addWorker(h, 'Anita', '2026-03-01');
    h.addWork(id, 'Cook', ['Morning']);
    h.saveDay(id, '2026-04-09', allCame(h, id, '2026-04-09'));
    assert.equal(h.removeStaff(id), 'Anita');
    assert.equal(h.employmentHistory(id)[0].end_date, '2026-04-09');
    assert.deepEqual(h.staffList(), []);
    assert.deepEqual(h.todayView('2026-04-08'), [], 'removed staff never show on Attendance');
    assert.equal(h.tasksOn(id, '2026-04-09')[0].slots[0].done, true);
    rejects(() => h.removeStaff(id), 'is not currently active');
    rejects(() => h.reactivate(id, '2026-04-09'), 'must be after that');
    assert.equal(h.reactivate(id), 'Anita');
    assert.deepEqual(h.employmentHistory(id).map((p) => [p.start_date, p.end_date]), [['2026-03-01', '2026-04-09'], ['2026-04-10', null]]);
    rejects(() => h.reactivate(id), 'is already active');
});

test('someone who started today is removed from today', () => {
    const h = household('2026-04-10');
    const id = addWorker(h, 'Anita', '2026-04-10');
    h.removeStaff(id);
    assert.equal(h.employmentHistory(id)[0].end_date, '2026-04-10');
});

test('the month view counts each timing on its weekdays that have ended; a holiday is neither came nor missed', () => {
    const h = household('2026-04-04');
    const id = addWorker(h, 'Anita', '2026-03-01');
    h.addWork(id, 'Cook', ['Morning', 'Evening']);
    h.addWork(id, 'Dust', ['Morning'], ['WEDNESDAY', 'THURSDAY']);
    const [cm, ce] = slotIds(h, id, '2026-04-01', 'Cook');
    const [dust] = slotIds(h, id, '2026-04-01', 'Dust');
    h.saveDay(id, '2026-04-01', marks({ [cm]: 'came', [ce]: 'came', [dust]: 'came' }));
    h.saveDay(id, '2026-04-02', marks({ [cm]: 'came', [ce]: 'holiday', [dust]: 'missed' }));
    h.saveDay(id, '2026-04-04', marks({ [cm]: 'came', [ce]: 'came' })); // today: not counted yet
    const o = h.overview({ month: '2026-04', view: 'month' });
    const [card] = o.cards;
    assert.equal(card.worker.name, 'Anita');
    // 1, 2 and 3 April have ended. Cook: 2 timings x 3 days, less one holiday. Dust: Wednesday 1st and Thursday 2nd.
    assert.deepEqual(card.tasks.map((t) => [t.task, t.came, t.total, t.missed, t.holiday]), [['Cook', 3, 5, 2, 1], ['Dust', 1, 2, 1, 0]]);
    assert.deepEqual(card.tasks[0].slots.map((s) => [s.name, s.came, s.total, s.holiday]), [['Morning', 2, 3, 0], ['Evening', 1, 2, 1]]);
    assert.equal(card.tasks[0].percent, 60);
    assert.equal(o.recordedTill, 'Recorded till Fri, 3 Apr');
    const march = h.overview({ month: '2026-03', view: 'month' }).cards[0];
    assert.deepEqual(march.tasks.map((t) => [t.task, t.came, t.total]), [['Cook', 0, 62], ['Dust', 0, 8]]);
    assert.equal(h.overview({ month: '2026-03', view: 'month' }).recordedTill, null);
});

test('the month view says when someone started partway or not at all', () => {
    const h = household('2026-04-20');
    addWorker(h, 'Anita', '2026-04-15');
    const april = h.overview({ month: '2026-04', view: 'month' }).cards[0];
    assert.equal(april.startedNote, 'Started from Wed, 15 Apr');
    const march = h.overview({ month: '2026-03', view: 'month' }).cards[0];
    assert.equal(march.monthNote, 'Anita had not started working yet.');
    assert.deepEqual(march.tasks, []);
});

test('the day view shows the saved marks, or says why there are none', () => {
    const h = household('2026-04-10');
    const id = addWorker(h, 'Anita', '2026-04-02');
    h.addWork(id, 'Cook', ['Morning']);
    const [m] = slotIds(h, id, '2026-04-08');
    h.saveDay(id, '2026-04-08', marks({ [m]: 'came' }));
    h.saveDay(id, '2026-04-07', marks({ [m]: 'holiday' }));
    h.saveDay(id, '2026-04-15', marks({ [m]: 'holiday' }));
    const note = (date) => h.overview({ date }).cards[0].dayNote;
    assert.equal(h.overview({ date: '2026-04-08' }).cards[0].dayRows[0].slots[0].done, true);
    assert.equal(note('2026-04-01'), 'Anita had not started working yet.');
    assert.equal(note('2026-04-07'), 'Holiday — Anita had the day off.');
    assert.equal(note('2026-04-15'), 'Holiday — Anita has the day off.');
    assert.equal(note('2026-04-16'), 'This day has not come yet.');
    assert.equal(note('2026-04-09'), 'Work has not been recorded for this day.');
    assert.equal(h.overview({ date: '2026-04-08' }).calendar.selected, '2026-04-08');
});

test('removed staff are listed apart, only for a day or month they were working here', () => {
    const h = household('2026-04-10');
    addWorker(h, 'Bina', '2026-03-01');
    const gone = addWorker(h, 'Anita', '2026-03-01');
    h.removeStaff(gone);
    const o = h.overview({ date: '2026-04-05' });
    assert.deepEqual(o.cards.map((c) => c.worker.name), ['Bina']);
    assert.deepEqual(o.removedCards.map((c) => c.worker.name), ['Anita']);
    assert.deepEqual(h.overview({ date: '2026-04-10' }).removedCards, [], 'not on a day after they left');
});

test('Attendance lists everyone employed on the day and working here now, with their work', () => {
    const h = household('2026-04-10');
    const a = addWorker(h, 'Bina', '2026-03-01');
    addWorker(h, 'Anita', '2026-04-05');
    h.addWork(a, 'Cook', ['Morning']);
    assert.deepEqual(h.todayView('2026-04-10').map((x) => x.worker.name), ['Anita', 'Bina']);
    assert.deepEqual(h.todayView('2026-04-01').map((x) => x.worker.name), ['Bina']);
    assert.equal(h.todayView('2026-04-10')[1].rows[0].task.name, 'Cook');
});

test('the small calendar is a Monday-first month', () => {
    const h = household('2026-04-10');
    const cal = h.calendar('2026-04', '2026-04-08');
    assert.deepEqual(cal.weeks[0], [null, null, '2026-04-01', '2026-04-02', '2026-04-03', '2026-04-04', '2026-04-05']);
    assert.equal(cal.weeks.length, 5);
    assert.equal(cal.previous, '2026-03');
    assert.equal(cal.today, '2026-04-10');
});

test('the worker page lists the tasks as they are now, whatever the weekday', () => {
    const h = household('2026-04-10');
    const id = addWorker(h, 'Anita', '2026-03-01');
    h.addWork(id, 'Cook', ['Morning'], ['SUNDAY']);
    const page = h.workerPage(id);
    assert.deepEqual(page.rows.map((r) => r.task.name), ['Cook']);
    assert.equal(page.payText, '5000 per month');
    assert.equal(page.started, '2026-03-01');
});

test('a report is the month as a grid with totals, or says why there is nothing to download', () => {
    const h = household('2026-04-03');
    const id = addWorker(h, 'Anita', '2026-03-01');
    h.addWork(id, 'Cook', ['Morning', 'Evening']);
    const [m, e] = slotIds(h, id, '2026-04-01');
    rejects(() => h.getWorker(999), 'was not found');
    assert.equal(h.emptyReport(id, '2026-04'), 'Anita did not work a single day in April 2026.');
    h.saveDay(id, '2026-04-01', marks({ [m]: 'came', [e]: 'missed' }));
    h.saveDay(id, '2026-04-02', marks({ [m]: 'holiday', [e]: 'holiday' }));
    assert.equal(h.emptyReport(id, '2026-04'), null);
    assert.equal(h.emptyReport(id, '2026-05'), 'May 2026 has not come yet.');
    assert.equal(h.emptyReport(id, '2026-02'), 'Anita had not started working yet in February 2026.');
    const a = h.attendance(id, '2026-04');
    assert.deepEqual(a.groups, ['Cook']);
    assert.deepEqual(a.spans, [2]);
    assert.deepEqual(a.subHeads, ['Morning', 'Evening']);
    assert.deepEqual(a.rows, [
        ['1 Wed', '✓', '✗'], ['2 Thu', 'H', 'H'], ['3 Fri', '', ''],
        ['Came', '1', '0'], ['Missed', '0', '1'], ['Holiday', '1', '1'],
    ]);
});

test('Reports lists working staff first, then removed staff, with their dates', () => {
    const h = household('2026-04-10');
    addWorker(h, 'Zara', '2026-03-01');
    const gone = addWorker(h, 'Anita', '2026-02-01');
    h.removeStaff(gone);
    const r = h.reports();
    assert.deepEqual(r.rows.map((x) => [x.worker.name, x.active, x.started, x.lastDay]),
        [['Zara', true, '2026-03-01', null], ['Anita', false, '2026-02-01', '2026-04-09']]);
    assert.equal(r.years[0], 2026);
    assert.equal(r.thisMonth, 4);
});

test('a pay rate set on the computer is shown when no pay was typed', () => {
    const h = household('2026-04-10');
    const id = h.addStaff({ name: 'Raju', jobName: 'Driver', start: '2026-03-01' }).workerId;
    assert.equal(h.workerPage(id).payText, 'No pay set yet');
    h.db.run("INSERT INTO pay_arrangement (worker_id, primary_model, effective_from) VALUES (?, 'MONTHLY_SALARY', '2026-03-01')", [id]);
    h.db.run("INSERT INTO pay_rate (worker_id, rate_type, amount_paise, effective_from) VALUES (?, 'MONTHLY_SALARY', 550050, '2026-03-01')", [id]);
    assert.equal(h.workerPage(id).payText, '₹5500.50 a month');
});
