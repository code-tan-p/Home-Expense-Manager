// The phone's database: SQLite (sql.js) with the same tables, triggers and schema history as the computer program.
import { historyTable, migrations } from '../generated/migrations.js';
import { BusinessRuleError } from './errors.js';

/** The highest migration this app knows, like BackupService.newestMigration() on the computer. */
export const NEWEST_VERSION = Math.max(...migrations.map((m) => Number(m.version)));

const NOT_A_BACKUP = 'That file is not a Home Expense Manager backup. Choose a backup file made on the Backup page of '
    + 'this app or of the computer program.';

/** A small synchronous wrapper around one sql.js database. Foreign keys are enforced on every connection. */
export class Db {
    constructor(raw) {
        this.raw = raw;
        this.inTransaction = false;
        this.pragmas();
    }

    pragmas() {
        this.raw.exec('PRAGMA foreign_keys = ON');
    }

    all(sql, params = []) {
        const statement = this.raw.prepare(sql);
        try {
            statement.bind(params);
            const rows = [];
            while (statement.step()) {
                rows.push(statement.getAsObject());
            }
            return rows;
        } finally {
            statement.free();
        }
    }

    get(sql, params = []) {
        const rows = this.all(sql, params);
        return rows.length === 0 ? null : rows[0];
    }

    value(sql, params = []) {
        const row = this.get(sql, params);
        return row === null ? null : Object.values(row)[0];
    }

    run(sql, params = []) {
        this.raw.run(sql, params);
        const changes = this.raw.getRowsModified();
        return { changes, lastId: this.value('SELECT last_insert_rowid()') };
    }

    /** Runs fn in one transaction: everything is saved, or nothing is. Nested calls join the outer transaction. */
    tx(fn) {
        if (this.inTransaction) {
            return fn();
        }
        this.raw.exec('BEGIN');
        this.inTransaction = true;
        try {
            const result = fn();
            this.raw.exec('COMMIT');
            return result;
        } catch (error) {
            try {
                this.raw.exec('ROLLBACK');
            } catch {
                // already rolled back by SQLite
            }
            throw error;
        } finally {
            this.inTransaction = false;
        }
    }

    /** The whole database as one file. sql.js reopens the database to do this, so the pragmas are set again. */
    export() {
        const bytes = this.raw.export();
        this.pragmas();
        return bytes;
    }

    close() {
        this.raw.close();
    }
}

function hasHistory(db) {
    return db.value("SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' AND name = 'flyway_schema_history'") > 0;
}

/**
 * Brings a database up to the newest version, as Flyway does on the computer: checks the applied migrations against
 * the known ones (checksums included), then runs the missing ones in order, each in its own transaction, and records
 * each in the schema history.
 */
export function migrate(db) {
    if (!hasHistory(db)) {
        db.tx(() => historyTable.forEach((sql) => db.raw.exec(sql)));
    }
    const applied = db.all('SELECT installed_rank, version, description, checksum, success FROM flyway_schema_history '
        + 'ORDER BY installed_rank');
    checkHistory(applied);
    const done = new Set(applied.map((row) => String(row.version)));
    let rank = applied.reduce((highest, row) => Math.max(highest, row.installed_rank), 0);
    let ran = 0;
    for (const m of migrations) {
        if (done.has(m.version)) {
            continue;
        }
        const started = Date.now();
        db.tx(() => {
            db.raw.exec(m.sql);
            rank += 1;
            db.run('INSERT INTO flyway_schema_history (installed_rank, version, description, type, script, checksum, '
                + 'installed_by, execution_time, success) VALUES (?, ?, ?, ?, ?, ?, ?, ?, 1)',
            [rank, m.version, m.description, 'SQL', m.script, m.checksum, m.installedBy, Date.now() - started]);
        });
        ran += 1;
    }
    return ran;
}

/** Refuses a history this app did not write: a failed migration, a newer version, or different migration files. */
function checkHistory(applied) {
    const known = new Map(migrations.map((m) => [m.version, m]));
    for (const row of applied) {
        if (row.version === null) {
            continue;
        }
        if (row.success !== 1) {
            throw new BusinessRuleError('That database was left half-updated by an earlier program version, so it was not used.');
        }
        if (Number(row.version) > NEWEST_VERSION) {
            throw new BusinessRuleError('That backup was made by a newer version of the program. Update this app first, then restore it.');
        }
        const mine = known.get(String(row.version));
        if (!mine || mine.checksum !== row.checksum || mine.description !== row.description) {
            throw new BusinessRuleError('That backup was made by a different version of the program, so it was not used. '
                + 'Your records were not changed.');
        }
    }
}

/** A new, empty household database at the newest version. */
export function createDatabase(SQL) {
    const db = new Db(new SQL.Database());
    migrate(db);
    return db;
}

/** Opens the phone's own saved database and brings it up to date. */
export function openDatabase(SQL, bytes) {
    const db = new Db(new SQL.Database(asRollbackJournal(bytes)));
    migrate(db);
    return db;
}

/**
 * The computer keeps its database in WAL mode, and a backup file says so in its header (bytes 18 and 19). The file
 * itself is complete (VACUUM INTO folds the log in), so it is opened in the ordinary journal mode instead.
 */
export function asRollbackJournal(bytes) {
    const copy = new Uint8Array(bytes);
    if (copy.length >= 100 && copy[18] === 2 && copy[19] === 2) {
        copy[18] = 1;
        copy[19] = 1;
    }
    return copy;
}

const HEADER = 'SQLite format 3\u0000';

/**
 * Checks a backup file the way the computer program does before restoring it (BackupService.validate): a sound
 * SQLite file with this program's schema history and no newer version. An older backup is brought up to date.
 * Returns the opened database; the caller decides whether to use it.
 */
export function openBackup(SQL, bytes) {
    const data = new Uint8Array(bytes);
    const header = String.fromCharCode(...data.slice(0, 16));
    if (data.length < 512 || header !== HEADER) {
        throw new BusinessRuleError(NOT_A_BACKUP);
    }
    let db;
    try {
        db = new Db(new SQL.Database(asRollbackJournal(data)));
    } catch {
        throw new BusinessRuleError(NOT_A_BACKUP);
    }
    try {
        let healthy;
        try {
            healthy = db.value('PRAGMA integrity_check') === 'ok';
        } catch {
            healthy = false;
        }
        if (!healthy) {
            throw new BusinessRuleError('That backup file is damaged, so it was not used. Your records were not changed.');
        }
        if (!hasHistory(db)) {
            throw new BusinessRuleError(NOT_A_BACKUP);
        }
        const installed = db.value('SELECT MAX(CAST(version AS INTEGER)) FROM flyway_schema_history WHERE success = 1');
        if (installed === null || installed < 1) {
            throw new BusinessRuleError(NOT_A_BACKUP);
        }
        migrate(db);
        if (db.all('PRAGMA foreign_key_check').length > 0) {
            throw new BusinessRuleError('That backup file has records that point to missing records, so it was not used. '
                + 'Your records were not changed.');
        }
        return db;
    } catch (error) {
        db.close();
        throw error;
    }
}
