package com.taxonomy.reporting.render.document;

import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/** Share exact, substantial evidence text within one Word report, including its printed reference. */
public final class WordEvidenceTexts {
    private final Map<String, XWPFRun> firstUse = new HashMap<>();
    private final Map<String, String> references = new HashMap<>();
    private final Map<String, XWPFParagraph> bookmarks = new LinkedHashMap<>();

    XWPFParagraph detail(WordDocumentWriter writer, String detail) {
        int separator = detail.indexOf(": ");
        if (separator < 0) return writer.paragraph(detail);
        var paragraph = writer.paragraph(detail.substring(0, separator + 2));
        append(writer, paragraph, detail.substring(separator + 2));
        return paragraph;
    }

    void append(WordDocumentWriter writer, XWPFParagraph paragraph, String value) {
        // Short labels and states are easier to read in place than through a reference.
        var first = firstUse.get(value);
        if (first == null) {
            var run = text(paragraph, value);
            if (value.length() >= 60) firstUse.put(value, run);
            return;
        }
        String reference = references.computeIfAbsent(value, ignored -> {
            String id = "T" + (references.size() + 1);
            bookmarks.put("evidence_text_" + id, (XWPFParagraph) first.getParent());
            first.setText(" [" + id + "]");
            return id;
        });
        writer.appendLink(paragraph, "evidence_text_" + reference, reference, 10);
    }

    static XWPFRun text(XWPFParagraph paragraph, String value) {
        var run = paragraph.createRun();
        run.setFontSize(10);
        WordDocumentWriter.writeLines(run, value);
        return run;
    }

    void complete(WordDocumentWriter writer) {
        writer.bookmarks(bookmarks);
    }
}
