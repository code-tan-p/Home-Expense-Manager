// A one-page PDF around a JPEG picture of the report. The phone draws the month on a canvas (so every name and the
// ✓ ✗ marks show exactly as on screen, in any script) and this wraps it as an A4 page.
import { concat } from './xlsx.js';

/** A4 in points, upright or on its side. */
export function a4(landscape) {
    return landscape ? { width: 842, height: 595 } : { width: 595, height: 842 };
}

function pdfText(text) {
    // a PDF string in plain ASCII; anything else is written as a UTF-16 hex string
    if (/^[\x20-\x7e]*$/.test(text)) {
        return '(' + text.replace(/[\\()]/g, (c) => '\\' + c) + ')';
    }
    let hex = 'FEFF';
    for (let i = 0; i < text.length; i++) {
        hex += text.charCodeAt(i).toString(16).padStart(4, '0').toUpperCase();
    }
    return '<' + hex + '>';
}

/** The PDF file: one page of {@code page} size filled by the JPEG ({@code width} x {@code height} pixels). */
export function imagePdf(jpeg, width, height, page, title) {
    const encoder = new TextEncoder();
    const content = 'q ' + page.width + ' 0 0 ' + page.height + ' 0 0 cm /Im1 Do Q';
    const objects = [
        encoder.encode('<< /Type /Catalog /Pages 2 0 R >>'),
        encoder.encode('<< /Type /Pages /Kids [3 0 R] /Count 1 >>'),
        encoder.encode('<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ' + page.width + ' ' + page.height + '] '
            + '/Resources << /XObject << /Im1 4 0 R >> >> /Contents 5 0 R >>'),
        concat([encoder.encode('<< /Type /XObject /Subtype /Image /Width ' + width + ' /Height ' + height
            + ' /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length ' + jpeg.length + ' >>\nstream\n'),
        jpeg, encoder.encode('\nendstream')]),
        encoder.encode('<< /Length ' + content.length + ' >>\nstream\n' + content + '\nendstream'),
        encoder.encode('<< /Title ' + pdfText(title) + ' /Producer (Home Expense Manager) >>'),
    ];
    const parts = [encoder.encode('%PDF-1.4\n%\xE2\xE3\xCF\xD3\n')];
    const offsets = [];
    let at = parts[0].length;
    objects.forEach((body, i) => {
        const head = encoder.encode((i + 1) + ' 0 obj\n');
        const tail = encoder.encode('\nendobj\n');
        offsets.push(at);
        parts.push(head, body, tail);
        at += head.length + body.length + tail.length;
    });
    const xref = 'xref\n0 ' + (objects.length + 1) + '\n0000000000 65535 f \n'
        + offsets.map((o) => String(o).padStart(10, '0') + ' 00000 n \n').join('')
        + 'trailer\n<< /Size ' + (objects.length + 1) + ' /Root 1 0 R /Info 6 0 R >>\nstartxref\n' + at + '\n%%EOF\n';
    parts.push(encoder.encode(xref));
    return concat(parts);
}
