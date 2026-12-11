package com.taxonomy.architecture.pipeline;

import com.taxonomy.architecture.service.RequirementArchitectureViewService;
import com.taxonomy.dto.AnalysisModelBinding;
import com.taxonomy.dto.RelationSearchReport;
import com.taxonomy.dto.RelationSearchModel.*;
import com.taxonomy.dto.RequirementArchitectureView;
import com.taxonomy.relations.service.AdmittedRelationRules;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.Map;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Real source and verified relations retained by a budget-stopped native analysis, without provider replay. */
class NativePreparedEvidenceProjectionTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test void preparedArchiveEvidenceSurvivesThePublicProjectionBoundary() throws Exception {
        var fixture = fixture();
        RequirementArchitectureView view;
        try (var binding = AdmittedRelationRules.open(fixture.binding())) {
            view = projector().buildFromEvidence(Map.of(), Map.of(), 30, fixture.report(), Set.of(), fixture.original());
        }

        assertEquals(Set.of("CR-1004", "BR-1292"), view.getIncludedElements().stream()
                .map(element -> element.getNodeCode()).collect(java.util.stream.Collectors.toSet()));
        assertEquals(1, view.getIncludedRelationships().size());
        var relation = view.getIncludedRelationships().getFirst();
        assertEquals("CR-1004", relation.getSourceCode());
        assertEquals("BR-1292", relation.getTargetCode());
        assertEquals("SUPPORTS", relation.getRelationType());
        assertEquals(6, relation.getRequirementEvidence().size(), "Both directions, required and optional scopes remain inspectable");
        assertSame(fixture.report(), view.getRelationSearchReport());
        assertEquals(fixture.original(), view.getOriginalRequirementText());
        assertEquals(6, fixture.report().sources().stream().mapToInt(source -> source.contributions().size()).sum(),
                "Archive duties are retained in full, independently of relation grouping");
        assertTrue(fixture.report().result().edges().stream().allMatch(edge ->
                !edge.evidence().preparedEvidence().isEmpty() && edge.evidence().preparedConditionsSupportedBy(fixture.original())));
    }

    @Test void allPublicOverloadsRetainTheSameSourceAndEvidence() throws Exception {
        var fixture = fixture();
        var service = projector();
        var minimal = service.buildFromEvidence(Map.of(), 30, fixture.report(), fixture.original());
        var withScores = service.buildFromEvidence(Map.of(), Map.of(), 30, fixture.report(), fixture.original());
        for (var view : java.util.List.of(minimal, withScores)) {
            assertEquals(fixture.original(), view.getOriginalRequirementText());
            assertEquals(6, view.getIncludedRelationships().getFirst().getRequirementEvidence().size());
        }
    }

    @Test void sourceRevisionMismatchCannotBeFixedByProjection() throws Exception {
        var fixture = fixture();
        for (String differentSource : java.util.List.of("", fixture.original().stripTrailing(), fixture.original() + " Changed.")) {
            var failure = assertThrows(IllegalArgumentException.class, () -> projector()
                    .buildFromEvidence(Map.of(), Map.of(), 30, fixture.report(), Set.of(), differentSource));
            assertTrue(failure.getMessage().contains("different original requirement"));
        }
    }

    @Test void aPreparedConditionWithoutSourceSupportStillFailsWithTheCorrectSourceRevision() throws Exception {
        var fixture = fixture();
        var original = fixture.report();
        var edge = original.result().edges().getFirst();
        var prepared = edge.evidence().preparedEvidence().getFirst();
        var claim = prepared.applicability().getFirst();
        var unsupported = new ConditionAssessment(claim.conditionIndex(), claim.disposition(),
                "Diese zusätzliche Bedingung steht nicht im Original.", claim.rationale());
        var decision = edge.evidence().withPreparedEvidence(List.of(new PreparedEvidence(prepared.hypothesis(), List.of(unsupported))));
        var changed = new Edge(edge.contribution(), edge.target(), edge.type(), edge.direction(), decision);
        var report = new RelationSearchReport(original.schemaVersion(), original.originalSha256(), original.policy(), original.sources(),
                new Result(List.of(changed), List.of(), List.of(), 0, 0, 0), 0, original.maxCalls(), 0, List.of(), "");

        var failure = assertThrows(IllegalArgumentException.class, () -> projector()
                .buildFromEvidence(Map.of(), Map.of(), 30, report, Set.of(), fixture.original()));
        assertTrue(failure.getMessage().contains("conditions lack support"));
    }

    private static RequirementArchitectureViewService projector() {
        return new RequirementArchitectureViewService(new ArchitectureViewPipeline(null, new ArchitecturePipelineInvariantValidator()));
    }

    private record Fixture(String original, AnalysisModelBinding binding, RelationSearchReport report) { }

    private static Fixture fixture() throws Exception {
        try (var input = NativePreparedEvidenceProjectionTest.class.getResourceAsStream("/architecture/native-archiving-evidence.json")) {
            assertNotNull(input);
            var root = JSON.readTree(input);
            var nodes = root.get("nodes");
            var report = root.get("report");
            for (var assessment : report.get("sources")) {
                ((ObjectNode) assessment).set("node", nodes.get(assessment.get("node").asString()));
                for (var contribution : assessment.get("contributions"))
                    ((ObjectNode) contribution).set("source", nodes.get(contribution.get("source").asString()));
            }
            for (var edge : report.get("result").get("edges")) {
                var contribution = (ObjectNode) edge.get("contribution");
                contribution.set("source", nodes.get(contribution.get("source").asString()));
                ((ObjectNode) edge).set("target", nodes.get(edge.get("target").asString()));
            }
            return new Fixture(root.get("originalRequirement").asString(),
                    JSON.treeToValue(root.get("binding"), AnalysisModelBinding.class),
                    JSON.treeToValue(report, RelationSearchReport.class));
        }
    }
}
