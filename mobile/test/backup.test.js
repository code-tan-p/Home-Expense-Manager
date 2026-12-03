// Backup files: what the phone writes, and what it accepts. Mirrors BackupService.validate on the computer.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { SQL, household, addWorker, marks } from './helpers.js';
import { Db, openBackup, NEWEST_VERSION, migrate } from '../src/core/db.js';
import { Household, fixedClock } from '../src/core/household.js';
import { BusinessRuleError } from '../src/core/errors.js';
import { migrations } from '../src/generated/migrations.js';

function rejects(fn, text) {
    assert.throws(fn, (e) => e instanceof BusinessRuleError && e.message.includes(text), 'expected: ' + text);
}

function sampleBytes() {
    const h = household('2026-04-10');
    const id = addWorker(h, 'Anita', '2026-03-01');
    h.addWork(id, 'Cook', ['Morning', 'Evening']);
    const [morning, evening] = h.slotsOf(id).map((slot) => slot.id);
    h.saveDay(id, '2026-04-09', marks({ [morning]: 'came', [evening]: 'missed' }));
    h.saveDay(id, '2026-04-08', marks({ [morning]: 'holiday', [evening]: 'came' }));
    return h.db.export();
}

test('a backup made on the phone opens again with everything in it', () => {
    const db = openBackup(SQL, sampleBytes());
    const h = new Household(db, fixedClock('2026-04-10'));
    const [anita] = h.staffList();
    assert.equal(anita.worker.name, 'Anita');
    assert.deepEqual(h.tasksOn(anita.worker.id, '2026-04-09')[0].slots.map((s) => s.done), [true, false]);
    assert.deepEqual(h.tasksOn(anita.worker.id, '2026-04-08')[0].slots.map((s) => s.holiday), [true, false]);
    assert.equal(db.value('SELECT MAX(CAST(version AS INTEGER)) FROM flyway_schema_history'), NEWEST_VERSION);
});

test('foreign keys stay on after a backup is written', () => {
    const h = household();
    h.db.export();
    assert.equal(h.db.value('PRAGMA foreign_keys'), 1);
    assert.throws(() => h.db.run("INSERT INTO employment_period (worker_id, start_date) VALUES (999, '2026-01-01')"), /FOREIGN KEY/);
});

test('anything that is not a backup is refused', () => {
    rejects(() => openBackup(SQL, new TextEncoder().encode('hello, this is not a database at all')), 'not a Home Expense Manager backup');
    const plain = new SQL.Database();
    plain.exec('CREATE TABLE t (x); INSERT INTO t VALUES (1);');
    rejects(() => openBackup(SQL, plain.export()), 'not a Home Expense Manager backup');
});

test('a damaged backup is refused', () => {
    const bytes = sampleBytes();
    // Scribble over the middle of the file, keeping the header.
    for (let i = 4096 + 10; i < bytes.length - 4096; i += 7) {
        bytes[i] = (bytes[i] + 113) % 256;
    }
    assert.throws(() => openBackup(SQL, bytes), (e) => e instanceof BusinessRuleError
        && (e.message.includes('damaged') || e.message.includes('not a Home Expense Manager backup')));
});

test('a backup from a newer program version is refused', () => {
    const db = openBackup(SQL, sampleBytes());
    db.run("INSERT INTO flyway_schema_history (installed_rank, version, description, type, script, checksum, installed_by, "
        + "execution_time, success) VALUES (99, '99', 'later', 'SQL', 'V99__later.sql', 1, '', 0, 1)");
    rejects(() => openBackup(SQL, db.export()), 'newer version');
});

test('a backup whose migrations were changed is refused', () => {
    const db = openBackup(SQL, sampleBytes());
    db.run("UPDATE flyway_schema_history SET checksum = 12345 WHERE version = '3'");
    rejects(() => openBackup(SQL, db.export()), 'different version');
});

test('an older backup is brought up to date, as Flyway does on the computer', () => {
    const old = new Db(new SQL.Database());
    // Build a database that stopped at version 12, then add a worker to it.
    old.raw.exec('PRAGMA foreign_keys = ON');
    const upTo12 = migrations.filter((m) => Number(m.version) <= 12);
    const fresh = new Db(new SQL.Database());
    migrate(fresh);
    const historySql = fresh.all("SELECT sql FROM sqlite_master WHERE tbl_name = 'flyway_schema_history' AND sql IS NOT NULL");
    historySql.forEach((r) => old.raw.exec(r.sql));
    upTo12.forEach((m, i) => {
        old.raw.exec(m.sql);
        old.run('INSERT INTO flyway_schema_history (installed_rank, version, description, type, script, checksum, installed_by, '
            + "execution_time, success) VALUES (?, ?, ?, 'SQL', ?, ?, '', 1, 1)", [i + 1, m.version, m.description, m.script, m.checksum]);
    });
    assert.equal(old.value("SELECT COUNT(*) FROM sqlite_master WHERE name = 'worker_routine_slot'"), 0);
    const db = openBackup(SQL, old.export());
    assert.equal(db.value("SELECT COUNT(*) FROM sqlite_master WHERE name = 'worker_routine_slot'"), 1);
    assert.equal(db.value('SELECT MAX(CAST(version AS INTEGER)) FROM flyway_schema_history'), NEWEST_VERSION);
    assert.equal(db.value("SELECT COUNT(*) FROM pragma_table_info('routine_check') WHERE name = 'holiday'"), 1);
});

test('a computer backup in WAL mode opens', () => {
    const bytes = sampleBytes();
    bytes[18] = 2;
    bytes[19] = 2;
    const db = openBackup(SQL, bytes);
    assert.equal(db.value('SELECT COUNT(*) FROM worker'), 1);
});
