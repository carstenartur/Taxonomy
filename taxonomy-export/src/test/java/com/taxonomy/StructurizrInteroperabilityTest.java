package com.taxonomy;

import com.structurizr.dsl.Features;
import com.structurizr.dsl.StructurizrDslParser;
import com.structurizr.view.AutomaticLayout.RankDirection;
import com.structurizr.view.LineStyle;
import com.taxonomy.diagram.*;
import com.taxonomy.dto.RelationOrigin;
import com.taxonomy.dto.TaxonomyResponsibilityLookup.Assignment;
import com.taxonomy.export.DiagramPresentation;
import com.taxonomy.export.StructurizrExportService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.time.Duration;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

class StructurizrInteroperabilityTest {
    private static StructurizrDslParser restrictedParser() {
        var parser = new StructurizrDslParser();
        List.of(Features.ENVIRONMENT, Features.FILE_SYSTEM, Features.PLUGINS, Features.SCRIPTS,
                Features.COMPONENT_FINDER, Features.DOCUMENTATION, Features.DECISIONS, Features.INCLUDE,
                Features.HTTP, Features.HTTPS).forEach(parser.getFeatures()::disable);
        return parser;
    }

    @Test void nativeModelAndViewRetainParallelRelationshipsAndTheirIndividualEvidence() throws Exception {
        var owner = new Assignment("ORG-1", "Referat \"A\"\nNord", "assigned-here");
        var node = new DiagramNode("A", "Akte\n\"A\"\\", "Business Processes", .9, true, 1, 0,
                true, null, false, owner, new DiagramNode.MissingMeasurements(true, true));
        var target = new DiagramNode("B", "Bericht", "Information Products", .65, false, 2);
        var proposal = new DiagramRelationMetadata(8L, RelationOrigin.LLM_SUPPORTED, .63, null,
                "Herkunft\nund Bedingung", null, null, List.of());
        var graph = new DiagramModel("Review", List.of(node, target), List.of(
                new DiagramEdge("p1", "A", "B", "PRODUCES", .42, "trace", proposal),
                new DiagramEdge("p2", "A", "B", "PRODUCES", 0, "trace", DiagramRelationMetadata.unscored()),
                new DiagramEdge("p3", "A", "B", "PRODUCES [2]", .16)), new DiagramLayout("RL", false));
        var parser = restrictedParser();

        parser.parse(new StructurizrExportService().export(graph));

        var workspace = parser.getWorkspace();
        var view = workspace.getViews().getCustomViews().iterator().next();
        assertThat(view.getRelationships()).hasSize(3);
        assertThat(view.getAutomaticLayout().getRankDirection()).isEqualTo(RankDirection.RightLeft);
        var styles = workspace.getViews().getConfiguration().getStyles();
        assertThat(styles.getElementStyle("Taxonomy.proc").getBackground()).isEqualToIgnoringCase(DiagramPresentation.fill(node.type()));
        assertThat(styles.getRelationshipStyle("Taxonomy.proposed").getStyle()).isEqualTo(LineStyle.Dashed);
        assertThat(workspace.getModel().getRelationships()).hasSize(3).allSatisfy(relation -> {
            assertThat(relation.getSource().getProperties()).containsEntry("taxonomy.id", node.id())
                    .containsEntry("taxonomy.label", node.label()).containsEntry("taxonomy.responsibilityName", owner.name())
                    .doesNotContainKeys("taxonomy.relevance", "taxonomy.depth");
            assertThat(relation.getDestination().getProperties()).containsEntry("taxonomy.id", target.id());
            var properties = relation.getProperties();
            switch (properties.get("taxonomy.id")) {
                case "p1" -> {
                    assertThat(properties).containsEntry("taxonomy.provenanceStatus", "AI-proposed")
                            .containsEntry("taxonomy.provenance.derivationReason", proposal.derivationReason())
                            .containsEntry("taxonomy.relevance", "0.42");
                    assertThat(relation.hasTag("Taxonomy.proposed")).isTrue();
                }
                case "p2" -> assertThat(properties).containsEntry("taxonomy.relationType", "PRODUCES")
                        .doesNotContainKey("taxonomy.relevance");
                case "p3" -> assertThat(properties).containsEntry("taxonomy.relationType", "PRODUCES [2]");
                default -> throw new AssertionError(properties);
            }
        });
    }

    @Test void officialParserPreservesWorkingTitleAndPartialStatus() throws Exception {
        var node = new DiagramNode("fixture-node", "Übergabe", "Business Processes", .6, false, 2);
        var model = new DiagramModel("Arbeitsstand Übergabe — PARTIAL / TEILERGEBNIS", List.of(node), List.of(),
                new DiagramLayout("LR", true));
        var parser = restrictedParser();

        parser.parse(new StructurizrExportService().export(model));

        assertThat(parser.getWorkspace().getName()).isEqualTo("Arbeitsstand Übergabe — PARTIAL / TEILERGEBNIS");
    }

    @ParameterizedTest
    @ValueSource(strings = {"extends", "Übergabe \"A\" & Süd", "Weg endet mit \\"})
    void officialParserKeepsLiteralWorkspaceTitle(String title) throws Exception {
        var parser = restrictedParser();

        parser.parse(new StructurizrExportService().export(new DiagramModel(title, List.of(), List.of(), null)));

        assertThat(parser.getWorkspace().getName()).isEqualTo(title);
    }

    @Test void officialParserAcceptsFlatTaxonomyWithoutInventingC4ParentsAndPreservesIdentity() {
        var model = new DiagramModel("Reference", List.of(
                new DiagramNode("a-b", "Same label", "Core Services", 1, true, 1),
                new DiagramNode("ab", "Same label", "Communications Services", 1, true, 2)),
                List.of(new DiagramEdge("r", "a-b", "ab", "uses", 1)), new DiagramLayout("LR", false));
        String dsl = assertTimeoutPreemptively(Duration.ofSeconds(2), () -> new StructurizrExportService().export(model));
        var parser = restrictedParser();
        try { parser.parse(dsl); } catch (Exception failure) { throw new AssertionError(failure); }
        assertThat(parser.getWorkspace().getModel().getElements()).hasSize(2)
                .extracting(e -> e.getProperties().get("taxonomy.id")).containsExactlyInAnyOrder("a-b", "ab");
        assertThat(parser.getWorkspace().getModel().getRelationships()).hasSize(1);
        assertThat(parser.getWorkspace().getViews().getCustomViews()).hasSize(1);
    }
}
