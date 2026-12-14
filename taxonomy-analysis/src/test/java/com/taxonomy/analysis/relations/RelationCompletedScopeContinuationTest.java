package com.taxonomy.analysis.relations;

import com.taxonomy.analysis.recovery.AnalysisCheckpointSession;
import com.taxonomy.dto.LlmCallDetail;
import com.taxonomy.dto.RelationSearchReport;
import com.taxonomy.relations.service.RelationCompatibilityMatrix;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.taxonomy.analysis.relations.RequirementRelationSearchContract.*;
import static com.taxonomy.dto.RelationSearchModel.*;
import static org.junit.jupiter.api.Assertions.*;

/** A completed target domain must not be traversed again on every bounded continuation. */
class RelationCompletedScopeContinuationTest {
    private static final Node SERVICES = new Node("CR", "CR", "Services", "Service category", true);
    private static final String OPEN_QUESTION = "Which service must support the requested evidence review?";

    @Test
    void completedTargetEvidenceIsRetainedWithoutLoadingItsCheckpointTreeAgain() {
        var fixture = new Fixture();
        RelationSearchReport first = fixture.run("original-provider");
        assertEquals(1, first.progress().completedSearches());
        assertEquals(1, first.progress().unresolvedSearches());
        assertEquals(1, first.result().edges().size());
        assertTrue(first.result().trace().stream().anyMatch(t -> t.targetId().equals("evidence")
                && t.outcome() == Outcome.VERIFIED));
        assertTrue(first.result().trace().stream().anyMatch(t -> t.targetId().equals("IP")
                && t.outcome() == Outcome.REJECT));

        fixture.previous = first;
        fixture.reads.clear();
        fixture.providerCalls = 0;
        RelationSearchReport resumed = fixture.run("original-provider");

        assertEquals(0, fixture.targetReads("IP"),
                "Completed positive and negative target evidence must survive without reloading every saved exchange");
        assertTrue(fixture.targetReads("CR") > 0, "Unresolved target work still goes through its durable journal");
        assertEquals(0, fixture.providerCalls, "An accepted clarification is retained without another model request");
        assertEquals(first.result().edges(), resumed.result().edges());
        assertEquals(first.result().trace(), resumed.result().trace());
        assertEquals(first.result().unfinished(), resumed.result().unfinished());
        assertEquals(first.tasks(), resumed.tasks());
        assertEquals(1, resumed.progress().completedSearches());
        assertEquals(1, resumed.progress().unresolvedSearches());
        assertFalse(resumed.isSearchExhausted(), "The open service question cannot become a completed finding");
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void changedPolicyOrProviderDoesNotReuseCompletedTargetWork(boolean changedProvider) {
        var fixture = new Fixture();
        fixture.previous = fixture.run("original-provider");
        if (!changedProvider) {
            var report = (ObjectNode) JSON.valueToTree(fixture.previous);
            report.put("policy", "older-search-policy");
            fixture.previous = JSON.treeToValue(report, RelationSearchReport.class);
        }
        fixture.reads.clear();
        fixture.run(changedProvider ? "new-provider" : "original-provider");
        assertTrue(fixture.targetReads("IP") > 0,
                "A completion from another policy or provider cannot suppress the current target assessment");
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void changedSourceOrTargetScopeReassessesTheExistingTarget(boolean changedSource) {
        var fixture = new Fixture();
        fixture.roots = List.of(ROOT);
        fixture.previous = fixture.run("original-provider");
        assertTrue(fixture.previous.isSearchExhausted());
        if (changedSource) fixture.source = new Node(SOURCE.id(), SOURCE.root(), SOURCE.name(),
                "A revised evidence review process", false);
        else fixture.roots = List.of(ROOT, SERVICES);
        fixture.reads.clear();
        var resumed = fixture.run("original-provider");
        assertTrue(fixture.targetReads("IP") > 0,
                "Source and target scope changes cannot inherit a completed traversal");
        if (!changedSource) {
            assertEquals(2, resumed.progress().totalSearches());
            assertEquals(1, resumed.progress().unresolvedSearches());
            assertFalse(resumed.isSearchExhausted());
        }
    }

    @Test
    void directCandidateReviewsKeepTheirTargetAssessmentPath() {
        var fixture = new Fixture();
        fixture.candidateReview = true;
        fixture.previous = fixture.run("original-provider");
        assertTrue(fixture.previous.isSearchExhausted());
        fixture.reads.clear();
        fixture.run("original-provider");
        assertTrue(fixture.targetReads("IP") > 0,
                "An extensible candidate cohort must continue to assess its offered counterparts");
    }

    private static final class Fixture implements AnalysisCheckpointSession.Store {
        final Map<String, AnalysisCheckpointSession.Checkpoint> entries = new HashMap<>();
        final List<Query> reads = new ArrayList<>();
        RelationSearchReport previous;
        int providerCalls;
        Node source = SOURCE;
        List<Node> roots = List.of(ROOT, SERVICES);
        boolean candidateReview;

        RelationSearchReport run(String provider) {
            var catalogue = new RequirementRelationSearch.InputCatalogue() {
                public Node find(String id) { return Map.of("process", source, "IP", ROOT,
                        "evidence", TARGET, "CR", SERVICES).get(id); }
                public List<Node> roots() { return roots; }
                public List<Node> children(Node node) { return node.equals(ROOT) ? List.of(TARGET) : List.of(); }
            };
            try (var session = new AnalysisCheckpointSession(this)) {
                var search = new RequirementRelationSearch(catalogue, new RelationCompatibilityMatrix(),
                        this::complete, () -> {}, provider);
                return candidateReview ? search.searchCandidates(READ, List.of(SOURCE.id(), TARGET.id()),
                        Set.of("BP", "IP"), OPTIONS, true, Set.of())
                        : search.search(READ, Map.of(SOURCE.id(), 10d), OPTIONS);
            }
        }

        int targetReads(String root) {
            return (int) reads.stream().filter(q -> q.candidates().stream().anyMatch(n -> n.root().equals(root))).count();
        }

        String complete(String prompt) {
            providerCalls++;
            var input = JSON.readTree(prompt.substring(prompt.lastIndexOf("INPUT\n") + 6));
            if (input.has("nodes")) return answer(prompt);
            Query query = JSON.treeToValue(input, Query.class);
            if (!query.candidates().getFirst().root().equals("CR")) return answer(prompt);
            return JSON.writeValueAsString(Map.of("decisions", query.candidates().stream().map(node ->
                    new Decision(node.id(), Outcome.UNRESOLVED, "", "", null, "", "",
                            "The requirement leaves the supporting service undecided", OPEN_QUESTION)).toList()));
        }

        @Override public AnalysisCheckpointSession.Checkpoint prepare(AnalysisCheckpointSession.Question question) {
            var input = JSON.readTree(question.prompt().substring(question.prompt().lastIndexOf("INPUT\n") + 6));
            if (!input.has("nodes")) reads.add(JSON.treeToValue(input, Query.class));
            return entries.getOrDefault(question.key(), new AnalysisCheckpointSession.Checkpoint(question, "ATTEMPT", null));
        }

        @Override public void finish(AnalysisCheckpointSession.Question question, String state, LlmCallDetail detail) {
            entries.put(question.key(), new AnalysisCheckpointSession.Checkpoint(question, state, detail));
        }

        @Override public void checkActive() { }
        @Override public RelationSearchReport previousRelations() { return previous; }
    }
}
