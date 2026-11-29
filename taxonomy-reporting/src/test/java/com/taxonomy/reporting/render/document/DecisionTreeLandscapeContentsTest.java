package com.taxonomy.reporting.render.document;

import com.taxonomy.reporting.api.document.DecisionTreeOverview;

import com.taxonomy.reporting.api.decision.DecisionRationaleReport;
import com.taxonomy.reporting.api.decision.DecisionReportOptions;
import com.taxonomy.reporting.api.decision.DecisionReportScope;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class DecisionTreeLandscapeContentsTest {
    @Test
    void additionalRootsOnlyAddSubheadingsToTheTreeSection() throws Exception {
        assertPanelHeadings(List.of(row(0, "CP"), row(1, "CP-1"), row(0, "BP"), row(1, "BP-1")));
    }

    @Test
    void continuationPagesDoNotExpandTheShortContents() throws Exception {
        var rows = new ArrayList<DecisionTreeOverview.DecisionTreeRow>();
        rows.add(row(0, "CP"));
        for (int i = 0; i < 200; i++) rows.add(row(1, "CP-" + i));
        assertPanelHeadings(rows);
    }

    @Test
    void shortAutoTreeKeepsTheCurrentSectionAndNodeLinks() throws Exception {
        var rows = List.of(row(0, "IP"), row(1, "IP-1000"));
        try (var document = new XWPFDocument()) {
            document.createParagraph().createRun().setText("Before");
            new DecisionTreeLandscapeSection().write(document, report(rows), true);
            document.createParagraph().createRun().setText("After");
            assertEquals(1, document.getAllPictures().size());
            String xml = document.getDocument().xmlText();
            assertFalse(xml.contains("landscape"));
            assertFalse(xml.contains("sectPr"));
            assertTrue(xml.contains("IP-1000 (parent: IP)"));
            assertTrue(xml.contains("decision_tree"));
        }
    }

    @Test
    void severalShortRootsFlowInPortraitWithAllThreeFiguresAndBookmarks() throws Exception {
        var rows = new ArrayList<DecisionTreeOverview.DecisionTreeRow>();
        for (String root : List.of("BP", "IP", "UA")) {
            rows.add(row(0, root));
            for (int child = 1; child <= (root.equals("IP") ? 3 : 2); child++) rows.add(row(1, root + "-" + child));
        }
        try (var doc = new XWPFDocument()) {
            new DecisionTreeLandscapeSection().write(doc, report(rows), true);
            String xml = doc.getDocument().xmlText();
            assertFalse(xml.contains("landscape"));
            assertFalse(xml.contains("sectPr"));
            assertEquals(3, doc.getAllPictures().size());
            for (var row : rows) assertTrue(xml.contains(row.code()), row.code());
            for (String root : List.of("BP", "IP", "UA"))
                assertTrue(xml.contains(com.taxonomy.reporting.render.decision.DecisionNodeEvidence.rootBookmark(root)));
        }
        rows.add(row(0, "CP"));
        for (int child = 0; child < 40; child++) rows.add(row(1, "CP-" + child));
        try (var doc = new XWPFDocument()) {
            new DecisionTreeLandscapeSection().write(doc, report(rows), true);
            String xml = doc.getDocument().xmlText();
            assertTrue(xml.contains("landscape"));
            assertTrue(xml.contains("CP-39 (parent: CP)"));
        }
    }

    @Test
    void autoKeepsShortGroupsTogetherOnEitherSideOfALargePaginatedRoot() throws Exception {
        var rows = new ArrayList<>(List.of(row(0, "A"), row(0, "B"), row(0, "L")));
        for (int child = 1; child <= 24; child++) rows.add(row(1, "L-" + child));
        rows.add(row(0, "C"));
        rows.add(row(0, "D"));
        try (var doc = new XWPFDocument()) {
            new DecisionTreeLandscapeSection().write(doc, report(rows), true);
            assertEquals(List.of("portrait A B", "landscape L", "landscape L", "portrait C D"), treeSections(doc));
            assertTrue(doc.getDocument().xmlText().contains("L-24 (parent: L)"));
        }
    }

    @Test
    void explicitPaperFormatsKeepSeparateRootsOnIndividualPages() throws Exception {
        var rows = List.of(row(0, "A"), row(0, "B"), row(0, "C"));
        for (var layout : List.of(DecisionReportOptions.TreeLayout.A4_LANDSCAPE,
                DecisionReportOptions.TreeLayout.A3_LANDSCAPE)) {
            try (var doc = new XWPFDocument()) {
                new DecisionTreeLandscapeSection().write(doc, report(rows, layout), false);
                assertEquals(List.of("landscape A", "landscape B", "landscape C"), treeSections(doc));
                var width = layout == DecisionReportOptions.TreeLayout.A4_LANDSCAPE ? "16838" : "23811";
                assertEquals(width, doc.getDocument().getBody().getSectPr().getPgSz().getW().toString());
            }
        }
    }

    private static List<String> treeSections(XWPFDocument doc) {
        var result = new ArrayList<String>();
        var roots = new ArrayList<String>();
        for (var p : doc.getParagraphs()) {
            for (var run : p.getRuns()) {
                for (var drawing : run.getCTR().getDrawingList()) {
                    var description = drawing.getInlineArray(0).getDocPr().getDescr();
                    roots.add(description.substring(0, description.indexOf(':')));
                }
            }
            var props = p.getCTP().getPPr();
            if (props != null && props.isSetSectPr()) {
                if (!roots.isEmpty()) result.add(props.getSectPr().getPgSz().getOrient() + " " + String.join(" ", roots));
                roots.clear();
            }
        }
        if (!roots.isEmpty()) result.add(doc.getDocument().getBody().getSectPr().getPgSz().getOrient()
                + " " + String.join(" ", roots));
        return result;
    }

    @Test
    void longWrappedLabelAndExplicitLandscapeKeepTheirPageSize() throws Exception {
        var rows = List.of(row(0, "IP"), new DecisionTreeOverview.DecisionTreeRow(1, "IP-1000",
                "Complete label ".repeat(90) + "END", null, DecisionRationaleReport.Disposition.NOT_EVALUATED, null, null));
        try (var doc = new XWPFDocument()) {
            new DecisionTreeLandscapeSection().write(doc, report(rows), false);
            assertTrue(doc.getDocument().xmlText().contains("landscape"));
        }
        try (var doc = new XWPFDocument()) {
            new DecisionTreeLandscapeSection().write(doc, report(List.of(row(0, "IP")),
                    DecisionReportOptions.TreeLayout.A3_LANDSCAPE), false);
            assertEquals("landscape", doc.getDocument().getBody().getSectPr().getPgSz().getOrient().toString());
            assertEquals(new java.math.BigInteger("23811"), doc.getDocument().getBody().getSectPr().getPgSz().getW());
        }
    }

    @Test
    void emptyTreeKeepsItsMainSectionHeading() throws Exception {
        try (var document = new XWPFDocument()) {
            new DecisionTreeLandscapeSection().write(document, report(List.of()), false);
            assertEquals(1L, document.getParagraphs().stream().filter(p -> "Heading1".equals(p.getStyle())).count());
        }
    }

    private static void assertPanelHeadings(List<DecisionTreeOverview.DecisionTreeRow> rows) throws Exception {
        try (var document = new XWPFDocument()) {
            new DecisionTreeLandscapeSection().write(document, report(rows), false);
            var headings = document.getParagraphs().stream()
                    .filter(p -> p.getStyle() != null && p.getStyle().startsWith("Heading")).toList();
            assertTrue(headings.size() > 1);
            assertEquals("Heading1", headings.getFirst().getStyle());
            assertEquals(1L, headings.stream().filter(p -> "Heading1".equals(p.getStyle())).count());
            for (var paragraph : headings.subList(1, headings.size())) assertEquals("Heading2", paragraph.getStyle());
            assertEquals(headings.size(), document.getAllPictures().size());
        }
    }

    private static DecisionTreeOverview.DecisionTreeRow row(int depth, String code) {
        return new DecisionTreeOverview.DecisionTreeRow(depth, code, code, 60d,
                DecisionRationaleReport.Disposition.LEAF_CANDIDATE, null, null);
    }

    private static DecisionRationaleReport report(List<DecisionTreeOverview.DecisionTreeRow> rows) {
        return report(rows, DecisionReportOptions.TreeLayout.AUTO);
    }

    private static DecisionRationaleReport report(List<DecisionTreeOverview.DecisionTreeRow> rows,
            DecisionReportOptions.TreeLayout layout) {
        var tree = new DecisionTreeOverview(rows, List.of());
        var options = new DecisionReportOptions(DecisionReportOptions.Profile.COMPACT, null,
                DecisionReportOptions.Contents.SHORT, layout, null);
        var scope = new DecisionReportScope(null, null, List.of(), Set.of(), Set.of(), tree, options, false, false);
        return new DecisionRationaleReport("Report", "en", "Requirement",
                DecisionRationaleReport.ReportStatus.DRAFT_INCOMPLETE, null, null,
                List.of(), List.of(), List.of(), List.of(), List.of(), null, java.util.Map.of(), null, scope);
    }
}
