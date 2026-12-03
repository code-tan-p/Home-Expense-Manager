package com.homeexpense.export;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Writes a small Excel workbook (.xlsx, Office Open XML) without any library: a zip of a few XML files.
 *
 * <p>Text is written as inline strings, so typed text is never read as a formula. Money is written as a number with
 * exactly two decimals shown ({@code 0.00}), so totals can be added up in the spreadsheet; whole numbers (days,
 * counts) as plain numbers. The first row of each sheet is bold and stays visible when scrolling.
 */
public final class XlsxWriter {

    /** A money amount in paise, written as rupees with two decimals. */
    public record Money(long paise) {
    }

    private record Sheet(String name, List<String> header, List<String> subHeader, List<List<Object>> rows, int[] widths) {
    }

    private final List<Sheet> sheets = new ArrayList<>();

    /**
     * Adds a sheet. Cells may be {@code String}, {@link Money}, {@code Integer}, {@code Long}, {@code BigDecimal} or
     * {@code null} (an empty cell). {@code widths} are column widths in characters.
     */
    public XlsxWriter sheet(String name, List<String> header, List<List<Object>> rows, int... widths) {
        sheets.add(new Sheet(safeSheetName(name), header, null, rows, widths));
        return this;
    }

    /**
     * A sheet with two header rows. A {@code null} in {@code header} continues the group started by the cell before
     * it, and those cells are merged (tasks above, their timings in {@code subHeader} below).
     */
    public XlsxWriter groupedSheet(String name, List<String> header, List<String> subHeader, List<List<Object>> rows, int... widths) {
        sheets.add(new Sheet(safeSheetName(name), header, subHeader, rows, widths));
        return this;
    }

    public byte[] toBytes() {
        if (sheets.isEmpty()) {
            throw new IllegalStateException("A workbook needs at least one sheet.");
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out, StandardCharsets.UTF_8)) {
            put(zip, "[Content_Types].xml", contentTypes());
            put(zip, "_rels/.rels", """
                    <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                    <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">\
                    <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>\
                    </Relationships>""");
            put(zip, "xl/workbook.xml", workbook());
            put(zip, "xl/_rels/workbook.xml.rels", workbookRels());
            put(zip, "xl/styles.xml", STYLES);
            for (int i = 0; i < sheets.size(); i++) {
                put(zip, "xl/worksheets/sheet" + (i + 1) + ".xml", sheetXml(sheets.get(i)));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return out.toByteArray();
    }

    // Style 0: normal. 1: money "0.00" (built-in format 2). 2: bold header. 3: whole number (built-in format 1).
    private static final String STYLES = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">\
            <fonts count="2"><font><sz val="11"/><name val="Calibri"/></font><font><b/><sz val="11"/><name val="Calibri"/></font></fonts>\
            <fills count="2"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill></fills>\
            <borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders>\
            <cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>\
            <cellXfs count="4">\
            <xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>\
            <xf numFmtId="2" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/>\
            <xf numFmtId="0" fontId="1" fillId="0" borderId="0" xfId="0" applyFont="1"/>\
            <xf numFmtId="1" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/>\
            </cellXfs>\
            <cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles>\
            </styleSheet>""";

    private String contentTypes() {
        StringBuilder x = new StringBuilder("""
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">\
                <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>\
                <Default Extension="xml" ContentType="application/xml"/>\
                <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>\
                <Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>""");
        for (int i = 1; i <= sheets.size(); i++) {
            x.append("<Override PartName=\"/xl/worksheets/sheet").append(i)
                    .append(".xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>");
        }
        return x.append("</Types>").toString();
    }

    private String workbook() {
        StringBuilder x = new StringBuilder("""
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" \
                xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets>""");
        for (int i = 0; i < sheets.size(); i++) {
            x.append("<sheet name=\"").append(escape(sheets.get(i).name())).append("\" sheetId=\"").append(i + 1)
                    .append("\" r:id=\"rId").append(i + 1).append("\"/>");
        }
        return x.append("</sheets></workbook>").toString();
    }

    private String workbookRels() {
        StringBuilder x = new StringBuilder("""
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""");
        for (int i = 1; i <= sheets.size(); i++) {
            x.append("<Relationship Id=\"rId").append(i)
                    .append("\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet")
                    .append(i).append(".xml\"/>");
        }
        int styles = sheets.size() + 1;
        x.append("<Relationship Id=\"rId").append(styles)
                .append("\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>");
        return x.append("</Relationships>").toString();
    }

    private static String sheetXml(Sheet sheet) {
        StringBuilder x = new StringBuilder("""
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">\
                <sheetViews><sheetView workbookViewId="0"><pane ySplit="HEADROWS" topLeftCell="AHEADTOP" activePane="bottomLeft" state="frozen"/></sheetView></sheetViews>""".replace("HEADROWS", sheet.subHeader() == null ? "1" : "2").replace("AHEADTOP", sheet.subHeader() == null ? "A2" : "A3"));
        if (sheet.widths().length > 0) {
            x.append("<cols>");
            for (int c = 0; c < sheet.widths().length; c++) {
                x.append("<col min=\"").append(c + 1).append("\" max=\"").append(c + 1).append("\" width=\"")
                        .append(sheet.widths()[c]).append("\" customWidth=\"1\"/>");
            }
            x.append("</cols>");
        }
        x.append("<sheetData>");
        List<Object> header = new ArrayList<>(sheet.header());
        row(x, 1, header, true);
        int r = 2;
        if (sheet.subHeader() != null) {
            row(x, r++, new ArrayList<>(sheet.subHeader()), true);
        }
        for (List<Object> row : sheet.rows()) {
            row(x, r++, row, false);
        }
        x.append("</sheetData>");
        if (sheet.subHeader() != null) {
            List<String> merges = new ArrayList<>();
            for (int c = 0; c < header.size(); c++) {
                if (header.get(c) == null) {
                    continue;
                }
                int end = c;
                while (end + 1 < header.size() && header.get(end + 1) == null) {
                    end++;
                }
                if (end > c) {
                    merges.add(column(c) + "1:" + column(end) + "1");
                }
            }
            if (!merges.isEmpty()) {
                x.append("<mergeCells count=\"").append(merges.size()).append("\">");
                merges.forEach(m -> x.append("<mergeCell ref=\"").append(m).append("\"/>"));
                x.append("</mergeCells>");
            }
        }
        return x.append("</worksheet>").toString();
    }

    private static void row(StringBuilder x, int number, List<Object> cells, boolean header) {
        x.append("<row r=\"").append(number).append("\">");
        for (int c = 0; c < cells.size(); c++) {
            Object value = cells.get(c);
            if (value == null) {
                continue;
            }
            String ref = column(c) + number;
            switch (value) {
                case Money m -> x.append("<c r=\"").append(ref).append("\" s=\"1\"><v>")
                        .append(BigDecimal.valueOf(m.paise(), 2).toPlainString()).append("</v></c>");
                case Integer i -> x.append("<c r=\"").append(ref).append("\" s=\"3\"><v>").append(i).append("</v></c>");
                case Long l -> x.append("<c r=\"").append(ref).append("\" s=\"3\"><v>").append(l).append("</v></c>");
                case BigDecimal d -> x.append("<c r=\"").append(ref).append("\"><v>").append(d.toPlainString()).append("</v></c>");
                default -> x.append("<c r=\"").append(ref).append("\" t=\"inlineStr\"").append(header ? " s=\"2\"" : "")
                        .append("><is><t xml:space=\"preserve\">").append(escape(value.toString())).append("</t></is></c>");
            }
        }
        x.append("</row>");
    }

    /** 0 to A, 25 to Z, 26 to AA. */
    static String column(int index) {
        StringBuilder name = new StringBuilder();
        int n = index + 1;
        while (n > 0) {
            int rem = (n - 1) % 26;
            name.insert(0, (char) ('A' + rem));
            n = (n - 1) / 26;
        }
        return name.toString();
    }

    /** XML text: the five special characters escaped, and characters XML does not allow dropped. */
    static String escape(String text) {
        StringBuilder out = new StringBuilder(text.length());
        text.codePoints().forEach(cp -> {
            switch (cp) {
                case '&' -> out.append("&amp;");
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '"' -> out.append("&quot;");
                case '\'' -> out.append("&apos;");
                default -> {
                    boolean allowed = cp == 0x9 || cp == 0xA || cp == 0xD || (cp >= 0x20 && cp <= 0xD7FF)
                            || (cp >= 0xE000 && cp <= 0xFFFD) || (cp >= 0x10000 && cp <= 0x10FFFF);
                    if (allowed) {
                        out.appendCodePoint(cp);
                    }
                }
            }
        });
        return out.toString();
    }

    /** Excel sheet names: at most 31 characters, none of : \ / ? * [ ]. */
    static String safeSheetName(String name) {
        String clean = name.replaceAll("[:\\\\/?*\\[\\]]", " ").strip();
        if (clean.isEmpty()) {
            clean = "Sheet";
        }
        return clean.length() > 31 ? clean.substring(0, 31) : clean;
    }

    private static void put(ZipOutputStream zip, String name, String content) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(content.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }
}
