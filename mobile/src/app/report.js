// A person's month as a file, as the computer program's Reports page makes it: Excel (the same sheet as XlsxWriter)
// or PDF (the month drawn as a page, like PdfReport: days down the side, tasks and timings across the top).
import { groupedSheet } from '../core/xlsx.js';
import { imagePdf, a4 } from '../core/pdf.js';
import * as d from '../core/dates.js';

const INK = '#2E3A2F';
const MUTED = '#6d6a60';
const LINE = '#e7e0d2';
const HEAD_BG = '#f1eee4';
const SCALE = 2.5; // pixels per point: sharp when printed or zoomed

/** Worker_name-2026-04.xlsx, as the computer names it. */
export function fileName(worker, month, ext) {
    return worker.name.replace(/[^A-Za-z0-9]/g, '_') + '-' + month + '.' + ext;
}

export function excel(worker, month, a) {
    const header = ['Date'];
    a.groups.forEach((group, i) => {
        header.push(group);
        for (let k = 1; k < a.spans[i]; k++) {
            header.push(null);
        }
    });
    return groupedSheet(month, header, ['', ...a.subHeads], a.rows, new Array(header.length).fill(14));
}

/** The month as an A4 PDF; on its side when there are more than six timings, as on the computer. */
export async function pdf(worker, month, a) {
    const page = a4(a.subHeads.length > 6);
    const canvas = document.createElement('canvas');
    canvas.width = Math.round(page.width * SCALE);
    canvas.height = Math.round(page.height * SCALE);
    const g = canvas.getContext('2d');
    g.scale(SCALE, SCALE);
    g.fillStyle = '#ffffff';
    g.fillRect(0, 0, page.width, page.height);
    const margin = 36;
    const font = (size, bold = false) => (bold ? 'bold ' : '') + size + 'px "Noto Sans", Roboto, "DejaVu Sans", Arial, sans-serif';
    let y = margin;
    g.textBaseline = 'top';
    g.fillStyle = INK;
    g.font = font(17, true);
    g.fillText(worker.name + ' - ' + month, margin, y, page.width - 2 * margin);
    y += 26;
    g.font = font(11);
    g.fillText(worker.type_name + ' · ' + d.monthTitle(month), margin, y, page.width - 2 * margin);
    y += 17;
    g.fillStyle = MUTED;
    g.fillText('✓ came    ✗ missed    H holiday    blank = not saved', margin, y);
    y += 22;

    const columns = a.subHeads.length + 1;
    const width = page.width - 2 * margin;
    const colWidth = width / columns;
    const rowCount = a.rows.length + 2;
    const rowHeight = Math.min(18, (page.height - margin - y) / rowCount);
    const cellSize = Math.min(10, rowHeight - 5);
    const headSize = Math.min(9, rowHeight - 5);
    const cellText = (text, x, top, w, size, bold, center) => {
        g.font = font(size, bold);
        g.fillStyle = INK;
        g.textBaseline = 'middle';
        const fitted = fit(g, String(text ?? ''), w - 8);
        g.textAlign = center ? 'center' : 'left';
        g.fillText(fitted, center ? x + w / 2 : x + 4, top + rowHeight / 2);
        g.textAlign = 'left';
    };
    const bottomLine = (x, top, w) => {
        g.strokeStyle = LINE;
        g.lineWidth = 0.75;
        g.beginPath();
        g.moveTo(x, top + rowHeight);
        g.lineTo(x + w, top + rowHeight);
        g.stroke();
    };
    // two header rows: "Date" over both, each task over its timings
    g.fillStyle = HEAD_BG;
    g.fillRect(margin, y, width, rowHeight * 2);
    cellText('Date', margin, y + rowHeight / 2, colWidth, headSize, true, false);
    let x = margin + colWidth;
    a.groups.forEach((group, i) => {
        cellText(group, x, y, colWidth * a.spans[i], headSize, true, true);
        bottomLine(x, y, colWidth * a.spans[i]);
        x += colWidth * a.spans[i];
    });
    y += rowHeight;
    a.subHeads.forEach((sub, i) => cellText(sub, margin + colWidth * (i + 1), y, colWidth, headSize, true, true));
    bottomLine(margin, y, width);
    y += rowHeight;
    for (const row of a.rows) {
        for (let c = 0; c < columns; c++) {
            cellText(row[c] ?? '', margin + colWidth * c, y, colWidth, cellSize, false, c > 0);
        }
        bottomLine(margin, y, width);
        y += rowHeight;
    }
    const jpeg = await new Promise((resolve, reject) => canvas.toBlob((blob) => (blob
        ? blob.arrayBuffer().then((buffer) => resolve(new Uint8Array(buffer)), reject)
        : reject(new Error('The PDF could not be drawn.'))), 'image/jpeg', 0.92));
    return imagePdf(jpeg, canvas.width, canvas.height, page, worker.name + ' - ' + month);
}

/** The text cut short with … when it does not fit. */
function fit(g, text, max) {
    if (g.measureText(text).width <= max) {
        return text;
    }
    let cut = text;
    while (cut.length > 1 && g.measureText(cut + '…').width > max) {
        cut = cut.slice(0, -1);
    }
    return cut + '…';
}
