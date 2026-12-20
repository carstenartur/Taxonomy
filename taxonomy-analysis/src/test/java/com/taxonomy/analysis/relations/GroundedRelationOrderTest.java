package com.taxonomy.analysis.relations;

import com.taxonomy.dto.CandidateCohort;
import com.taxonomy.dto.CandidateRetrievalPlan;
import com.taxonomy.identity.StableIdentityHash;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static com.taxonomy.dto.RelationSearchModel.*;
import static org.assertj.core.api.Assertions.assertThat;

class GroundedRelationOrderTest {
    private static final String TEXT = "Inspect the returned item against its order. Record the inspection result.";
    private static final Node PROCESS = node("BP", "inspect");
    private static final Node ORDER = node("IP", "order");
    private static final Node RESULT = node("IP", "result");
    private static final Node EXTRA = node("IP", "inventory");
    private static final List<String> CODES = List.of("inventory", "result", "order", "inspect");
    private static final Contribution INSPECT = contribution(PROCESS, "Inspect the returned item against its order.");
    private static final Contribution INPUT = contribution(ORDER, "its order");
    private static final Contribution OUTPUT = contribution(RESULT, "the inspection result");
    private static final Intent BROAD = new Intent(INSPECT, "CONSUMES", Direction.OUTGOING, List.of(EXTRA));
    private static final Intent READ = new Intent(INSPECT, "CONSUMES", Direction.OUTGOING, List.of(EXTRA, RESULT, ORDER));
    private static final Intent WRITE = new Intent(INSPECT, "PRODUCES", Direction.OUTGOING, List.of(RESULT));
    private static final Intent REVERSE = new Intent(INPUT, "CONSUMES", Direction.INCOMING, List.of(PROCESS));
    private static final List<Intent> ALL = List.of(BROAD, REVERSE, WRITE, READ);

    @Test void anAlternativeNeedsItsOwnAssessmentAndANamedPeerInThatPassage() {
        var spans = CandidateRetrievalPlan.sourceSpans(TEXT, CandidateRetrievalPlan.ADJACENT_TARGET_POLICY);
        var old = new CandidateRetrievalPlan(CandidateRetrievalPlan.ADJACENT_TARGET_POLICY,
                StableIdentityHash.sha256(TEXT), 2, CODES, List.of(
                        new CandidateRetrievalPlan.Query(spans.get(0), "CATALOGUE_HYBRID", CODES, List.of("order")),
                        new CandidateRetrievalPlan.Query(spans.get(1), "CATALOGUE_HYBRID", CODES, List.of())))
                .withGroundedPairPriority();
        var current = old.withSharedPassagePriority();
        var reviewed = sources(INSPECT, INPUT, OUTPUT);
        assertThat(GroundedRelationOrder.prioritize(TEXT, ALL, Set.of(), reviewed, old)).isEqualTo(ALL);
        assertThat(GroundedRelationOrder.prioritize(TEXT, ALL, Set.of(), reviewed, current))
                .containsExactly(READ, BROAD, REVERSE, WRITE);
        assertThat(GroundedRelationOrder.prioritize(TEXT, ALL, Set.of(), sources(INPUT), current)).isEqualTo(ALL);
        assertThat(GroundedRelationOrder.prioritize(TEXT, ALL, Set.of(), sources(INSPECT, OUTPUT), current)).isEqualTo(ALL);
        assertThat(GroundedRelationOrder.prioritize(TEXT + " " + TEXT, ALL, Set.of(), reviewed, current)).isEqualTo(ALL);
        assertThat(CandidateCohort.isReviewPolicy(CandidateCohort.reviewPolicy(current))).isTrue();
        assertThat(CandidateCohort.reviewPolicy(current)).isNotEqualTo(CandidateCohort.reviewPolicy(old));
    }

    @Test void firstRoundRequiresIndependentSourceContributionsAndKeepsTheCompleteSet() {
        var order = GroundedRelationOrder.prioritize(TEXT, ALL, Set.of(), sources(INSPECT, INPUT, OUTPUT), plan());
        assertThat(order).containsExactly(READ, WRITE, BROAD, REVERSE);
        assertThat(order.getFirst().roots()).containsExactly(EXTRA, RESULT, ORDER);
        assertThat(GroundedRelationOrder.prioritize(TEXT, ALL, Set.of(), sources(INSPECT), plan())).isEqualTo(ALL);
        assertThat(GroundedRelationOrder.prioritize(TEXT, ALL, Set.of(REVERSE), sources(INSPECT, INPUT), plan()))
                .containsExactly(REVERSE, READ, BROAD, WRITE);
    }

    @Test void unrelatedPreparedAlternativesDoNotConsumeEveryTurnBeforeTheFirstSupportedPair() {
        var order = GroundedRelationOrder.prioritize(TEXT, ALL, Set.of(BROAD, REVERSE), sources(INSPECT, INPUT, OUTPUT), plan());
        assertThat(order).containsExactly(BROAD, READ, WRITE, REVERSE);
    }

    @Test void aFunctionNamedOnceMayHaveItsOnlyContributionInAnotherPassage() {
        var later = contribution(PROCESS, "Record the inspection result.");
        var produce = new Intent(later, "PRODUCES", Direction.OUTGOING, List.of(RESULT));
        var unrelated = new Intent(later, "CONSUMES", Direction.OUTGOING, List.of(EXTRA));
        var order = GroundedRelationOrder.prioritize(TEXT, List.of(unrelated, produce), Set.of(), sources(later, OUTPUT), plan());
        assertThat(order).containsExactly(produce, unrelated);
    }

    @Test void historicalAndAmbiguousEvidenceCannotPromoteAFirstRound() {
        var old = plan().withBoundedTargetPackets();
        assertThat(GroundedRelationOrder.prioritize(TEXT, ALL, Set.of(), sources(INSPECT, INPUT), old)).isEqualTo(ALL);
        assertThat(GroundedRelationOrder.prioritize(TEXT + " " + TEXT, ALL, Set.of(), sources(INSPECT, INPUT), plan()))
                .isEqualTo(ALL);
        assertThat(CandidateDutyReview.targets(TEXT, INSPECT.quote(), READ.roots(), old))
                .containsExactly(EXTRA, RESULT, ORDER);
        assertThat(CandidateDutyReview.targets(TEXT, INSPECT.quote(), READ.roots(), plan()))
                .containsExactly(ORDER, RESULT, EXTRA);
    }

    @Test void aTargetCueInTheWrongPassageDoesNotImplyACommonSourceContribution() {
        var base = plan();
        var first = base.queries().getFirst();
        var misleading = new CandidateRetrievalPlan(base.policy(), base.originalSha256(), 2, CODES, List.of(
                new CandidateRetrievalPlan.Query(first.span(), first.method(), CODES, List.of("inspect", "result", "order")),
                base.queries().getLast())).withGroundedPairPriority();
        var onlyOrder = new Intent(INSPECT, "CONSUMES", Direction.OUTGOING, List.of(ORDER));
        assertThat(GroundedRelationOrder.prioritize(TEXT, List.of(WRITE, onlyOrder), Set.of(),
                sources(INSPECT, INPUT, OUTPUT), misleading)).containsExactly(onlyOrder, WRITE);
    }

    @Test void frozenPlanSurvivesPersistenceWithoutOptingIntoRestrictedQuotes() {
        var json = JsonMapper.builder().build();
        var copy = json.readValue(json.writeValueAsString(plan()), CandidateRetrievalPlan.class);
        copy.requireCohort(CODES);
        copy.requireSource(TEXT);
        assertThat(copy).isEqualTo(plan());
        assertThat(copy.usesSourceQuoteChoices()).isFalse();
        assertThat(copy.boundedTargetPackets()).isTrue();
        assertThat(CandidateCohort.isReviewPolicy(CandidateCohort.reviewPolicy(copy))).isTrue();
        assertThat(CandidateCohort.reviewPolicy(copy)).isNotEqualTo(CandidateCohort.reviewPolicy(copy.withBoundedTargetPackets()));
    }

    @Test void navigationVerifiesProposalsBeforeWideningAndReportsUnexaminedTails() {
        var seen = new ArrayList<String>();
        var engine = new RelationSearchEngine(node -> List.of(), query -> {
            String id = query.candidates().getFirst().id();
            seen.add(query.phase() + "/" + query.type() + "/" + id);
            return List.of("order".equals(id) ? new Decision(id,
                    query.phase() == Phase.NAVIGATE ? Outcome.MATCH : Outcome.VERIFIED,
                    "Retrieve order", INSPECT.quote(), Necessity.REQUIRED, "", "", "Inspect against order", "")
                    : new Decision(id, Outcome.REJECT, "", "", null, "", "", "No counterpart", ""));
        }, () -> {}, new RelationSearchEngine.Observer() {}, false, 32_000, q -> 1, null, plan());
        var result = engine.search(TEXT, List.of(READ, WRITE), new Limits(3, 5, 1, 16), true, true);
        assertThat(seen).containsExactly("NAVIGATE/CONSUMES/order", "VERIFY/CONSUMES/order", "NAVIGATE/PRODUCES/result");
        assertThat(result.edges()).extracting(Edge::targetId).containsExactly("order");
        assertThat(result.unfinished()).allMatch(work -> work.reason().equals("CALL_BUDGET"))
                .flatExtracting(Unfinished::targets).containsExactlyInAnyOrder("result", "inventory");
    }

    @Test void limitedBudgetCoversIndependentSourcesBeforeLowPriorityTails() {
        var old = plan();
        var current = old.withCoveragePriority();
        var json = JsonMapper.builder().build();
        var restored = json.readValue(json.writeValueAsString(current), CandidateRetrievalPlan.class);
        assertThat(restored).isEqualTo(current);
        assertThat(restored.prioritizesSharedPassages()).isFalse();
        assertThat(CandidateCohort.isReviewPolicy(CandidateCohort.reviewPolicy(restored))).isTrue();
        assertThat(old.prioritizesCoverage()).isFalse();
        var routes = new ArrayList<Intent>();
        for (int i = 0; i < 16; i++) {
            var source = contribution(node("BP", "process-" + i), INSPECT.quote());
            routes.add(new Intent(source, "CONSUMES", Direction.OUTGOING, List.of(ORDER, EXTRA, RESULT)));
        }
        routes.add(REVERSE);
        var previous = exercise(routes, old, 32);
        var covered = exercise(routes, restored, 32);
        assertThat(covered.calls()).isEqualTo(32);
        assertThat(covered.edges()).hasSize(16);
        assertThat(previous.edges().size()).isLessThan(covered.edges().size());
        assertThat(covered.unfinished()).allMatch(work -> work.reason().equals("CALL_BUDGET"));
        assertThat(covered.trace()).filteredOn(t -> t.phase() == Phase.VERIFY).hasSize(16);
        var complete = exercise(routes, restored, 100);
        assertThat(complete.unfinished()).isEmpty();
        assertThat(complete.trace()).containsExactlyInAnyOrderElementsOf(exercise(routes, old, 100).trace());
    }

    private static Result exercise(List<Intent> routes, CandidateRetrievalPlan plan, int calls) {
        var engine = new RelationSearchEngine(node -> List.of(), query -> {
            String id = query.candidates().getFirst().id();
            return List.of("order".equals(id) ? new Decision(id,
                    query.phase() == Phase.NAVIGATE ? Outcome.MATCH : Outcome.VERIFIED,
                    "Retrieve order", INSPECT.quote(), Necessity.REQUIRED, "", "", "Inspect against order", "")
                    : new Decision(id, Outcome.REJECT, "", "", null, "", "", "No counterpart", ""));
        }, () -> {}, new RelationSearchEngine.Observer() {}, false, 32_000, q -> 1, null, plan);
        return engine.search(TEXT, routes, new Limits(calls, 5, 1, 128), true, true);
    }

    private static CandidateRetrievalPlan plan() {
        var policy = CandidateRetrievalPlan.ADJACENT_TARGET_POLICY;
        var spans = CandidateRetrievalPlan.sourceSpans(TEXT, policy);
        return new CandidateRetrievalPlan(policy, StableIdentityHash.sha256(TEXT), 2, CODES, List.of(
                new CandidateRetrievalPlan.Query(spans.get(0), "CATALOGUE_HYBRID", CODES, List.of("inspect", "order")),
                new CandidateRetrievalPlan.Query(spans.get(1), "CATALOGUE_HYBRID", CODES, List.of("result"))))
                .withGroundedPairPriority();
    }

    private static List<SourceAssessment> sources(Contribution... parts) {
        return java.util.Arrays.stream(parts).map(part -> new SourceAssessment(part.source(), List.of(part), "Required", "")).toList();
    }

    private static Contribution contribution(Node node, String quote) {
        return new Contribution(node, node.name(), quote, "");
    }

    private static Node node(String root, String id) {
        return new Node(id, root, id, id, false);
    }
}
