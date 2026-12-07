package com.taxonomy.reporting.render.document;

import com.taxonomy.dto.*;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.reformulation.Statement.SourceSpan;
import com.taxonomy.reporting.render.decision.DecisionReportLabels;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;

import java.io.*;
import java.util.*;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

class ReportGlossaryTest {
    private static final String SOURCE = "Der Bericht bleibt beim Gremium.";
    private static final String CODE = "IP-1158";

    private ArchitectureReport report() {
        var node = new RequirementElementView();
        node.setNodeCode(CODE);
        node.setTitle("Evaluierungsberichte");
        node.setTaxonomySheet("IP");
        node.setCatalogueTerm(new CatalogueTerm("Reports", "Evaluierungsberichte", "English description.",
                "Beschreibung <&>.", List.of("assessments"), List.of("Bewertungsbericht")));
        node.setCatalogueOrigin(CatalogueElementOrigin.of("Originalquelle", "Originalfundstelle", "revision:x"));
        var edge = new RequirementRelationshipView();
        edge.setSourceCode(CODE);
        edge.setTargetCode(CODE);
        edge.setRelationType("SUPPORTS");
        var view = new RequirementArchitectureView();
        view.setIncludedElements(List.of(node));
        view.setIncludedRelationships(List.of(edge));
        var report = new ArchitectureReport();
        report.setLanguageTag("de");
        report.setArchitectureView(view);
        report.setBusinessText(SOURCE);
        var span = new SourceSpan(0, SOURCE.length(), SOURCE);
        var passage = new RequirementEvidenceRegister.Passage("p1", span);
        var where = new RequirementEvidenceRegister.Location(RequirementEvidenceRegister.Attribution.EXACT, 0, 0, SOURCE.length());
        var witness = new RequirementEvidenceRegister.Witness(RequirementEvidenceRegister.Kind.SOURCE_CONTRIBUTION,
                CODE, List.of(), null, null, SOURCE, where, RequirementEvidenceRegister.State.SUPPORTED,
                null, null, "", "Entwurfsbeitrag", "", null, List.of());
        report.setRequirementEvidence(new RequirementEvidenceRegister(1, StableIdentityHash.sha256(SOURCE),
                List.of(passage), List.of(witness), ""));
        return report;
    }

    @Test void currentHtmlAndMarkdownPointBackToTypedUsesAndExactSourcePassage() {
        var renderer = new ArchitectureReportTextRenderer();
        var report = report();
        String html = renderer.renderHtml(report);
        assertThat(html).contains("Glossar", "Beschreibung &lt;&amp;&gt;.", "Bewertungsbericht", "Originalfundstelle",
                "class=\"report-glossary\"", "Elementbeschreibung", "Passage 1").doesNotContain("English description.");
        assertTargets(html, "href=\"#(gl_[a-z]+_\\d+)\"", "id=\"%s\"");
        String markdown = renderer.renderMarkdown(report);
        assertThat(markdown).contains("## Glossar", "## Zugeordnete Textstellen", SOURCE);
        assertTargets(markdown, "\\]\\(#(gl_[a-z]+_\\d+)\\)", "id=\"%s\"");

        report.setBusinessText("Geänderte Anforderung.");
        assertThat(renderer.renderMarkdown(report)).doesNotContain("## Zugeordnete Textstellen");
    }

    @Test void wordAnchorsSurviveTemplateNameCollisionsAndPointToBothPassageAndInventory() throws Exception {
        var report = report();
        var labels = new DecisionReportLabels("de");
        try (var document = new XWPFDocument(); var out = new ByteArrayOutputStream()) {
            var writer = new WordDocumentWriter(document, labels);
            writer.bookmark(writer.paragraph("Vorhandene Textmarke"), "gl_term_0");
            var glossary = ReportGlossary.from(report, labels);
            glossary.selectPassages(report.getRequirementEvidence(), SOURCE);
            var table = writer.table(List.of("Kennung"), List.of(List.of(CODE)));
            glossary.wordCell(writer, table, 1, 0, CODE, glossary.elementCaption());
            glossary.wordPassage(writer, writer.paragraph(SOURCE), 0);
            glossary.writeWord(writer);
            document.write(out);
            try (var reopened = new XWPFDocument(new ByteArrayInputStream(out.toByteArray()))) {
                var xml = reopened.getDocument().xmlText();
                assertThat(xml).contains("gl_term_0_1", SOURCE);
                assertThat(reopened.getParagraphs()).extracting(p -> p.getText())
                        .contains("Katalogbeschreibung: Beschreibung <&>.");
                assertThat(reopened.getParagraphs()).filteredOn(p -> p.getText().equals("Glossar"))
                        .singleElement().satisfies(p -> assertThat(p.isPageBreak()).isFalse());
                assertThat(reopened.getParagraphs()).filteredOn(p -> p.getText().startsWith("Katalogbeschreibung:"))
                        .singleElement().satisfies(p -> assertThat(p.getSpacingAfter()).isEqualTo(40));
                assertTargets(xml, "\\w+:anchor=\"(gl_[a-z]+_\\d+(?:_\\d+)?)\"", "name=\"%s\"");
                assertThat(xml).doesNotContain("anchor=\"gl_term_0\"");
                var inventoryCell = reopened.getTables().getFirst().getRow(1).getCell(0).getParagraphs().getFirst().getCTP();
                var target = inventoryCell.getBookmarkStartArray(0).getDomNode();
                var hyperlink = inventoryCell.getHyperlinkArray(0).getDomNode();
                assertThat(target.getNextSibling().getLocalName()).isEqualTo("hyperlink");
                assertThat(hyperlink.getNextSibling().getLocalName()).isEqualTo("bookmarkEnd");
            }
        }
    }

    private static void assertTargets(String text, String linkPattern, String targetFormat) {
        var links = Pattern.compile(linkPattern).matcher(text).results().map(m -> m.group(1)).toList();
        assertThat(links.size()).isGreaterThanOrEqualTo(4);
        for (String link : new HashSet<>(links))
            assertThat(text).containsOnlyOnce(targetFormat.formatted(link));
    }
}
