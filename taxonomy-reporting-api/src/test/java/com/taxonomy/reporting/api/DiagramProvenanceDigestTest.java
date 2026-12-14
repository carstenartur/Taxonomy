package com.taxonomy.reporting.api;
import com.taxonomy.diagram.*;
import com.taxonomy.dto.*;
import com.taxonomy.reporting.api.document.ArchitectureReportDocument;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
class DiagramProvenanceDigestTest {
    @Test void fragmentRationaleChangesTheFrozenDigest() {
        var before = new DiagramNode.FragmentProposal("Role A", "Pending");
        var after = new DiagramNode.FragmentProposal("Role B", "Pending");
        assertNotEquals(fragmentDigest(before), fragmentDigest(after));
        assertNotEquals(fragmentDigest(before), fragmentDigest(null));
    }

    private static String fragmentDigest(DiagramNode.FragmentProposal proposal) {
        var node = new DiagramNode("CR-1002", "Storage", "Core Services", 0, false, 3,
                2, false, null, false, null, new DiagramNode.MissingMeasurements(true, false),
                null, null, null, proposal);
        return ArchitectureReportDocument.graphSha256(new DiagramModel("T", List.of(node), List.of(), null));
    }

    @Test void fragmentDependencyDigestBindsBothQuotesAndTheHypothesis() {
        String original = dependencyDigest("email", "archive", "H-42");
        assertNotEquals(original, dependencyDigest("Email", "archive", "H-42"));
        assertNotEquals(original, dependencyDigest("email", "Archive", "H-42"));
        assertNotEquals(original, dependencyDigest("email", "archive", "H-43"));
    }

    private static String dependencyDigest(String source, String target, String id) {
        var h = new PreparedRelationGraph.Hypothesis(id, "CP-1", "source", "CR-1", "target", "REALIZES",
                List.of(), List.of(), "rationale", "preparation", "revision", "model", "policy");
        var proposal = new FragmentProposal("mail", "v6", "app",
                new com.taxonomy.reformulation.Statement.SourceSpan(0, 5, source), "storage",
                new com.taxonomy.reformulation.Statement.SourceSpan(6, 13, target), h);
        return hash(edge("one", new DiagramRelationMetadata(null, RelationOrigin.FRAGMENT_PROPOSAL,
                null, null, null, null, null, List.of(), true, proposal)));
    }

    @Test void retainedCatalogueUuidChangesTheDigestAndMustMatchTheScene() {
        var plain = graphWithResponsibility(null);
        var source = plain.nodes().getFirst();
        var node = new DiagramNode(source.id(), source.label(), source.type(), source.relevance(), source.anchor(),
                source.layer(), source.depth(), source.selectedForImpact(), null, false, null, null,
                "78505b43-d4b8-4d10-8546-b9ecc42f9803");
        var graph = new DiagramModel(plain.title(), List.of(node), List.of(), plain.layout());
        assertNotEquals(ArchitectureReportDocument.graphSha256(plain), ArchitectureReportDocument.graphSha256(graph));
        var withoutUuid = new DiagramSceneNode(node.id(), node.label(), node.type(), node.relevance(), node.anchor(),
                node.layer(), node.depth(), node.selectedForImpact(), null, false, 0, 0, 100, 100);
        var scene = new DiagramScene("T", 200, 200, "LR", List.of(withoutUuid), List.of());
        assertThrows(IllegalArgumentException.class,
                () -> com.taxonomy.reporting.api.document.ArchitectureEvidence.validateEvidence(graph, scene));
    }

    @Test void capturedResponsibilityParticipatesInTheFrozenGraphDigest() {
        var original = new TaxonomyResponsibilityLookup.Assignment("unit-42", "Operations", "CP-1000");
        var renamed = new TaxonomyResponsibilityLookup.Assignment("unit-42", "Internal operations", "CP-1000");
        var reassigned = new TaxonomyResponsibilityLookup.Assignment("unit-99", "Operations", "CP-1000");
        var differentSource = new TaxonomyResponsibilityLookup.Assignment("unit-42", "Operations", "CP-1023");
        var oldGraph = graphWithResponsibility(null);
        var retained = graphWithResponsibility(original);

        assertNotEquals(ArchitectureReportDocument.graphSha256(oldGraph), ArchitectureReportDocument.graphSha256(retained));
        for (var changed : List.of(renamed, reassigned, differentSource)) {
            assertNotEquals(ArchitectureReportDocument.graphSha256(retained),
                    ArchitectureReportDocument.graphSha256(graphWithResponsibility(changed)));
        }
        assertEquals(original.color(), renamed.color());
    }

    private static DiagramModel graphWithResponsibility(TaxonomyResponsibilityLookup.Assignment assignment) {
        var node = new DiagramNode("CP-1023", "Capability A", "Capabilities", .8, true, 1, 2, true, null, false, assignment);
        return new DiagramModel("T", List.of(node), List.of(), new DiagramLayout("LR", true));
    }

    @Test void metadataOnlyChangesAreEvidenceChangesAndOrderingIsDeterministic() {
        var derived = metadata(RelationOrigin.IMPACT_DERIVED, "rationale");
        var proposed = metadata(RelationOrigin.LLM_SUPPORTED, "rationale");
        var changedReason = metadata(RelationOrigin.IMPACT_DERIVED, "changed rationale");
        var one = edge("one", derived); var two = edge("two", proposed);
        assertNotEquals(hash(one), hash(edge("one", proposed)));
        assertNotEquals(hash(one), hash(edge("one", changedReason)));
        assertEquals(hash(one, two), hash(two, one));
    }
    @Test void sceneMustPreserveTheSameRecordedRelationshipEvidence() {
        var m = metadata(RelationOrigin.LLM_SUPPORTED, "rationale");
        var node = new DiagramNode("CP-1", "Source", "Capability", .8, false, 1);
        var graph = new DiagramModel("T", List.of(node),
            List.of(new DiagramEdge("one", "CP-1", "CP-1", "REALIZES", .8, "impact", m)), new DiagramLayout("LR", true));
        var sceneNode = new DiagramSceneNode(node.id(), node.label(), node.type(), node.relevance(), node.anchor(),
            node.layer(), node.depth(), node.selectedForImpact(), node.parentId(), node.container(), 0, 0, 238, 82);
        var same = new DiagramScene("T", 760, 420, "LR", List.of(sceneNode),
            List.of(new DiagramSceneEdge("one", "CP-1", "CP-1", "REALIZES", .8, "impact", 0, 0, 0, 0, m)));
        assertDoesNotThrow(() -> com.taxonomy.reporting.api.document.ArchitectureEvidence.validateEvidence(graph, same));
        var missing = new DiagramScene("T", 760, 420, "LR", List.of(sceneNode),
            List.of(new DiagramSceneEdge("one", "CP-1", "CP-1", "REALIZES", .8, "impact", 0, 0, 0, 0)));
        assertThrows(IllegalArgumentException.class, () -> com.taxonomy.reporting.api.document.ArchitectureEvidence.validateEvidence(graph, missing));
    }
    @Test void scopedEvidenceOrderIsStableButExactQuoteChangesTheDigest() {
        var source = new RelationSearchModel.Node("CP-1", "CP", "Source", "source description", false);
        var target = new RelationSearchModel.Node("CR-1", "CR", "Target", "target description", false);
        var first = new RelationSearchModel.Edge(new RelationSearchModel.Contribution(source, "contribution", "quote one", "condition"),
                target, "REALIZES", RelationSearchModel.Direction.OUTGOING, null);
        var second = new RelationSearchModel.Edge(new RelationSearchModel.Contribution(source, "contribution", "quote two", "condition"),
                target, "REALIZES", RelationSearchModel.Direction.OUTGOING, null);
        var forward = new DiagramRelationMetadata(null, null, null, null, null, null, null, List.of(first, second));
        var reverse = new DiagramRelationMetadata(null, null, null, null, null, null, null, List.of(second, first));
        var changed = new DiagramRelationMetadata(null, null, null, null, null, null, null, List.of(first, first));
        assertEquals(hash(edge("one", forward)), hash(edge("one", reverse)));
        assertNotEquals(hash(edge("one", forward)), hash(edge("one", changed)));
        assertEquals("e4989f9744e906595318a77909379383cc3987902226c383b993a53c055a180d",
                hash(new DiagramEdge("one", "CP-1", "CR-1", "REALIZES", .8, "impact")));
    }
    private static DiagramRelationMetadata metadata(RelationOrigin origin, String reason) {
        return new DiagramRelationMetadata(42L, origin, .75, "included", reason, "present", null, List.of());
    }
    private static DiagramEdge edge(String id, DiagramRelationMetadata m) {
        return new DiagramEdge(id, "CP-1", "CR-1", "REALIZES", .8, "impact", m);
    }
    private static String hash(DiagramEdge... edges) {
        return ArchitectureReportDocument.graphSha256(new DiagramModel("T", List.of(), List.of(edges), new DiagramLayout("LR", true)));
    }
}
