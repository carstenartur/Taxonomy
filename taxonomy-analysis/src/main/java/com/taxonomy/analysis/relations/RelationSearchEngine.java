package com.taxonomy.analysis.relations;

import com.taxonomy.analysis.assessment.ChildAssessmentContract;
import java.util.*;
import java.util.function.Supplier;
import java.util.function.ToIntFunction;
import com.taxonomy.dto.CandidateRetrievalPlan;
import static com.taxonomy.dto.RelationSearchModel.*;

/** Bounded, request-local hierarchy search. Navigation never implies an architectural edge. */
public final class RelationSearchEngine {
    private final Catalogue catalogue;
    private final Evaluator evaluator;
    private final Runnable checkpoint;
    private final Observer observer;
    private final boolean externalBudget;
    private final int maxPromptCharacters;
    private final ToIntFunction<Query> requestCharacters;
    private final WrapperEvaluator wrapperEvaluator;
    private final CandidateRetrievalPlan retrievalPlan;
    private final com.taxonomy.dto.PreparedRelationGraph.Focus preparedFocus;

    @FunctionalInterface
    interface WrapperEvaluator {
        WrapperEvaluation evaluate(Query root, Query wrapper);
    }

    /** The wrapper's answer becomes effective only at its ordinary queued turn. */
    record WrapperEvaluation(Decision root, Supplier<Decision> wrapper) { }

    public interface Observer {
        default void started(Query query, int depth) { }
        default void finished(Intent intent, boolean complete) { }
        default void verified(Edge edge) { }
    }

    public RelationSearchEngine(Catalogue catalogue, Evaluator evaluator, Runnable checkpoint) {
        this(catalogue, evaluator, checkpoint, new Observer() { }, false);
    }

    public RelationSearchEngine(Catalogue catalogue, Evaluator evaluator, Runnable checkpoint,
                                Observer observer, boolean externalBudget) {
        this(catalogue, evaluator, checkpoint, observer, externalBudget, 16_000);
    }
    public RelationSearchEngine(Catalogue catalogue, Evaluator evaluator, Runnable checkpoint,
                                Observer observer, boolean externalBudget, int maxPromptCharacters) {
        this(catalogue, evaluator, checkpoint, observer, externalBudget, maxPromptCharacters,
                query -> RelationSearchProtocol.requestCharacters(RelationSearchProtocol.decisionPrompt(query, Map.of())));
    }
    RelationSearchEngine(Catalogue catalogue, Evaluator evaluator, Runnable checkpoint, Observer observer,
                         boolean externalBudget, int maxPromptCharacters, ToIntFunction<Query> requestCharacters) {
        this(catalogue, evaluator, checkpoint, observer, externalBudget, maxPromptCharacters, requestCharacters, null);
    }
    RelationSearchEngine(Catalogue catalogue, Evaluator evaluator, Runnable checkpoint, Observer observer,
                         boolean externalBudget, int maxPromptCharacters, ToIntFunction<Query> requestCharacters,
                         WrapperEvaluator wrapperEvaluator) {
        this(catalogue, evaluator, checkpoint, observer, externalBudget, maxPromptCharacters, requestCharacters,
                wrapperEvaluator, null);
    }
    RelationSearchEngine(Catalogue catalogue, Evaluator evaluator, Runnable checkpoint, Observer observer,
                         boolean externalBudget, int maxPromptCharacters, ToIntFunction<Query> requestCharacters,
                         WrapperEvaluator wrapperEvaluator, CandidateRetrievalPlan retrievalPlan) {
        this(catalogue, evaluator, checkpoint, observer, externalBudget, maxPromptCharacters, requestCharacters,
                wrapperEvaluator, retrievalPlan, null);
    }
    RelationSearchEngine(Catalogue catalogue, Evaluator evaluator, Runnable checkpoint, Observer observer,
                         boolean externalBudget, int maxPromptCharacters, ToIntFunction<Query> requestCharacters,
                         WrapperEvaluator wrapperEvaluator, CandidateRetrievalPlan retrievalPlan,
                         com.taxonomy.dto.PreparedRelationGraph.Focus preparedFocus) {
        this.retrievalPlan = retrievalPlan;
        this.preparedFocus = retrievalPlan != null && retrievalPlan.completesPreparedRoutes() ? preparedFocus : null;
        this.catalogue = Objects.requireNonNull(catalogue);
        this.evaluator = Objects.requireNonNull(evaluator);
        this.checkpoint = Objects.requireNonNull(checkpoint);
        this.observer = Objects.requireNonNull(observer);
        this.externalBudget = externalBudget;
        this.maxPromptCharacters = maxPromptCharacters;
        this.requestCharacters = Objects.requireNonNull(requestCharacters);
        this.wrapperEvaluator = wrapperEvaluator;
    }

    /** Malformed provider output is distinct from a negative semantic decision. */
    public static final class InvalidResponseException extends IllegalArgumentException {
        private static final long serialVersionUID = 1L;
        public InvalidResponseException(String message) { super(message); }
    }

    /** Carries already verified results when cancellation, memory pressure or an upstream call stops work. */
    public static final class InterruptedSearchException extends IllegalStateException {
        private static final long serialVersionUID = 1L;
        private final transient Result partialResult;
        InterruptedSearchException(RuntimeException cause, Result partialResult) {
            super(cause.getMessage(), cause); this.partialResult = partialResult;
        }
        public Result partialResult() { return partialResult; }
    }

    public Result search(String original, List<Intent> intents, Limits limits) {
        return search(original, intents, limits, true);
    }

    Result search(String original, List<Intent> intents, Limits limits, boolean orderedDescendants) {
        return search(original, intents, limits, orderedDescendants, false);
    }

    Result search(String original, List<Intent> intents, Limits limits, boolean orderedDescendants, boolean fairIntents) {
        return search(original, intents, limits, orderedDescendants, fairIntents, false);
    }

    Result search(String original, List<Intent> intents, Limits limits, boolean orderedDescendants,
                  boolean fairIntents, boolean reviewBranches) {
        return search(original, intents, limits, orderedDescendants, fairIntents, reviewBranches, false, (edge, review) -> List.of());
    }

    Result search(String original, List<Intent> intents, Limits limits, boolean orderedDescendants,
                  boolean fairIntents, boolean reviewBranches, boolean protectBranchReview, GapSearch searchGap) {
        Objects.requireNonNull(intents); Objects.requireNonNull(limits);
        if (original == null || original.isBlank()) throw new IllegalArgumentException("Missing original requirement");
        if (fairIntents && !orderedDescendants) throw new IllegalArgumentException("Fair intents require ordered descendants");
        return new Run(original, limits, orderedDescendants, fairIntents, reviewBranches, protectBranchReview, searchGap).execute(List.copyOf(intents));
    }

    @FunctionalInterface
    interface GapSearch {
        List<Intent> discover(Edge predecessor, int reservedReviewCalls);
    }

    private record Work(Query query, int depth, Set<String> path) { }

    private final class Run {
        private final String original;
        private final Limits limits;
        private final boolean orderedDescendants;
        private final boolean fairIntents;
        private final boolean reviewBranches;
        private final GapSearch searchGap;
        private final boolean protectBranchReview;
        private final BitSet unstartedBranches = new BitSet();
        private final long started = System.nanoTime();
        private final Deque<Seed> active = new ArrayDeque<>();
        private final List<Work> followups = new ArrayList<>();
        private final Set<String> targetCues = CandidateDutyReview.targetCues(retrievalPlan);
        private final Set<String> contributors = new HashSet<>();
        private final Set<Query> scheduled = new HashSet<>();
        private final Set<Edge> edges = new LinkedHashSet<>();
        private final Set<Contribution> checkedHandoffs = new HashSet<>();
        private final List<Unfinished> unfinished = new ArrayList<>();
        private final List<Trace> trace = new ArrayList<>();
        private int calls;
        private int visited;
        private List<Intent> seeds = List.of();
        private int nextSeed;
        private final Map<FunctionalHandoffPlanner.Boundary, List<Integer>> flowContinuations = new HashMap<>();
        private final ArrayDeque<Integer> preferred = new ArrayDeque<>();
        private final BitSet admitted = new BitSet();
        private final BitSet promoted = new BitSet();
        private Seed activeSeed;
        private boolean admitNext = true;

        private final class Seed {
            final Intent intent;
            final Deque<Work> queue = new ArrayDeque<>();
            final Map<String, Unfinished> refinementGaps = new LinkedHashMap<>();
            final Map<Work, Supplier<Decision>> wrapperAnswers = new HashMap<>();
            boolean incomplete;
            Seed(Intent intent) { this.intent = intent; }
        }

        Run(String original, Limits limits, boolean orderedDescendants, boolean fairIntents, boolean reviewBranches,
            boolean protectBranchReview, GapSearch searchGap) {
            this.protectBranchReview = protectBranchReview;
            this.searchGap = searchGap;
            this.original = original;
            this.limits = limits;
            this.orderedDescendants = orderedDescendants;
            this.fairIntents = fairIntents;
            this.reviewBranches = reviewBranches;
        }

        Result execute(List<Intent> intents) {
            for (Intent intent : intents) {
                // All supplied root sets are known before the first remote evaluation.
                validateCandidates(intent.roots());
                if (!original.contains(intent.contribution().quote())) {
                    throw new IllegalArgumentException("Contribution evidence is not an original quote");
                }
                if (intent.contribution().source().container()) {
                    throw new IllegalArgumentException("A navigation-only source cannot assert a contribution");
                }
            }
            if (retrievalPlan != null && retrievalPlan.prioritizesCoverage())
                for (var intent : intents) contributors.add(intent.contribution().source().id());
            seeds = new ArrayList<>(intents);
            for (int i = 0; i < intents.size(); i++) {
                var intent = intents.get(i);
                if (FunctionalHandoffPlanner.directPeer(intent) == null) continue;
                if (protectBranchReview && intent.contribution().gapPredecessorKey() == null
                        && intent.contribution().handoff().branch() != null) unstartedBranches.set(i);
                if (intent.contribution().handoff().position() != Handoff.Position.START)
                    flowContinuations.computeIfAbsent(FunctionalHandoffPlanner.boundary(intent.contribution(), true),
                            unused -> new ArrayList<>()).add(i);
            }
            while (!active.isEmpty() || nextSeed < seeds.size()) {
                Work work = nextWork();
                if (work == null) break;
                work = withoutCheckedHandoff(work);
                if (work == null) continue;
                Query q = work.query();
                try { checkpoint.run(); }
                catch (RuntimeException stopped) { interrupt(work, stopped); }
                if (!externalBudget && calls >= limits.maxCalls()) {
                    issue(q, "CALL_BUDGET", ""); drain("CALL_BUDGET"); break;
                }
                calls++;
                List<Decision> decisions;
                try {
                    observer.started(q, work.depth());
                    decisions = validate(q, evaluate(work));
                } catch (com.taxonomy.analysis.recovery.AnalysisCheckpointSession.DeferredException deferred) {
                    issue(q, deferred.getMessage(), ""); drain(deferred.getMessage()); break;
                } catch (InvalidResponseException invalid) {
                    issue(q, "INVALID_RESPONSE", invalid.getMessage());
                    continue;
                } catch (RuntimeException stopped) {
                    interrupt(work, stopped);
                    throw new AssertionError("unreachable");
                }
                visited++;
                String contributionKey = contributionKey(q);
                for (int i = 0; i < q.candidates().size(); i++) {
                    Node node = q.candidates().get(i);
                    Decision decision = decisions.get(i);
                    if (decision.outcome() == Outcome.MATCH && node.container()) {
                        trace.add(new Trace(q.contribution().source().id(), q.type(), q.direction(),
                                q.phase(), node.id(), Outcome.DESCEND,
                                "Generic match led to refinement: " + decision.rationale(), contributionKey));
                        activeSeed.refinementGaps.putIfAbsent(node.id(), new Unfinished(q.contribution().source().id(), q.type(), q.direction(),
                                List.of(node.id()), "ENDPOINT_REFINEMENT",
                                "Which specific catalogue counterpart performs the required function below " + node.name() + "?",
                                contributionKey, node.root()));
                        descend(work, node);
                        continue;
                    }
                    trace.add(new Trace(q.contribution().source().id(), q.type(), q.direction(),
                            q.phase(), node.id(), decision.outcome(), decision.rationale(), contributionKey));
                    switch (decision.outcome()) {
                        case REJECT -> { /* Pruned by policy; trace retains the negative assessment. */ }
                        case UNRESOLVED -> addUnfinished(new Unfinished(q.contribution().source().id(),
                                q.type(), q.direction(), List.of(node.id()), unfinishedReason(decision.question()),
                                decision.question(), contributionKey, node.root(), decision.questionOwner()));
                        case MATCH -> enqueue(q.contribution(), q.type(), q.direction(), Phase.VERIFY,
                                List.of(node), decision, work.depth(), work.path());
                        case VERIFIED -> {
                            work.path().forEach(activeSeed.refinementGaps::remove);
                            Edge edge = new Edge(q.contribution(), node, q.type(), q.direction(), decision);
                            if (edges.add(edge)) {
                                observer.verified(edge);
                                if (edge.unconditionalHandoff()) checkedHandoffs.add(edge.contribution());
                                prioritizeSuccessors(edge);
                            }
                        }
                        case DESCEND -> descend(work, node);
                    }
                }
                scheduleFollowups();
            }
            finishReadySeeds();
            return snapshot();
        }

        private void prioritizeSuccessors(Edge edge) {
            if (!FunctionalHandoffPlanner.eligiblePredecessor(edge, reviewBranches)) return;
            boolean before = edge.contribution().handoff().position() == Handoff.Position.END;
            var boundary = FunctionalHandoffPlanner.boundary(edge.contribution(), false);
            var candidates = before ? null : flowContinuations.get(boundary);
            boolean found = false;
            for (int index : candidates == null ? List.<Integer>of() : candidates) {
                if (!FunctionalHandoffPlanner.compatible(edge, seeds.get(index).contribution())) continue;
                found = true;
                if (!admitted.get(index) && !promoted.get(index)) {
                    preferred.add(index);
                    promoted.set(index);
                }
            }
            if (found) return;
            List<Intent> proposals;
            try {
                proposals = searchGap.discover(edge, reservedReviewCalls());
            } catch (RuntimeException stopped) {
                // This edge is settled. A target provider/cancellation failure while seeking its successor
                // must retain the verified predecessor and the still-open ordinary queues.
                scheduleFollowups();
                drain("INTERRUPTED");
                throw new InterruptedSearchException(stopped, snapshot());
            }
            for (var proposal : proposals) {
                var required = before ? FunctionalHandoffPlanner.boundary(edge.contribution(), true) : boundary;
                if (!required.equals(FunctionalHandoffPlanner.boundary(proposal.contribution(), !before))
                        || FunctionalHandoffPlanner.directPeer(proposal) == null || seeds.contains(proposal)) continue;
                int index = seeds.size();
                seeds.add(proposal);
                flowContinuations.computeIfAbsent(FunctionalHandoffPlanner.boundary(proposal.contribution(), true),
                        unused -> new ArrayList<>()).add(index);
                preferred.add(index);
                promoted.set(index);
            }
        }

        private int reservedReviewCalls() {
            if (!protectBranchReview) return 0;
            // Each concrete MATCH already consumed navigation. Preserve every outstanding verification,
            // and one navigation/verification pair for an as-yet unexamined source-grounded branch.
            int calls = unstartedBranches.isEmpty() ? 0 : 2;
            for (var seed : active) for (var work : seed.queue)
                if (work.query().phase() == Phase.VERIFY) calls++;
            return calls;
        }

        private Work withoutCheckedHandoff(Work work) {
            var q = work.query();
            if (q.phase() != Phase.NAVIGATE || !checkedHandoffs.contains(q.contribution())) return work;
            var h = q.contribution().handoff();
            if (q.direction() != h.direction() || !q.type().equals(h.type())) return work;
            var remaining = q.candidates().stream().filter(n -> !n.id().equals(h.peerId())).toList();
            if (remaining.size() == q.candidates().size()) return work;
            if (remaining.isEmpty()) return null;
            return new Work(new Query(q.original(), q.contribution(), q.type(), q.direction(), q.phase(), remaining, null),
                    work.depth(), work.path());
        }

        private Work nextWork() {
            while (true) {
                finishReadySeeds();
                if (active.isEmpty() && nextSeed == seeds.size()) return null;
                if (fairIntents) {
                    // A concrete proposal is already paid for. Verify it before widening the search.
                    for (Seed seed : active) if (seed.queue.getFirst().query().phase() == Phase.VERIFY) {
                        activeSeed = seed;
                        return seed.queue.removeFirst();
                    }
                }
                // Give a bounded first round its leading packets before a large root consumes
                // the slice with tail batches. Verification and explicit handoffs still go first.
                boolean firstRound = fairIntents && nextSeed < Math.min(seeds.size(), GroundedRelationOrder.FIRST_ROUND)
                        && targetCues.contains(seeds.get(nextSeed).contribution().source().id())
                        && seeds.get(nextSeed).roots().stream().anyMatch(node -> targetCues.contains(node.id()));
                if (fairIntents && !contributors.isEmpty() && nextSeed < Math.min(seeds.size(), RelationCoverageOrder.LIMIT)
                        && seeds.get(nextSeed).roots().stream().anyMatch(node -> contributors.contains(node.id())))
                    firstRound = true;
                if (nextSeed < seeds.size() && (!preferred.isEmpty() || active.isEmpty() || fairIntents && admitNext || firstRound)) {
                    int index = preferred.isEmpty() ? nextSeed : preferred.removeFirst();
                    unstartedBranches.clear(index);
                    admitted.set(index);
                    nextSeed = admitted.nextClearBit(nextSeed);
                    Intent intent = seeds.get(index);
                    activeSeed = new Seed(intent); active.addLast(activeSeed);
                    enqueue(intent.contribution(), intent.type(), intent.direction(), Phase.NAVIGATE,
                            intent.roots(), null, 0, Set.of());
                    if (activeSeed.queue.isEmpty()) continue;
                    admitNext = false;
                    return activeSeed.queue.removeFirst();
                }
                activeSeed = active.getFirst();
                if (fairIntents) {
                    active.addLast(active.removeFirst());
                    // Alternate an existing navigation quantum with one unstarted intent.
                    admitNext = true;
                }
                return activeSeed.queue.removeFirst();
            }
        }

        private void finishReadySeeds() {
            for (Seed seed : List.copyOf(active)) if (seed.queue.isEmpty()) finishSeed(seed);
        }

        private void finishSeed(Seed seed) {
            if (!seed.refinementGaps.isEmpty()) {
                unfinished.addAll(seed.refinementGaps.values());
                seed.incomplete = true;
            }
            active.remove(seed);
            observer.finished(seed.intent, !seed.incomplete);
            if (activeSeed == seed) activeSeed = null;
        }

        private void descend(Work work, Node node) {
            Query q = work.query();
            if (node.id().equals(FunctionalHandoffPlanner.directPeer(activeSeed.intent))) {
                addUnfinished(new Unfinished(q.contribution().source().id(), q.type(), q.direction(), List.of(node.id()),
                        "ENDPOINT_REFINEMENT", "Which specific counterpart performs the proposed transfer below " + node.name() + "?",
                        contributionKey(q), node.root()));
                return;
            }
            if (work.depth() >= limits.maxDepth()) {
                addUnfinished(new Unfinished(q.contribution().source().id(), q.type(), q.direction(),
                        List.of(node.id()), "DEPTH_LIMIT", "", contributionKey(q), node.root()));
                return;
            }
            List<Node> children;
            try {
                children = List.copyOf(catalogue.children(node));
                // Newly discovered invalid candidates stop with the same partial-result
                // contract as other catalogue failures, preserving verified evidence.
                validateCandidates(children);
            }
            catch (RuntimeException failed) { interrupt(work, failed); return; }
            if (children.isEmpty()) {
                addUnfinished(new Unfinished(q.contribution().source().id(), q.type(), q.direction(),
                        List.of(node.id()), "NO_CHILDREN", "Refinement was requested but the catalogue has no children.", contributionKey(q), node.root()));
                return;
            }
            Set<String> path = new HashSet<>(work.path()); path.add(node.id());
            List<Node> safe = new ArrayList<>();
            for (Node child : children) {
                if (path.contains(child.id())) {
                    addUnfinished(new Unfinished(q.contribution().source().id(), q.type(), q.direction(),
                            List.of(child.id()), "CYCLE", "", contributionKey(q), child.root()));
                } else { safe.add(child); }
            }
            enqueue(q.contribution(), q.type(), q.direction(), Phase.NAVIGATE, safe, null,
                    work.depth() + 1, Set.copyOf(path));
        }

        private void enqueue(Contribution contribution, String type, Direction direction, Phase phase,
                             List<Node> candidates, Decision proposal, int depth, Set<String> path) {
            boolean followup = phase == Phase.VERIFY || depth > 0;
            for (Query query : queries(contribution, type, direction, phase, candidates, proposal)) {
                Work work = new Work(query, depth, path);
                if (followup && orderedDescendants) {
                    followups.add(work);
                } else if (admit(query)) {
                    if (followup) activeSeed.queue.addFirst(work); // Historical grants replay the original paid prefix.
                    else activeSeed.queue.addLast(work);
                }
            }
        }

        private boolean admit(Query query) {
            if (scheduled.contains(query)) return false;
            if (!externalBudget && scheduled.size() >= limits.maxWorkItems()) {
                issue(query, "WORK_LIMIT", "");
                return false;
            }
            return scheduled.add(query);
        }

        private void scheduleFollowups() {
            if (followups.isEmpty()) return;
            // Stable sort preserves candidate and split-batch order within each phase.
            // Admit verification before exploration, even when only one work slot remains.
            followups.sort(Comparator.comparing(work -> work.query().phase() != Phase.VERIFY));
            followups.removeIf(work -> !admit(work.query()));
            followups.reversed().forEach(activeSeed.queue::addFirst);
            followups.clear();
        }

        private List<Query> queries(Contribution contribution, String type, Direction direction, Phase phase,
                                    List<Node> candidates, Decision proposal) {
            validateCandidates(candidates);
            List<Node> ordered = retrievalPlan != null && retrievalPlan.ranksTargets()
                    ? CandidateDutyReview.targets(original, contribution.quote(), candidates, retrievalPlan, targetCues)
                    : candidates.stream().sorted(Comparator.comparing(Node::id)).toList();
            if (preparedFocus != null) {
                var ids = candidates.stream().map(Node::id).collect(java.util.stream.Collectors.toSet());
                var preferred = RelationSearchProtocol.scopedHints(preparedFocus, contribution.source().id(), type, direction, ids)
                        .stream().map(hint -> direction == Direction.OUTGOING ? hint.targetCode() : hint.sourceCode())
                        .collect(java.util.stream.Collectors.toSet());
                ordered = ordered.stream().sorted(Comparator.comparing(node -> !preferred.contains(node.id()))).toList();
            }
            List<Query> batches = new ArrayList<>();
            for (List<Node> batch : RelationCandidateBatches.split(ordered, limits.batchSize(), maxPromptCharacters,
                    offered -> requestCharacters.applyAsInt(new Query(original, contribution, type, direction, phase, offered, proposal)))) {
                batches.add(new Query(original, contribution, type, direction, phase, batch, proposal));
            }
            return batches;
        }

        private List<Decision> validate(Query q, List<Decision> response) {
            return validateResponse(q, response);
        }

        private List<Decision> evaluate(Work work) {
            Query query = work.query();
            var wrapperAnswer = activeSeed.wrapperAnswers.remove(work);
            if (wrapperAnswer != null) {
                Decision accepted = wrapperAnswer.get();
                if (accepted != null) return List.of(accepted);
            }
            if (wrapperEvaluator != null && work.depth() == 0 && limits.maxDepth() > 0
                    && query.phase() == Phase.NAVIGATE && query.candidates().size() == 1) {
                Node root = query.candidates().getFirst();
                if (root.container() && root.id().equals(root.root())) {
                    var combined = evaluateRootAndWrapper(work, root);
                    if (combined != null) return List.of(combined);
                }
            }
            return evaluator.evaluate(query);
        }

        private Decision evaluateRootAndWrapper(Work work, Node root) {
            List<Node> children;
            try {
                children = List.copyOf(catalogue.children(root));
                validateCandidates(children);
            } catch (com.taxonomy.analysis.service.AnalysisStoppedException stopped) {
                throw stopped;
            } catch (RuntimeException unavailable) {
                com.taxonomy.analysis.service.AnalysisExecutionFailures.rethrow(unavailable);
                // The ordinary descent owns catalogue failures if the root is actually entered.
                return null;
            }
            if (children.size() != 1 || !ConditionalRootNavigation.isRootWithWrapper(root, children.getFirst())) return null;
            Query query = work.query();
            var wrapperQuery = new Query(query.original(), query.contribution(), query.type(), query.direction(),
                    Phase.NAVIGATE, children, null);
            var combined = wrapperEvaluator.evaluate(query, wrapperQuery);
            if (combined == null) return null;
            if (combined.wrapper() != null && (combined.root().outcome() == Outcome.DESCEND || combined.root().outcome() == Outcome.MATCH)) {
                var path = new HashSet<>(work.path());
                path.add(root.id());
                activeSeed.wrapperAnswers.put(new Work(wrapperQuery, work.depth() + 1, Set.copyOf(path)), combined.wrapper());
            }
            return combined.root();
        }

        private void interrupt(Work current, RuntimeException stopped) {
            scheduleFollowups(); // Include work already identified in this response before a later sibling failed.
            issue(current.query(), "INTERRUPTED", ""); drain("INTERRUPTED");
            throw new InterruptedSearchException(stopped, snapshot());
        }
        private void drain(String reason) {
            for (Seed seed : List.copyOf(active)) {
                activeSeed = seed;
                while (!seed.queue.isEmpty()) issue(seed.queue.removeFirst().query(), reason, "");
            }
            activeSeed = null;
            Set<Query> reported = new HashSet<>();
            while (nextSeed < seeds.size()) {
                Intent seed = seeds.get(nextSeed);
                nextSeed = admitted.nextClearBit(nextSeed + 1);
                for (Query query : queries(seed.contribution(), seed.type(), seed.direction(), Phase.NAVIGATE, seed.roots(), null)) {
                    if (!scheduled.contains(query) && reported.add(query)) issue(query, reason, "");
                }
            }
            // Historical reports list remaining batches before unresolved refinement gaps.
            finishReadySeeds();
        }
        private void issue(Query q, String reason, String question) {
            String root = q.candidates().stream().map(Node::root).distinct().count() == 1 ? q.candidates().getFirst().root() : null;
            addUnfinished(new Unfinished(q.contribution().source().id(), q.type(), q.direction(),
                    q.candidates().stream().map(Node::id).toList(), reason, question, contributionKey(q), root));
        }
        private void addUnfinished(Unfinished issue) {
            unfinished.add(issue);
            if (activeSeed != null) activeSeed.incomplete = true;
        }
        private Result snapshot() {
            return new Result(List.copyOf(edges), unfinished, trace, calls, visited,
                    (System.nanoTime() - started) / 1_000_000);
        }
    }

    /** A target decision belongs to one contribution, independently of batching and navigation/verification. */
    private static String contributionKey(Query query) {
        return contributionKey(query.contribution(), query.type(), query.direction());
    }
    static String contributionKey(Contribution source, String type, Direction direction) {
        // The enclosing report separately binds and validates the original requirement hash.
        if (source.handoff() != null) {
            var h = source.handoff();
            String key = com.taxonomy.analysis.recovery.AnalysisCheckpointSession.digest("functional-handoff-v1", source.source().id(),
                    source.text(), source.quote(), source.condition(), type, direction.name(), h.goalQuote(), h.actorQuote(),
                    h.objectQuote(), h.inputState(), h.outputState(), h.peerId(), h.type(), Objects.toString(h.direction(), ""),
                    Objects.toString(h.transfer(), ""), h.position().name());
            if (source.gapPredecessorKey() != null)
                key = com.taxonomy.analysis.recovery.AnalysisCheckpointSession.digest("result-side-proposal-v1", source.gapPredecessorKey(), key);
            if (h.branch() == null) return key;
            return com.taxonomy.analysis.recovery.AnalysisCheckpointSession.digest("functional-branch-v1", key,
                    h.branch().propositionQuote(), h.branch().holds().toString(), h.branch().conditionQuote());
        }
        return com.taxonomy.analysis.recovery.AnalysisCheckpointSession.digest(source.source().id(),
                source.text(), source.quote(), source.condition(), type, direction.name());
    }

    /** Shared with the protocol so durable answers are validated before they are committed. */
    static List<Decision> validateResponse(Query q, List<Decision> response) {
        if (response == null || response.size() != q.candidates().size()) invalid("Every offered candidate requires exactly one decision");
        Map<String, Decision> byId = new HashMap<>();
        for (Decision d : response) {
            if (d == null || d.targetId() == null || d.outcome() == null || blank(d.rationale())
                    || byId.putIfAbsent(d.targetId(), d) != null) invalid("Missing or duplicate decision fields");
        }
        List<Decision> result = new ArrayList<>();
        for (Node node : q.candidates()) {
            Decision d = byId.get(node.id());
            if (d == null) invalid("Response contains an unknown or missing target ID");
            if ((q.phase() == Phase.NAVIGATE && d.outcome() == Outcome.VERIFIED)
                    || (q.phase() == Phase.VERIFY && (d.outcome() == Outcome.DESCEND || d.outcome() == Outcome.MATCH))) {
                invalid("Decision is not permitted in this phase");
            }
            if (d.outcome() == Outcome.UNRESOLVED && blank(d.question())) invalid("Unresolved decision requires a question");
            if (d.outcome() == Outcome.REJECT && (!blank(d.question()) || !blank(d.contribution()) || !blank(d.quote())
                    || d.necessity() != null || !blank(d.condition()) || !blank(d.alternativeGroup()))) {
                invalid("A rejection cannot carry an open question or a positive claim");
            }
            if (d.outcome() == Outcome.MATCH || d.outcome() == Outcome.VERIFIED) {
                // A well-formed container match is routing evidence. The walk
                // refines it without paying for verification of an umbrella.
                if (node.id().equals(q.contribution().source().id()) || d.outcome() == Outcome.VERIFIED && node.container()) {
                    invalid("Not a concrete distinct endpoint");
                }
                if (blank(d.contribution()) || blank(d.quote()) || !q.original().contains(d.quote()) || d.necessity() == null) {
                    invalid("Positive relation requires a scoped contribution and exact original evidence");
                }
                if (!d.preparedConditionsSupportedBy(q.original()))
                    invalid("Positive relation requires an exact original quote supporting every catalogue condition");
                if (!blank(d.question())) invalid("A positive decision with an open question must be unresolved");
                if (d.necessity() == Necessity.ALTERNATIVE && blank(d.alternativeGroup())) invalid("Alternative requires an explicit choice group");
                if (d.necessity() != Necessity.ALTERNATIVE && !blank(d.alternativeGroup())) invalid("Only alternatives may name a choice group");
                if (d.necessity() == Necessity.OPTIONAL && blank(d.condition())) invalid("Optional relation requires an explicit condition");
                if (q.phase() == Phase.VERIFY && !sameClaim(q.proposal(), d)) invalid("Verification must not replace the proposed claim");
            }
            result.add(d);
        }
        return List.copyOf(result);
    }

    private static void validateCandidates(List<Node> candidates) {
        ChildAssessmentContract.validateCandidates(candidates.stream().map(Node::id).toList());
    }

    private static boolean sameClaim(Decision a, Decision b) {
        if (a.preparedEvidence().size() != b.preparedEvidence().size()) return false;
        for (int i = 0; i < a.preparedEvidence().size(); i++)
            if (!a.preparedEvidence().get(i).sameClaim(b.preparedEvidence().get(i))) return false;
        return Objects.equals(a.targetId(), b.targetId()) && Objects.equals(a.contribution(), b.contribution())
                && Objects.equals(a.quote(), b.quote()) && a.necessity() == b.necessity()
                && Objects.equals(a.condition(), b.condition()) && Objects.equals(a.alternativeGroup(), b.alternativeGroup());
    }
    private static boolean blank(String s) { return s == null || s.isBlank(); }
    private static String unfinishedReason(String question) {
        if ("RELATION_LEFT_OPEN".equals(question)) return "LEFT_OPEN";
        if (!question.startsWith("TECHNICAL_ASSESSMENT_FAILURE:")) return "UNRESOLVED";
        for (String reason : List.of("CALL_BUDGET", "TOTAL_CALL_BUDGET", "WORK_LIMIT", "SOURCE_LIMIT", "PROMPT_BUDGET"))
            if (question.startsWith("TECHNICAL_ASSESSMENT_FAILURE: " + reason + ":")) return reason;
        return "INVALID_RESPONSE";
    }
    private static void invalid(String reason) { throw new InvalidResponseException(reason); }
}
