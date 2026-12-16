package com.taxonomy.reporting.render.decision;

import com.taxonomy.reporting.api.decision.DecisionRationaleReport;
import com.taxonomy.reporting.api.decision.DecisionRationaleReport.ChildDecision;
import com.taxonomy.reporting.api.decision.DecisionRationaleReport.DecisionChapter;
import com.taxonomy.reporting.api.decision.DecisionRationaleReport.Disposition;
import com.taxonomy.reporting.api.decision.DecisionRationaleReport.ReasonSource;
import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class DecisionRationaleCatalogueTextTest {
    // Imported catalogue entries include paired three/two-apostrophe delimiters.
    private static final String DESCRIPTION = """
            Katalogeinleitung.
            Fortgesetzter Satz.

            * '''Business Support Services'' -- Kontext.
            ** ''Plattform'' -- Unterpunkt.
            * '''Infrastructure Services''' -- weiterer Punkt.
            """;
    private static final String REQUIREMENT = "Originalanforderung: ''wörtliches Zitat'' und a * b bleiben erhalten.";
    private static final String REASON = "Gespeicherte KI-Begründung: ''unverändert'' und 2 * 3.";

    @Test
    void catalogueListsAndEmphasisBecomeNativeWordParagraphsAndRuns() throws Exception {
        var report = report(DESCRIPTION);
        byte[] bytes = new DecisionRationaleDocxRenderer(new DecisionChapterDiagramRenderer()).render(report);
        try (var document = new XWPFDocument(new ByteArrayInputStream(bytes))) {
            assertThat(document.getParagraphs()).extracting(p -> p.getText()).containsSubsequence(
                    "Katalogeinleitung.\nFortgesetzter Satz.",
                    "• Business Support Services -- Kontext.",
                    "• Plattform -- Unterpunkt.",
                    "• Infrastructure Services -- weiterer Punkt.");
            var parent = document.getParagraphs().stream()
                    .filter(p -> p.getText().equals("• Business Support Services -- Kontext.")).findFirst().orElseThrow();
            var nested = document.getParagraphs().stream()
                    .filter(p -> p.getText().equals("• Plattform -- Unterpunkt.")).findFirst().orElseThrow();
            assertThat(nested.getIndentationLeft()).isGreaterThan(parent.getIndentationLeft());
            assertThat(parent.getRuns()).anySatisfy(run -> {
                assertThat(run.getText(0)).isEqualTo("Business Support Services");
                assertThat(run.isBold()).isTrue();
            });
            assertThat(nested.getRuns()).anySatisfy(run -> {
                assertThat(run.getText(0)).isEqualTo("Plattform");
                assertThat(run.isItalic()).isTrue();
            });
            var introduction = document.getParagraphs().stream()
                    .filter(p -> p.getText().startsWith("Katalogeinleitung.")).findFirst().orElseThrow();
            assertThat(introduction.getRuns().stream().mapToInt(r -> r.getCTR().sizeOfBrArray()).sum()).isEqualTo(1);
            assertThat(new XWPFWordExtractor(document).getText()).contains(REQUIREMENT, REASON,
                    "Lokaler Anteil / Produkteignung", "Kurzbegründung");
        }
        assertThat(report.requirement()).isEqualTo(REQUIREMENT);
        assertThat(report.chapters().getFirst().parentDescription()).isEqualTo(DESCRIPTION);
        assertThat(report.chapters().getFirst().children().getFirst().reason()).isEqualTo(REASON);
    }

    @Test
    void nonListAsterisksAndLiteralBackslashesRemainCatalogueContent() throws Exception {
        String source = "2*3*4 = 24; a*b*c; O'Brien; C:\\tools\\files.\n\n"
                + "* ''Preis $5 und 2*3*4'' -- wörtliche Rechensterne.\n";
        var report = report(source);
        byte[] bytes = new DecisionRationaleDocxRenderer(new DecisionChapterDiagramRenderer()).render(report);
        try (var document = new XWPFDocument(new ByteArrayInputStream(bytes))) {
            assertThat(document.getParagraphs()).extracting(p -> p.getText()).contains(
                    "2*3*4 = 24; a*b*c; O'Brien; C:\\tools\\files.",
                    "• Preis $5 und 2*3*4 -- wörtliche Rechensterne.");
        }
        String html = new DecisionRationaleHtmlRenderer(new DecisionChapterDiagramRenderer()).render(report);
        assertThat(html.replace("&#39;", "'")).contains(
                "2*3*4 = 24; a*b*c; O'Brien; C:\\tools\\files.",
                "<em>Preis $5 und 2*3*4</em>");
        assertThat(report.chapters().getFirst().parentDescription()).isEqualTo(source);
    }

    @Test
    void htmlUsesNestedListsAndEscapedCatalogueTextWithoutChangingOtherEvidence() {
        String source = DESCRIPTION + "\nO'Brien's 2 * 3 and ''unclosed quotation.\n\n"
                + "<script>alert(1)</script>\n\n![Remote](https://example.org/image)\n";
        var report = report(source);
        String html = new DecisionRationaleHtmlRenderer(new DecisionChapterDiagramRenderer()).render(report);
        assertThat(html.replace("&#39;", "'")).contains("<div class=\"parent-description\">", "<ul>",
                "<strong>Business Support Services</strong>", "<em>Plattform</em>",
                "<strong>Infrastructure Services</strong>", "Katalogeinleitung.<br>\nFortgesetzter Satz.",
                "O'Brien's 2 * 3 and ''unclosed quotation.", "&lt;script&gt;alert(1)&lt;/script&gt;",
                "Remote (https://example.org/image)", REQUIREMENT, REASON)
                .doesNotContain("<p class=\"parent-description\">", "<script>alert(1)</script>",
                        "src=\"https://example.org/image\"", "'''Business Support Services''");
        assertThat(report.requirement()).isEqualTo(REQUIREMENT);
        assertThat(report.chapters().getFirst().parentDescription()).isEqualTo(source);
        assertThat(report.chapters().getFirst().children().getFirst().reason()).isEqualTo(REASON);
    }

    private static DecisionRationaleReport report(String description) {
        var base = DecisionRationaleTemplateRendererTest.report();
        var chapter = new DecisionChapter(1, "CR-1000", "Kerndienste", description, 100d, 0,
                true, "Aufgezeichnete Auswahl.", "Aufgezeichneter Vergleich.", List.of(
                new ChildDecision("CR-1100", "Betriebsunterstützung", "", 100d, 100d, 1,
                        true, Disposition.LEAF_CANDIDATE, REASON, ReasonSource.AI_SCORING, true)), List.of());
        return new DecisionRationaleReport(base.title(), "de", REQUIREMENT, base.status(),
                base.metadata(), base.executiveSummary(), List.of(chapter), List.of(), List.of(),
                List.of(), List.of(), null);
    }
}
