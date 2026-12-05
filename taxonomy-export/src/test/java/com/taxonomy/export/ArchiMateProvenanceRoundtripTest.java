package com.taxonomy.export;

import com.taxonomy.archimate.exchange.*;
import com.taxonomy.diagram.*;
import com.taxonomy.dto.*;
import com.taxonomy.model.SeedType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.nio.charset.StandardCharsets;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

/** Real normative XML must preserve the same frozen evidence as the neutral diagram. */
class ArchiMateProvenanceRoundtripTest {
    private final ArchiMateDiagramService converter = new ArchiMateDiagramService();
    private final ArchiMateXmlExporter exporter = new ArchiMateXmlExporter();
    private final ArchiMateExchangeReader reader = new ArchiMateExchangeReader();

    @Test void typedHandoffAndIndependentConfirmationSurviveTheActualXml() {
        var actor = new RelationSearchModel.Node("CP-1", "CP", "Office", "", false);
        var object = new RelationSearchModel.Node("CR-1", "CR", "Record", "", false);
        var guard = new RelationSearchModel.Handoff.Branch("the office approves", false, "Without approval");
        var h = new RelationSearchModel.Handoff("Notify the applicant", "Office", "Record", "reviewed", "held",
                object.id(), "USES", RelationSearchModel.Direction.OUTGOING, RelationSearchModel.Direction.INCOMING,
                RelationSearchModel.Handoff.Position.END, guard);
        var c = new RelationSearchModel.Contribution(actor, "Record the decision", "Without approval", "Without approval", h, "a".repeat(64));
        var decision = new RelationSearchModel.Decision(object.id(), RelationSearchModel.Outcome.VERIFIED, "Hold",
                "Without approval", RelationSearchModel.Necessity.REQUIRED, "Without approval", "", "Held in scope", "").withHandoffConfirmation(true);
        var edge = new RelationSearchModel.Edge(c, object, "USES", RelationSearchModel.Direction.OUTGOING, decision);
        var metadata = new DiagramRelationMetadata(null, RelationOrigin.LLM_SUPPORTED, null, "included", "", "", null, List.of(edge));
        var xml = exporter.export(converter.convert(graph(metadata)));
        var restored = reader.toDiagram(reader.read(xml));
        assertEquals(List.of(edge), restored.edges().getFirst().metadata().requirementEvidence());
    }

    @Test void fullProvenanceSurvivesRepeatedActualXmlRoundTrips() {
        var source = new RelationSearchModel.Node("CP-1", "CP", "Source 漢字", "description\r\n<&>", false);
        var target = new RelationSearchModel.Node("CR-1", "CR", "Target", "description", true);
        var contribution = new RelationSearchModel.Contribution(source, "scoped contribution", "Exact original quote <&>\r\n", "source condition");
        var decision = new RelationSearchModel.Decision("CR-1", RelationSearchModel.Outcome.VERIFIED,
                "decision contribution", "decision quote", RelationSearchModel.Necessity.ALTERNATIVE,
                "decision condition", "alternative group", "specific rationale", "open question");
        var outgoing = new RelationSearchModel.Edge(contribution, target, "USES", RelationSearchModel.Direction.OUTGOING, decision);
        var incoming = new RelationSearchModel.Edge(contribution, target, "SUPPORTS", RelationSearchModel.Direction.INCOMING,
                new RelationSearchModel.Decision(null, null, null, "", null, null, "", null, null));
        var metadata = new DiagramRelationMetadata(Long.MAX_VALUE, RelationOrigin.LLM_SUPPORTED, .123456789,
                "included <&>\r\n漢字", "derivation", "presence", SeedType.values()[0], List.of(outgoing, incoming,
                new RelationSearchModel.Edge(contribution, target, "USES", RelationSearchModel.Direction.OUTGOING, null)));
        var expected = graph(metadata);
        var model = converter.convert(expected);
        byte[] xml = exporter.export(model);
        for (int index = 0; index < 3; index++) {
            var restored = reader.read(xml);
            assertEquals(expected, reader.toDiagram(restored));
            assertEquals(model, restored);
            assertArrayEquals(xml, exporter.export(restored));
            model = restored;
        }
        String text = new String(xml, StandardCharsets.UTF_8);
        assertTrue(text.contains("taxonomy.provenance.origin"));
        assertTrue(text.contains("LLM_SUPPORTED"));
        assertTrue(text.contains("Exact original quote &lt;&amp;&gt;"));
    }

    @Test void absenceEmptyProvenanceAndExplicitZeroConfidenceRemainDifferent() {
        var absentConfidence = new DiagramRelationMetadata(null, null, null, "", null, null, null, List.of());
        var zeroConfidence = new DiagramRelationMetadata(null, RelationOrigin.SUGGESTED_CANDIDATE, 0d, null, "", null, null, List.of());
        for (var metadata : Arrays.asList(null, absentConfidence, zeroConfidence)) {
            var expected = graph(metadata);
            var restored = reader.toDiagram(reader.read(exporter.export(converter.convert(expected))));
            assertEquals(expected, restored);
        }
    }

    @ParameterizedTest @ValueSource(strings = {"source", "target", "both"})
    void optionalAssessedNodeContextSurvivesActualXmlAndSelectsAnExplicitProvenanceVersion(String captured) {
        String context = "Complete own description\r\nAssessed source hierarchy (relation-source-context-v1):\n  BP1000: Source <&> 漢字\n";
        var source = new RelationSearchModel.Node("CP-1", "CP", "Source", "Complete source + full ancestors", false,
                captured.equals("target") ? null : context);
        var target = new RelationSearchModel.Node("CR-1", "CR", "Target", "Complete target + full ancestors", false,
                captured.equals("source") ? null : context + "Target context.");
        var contribution = new RelationSearchModel.Contribution(source, "Source contribution", "Exact source quote\r\n", "source condition");
        var decision = new RelationSearchModel.Decision(target.id(), RelationSearchModel.Outcome.VERIFIED,
                "Target contribution", "Exact target quote", RelationSearchModel.Necessity.REQUIRED, "target condition", "", "Bounded support", "");
        var evidence = new RelationSearchModel.Edge(contribution, target, "SUPPORTS", RelationSearchModel.Direction.INCOMING, decision);
        var metadata = new DiagramRelationMetadata(null, RelationOrigin.LLM_SUPPORTED, null, "included", "derived", "present", null, List.of(evidence));
        var expected = graph(metadata);
        var model = converter.convert(expected);
        assertEquals("2", model.relationships().getFirst().properties().get("taxonomy.provenance.version").value());
        byte[] xml = exporter.export(model);
        for (int index = 0; index < 3; index++) {
            var restored = reader.read(xml);
            assertEquals(model, restored);
            assertEquals(expected, reader.toDiagram(restored));
            assertArrayEquals(xml, exporter.export(restored));
            model = restored;
        }
    }

    @Test void legacyNodeEvidenceKeepsItsOriginalVersionAndDoesNotInventAssessedContext() {
        var source = new RelationSearchModel.Node("CP-1", "CP", "Source", "Full source description", false);
        var target = new RelationSearchModel.Node("CR-1", "CR", "Target", "Full target description", false);
        var contribution = new RelationSearchModel.Contribution(source, "Contribution", "Quote", "");
        var edge = new RelationSearchModel.Edge(contribution, target, "USES", RelationSearchModel.Direction.OUTGOING, null);
        var metadata = new DiagramRelationMetadata(null, null, null, null, null, null, null, List.of(edge));
        var properties = ArchiMateRelationProvenance.write(metadata);
        assertEquals("1", properties.get("taxonomy.provenance.version").value());
        assertTrue(properties.keySet().stream().noneMatch(key -> key.endsWith("assessedSourceDescription")));
        assertEquals(metadata, ArchiMateRelationProvenance.read(properties));
    }

    @Test void malformedTypedProvenanceFailsRatherThanBeingSilentlyDiscarded() {
        var metadata = new DiagramRelationMetadata(42L, RelationOrigin.LLM_SUPPORTED, .75, null, null, null, null, List.of());
        var model = converter.convert(graph(metadata));
        for (var mutation : List.<java.util.function.Consumer<Map<String, com.taxonomy.archimate.ArchiMateProperty>>>of(
                p -> p.remove("taxonomy.provenance.version"),
                p -> p.put("taxonomy.provenance.version", com.taxonomy.archimate.ArchiMateProperty.text("future")),
                p -> p.put("taxonomy.provenance.confidence", com.taxonomy.archimate.ArchiMateProperty.text("0.75")),
                p -> p.put("taxonomy.provenance.confidence", new com.taxonomy.archimate.ArchiMateProperty("number", "1e400")),
                p -> p.put("taxonomy.provenance.relationId", new com.taxonomy.archimate.ArchiMateProperty("number", "42.5")),
                p -> p.put("taxonomy.provenance.origin", com.taxonomy.archimate.ArchiMateProperty.text("UNKNOWN_ORIGIN")),
                p -> p.put("taxonomy.provenance.evidenceCount", com.taxonomy.archimate.ArchiMateProperty.number(Integer.MAX_VALUE)),
                p -> p.put("taxonomy.provenance.evidence.0.type", com.taxonomy.archimate.ArchiMateProperty.text("orphan")),
                p -> p.put("taxonomy.provenance.futureField", com.taxonomy.archimate.ArchiMateProperty.text("unrepresented meaning")))) {
            var relationship = model.relationships().getFirst();
            var properties = new LinkedHashMap<>(relationship.properties());
            mutation.accept(properties);
            var changed = new com.taxonomy.archimate.ArchiMateRelationship(relationship.id(), relationship.sourceId(),
                    relationship.targetId(), relationship.archiMateType(), relationship.accessType(), relationship.name(), properties);
            var invalid = new com.taxonomy.archimate.ArchiMateModel(model.id(), model.title(), model.elements(),
                    List.of(changed), model.organizations(), model.views(), model.properties(), model.losses());
            byte[] xml = exporter.export(invalid);
            assertDoesNotThrow(() -> ArchiMateSchema.parse(xml));
            assertThrows(RuntimeException.class, () -> reader.read(xml));
        }
    }

    private static DiagramModel graph(DiagramRelationMetadata metadata) {
        return new DiagramModel("Frozen architecture", List.of(
                new DiagramNode("CP-1", "Source", "Capabilities", .8, true, 1),
                new DiagramNode("CR-1", "Target", "Core Services", .7, false, 2)),
                List.of(new DiagramEdge("e1", "CP-1", "CR-1", "USES", .8, "impact", metadata)), new DiagramLayout("LR", true));
    }
}
