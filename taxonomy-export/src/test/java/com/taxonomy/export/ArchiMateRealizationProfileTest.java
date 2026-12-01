package com.taxonomy.export;

import com.taxonomy.archimate.*;
import com.taxonomy.archimate.exchange.*;
import com.taxonomy.diagram.*;
import com.taxonomy.dto.RelationOrigin;
import com.taxonomy.dto.RelationSearchModel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The repository's passive REALIZES is not the native ArchiMate Realization order. */
class ArchiMateRealizationProfileTest {
    private final ArchiMateDiagramService converter = new ArchiMateDiagramService();
    private final ArchiMateXmlExporter exporter = new ArchiMateXmlExporter();
    private final ArchiMateExchangeReader reader = new ArchiMateExchangeReader();

    @ParameterizedTest
    @CsvSource({
            "Capabilities,Core Services,TechnologyService",
            "Capabilities,CoreService,TechnologyService",
            "Capabilities,Services,ApplicationService",
            "Capabilities,COI Services,BusinessService"
    })
    void v4ProjectsPassiveRealizesFromServiceToCapabilityAndRestoresOriginalEndpoints(
            String capabilityType, String serviceType, String nativeServiceType) {
        // CP -> CR is the canonical metamodel pair. The other service categories
        // exercise supported neutral export mappings, not additional authoring rules.
        var graph = graph(capabilityType, serviceType, "REALIZES", null);
        var model = converter.convert(graph);
        assertEquals("taxonomy-archimate-3.1-v4", model.properties().get("taxonomy.mappingProfile").value());
        assertEquals("CP-1", model.relationships().getFirst().sourceId());
        assertEquals("CR-1", model.relationships().getFirst().targetId());
        assertEquals(nativeServiceType, model.elements().getLast().archiMateType());
        assertEquals("MAPPED", relationshipLoss(model).kind());

        byte[] bytes = exporter.export(model);
        var xml = ArchiMateSchema.parse(bytes);
        var relation = first(xml, "relationship");
        assertEquals("Realization", ArchiMateExchangeReader.type(relation));
        assertEquals(ArchiMateIds.id("element", "CR-1"), relation.getAttribute("source"));
        assertEquals(ArchiMateIds.id("element", "CP-1"), relation.getAttribute("target"));
        assertFalse(relation.hasAttribute("isDirected"));
        var connection = first(xml, "connection");
        assertEquals(ArchiMateIds.id("node", "layered", "CR-1"), connection.getAttribute("source"));
        assertEquals(ArchiMateIds.id("node", "layered", "CP-1"), connection.getAttribute("target"));
        var nativeBends = ArchiMateExchangeReader.children(connection, "bendpoint").stream()
                .map(point -> new ArchiMateViewConnection.Bendpoint(Integer.parseInt(point.getAttribute("x")),
                        Integer.parseInt(point.getAttribute("y")))).toList();
        var canonicalBends = model.view().connections().getFirst().bendpoints();
        assertFalse(canonicalBends.isEmpty(), "The cross-layer edge must exercise route reversal");
        assertEquals(canonicalBends.reversed(), nativeBends);
        var restored = reader.read(bytes);
        assertEquals(model, restored);
        assertEquals(graph, reader.toDiagram(restored));
        assertArrayEquals(bytes, exporter.export(restored));
    }

    @Test
    void originalScopedEvidenceRetainsItsCapabilityAndServiceAfterNativeReversal() {
        var capability = new RelationSearchModel.Node("CP-1", "CP", "Process requests", "Capability", false);
        var service = new RelationSearchModel.Node("CR-1", "CR", "Background processing", "Core service", false);
        var contribution = new RelationSearchModel.Contribution(capability, "Accept queued work",
                "Work must complete asynchronously", "");
        var decision = new RelationSearchModel.Decision(service.id(), RelationSearchModel.Outcome.VERIFIED,
                "Execute background jobs", "Work must complete asynchronously", RelationSearchModel.Necessity.REQUIRED,
                "", "", "This service realizes the selected capability", "");
        var evidence = new RelationSearchModel.Edge(contribution, service, "REALIZES",
                RelationSearchModel.Direction.OUTGOING, decision);
        var metadata = new DiagramRelationMetadata(42L, RelationOrigin.LLM_SUPPORTED, .8,
                "Scoped service contribution", null, null, null, List.of(evidence));
        var graph = graph("Capabilities", "Core Services", "REALIZES", metadata);
        var model = converter.convert(graph);
        byte[] bytes = exporter.export(model);
        assertEquals(ArchiMateIds.id("element", "CR-1"), first(ArchiMateSchema.parse(bytes), "relationship").getAttribute("source"));

        var restoredGraph = reader.toDiagram(reader.read(bytes));
        assertEquals(graph, restoredGraph);
        var restoredEdge = restoredGraph.edges().getFirst();
        assertEquals("CP-1", restoredEdge.sourceId());
        assertEquals("CR-1", restoredEdge.targetId());
        assertEquals(metadata, restoredEdge.metadata());
        assertEquals(evidence, restoredEdge.metadata().requirementEvidence().getFirst());
    }

    @ParameterizedTest
    @CsvSource({"Capabilities,Capabilities", "Core Services,Information Products", "Core Services,Core Services"})
    void unavailableRealizationPairsRemainDirectedReportedAssociationsInOriginalOrder(String from, String to) {
        // Handcrafted export input probes the bounded fallback; it does not expand canonical REALIZES legality.
        var graph = graph(from, to, "REALIZES", null);
        var model = converter.convert(graph);
        assertEquals("Association", model.relationships().getFirst().archiMateType());
        assertEquals("APPROXIMATED", relationshipLoss(model).kind());
        assertTrue(relationshipLoss(model).rationale().contains("Realization"));
        var nativeRelation = first(ArchiMateSchema.parse(exporter.export(model)), "relationship");
        assertEquals("true", nativeRelation.getAttribute("isDirected"));
        assertEquals(ArchiMateIds.id("element", "CP-1"), nativeRelation.getAttribute("source"));
        assertEquals(ArchiMateIds.id("element", "CR-1"), nativeRelation.getAttribute("target"));
        assertEquals(model, reader.read(exporter.export(model)));
        assertEquals(graph, reader.toDiagram(reader.read(exporter.export(model))));
    }

    @ParameterizedTest
    @ValueSource(strings = {"FULFILLS", "IMPLEMENTS"})
    void activeRealizationMappingsKeepTheirOriginalNativeDirection(String taxonomyType) {
        var graph = graph("Core Services", "Capabilities", taxonomyType, null);
        var model = converter.convert(graph);
        var nativeRelation = first(ArchiMateSchema.parse(exporter.export(model)), "relationship");
        assertEquals("Realization", ArchiMateExchangeReader.type(nativeRelation));
        assertEquals(ArchiMateIds.id("element", "CP-1"), nativeRelation.getAttribute("source"));
        assertEquals(ArchiMateIds.id("element", "CR-1"), nativeRelation.getAttribute("target"));
        assertEquals(graph, reader.toDiagram(reader.read(exporter.export(model))));
    }

    @ParameterizedTest
    @CsvSource({"taxonomy-archimate-3.1-v2,Realization,MAPPED", "taxonomy-archimate-3.1-v3,Association,APPROXIMATED"})
    void historicalRealizesProfilesKeepTheirOriginalMeaningDirectionAndLossReport(
            String version, String nativeType, String kind) {
        var graph = graph("Capabilities", "Core Services", "REALIZES", null);
        var current = converter.convert(graph);
        var properties = new LinkedHashMap<>(current.properties());
        properties.put("taxonomy.mappingProfile", ArchiMateProperty.text(version));
        var relation = current.relationships().getFirst();
        var historicalRelation = new ArchiMateRelationship(relation.id(), relation.sourceId(), relation.targetId(),
                nativeType, null, relation.name(), relation.properties());
        var mapping = ArchiMateExchangeProfile.relationship(version, "REALIZES",
                ArchiMateExchangeProfile.element("Capabilities"), ArchiMateExchangeProfile.element("Core Services"));
        assertEquals(nativeType, mapping.targetType());
        assertEquals(kind, mapping.kind());
        var losses = new ArrayList<>(current.losses().stream().filter(loss -> !"relationship".equals(loss.scope())).toList());
        losses.add(new ArchiMateLoss("relationship", relation.id(), "type", kind, mapping.rationale()));
        var historical = new ArchiMateModel(current.id(), current.title(), current.elements(), List.of(historicalRelation),
                current.organizations(), current.views(), properties, losses);

        byte[] bytes = exporter.export(historical);
        var nativeRelation = first(ArchiMateSchema.parse(bytes), "relationship");
        assertEquals(ArchiMateIds.id("element", "CP-1"), nativeRelation.getAttribute("source"));
        assertEquals(ArchiMateIds.id("element", "CR-1"), nativeRelation.getAttribute("target"));
        assertEquals("Association".equals(nativeType), "true".equals(nativeRelation.getAttribute("isDirected")));
        var restored = reader.read(bytes);
        assertEquals(historical, restored);
        assertEquals(graph, reader.toDiagram(restored));
        assertEquals(losses, restored.losses());
        assertArrayEquals(bytes, exporter.export(restored));
    }

    private static ArchiMateLoss relationshipLoss(ArchiMateModel model) {
        return model.losses().stream().filter(loss -> "relationship".equals(loss.scope())).findFirst().orElseThrow();
    }

    private static DiagramModel graph(String from, String to, String relationType, DiagramRelationMetadata metadata) {
        return new DiagramModel("Realization direction", List.of(
                new DiagramNode("CP-1", "Source", from, .9, true, 1),
                new DiagramNode("between", "Intermediate title", "Core Services", .4, false, 2),
                new DiagramNode("CR-1", "Target", to, .8, false, 3)),
                List.of(new DiagramEdge("realizes", "CP-1", "CR-1", relationType, .8, "trace", metadata)),
                new DiagramLayout("LR", true));
    }

    private static Element first(Document xml, String tag) {
        return (Element) xml.getElementsByTagNameNS(ArchiMateSchema.NAMESPACE, tag).item(0);
    }
}
