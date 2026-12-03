// The app: opens the records, shows the screen for the address after #, and carries out the forms. Every change is
// one transaction and is written to the phone's storage straight after.
import initSqlJs from 'sql.js';
import '@capacitor/app';
import { openDatabase, createDatabase, openBackup } from '../core/db.js';
import { Household, systemClock, requireDate, daysLabel, worksOnDay } from '../core/household.js';
import * as report from './report.js';
import { messageFor } from '../core/errors.js';
import * as d from '../core/dates.js';
import * as store from './storage.js';
import * as views from './views.js';

const root = document.documentElement;
const main = document.getElementById('main');

let SQL = null;
let db = null;
let household = null;
let fatalMessage = null;
let flash = null;
let shownPath = null;
let shownFlash = null;
let backupCopies = [];
let busy = false;
// The "nothing to download" note on a Reports card: {id, text, m, y}, shown until a new month is picked.
let reportNote = null;

// ================================================================== start

async function start() {
    applyTheme();
    showCollapsed();
    main.innerHTML = '<p class="meta">Opening your records…</p>';
    try {
        SQL = await initSqlJs({ locateFile: (file) => 'vendor/' + file });
        await openRecords();
    } catch (error) {
        fatalMessage = messageFor(error);
    }
    window.addEventListener('hashchange', () => {
        setMenuOpen(false);
        render();
    });
    // An app left open overnight: Attendance and Overview move on to the new day when the app is shown again. Screens
    // with forms are left alone so nothing typed is lost.
    document.addEventListener('visibilitychange', () => {
        const { path, query } = currentRoute();
        if (document.visibilityState === 'visible' && !busy && Object.keys(query).length === 0
            && (path === '/' || path === '/overview')) {
            render();
        }
    });
    render();
}

/** Opens the saved records, or starts empty on the very first run. Never starts empty over a file it cannot read. */
async function openRecords() {
    const candidates = await store.loadCandidates();
    if (candidates.length === 0) {
        db = createDatabase(SQL);
        household = new Household(db, systemClock());
        await persist();
        return;
    }
    let lastError = null;
    for (const candidate of candidates) {
        try {
            const opened = openDatabase(SQL, candidate.bytes);
            if (opened.value('PRAGMA quick_check') !== 'ok') {
                opened.close();
                throw new Error('The saved file is damaged.');
            }
            db = opened;
            household = new Household(db, systemClock());
            await persist();
            return;
        } catch (error) {
            lastError = error;
        }
    }
    throw lastError;
}

/** Writes the records to the phone, and keeps the day's automatic copy. */
async function persist() {
    const bytes = db.export();
    await store.save(bytes);
    try {
        await store.dailyCopy(household.today(), bytes);
    } catch {
        // The daily copy is extra; the records themselves are saved.
    }
}

/** Runs one change as a single transaction, then saves it. */
async function change(fn) {
    const result = db.tx(fn);
    await persist();
    return result;
}

// ================================================================== screens

function currentRoute() {
    const raw = window.location.hash.replace(/^#/, '') || '/';
    const [path, search = ''] = raw.split('?');
    return { path: path || '/', query: Object.fromEntries(new URLSearchParams(search)) };
}

const TITLES = { overview: 'Overview', today: 'Attendance', staff: 'Staff', reports: 'Reports', backup: 'Backup' };

function page(path, query) {
    if (fatalMessage !== null && path !== '/backup') {
        return { active: 'backup', title: 'Records', html: views.fatal(fatalMessage) };
    }
    const today = household ? household.today() : d.localDate();
    if (path === '/' || path === '/today') {
        const date = query.date ? requireDate(query.date, today) : today;
        const openId = query.open ? Number(query.open) : null;
        const calendar = household.calendar(d.isMonth(query.month) ? query.month : d.monthOf(date), date);
        return {
            active: 'today', live: true,
            html: views.attendance({ date, todayDate: today, people: household.todayView(date), openId, calendar, calOpen: query.cal === '1' }, flash),
        };
    }
    if (path === '/overview') {
        const o = household.overview({
            month: d.isMonth(query.month) ? query.month : null,
            date: query.date ? requireDate(query.date, today) : null,
            view: query.view === 'month' ? 'month' : 'day',
            year: /^\d{4}$/.test(query.year || '') ? Number(query.year) : null,
        });
        return { active: 'overview', cls: 'dash-page', html: views.overview({ ...o, calOpen: query.cal === '1' }, flash) };
    }
    if (path === '/reports') {
        return { active: 'reports', html: views.reports(household.reports(), reportNote, flash) };
    }
    if (path === '/staff') {
        window.location.replace('#/staff/list');
        return null;
    }
    if (path === '/staff/list') {
        return { active: 'staff', html: views.staffList({ rows: household.staffList() }, flash) };
    }
    if (path === '/staff/add') {
        return { active: 'staff', title: 'Add staff', html: views.staffAdd({ todayDate: today }, flash) };
    }
    let m = /^\/staff\/(\d+)$/.exec(path);
    if (m) {
        const p = household.workerPage(Number(m[1]));
        return { active: 'staff', title: p.worker.name, html: views.workerPage(p, Boolean(query.edit), flash, { daysLabel, worksOnDay }) };
    }
    m = /^\/staff\/(\d+)\/work\/new$/.exec(path);
    if (m) {
        return { active: 'staff', title: 'Add work', html: views.workNew({ worker: household.getWorker(Number(m[1])) }, flash) };
    }
    if (path === '/backup') {
        return { active: 'backup', html: views.backup({ copies: backupCopies, phone: store.isPhone() }, flash) };
    }
    return { active: 'today', title: 'Not found', html: '<h1>Page not found</h1><p><a class="btn" href="#/">Back to Attendance</a></p>' };
}

/** Draws the screen for the address. On the same screen again (after saving), the place and open cards are kept. */
function render() {
    const { path, query } = currentRoute();
    const same = shownPath === path;
    const scroll = same ? window.scrollY : 0;
    const open = same ? [...main.querySelectorAll('details[open][id]')].map((el) => el.id) : [];
    let view;
    try {
        view = page(path, query);
    } catch (error) {
        view = {
            active: 'today', title: 'Problem',
            html: views.messages({ error: messageFor(error) }) + '<p class="actions"><a class="btn" href="#/">Back to Attendance</a></p>',
        };
    }
    if (view === null) {
        return;
    }
    shownFlash = flash;
    flash = null;
    if (path !== '/reports') {
        reportNote = null;
    }
    main.className = view.cls || '';
    main.innerHTML = view.html;
    open.forEach((id) => {
        const el = document.getElementById(id);
        if (el) {
            el.open = true;
        }
    });
    document.querySelectorAll('.side-nav .nav-link').forEach((link) => {
        const active = link.dataset.nav === view.active;
        link.classList.toggle('active', active);
        if (active) {
            link.setAttribute('aria-current', 'page');
        } else {
            link.removeAttribute('aria-current');
        }
    });
    document.title = (view.title || TITLES[view.active] || 'Home Expense') + ' · Home Expense Manager';
    shownPath = path;
    window.scrollTo(0, scroll);
    const problem = main.querySelector('.flash.error');
    if (problem) {
        problem.scrollIntoView({ block: 'center' });
    }
    const dialogNow = main.querySelector('dialog[data-open-now="yes"]');
    if (dialogNow && !dialogNow.open) {
        dialogNow.showModal();
    }
    if (path === '/backup') {
        refreshBackupList();
    }
}

async function refreshBackupList() {
    const list = await store.listBackups();
    if (JSON.stringify(list) !== JSON.stringify(backupCopies)) {
        backupCopies = list;
        if (currentRoute().path === '/backup') {
            flash = shownFlash;
            render();
        }
    }
}

/** Shows another screen after a change. Going to the same screen again is not a new step for the Back button. */
function go(hash) {
    if (hash === window.location.hash) {
        render();
    } else if (hash.split('?')[0] === window.location.hash.split('?')[0]) {
        window.location.replace(hash);
    } else {
        window.location.hash = hash;
    }
}

// ================================================================== the forms

const actions = {
    async 'save-day'(data) {
        const id = Number(data.get('workerId'));
        const date = data.get('date');
        const states = new Map();
        for (const [key, value] of data.entries()) {
            if (/^s\d+$/.test(key)) {
                states.set(Number(key.slice(1)), String(value));
            }
        }
        const changed = await change(() => household.saveDay(id, date, states));
        flash = { ok: changed === 0 ? 'Nothing was changed.' : 'Saved for ' + date + '.' };
        go(views.href('/', { date, open: id }));
    },
    async 'add-staff'(data) {
        const result = await change(() => household.addStaff({
            name: data.get('name'), jobName: data.get('jobName'), phone: data.get('phone'), start: data.get('start'),
            payNote: data.get('payNote'),
        }));
        flash = { ok: result.name + ' was added.' };
        if (result.duplicate) {
            flash.error = 'Another worker already has this name. Check this is not a duplicate. Two people with one name are easy to mix up.';
        }
        go('#/staff/list');
    },
    async 'edit-worker'(data) {
        const id = Number(data.get('workerId'));
        await change(() => household.editDetails(id, {
            name: data.get('name'), jobName: data.get('jobName'), phone: data.get('phone'), payNote: data.get('payNote'),
            start: data.get('start'),
        }));
        flash = { ok: 'Details saved.' };
        go('#/staff/' + id);
    },
    async 'remove-worker'(data) {
        const name = await change(() => household.removeStaff(Number(data.get('workerId'))));
        flash = { ok: name + ' was removed.' };
        go('#/staff/list');
    },
    async 'add-work'(data) {
        const id = Number(data.get('workerId'));
        const task = await change(() => household.addWork(id, data.get('task'), data.getAll('timing'), data.getAll('days')));
        flash = { ok: task.name + ' was added to ' + household.getWorker(id).name + '.' };
        go('#/staff/' + id);
    },
    async 'task-days'(data) {
        const id = Number(data.get('workerId'));
        await change(() => household.setTaskDays(id, Number(data.get('taskId')), data.getAll('days')));
        flash = { ok: 'Days saved.' };
        go('#/staff/' + id + '?edit=1');
    },
    async 'bring-back'(data) {
        const name = await change(() => household.reactivate(Number(data.get('workerId'))));
        flash = { ok: name + ' is marked as working again.' };
        go('#/reports');
    },
    async 'add-timing'(data) {
        const id = Number(data.get('workerId'));
        await change(() => household.addTiming(id, Number(data.get('taskId')), data.get('name')));
        flash = { ok: 'Timing added.' };
        go('#/staff/' + id + '?edit=1');
    },
    async 'rename-timing'(data) {
        const id = Number(data.get('workerId'));
        await change(() => household.renameTiming(id, Number(data.get('slotId')), data.get('name')));
        flash = { ok: 'Timing changed.' };
        go('#/staff/' + id + '?edit=1');
    },
    async 'delete-timing'(data) {
        const id = Number(data.get('workerId'));
        await change(() => household.deleteTiming(id, Number(data.get('slotId'))));
        flash = { ok: 'Timing deleted. Earlier days still show it.' };
        go('#/staff/' + id + '?edit=1');
    },
    async 'delete-task'(data) {
        const id = Number(data.get('workerId'));
        await change(() => household.deleteTask(id, Number(data.get('taskId'))));
        flash = { ok: 'Work deleted. Earlier days still show it.' };
        go('#/staff/' + id + '?edit=1');
    },
    async restore(data) {
        const file = data.get('file');
        if (!(file instanceof File) || file.size === 0) {
            throw new Error('Choose the backup file first.');
        }
        const incoming = openBackup(SQL, new Uint8Array(await file.arrayBuffer()));
        if (db !== null) {
            const now = new Date();
            const stamp = d.localDate(now) + 'T' + [now.getHours(), now.getMinutes(), now.getSeconds()].map((n) => String(n).padStart(2, '0')).join('-');
            await store.safetyCopy(stamp, db.export());
            db.close();
        }
        db = incoming;
        household = new Household(db, systemClock());
        fatalMessage = null;
        await persist();
        flash = { ok: 'Backup restored. Your records are now the ones in that file. The records you had before are kept as a safety copy on this phone.' };
        go('#/backup');
    },
};

/** After a refused form, the page is drawn again with what was typed, so nothing has to be typed twice. */
function refill(action, data) {
    const forms = [...main.querySelectorAll('form[data-action="' + action + '"]')].filter((form) =>
        [...form.querySelectorAll('input[type=hidden][name]')].every((input) => data.get(input.name) === input.value));
    const form = forms[0];
    if (!form) {
        return;
    }
    form.querySelectorAll('input[name]:not([type=hidden]):not([type=file]), select[name], textarea[name]').forEach((field) => {
        if (field.type === 'checkbox' || field.type === 'radio') {
            if (!field.disabled) {
                field.checked = data.getAll(field.name).includes(field.value);
            }
        } else if (data.has(field.name)) {
            field.value = data.get(field.name);
        }
    });
    if (form.hasAttribute('data-timing-builder')) {
        data.getAll('timing').forEach((timing) => addTiming(form, timing));
    }
    let parent = form.parentElement;
    while (parent) {
        if (parent.tagName === 'DETAILS') {
            parent.open = true;
        }
        if (parent.tagName === 'DIALOG' && !parent.open) {
            parent.showModal();
        }
        parent = parent.parentElement;
    }
}

document.addEventListener('submit', async (event) => {
    const form = event.target;
    if (!(form instanceof HTMLFormElement) || !form.dataset.action) {
        return;
    }
    event.preventDefault();
    if (form.hasAttribute('data-timing-builder') && !timingBuilderReady(form)) {
        return;
    }
    const message = form.getAttribute('data-confirm');
    if (message && form.dataset.confirmed !== 'yes') {
        confirmDialog(message, () => {
            form.dataset.confirmed = 'yes';
            form.requestSubmit();
            form.dataset.confirmed = '';
        });
        return;
    }
    if (busy || (db === null && form.dataset.action !== 'restore')) {
        return;
    }
    busy = true;
    const button = event.submitter || form.querySelector('[type=submit]');
    if (button) {
        button.classList.add('is-busy');
        button.setAttribute('aria-busy', 'true');
    }
    const action = form.dataset.action;
    const data = new FormData(form);
    try {
        await actions[action](data);
    } catch (error) {
        flash = { error: messageFor(error) };
        render();
        refill(action, data);
    } finally {
        busy = false;
        if (button) {
            button.classList.remove('is-busy');
            button.removeAttribute('aria-busy');
        }
    }
});

// ================================================================== backup buttons

function backupName() {
    return 'home-expense-' + (household ? household.today() : d.localDate()) + '.db';
}

async function backupButton(work) {
    if (busy) {
        return;
    }
    busy = true;
    try {
        const ok = await work();
        if (ok) {
            flash = { ok };
            render();
        }
    } catch (error) {
        flash = { error: messageFor(error) };
        render();
    } finally {
        busy = false;
    }
}

document.addEventListener('click', (event) => {
    const target = event.target instanceof Element ? event.target : null;
    if (!target) {
        return;
    }
    if (target.closest('[data-backup-share]') && db !== null) {
        backupButton(async () => {
            await store.shareFile(backupName(), db.export());
            return null;
        });
    } else if (target.closest('[data-backup-downloads]') && db !== null) {
        backupButton(async () => {
            const name = backupName();
            await store.saveToDownloads(name, db.export());
            return 'Saved as ' + name + ' in the Download folder. The Files app can open it there.';
        });
    } else if (target.closest('[data-backup-copy]')) {
        const name = target.closest('[data-backup-copy]').getAttribute('data-backup-copy');
        backupButton(async () => {
            const bytes = await store.readBackup(name);
            if (bytes === null) {
                throw new Error('That backup was not found.');
            }
            await store.shareFile(name, bytes);
            return null;
        });
    }
});

// ================================================================== Attendance boxes, dialogs, removed staff

const CYCLE_TEXT = { '': 'not saved', came: 'came', missed: 'missed', holiday: 'holiday' };

document.addEventListener('click', (event) => {
    const target = event.target instanceof Element ? event.target : null;
    if (!target) {
        return;
    }
    // Attendance timing boxes: each tap moves to the next mark. Past days: empty → came → missed → holiday → empty.
    // Days still to come: empty ↔ holiday.
    const box = target.closest('.slot-cycle');
    if (box) {
        const order = box.getAttribute('data-future') === 'true' ? ['', 'holiday'] : ['', 'came', 'missed', 'holiday'];
        const next = order[(order.indexOf(box.getAttribute('data-state') || '') + 1) % order.length];
        box.setAttribute('data-state', next);
        box.querySelector('.slot-state').textContent = CYCLE_TEXT[next];
        box.querySelector('input[type=hidden]').value = next;
        return;
    }
    const toggle = target.closest('[data-cal-toggle]');
    if (toggle) {
        const folded = toggle.closest('.cal-fold');
        folded.classList.toggle('is-open');
        toggle.setAttribute('aria-expanded', String(folded.classList.contains('is-open')));
        return;
    }
    const opener = target.closest('[data-open-dialog]');
    if (opener) {
        document.getElementById(opener.getAttribute('data-open-dialog')).showModal();
        return;
    }
    const closer = target.closest('[data-close-dialog]');
    if (closer) {
        closer.closest('dialog').close();
        return;
    }
    // a tap on the dimmed area outside a dialog closes it
    if (target.tagName === 'DIALOG' && (target.classList.contains('task-dialog') || target.id === 'tutorialDialog')) {
        target.close();
        return;
    }
    const removed = target.closest('[data-toggle-removed]');
    if (removed) {
        const list = document.getElementById('removedList');
        list.hidden = !list.hidden;
        removed.setAttribute('aria-expanded', String(!list.hidden));
        removed.textContent = list.hidden ? 'Show removed staff (' + removed.getAttribute('data-toggle-removed') + ')' : 'Hide removed staff';
        return;
    }
    if (target.closest('[data-tutorial-open]')) {
        setMenuOpen(false);
        document.getElementById('tutorialDialog').showModal();
    } else if (target.closest('[data-tutorial-close]')) {
        document.getElementById('tutorialDialog').close();
    }
});

// ================================================================== Reports: a month as Excel or PDF

/** Asks whether to share the file or keep it in Downloads. Resolves to 'share', 'downloads' or 'cancel'. */
function askWhereTo(name) {
    let ask = document.getElementById('reportDialog');
    if (!ask) {
        document.body.insertAdjacentHTML('beforeend', views.reportDialog());
        ask = document.getElementById('reportDialog');
    }
    ask.querySelector('#reportText').textContent = name + ' is ready.';
    return new Promise((resolve) => {
        ask.onclick = (event) => {
            const answer = event.target instanceof Element ? event.target.closest('[data-report-answer]') : null;
            if (event.target === ask || answer) {
                ask.close();
                resolve(answer ? answer.getAttribute('data-report-answer') : 'cancel');
            }
        };
        ask.oncancel = () => resolve('cancel');
        ask.showModal();
        ask.querySelector('[data-report-answer="share"]').focus();
    });
}

document.addEventListener('click', (event) => {
    const button = event.target instanceof Element ? event.target.closest('[data-report-file]') : null;
    if (!button || busy || household === null) {
        return;
    }
    const form = button.closest('[data-report]');
    const id = Number(form.getAttribute('data-report'));
    const m = Number(form.querySelector('[name=m]').value);
    const y = Number(form.querySelector('[name=y]').value);
    const month = String(y).padStart(4, '0') + '-' + String(m).padStart(2, '0');
    const kind = button.getAttribute('data-report-file');
    backupButton(async () => {
        const worker = household.getWorker(id);
        const empty = household.emptyReport(id, month);
        if (empty !== null) {
            reportNote = { id, text: empty, m, y };
            render();
            document.getElementById('r-' + id)?.scrollIntoView({ block: 'center' });
            return null;
        }
        reportNote = null;
        const a = household.attendance(id, month);
        const bytes = kind === 'pdf' ? await report.pdf(worker, month, a) : report.excel(worker, month, a);
        const name = report.fileName(worker, month, kind);
        if (!store.isPhone()) {
            await store.shareFile(name, bytes);
            return null;
        }
        const where = await askWhereTo(name);
        if (where === 'downloads') {
            await store.saveToDownloads(name, bytes);
            return 'Saved as ' + name + ' in the Download folder. The Files app can open it there.';
        }
        if (where === 'share') {
            await store.shareFile(name, bytes, 'Send or save the report');
        }
        return null;
    });
});

// a new month or year picked: the note was for the month tried before
document.addEventListener('change', (event) => {
    const select = event.target instanceof Element ? event.target.closest('[data-report] select') : null;
    if (select && reportNote !== null) {
        reportNote = null;
        select.closest('.report-card').querySelector('.report-notice')?.remove();
    }
});

// ================================================================== Add work: the timings list (as on the computer)

function timingNames(form) {
    return [...form.querySelectorAll('[data-timing-list] input[name=timing]')].map((field) => field.value.toLowerCase());
}

function refreshTimings(form) {
    form.querySelector('[data-timing-none]').hidden = form.querySelector('[data-timing-list] input[name=timing]') !== null;
    form.querySelector('[data-timing-error]').hidden = true;
}

function addTiming(form, text) {
    const name = String(text).trim();
    if (name === '' || timingNames(form).includes(name.toLowerCase())) {
        return;
    }
    const chip = document.createElement('span');
    chip.className = 'timing-chip';
    const label = document.createElement('span');
    label.textContent = name;
    const hidden = document.createElement('input');
    hidden.type = 'hidden';
    hidden.name = 'timing';
    hidden.value = name;
    const remove = document.createElement('button');
    remove.type = 'button';
    remove.className = 'btn tiny';
    remove.setAttribute('data-timing-remove', '');
    remove.setAttribute('aria-label', 'Remove ' + name);
    remove.textContent = '×';
    chip.append(label, hidden, remove);
    form.querySelector('[data-timing-list]').appendChild(chip);
    refreshTimings(form);
}

/** A timing typed but not yet added still counts. Says on the page what is missing instead of sending the form. */
function timingBuilderReady(form) {
    const input = form.querySelector('[data-timing-input]');
    if (input.value.trim() !== '') {
        addTiming(form, input.value);
        input.value = '';
    }
    const problem = form.querySelector('[name=task]').value.trim() === '' ? 'Type the name of the work, for example Cook.'
        : (timingNames(form).length === 0 ? 'Add at least one timing, for example Morning.' : '');
    if (problem !== '') {
        const error = form.querySelector('[data-timing-error]');
        error.textContent = problem;
        error.hidden = false;
        return false;
    }
    return true;
}

document.addEventListener('click', (event) => {
    const form = event.target.closest && event.target.closest('[data-timing-builder]');
    if (!form) {
        return;
    }
    const add = event.target.closest('[data-timing-add]');
    const quick = event.target.closest('[data-timing-quick]');
    const remove = event.target.closest('[data-timing-remove]');
    if (add) {
        event.preventDefault();
        const input = form.querySelector('[data-timing-input]');
        addTiming(form, input.value);
        input.value = '';
        input.focus();
    } else if (quick) {
        event.preventDefault();
        addTiming(form, quick.getAttribute('data-timing-quick'));
    } else if (remove) {
        event.preventDefault();
        remove.closest('.timing-chip').remove();
        refreshTimings(form);
    }
});

document.addEventListener('keydown', (event) => {
    if (event.key === 'Enter' && event.target.matches && event.target.matches('[data-timing-input]')) {
        event.preventDefault();
        addTiming(event.target.closest('[data-timing-builder]'), event.target.value);
        event.target.value = '';
    }
});

// ================================================================== confirm before a consequential action

let dialog = null;

function confirmDialog(message, onYes) {
    if (dialog === null) {
        dialog = document.createElement('dialog');
        dialog.className = 'confirm-dialog';
        dialog.setAttribute('aria-labelledby', 'confirmText');
        dialog.innerHTML = '<p id="confirmText"></p><div class="actions">'
            + '<button type="button" class="btn" data-answer="no">No, go back</button>'
            + '<button type="button" class="btn primary" data-answer="yes">Yes, go ahead</button></div>';
        document.body.appendChild(dialog);
    }
    dialog.querySelector('#confirmText').textContent = message;
    dialog.onclick = (event) => {
        const answer = event.target instanceof Element ? event.target.closest('[data-answer]') : null;
        if (event.target === dialog || answer) {
            dialog.close();
            if (answer && answer.getAttribute('data-answer') === 'yes') {
                onYes();
            }
        }
    };
    dialog.showModal();
    dialog.querySelector('[data-answer="no"]').focus();
}

// ================================================================== colours and menu (as on the computer)

const THEME_KEY = 'hem-theme';
const SIDEBAR_KEY = 'hem-sidebar';
const darkQuery = window.matchMedia ? window.matchMedia('(prefers-color-scheme: dark)') : null;

function readSetting(key, fallback) {
    try {
        return localStorage.getItem(key) || fallback;
    } catch {
        return fallback;
    }
}

function writeSetting(key, value) {
    try {
        localStorage.setItem(key, value);
    } catch {
        // the choice lasts until the app is closed
    }
}

function applyTheme() {
    let pref = readSetting(THEME_KEY, 'system');
    if (pref !== 'light' && pref !== 'dark') {
        pref = 'system';
    }
    const dark = pref === 'dark' || (pref === 'system' && darkQuery !== null && darkQuery.matches);
    root.setAttribute('data-theme', dark ? 'dark' : 'light');
    root.setAttribute('data-theme-pref', pref);
    document.querySelectorAll('[data-theme-choice]').forEach((button) => {
        button.setAttribute('aria-checked', button.getAttribute('data-theme-choice') === pref ? 'true' : 'false');
    });
}

if (darkQuery !== null) {
    darkQuery.addEventListener('change', () => {
        if (readSetting(THEME_KEY, 'system') === 'system') {
            applyTheme();
        }
    });
}

const opener = document.querySelector('[data-sidebar-open]');
const collapser = document.querySelector('[data-sidebar-collapse]');

function setMenuOpen(open) {
    root.classList.toggle('sb-open', open);
    if (opener) {
        opener.setAttribute('aria-expanded', open ? 'true' : 'false');
    }
}

function showCollapsed() {
    if (collapser) {
        collapser.setAttribute('aria-pressed', root.classList.contains('sb-collapsed') ? 'true' : 'false');
    }
}

document.addEventListener('click', (event) => {
    const target = event.target instanceof Element ? event.target : null;
    if (!target) {
        return;
    }
    const choice = target.closest('[data-theme-choice]');
    if (choice) {
        writeSetting(THEME_KEY, choice.getAttribute('data-theme-choice'));
        applyTheme();
    } else if (target.closest('[data-sidebar-open]')) {
        setMenuOpen(true);
    } else if (target.closest('[data-sidebar-close]')) {
        setMenuOpen(false);
    } else if (target.closest('[data-sidebar-collapse]')) {
        const narrow = !root.classList.contains('sb-collapsed');
        root.classList.toggle('sb-collapsed', narrow);
        writeSetting(SIDEBAR_KEY, narrow ? 'narrow' : 'wide');
        showCollapsed();
    } else if (target.closest('.side-nav .nav-link')) {
        setMenuOpen(false);
    }
});

document.addEventListener('keydown', (event) => {
    if (event.key === 'Escape' && root.classList.contains('sb-open')) {
        setMenuOpen(false);
    }
});

start();
