// The phone and the computer must be able to open each other's backups. This test hands a phone backup to the
// computer program's own Flyway (the step that runs when the computer opens a restored file), and checks that the
// migration files the phone was built with are the computer's current ones.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import { readFileSync, readdirSync, writeFileSync, mkdtempSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';
import { household, addWorker, marks } from './helpers.js';
import { migrations } from '../src/generated/migrations.js';

const mobile = dirname(dirname(fileURLToPath(import.meta.url)));
const folder = join(mobile, '..', 'src', 'main', 'resources', 'db', 'migration');

test('the phone is built with the computer program\'s current migration files', () => {
    const files = readdirSync(folder).filter((f) => /^V\d+__.*\.sql$/.test(f)).sort();
    assert.deepEqual(migrations.map((m) => m.script).sort(), files,
        'a migration was added or removed: run npm run migrations');
    for (const m of migrations) {
        assert.equal(readFileSync(join(folder, m.script), 'utf8'), m.sql, m.script + ' changed: run npm run migrations');
    }
});

test('the computer program\'s Flyway accepts a backup made on the phone', { skip: process.env.HEM_SKIP_JAVA === '1' }, () => {
    const h = household('2026-04-10');
    const id = addWorker(h, 'Anita', '2026-03-01');
    h.addWork(id, 'Cook', ['Morning', 'Evening']);
    const [morning, evening] = h.slotsOf(id).map((slot) => slot.id);
    h.saveDay(id, '2026-04-09', marks({ [morning]: 'came', [evening]: 'missed' }));
    h.saveDay(id, '2026-04-08', marks({ [morning]: 'holiday', [evening]: 'came' }));
    const dir = mkdtempSync(join(tmpdir(), 'hem-phone-'));
    try {
        const file = join(dir, 'phone.db');
        writeFileSync(file, h.db.export());
        const out = execFileSync('bash', [join(mobile, 'scripts', 'flyway-check.sh'), file], { encoding: 'utf8' });
        assert.match(out, /Flyway accepted the file; migrations run now: 0/);
    } finally {
        rmSync(dir, { recursive: true, force: true });
    }
});
