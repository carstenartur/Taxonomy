package com.taxonomy.portfolio.reformulation;

import com.taxonomy.dto.AnalysisResult;
import com.taxonomy.dto.FragmentProposal;
import com.taxonomy.dto.PreparedRelationGraph;
import com.taxonomy.dto.RelationOrigin;
import com.taxonomy.dto.RequirementArchitectureView;
import com.taxonomy.dto.RequirementElementView;
import com.taxonomy.dto.RequirementRelationshipView;
import com.taxonomy.dto.TaxonomyNodeDto;
import com.taxonomy.dto.TaxonomyResponsibilityLookup.Assignment;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.portfolio.dto.PortfolioDtos.*;
import com.taxonomy.portfolio.model.PortfolioTypes.AnalysisStatus;
import com.taxonomy.portfolio.model.PortfolioTypes.MappingOrigin;
import com.taxonomy.portfolio.service.PortfolioJsonCodec;
import com.taxonomy.reformulation.ReformulationBaseline;
import com.taxonomy.reformulation.Statement.SourceSpan;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FrozenReformulationResponsibilityTest {
    private static RequirementRelationshipView proposal(String source, String target, String type, String id) {
        var relation = new RequirementRelationshipView();
        relation.setSourceCode(source);
        relation.setTargetCode(target);
        relation.setRelationType(type);
        relation.setOrigin(RelationOrigin.FRAGMENT_PROPOSAL);
        relation.setPresenceReason("Review " + id);
        relation.setDerivationReason("Rationale " + id);
        relation.setIncludedBecause("Reason " + id);
        var hypothesis = new PreparedRelationGraph.Hypothesis(id, source, "source", target, "target",
                type, List.of(), List.of(), "Rationale " + id, "preparation", "revision", "model", "policy");
        relation.setFragmentProposal(new FragmentProposal("example", "1", "role", new SourceSpan(0, 8, "Original"),
                "target", new SourceSpan(9, 20, "requirement"), hypothesis));
        return relation;
    }

    @ParameterizedTest
    @CsvSource({"false,false,false", "true,false,false", "false,true,false", "false,false,true"})
    void frozenArchitectureRetainsResponsibilityAndConsistentCatalogueIdentity(boolean conflictingUuid, boolean candidate, boolean fragment) {
        var json = new PortfolioJsonCodec(JsonMapper.builder().build());
        var scope = new ReformulationBaseline.Scope("repo", "workspace", "draft", 1L, 2L);
        var source = new ReformulationBaseline.Source(scope, 3L, "Original requirement");
        var responsibility = new Assignment("unit-42", "Operations team", "CP-1000");
        var node = new TaxonomyNodeDto();
        node.setCode("CP-1023");
        node.setNameEn("Capability A");
        node.setDescriptionEn("A capability from the frozen catalogue.");
        node.setTaxonomyRoot("CP");
        node.setLevel(1);
        node.setUuid("76ac92c2-fe90-4bc2-9f7c-4ec1ca901f34");
        var element = new RequirementElementView();
        element.setNodeCode(node.getCode());
        element.setResponsibility(responsibility);
        if (conflictingUuid) element.setCatalogueUuid("0a5bc58c-c75c-4dc3-8768-ec49423e5aa2");
        var target = new TaxonomyNodeDto();
        target.setCode("CR-2");
        target.setNameEn("Service B");
        target.setLevel(3);
        var fallback = new RequirementRelationshipView();
        fallback.setSourceCode(target.getCode());
        fallback.setTargetCode(node.getCode());
        fallback.setRelationType("SUPPORTS");
        fallback.setPropagatedRelevance(candidate || fragment ? 0 : .48);
        var view = new RequirementArchitectureView();
        view.setIncludedRelationships(fragment ? List.of(
                proposal(target.getCode(), node.getCode(), "SUPPORTS", "view-1"),
                proposal(node.getCode(), target.getCode(), "CONSUMES", "edge-6"),
                proposal(node.getCode(), target.getCode(), "CONSUMES", "view-3")) : List.of(fallback));
        view.setIncludedElements(List.of(element));
        var analysis = new AnalysisResult(Map.of(), List.of(node, target));
        if (candidate) analysis.setCandidateCohortSize(2);
        analysis.setArchitectureView(view);
        var mapping = new ElementMappingView(4L, "snapshot", node.getCode(), "Capability A", "CP",
                candidate ? 0 : 70, candidate ? 0 : .7, .9, null, null, null, true, null, null, null, null, null, null);
        var targetMapping = new ElementMappingView(5L, "snapshot", target.getCode(), "Service B", "CR",
                0, 0, 0, fragment ? MappingOrigin.FRAGMENT_PROPOSAL : null, null, null, true, null, null, null, null, null, null);
        var mapped = new RelationMappingView(6L, "snapshot", node.getCode(), target.getCode(), "CONSUMES",
                fragment ? RelationOrigin.FRAGMENT_PROPOSAL.name() : null, "impact", 0, 0, null, null, null, null, null);
        var summary = new SnapshotSummary("snapshot", 1L, 2L, "REQ-2", 3L, 1, "job", AnalysisStatus.SUCCESS,
                "provider", "model", "taxonomy-digest", null, "workspace", "draft", null, null, 0, 0, null);
        var detail = new SnapshotDetail(summary, analysis, null, null, null, List.of(mapping, targetMapping), List.of(mapped));
        var version = new RequirementVersionView(3L, 1, source.text(), StableIdentityHash.sha256(source.text()), null, null, null, null);
        var project = new ProjectView(1L, "PRJ-1", "Project", null, null, null, "workspace",
                null, null, null, null, null, null, 1, 0, 0);
        var snapshot = new ReformulationBaseline.Snapshot(scope, "snapshot", 3L, json.write(analysis));
        var baseline = ReformulationBaseline.freeze(source, snapshot, Map.of(
                "snapshotDetail", json.write(detail),
                "catalogue", json.write(analysis.getTree()),
                "elementMappings", json.write(detail.elementMappings()),
                "relationMappings", json.write(detail.relationMappings()),
                "sourceVersion", json.write(version),
                "project", json.write(project)), "en", "1");

        var architecture = new FrozenReformulationArchitectureAssembler(json).assemble(baseline);
        var graph = architecture.graph();
        var assigned = graph.nodes().stream().filter(n -> n.id().equals(node.getCode())).findFirst().orElseThrow();
        var service = graph.nodes().stream().filter(n -> n.id().equals(target.getCode())).findFirst().orElseThrow();
        assertEquals(1, assigned.depth());
        assertEquals(3, service.depth());
        assertEquals(!candidate, assigned.relevanceRecorded());
        assertEquals(!candidate && !fragment, service.relevanceRecorded());
        assertEquals(fragment, service.fragmentProposal() != null);
        assertEquals(fragment ? "Fragment proposal · Service B" : "Service B", service.label());
        assertEquals(candidate ? 0 : .7, assigned.relevance());
        assertEquals(fragment ? 3 : 2, graph.edges().size());
        for (var edge : graph.edges()) {
            assertEquals(!candidate && !fragment, edge.relevanceRecorded());
            if (fragment) {
                assertEquals(RelationOrigin.FRAGMENT_PROPOSAL, edge.metadata().origin());
                assertEquals(true, edge.metadata().proposed());
                assertEquals(false, edge.metadata().aiProposed());
                assertEquals("Review " + edge.id(), edge.metadata().presenceReason());
                assertEquals("Rationale " + edge.id(), edge.metadata().derivationReason());
                assertEquals("Reason " + edge.id(), edge.metadata().includedBecause());
                assertEquals(edge.id(), edge.metadata().fragmentProposal().hypothesis().id());
                assertEquals("requirement", edge.metadata().fragmentProposal().targetEvidence().exactText());
                assertTrue(architecture.relationDetails().stream().anyMatch(explanation ->
                        explanation.contains("Rationale " + edge.id()) && explanation.contains("Reason " + edge.id())));
            }
        }
        assertEquals(candidate || fragment ? 0 : .48, graph.edges().stream().filter(e -> e.relationType().equals("SUPPORTS"))
                .findFirst().orElseThrow().relevance());
        assertEquals(responsibility, assigned.responsibility());
        assertEquals("Capability A", assigned.label());
        assertEquals(conflictingUuid ? null : node.getUuid(), assigned.catalogueUuid());
        assertEquals(conflictingUuid ? null : com.taxonomy.dto.CatalogueTerm.from(node), assigned.catalogueTerm());
    }
}
