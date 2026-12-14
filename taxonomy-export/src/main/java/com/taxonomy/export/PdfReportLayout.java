package com.taxonomy.export;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageFitDestination;
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline;
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem;

import java.awt.Color;
import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Flowing A4 text with measured glyphs, grouped headings and deferred physical page numbers. */
final class PdfReportLayout implements AutoCloseable {
    static final float LEFT = 49, RIGHT = PDRectangle.A4.getWidth() - LEFT, WIDTH = RIGHT - LEFT;
    private static final float TOP = PDRectangle.A4.getHeight() - 64, BOTTOM = 64;
    private final Color background, ink, muted, accent;
    private static final Color RULE = new Color(196, 209, 209);
    final PDDocument document;
    private final PDFont regular, bold;
    private final DiagramLanguage language;
    private final String reference;
    private final PDDocumentOutline outline = new PDDocumentOutline();
    private PDPage page;
    private PDPageContentStream stream;
    private float y;
    private record Measure(String value, PDFont font, float size, float width) {}
    // Measured groups usually print immediately. Consume their line plans instead of wrapping twice.
    private final Map<Measure, List<String>> pendingLines = new HashMap<>();
    private record Section(String title, boolean fresh, float minimumRoom) {}
    private Section nextSection;
    private PDPage sectionPage;
    private String runningSection;
    private String continued;

    PdfReportLayout(PDDocument doc, PDFont regular, PDFont bold, DiagramLanguage language, String reference, ExportTheme theme) {
        background = Color.decode(theme.canvasBackground());
        ink = Color.decode(theme.canvasText("#1b2d36"));
        muted = Color.decode(theme.canvasText("#425560"));
        accent = Color.decode(theme.canvasText("#116264"));
        this.document = doc;
        this.regular = regular;
        this.bold = bold;
        this.language = language;
        this.reference = reference;
        doc.getDocumentCatalog().setDocumentOutline(outline);
    }

    void newPage() throws IOException {
        close();
        page = new PDPage(PDRectangle.A4);
        document.addPage(page);
        stream = new PDPageContentStream(document, page);
        stream.setNonStrokingColor(background);
        stream.addRect(0, 0, PDRectangle.A4.getWidth(), PDRectangle.A4.getHeight());
        stream.fill();
        label(LEFT, TOP + 28, "Taxonomy", bold, 9.2f, accent);
        if (reference != null && !reference.isBlank()) {
            String head = PdfDiagramText.wrap(reference, regular, 9.2f, WIDTH - 125, 1).getFirst();
            label(RIGHT - PdfDiagramText.width(regular, 9.2f, head), TOP + 28, head, regular, 9.2f, muted);
        }
        line(LEFT, TOP + 17, RIGHT, TOP + 17, RULE, .7f);
        y = TOP;
        if (continued != null) {
            for (String part : continuationHeading(continued, 2)) {
                label(LEFT, y - 10, part, bold, 10, muted);
                y -= 14;
            }
            y -= 5;
        } else if (runningSection != null) {
            label(LEFT, y - 10, continuationHeading(runningSection, 1).getFirst(), bold, 10, accent);
            y -= 23;
        }
    }

    private List<String> continuationHeading(String title, int lineLimit) throws IOException {
        String marker = language.text("(continued)", "(Fortsetzung)");
        String suffix = " " + marker;
        var lines = PdfDiagramText.wrap(title + suffix, bold, 10, WIDTH, lineLimit);
        if (lines.getLast().endsWith(marker)) return lines;
        // Only the running label may be abbreviated. Keep its leading identifier and the continuation marker.
        var fitted = new java.util.ArrayList<>(PdfDiagramText.wrap(title, bold, 10,
                WIDTH - PdfDiagramText.width(bold, 10, suffix), lineLimit));
        fitted.set(fitted.size() - 1, fitted.getLast() + suffix);
        return fitted;
    }

    void space(float height) { y -= height; }
    float remaining() { return stream == null ? 0 : y - BOTTOM; }
    float y() { return y; }
    PDPage page() { return page; }
    PDPageContentStream stream() { return stream; }

    void ensure(float amount) throws IOException {
        if (nextSection != null) {
            // The first content block supplies its real keep-together height before we paint the heading.
            var section = nextSection;
            nextSection = null;
            float heading = 9 + 24 * measure(section.title(), bold, 18, WIDTH).size() + 7;
            if (section.fresh() || stream == null || remaining() < Math.max(section.minimumRoom(), heading + amount))
                newPage();
            if (!section.fresh()) space(9);
            sectionPage = page;
            bookmark(section.title());
            wrapped(section.title(), bold, 18, 24, ink, LEFT, WIDTH);
            runningSection = section.title();
            space(7);
        }
        if (stream == null || remaining() < amount) newPage();
    }

    private List<String> measure(String value, PDFont font, float size, float width) throws IOException {
        var key = new Measure(value, font, size, width);
        var lines = pendingLines.get(key);
        if (lines == null) {
            lines = PdfDiagramText.wrapParagraphs(value, font, size, width);
            pendingLines.put(key, lines);
        }
        return lines;
    }
    private List<String> takeLines(String value, PDFont font, float size, float width) throws IOException {
        var planned = pendingLines.remove(new Measure(value, font, size, width));
        return planned == null ? PdfDiagramText.wrapParagraphs(value, font, size, width) : planned;
    }

    void primary(String value) throws IOException { wrapped(value, bold, 26, 33, ink, LEFT, WIDTH); space(5); }

    void eyebrow(String value) throws IOException { wrapped(value, bold, 10, 15, accent, LEFT, WIDTH); space(3); }

    private void section(Section section) throws IOException {
        if (nextSection != null) ensure(0);
        continued = null;
        runningSection = null;
        nextSection = section;
    }

    void section(String title, boolean fresh) throws IOException { section(new Section(title, fresh, 86)); }

    void section(String title, float minimumRoom) throws IOException { section(new Section(title, false, minimumRoom)); }

    PDPage sectionPage() { return sectionPage; }

    record PrintedLine(PDPage page, int pageNumber, float x, float top, float size, PDFont font, String text) {
        float width(String value) throws IOException { return PdfDiagramText.width(font, size, value); }
    }
    @FunctionalInterface
    interface LineAction { void accept(PrintedLine line) throws IOException; }

    void entry(String title, String identifier, LineAction action) throws IOException {
        entry(title, identifier, 0, action);
    }

    void entry(String title, String identifier, float groupRoom, LineAction action) throws IOException {
        continued = null;
        int titleLines = measure(title, bold, 13.2f, WIDTH).size();
        ensure(Math.max(groupRoom, Math.min(165, 57 + titleLines * 18)));
        line(LEFT, y - 2, RIGHT, y - 2, RULE, .55f);
        space(11);
        wrapped(title, bold, 13.2f, 18, ink, LEFT, WIDTH, action);
        continued = identifier;
    }

    void finishEntry() { continued = null; space(9); }

    void body(String value) throws IOException { paragraph(value, false); }
    void body(String value, LineAction action) throws IOException {
        wrapped(value, regular, 10.5f, 15.5f, ink, LEFT, WIDTH, action);
        space(6);
    }

    void caption(String value) throws IOException { caption(value, null); }

    void caption(String value, LineAction action) throws IOException {
        if (value == null || value.isBlank()) return;
        wrapped(value, regular, 9.4f, 14, muted, LEFT, WIDTH, action);
        space(3);
    }
    void field(String name, String value) throws IOException {
        if (value == null || value.isBlank()) return;
        ensure(32);
        wrapped(name, bold, 9.4f, 13.8f, accent, LEFT, WIDTH);
        paragraph(value, false);
    }
    float itemHeight(PdfSnapshotEvidence.Item item) throws IOException {
        float label = item.label() == null || item.label().isBlank() ? 0
                : 13.8f * measure(item.label(), bold, 9.4f, WIDTH).size();
        return label + 15.5f * measure(item.text(), regular, 10.5f,
                WIDTH - (item.quotation() ? 13 : 0)).size() + 6;
    }
    float captionHeight(String value) throws IOException {
        return 14 * measure(value, regular, 9.4f, WIDTH).size() + 3;
    }
    void item(PdfSnapshotEvidence.Item item) throws IOException {
        if (item.text() == null || item.text().isBlank()) return;
        if (item.label() != null && !item.label().isBlank()) {
            int bodyLines = measure(item.text(), regular, 10.5f, WIDTH - (item.quotation() ? 13 : 0)).size();
            ensure(17 + Math.min(bodyLines, 6) * 15.5f);
            wrapped(item.label(), bold, 9.4f, 13.8f, accent, LEFT, WIDTH);
        }
        paragraph(item.text(), item.quotation());
    }
    float pairHeight(String name, String value) throws IOException {
        if (value == null || value.isBlank()) return 0;
        return 4 + 15 * Math.max(measure(name, bold, 9.5f, 134).size(),
                measure(value, regular, 10, WIDTH - 146).size());
    }
    void paired(String name, String value) throws IOException {
        if (value == null || value.isBlank()) return;
        float column = 146;
        var key = takeLines(name, bold, 9.5f, column - 12);
        var vals = takeLines(value, regular, 10, WIDTH - column);
        int count = Math.max(key.size(), vals.size());
        ensure(Math.min(count, 2) * 15 + 4);
        for (int i = 0; i < count; i++) {
            ensure(15);
            if (i < key.size()) label(LEFT, y - 10, key.get(i), bold, 9.5f, muted);
            if (i < vals.size() && !vals.get(i).isBlank()) label(LEFT + column, y - 10, vals.get(i), regular, 10, ink);
            space(15);
        }
        space(4);
    }

    private void paragraph(String value, boolean quote) throws IOException {
        if (value == null || value.isBlank()) return;
        float start = quote ? LEFT + 13 : LEFT;
        wrapped(value, regular, 10.5f, 15.5f, ink, start, RIGHT - start);
        space(6);
    }

    private void wrapped(String value, PDFont font, float size, float leading, Color color,
                         float x, float width) throws IOException {
        wrapped(value, font, size, leading, color, x, width, null);
    }

    private void wrapped(String value, PDFont font, float size, float leading, Color color,
                         float x, float width, LineAction action) throws IOException {
        List<String> lines = takeLines(value, font, size, width);
        int i = 0;
        while (i < lines.size()) {
            int left = lines.size() - i;
            ensure((left == 3 ? 3 : Math.min(left, 2)) * leading);
            int count = Math.min(left, (int)(remaining() / leading));
            if (left - count == 1 && count >= 3) count--;
            if (x > LEFT) line(LEFT + 2, y - 1, LEFT + 2, y - count * leading + 2, RULE, 1.8f);
            for (int last = i + count; i < last; i++) {
                String text = lines.get(i);
                if (!text.isBlank()) {
                    label(x, y - size, text, font, size, color);
                    if (action != null) action.accept(new PrintedLine(page, document.getNumberOfPages(), x, y, size, font, text));
                }
                space(leading);
            }
        }
    }
    void underline(float start, float end, PrintedLine text) throws IOException {
        float baseline = text.top() - text.size() - 1.8f;
        line(start, baseline, end, baseline, accent, .55f);
    }

    PDFont regularFont() { return regular; }

    private void bookmark(String name) {
        var dest = new PDPageFitDestination();
        dest.setPage(page);
        var item = new PDOutlineItem();
        item.setTitle(name);
        item.setDestination(dest);
        outline.addLast(item);
    }
    private void line(float x, float ya, float x2, float y2, Color color, float weight) throws IOException {
        stream.setStrokingColor(color);
        stream.setLineWidth(weight);
        stream.moveTo(x, ya); stream.lineTo(x2, y2); stream.stroke();
    }
    private void label(float x, float baseline, String value, PDFont font, float size, Color color) throws IOException {
        if (value == null || value.isBlank()) return;
        stream.beginText(); stream.setNonStrokingColor(color); stream.setFont(font, size);
        stream.newLineAtOffset(x, baseline);
        stream.showText(PdfDiagramText.printable(value, font));
        stream.endText();
    }
    void numberPages() throws IOException {
        close();
        int number = 0, total = document.getNumberOfPages();
        for (PDPage sheet : document.getPages()) {
            stream = new PDPageContentStream(document, sheet, PDPageContentStream.AppendMode.APPEND, true, true);
            float end = sheet.getMediaBox().getWidth() - LEFT;
            line(LEFT, 49, end, 49, RULE, .55f);
            String folio = language.text("Page ", "Seite ") + (++number) + language.text(" of ", " von ") + total;
            label(LEFT, 34, language.text("Architecture report", "Architekturbericht"), regular, 9.2f, muted);
            label(end - PdfDiagramText.width(regular, 9.2f, folio), 34, folio, regular, 9.2f, muted);
            close();
        }
    }
    @Override public void close() throws IOException {
        if (stream != null) { stream.close(); stream = null; }
    }
}
