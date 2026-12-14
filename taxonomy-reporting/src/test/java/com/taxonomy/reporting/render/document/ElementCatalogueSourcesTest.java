package com.taxonomy.reporting.render.document;

import com.taxonomy.dto.CatalogueElementOrigin;
import com.taxonomy.reporting.render.decision.DecisionReportLabels;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ElementCatalogueSourcesTest {
    private static final String REVISION = "revision:2ba10429-3b6e-4e7f-9f44-3a2661cbd471";

    @ParameterizedTest
    @ValueSource(strings = {"en", "de"})
    void sharedRevisionIsCompleteAndExplicitlyAppliesToEveryUnchangedSourceRow(String language) throws Exception {
        var labels = new DecisionReportLabels(language);
        var rows = List.of(
                ElementCatalogueSources.row("BP-1017", CatalogueElementOrigin.of("AJP-3, Section 4, 3.17", null, REVISION)),
                ElementCatalogueSources.row("CP-1059", CatalogueElementOrigin.of(null, "Bi-SC Capability Hierarchy", REVISION)),
                ElementCatalogueSources.row("CR-1111", CatalogueElementOrigin.of("Source <&>", "Reference\nSecond line", REVISION)));
        try (var document = rendered(labels, rows)) {
            String scope = labels.catalogueEdition() + (language.equals("de")
                    ? " (für alle Einträge der folgenden Tabelle): " : " (all entries in the following table): ") + REVISION;
            assertThat(document.getParagraphs()).extracting(XWPFParagraph::getText).containsExactly(
                    labels.catalogueAttribution(), scope);
            assertThat(document.getParagraphs().getLast().isKeepNext()).isTrue();
            var table = document.getTables().getFirst();
            assertThat(table.getNumberOfRows()).isEqualTo(4);
            assertThat(table.getRow(0).getTableCells()).extracting(XWPFTableCell::getText)
                    .containsExactly(labels.node(), labels.catalogueSource(), labels.catalogueReference());
            assertThat(table.getRow(1).getTableCells()).extracting(XWPFTableCell::getText)
                    .containsExactly("BP-1017", "AJP-3, Section 4, 3.17", "—");
            assertThat(table.getRow(2).getTableCells()).extracting(XWPFTableCell::getText)
                    .containsExactly("CP-1059", "—", "Bi-SC Capability Hierarchy");
            assertThat(table.getRow(3).getTableCells()).extracting(XWPFTableCell::getText)
                    .containsExactly("CR-1111", "Source <&>", "Reference\nSecond line");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"revision:another", "—"})
    void differentOrUnrecordedRevisionStaysWithItsOwnSource(String otherRevision) throws Exception {
        var labels = new DecisionReportLabels("en");
        var rows = List.of(
                List.of("N1", "Publisher one", "Section A", REVISION),
                List.of("N2", "Publisher two", "Section B", otherRevision));
        try (var document = rendered(labels, rows)) {
            assertThat(document.getParagraphs()).extracting(XWPFParagraph::getText)
                    .containsExactly(labels.catalogueAttribution());
            var table = document.getTables().getFirst();
            assertThat(table.getRow(0).getTableCells()).extracting(XWPFTableCell::getText)
                    .containsExactlyElementsOf(ElementCatalogueSources.headings(labels));
            for (int index = 0; index < rows.size(); index++)
                assertThat(table.getRow(index + 1).getTableCells()).extracting(XWPFTableCell::getText)
                        .containsExactlyElementsOf(rows.get(index));
        }
    }

    private static XWPFDocument rendered(DecisionReportLabels labels, List<List<String>> rows) throws Exception {
        try (var document = new XWPFDocument(); var bytes = new ByteArrayOutputStream()) {
            ElementCatalogueSources.writeWord(new WordDocumentWriter(document, labels), labels, rows);
            document.write(bytes);
            return new XWPFDocument(new ByteArrayInputStream(bytes.toByteArray()));
        }
    }
}
