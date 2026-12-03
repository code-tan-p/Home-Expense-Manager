// The screens, as HTML. Each one follows the computer program's page of the same name (templates/*.html) with the
// same words and the same CSS classes, so the computer's stylesheet draws them the same way.
import * as d from '../core/dates.js';

/** Escapes text for HTML. Every value that came from a person goes through this. */
export function esc(value) {
    return String(value ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[c]);
}

function initial(name) {
    const t = String(name).trim();
    return esc(t === '' ? '?' : t.charAt(0).toUpperCase());
}

/** A link inside the app. */
export function href(path, query = {}) {
    const params = Object.entries(query).filter(([, v]) => v !== null && v !== undefined && v !== '');
    const search = params.length === 0 ? '' : '?' + params.map(([k, v]) => encodeURIComponent(k) + '=' + encodeURIComponent(v)).join('&');
    return '#' + path + search;
}

export function messages(flash) {
    let html = '';
    if (flash && flash.ok) {
        html += `<div class="flash ok" role="status">${esc(flash.ok)}</div>`;
    }
    if (flash && flash.error) {
        html += `<div class="flash error" role="alert" tabindex="-1">${esc(flash.error)}</div>`;
    }
    return html;
}

/** The small month calendar (mini-calendar.html). Arrows change the month on {@code path}; a day opens that day there. */
/**
 * On a phone a calendar folds into one bar: arrows for the day (or month) before and after, and the date, which opens
 * the full calendar. On a wide screen the bar is hidden and the calendar is always shown, as on the computer.
 */
function fold(bar, body, open) {
    return `
    <div class="cal-fold${open ? ' is-open' : ''}">
        <div class="cal-bar card">${bar}</div>
        <div class="cal-body">${body}</div>
    </div>`;
}

function foldButton(text, open) {
    return `<button class="btn cal-toggle" type="button" data-cal-toggle aria-expanded="${open}">${esc(text)} <span aria-hidden="true">▾</span></button>`;
}

function miniCalendar(cal, path, extra = {}, open = false) {
    const day = cal.selected;
    const bar = `
            <a class="btn" href="${href(path, { ...extra, date: d.plusDays(day, -1) })}" aria-label="Day before">&larr;</a>
            ${foldButton(d.shortDayDate(day), open)}
            <a class="btn" href="${href(path, { ...extra, date: d.plusDays(day, 1) })}" aria-label="Day after">&rarr;</a>`;
    return fold(bar, calendarCard(cal, path, extra), open);
}

function calendarCard(cal, path, extra) {
    return `
    <section class="card mini-cal">
        <div class="mini-cal-head">
            <a class="btn tiny" href="${href(path, { ...extra, month: cal.previous, date: cal.selected, cal: 1 })}" aria-label="Earlier month">&larr;</a>
            <strong>${esc(d.monthTitle(cal.month))}</strong>
            <a class="btn tiny" href="${href(path, { ...extra, month: cal.next, date: cal.selected, cal: 1 })}" aria-label="Later month">&rarr;</a>
        </div>
        <div class="mini-cal-grid" role="grid">
            ${['M', 'T', 'W', 'T', 'F', 'S', 'S'].map((x) => `<span class="mini-dow">${x}</span>`).join('')}
            ${cal.weeks.flat().map((c) => (c === null ? '<span class="mini-day blank"></span>'
        : `<a class="mini-day${c === cal.selected ? ' selected' : ''}${c === cal.today ? ' today' : ''}${c > cal.today ? ' later' : ''}"
                   href="${href(path, { ...extra, date: c, month: cal.month })}" aria-label="${esc(d.fullDate(c))}"${c === cal.selected ? ' aria-current="date"' : ''}>${d.dayOfMonth(c)}</a>`)).join('')}
        </div>
        <p class="actions" style="margin:.6rem 0 0"><a class="btn tiny" href="${href(path, extra)}">Today</a></p>
    </section>`;
}

function personHead(worker) {
    return `
        <div class="avatar">${initial(worker.name)}</div>
        <div>
            <div class="name">${esc(worker.name)}</div>
            <div class="meta">${esc(worker.type_name)}</div>
        </div>`;
}

// ------------------------------------------------------------------ Overview

function dayCard(c) {
    return `
        <section class="card person-card">
            <div class="person">${personHead(c.worker)}</div>
            <div class="day-view">
                ${c.dayNote !== null ? `<p class="day-note">${esc(c.dayNote)}</p>` : ''}
                ${c.dayRows.map((r) => `
                <div class="routine-row">
                    <div class="routine-task">${esc(r.task.name)}</div>
                    <div class="routine-slots">
                        ${r.slots.map((s) => {
        const cls = s.holiday ? 'holiday' : s.done === null ? 'none' : s.done ? 'yes' : 'no';
        const mark = s.holiday ? 'H' : s.done === null ? '–' : s.done ? '✓' : '✗';
        const state = s.holiday ? 'holiday' : s.done === null ? 'not saved' : s.done ? 'came' : 'missed';
        return `<span class="slot readonly ${cls}"><span class="slot-name">${esc(s.slot.name)}</span>
                            <span class="mark" aria-hidden="true">${mark}</span><span class="slot-state">${state}</span></span>`;
    }).join('')}
                    </div>
                </div>`).join('')}
            </div>
        </section>`;
}

function monthCard(c, recordedTill) {
    return `
        <section class="card person-card">
            <div class="row month-card-head">
                <div class="person">${personHead(c.worker)}</div>
                ${c.monthNote === null ? `<div class="month-flags">
                    ${c.startedNote !== null ? `<span class="month-flag">${esc(c.startedNote)}</span>` : ''}
                    ${recordedTill !== null ? `<span class="month-flag">${esc(recordedTill)}</span>` : ''}
                </div>` : ''}
            </div>
            ${c.monthNote !== null ? `<p class="day-note" style="margin-top:1rem">${esc(c.monthNote)}</p>` : ''}
            ${c.monthNote === null && c.tasks.length === 0 ? '<p class="day-note" style="margin-top:1rem">No work is set up for this month.</p>' : ''}
            ${c.tasks.map((t) => `
            <div class="month-task">
                <div class="month-task-head">
                    <strong>${esc(t.task)}</strong>
                    <span class="meta">Came ${t.came} of ${t.total} shifts · missed ${t.missed}${t.holiday > 0 ? ' · holiday ' + t.holiday : ''}</span>
                </div>
                <div class="month-bar" role="img" aria-label="${t.percent} percent came"><span style="width:${t.percent}%"></span></div>
                <div class="month-slots">
                    ${t.slots.map((sc) => `
                    <span class="month-slot">
                        <span class="slot-name">${esc(sc.name)}</span>
                        <span class="month-slot-num"><b>${sc.came}</b>/<span>${sc.total}</span></span>
                        <span class="month-slot-miss">${sc.missed} missed</span>
                        ${sc.holiday > 0 ? `<span class="month-slot-off">${sc.holiday} holiday</span>` : ''}
                    </span>`).join('')}
                </div>
            </div>`).join('')}
        </section>`;
}

/** "Show removed staff (2)": a button that opens the list below it. */
function removedBlock(count, inner, open = false) {
    return count === 0 ? '' : `
    <div class="removed-block">
        <button class="btn" type="button" data-toggle-removed="${count}" aria-controls="removedList" aria-expanded="${open}">${open ? 'Hide removed staff' : 'Show removed staff (' + count + ')'}</button>
        <div class="card-stack" id="removedList"${open ? '' : ' hidden'}>${inner}</div>
    </div>`;
}

export function overview(o, flash) {
    const card = (c) => (o.monthView ? monthCard(c, o.recordedTill) : dayCard(c));
    return `
    <div class="page-top">
        <div class="page-main">
            <h1>Overview</h1>
            <p class="sub">${o.monthView ? esc(d.monthTitle(o.month)) + ' · shifts so far' : esc(d.longDate(o.day))}</p>
            ${messages(flash)}
            ${o.cards.length === 0 ? `
            <section class="card empty">
                <p>Nobody is working here yet.</p>
                <a class="btn primary" href="${href('/staff/add')}">Add staff</a>
            </section>` : `
            <div class="card-stack">${o.cards.map(card).join('')}</div>`}
            ${removedBlock(o.removedCards.length, o.removedCards.map(card).join(''))}
        </div>
        <aside class="overview-side">
            <div class="view-switch" role="tablist" aria-label="Calendar">
                <a role="tab" href="${href('/overview', { view: 'day', date: o.day })}" class="${o.monthView ? '' : 'on'}" aria-selected="${!o.monthView}">Day</a>
                <a role="tab" href="${href('/overview', { view: 'month', month: o.month })}" class="${o.monthView ? 'on' : ''}" aria-selected="${o.monthView}">Month</a>
            </div>
            ${o.monthView ? fold(`
                <a class="btn" href="${href('/overview', { view: 'month', month: d.plusMonths(o.month, -1) })}" aria-label="Month before">&larr;</a>
                ${foldButton(d.monthTitle(o.month), o.calOpen)}
                <a class="btn" href="${href('/overview', { view: 'month', month: d.plusMonths(o.month, 1) })}" aria-label="Month after">&rarr;</a>`, `
            <section class="card month-picker">
                <div class="mini-cal-head">
                    <a class="btn tiny" href="${href('/overview', { view: 'month', month: o.month, year: o.pickerYear - 1, cal: 1 })}" aria-label="Earlier year">&larr;</a>
                    <strong>${o.pickerYear}</strong>
                    <a class="btn tiny" href="${href('/overview', { view: 'month', month: o.month, year: o.pickerYear + 1, cal: 1 })}" aria-label="Later year">&rarr;</a>
                </div>
                <div class="month-grid">
                    ${o.pickerMonths.map((m) => `<a class="month-cell${m === o.month ? ' selected' : ''}${m === o.thisMonth ? ' today' : ''}${m > o.thisMonth ? ' later' : ''}"
                        href="${href('/overview', { view: 'month', month: m })}"${m === o.month ? ' aria-current="true"' : ''}>${d.monthShort(m)}</a>`).join('')}
                </div>
                <p class="actions" style="margin:.6rem 0 0"><a class="btn tiny" href="${href('/overview', { view: 'month' })}">This month</a></p>
            </section>`, o.calOpen) : miniCalendar(o.calendar, '/overview', {}, o.calOpen)}
        </aside>
    </div>`;
}

// ------------------------------------------------------------------ Attendance

const STATE_TEXT = { '': 'not saved', came: 'came', missed: 'missed', holiday: 'holiday' };

function cycleRows(rows, future) {
    return rows.map((r) => `
        <div class="routine-row">
            <div class="routine-task">${esc(r.task.name)}</div>
            <div class="routine-slots">
                ${r.slots.map((s) => {
        const st = s.holiday ? 'holiday' : s.done === null ? '' : s.done ? 'came' : 'missed';
        return `
                <button type="button" class="slot slot-cycle" data-state="${st}" data-future="${future}" aria-label="${esc(r.task.name + ' ' + s.slot.name)}">
                    <span class="slot-name">${esc(s.slot.name)}</span>
                    <span class="cycle-box" aria-hidden="true"></span>
                    <span class="slot-state">${STATE_TEXT[st]}</span>
                    <input type="hidden" name="s${s.slot.id}" value="${st}">
                </button>`;
    }).join('')}
            </div>
        </div>`).join('');
}

export function attendance({ date, todayDate, people, openId, calendar, calOpen }, flash) {
    const future = date > todayDate;
    return `
    <div class="page-top">
        <div>
            <h1>Attendance</h1>
            <p class="sub"><span>${esc(d.longDate(date))}</span></p>
            ${messages(flash)}
            ${people.length === 0 ? `
            <div class="card empty">
                <p>No one is working on this day yet.</p>
                <a class="btn primary" href="${href('/staff/add')}">Add your first worker</a>
            </div>` : `
            <div class="card-stack">
                ${people.map(({ worker, rows }) => `
                <details class="card person-card" id="w-${worker.id}"${openId === worker.id ? ' open' : ''}>
                    <summary class="person">${personHead(worker)}</summary>
                    ${rows.length === 0 ? `<p class="meta" style="margin-top:1rem">No work set up yet.
                        <a href="${href('/staff/' + worker.id)}">Add work on the staff page</a>.</p>` : `
                    <form data-action="save-day" style="margin-top:1rem">
                        <input type="hidden" name="workerId" value="${worker.id}">
                        <input type="hidden" name="date" value="${esc(date)}">
                        <p class="meta cycle-help">${future ? 'Tap a box to mark a holiday ahead.' : 'Tap a box: ✓ came → ✗ missed → H holiday → empty.'}</p>
                        ${cycleRows(rows, future)}
                        <p class="actions" style="margin-top:1rem"><button class="btn primary" type="submit">Save</button></p>
                    </form>`}
                </details>`).join('')}
            </div>`}
        </div>
        ${miniCalendar(calendar, '/', {}, calOpen)}
    </div>`;
}

// ------------------------------------------------------------------ Staff

export function staffList({ rows }, flash) {
    return `
    <div class="row staff-head">
        <h1>View staff</h1>
        <a class="btn tiny primary" href="${href('/staff/add')}">Add staff</a>
    </div>
    ${messages(flash)}
    ${rows.length === 0 ? `<div class="card empty">No workers yet. <a href="${href('/staff/add')}">Add the first one</a>.</div>` : `
    <div class="staff-strip">
        ${rows.map((r) => `
        <a class="card person-card" href="${href('/staff/' + r.worker.id)}">
            <div class="person">
                <div class="avatar">${initial(r.worker.name)}</div>
                <div>
                    <div class="name">${esc(r.worker.name)}</div>
                    <div class="meta">
                        <span>${esc(r.worker.type_name)}</span> ·
                        <span>${esc(r.payText)}</span>${r.worker.phone ? `<span> · ${esc(r.worker.phone)}</span>` : ''}
                    </div>
                </div>
            </div>
        </a>`).join('')}
    </div>`}`;
}

export function staffAdd({ todayDate }, flash) {
    return `
    <h1>Add staff</h1>
    <p class="actions"><a class="btn tiny" href="${href('/staff/list')}">&larr; View staff</a></p>
    ${messages(flash)}
    <section class="card">
        <form data-action="add-staff">
            <div class="form-grid">
                <div><label for="name">Name</label><input id="name" type="text" name="name" required maxlength="100" autocomplete="off"></div>
                <div><label for="jobName">Type of worker</label><input id="jobName" type="text" name="jobName" maxlength="50" placeholder="e.g. Cook, Cleaner, Gardener" required autocomplete="off"></div>
                <div><label for="phone">Phone (optional)</label><input id="phone" type="text" inputmode="tel" name="phone" maxlength="30" autocomplete="off"></div>
                <div><label for="start">Started on</label><input id="start" type="date" name="start" value="${esc(todayDate)}" required></div>
                <div><label for="payNote">Pay (optional)</label>
                    <input id="payNote" type="text" name="payNote" maxlength="100" placeholder="e.g. 5000 per month" autocomplete="off"></div>
            </div>
            <p style="margin:1rem 0 0"><button class="btn primary" type="submit">Add worker</button></p>
        </form>
    </section>`;
}

// ------------------------------------------------------------------ one worker

function dayBoxes(isOn) {
    return d.DAY_NAMES.map((day) => `
                <label>
                    <input type="checkbox" name="days" value="${day}"${isOn(day) ? ' checked' : ''}>
                    <span>${d.shortDayName(day)}</span>
                </label>`).join('');
}

export function workerPage(p, editing, flash, { daysLabel, worksOnDay }) {
    const w = p.worker;
    return `
    <h1>${esc(w.name)}</h1>
    <p class="sub"><span>${esc(w.type_name)}</span> · details and work</p>
    <p class="actions"><a class="btn tiny" href="${href('/staff/list')}">&larr; View staff</a></p>
    ${messages(flash)}
    <div class="worker-layout single">
        <div class="worker-main">
            <section class="card">
                <h2>Staff details</h2>
                <div class="person">
                    <div class="avatar">${initial(w.name)}</div>
                    <div>
                        <div class="name">${esc(w.name)}</div>
                        ${p.active ? '<span class="badge done">Working</span>' : '<span class="badge stopped">Not working now</span>'}
                    </div>
                </div>
                <dl class="facts">
                    <div><dt>Job</dt><dd>${esc(w.type_name)}</dd></div>
                    <div><dt>Pay</dt><dd>${esc(p.payText)}</dd></div>
                    <div><dt>Phone</dt><dd>${w.phone ? esc(w.phone) : '–'}</dd></div>
                    <div><dt>Started</dt><dd>${p.started ? esc(d.mediumDate(p.started)) : '–'}</dd></div>
                </dl>
                <div class="actions" style="margin-top:1rem">
                    <details class="edit-details" id="edit-details">
                        <summary class="btn tiny">Edit details</summary>
                        <form data-action="edit-worker" class="form-grid" style="margin-top:.75rem">
                            <input type="hidden" name="workerId" value="${w.id}">
                            <div><label for="eName">Name</label><input id="eName" type="text" name="name" required maxlength="100" value="${esc(w.name)}"></div>
                            <div><label for="eJob">Type of worker</label><input id="eJob" type="text" name="jobName" required maxlength="50" value="${esc(w.type_name)}"></div>
                            <div><label for="eStart">Started on</label><input id="eStart" type="date" name="start" required value="${esc(p.started ?? '')}"></div>
                            <div><label for="ePhone">Phone (optional)</label><input id="ePhone" type="text" inputmode="tel" name="phone" maxlength="30" value="${esc(w.phone ?? '')}"></div>
                            <div><label for="ePay">Pay (optional)</label><input id="ePay" type="text" name="payNote" maxlength="100" value="${esc(p.payText)}"></div>
                            <div style="align-self:end"><button class="btn primary" type="submit">Save</button></div>
                        </form>
                    </details>
                    ${p.active ? `
                    <form data-action="remove-worker" data-confirm="${esc('Remove ' + w.name + '? They disappear from the lists. Their saved ticks are kept.')}">
                        <input type="hidden" name="workerId" value="${w.id}">
                        <button class="btn caution tiny" type="submit">Remove staff</button>
                    </form>` : ''}
                </div>
            </section>

            <section class="card" id="task-details">
                <div class="row">
                    <h2 style="margin:0">Task details</h2>
                    <div class="actions">
                        <a class="btn primary tiny" href="${href('/staff/' + w.id + '/work/new')}">+ Add work</a>
                        ${p.rows.length > 0 ? '<button class="btn tiny" type="button" data-open-dialog="taskDialog">Edit task details</button>' : ''}
                    </div>
                </div>
                ${p.rows.length === 0 ? '<p class="meta" style="margin:.75rem 0 0">No tasks yet. Use <strong>+ Add work</strong> to give this person a task and its timings.</p>' : `
                <div class="task-list">
                    ${p.rows.map((r) => `
                    <div class="task-item">
                        <strong class="task-name">${esc(r.task.name)}</strong>
                        <span class="task-count meta">${esc(daysLabel(r.slots[0].slot))}</span>
                        <div class="task-timings">${r.slots.map((s) => `<span class="timing-chip">${esc(s.slot.name)}</span>`).join('')}</div>
                    </div>`).join('')}
                </div>`}
            </section>

            <dialog class="task-dialog" id="taskDialog"${editing ? ' data-open-now="yes"' : ''}>
                <div class="row">
                    <h2 style="margin:0">Edit task details</h2>
                    <button class="btn tiny" type="button" data-close-dialog>Close</button>
                </div>
                <p class="meta" style="margin-top:.75rem">Change a timing's name, add another timing, delete a timing, or delete the whole task.
                    Days already saved keep what was ticked.</p>
                ${p.rows.length === 0 ? '<p class="meta">Nothing to edit yet.</p>' : ''}
                ${p.rows.map((r) => `
                <div class="edit-task">
                    <div class="row">
                        <strong>${esc(r.task.name)}</strong>
                        <form data-action="delete-task" data-confirm="${esc('Delete ' + r.task.name + ' for ' + w.name + '? Days already saved keep their ticks.')}">
                            <input type="hidden" name="workerId" value="${w.id}"><input type="hidden" name="taskId" value="${r.task.id}">
                            <button class="btn caution tiny" type="submit">Delete task</button>
                        </form>
                    </div>
                    ${r.slots.map((s) => `
                    <div class="edit-slot">
                        <form data-action="rename-timing" class="actions">
                            <input type="hidden" name="workerId" value="${w.id}"><input type="hidden" name="slotId" value="${s.slot.id}">
                            <input class="small" type="text" name="name" maxlength="40" required value="${esc(s.slot.name)}" aria-label="Timing name">
                            <button class="btn tiny" type="submit">Change timing</button>
                        </form>
                        ${r.slots.length > 1 ? `
                        <form data-action="delete-timing" data-confirm="${esc('Delete the timing ' + s.slot.name + ' of ' + r.task.name + '?')}">
                            <input type="hidden" name="workerId" value="${w.id}"><input type="hidden" name="slotId" value="${s.slot.id}">
                            <button class="btn caution tiny" type="submit">Delete timing</button>
                        </form>` : ''}
                    </div>`).join('')}
                    <form data-action="task-days" class="actions task-days-form">
                        <input type="hidden" name="workerId" value="${w.id}"><input type="hidden" name="taskId" value="${r.task.id}">
                        <span class="days">${dayBoxes((day) => worksOnDay(r.slots[0].slot, day))}</span>
                        <button class="btn tiny" type="submit">Save days</button>
                    </form>
                    <form data-action="add-timing" class="actions">
                        <input type="hidden" name="workerId" value="${w.id}"><input type="hidden" name="taskId" value="${r.task.id}">
                        <input class="small" type="text" name="name" maxlength="40" required placeholder="New timing, e.g. Night" aria-label="New timing">
                        <button class="btn tiny" type="submit">Add timing</button>
                    </form>
                </div>`).join('')}
            </dialog>
        </div>
    </div>`;
}

export function workNew({ worker }, flash) {
    return `
    <h1>Add work for <span>${esc(worker.name)}</span></h1>
    <p class="sub">Give a task and the timings it is done at, for example Cook in the Morning and Evening.</p>
    <p class="actions"><a class="btn tiny" href="${href('/staff/' + worker.id)}">&larr; Back to <span>${esc(worker.name)}</span></a></p>
    ${messages(flash)}
    <section class="card">
        <form data-action="add-work" data-timing-builder>
            <input type="hidden" name="workerId" value="${worker.id}">
            <label for="task">Task name</label>
            <input id="task" type="text" name="task" maxlength="100" required placeholder="For example Cook" style="max-width:24rem" autocomplete="off">

            <label for="timingInput" style="margin-top:1rem">Timings</label>
            <div class="actions" style="margin-bottom:.5rem">
                <input id="timingInput" class="small" type="text" maxlength="40" data-timing-input placeholder="For example Morning" aria-label="A timing" autocomplete="off" enterkeyhint="done">
                <button class="btn" type="button" data-timing-add>+ Add timing</button>
            </div>
            <p class="meta" style="margin:0 0 .5rem">Quick add:
                <button class="btn tiny" type="button" data-timing-quick="Morning">Morning</button>
                <button class="btn tiny" type="button" data-timing-quick="Day">Day</button>
                <button class="btn tiny" type="button" data-timing-quick="Evening">Evening</button>
                <button class="btn tiny" type="button" data-timing-quick="Night">Night</button></p>
            <div class="timing-list" data-timing-list></div>
            <p class="meta" data-timing-none>No timings added yet.</p>
            <p class="flash error" role="alert" data-timing-error hidden></p>

            <label style="margin-top:1rem">Days</label>
            <p class="meta" style="margin:0 0 .4rem">The days this task is done on.</p>
            <p class="days" style="margin:0">${dayBoxes((day) => day !== 'SUNDAY')}</p>

            <p class="actions" style="margin-top:1rem">
                <button class="btn primary" type="submit">Save work</button>
                <a class="btn" href="${href('/staff/' + worker.id)}">Cancel</a>
            </p>
        </form>
    </section>`;
}

// ------------------------------------------------------------------ Reports

const MONTH_NAMES = ['January', 'February', 'March', 'April', 'May', 'June', 'July', 'August', 'September', 'October', 'November', 'December'];

function reportCard(r, report, note) {
    const mine = note !== null && note.id === r.worker.id;
    const month = mine ? note.m : report.thisMonth;
    const year = mine ? note.y : report.thisYear;
    return `
        <section class="card person-card report-card" id="r-${r.worker.id}">
            <div class="row">
                <div class="person">${personHead(r.worker)}</div>
                <div class="month-flags">
                    ${r.active ? '<span class="badge done">Working</span>' : '<span class="badge stopped">Removed</span>'}
                    ${r.started !== null ? `<span class="meta">Started ${esc(d.mediumDate(r.started))}${!r.active && r.lastDay !== null ? ' · last day ' + esc(d.mediumDate(r.lastDay)) : ''}</span>` : ''}
                </div>
            </div>
            ${mine ? `<p class="flash notice report-notice" role="status">${esc(note.text)}</p>` : ''}
            <form class="report-form" data-report="${r.worker.id}">
                <div><label for="m${r.worker.id}">Month</label>
                    <select id="m${r.worker.id}" name="m">
                        ${MONTH_NAMES.map((name, i) => `<option value="${i + 1}"${i + 1 === month ? ' selected' : ''}>${name}</option>`).join('')}
                    </select></div>
                <div><label for="y${r.worker.id}">Year</label>
                    <select id="y${r.worker.id}" name="y">
                        ${report.years.map((y) => `<option value="${y}"${y === year ? ' selected' : ''}>${y}</option>`).join('')}
                    </select></div>
                <div class="report-buttons">
                    <button class="btn" type="button" data-report-file="xlsx">Excel</button>
                    <button class="btn" type="button" data-report-file="pdf">PDF</button>
                </div>
            </form>
            ${r.active ? '' : `
            <div class="actions removed-actions">
                <form data-action="bring-back" data-confirm="${esc('Bring ' + r.worker.name + ' back? They start working again from today.')}">
                    <input type="hidden" name="workerId" value="${r.worker.id}">
                    <button class="btn primary tiny" type="submit">Bring back</button>
                </form>
            </div>`}
        </section>`;
}

export function reports(report, note, flash) {
    const working = report.rows.filter((r) => r.active);
    const removed = report.rows.filter((r) => !r.active);
    const noteForRemoved = note !== null && removed.some((r) => r.worker.id === note.id);
    return `
    <h1>Reports</h1>
    <p class="sub">A month of attendance for anyone, including staff who were removed. Send it or save it as Excel or PDF.</p>
    ${messages(flash)}
    ${report.rows.length === 0 ? `
    <section class="card empty">
        <p>Nobody has been added yet.</p>
        <a class="btn primary" href="${href('/staff/add')}">Add staff</a>
    </section>` : ''}
    <div class="card-stack">${working.map((r) => reportCard(r, report, note)).join('')}</div>
    ${report.rows.length > 0 && working.length === 0 ? '<p class="meta">No one is working right now.</p>' : ''}
    ${removedBlock(removed.length, removed.map((r) => reportCard(r, report, note)).join(''), noteForRemoved)}`;
}

/** The report file's choice: share it, or keep it in Downloads. */
export function reportDialog() {
    return `
    <dialog class="confirm-dialog" id="reportDialog" aria-labelledby="reportText">
        <p id="reportText"></p>
        <div class="actions">
            <button type="button" class="btn" data-report-answer="cancel">Cancel</button>
            <button type="button" class="btn" data-report-answer="downloads">Save in Downloads</button>
            <button type="button" class="btn primary" data-report-answer="share">Send or save</button>
        </div>
    </dialog>`;
}

// ------------------------------------------------------------------ Backup

function kb(size) {
    return Math.max(1, Math.round(size / 1024)) + ' KB';
}

export function backup({ copies, phone }, flash) {
    const automatic = copies.filter((c) => c.name.startsWith('home-expense-'));
    const safety = copies.filter((c) => c.name.startsWith('before-restore-'));
    return `
    <h1>Backup</h1>
    <p class="sub">Keep a safe copy of all your records.</p>
    ${messages(flash)}
    <div class="card-grid">
    <section class="card">
        <h2>Save a backup</h2>
        <p>One file with every worker and every tick. ${phone
        ? 'Send it to yourself (WhatsApp, email, Google Drive) or save it in Files, so a lost or broken phone does not lose your records.'
        : 'Save it somewhere safe, such as a pen drive or your email.'}</p>
        <p class="actions">
            <button class="btn primary" type="button" data-backup-share>${phone ? 'Send or save backup' : 'Download backup'}</button>
            ${phone ? '<button class="btn" type="button" data-backup-downloads>Save in Downloads</button>' : ''}
        </p>
    </section>

    <section class="card">
        <h2>Automatic backups</h2>
        <p class="meta">The app keeps a copy of your records each day and keeps the last 14. They are on this phone, so also send one to yourself now and then.</p>
        ${automatic.length === 0 ? '<p class="meta">No automatic backup yet. The first one is made when you next save something.</p>' : `
        <ul>
            ${automatic.map((b) => `<li><button class="btn tiny" type="button" data-backup-copy="${esc(b.name)}">${esc(b.name)}</button>
                <span class="meta">· ${kb(b.size)}</span></li>`).join('')}
        </ul>`}
        ${safety.length === 0 ? '' : `
        <p class="meta">Your records as they were just before a restore:</p>
        <ul>
            ${safety.map((b) => `<li><button class="btn tiny" type="button" data-backup-copy="${esc(b.name)}">${esc(b.name)}</button>
                <span class="meta">· ${kb(b.size)}</span></li>`).join('')}
        </ul>`}
    </section>

    <section class="card">
        <h2>Restore a backup</h2>
        <p>Choose a backup file made by this app or by the computer program (its Backup page). The file is checked first; if
            it is fine, it replaces all your records on this phone straight away. The records you have now are kept as a safety copy.</p>
        <form data-action="restore" data-confirm="Replace all your current records with this backup? The records you have now are kept as a safety copy.">
            <input type="file" name="file" required aria-label="Backup file" style="margin-bottom:.75rem">
            <label class="meta" style="margin-bottom:.75rem"><input type="checkbox" name="sure" required>
                Yes, replace all current records with this backup.</label>
            <button class="btn caution" type="submit">Restore this backup</button>
        </form>
    </section>

    <section class="card">
        <h2>Phone and computer</h2>
        <p class="meta">The phone and the computer each keep their own records; they do not mix. To move your records from one
            to the other, make a backup on one and restore it on the other. A restore replaces everything on that device, so
            enter new ticks on one device at a time, and move the backup across before you switch.</p>
    </section>
    </div>`;
}

export function fatal(message) {
    return `
    <h1>Your records could not be opened</h1>
    <div class="flash error" role="alert">${esc(message)}</div>
    <p>Nothing has been deleted. Close the app and open it again. If this keeps happening, restore a backup file
        on the Backup page.</p>
    <p class="actions"><a class="btn primary" href="#/backup">Backup page</a></p>`;
}
