package com.taxonomy.analysis.relations;

import com.taxonomy.dto.CandidateCohort;
import com.taxonomy.dto.CandidateRetrievalPlan;
import com.taxonomy.dto.PreparedRelationGraph;
import com.taxonomy.dto.RelationSearchReport;
import com.taxonomy.analysis.recovery.AnalysisCheckpointSession;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.relations.service.RelationCompatibilityMatrix;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.Set;

import static com.taxonomy.dto.RelationSearchModel.*;
import static org.assertj.core.api.Assertions.assertThat;

/** Prepared catalogue hints prioritize real work; they cannot create permanently unassessable tasks. */
class CompletePreparedRoutesTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String ORIGINAL = "The process reads the evidence record and the supplementary record.";
    private static final Node PROCESS = new Node("process", "BP", "Review", "Reads records", false);
    private static final Node PREFERRED = new Node("z-evidence", "IP", "Evidence record", "Provides evidence", false);
    private static final Node FALLBACK = new Node("a-supplement", "IP", "Supplementary record", "Provides supplementary evidence", false);
    private static final List<Node> NODES = List.of(PROCESS, PREFERRED, FALLBACK);
    private static final List<Node> ROOTS = List.of(new Node("BP", "BP", "Processes", "Category", true),
            new Node("IP", "IP", "Information products", "Category", true));

    @Test void newLocalSearchReviewsThePreferredCounterpartFirstAndCanExhaustTheWholeAdmittedCohort() {
        var asked = new ArrayList<String>();
        var report = engine(asked, false).searchCandidates(ORIGINAL, codes(), Set.of("BP", "IP"),
                options(40, true), true, Set.of());

        assertThat(asked.stream().filter(s -> s.startsWith("CONSUMES:NAVIGATE:")))
                .containsExactly("CONSUMES:NAVIGATE:z-evidence", "CONSUMES:NAVIGATE:a-supplement");
        assertThat(report.result().edges()).extracting(Edge::targetId).containsExactly(PREFERRED.id(), FALLBACK.id());
        assertThat(report.result().trace()).filteredOn(t -> t.targetId().equals(FALLBACK.id()) && t.type().equals("CONSUMES"))
                .extracting(Trace::phase).containsExactly(Phase.NAVIGATE, Phase.VERIFY);
        assertThat(report.warnings()).isEmpty();
        assertThat(report.isSearchExhausted()).isTrue();
        assertThat(report.progress().completedSearches()).isEqualTo(report.progress().totalSearches());
    }

    @Test void serializedDistributedPlanRetainsTheCompleteRouteAndItsUnexpectedVerifiedRelationship() {
        var asked = new ArrayList<String>();
        var engine = engine(asked, false);
        var prepared = engine.prepareCandidates("prepared", ORIGINAL, codes(), Set.of("BP", "IP"),
                List.of("frozen-source"), options(40, true), true, Set.of());
        var restored = JSON.readValue(JSON.writeValueAsString(prepared), RelationSearchDistribution.Plan.class);
        assertThat(restored.options().dutyReview().completesPreparedRoutes()).isTrue();
        var cohort = new CandidateCohort("catalogue", "CATALOGUE_LEXICAL", codes(), Set.of(), focus(),
                Set.of(), restored.options().dutyReview());
        RelationSearchDistribution.validateCandidatePlan(restored, cohort, com.taxonomy.dto.AnalysisScope.full());
        var effects = new ArrayList<RelationSearchDistribution.WorkResult>();
        for (var grants = RelationSearchDistribution.ready(restored, effects); !grants.isEmpty();
             grants = RelationSearchDistribution.ready(restored, effects)) {
            for (var grant : grants) effects.add(engine.evaluate(ORIGINAL, restored, grant));
        }
        var report = RelationSearchDistribution.combine(restored, effects);

        assertThat(report.result().edges()).extracting(Edge::targetId).containsExactly(PREFERRED.id(), FALLBACK.id());
        assertThat(report.isSearchExhausted()).isTrue();
        assertThat(report.policy()).endsWith("/" + CandidateRetrievalPlan.COMPLETE_PREPARED_ROUTES);
        assertThat(CandidateCohort.isReviewPolicy(report.policy())).isTrue();
    }

    @Test void aBudgetPauseKeepsTheFallbackAsActualResumableWork() {
        var report = engine(new ArrayList<>(), false).searchCandidates(ORIGINAL, codes(), Set.of("BP", "IP"),
                options(6, true), true, Set.of());

        assertThat(report.isSearchExhausted()).isFalse();
        assertThat(report.progress().assessedSources()).isEqualTo(NODES.size());
        assertThat(report.result().unfinished()).anySatisfy(work -> {
            assertThat(work.type()).isEqualTo("CONSUMES");
            assertThat(work.targets()).contains(FALLBACK.id());
            assertThat(work.reason()).isEqualTo("CALL_BUDGET");
        });
        assertThat(report.warnings()).noneMatch(w -> w.startsWith("PREPARED_ROUTE_SUBSET"));
    }

    @Test void continuingTheBudgetPauseExhaustsTheRouteWithoutRepeatingAcceptedRemoteWork() {
        var saved = new LinkedHashMap<String, AnalysisCheckpointSession.Checkpoint>();
        var previous = new RelationSearchReport[1];
        var store = new AnalysisCheckpointSession.Store() {
            public AnalysisCheckpointSession.Checkpoint prepare(AnalysisCheckpointSession.Question question) {
                var existing = saved.get(question.key());
                return existing != null && !"READY".equals(existing.state()) ? existing
                        : new AnalysisCheckpointSession.Checkpoint(question, "ATTEMPT", null);
            }
            public void finish(AnalysisCheckpointSession.Question question, String state, com.taxonomy.dto.LlmCallDetail detail) {
                saved.put(question.key(), new AnalysisCheckpointSession.Checkpoint(question, state, detail));
            }
            public void checkActive() { }
            public RelationSearchReport previousRelations() { return previous[0]; }
        };
        var asked = new ArrayList<String>();
        try (var session = new AnalysisCheckpointSession(store)) {
            previous[0] = engine(asked, false).searchCandidates(ORIGINAL, codes(), Set.of("BP", "IP"),
                    options(6, true), true, Set.of());
        }
        assertThat(previous[0].isSearchExhausted()).isFalse();
        assertThat(previous[0].result().edges()).extracting(Edge::targetId).contains(PREFERRED.id());
        try (var session = new AnalysisCheckpointSession(store)) {
            var completed = engine(asked, false).searchCandidates(ORIGINAL, codes(), Set.of("BP", "IP"),
                    options(40, true), true, Set.of());
            assertThat(completed.isSearchExhausted()).isTrue();
            assertThat(completed.result().edges()).extracting(Edge::targetId).containsExactly(PREFERRED.id(), FALLBACK.id());
        }
        assertThat(asked).doesNotHaveDuplicates();
    }

    @Test void anActualOpenQuestionRemainsOpenAfterEveryOfferedTargetWasAsked() {
        var asked = new ArrayList<String>();
        var report = engine(asked, true).searchCandidates(ORIGINAL, codes(), Set.of("BP", "IP"),
                options(40, true), true, Set.of());

        assertThat(asked).contains("CONSUMES:NAVIGATE:a-supplement");
        assertThat(report.isSearchExhausted()).isFalse();
        assertThat(report.result().unfinished()).anySatisfy(work -> {
            assertThat(work.targets()).containsExactly(FALLBACK.id());
            assertThat(work.question()).isEqualTo("Which supplementary record is required?");
        });
        assertThat(report.result().edges()).extracting(Edge::targetId).containsExactly(PREFERRED.id());
    }

    @Test void historicalFrozenPlansKeepTheirOriginalSubsetAndReportTheirLimit() {
        var historical = options(40, false);
        var restored = JSON.readValue(JSON.writeValueAsString(historical), RequirementRelationSearch.Options.class);
        assertThat(restored.dutyReview().preparedRoutePolicy()).isNull();
        assertThat(JSON.writeValueAsString(restored)).doesNotContain("preparedRoutePolicy");
        var report = engine(new ArrayList<>(), false).searchCandidates(ORIGINAL, codes(), Set.of("BP", "IP"),
                restored, true, Set.of());
        assertThat(report.result().edges()).extracting(Edge::targetId).containsExactly(PREFERRED.id());
        assertThat(report.isSearchExhausted()).isFalse();
        assertThat(report.warnings()).anyMatch(w -> w.startsWith("PREPARED_ROUTE_SUBSET"));
    }

    @Test void fallbackCannotReopenRejectedRelationshipsOrUnadmittedDirections() {
        var asked = new ArrayList<String>();
        var options = options(40, true).withCandidateRelations(focus(), Set.of(
                new CandidateCohort.RejectedRelation(PROCESS.id(), FALLBACK.id(), "CONSUMES")))
                .withAdmittedDirections(Set.of(new com.taxonomy.dsl.model.CatalogueDefinition.Direction("BP", "CONSUMES", "IP")));
        var report = engine(asked, false).searchCandidates(ORIGINAL, codes(), Set.of("BP", "IP"), options, true, Set.of());

        assertThat(asked).containsExactly("CONSUMES:NAVIGATE:z-evidence", "CONSUMES:VERIFY:z-evidence");
        assertThat(report.result().edges()).extracting(Edge::targetId).containsExactly(PREFERRED.id());
        assertThat(report.isSearchExhausted()).isTrue();
    }

    private static RequirementRelationSearch.Options options(int calls, boolean complete) {
        var spans = CandidateRetrievalPlan.sourceSpans(ORIGINAL, CandidateRetrievalPlan.ADJACENT_TARGET_POLICY);
        var retrieval = new CandidateRetrievalPlan(CandidateRetrievalPlan.ADJACENT_TARGET_POLICY,
                StableIdentityHash.sha256(ORIGINAL), spans.size(), codes(), spans.stream()
                .map(span -> new CandidateRetrievalPlan.Query(span, "CATALOGUE_LEXICAL", codes())).toList());
        if (complete) retrieval = retrieval.withCompletePreparedRoutes();
        return new RequirementRelationSearch.Options(new Limits(calls, 8, 1, 128), 16)
                .withFocus(focus()).withSourceRetrieval(retrieval);
    }

    private static PreparedRelationGraph.Focus focus() {
        return new PreparedRelationGraph.Focus("preparation", "catalogue", false, List.of(
                new PreparedRelationGraph.Hypothesis("hint", PROCESS.id(), null, PREFERRED.id(), null, "CONSUMES",
                        List.of(new PreparedRelationGraph.Evidence(PROCESS.id(), "descriptionEn", PROCESS.description()),
                                new PreparedRelationGraph.Evidence(PREFERRED.id(), "descriptionEn", PREFERRED.description())),
                        List.of(), "Evidence input", "preparation", "catalogue", "model", "policy")));
    }

    private static List<String> codes() { return NODES.stream().map(Node::id).toList(); }

    private static RequirementRelationSearch engine(List<String> asked, boolean openFallback) {
        var catalogue = new RequirementRelationSearch.InputCatalogue() {
            public Node find(String id) { return NODES.stream().filter(n -> n.id().equals(id)).findFirst().orElse(null); }
            public List<Node> roots() { return ROOTS; }
            public List<Node> children(Node node) { throw new AssertionError("No descent outside admitted candidates"); }
        };
        return new RequirementRelationSearch(catalogue, new RelationCompatibilityMatrix(), prompt -> {
            var input = JSON.readTree(prompt.substring(prompt.lastIndexOf("INPUT\n") + 6));
            if (input.has("nodes")) {
                var selections = new ArrayList<Map<String, Object>>();
                for (var node : input.path("nodes")) {
                    String id = node.path("id").asString();
                    boolean source = id.equals(PROCESS.id());
                    selections.add(Map.of("nodeId", id, "outcome", source ? "EXPLICIT" : "REJECT",
                            "contributions", source ? List.of(Map.of("text", "Read both records", "requirementQuote", ORIGINAL,
                                    "condition", "")) : List.of(), "rationale", "Source reviewed", "question", ""));
                }
                return JSON.writeValueAsString(Map.of("selections", selections));
            }
            var decisions = new ArrayList<Decision>();
            String type = input.path("type").asString();
            String phase = input.path("phase").asString();
            for (var node : input.path("candidates")) {
                String id = node.path("id").asString();
                asked.add(type + ":" + phase + ":" + id);
                if (!type.equals("CONSUMES")) decisions.add(new Decision(id, Outcome.REJECT, "", "", null,
                        "", "", "No output required", ""));
                else if (openFallback && id.equals(FALLBACK.id())) decisions.add(new Decision(id, Outcome.UNRESOLVED,
                        "", "", null, "", "", "The specific record is not established", "Which supplementary record is required?"));
                else decisions.add(new Decision(id, phase.equals("VERIFY") ? Outcome.VERIFIED : Outcome.MATCH,
                        "Read both records", ORIGINAL, Necessity.REQUIRED, "", "", "Required input", ""));
            }
            return JSON.writeValueAsString(Map.of("decisions", decisions));
        }, () -> {});
    }
}
