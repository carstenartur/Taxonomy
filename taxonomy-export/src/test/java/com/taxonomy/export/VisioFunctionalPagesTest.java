package com.taxonomy.export;

import com.taxonomy.diagram.DiagramEdge;
import com.taxonomy.diagram.DiagramLayout;
import com.taxonomy.diagram.DiagramModel;
import com.taxonomy.diagram.DiagramNode;
import com.taxonomy.dto.FunctionalDesign;
import com.taxonomy.dto.RequirementDuty;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.reformulation.Statement.SourceSpan;
import com.taxonomy.visio.VisioDocument;
import com.taxonomy.visio.VisioExportMetadata;
import com.taxonomy.visio.VisioPage;
import com.taxonomy.visio.VisioProperty;
import com.taxonomy.visio.VisioShape;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class VisioFunctionalPagesTest {
    private static final String ORIGINAL = "A sendet Datei & Beleg an B. B liest Datei. B darf Datei nicht löschen.";
    private static final SourceSpan ALL = new SourceSpan(0, ORIGINAL.length(), ORIGINAL);
    private static final DiagramLayout LAYOUT = new DiagramLayout("LR", false);
    private static final DiagramModel EMPTY = new DiagramModel("No catalogue", List.of(), List.of(), LAYOUT);

    @Test
    void reviewQuestionWithoutOtherGapsSurvivesNativeAndOfflineExchange() {
        var source = SourceSpan.passages(ORIGINAL).getFirst();
        var step = new FunctionalDesign.Step("S1", "", "Sender", "Send document", "Datei", "", "", "",
                RequirementDuty.Kind.FUNCTION, source, new FunctionalDesign.Derivation(FunctionalDesign.Origin.PATTERN));
        String question = "Who represents <A> & <B>?";
        var design = new FunctionalDesign(StableIdentityHash.sha256(ORIGINAL), FunctionalDesign.Status.PARTIAL,
                List.of(step), List.of(), List.of(), List.of(), List.of(),
                List.of(new FunctionalDesign.Clarification(source, question)));
        var metadata = new VisioExportMetadata(Map.of("taxonomy.requirementText", VisioProperty.text(ORIGINAL)),
                Map.of(), Map.of(), List.of(), false, design, List.of());
        var document = new VisioDiagramService().convert(EMPTY, metadata);
        assertThat(document.getProperties().get("taxonomy.functionalSummary").value()).contains("Open items: 1");
        assertThat(cards(document, "STEP").getFirst().getText()).contains("Workflow pattern");
        assertThat(cards(document, "REVIEW_QUESTION")).singleElement().satisfies(card ->
                assertThat(card.getProperties()).containsEntry("taxonomy.question", VisioProperty.text(question))
                        .containsEntry("taxonomy.quote", VisioProperty.text(source.exactText()))
                        .containsEntry("taxonomy.sourceStart", VisioProperty.number(source.start()))
                        .containsEntry("taxonomy.sourceEnd", VisioProperty.number(source.end())));
        var html = new FunctionalReviewHtml(false).render(FunctionalExchange.Target.VISIO, design, ORIGINAL,
                null, "R1", "Shared file", "snapshot", false);
        assertThat(html).contains("Who represents &lt;A&gt; &amp; &lt;B&gt;? · <a href=\"#Q1\">Source Q1</a>",
                "Q1 [0, " + source.end() + ")").doesNotContain(question);
    }

    @Test
    void editableCardsLinkRecordedStepsAndKeepCatalogueIdentitySeparate() throws Exception {
        var graph = new DiagramModel("Fachentwurf 1", List.of(
                new DiagramNode("A", "A", "UserApplication", .6, false, 0),
                new DiagramNode("B", "B", "UserApplication", .6, false, 1)),
                List.of(new DiagramEdge("r", "A", "B", "SUPPORTS", .7)), LAYOUT);
        var document = new VisioDiagramService().convert(graph, metadata("Datei & Beleg übergeben"));
        var overview = document.getPages().getFirst();
        assertThat(overview.getConnects()).hasSize(1);
        assertThat(overview.getShapes().stream().map(s -> s.getProperties().get("taxonomy.id"))
                .filter(java.util.Objects::nonNull).map(VisioProperty::value)).containsExactly("A", "B");
        assertThat(document.getPages().stream().map(VisioPage::getName)).doesNotHaveDuplicates();
        assertThat(document.getProperties()).containsEntry("taxonomy.functionalStatus", VisioProperty.text("PARTIAL"))
                .containsEntry("taxonomy.functionalSourceSha256", VisioProperty.text(StableIdentityHash.sha256(ORIGINAL)));
        var steps = cards(document, "STEP");
        assertThat(steps).hasSize(3);
        assertThat(steps.getFirst().getText()).contains("S1 · Funktion · Datei & Beleg übergeben");
        assertThat(steps.getLast().getText()).contains("S3 · Verbot");
        var handoff = cards(document, "TRANSFER").getFirst();
        assertThat(handoff.getText()).contains("S1 → S2 · Datei");
        assertThat(handoff.getProperties()).containsEntry("taxonomy.functionalFrom", VisioProperty.text(target(document, steps.get(0))))
                .containsEntry("taxonomy.functionalTo", VisioProperty.text(target(document, steps.get(1))))
                .containsEntry("taxonomy.quote", VisioProperty.text(ORIGINAL))
                .containsEntry("taxonomy.sourceEnd", VisioProperty.number(ORIGINAL.length()));
        assertThat(cards(document, "UNASSESSED").getFirst().getText()).contains("Noch nicht bewertet");
        assertThat(cards(document, "GAP").getFirst().getText()).contains("Welche Frist gilt?");
        assertThat(cards(document, "CRITERION").getFirst().getText()).contains("Löschversuch protokollieren", "Offen");
        var builder = new VisioPackageBuilder();
        byte[] bytes = builder.build(document);
        assertThat(builder.build(document)).isEqualTo(bytes);
        assertThat(VisioPackageBuilderTest.readEntry(bytes, "visio/pages/page1.xml")).contains("N=\"FunctionalDesign\"");
        int sheet = document.getPages().indexOf(page(document, handoff)) + 1;
        String xml = VisioPackageBuilderTest.readEntry(bytes, "visio/pages/page" + sheet + ".xml");
        assertThat(xml).contains("N=\"FunctionalFrom\"", "N=\"FunctionalTo\"", "Abgebender Schritt",
                "Empfangender Schritt", "Datei &amp; Beleg", target(document, steps.get(0)), target(document, steps.get(1)));
    }

    @Test
    void noCatalogueStartsWithTheDraftAndLongTextContinuesWithoutInventedNodes() throws Exception {
        var metadata = metadata("Review the file. ".repeat(600) + "FINAL-ACTION").withLanguage(Locale.ENGLISH);
        var document = new VisioDiagramService().convert(EMPTY, metadata);
        assertThat(document.getPages().getFirst().getName()).startsWith("Functional design");
        assertThat(cards(document, "SUMMARY").getFirst().getText()).contains("No catalogue elements", "Partial design");
        assertThat(cards(document, "STEP")).hasSize(3);
        assertThat(cards(document, "CONTINUATION")).anySatisfy(shape -> assertThat(shape.getText()).contains("FINAL-ACTION"));
        assertThat(cards(document, "STEP").getLast().getText()).contains("Prohibition");
        assertThat(document.getPages()).allSatisfy(page -> {
            assertThat(page.isEvidencePage()).isTrue();
            assertThat(page.getConnects()).isEmpty();
            double limit = 10.85;
            for (var shape : page.getShapes()) {
                assertThat(shape.getProperties()).containsEntry("taxonomy.presentationOnly", VisioProperty.bool(true))
                        .doesNotContainKey("taxonomy.id");
                assertThat(shape.getY() + shape.getHeight() / 2).isLessThan(limit);
                limit = shape.getY() - shape.getHeight() / 2;
                assertThat(limit).isGreaterThan(.39);
            }
        });
        String xml = VisioPackageBuilderTest.readEntry(new VisioPackageBuilder().build(document), "visio/pages/page1.xml");
        assertThat(xml).contains("No catalogue elements", "Functional design").doesNotContain("<Connects>");
    }

    @Test
    void replayAndRetainedGermanTitlesRemainVisibleOnDetailPages() {
        var input = metadata("Datei übergeben");
        var graph = new DiagramModel("Übersicht", java.util.stream.IntStream.range(0, 13).mapToObj(index ->
                new DiagramNode("A" + index, "Original name", "UserApplication", .6, false, 0)).toList(),
                List.of(new DiagramEdge("r", "A0", "A1", "SUPPORTS", .7)), LAYOUT);
        var metadata = new VisioExportMetadata(Map.of("taxonomy.requirementText", VisioProperty.text(ORIGINAL),
                "taxonomy.recordedReplay", VisioProperty.bool(true)),
                Map.of("A0", Map.of("taxonomy.displayLabelDe", VisioProperty.text("Gespeicherter Titel"))),
                Map.of(), List.of(), true, input.functionalDesign(), input.duties());
        var document = new VisioDiagramService().convert(graph, metadata);
        var shapes = document.getPages().stream().flatMap(page -> page.getShapes().stream())
                .filter(s -> VisioProperty.text("A0").equals(s.getProperties().get("taxonomy.id"))).toList();
        assertThat(shapes).hasSize(2).allSatisfy(shape -> {
            assertThat(shape.getText()).contains("Gespeicherter Titel");
            assertThat(shape.getProperties()).containsEntry("taxonomy.label", VisioProperty.text("Original name"));
        });
        assertThat(document.getPages().getFirst().getShapes()).anyMatch(shape -> shape.getText().contains("DEMO · Wiedergabe"));
        assertThat(page(document, cards(document, "SUMMARY").getFirst()).getLegend().text()).startsWith("DEMO · ");
    }

    @Test
    void decisionTreeWithoutCatalogueRetainsItsHierarchyBeforeTheOptionalWorkflow() {
        var tree = new VisioDecisionTree(List.of(new VisioDecisionTree.Node(0, "R", "Root", 90d, null, null)), true);
        var input = metadata("Datei übergeben");
        var options = new com.taxonomy.diagram.VisioDrawingOptions(com.taxonomy.diagram.VisioDrawingOptions.Mode.SCREEN,
                com.taxonomy.diagram.VisioDrawingOptions.Paper.A4, true, false, true);
        var document = new VisioDiagramService().convert(EMPTY, input, tree, options);
        assertThat(document.getPages().getFirst().getName()).startsWith("Entscheidungsbaum");
        assertThat(cards(document, "STEP")).hasSize(3);
        assertThat(cards(new VisioDiagramService().convert(EMPTY, input, tree,
                com.taxonomy.diagram.VisioDrawingOptions.screen(true)), "STEP")).isEmpty();
    }

    @Test
    void staleOrMissingRequirementCannotAuthorizeFunctionalContent() {
        var design = metadata("Send").functionalDesign();
        assertThatThrownBy(() -> new VisioExportMetadata(Map.of(), Map.of(), Map.of(), List.of(), false, design, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new VisioExportMetadata(Map.of("taxonomy.requirementText", VisioProperty.text(ORIGINAL + "!")),
                Map.of(), Map.of(), List.of(), false, design, List.of())).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void evidenceBudgetExhaustionDoesNotProducePartialDelivery() {
        var input = metadata("Send");
        var design = input.functionalDesign();
        var oversized = new FunctionalDesign(design.sourceSha256(), design.status(), design.steps(), design.transfers(),
                java.util.Collections.nCopies(VisioPackageValidator.MAX_EVIDENCE_PAGES, "Check\n".repeat(48)), List.of());
        var metadata = new VisioExportMetadata(input.document(), Map.of(), Map.of(), List.of(), false, oversized, List.of());
        assertThatThrownBy(() -> new VisioDiagramService().convert(EMPTY, metadata))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("evidence page budget");
    }

    private static VisioPage page(VisioDocument document, VisioShape shape) {
        return document.getPages().stream().filter(page -> page.getShapes().contains(shape)).findFirst().orElseThrow();
    }

    private static String target(VisioDocument document, VisioShape shape) {
        return "TaxonomyPage." + page(document, shape).getId() + "/Sheet." + shape.getId();
    }

    private static List<VisioShape> cards(VisioDocument document, String type) {
        return document.getPages().stream().flatMap(page -> page.getShapes().stream())
                .filter(shape -> VisioProperty.text(type).equals(shape.getProperties().get("taxonomy.functionalCard"))).toList();
    }

    private static VisioExportMetadata metadata(String action) {
        int start = ORIGINAL.indexOf("B darf");
        var prohibition = new SourceSpan(start, ORIGINAL.length(), ORIGINAL.substring(start));
        var design = new FunctionalDesign(StableIdentityHash.sha256(ORIGINAL), FunctionalDesign.Status.PARTIAL,
                List.of(new FunctionalDesign.Step("S1", "A", "Empfang", action, "Datei",
                                "", "bereit", "", RequirementDuty.Kind.FUNCTION, ALL),
                        new FunctionalDesign.Step("S2", "B", "Prüfung", "Datei lesen", "Datei",
                                "bereit", "", "", RequirementDuty.Kind.FUNCTION, ALL),
                        new FunctionalDesign.Step("S3", "B", "", "Löschen unterbinden", "Datei",
                                "", "", "", RequirementDuty.Kind.PROHIBITION, prohibition)),
                List.of(new FunctionalDesign.Transfer("S1", "S2", "Datei", "bereit", ALL)),
                List.of("Welche Frist gilt?"), List.of(prohibition));
        var duty = new RequirementDuty("proof", prohibition, RequirementDuty.Kind.PROHIBITION, RequirementDuty.Origin.MODEL,
                "B", "Datei", "", "Löschversuch protokollieren", RequirementDuty.State.OPEN, List.of());
        return new VisioExportMetadata(Map.of("taxonomy.requirementText", VisioProperty.text(ORIGINAL)), Map.of(), Map.of(),
                List.of(), true, design, List.of(duty));
    }
}
