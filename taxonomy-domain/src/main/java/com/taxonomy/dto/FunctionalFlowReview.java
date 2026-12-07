package com.taxonomy.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.taxonomy.dto.RelationSearchModel.*;
import java.util.*;

/** Model-reviewed design evidence for a single quoted outcome, actor and business object. */
public record FunctionalFlowReview(String goalQuote, String actorQuote, String objectQuote,
                                    List<Step> steps, List<Integer> connectedPath,
                                    @JsonInclude(JsonInclude.Include.NON_EMPTY) List<Integer> conditionalPath,
                                    @JsonInclude(JsonInclude.Include.NON_NULL) ConditionReview conditionReview,
                                    @JsonInclude(JsonInclude.Include.NON_EMPTY) List<BranchEvidence> branchEvidence) {
    public enum Compatibility { BRANCH_CONSISTENT, COMPATIBILITY_OPEN, CONFLICT }
    /** The path is one witnessed route. A conflict describes that route only. */
    public record ConditionReview(Compatibility state, List<Integer> path, List<Handoff.Branch> guards) {
        public ConditionReview {
            path = List.copyOf(path);
            guards = List.copyOf(guards);
        }
    }
    /** Verified individual handoffs under one recorded decision. Joins are representative adjacent pairs, not a path. */
    public record BranchEvidence(Handoff.Branch guard, List<Integer> stepIndices, List<Join> joins) {
        public BranchEvidence {
            Objects.requireNonNull(guard);
            stepIndices = List.copyOf(stepIndices);
            joins = List.copyOf(joins);
        }
    }
    public record Join(int before, int after) {}
    private record BranchEndpoint(Handoff.Branch guard, Endpoint endpoint) {}
    public enum State { OPEN, CONDITIONAL, CHECKED }
    public enum PathGap {
        MISSING_START, MISSING_END, UNCONFIRMED_STEPS, UNMAPPED_STEPS, DISCONNECTED_BOUNDARY,
        CONDITION_COMPATIBILITY_OPEN, CONDITION_CONFLICT, NO_FUNCTIONAL_TRANSFER
    }
    /** Indices refer to the unchanged step inventory. Diagnostics never upgrade a proposed or conditional transfer. */
    public record PathDiagnostic(PathGap kind, List<Integer> stepIndices) {
        public PathDiagnostic {
            Objects.requireNonNull(kind);
            stepIndices = List.copyOf(stepIndices);
        }
    }
    public record Step(String sourceId, String targetId, String inputState, String outputState,
                       Handoff.Position position, State state, String condition,
                       @JsonInclude(JsonInclude.Include.NON_NULL) String catalogueSourceId,
                       @JsonInclude(JsonInclude.Include.NON_NULL) String catalogueRelation,
                       @JsonInclude(JsonInclude.Include.NON_NULL) String catalogueTargetId) {
        public Step(String sourceId, String targetId, String inputState, String outputState,
                    Handoff.Position position, State state, String condition) {
            this(sourceId, targetId, inputState, outputState, position, state, condition, null, null, null);
        }
    }
    private record GuardedStep(Step step, Handoff.Branch branch, boolean completeGuard) {}
    private record Scope(String goal, String actor, String object) {}
    private record Endpoint(String id, String state) {}
    private record Arrival(Endpoint endpoint, boolean hasFunctionalRelation) {}

    public FunctionalFlowReview(String goalQuote, String actorQuote, String objectQuote,
                                List<Step> steps, List<Integer> connectedPath) {
        this(goalQuote, actorQuote, objectQuote, steps, connectedPath, List.of(), null, List.of());
    }

    public FunctionalFlowReview(String goalQuote, String actorQuote, String objectQuote,
                                List<Step> steps, List<Integer> connectedPath, List<Integer> conditionalPath,
                                ConditionReview conditionReview) {
        this(goalQuote, actorQuote, objectQuote, steps, connectedPath, conditionalPath, conditionReview, List.of());
    }

    public FunctionalFlowReview {
        steps = List.copyOf(steps);
        connectedPath = List.copyOf(connectedPath);
        branchEvidence = branchEvidence == null ? List.of() : List.copyOf(branchEvidence);
        conditionalPath = conditionalPath == null ? List.of() : List.copyOf(conditionalPath);
    }

    /** Explain this route's evidentiary gaps; a checked route still does not establish full requirement coverage. */
    @com.fasterxml.jackson.annotation.JsonProperty(access = com.fasterxml.jackson.annotation.JsonProperty.Access.READ_ONLY)
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public List<PathDiagnostic> getPathDiagnostics() {
        if (!connectedPath.isEmpty() || !conditionalPath.isEmpty() && conditionReview != null
                && conditionReview.state() == Compatibility.BRANCH_CONSISTENT) return List.of();
        var result = new ArrayList<PathDiagnostic>();
        var all = java.util.stream.IntStream.range(0, steps.size()).boxed().toList();
        boolean hasStart = steps.stream().anyMatch(step -> step.position() == Handoff.Position.START);
        boolean hasEnd = steps.stream().anyMatch(step -> step.position() == Handoff.Position.END);
        if (!hasStart) result.add(new PathDiagnostic(PathGap.MISSING_START, all));
        if (!hasEnd) result.add(new PathDiagnostic(PathGap.MISSING_END, all));
        var unconfirmed = all.stream().filter(i -> steps.get(i).state() == State.OPEN).toList();
        if (!unconfirmed.isEmpty()) result.add(new PathDiagnostic(PathGap.UNCONFIRMED_STEPS, unconfirmed));
        var unmapped = all.stream().filter(i -> {
            var step = steps.get(i);
            return step.sourceId().isEmpty() || step.targetId().isEmpty() || step.catalogueRelation() == null;
        }).toList();
        if (!unmapped.isEmpty()) result.add(new PathDiagnostic(PathGap.UNMAPPED_STEPS, unmapped));
        boolean functional = steps.stream().anyMatch(FunctionalFlowReview::functionalRelation);
        if (!functional) result.add(new PathDiagnostic(PathGap.NO_FUNCTIONAL_TRANSFER, all));
        if (hasStart && hasEnd && functional) {
            // This is a topology-only diagnostic. It may inspect unconfirmed proposals but never accepts them.
            var proposed = new BitSet(steps.size());
            proposed.set(0, steps.size());
            if (path(steps, proposed).isEmpty()) result.add(new PathDiagnostic(PathGap.DISCONNECTED_BOUNDARY, all));
        }
        if (conditionReview != null && conditionReview.state() != Compatibility.BRANCH_CONSISTENT)
            result.add(new PathDiagnostic(conditionReview.state() == Compatibility.CONFLICT
                    ? PathGap.CONDITION_CONFLICT : PathGap.CONDITION_COMPATIBILITY_OPEN, conditionReview.path()));
        else if (conditionReview == null) {
            var conditional = all.stream().filter(i -> steps.get(i).state() == State.CONDITIONAL).toList();
            if (!conditional.isEmpty()) result.add(new PathDiagnostic(PathGap.CONDITION_COMPATIBILITY_OPEN, conditional));
        }
        return List.copyOf(result);
    }

    static List<FunctionalFlowReview> evaluate(List<SourceAssessment> assessments, List<Edge> edges) {
        var confirmations = new HashMap<Contribution, Edge>();
        for (Edge edge : edges) {
            if (!edge.confirmedHandoff()) continue;
            confirmations.merge(edge.contribution(), edge, (first, second) ->
                    confirmationRank(first) >= confirmationRank(second) ? first : second);
        }
        var groups = new LinkedHashMap<Scope, Map<GuardedStep, Boolean>>();
        for (var assessment : assessments) for (var source : assessment.contributions()) {
            var h = source.handoff();
            if (h == null || !assessment.node().equals(source.source())) continue;
            var edge = confirmations.get(source);
            State state = edge == null ? State.OPEN : edge.unconditionalHandoff() ? State.CHECKED : State.CONDITIONAL;
            String condition = source.condition();
            if (edge != null && !edge.evidence().condition().isBlank()
                    && !edge.evidence().condition().equals(condition))
                condition = condition.isBlank() ? edge.evidence().condition() : condition + " / " + edge.evidence().condition();
            String sourceId = source.source().id();
            var step = step(sourceId, h, state, condition);
            var scope = new Scope(h.goalQuote(), h.actorQuote(), h.objectQuote());
            var branch = edge != null ? h.branch() : null;
            boolean completeGuard = branch != null && (edge.evidence().condition().isBlank()
                    || edge.evidence().condition().equals(branch.conditionQuote()));
            groups.computeIfAbsent(scope, unused -> new LinkedHashMap<>()).merge(new GuardedStep(step, branch, completeGuard),
                    state == State.CONDITIONAL && edge.requiredConditionalHandoff(), Boolean::logicalOr);
        }
        var reviews = new ArrayList<FunctionalFlowReview>();
        groups.forEach((scope, values) -> {
            var details = List.copyOf(values.keySet());
            reviews.add(review(scope, details, values));
        });
        return List.copyOf(reviews);
    }

    static Step step(String sourceId, Handoff h, State state, String condition) {
        boolean reversed = h.transfer() == Direction.INCOMING;
        boolean mapped = !h.peerId().isEmpty();
        boolean outgoing = h.direction() == Direction.OUTGOING;
        return new Step(reversed ? h.peerId() : sourceId, reversed ? sourceId : h.peerId(),
                h.inputState(), h.outputState(), h.position(), state, condition,
                mapped ? (outgoing ? sourceId : h.peerId()) : null, mapped ? h.type() : null,
                mapped ? (outgoing ? h.peerId() : sourceId) : null);
    }

    /** Scope is already filtered by the evidence register. Unrecorded or independently conditioned guards stay open. */
    static FunctionalFlowReview reviewWitnesses(List<RequirementEvidenceRegister.Witness> witnesses) {
        var first = witnesses.getFirst().confirmedHandoff();
        var details = new ArrayList<GuardedStep>();
        var eligibility = new HashMap<GuardedStep, Boolean>();
        for (var witness : witnesses) {
            var h = witness.confirmedHandoff();
            boolean conditional = witness.state() == RequirementEvidenceRegister.State.CONDITIONAL;
            var detail = new GuardedStep(step(witness.nodeCode(), h, conditional ? State.CONDITIONAL : State.CHECKED,
                    witness.condition()), h.branch(), h.branch() != null && witness.condition().equals(h.branch().conditionQuote()));
            details.add(detail);
            eligibility.put(detail, conditional);
        }
        return review(new Scope(first.goalQuote(), first.actorQuote(), first.objectQuote()), details, eligibility);
    }

    private static FunctionalFlowReview review(Scope scope, List<GuardedStep> details, Map<GuardedStep, Boolean> eligibility) {
        var steps = details.stream().map(GuardedStep::step).toList();
        var connected = path(steps, new BitSet());
        ConditionReview review = null;
        if (connected.isEmpty()) {
            var guarded = new BitSet(details.size());
            for (int i = 0; i < details.size(); i++) if (eligibility.get(details.get(i))) guarded.set(i);
            if (!guarded.isEmpty()) review = reviewConditions(steps, details, guarded);
        }
        var conditional = review == null || review.state() == Compatibility.CONFLICT ? List.<Integer>of() : review.path();
        return new FunctionalFlowReview(scope.goal(), scope.actor(), scope.object(), steps, connected, conditional, review,
                branchEvidence(details, eligibility));
    }

    private static List<BranchEvidence> branchEvidence(List<GuardedStep> details, Map<GuardedStep, Boolean> eligibility) {
        var branches = new LinkedHashMap<Handoff.Branch, List<Integer>>();
        for (int i = 0; i < details.size(); i++) {
            var detail = details.get(i);
            if (detail.branch() != null && eligibility.get(detail))
                branches.computeIfAbsent(detail.branch(), unused -> new ArrayList<>()).add(i);
        }
        if (branches.isEmpty()) return List.of();

        // Index once per flow. Prefer one exact neighbour per side over a quadratic list of all pairs.
        var arrivals = new HashMap<BranchEndpoint, Integer>();
        var departures = new HashMap<BranchEndpoint, Integer>();
        for (int i = 0; i < details.size(); i++) {
            var detail = details.get(i);
            var step = detail.step();
            if (!functionalRelation(step) || (step.state() != State.CHECKED
                    && !(eligibility.get(detail) && detail.completeGuard()))) continue;
            if (step.position() != Handoff.Position.END)
                arrivals.putIfAbsent(new BranchEndpoint(detail.branch(), new Endpoint(step.targetId(), step.outputState())), i);
            if (step.position() != Handoff.Position.START)
                departures.putIfAbsent(new BranchEndpoint(detail.branch(), new Endpoint(step.sourceId(), step.inputState())), i);
        }
        var evidence = new ArrayList<BranchEvidence>();
        branches.forEach((guard, indices) -> {
            var joins = new LinkedHashSet<Join>();
            for (int i : indices) {
                var detail = details.get(i);
                var step = detail.step();
                if (!functionalRelation(step) || !detail.completeGuard()) continue;
                if (step.position() != Handoff.Position.START) {
                    Integer before = neighbour(arrivals, guard, step.sourceId(), step.inputState());
                    if (before != null) joins.add(new Join(before, i));
                }
                if (step.position() != Handoff.Position.END) {
                    Integer after = neighbour(departures, guard, step.targetId(), step.outputState());
                    if (after != null) joins.add(new Join(i, after));
                }
            }
            evidence.add(new BranchEvidence(guard, indices, List.copyOf(joins)));
        });
        return List.copyOf(evidence);
    }

    private static Integer neighbour(Map<BranchEndpoint, Integer> index, Handoff.Branch guard, String id, String state) {
        var endpoint = new Endpoint(id, state);
        Integer matched = index.get(new BranchEndpoint(guard, endpoint));
        return matched != null ? matched : index.get(new BranchEndpoint(null, endpoint));
    }

    private static int confirmationRank(Edge edge) {
        return edge.unconditionalHandoff() ? 2 : edge.requiredConditionalHandoff() ? 1 : 0;
    }

    /**
     * Resolve a concrete contradiction by trying each polarity separately. Unrelated textual predicates
     * still require semantic review. Bound alternative exploration on large cyclic or contradictory imports.
     */
    private static ConditionReview reviewConditions(List<Step> steps, List<GuardedStep> details, BitSet guarded) {
        var alternatives = new ArrayDeque<BitSet>();
        var visited = new HashSet<BitSet>();
        alternatives.add(guarded);
        ConditionReview firstConflict = null;
        for (int attempts = 0; !alternatives.isEmpty() && attempts < 64; attempts++) {
            var allowed = alternatives.removeFirst();
            if (!visited.add(allowed)) continue;
            var witness = path(steps, allowed);
            if (witness.isEmpty()) continue;
            var choices = new LinkedHashMap<String, Boolean>();
            var guards = new LinkedHashSet<Handoff.Branch>();
            String conflict = null;
            boolean complete = true;
            for (int index : witness) {
                if (!guarded.get(index)) continue;
                var detail = details.get(index);
                var branch = detail.branch();
                complete &= detail.completeGuard();
                if (branch == null) continue;
                guards.add(branch);
                var earlier = choices.putIfAbsent(branch.propositionQuote(), branch.holds());
                if (earlier != null && !earlier.equals(branch.holds())) conflict = branch.propositionQuote();
            }
            if (conflict == null) {
                // Two different propositions can be semantic opposites in natural language.
                var state = complete && guards.size() == 1 ? Compatibility.BRANCH_CONSISTENT : Compatibility.COMPATIBILITY_OPEN;
                return new ConditionReview(state, witness, List.copyOf(guards));
            }
            if (firstConflict == null) firstConflict = new ConditionReview(Compatibility.CONFLICT, witness, List.copyOf(guards));
            var positive = (BitSet) allowed.clone();
            var negative = (BitSet) allowed.clone();
            for (int i = allowed.nextSetBit(0); i >= 0; i = allowed.nextSetBit(i + 1)) {
                var branch = details.get(i).branch();
                if (branch != null && branch.propositionQuote().equals(conflict))
                    (branch.holds() ? negative : positive).clear(i);
            }
            alternatives.add(positive);
            alternatives.add(negative);
        }
        return firstConflict;
    }

    private static boolean functionalRelation(Step step) {
        return step.catalogueRelation() != null && !"ASSIGNED_TO".equals(step.catalogueRelation());
    }

    /** Reachability distinguishes arrivals backed only by role assignments from those with a functional relation. */
    private static List<Integer> path(List<Step> steps, BitSet guarded) {
        Map<Endpoint, List<Integer>> followers = new HashMap<>();
        var expanded = new HashSet<Arrival>();
        int[] previous = new int[steps.size() * 2];
        Arrays.fill(previous, -2);
        var queue = new ArrayDeque<Integer>();
        for (int i = 0; i < steps.size(); i++) {
            var step = steps.get(i);
            if (step.state() != State.CHECKED && !guarded.get(i)) continue;
            if (step.position() == Handoff.Position.START) {
                int start = 2 * i + (functionalRelation(step) ? 1 : 0);
                previous[start] = -1;
                queue.add(start);
            } else followers.computeIfAbsent(new Endpoint(step.sourceId(), step.inputState()), unused -> new ArrayList<>()).add(i);
        }
        while (!queue.isEmpty()) {
            int slot = queue.remove();
            var step = steps.get(slot / 2);
            boolean hasFunctionalRelation = (slot & 1) != 0;
            if (step.position() == Handoff.Position.END) {
                if (hasFunctionalRelation) {
                    var path = new ArrayList<Integer>();
                    var seen = new HashSet<Integer>();
                    for (int i = slot; i >= 0 && seen.add(i / 2); i = previous[i]) path.add(i / 2);
                    if (steps.get(path.getLast()).position() == Handoff.Position.START
                            && (guarded.isEmpty() || path.stream().anyMatch(guarded::get)))
                        return List.copyOf(path.reversed());
                }
                continue;
            }
            var endpoint = new Endpoint(step.targetId(), step.outputState());
            if (!expanded.add(new Arrival(endpoint, hasFunctionalRelation))) continue;
            for (int child : followers.getOrDefault(endpoint, List.of())) {
                int next = 2 * child + (hasFunctionalRelation || functionalRelation(steps.get(child)) ? 1 : 0);
                if (previous[next] != -2) continue;
                previous[next] = slot;
                queue.add(next);
            }
        }
        return List.of();
    }
}
