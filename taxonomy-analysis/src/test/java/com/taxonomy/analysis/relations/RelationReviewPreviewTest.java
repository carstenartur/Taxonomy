package com.taxonomy.analysis.relations;

import com.taxonomy.analysis.service.AnalysisProgressRegistry;
import com.taxonomy.dto.CandidateCohort;
import com.taxonomy.dto.RelationReviewPreview;
import com.taxonomy.dto.RelationSearchProgress;
import com.taxonomy.dsl.model.CatalogueDefinition;
import com.taxonomy.relations.service.RelationCompatibilityMatrix;
import com.taxonomy.workspace.service.WorkspaceContext;
import org.junit.jupiter.api.Test;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

import static com.taxonomy.dto.RelationSearchModel.*;
import static org.junit.jupiter.api.Assertions.*;

class RelationReviewPreviewTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Node SOURCE = new Node("BP-1", "BP", "Request", "Sensitive catalogue description", false);
    private static final Node TARGET = new Node("IP-1", "IP", "Record", "", false);
    private static final Contribution PART = new Contribution(SOURCE, "Keep records", "records", "if accepted");

    private static Edge edge(Outcome outcome) {
        return new Edge(PART, TARGET, "SUPPORTS", Direction.INCOMING, new Decision(TARGET.id(), outcome,
                "Preserves the record", "preserve", Necessity.OPTIONAL, "if signed", "", "For audit", ""));
    }

    @Test void onlyTheCurrentScopedRunExposesProvisionalEvidenceAndNeverTheCanonicalWorkPlan() {
        var registry = new AnalysisProgressRegistry(new StandardEnvironment());
        var scope = new WorkspaceContext("alice", "desk", "draft", "repo");
        try (var run = registry.open(null, "alice", scope, null)) {
            var nodes = List.of(SOURCE, TARGET);
            var routes = new RelationTargetRoutes(nodes, List.of(), new RelationCompatibilityMatrix(CatalogueDefinition.standard()), true, null);
            var plan = new RelationWorkPlan(nodes, routes, 10, true, CandidateCohort.REVIEW_POLICY);
            plan.assessed(new SourceAssessment(SOURCE, List.of(PART), "Requested", ""));
            var first = registry.snapshot(run.id(), "alice", scope).relationProgress();
            assertEquals("Requested", first.review().sources().getFirst().rationale());
            assertEquals("records", first.review().sources().getFirst().contributions().getFirst().quote());
            plan.verified(edge(Outcome.VERIFIED));
            plan.verified(edge(Outcome.VERIFIED));
            var current = registry.snapshot(run.id(), "alice", scope).relationProgress();
            assertTrue(first.review().result().edges().isEmpty(), "Published snapshots are immutable");
            assertEquals(1, current.review().result().edges().size());
            var finding = current.review().result().edges().getFirst();
            assertEquals(Direction.INCOMING, finding.direction());
            assertEquals("For audit", finding.evidence().rationale());
            assertEquals("if accepted", finding.contribution().condition());
            assertEquals("if signed", finding.evidence().condition());
            assertFalse(JSON.writeValueAsString(current).contains("Sensitive catalogue description"));
            assertEquals(current, JSON.readValue(JSON.writeValueAsBytes(current), RelationSearchProgress.class));
            assertNull(plan.snapshot().review());
            assertFalse(JSON.writeValueAsString(plan.snapshot()).contains("review"));
            assertNull(registry.recent("alice", scope, null, null).getFirst().relationProgress().review());
            assertThrows(ResponseStatusException.class, () -> registry.snapshot(run.id(), "bob", scope));
            assertThrows(ResponseStatusException.class, () -> registry.snapshot(run.id(), "alice",
                    new WorkspaceContext("alice", "desk", "main", "repo")));
            run.finish("SUCCESS");
            assertNull(registry.snapshot(run.id(), "alice", scope).relationProgress().review());
        }
    }

    @Test void aLargeReplacementWithdrawsTheOldReasonAndLeavesRoomForVerifiedRelationships() {
        var review = new LiveCandidateReview(CandidateCohort.REVIEW_POLICY);
        review.assessed(new SourceAssessment(SOURCE, List.of(PART), "Initial text", ""));
        review.verified(edge(Outcome.MATCH));
        assertTrue(review.snapshot().result().edges().isEmpty());
        review.assessed(new SourceAssessment(SOURCE, List.of(), "Ä".repeat(65_536), ""));
        review.verified(edge(Outcome.VERIFIED));
        RelationReviewPreview snapshot = review.snapshot();
        assertTrue(snapshot.truncated());
        assertTrue(snapshot.sources().isEmpty());
        assertEquals(1, snapshot.result().edges().size());
        assertSame(snapshot, review.snapshot(), "Repeated progress updates reuse the same immutable subset");
    }
}
