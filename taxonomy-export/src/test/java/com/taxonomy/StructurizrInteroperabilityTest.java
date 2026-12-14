package com.taxonomy;

import com.structurizr.dsl.Features;
import com.structurizr.dsl.StructurizrDslParser;
import com.structurizr.view.AutomaticLayout.RankDirection;
import com.structurizr.view.LineStyle;
import com.taxonomy.diagram.*;
import com.taxonomy.dto.RelationOrigin;
import com.taxonomy.dto.RelationSearchModel.*;
import com.taxonomy.dto.TaxonomyResponsibilityLookup.Assignment;
import com.taxonomy.export.DiagramPresentation;
import com.taxonomy.export.StructurizrExportService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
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
    @NullAndEmptySource
    @ValueSource(strings = {" ", "\t\r\n"})
    void officialParserAcceptsAbsentOptionalNodeProperties(String absent) throws Exception {
        var node = new DiagramNode("A", absent, absent, 0, true, 1, 0, false, absent, false);
        var parser = restrictedParser();

        parser.parse(new StructurizrExportService().export(
                new DiagramModel("Optional node fields", List.of(node), List.of(), null)));

        var restored = parser.getWorkspace().getModel().getElements().iterator().next();
        assertThat(restored.getName()).isEqualTo("A");
        assertThat(restored.getProperties()).containsEntry("taxonomy.id", "A")
                .containsEntry("taxonomy.relevance", "0.0")
                .containsEntry("taxonomy.depth", "0")
                .containsEntry("taxonomy.selectedForImpact", "false")
                .doesNotContainKeys("taxonomy.label", "taxonomy.sourceType", "taxonomy.sourceParentId");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "\t\r\n"})
    void officialParserRetainsEvidenceWhenOptionalConditionsAreAbsent(String absent) throws Exception {
        var source = new Node("A", "CP", "Quellfunktion", "Katalogbeschreibung\nmit \"Originalbeleg\"", false,
                "Vollständiger Quellkontext\nCP: Fähigkeiten");
        var target = new Node("B", "IP", "Ergebnis", "Zielbeschreibung <&>", false);
        String quote = "  F2: Bearbeitung dokumentieren.\nDie Quelle bleibt unverändert.  ";
        String condition = "  Nur nach Freigabe \"A\"\n  im Referat <Nord>  ";
        var unconditional = new Contribution(source, "Bearbeitung dokumentieren", quote, absent);
        var conditional = new Contribution(source, "Freigegebenes Ergebnis übergeben", quote, condition);
        var withoutCondition = new Decision(target.id(), Outcome.VERIFIED, "Ergebnis aufnehmen", quote,
                Necessity.REQUIRED, absent, absent, "Durch F2 belegt", absent);
        var withCondition = new Decision(target.id(), Outcome.VERIFIED, "Ergebnis veröffentlichen", quote,
                Necessity.REQUIRED, condition, absent, "Freigabe erforderlich", absent);
        var metadata = new DiagramRelationMetadata(null, RelationOrigin.LLM_SUPPORTED, 0d, absent,
                "Separat an der Quelle geprüft", absent, null, List.of(
                new Edge(unconditional, target, "PRODUCES", Direction.OUTGOING, withoutCondition),
                new Edge(conditional, target, "PRODUCES", Direction.OUTGOING, withCondition)));
        var model = new DiagramModel("Recorded evidence", List.of(
                new DiagramNode(source.id(), source.name(), "Capabilities", 1, true, 1),
                new DiagramNode(target.id(), target.name(), "Information Products", 1, false, 2)),
                List.of(new DiagramEdge("edge", source.id(), target.id(), "PRODUCES", 0, absent, metadata)), null);
        var parser = restrictedParser();

        parser.parse(new StructurizrExportService().export(model));

        assertThat(parser.getWorkspace().getModel().getElements()).hasSize(2);
        assertThat(parser.getWorkspace().getModel().getRelationships()).hasSize(1);
        var properties = parser.getWorkspace().getModel().getRelationships().iterator().next().getProperties();
        assertThat(properties).containsEntry("taxonomy.id", "edge")
                .containsEntry("taxonomy.provenance.origin", "LLM_SUPPORTED")
                .containsEntry("taxonomy.provenance.confidence", "0.0")
                .containsEntry("taxonomy.provenance.evidenceCount", "2.0")
                .containsEntry("taxonomy.provenance.derivationReason", metadata.derivationReason())
                .doesNotContainKeys("taxonomy.relationCategory", "taxonomy.provenance.includedBecause",
                        "taxonomy.provenance.presenceReason", "taxonomy.provenance.evidence.0.contribution.condition",
                        "taxonomy.provenance.evidence.0.decision.condition");
        for (int index = 0; index < 2; index++) {
            String prefix = "taxonomy.provenance.evidence." + index + ".";
            assertThat(properties).containsEntry(prefix + "contribution.source.id", source.id())
                    .containsEntry(prefix + "contribution.source.description", source.description())
                    .containsEntry(prefix + "contribution.source.assessedSourceDescription", source.assessedSourceDescription())
                    .containsEntry(prefix + "contribution.text", metadata.requirementEvidence().get(index).contribution().text())
                    .containsEntry(prefix + "contribution.quote", quote)
                    .containsEntry(prefix + "target.id", target.id())
                    .containsEntry(prefix + "target.description", target.description())
                    .containsEntry(prefix + "decision.quote", quote)
                    .containsEntry(prefix + "decision.outcome", "VERIFIED")
                    .doesNotContainKeys(prefix + "decision.alternativeGroup", prefix + "decision.question");
        }
        assertThat(properties).containsEntry("taxonomy.provenance.evidence.1.contribution.condition", condition)
                .containsEntry("taxonomy.provenance.evidence.1.decision.condition", condition);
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
