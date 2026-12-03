// The report files made on the phone: the Excel workbook (a zip of XML, as XlsxWriter on the computer) and the PDF.
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { crc32 as nodeCrc32 } from 'node:zlib';
import { execFileSync } from 'node:child_process';
import { mkdtempSync, writeFileSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { groupedSheet, column, escapeXml, safeSheetName, crc32 } from '../src/core/xlsx.js';
import { imagePdf, a4 } from '../src/core/pdf.js';
import { excel, fileName } from '../src/app/report.js';
import { household, addWorker, marks } from './helpers.js';

/** Reads a stored (uncompressed) zip: name to text, checking each entry's CRC. */
function unzip(bytes) {
    const view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
    const files = new Map();
    let at = 0;
    while (view.getUint32(at, true) === 0x04034b50) {
        assert.equal(view.getUint16(at + 8, true), 0, 'stored');
        const crc = view.getUint32(at + 14, true);
        const size = view.getUint32(at + 18, true);
        const nameLength = view.getUint16(at + 26, true);
        const name = new TextDecoder().decode(bytes.subarray(at + 30, at + 30 + nameLength));
        const data = bytes.subarray(at + 30 + nameLength, at + 30 + nameLength + size);
        assert.equal(crc32(data), crc, 'crc of ' + name);
        files.set(name, new TextDecoder().decode(data));
        at += 30 + nameLength + size;
    }
    return files;
}

test('the zip checksum is the standard CRC-32', () => {
    const data = new TextEncoder().encode('Home Expense ✓');
    assert.equal(crc32(data), nodeCrc32(data));
});

test('columns, sheet names and XML text follow the computer program', () => {
    assert.deepEqual([0, 25, 26, 27, 701, 702].map(column), ['A', 'Z', 'AA', 'AB', 'ZZ', 'AAA']);
    assert.equal(safeSheetName('a/b:c?[d]*e\\f'), 'a b c  d  e f');
    assert.equal(safeSheetName('   '), 'Sheet');
    assert.equal(safeSheetName('x'.repeat(40)).length, 31);
    assert.equal(escapeXml('<A & "B">\u0001\'s'), '&lt;A &amp; &quot;B&quot;&gt;&apos;s');
});

test('a month of attendance becomes a workbook with tasks over their timings', () => {
    const h = household('2026-04-02');
    const id = addWorker(h, 'Anita Devi', '2026-03-01');
    h.addWork(id, 'Cook', ['Morning', 'Evening']);
    h.addWork(id, 'Dust', ['Day']);
    const [m, e] = h.tasksOn(id, '2026-04-01')[0].slots.map((s) => s.slot.id);
    h.saveDay(id, '2026-04-01', marks({ [m]: 'came', [e]: 'holiday' }));
    const worker = h.getWorker(id);
    const files = unzip(excel(worker, '2026-04', h.attendance(id, '2026-04')));
    assert.deepEqual([...files.keys()], ['[Content_Types].xml', '_rels/.rels', 'xl/workbook.xml', 'xl/_rels/workbook.xml.rels',
        'xl/styles.xml', 'xl/worksheets/sheet1.xml']);
    const sheet = files.get('xl/worksheets/sheet1.xml');
    assert.match(files.get('xl/workbook.xml'), /<sheet name="2026-04"/);
    assert.match(sheet, /<mergeCells count="1"><mergeCell ref="B1:C1"\/><\/mergeCells>/);
    assert.match(sheet, /<c r="D1" t="inlineStr" s="2"><is><t xml:space="preserve">Dust<\/t>/);
    assert.match(sheet, /<c r="B2" t="inlineStr" s="2"><is><t xml:space="preserve">Morning<\/t>/);
    assert.match(sheet, /<c r="A3" t="inlineStr"><is><t xml:space="preserve">1 Wed<\/t><\/is><\/c><c r="B3" t="inlineStr"><is><t xml:space="preserve">✓<\/t>/);
    assert.match(sheet, /<c r="C3" t="inlineStr"><is><t xml:space="preserve">H<\/t>/);
    assert.match(sheet, /<row r="5"><c r="A5" t="inlineStr"><is><t xml:space="preserve">Came<\/t>/);
    assert.equal(fileName(worker, '2026-04', 'xlsx'), 'Anita_Devi-2026-04.xlsx');
});

test('the workbook opens as a zip in another program', { skip: process.env.HEM_SKIP_PYTHON === '1' }, () => {
    const bytes = groupedSheet('2026-04', ['Date', 'Cook', null], ['', 'Morning', 'Evening'], [['1 Wed', '✓', '✗']], [14, 14, 14]);
    const dir = mkdtempSync(join(tmpdir(), 'hem-xlsx-'));
    try {
        const file = join(dir, 'a.xlsx');
        writeFileSync(file, bytes);
        const out = execFileSync('python3', ['-I', '-c',
            'import sys, zipfile; z = zipfile.ZipFile(sys.argv[1]); print(z.testzip()); print(len(z.namelist()))', file], { encoding: 'utf8' });
        assert.equal(out.trim(), 'None\n6');
    } finally {
        rmSync(dir, { recursive: true, force: true });
    }
});

test('the PDF page wraps the picture, and its index points at every object', () => {
    const jpeg = new Uint8Array([0xFF, 0xD8, 0xFF, 0xD9]);
    const bytes = imagePdf(jpeg, 1488, 2105, a4(false), 'Anita - 2026-04');
    const text = new TextDecoder('latin1').decode(bytes);
    assert.ok(text.startsWith('%PDF-1.4'));
    assert.ok(text.trimEnd().endsWith('%%EOF'));
    assert.match(text, /\/MediaBox \[0 0 595 842\]/);
    assert.match(text, /\/Width 1488 \/Height 2105 .*\/Filter \/DCTDecode \/Length 4/);
    const start = Number(/startxref\n(\d+)/.exec(text)[1]);
    assert.ok(text.slice(start).startsWith('xref\n0 7\n'));
    const offsets = text.slice(start).split('\n').slice(3, 9).map((line) => Number(line.slice(0, 10)));
    offsets.forEach((offset, i) => assert.ok(text.slice(offset).startsWith((i + 1) + ' 0 obj'), 'object ' + (i + 1)));
    assert.deepEqual(a4(true), { width: 842, height: 595 });
    assert.match(new TextDecoder('latin1').decode(imagePdf(jpeg, 1, 1, a4(true), 'Sunita ✓')), /\/Title <FEFF0053/);
});
