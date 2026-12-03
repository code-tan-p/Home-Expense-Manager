// Dates are ISO text 'YYYY-MM-DD' everywhere, as in the database. Arithmetic is done in UTC so a daylight-saving
// change can never move a date. "Today" is the phone's own local date.

const DAY_MS = 86400000;
const MONTHS = ['January', 'February', 'March', 'April', 'May', 'June', 'July', 'August', 'September', 'October',
    'November', 'December'];
const WEEKDAYS = ['Monday', 'Tuesday', 'Wednesday', 'Thursday', 'Friday', 'Saturday', 'Sunday'];

/** The seven days, Monday first, as the computer program names them (java.time.DayOfWeek). */
export const DAY_NAMES = ['MONDAY', 'TUESDAY', 'WEDNESDAY', 'THURSDAY', 'FRIDAY', 'SATURDAY', 'SUNDAY'];

const ISO_DATE = /^(\d{4})-(\d{2})-(\d{2})$/;
const ISO_MONTH = /^(\d{4})-(\d{2})$/;

function toUtc(date) {
    const m = ISO_DATE.exec(date);
    return Date.UTC(Number(m[1]), Number(m[2]) - 1, Number(m[3]));
}

function fromUtc(ms) {
    return new Date(ms).toISOString().slice(0, 10);
}

/** True for a real calendar date written as YYYY-MM-DD. */
export function isDate(text) {
    if (typeof text !== 'string' || !ISO_DATE.test(text)) {
        return false;
    }
    return fromUtc(toUtc(text)) === text;
}

/** True for a month written as YYYY-MM. */
export function isMonth(text) {
    if (typeof text !== 'string') {
        return false;
    }
    const m = ISO_MONTH.exec(text);
    return m !== null && Number(m[2]) >= 1 && Number(m[2]) <= 12;
}

/** The local date of a moment (default now) as YYYY-MM-DD. */
export function localDate(when = new Date()) {
    const y = when.getFullYear();
    const m = String(when.getMonth() + 1).padStart(2, '0');
    const d = String(when.getDate()).padStart(2, '0');
    return `${y}-${m}-${d}`;
}

/** A moment as the computer program stores it: UTC with milliseconds, e.g. 2026-12-03T01:50:18.515Z. */
export function instant(when = new Date()) {
    return when.toISOString();
}

export function plusDays(date, days) {
    return fromUtc(toUtc(date) + days * DAY_MS);
}

export function plusYears(date, years) {
    const [y, m, d] = date.split('-').map(Number);
    // 29 February plus a year becomes 28 February, as in java.time.
    const last = daysInMonth(y + years, m);
    return `${String(y + years).padStart(4, '0')}-${String(m).padStart(2, '0')}-${String(Math.min(d, last)).padStart(2, '0')}`;
}

/** ISO day of week: 1 = Monday ... 7 = Sunday. */
export function dayOfWeek(date) {
    const js = new Date(toUtc(date)).getUTCDay();
    return js === 0 ? 7 : js;
}

export function dayName(date) {
    return DAY_NAMES[dayOfWeek(date) - 1];
}

export function monthOf(date) {
    return date.slice(0, 7);
}

export function daysInMonth(year, month) {
    return new Date(Date.UTC(year, month, 0)).getUTCDate();
}

export function firstOfMonth(month) {
    return month + '-01';
}

export function lastOfMonth(month) {
    const [y, m] = month.split('-').map(Number);
    return month + '-' + String(daysInMonth(y, m)).padStart(2, '0');
}

export function plusMonths(month, months) {
    const [y, m] = month.split('-').map(Number);
    const index = y * 12 + (m - 1) + months;
    return `${String(Math.floor(index / 12)).padStart(4, '0')}-${String((index % 12) + 1).padStart(2, '0')}`;
}

export function dayOfMonth(date) {
    return Number(date.slice(8, 10));
}

export function min(a, b) {
    return a <= b ? a : b;
}

export function max(a, b) {
    return a >= b ? a : b;
}

// ------------------------------------------------------------------ text, as the computer pages show it

/** 'EEEE, d MMMM yyyy': Thursday, 3 December 2026 */
export function longDate(date) {
    return `${WEEKDAYS[dayOfWeek(date) - 1]}, ${dayOfMonth(date)} ${MONTHS[Number(date.slice(5, 7)) - 1]} ${date.slice(0, 4)}`;
}

/** 'EEE d MMM yyyy': Thu 3 Dec 2026 */
export function shortDayDate(date) {
    return `${WEEKDAYS[dayOfWeek(date) - 1].slice(0, 3)} ${dayOfMonth(date)} ${MONTHS[Number(date.slice(5, 7)) - 1].slice(0, 3)} ${date.slice(0, 4)}`;
}

/** 'd MMM yyyy': 3 Dec 2026 */
export function mediumDate(date) {
    return `${dayOfMonth(date)} ${MONTHS[Number(date.slice(5, 7)) - 1].slice(0, 3)} ${date.slice(0, 4)}`;
}

/** 'd MMMM yyyy': 3 December 2026 */
export function fullDate(date) {
    return `${dayOfMonth(date)} ${MONTHS[Number(date.slice(5, 7)) - 1]} ${date.slice(0, 4)}`;
}

/** 'MMMM yyyy': December 2026 */
export function monthTitle(month) {
    return `${MONTHS[Number(month.slice(5, 7)) - 1]} ${month.slice(0, 4)}`;
}

/** Mon, Tue, ... for a DAY_NAMES entry. */
export function shortDayName(name) {
    return name.charAt(0) + name.slice(1, 3).toLowerCase();
}

/** 'EEE, d MMM': Sun, 15 Nov */
export function dayShortDate(date) {
    return `${WEEKDAYS[dayOfWeek(date) - 1].slice(0, 3)}, ${dayOfMonth(date)} ${MONTHS[Number(date.slice(5, 7)) - 1].slice(0, 3)}`;
}

/** 'MMM': Nov */
export function monthShort(month) {
    return MONTHS[Number(month.slice(5, 7)) - 1].slice(0, 3);
}
