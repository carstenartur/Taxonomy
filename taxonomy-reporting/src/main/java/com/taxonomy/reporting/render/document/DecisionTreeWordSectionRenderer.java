package com.taxonomy.reporting.render.document;

import com.taxonomy.reporting.api.document.DecisionTreeOverview;

import com.taxonomy.reporting.render.decision.DecisionReportLabels;

import org.apache.poi.xwpf.usermodel.XWPFDocument;

import java.util.List;

public final class DecisionTreeWordSectionRenderer {
    public void write(XWPFDocument document, DecisionTreeOverview tree, String language) {
        write(document, tree, language, true);
    }
    public void write(XWPFDocument document, DecisionTreeOverview tree, String language, boolean chapterLinks) {
        write(document, tree, language, chapterLinks, false);
    }
    public void write(XWPFDocument document, DecisionTreeOverview tree, String language, boolean chapterLinks, boolean reasonLinks) {
        write(document, tree, language, chapterLinks, reasonLinks ? tree.rows().stream().map(DecisionTreeOverview.DecisionTreeRow::code)
                .collect(java.util.stream.Collectors.toSet()) : java.util.Set.of());
    }
    public void write(XWPFDocument document, DecisionTreeOverview tree, String language, boolean chapterLinks, java.util.Set<String> reasonCodes) {
        write(document, tree, new DecisionReportLabels(language), chapterLinks, reasonCodes);
    }

    public void write(XWPFDocument document, DecisionTreeOverview tree, DecisionReportLabels labels,
                      boolean chapterLinks, java.util.Set<String> reasonCodes) {
        var writer = new WordDocumentWriter(document, labels);
        writer.heading(labels.treeOverview(), 1, "decision_tree");
        writer.caption(labels.treeOverview(), false);
        var table =
                writer.table(
                        List.of(
                                labels.node(),
                                labels.score(),
                                labels.disposition(),
                                labels.chapter()),
                        List.of());
        for (var entry : tree.rows()) {
            var row = table.createRow();
            row.setCantSplitRow(true);
            var p = row.getCell(0).getParagraphs().getFirst();
            if (entry.depth() == 0) writer.bookmark(p, com.taxonomy.reporting.render.decision.DecisionNodeEvidence.rootBookmark(entry.code()));
            if (reasonCodes.contains(entry.code())) writer.link(row.getCell(3).getParagraphs().getFirst(),
                    com.taxonomy.reporting.render.decision.DecisionNodeEvidence.reasonBookmark(entry.code()), entry.code() + " · " + labels.rationale());
            p.setIndentationLeft(Math.min(entry.depth(), 12) * 100);
            var run = p.createRun();
            run.setFontSize(9);
            run.setText(
                    entry.code()
                            + " · "
                            + entry.title()
                            + (entry.depth() > 12
                                    ? " (" + labels.depth() + " " + entry.depth() + ")"
                                    : ""));
            if (entry.responsibility() != null) {
                var mark = p.createRun();
                mark.addBreak();
                mark.setColor(entry.responsibility().color().substring(1));
                mark.setText("■ ");
                p.createRun().setText(labels.responsibility() + ": " + entry.responsibility().name());
            }
            writer.cell(
                    row.getCell(1),
                    entry.score() == null ? labels.notEvaluated() : entry.score() + "%");
            writer.cell(
                    row.getCell(2),
                    switch (entry.disposition()) {
                        case CONTINUED -> labels.continued();
                        case LEAF_CANDIDATE -> labels.leafCandidate();
                        case REJECTED -> labels.rejected();
                        case NOT_EVALUATED -> labels.notEvaluated();
                    });
            if (chapterLinks && entry.bookmark() != null)
                writer.link(
                        row.getCell(3).getParagraphs().getFirst(),
                        entry.bookmark(),
                        labels.chapter() + " " + entry.chapterNumber());
        }
        writer.columnWidths(table, 41, 17, 22, 20);
        for (String code : tree.warnings()) writer.paragraph(labels.orphanWarning() + ": " + code);
    }
}
