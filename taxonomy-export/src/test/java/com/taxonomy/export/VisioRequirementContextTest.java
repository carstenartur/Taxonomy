package com.taxonomy.export;

import com.taxonomy.diagram.DiagramLayout;
import com.taxonomy.diagram.DiagramEdge;
import com.taxonomy.diagram.DiagramModel;
import com.taxonomy.diagram.DiagramNode;
import com.taxonomy.visio.VisioDocument;
import com.taxonomy.visio.VisioExportMetadata;
import com.taxonomy.visio.VisioPage;
import com.taxonomy.visio.VisioPageLayout;
import com.taxonomy.visio.VisioProperty;
import com.taxonomy.visio.VisioShape;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class VisioRequirementContextTest {

    @Test
    void germanAppendicesFitTheDrawingCanvasAndRetainNativeEvidenceLinks() throws Exception {
        var nodes = IntStream.range(0, 20).mapToObj(i -> new DiagramNode("A-" + i, "Komponente " + i,
                "UserApplication", .6, false, 0)).toList();
        var graph = new DiagramModel("Architektur", nodes,
                List.of(new DiagramEdge("rel-1", "A-0", "A-1", "SUPPORTS", .7)), new DiagramLayout("LR", false));
        var input = new VisioExportMetadata(metadata("Gespeicherter Anforderungstext"), Map.of(),
                Map.of("rel-1", Map.of("taxonomy.reason", VisioProperty.text("Vollständige Begründung"),
                        "taxonomy.evidence1quote", VisioProperty.text("Die Einführung ist geplant."))), List.of());
        var document = new VisioDiagramService().convert(graph, input.withLanguage(Locale.GERMAN));
        var layout = VisioPageLayout.documentLayouts(document);
        var overview = document.getPages().getFirst();
        var detail = document.getPages().stream().filter(VisioPage::isRelationshipDetail).findFirst().orElseThrow();
        var evidence = document.getPages().stream().filter(p -> p.getName().equals("Nachweise 1")).findFirst().orElseThrow();
        var requirement = document.getPages().stream().filter(VisioRequirementContextTest::requirementPage).findFirst().orElseThrow();
        assertThat(overview.getShapes().stream().filter(s -> s.getProperties().containsKey("taxonomy.id"))
                .map(VisioShape::getX).distinct().count()).isEqualTo(2);
        assertThat(detail.getName()).isEqualTo("Beziehungen R1");
        assertThat(detail.getConnects().getFirst().getTextBox().text()).contains("N1 → N2", "unterstützt");
        var excerpt = detail.getShapes().stream().filter(s -> s.getText().startsWith("Beziehungsbeleg")).findFirst().orElseThrow();
        assertThat(excerpt.getText()).contains("Die Einführung ist geplant.");
        assertThat(excerpt.getProperties().get("taxonomy.evidencePage").value()).isEqualTo(evidence.getName());
        assertThat(requirement.getName()).isEqualTo("Anforderung 1");
        assertThat(requirement.getLegend().text()).contains("Ursprüngliche Anforderung");
        assertThat(List.of(detail, evidence, requirement)).allSatisfy(page -> {
            var sheet = layout.get(page.getId());
            assertThat(sheet.width()).isEqualTo(layout.get(overview.getId()).width());
            assertThat(sheet.height()).isEqualTo(layout.get(overview.getId()).height());
            assertThat(sheet.scale()).isGreaterThan(1);
        });
        String pageXml = VisioPackageBuilderTest.readEntry(new VisioPackageBuilder().build(document), "visio/pages/page1.xml");
        assertThat(pageXml).contains("N=\"SubAddress\" V=\"Nachweise 1\"", "N=\"SubAddress\" V=\"Anforderung 1\"");
    }

    @Test
    void overviewContainsEditableSourceAndCreationContext() throws Exception {
        var document = convert(metadata("The application records working time and explains corrections."));
        var overview = document.getPages().getFirst();
        var context = overview.getShapes().stream().filter(VisioRequirementContextTest::contextBlock).toList();
        assertThat(context).hasSize(1);
        assertThat(context.getFirst().getText()).contains("REQ-42", "Working time", "Alice Author",
                "2026-10-20T08:00:00Z", "2026-10-21T09:00:00Z", "Bob Exporter",
                "2026-10-27T10:00:00Z", "Taxonomy Architecture Analyzer", "1.5.3-test",
                "The application records working time", "workspace-a", "reviewed");
        assertThat(context.getFirst().getProperties()).containsEntry("taxonomy.requirementUrl",
                VisioProperty.text("https://taxonomy.example/taxonomy/projects/7/requirements/42"));
        assertThat(overview.getShapes().stream().filter(s -> s.getProperties().containsKey("taxonomy.id")))
                .hasSize(1);
        assertThat(document.getPages().stream().filter(VisioRequirementContextTest::requirementPage)).hasSize(1);
        assertThat(new VisioPackageBuilder().build(document)).isNotEmpty();
    }

    @ParameterizedTest
    @CsvSource({"en,Requirement version ID: 8,| Requirement version: 8",
            "de,ID der Anforderungsversion: 8,| Anforderungsversion: 8"})
    void versionIdentityIsExplicitWhenTheVersionNumberIsDifferent(String language, String explicitId, String ambiguousVersion) throws Exception {
        var values = metadata("Frozen source for version 1, with persistent version ID 8.");
        values.put("taxonomy.requirementVersionId", VisioProperty.text("8"));
        values.put("taxonomy.requirementVersion", VisioProperty.number(1));
        var document = convert(values, "Requirement architecture", Locale.forLanguageTag(language));
        var context = document.getPages().stream().flatMap(page -> page.getShapes().stream())
                .filter(shape -> shape.getProperties().containsKey("taxonomy.requirementVersionId"))
                .toList();
        assertThat(context).hasSize(2); // overview context and full-source page header
        assertThat(context).allSatisfy(shape -> {
            assertThat(shape.getText()).contains(explicitId).doesNotContain(ambiguousVersion);
            assertThat(shape.getProperties().get("taxonomy.requirementVersionId").value()).isEqualTo("8");
        });
        assertThat(document.getProperties().get("taxonomy.requirementVersion").value()).isEqualTo("1");
        byte[] packageBytes = new VisioPackageBuilder().build(document);
        for (String page : List.of("visio/pages/page1.xml", "visio/pages/page2.xml")) {
            assertThat(VisioPackageBuilderTest.readEntry(packageBytes, page))
                    .contains(explicitId).doesNotContain(ambiguousVersion);
        }
    }

    @ParameterizedTest
    @CsvSource({"en,Requirement version ID: Not recorded,Requirement version ID: 1",
            "de,ID der Anforderungsversion: Nicht erfasst,ID der Anforderungsversion: 1"})
    void absentVersionIdIsNotInferredFromAnAvailableVersionNumber(String language, String unknownId, String inventedId) {
        var values = metadata("Frozen source with an unavailable version identity.");
        values.remove("taxonomy.requirementVersionId");
        values.put("taxonomy.requirementVersion", VisioProperty.number(1));
        var document = convert(values, "Requirement architecture", Locale.forLanguageTag(language));
        var context = document.getPages().getFirst().getShapes().stream()
                .filter(VisioRequirementContextTest::contextBlock).findFirst().orElseThrow();
        assertThat(context.getText()).contains(unknownId).doesNotContain(inventedId);
        assertThat(context.getProperties()).doesNotContainKey("taxonomy.requirementVersionId");
    }

    @Test
    void completeOriginalTextContinuesAcrossNativePagesWithoutLosingWords() throws Exception {
        String source = IntStream.range(0, 400).mapToObj(i ->
                "Absatz " + i + ": Überstunden, 日本語 und Korrekturen müssen nachvollziehbar bleiben.")
                .collect(Collectors.joining("\n\n")) + "\nORIGINAL-REQUIREMENT-END";
        var document = convert(metadata(source));
        var pages = document.getPages().stream().filter(VisioRequirementContextTest::requirementPage).toList();
        assertThat(pages.size()).isGreaterThan(1);
        assertThat(pages).allSatisfy(p -> assertThat(p.isEvidencePage()).isTrue());
        String visible = pages.stream().flatMap(p -> p.getShapes().stream())
                .filter(s -> s.getProperties().containsKey("taxonomy.requirementContent"))
                .map(VisioShape::getText).collect(Collectors.joining("\n"));
        assertThat(List.of(visible.split("\\s+"))).containsSubsequence(List.of(source.split("\\s+")));
        assertThat(visible).contains("ORIGINAL-REQUIREMENT-END").doesNotContain("…");
        assertThat(document.getProperties().get("taxonomy.requirementText").value()).isEqualTo(source);
        assertThat(new VisioPackageBuilder().build(document)).isNotEmpty();
    }

    @Test
    void unavailableHistoricalMetadataDoesNotBorrowExportersIdentityOrDate() {
        var values = metadata("An older requirement version.");
        values.remove("taxonomy.requirementVersionCreatedBy");
        values.remove("taxonomy.requirementVersionCreatedAt");
        values.remove("taxonomy.requirementUrl");
        values.put("taxonomy.requirementUrlStatus", VisioProperty.text("Public base URL is not configured."));
        var document = convert(values);
        var blocks = document.getPages().getFirst().getShapes().stream()
                .filter(VisioRequirementContextTest::contextBlock).toList();
        assertThat(blocks).hasSize(1);
        var block = blocks.getFirst();
        assertThat(block.getText()).contains("Not recorded", "Bob Exporter", "Public base URL is not configured.");
        assertThat(block.getProperties()).doesNotContainKey("taxonomy.requirementUrl");
        assertThat(block.getText()).doesNotContain("Version author: Bob Exporter");
    }

    @Test
    void originalTextWithMarkupAndFormulaLookingContentRemainsLiteral() throws Exception {
        String source = "<script>alert('source')</script> & =HYPERLINK(\"https://example.invalid\",\"Text\")";
        var document = convert(metadata(source));
        String visible = document.getPages().stream().filter(VisioRequirementContextTest::requirementPage)
                .flatMap(p -> p.getShapes().stream()).filter(s -> s.getProperties().containsKey("taxonomy.requirementContent"))
                .map(VisioShape::getText).collect(Collectors.joining("\n"));
        assertThat(visible).contains("<script>alert('source')</script>", "=HYPERLINK");
        String page = VisioPackageBuilderTest.readEntry(new VisioPackageBuilder().build(document), "visio/pages/page2.xml");
        assertThat(page)
                .doesNotContain("F=\"=HYPERLINK", "<script>")
                .contains("&lt;script&gt;");
    }

    @Test
    void excessiveParagraphCountFailsExplicitlyInsteadOfDiscardingOriginalText() {
        var values = metadata("X\n".repeat(16000));
        assertThatThrownBy(() -> convert(values)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("requirement").hasMessageContaining("capacity");
    }

    @Test
    void oversizedSourceIsRejectedBeforePresentationPagination() {
        assertThatThrownBy(() -> convert(metadata("word ".repeat(6554))))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("32767");
    }

    @Test
    void sourceLinkStillResolvesWhenDiagramTitleMatchesARequirementPageName() throws Exception {
        var document = convert(metadata("The complete original source."), "Requirement 1");
        var sourcePage = document.getPages().stream().filter(VisioRequirementContextTest::requirementPage)
                .findFirst().orElseThrow();
        assertThat(document.getPages().stream().map(VisioPage::getName)).doesNotHaveDuplicates();
        var context = document.getPages().getFirst().getShapes().stream()
                .filter(VisioRequirementContextTest::contextBlock).findFirst().orElseThrow();
        assertThat(context.getProperties().get("taxonomy.evidencePage").value()).isEqualTo(sourcePage.getName());
        String page = VisioPackageBuilderTest.readEntry(new VisioPackageBuilder().build(document), "visio/pages/page1.xml");
        assertThat(page).contains("N=\"SubAddress\" V=\"" + sourcePage.getName() + "\"");
    }

    private static boolean contextBlock(VisioShape shape) {
        return shape.getProperties().containsKey("taxonomy.contextBlock");
    }

    private static boolean requirementPage(VisioPage page) {
        return page.getShapes().stream().anyMatch(shape ->
                shape.getProperties().containsKey("taxonomy.requirementContent"));
    }

    private static VisioDocument convert(Map<String, VisioProperty> properties) {
        return convert(properties, "Requirement architecture");
    }

    private static VisioDocument convert(Map<String, VisioProperty> properties, String title) {
        return convert(properties, title, Locale.ENGLISH);
    }

    private static VisioDocument convert(Map<String, VisioProperty> properties, String title, Locale language) {
        var graph = new DiagramModel(title, List.of(
                new DiagramNode("fixture-node", "Application", "UserApplication", .8, false, 0, 1,
                        false, null, false)), List.of(), new DiagramLayout("LR", false));
        return new VisioDiagramService().convert(graph,
                new VisioExportMetadata(properties, Map.of(), Map.of(), List.of()).withLanguage(language));
    }

    private static Map<String, VisioProperty> metadata(String requirement) {
        var values = new LinkedHashMap<String, VisioProperty>();
        Map.ofEntries(
                Map.entry("requirementText", requirement), Map.entry("requirementKey", "REQ-42"),
                Map.entry("requirementTitle", "Working time"), Map.entry("projectKey", "P7"),
                Map.entry("requirementVersionId", "15"), Map.entry("requirementVersionCreatedBy", "Alice Author"),
                Map.entry("requirementVersionCreatedAt", "2026-10-20T08:00:00Z"),
                Map.entry("snapshotCreatedAt", "2026-10-21T09:00:00Z"), Map.entry("snapshotId", "snapshot-42"),
                Map.entry("exportedBy", "Bob Exporter"), Map.entry("exportedAt", "2026-10-27T10:00:00Z"),
                Map.entry("generatorName", "Taxonomy Architecture Analyzer"), Map.entry("generatorVersion", "1.5.3-test"),
                Map.entry("workspaceId", "workspace-a"), Map.entry("branch", "reviewed"),
                Map.entry("requirementUrl", "https://taxonomy.example/taxonomy/projects/7/requirements/42"))
                .forEach((key, value) -> values.put("taxonomy." + key, VisioProperty.text(value)));
        return values;
    }
}
