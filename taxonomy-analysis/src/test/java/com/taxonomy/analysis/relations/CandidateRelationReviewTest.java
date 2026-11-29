package com.taxonomy.analysis.relations;

import com.taxonomy.analysis.recovery.AnalysisCheckpointSession;
import com.taxonomy.dto.RelationSearchReport;
import com.taxonomy.relations.service.RelationCompatibilityMatrix;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import static com.taxonomy.analysis.relations.RequirementRelationSearchContract.*;
import static com.taxonomy.dto.RelationSearchModel.*;
import static org.assertj.core.api.Assertions.assertThat;

class CandidateRelationReviewTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Node PROCESS_ROOT = new Node("BP", "BP", "Business processes", "Catalogue category", true);
    private static final Node PEER = new Node("second-process", "BP", "Inspect evidence", "A second process", false);
    private static final Node FOREIGN = new Node("unselected", "CR", "Unselected target", "Out of scope", false);

    @Test
    void sourceOnlyReviewGroundsTheDeepCandidateWithoutSearchingTargets() {
        var prompts = new ArrayList<String>();
        var plan = prepare(engine(prompts), List.of(SOURCE.id()), Set.of("BP"), false, OPTIONS);
        var report = RelationSearchDistribution.combine(plan, List.of());

        assertThat(report.policy()).isEqualTo("candidate-review-v1");
        assertThat(report.sources()).singleElement().satisfies(source -> {
            assertThat(source.node()).isEqualTo(SOURCE);
            assertThat(source.contributions()).extracting(Contribution::quote).containsExactly(READ);
        });
        assertThat(report.result().edges()).isEmpty();
        assertThat(report.isSearchExhausted()).isTrue();
        assertThat(plan.items()).isEmpty();
        assertThat(prompts).hasSize(1);
    }

    @Test
    void distributedReviewVerifiesConcreteCounterpartsWithoutWalkingTheirAncestors() {
        var prompts = new ArrayList<String>();
        var engine = engine(prompts);
        var plan = prepare(engine, List.of(SOURCE.id(), TARGET.id()), Set.of("BP", "IP"), true, OPTIONS);
        plan = JSON.readValue(JSON.writeValueAsString(plan), RelationSearchDistribution.Plan.class);
        var effects = new ArrayList<RelationSearchDistribution.WorkResult>();
        for (var grants = RelationSearchDistribution.ready(plan, effects); !grants.isEmpty();
             grants = RelationSearchDistribution.ready(plan, effects)) {
            for (var grant : grants) effects.add(engine.evaluate(READ, plan, grant));
        }
        var report = RelationSearchDistribution.combine(plan, effects);

        assertThat(report.policy()).isEqualTo("candidate-review-v1");
        assertThat(report.result().edges()).extracting(Edge::targetId).containsExactly("evidence");
        assertThat(report.result().trace()).extracting(Trace::targetId).containsOnly("evidence");
        assertThat(prompts).noneMatch(prompt -> prompt.contains("Unselected target"));
    }

    @Test
    void sourceBudgetRetainsUnattemptedCandidatesInTheReport() {
        var plan = prepare(engine(new ArrayList<>()), List.of(SOURCE.id(), TARGET.id()), Set.of("BP", "IP"),
                false, new RequirementRelationSearch.Options(new Limits(10, 8, 10, 128), 1));
        var report = RelationSearchDistribution.combine(plan, List.of());

        assertThat(report.progress().totalSources()).isEqualTo(2);
        assertThat(report.progress().assessedSources()).isEqualTo(1);
        assertThat(report.isSearchExhausted()).isFalse();
    }

    @Test
    void rejectsForeignAndEmptyCohortsWithoutMakingAProviderCall() {
        var prompts = new ArrayList<String>();
        var foreign = prepare(engine(prompts), List.of(FOREIGN.id()), Set.of("BP"), false, OPTIONS);
        var empty = prepare(engine(prompts), List.of(), Set.of("BP"), false, OPTIONS);

        assertThat(RelationSearchDistribution.combine(foreign, List.of()).isSearchExhausted()).isFalse();
        assertThat(RelationSearchDistribution.combine(empty, List.of()).isSearchExhausted()).isFalse();
        assertThat(prompts).isEmpty();
    }

    @Test
    void anInventedRequirementQuoteLeavesTheCandidateUnassessed() {
        var plan = prepare(engine(prompt -> answer(prompt).replace(READ, "Invented source evidence.")),
                List.of(SOURCE.id()), Set.of("BP"), false, OPTIONS);
        var report = RelationSearchDistribution.combine(plan, List.of());

        assertThat(report.sources()).isEmpty();
        assertThat(report.progress().assessedSources()).isZero();
        assertThat(report.isSearchExhausted()).isFalse();
    }

    @Test
    void anAcceptedCandidateReviewReplaysWithNoProviderRequest() {
        var first = prepare(engine(new ArrayList<>()), List.of(SOURCE.id()), Set.of("BP"), false, OPTIONS);
        var accepted = RelationSearchDistribution.combine(first, List.of());
        try (var ignored = new AnalysisCheckpointSession(new AnalysisCheckpointSession.Store() {
            @Override public AnalysisCheckpointSession.Checkpoint prepare(AnalysisCheckpointSession.Question question) {
                throw new AssertionError("A fully accepted candidate batch should not ask the provider again");
            }
            @Override public void finish(AnalysisCheckpointSession.Question question, String state, com.taxonomy.dto.LlmCallDetail detail) {
                throw new AssertionError("A replay should not replace accepted evidence");
            }
            @Override public void checkActive() { }
            @Override public RelationSearchReport previousRelations() { return accepted; }
        })) {
            var replay = prepare(engine(new ArrayList<>()), List.of(SOURCE.id()), Set.of("BP"), false, OPTIONS);
            var report = RelationSearchDistribution.combine(replay, List.of(), accepted);
            assertThat(report.sources()).isEqualTo(accepted.sources());
            assertThat(replay.sourceCalls()).isZero();
        }
    }

    @Test
    void relationsExtensionAsksOnlyTheUnresolvedCandidateFromAPartiallyAcceptedBatch() {
        var first = prepare(engine(prompt -> JSON.writeValueAsString(Map.of("selections", List.of(
                Map.of("nodeId", SOURCE.id(), "outcome", "EXPLICIT", "rationale", "Retained decision", "question", "",
                        "contributions", List.of(Map.of("text", "Original accepted contribution",
                                "requirementQuote", READ, "condition", ""))),
                Map.of("nodeId", PEER.id(), "outcome", "UNRESOLVED", "contributions", List.of(),
                        "rationale", "More context needed", "question", "Which process is required?"))))),
                List.of(SOURCE.id(), PEER.id()), Set.of("BP"), false, OPTIONS);
        var accepted = RelationSearchDistribution.combine(first, List.of());
        var requests = new ArrayList<List<String>>();
        try (var ignored = new AnalysisCheckpointSession(new AnalysisCheckpointSession.Store() {
            @Override public AnalysisCheckpointSession.Checkpoint prepare(AnalysisCheckpointSession.Question question) {
                requests.add(question.nodes());
                return new AnalysisCheckpointSession.Checkpoint(question, "ATTEMPT", null);
            }
            @Override public void finish(AnalysisCheckpointSession.Question question, String state, com.taxonomy.dto.LlmCallDetail detail) { }
            @Override public void checkActive() { }
            @Override public RelationSearchReport previousRelations() { return accepted; }
        })) {
            var engine = engine(new ArrayList<>());
            var next = engine.prepareCandidates("candidate-extension", READ, List.of(SOURCE.id(), PEER.id()), Set.of("BP"),
                    List.of("frozen-root-result"), OPTIONS, true, Set.of(SOURCE.id()));
            var report = RelationSearchDistribution.combine(next, List.of(), accepted);

            assertThat(requests).containsExactly(List.of(PEER.id()));
            assertThat(report.sources()).hasSize(2);
            assertThat(report.sources().getFirst()).isEqualTo(accepted.sources().getFirst());
            assertThat(report.sources().getLast().question()).isEmpty();
        }
    }

    private static RelationSearchDistribution.Plan prepare(RequirementRelationSearch engine, List<String> candidates,
            Set<String> roots, boolean targets, RequirementRelationSearch.Options options) {
        return engine.prepareCandidates("candidate-review", READ, candidates, roots,
                List.of("frozen-root-result"), options, targets, Set.of());
    }

    private static RequirementRelationSearch engine(List<String> prompts) {
        return engine(prompt -> {
            prompts.add(prompt);
            var input = JSON.readTree(prompt.substring(prompt.lastIndexOf("INPUT\n") + 6));
            if (input.has("nodes") && input.get("nodes").get(0).get("id").asString().equals(TARGET.id())) {
                return JSON.writeValueAsString(Map.of("selections", List.of(Map.of("nodeId", TARGET.id(),
                        "outcome", "REJECT", "contributions", List.of(), "rationale", "Not an independent source", "question", ""))));
            }
            return answer(prompt);
        });
    }

    private static RequirementRelationSearch engine(Function<String, String> response) {
        var nodes = Map.of(SOURCE.id(), SOURCE, TARGET.id(), TARGET, PEER.id(), PEER, FOREIGN.id(), FOREIGN);
        var catalogue = new RequirementRelationSearch.InputCatalogue() {
            @Override public Node find(String code) { return nodes.get(code); }
            @Override public List<Node> roots() { return List.of(PROCESS_ROOT, ROOT); }
            @Override public List<Node> children(Node node) {
                throw new AssertionError("Candidate review should not walk the catalogue hierarchy");
            }
        };
        return new RequirementRelationSearch(catalogue, new RelationCompatibilityMatrix(), response, () -> { });
    }
}
