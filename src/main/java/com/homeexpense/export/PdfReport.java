package com.homeexpense.export;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.openpdf.text.Document;
import org.openpdf.text.Element;
import org.openpdf.text.Font;
import org.openpdf.text.PageSize;
import org.openpdf.text.Paragraph;
import org.openpdf.text.Phrase;
import org.openpdf.text.Rectangle;
import org.openpdf.text.pdf.BaseFont;
import org.openpdf.text.pdf.PdfPCell;
import org.openpdf.text.pdf.PdfPTable;
import org.openpdf.text.pdf.PdfWriter;

/**
 * A simple printable report as a PDF: a title, a few lines of text, tables and closing lines, in the app's colours.
 *
 * <p>The DejaVu Sans font is embedded (licence in {@code fonts/LICENSE-DejaVu.txt}) because the standard PDF fonts
 * have no rupee sign; amounts are shown exactly as on the screens, for example ₹115.38.
 */
public final class PdfReport {

    private static final Color INK = new Color(0x2E, 0x3A, 0x2F);
    private static final Color MUTED = new Color(0x6d, 0x6a, 0x60);
    private static final Color LINE = new Color(0xe7, 0xe0, 0xd2);
    private static final Color HEAD_BG = new Color(0xf1, 0xee, 0xe4);

    private static volatile byte[] regularFont;
    private static volatile byte[] boldFont;

    /** One table: header, rows, which columns are right-aligned (numbers) and the relative column widths. */
    public record Table(List<String> header, List<List<String>> rows, Set<Integer> rightAligned, float[] widths, List<String> totalRow) {
    }

    private sealed interface Part permits Text, TableBlock, GridBlock {
    }

    private record Text(String text, boolean bold, boolean muted, float size) implements Part {
    }

    private record TableBlock(Table table) implements Part {
    }

    /** Days down the side; group heads (tasks) above, with their sub heads (timings) below. */
    public record Grid(List<String> groups, List<Integer> spans, List<String> subHeads, List<List<String>> rows) {
    }

    private record GridBlock(Grid grid) implements Part {
    }

    private final String title;
    private final boolean landscape;
    private final List<Part> parts = new ArrayList<>();

    public PdfReport(String title, boolean landscape) {
        this.title = title;
        this.landscape = landscape;
    }

    public PdfReport line(String text) {
        parts.add(new Text(text, false, false, 10.5f));
        return this;
    }

    public PdfReport muted(String text) {
        parts.add(new Text(text, false, true, 9.5f));
        return this;
    }

    public PdfReport heading(String text) {
        parts.add(new Text(text, true, false, 12.5f));
        return this;
    }

    public PdfReport strong(String text) {
        parts.add(new Text(text, true, false, 11.5f));
        return this;
    }

    public PdfReport table(Table table) {
        parts.add(new TableBlock(table));
        return this;
    }

    public PdfReport grid(Grid grid) {
        parts.add(new GridBlock(grid));
        return this;
    }

    public byte[] toBytes() {
        try {
            BaseFont regular = font("DejaVuSans.ttf", true);
            BaseFont bold = font("DejaVuSans-Bold.ttf", false);
            Rectangle size = landscape ? PageSize.A4.rotate() : PageSize.A4;
            Document document = new Document(size, 36, 36, 40, 40);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            PdfWriter.getInstance(document, out);
            document.addTitle(title);
            document.addCreator("Home Expense Manager");
            document.open();
            Paragraph heading = new Paragraph(title, new Font(bold, 17, Font.NORMAL, INK));
            heading.setSpacingAfter(6);
            document.add(heading);
            for (Part part : parts) {
                switch (part) {
                    case Text t -> {
                        Paragraph p = new Paragraph(t.text(), new Font(t.bold() ? bold : regular, t.size(), Font.NORMAL, t.muted() ? MUTED : INK));
                        p.setSpacingBefore(t.bold() ? 8 : 2);
                        p.setSpacingAfter(2);
                        document.add(p);
                    }
                    case TableBlock b -> document.add(table(b.table(), regular, bold));
                    case GridBlock g -> document.add(grid(g.grid(), regular, bold));
                }
            }
            document.close();
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static PdfPTable table(Table t, BaseFont regular, BaseFont bold) {
        PdfPTable table = new PdfPTable(t.header().size());
        table.setWidthPercentage(100);
        if (t.widths() != null) {
            table.setWidths(t.widths());
        }
        table.setSpacingBefore(6);
        table.setSpacingAfter(6);
        table.setHeaderRows(1);
        Font headFont = new Font(bold, 9, Font.NORMAL, INK);
        Font cellFont = new Font(regular, 9, Font.NORMAL, INK);
        Font totalFont = new Font(bold, 9, Font.NORMAL, INK);
        for (int c = 0; c < t.header().size(); c++) {
            PdfPCell cell = cell(t.header().get(c), headFont, t.rightAligned().contains(c));
            cell.setBackgroundColor(HEAD_BG);
            table.addCell(cell);
        }
        for (List<String> row : t.rows()) {
            for (int c = 0; c < t.header().size(); c++) {
                table.addCell(cell(c < row.size() ? row.get(c) : "", cellFont, t.rightAligned().contains(c)));
            }
        }
        if (t.totalRow() != null) {
            for (int c = 0; c < t.header().size(); c++) {
                PdfPCell cell = cell(c < t.totalRow().size() ? t.totalRow().get(c) : "", totalFont, t.rightAligned().contains(c));
                cell.setBorderWidthTop(1.2f);
                table.addCell(cell);
            }
        }
        return table;
    }

    private static PdfPTable grid(Grid g, BaseFont regular, BaseFont bold) {
        int columns = g.subHeads().size() + 1;
        PdfPTable table = new PdfPTable(columns);
        table.setWidthPercentage(100);
        table.setSpacingBefore(6);
        table.setSpacingAfter(6);
        table.setHeaderRows(2);
        Font headFont = new Font(bold, 9, Font.NORMAL, INK);
        Font cellFont = new Font(regular, 10, Font.NORMAL, INK);
        PdfPCell date = cell("Date", headFont, false);
        date.setRowspan(2);
        date.setBackgroundColor(HEAD_BG);
        table.addCell(date);
        for (int i = 0; i < g.groups().size(); i++) {
            PdfPCell cell = cell(g.groups().get(i), headFont, false);
            cell.setColspan(g.spans().get(i));
            cell.setHorizontalAlignment(Element.ALIGN_CENTER);
            cell.setBackgroundColor(HEAD_BG);
            table.addCell(cell);
        }
        for (String sub : g.subHeads()) {
            PdfPCell cell = cell(sub, headFont, false);
            cell.setHorizontalAlignment(Element.ALIGN_CENTER);
            cell.setBackgroundColor(HEAD_BG);
            table.addCell(cell);
        }
        for (List<String> row : g.rows()) {
            for (int c = 0; c < columns; c++) {
                PdfPCell cell = cell(c < row.size() ? row.get(c) : "", cellFont, false);
                if (c > 0) {
                    cell.setHorizontalAlignment(Element.ALIGN_CENTER);
                }
                table.addCell(cell);
            }
        }
        return table;
    }

    private static PdfPCell cell(String text, Font font, boolean right) {
        PdfPCell cell = new PdfPCell(new Phrase(text == null ? "" : text, font));
        cell.setBorder(Rectangle.BOTTOM);
        cell.setBorderColor(LINE);
        cell.setPadding(4);
        cell.setHorizontalAlignment(right ? Element.ALIGN_RIGHT : Element.ALIGN_LEFT);
        return cell;
    }

    private static BaseFont font(String file, boolean regular) throws IOException {
        byte[] bytes = regular ? regularFont : boldFont;
        if (bytes == null) {
            try (InputStream in = PdfReport.class.getResourceAsStream("/fonts/" + file)) {
                if (in == null) {
                    throw new IOException("The font " + file + " is missing from the program.");
                }
                bytes = in.readAllBytes();
            }
            if (regular) {
                regularFont = bytes;
            } else {
                boldFont = bytes;
            }
        }
        return BaseFont.createFont(file, BaseFont.IDENTITY_H, BaseFont.EMBEDDED, BaseFont.NOT_CACHED, bytes, null);
    }
}
