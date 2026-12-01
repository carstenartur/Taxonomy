package com.taxonomy.analysis.relations;

import com.taxonomy.analysis.recovery.AnalysisCheckpointSession;
import com.taxonomy.dto.LlmCallDetail;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import static com.taxonomy.dto.RelationSearchModel.*;
import static org.assertj.core.api.Assertions.*;

/** Scheduling changes when a question is asked, never the evidence that answers it. */
class FairRelationSchedulingTest {
    private static final String ORIGINAL = "A service reads records and stores results.";
    private static final Node ROOT = node("IP", true);
    private static final Node LEAF = node("record", false);
    private static final Limits COMPLETE = new Limits(200, 20, 10, 400);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test void planningBalancesSourcesContributionsAndTypesWithoutDroppingScopes() {
        var a = source("service-a"); var b = source("service-b");
        var firstA = contribution(a, "read"); var secondA = contribution(a, "store");
        var firstB = contribution(b, "read"); var secondB = contribution(b, "store");
        var input = new ArrayList<Intent>();
        for (var c : List.of(firstA, firstB, secondA, secondB))
            for (var type : List.of("CONSUMES", "PRODUCES", "DEPENDS_ON")) input.add(intent(c, type));
        var ordered = RelationIntentOrder.fair(input);
        assertThat(ordered).containsExactlyInAnyOrderElementsOf(input);
        assertThat(ordered.subList(0, 4)).extracting(i -> i.contribution().source().id())
                .containsExactly("service-a", "service-b", "service-a", "service-b");
        assertThat(ordered.subList(0, 4)).extracting(Intent::contribution)
                .containsExactly(firstA, firstB, secondA, secondB);
        assertThat(ordered.subList(0, 3)).extracting(Intent::type)
                .containsExactly("CONSUMES", "PRODUCES", "DEPENDS_ON");
        assertThat(RelationIntentOrder.fair(input)).isEqualTo(ordered);
    }

    @Test void aLargeFirstSubtreeDoesNotHoldAnIndependentIntentUntilItsCompletion() {
        var a = contribution(source("service-a"), "read");
        var b = contribution(source("service-b"), "store");
        var intents = List.of(intent(a, "CONSUMES"), intent(b, "PRODUCES"));
        var children = new LinkedHashMap<String, List<Node>>();
        children.put(ROOT.id(), List.of(node("level-1", true)));
        for (int i = 1; i < 9; i++) children.put("level-" + i, List.of(node("level-" + (i + 1), true)));
        var seen = new ArrayList<Query>();
        Evaluator evaluator = q -> {
            seen.add(q);
            return decisions(q, q.contribution().equals(a) ? Outcome.DESCEND : Outcome.REJECT);
        };
        var result = engine(n -> children.getOrDefault(n.id(), List.of()), evaluator, () -> {})
                .search(ORIGINAL, intents, new Limits(4, 20, 10, 100), true, true);
        assertThat(seen).extracting(q -> q.contribution().source().id())
                .containsExactly("service-a", "service-a", "service-b", "service-a");
        assertThat(result.unfinished()).anyMatch(g -> g.sourceId().equals(a.source().id()));
        assertThat(result.trace()).anyMatch(t -> t.sourceId().equals(b.source().id()) && t.outcome() == Outcome.REJECT);
        seen.clear();
        engine(n -> children.getOrDefault(n.id(), List.of()), evaluator, () -> {})
                .search(ORIGINAL, intents, new Limits(4, 20, 10, 100), true, false);
        assertThat(seen).hasSize(4).allMatch(q -> q.contribution().equals(a));
    }

    @Test void threeCallsAndThreeWorkSlotsStillFinishAPromisingPath() {
        var intents = new ArrayList<Intent>();
        for (int i = 0; i < 30; i++) intents.add(intent(contribution(source("service-" + i), "read"), "CONSUMES"));
        var result = engine(n -> List.of(LEAF), FairRelationSchedulingTest::positive, () -> {})
                .search(ORIGINAL, intents, new Limits(3, 8, 10, 3), true, true);
        assertThat(result.edges()).hasSize(1);
        assertThat(result.calls()).isEqualTo(3);
        assertThat(result.unfinished()).isNotEmpty();
    }

    @Test void independentVerificationRunsBeforeAnotherUnstartedRoot() {
        var seen = new ArrayList<Query>();
        var intents = List.of(intent(contribution(source("service-a"), "read"), "CONSUMES"),
                intent(contribution(source("service-b"), "store"), "PRODUCES"));
        engine(n -> List.of(LEAF), q -> { seen.add(q); return positive(q); }, () -> {})
                .search(ORIGINAL, intents, new Limits(3, 8, 10, 50), true, true);
        assertThat(seen).extracting(Query::phase).containsExactly(Phase.NAVIGATE, Phase.NAVIGATE, Phase.VERIFY);
        assertThat(seen).allMatch(q -> q.contribution().source().id().equals("service-a"));
    }

    @Test void aVerifiedScopeCannotEraseAnotherScopesRefinementGap() {
        var a = contribution(source("service-a"), "read"); var b = contribution(source("service-b"), "store");
        var branch = node("branch", true); var finished = new LinkedHashMap<Intent, Boolean>();
        var intents = List.of(intent(a, "CONSUMES"), intent(b, "PRODUCES"));
        var engine = new RelationSearchEngine(n -> n.equals(ROOT) ? List.of(branch) : List.of(LEAF), q -> {
            if (q.phase() == Phase.VERIFY) return decisions(q, Outcome.VERIFIED);
            if (q.candidates().getFirst().equals(ROOT)) return decisions(q, Outcome.MATCH);
            if (q.candidates().getFirst().container()) return decisions(q, Outcome.DESCEND);
            return decisions(q, q.contribution().equals(a) ? Outcome.REJECT : Outcome.MATCH);
        }, () -> {}, new RelationSearchEngine.Observer() {
            public void finished(Intent intent, boolean complete) { assertThat(finished.put(intent, complete)).isNull(); }
        }, false);
        var result = engine.search(ORIGINAL, intents, COMPLETE, true, true);
        assertThat(result.edges()).hasSize(1).allMatch(e -> e.contribution().equals(b));
        assertThat(result.unfinished()).hasSize(1).allMatch(g -> g.sourceId().equals(a.source().id())
                && g.reason().equals("ENDPOINT_REFINEMENT") && g.targets().equals(List.of(ROOT.id())));
        assertThat(finished).containsEntry(intents.get(0), false).containsEntry(intents.get(1), true);
    }

    @Test void completeRunsKeepExactlyTheSameClaimsQuestionsAndQueryIdentities() {
        var intents = List.of(intent(contribution(source("service-a"), "read"), "CONSUMES"),
                intent(contribution(source("service-b"), "store"), "PRODUCES"));
        var branch = node("branch", true); var other = node("other", false);
        Catalogue catalogue = n -> n.equals(ROOT) ? List.of(branch, other) : List.of(LEAF);
        var legacyQueries = new LinkedHashSet<Query>(); var fairQueries = new LinkedHashSet<Query>();
        Evaluator semantic = q -> q.candidates().stream().map(n -> decision(q, n,
                n.equals(other) ? Outcome.UNRESOLVED : q.phase() == Phase.VERIFY ? Outcome.VERIFIED
                        : n.container() ? Outcome.DESCEND : Outcome.MATCH)).toList();
        var legacy = engine(catalogue, q -> { assertThat(legacyQueries.add(q)).isTrue(); return semantic.evaluate(q); }, () -> {})
                .search(ORIGINAL, intents, COMPLETE, true, false);
        var fair = engine(catalogue, q -> { assertThat(fairQueries.add(q)).isTrue(); return semantic.evaluate(q); }, () -> {})
                .search(ORIGINAL, intents, COMPLETE, true, true);
        assertThat(fairQueries).containsExactlyInAnyOrderElementsOf(legacyQueries);
        assertThat(fair.edges()).containsExactlyInAnyOrderElementsOf(legacy.edges());
        assertThat(fair.trace()).containsExactlyInAnyOrderElementsOf(legacy.trace());
        assertThat(fair.unfinished()).containsExactlyInAnyOrderElementsOf(legacy.unfinished());
        assertThat(fair.calls()).isEqualTo(legacy.calls());
    }

    @Test void cancellationRetainsEveryActiveAndUnstartedIntent() {
        var intents = new ArrayList<Intent>();
        for (int i = 0; i < 5; i++) intents.add(intent(contribution(source("service-" + i), "read"), "CONSUMES"));
        var ticks = new AtomicInteger();
        var engine = engine(n -> List.of(node(n.id() + "-child", true)), q -> decisions(q, Outcome.DESCEND), () -> {
            if (ticks.incrementAndGet() == 4) throw new IllegalStateException("cancelled");
        });
        var interrupted = catchThrowableOfType(() -> engine.search(ORIGINAL, intents, COMPLETE, true, true),
                RelationSearchEngine.InterruptedSearchException.class);
        assertThat(interrupted.partialResult().calls()).isEqualTo(3);
        assertThat(interrupted.partialResult().unfinished()).hasSize(5)
                .allMatch(g -> g.reason().equals("INTERRUPTED"));
        assertThat(interrupted.partialResult().unfinished()).extracting(Unfinished::sourceId)
                .containsExactlyInAnyOrder("service-0", "service-1", "service-2", "service-3", "service-4");
    }

    @Test void aDurableAnswerAcceptedImmediatelyBeforeCancellationIsNotSentAgain() {
        var journal = new Journal(); var submitted = new LinkedHashSet<String>();
        var intents = List.of(intent(contribution(source("service-a"), "read"), "CONSUMES"),
                intent(contribution(source("service-b"), "store"), "PRODUCES"));
        var protocol = new RelationSearchProtocol(prompt -> {
            assertThat(submitted.add(prompt)).as("Only new questions may reach the provider").isTrue();
            var input = JSON.readTree(prompt.substring(prompt.lastIndexOf("\nINPUT\n") + 7));
            Query query = JSON.treeToValue(input, Query.class);
            return JSON.writeValueAsString(Map.of("decisions", positive(query)));
        });
        journal.cancelAfterAccepted = 3;
        try (var session = new AnalysisCheckpointSession(journal)) {
            var interrupted = catchThrowableOfType(() -> engine(n -> List.of(LEAF), protocol::evaluateRecovering,
                    AnalysisCheckpointSession::checkpoint).search(ORIGINAL, intents, COMPLETE, true, true),
                    RelationSearchEngine.InterruptedSearchException.class);
            assertThat(journal.entries).hasSize(3);
            assertThat(interrupted.partialResult().edges()).isEmpty();
        }
        journal.cancelAfterAccepted = Integer.MAX_VALUE;
        try (var session = new AnalysisCheckpointSession(journal)) {
            var resumed = engine(n -> List.of(LEAF), protocol::evaluateRecovering, AnalysisCheckpointSession::checkpoint)
                    .search(ORIGINAL, intents, COMPLETE, true, true);
            assertThat(resumed.searchExhausted()).isTrue();
            assertThat(resumed.edges()).hasSize(2);
            assertThat(submitted).hasSize(6);
            assertThat(journal.entries).hasSize(6);
        }
    }

    private static RelationSearchEngine engine(Catalogue catalogue, Evaluator evaluator, Runnable checkpoint) {
        return new RelationSearchEngine(catalogue, evaluator, checkpoint);
    }
    private static Node node(String id, boolean container) { return new Node(id, "IP", id, "Evidence catalogue", container); }
    private static Node source(String id) { return new Node(id, "CR", id, "Independent service", false); }
    private static Contribution contribution(Node source, String text) { return new Contribution(source, text, ORIGINAL, ""); }
    private static Intent intent(Contribution c, String type) {
        var root = type.equals("DEPENDS_ON") ? new Node("CR", "CR", "Services", "Service catalogue", true) : ROOT;
        return new Intent(c, type, Direction.OUTGOING, List.of(root));
    }
    private static List<Decision> positive(Query q) { return decisions(q, q.phase() == Phase.VERIFY ? Outcome.VERIFIED
            : q.candidates().getFirst().container() ? Outcome.DESCEND : Outcome.MATCH); }
    private static List<Decision> decisions(Query q, Outcome outcome) {
        return q.candidates().stream().map(n -> decision(q, n, outcome)).toList();
    }
    private static Decision decision(Query q, Node n, Outcome outcome) {
        boolean positive = outcome == Outcome.MATCH || outcome == Outcome.VERIFIED;
        String claim = q.type().equals("PRODUCES") ? "store computed results" : "read existing records";
        return new Decision(n.id(), outcome, positive ? claim : "", positive ? ORIGINAL : "",
                positive ? Necessity.REQUIRED : null, "", "", "Fixture evidence", outcome == Outcome.UNRESOLVED ? "Which record?" : "");
    }
    private static final class Journal implements AnalysisCheckpointSession.Store {
        final Map<String, AnalysisCheckpointSession.Checkpoint> entries = new LinkedHashMap<>();
        int cancelAfterAccepted = Integer.MAX_VALUE;
        public AnalysisCheckpointSession.Checkpoint prepare(AnalysisCheckpointSession.Question q) {
            return entries.getOrDefault(q.key(), new AnalysisCheckpointSession.Checkpoint(q, "ATTEMPT", null));
        }
        public void finish(AnalysisCheckpointSession.Question q, String state, LlmCallDetail detail) {
            entries.put(q.key(), new AnalysisCheckpointSession.Checkpoint(q, state, detail));
        }
        public void checkActive() {
            if (entries.size() >= cancelAfterAccepted) throw new IllegalStateException("cancelled after durable answer");
        }
    }
}
