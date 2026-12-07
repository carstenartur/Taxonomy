package com.taxonomy.export;

import org.apache.fontbox.ttf.TTFParser;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/** Measures the embedded glyphs and retains paragraph boundaries in inventory text. */
final class PdfDiagramText {
    private PdfDiagramText() { }

    static PDFont loadFont(PDDocument document, boolean bold) throws IOException {
        String resource = bold ? "/fonts/DejaVuSans-Bold.ttf" : "/fonts/DejaVuSans.ttf";
        try (var content = PdfDiagramText.class.getResourceAsStream(resource)) {
            if (content == null) throw new IOException("Missing embedded PDF font " + resource);
            var font = new TTFParser().parseEmbedded(content);
            document.registerTrueTypeFontForClosing(font);
            // PDF extraction must retain source code points such as separate f and i.
            font.setEnableGsub(false);
            return PDType0Font.load(document, font, true);
        }
    }

    static String printable(String value, PDFont font) throws IOException {
        String text = value == null || value.isBlank() ? "n/a"
                : value.replaceAll("\\R", " ").replace('\t', ' ').strip();
        try {
            font.encode(text);
            return text;
        } catch (IllegalArgumentException unsupported) {
            var result = new StringBuilder();
            for (int offset = 0; offset < text.length();) {
                int codePoint = text.codePointAt(offset);
                String glyph = Character.toString(codePoint);
                try {
                    font.encode(glyph);
                    result.append(glyph);
                } catch (IllegalArgumentException missing) {
                    // Leave a recoverable identity for text outside the embedded font's repertoire.
                    result.append(String.format(Locale.ROOT, "[U+%04X]", codePoint));
                }
                offset += Character.charCount(codePoint);
            }
            return result.toString();
        }
    }

    static float width(PDFont font, float size, String printable) throws IOException {
        return font.getStringWidth(printable) / 1000f * size;
    }

    static List<String> wrap(String value, PDFont font, float size, float maximum, int limit) throws IOException {
        if (!(maximum > 0) || !(size > 0) || limit < 1) throw new IllegalArgumentException("Invalid text bounds");
        String text = printable(value, font);
        if (width(font, size, text) <= maximum) return List.of(text);
        List<String> lines = new ArrayList<>();
        // PDFBox measures these text runs by summing glyph advances. Don't encode or copy the
        // shrinking remainder of a long catalogue paragraph for every line or binary-search probe.
        var advances = new HashMap<Integer, Float>();
        for (int start = 0; start < text.length();) {
            int end = fittingEnd(text, start, font, size, maximum, advances);
            if (end == text.length()) { lines.add(text.substring(start)); break; }
            if (lines.size() + 1 == limit) {
                float ellipsis = width(font, size, "...");
                if (ellipsis > maximum) throw new IllegalArgumentException("Box too narrow for readable text");
                end = fittingEnd(text, start, font, size, maximum - ellipsis, advances);
                lines.add(text.substring(start, end).stripTrailing() + "...");
                break;
            }
            if (end == start) throw new IllegalArgumentException("Box too narrow for readable text");
            for (int space = end; space > start; space--) {
                if (text.charAt(space) == ' ') { end = space; break; }
            }
            lines.add(text.substring(start, end).stripTrailing());
            start = end;
            while (start < text.length() && Character.isWhitespace(text.codePointAt(start)))
                start += Character.charCount(text.codePointAt(start));
        }
        return List.copyOf(lines);
    }

    static List<String> wrapParagraphs(String value, PDFont font, float size, float maximum) throws IOException {
        var lines = new ArrayList<String>();
        for (String paragraph : Objects.toString(value, "n/a").strip().split("\\R", -1)) {
            if (paragraph.isBlank()) lines.add("");
            else lines.addAll(wrap(paragraph, font, size, maximum, Integer.MAX_VALUE));
        }
        return lines;
    }

    private static int fittingEnd(String text, int start, PDFont font, float size, float maximum,
                                  Map<Integer, Float> advances) throws IOException {
        float total = 0;
        int i = start;
        while (i < text.length()) {
            int glyph = text.codePointAt(i);
            Float advance = advances.get(glyph);
            if (advance == null) {
                advance = font.getStringWidth(Character.toString(glyph));
                advances.put(glyph, advance);
            }
            total += advance;
            if (total / 1000f * size > maximum) break;
            i += Character.charCount(glyph);
        }
        return i;
    }
}
