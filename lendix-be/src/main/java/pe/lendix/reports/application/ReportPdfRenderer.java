package pe.lendix.reports.application;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.springframework.stereotype.Component;

/** Shared, deterministic PDF template for every Lendix export. */
@Component
public class ReportPdfRenderer {
    private static final PDRectangle PAGE = PDRectangle.A4;
    private static final float LEFT = 42;
    private static final float RIGHT = 553;
    private static final float TOP = 795;
    private static final float BOTTOM = 42;
    private static final Color INK = new Color(16, 43, 54);
    private static final Color BRAND = new Color(50, 121, 134);
    private static final Color BRAND_DARK = new Color(8, 39, 55);
    private static final Color PALE = new Color(238, 244, 243);
    private static final Color GRID = new Color(216, 229, 227);
    private static final Color MUTED = new Color(107, 128, 134);
    private static final PDFont REGULAR = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
    private static final PDFont BOLD = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
    private final DateTimeFormatter dateFormat = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    public byte[] render(String title, String subtitle, List<Section> sections) {
        try (var document = new PDDocument(); var output = new ByteArrayOutputStream()) {
            var page = new PageState(document, title, subtitle);
            page.header();
            for (var section : sections) {
                page.section(section);
            }
            page.close();
            document.save(output);
            return output.toByteArray();
        } catch (Exception exception) {
            throw new IllegalStateException("No se pudo generar el reporte", exception);
        }
    }

    public byte[] renderLines(String title, String subtitle, List<String> lines) {
        var rows = new ArrayList<List<String>>();
        for (var line : lines) rows.add(List.of(line));
        return render(title, subtitle, List.of(new Section("Detalle", List.of("Información"), rows)));
    }

    public record Section(String title, List<String> columns, List<List<String>> rows) {
        public Section {
            columns = List.copyOf(columns);
            rows = rows.stream().map(List::copyOf).toList();
        }
    }

    private final class PageState {
        private final PDDocument document;
        private final String title;
        private final String subtitle;
        private PDPage page;
        private PDPageContentStream stream;
        private float y;

        private PageState(PDDocument document, String title, String subtitle) {
            this.document = document;
            this.title = title;
            this.subtitle = subtitle;
        }

        private void newPage() throws Exception {
            if (stream != null) close();
            page = new PDPage(PAGE);
            document.addPage(page);
            stream = new PDPageContentStream(document, page);
            y = TOP;
        }

        private void header() throws Exception {
            newPage();
            stream.setNonStrokingColor(PALE);
            stream.addRect(0, 752, PAGE.getWidth(), 90);
            stream.fill();
            drawLogo(stream, LEFT, 779, 30);
            text(stream, BOLD, 20, INK, LEFT + 42, 798, "LENDIX");
            text(stream, REGULAR, 9, MUTED, LEFT + 42, 781, "Control financiero y cartera de préstamos");
            text(stream, REGULAR, 8, MUTED, RIGHT - 108, 798, "Fecha de emisión");
            text(stream, REGULAR, 9, INK, RIGHT - 108, 781, dateFormat.format(LocalDate.now()));
            stream.setStrokingColor(BRAND);
            stream.setLineWidth(1.4f);
            stream.moveTo(LEFT, 744);
            stream.lineTo(RIGHT, 744);
            stream.stroke();
            text(stream, BOLD, 16, INK, LEFT, 716, clean(title));
            if (subtitle != null && !subtitle.isBlank()) text(stream, REGULAR, 9, MUTED, LEFT, 698, clean(subtitle));
            y = 668;
        }

        private void section(Section section) throws Exception {
            var columns = section.columns();
            var widths = widths(columns.size());
            if (y < 110) newPage();
            text(stream, BOLD, 10, BRAND_DARK, LEFT, y, clean(section.title()));
            y -= 17;
            tableHeader(columns, widths);
            for (var row : section.rows()) {
                if (y < BOTTOM + 34) newPage();
                row(row, widths);
            }
            y -= 21;
        }

        private void tableHeader(List<String> columns, float[] widths) throws Exception {
            var height = 23;
            stream.setNonStrokingColor(BRAND_DARK);
            stream.addRect(LEFT, y - height + 5, RIGHT - LEFT, height);
            stream.fill();
            var x = LEFT + 6;
            for (int i = 0; i < columns.size(); i++) {
                text(stream, REGULAR, 8.5f, Color.WHITE, x, y - 9, clean(columns.get(i)));
                x += widths[i];
            }
            y -= height;
        }

        private void row(List<String> values, float[] widths) throws Exception {
            var height = 23;
            if (y < BOTTOM + height) newPage();
            if (((int) Math.round(y)) % 2 == 0) {
                stream.setNonStrokingColor(new Color(248, 251, 250));
                stream.addRect(LEFT, y - height + 5, RIGHT - LEFT, height);
                stream.fill();
            }
            stream.setStrokingColor(GRID);
            stream.setLineWidth(.55f);
            stream.moveTo(LEFT, y - height + 5);
            stream.lineTo(RIGHT, y - height + 5);
            stream.stroke();
            var x = LEFT + 6;
            for (int i = 0; i < widths.length; i++) {
                var value = i < values.size() ? clean(values.get(i)) : "";
                text(stream, REGULAR, 8.3f, INK, x, y - 9, fit(value, widths[i] - 12, REGULAR, 8.3f));
                x += widths[i];
            }
            y -= height;
        }

        private float[] widths(int count) {
            var result = new float[count];
            var width = (RIGHT - LEFT) / Math.max(1, count);
            for (int i = 0; i < count; i++) result[i] = width;
            return result;
        }

        private void close() throws Exception {
            footer();
            stream.close();
            stream = null;
        }

        private void footer() throws Exception {
            stream.setStrokingColor(GRID);
            stream.setLineWidth(.7f);
            stream.moveTo(LEFT, BOTTOM + 18);
            stream.lineTo(RIGHT, BOTTOM + 18);
            stream.stroke();
            int pageNumber = document.getNumberOfPages();
            text(stream, REGULAR, 7.5f, MUTED, LEFT, BOTTOM + 5, "Lendix · Reporte interno");
            text(stream, REGULAR, 7.5f, MUTED, RIGHT - 70, BOTTOM + 5, "Página " + pageNumber);
        }
    }

    private static void drawLogo(PDPageContentStream stream, float x, float y, float size) throws Exception {
        stream.setNonStrokingColor(BRAND);
        stream.addRect(x, y - size, size, size);
        stream.fill();
        stream.setNonStrokingColor(Color.WHITE);
        stream.setLineWidth(3.2f);
        stream.moveTo(x + size * .28f, y - size * .22f);
        stream.lineTo(x + size * .28f, y - size * .78f);
        stream.lineTo(x + size * .73f, y - size * .78f);
        stream.stroke();
    }

    private static void text(PDPageContentStream stream, PDFont font, float size, Color color, float x, float y, String value) throws Exception {
        stream.beginText();
        stream.setFont(font, size);
        stream.setNonStrokingColor(color);
        stream.newLineAtOffset(x, y);
        stream.showText(value == null ? "" : value);
        stream.endText();
    }

    private static String fit(String value, float width, PDFont font, float size) throws Exception {
        if (font.getStringWidth(value) / 1000f * size <= width) return value;
        var result = value;
        while (result.length() > 2 && font.getStringWidth(result + "...") / 1000f * size > width) result = result.substring(0, result.length() - 1);
        return result + "...";
    }

    private static String clean(String value) {
        return String.valueOf(value == null ? "" : value).replaceAll("[^\\x20-\\x7E]", " ").trim();
    }
}
