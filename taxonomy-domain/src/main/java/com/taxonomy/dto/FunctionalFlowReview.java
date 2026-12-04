package com.taxonomy.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.taxonomy.dto.RelationSearchModel.*;
import java.util.*;

/** Model-reviewed design evidence for a single quoted outcome, actor and business object. */
public record FunctionalFlowReview(String goalQuote, String actorQuote, String objectQuote,
                                    List<Step> steps, List<Integer> connectedPath,
                                    @JsonInclude(JsonInclude.Include.NON_EMPTY) List<Integer> conditionalPath) {
    public enum State { OPEN, CONDITIONAL, CHECKED }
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
    private record Scope(String goal, String actor, String object) {}
    private record Endpoint(String id, String state) {}
    private record Arrival(Endpoint endpoint, boolean hasFunctionalRelation) {}

    public FunctionalFlowReview(String goalQuote, String actorQuote, String objectQuote,
                                List<Step> steps, List<Integer> connectedPath) {
        this(goalQuote, actorQuote, objectQuote, steps, connectedPath, List.of());
    }

    public FunctionalFlowReview {
        steps = List.copyOf(steps);
        connectedPath = List.copyOf(connectedPath);
        conditionalPath = conditionalPath == null ? List.of() : List.copyOf(conditionalPath);
    }

    static List<FunctionalFlowReview> evaluate(List<SourceAssessment> assessments, List<Edge> edges) {
        var confirmations = new HashMap<Contribution, Edge>();
        for (Edge edge : edges) {
            if (!edge.confirmedHandoff()) continue;
            confirmations.merge(edge.contribution(), edge, (first, second) ->
                    confirmationRank(first) >= confirmationRank(second) ? first : second);
        }
        var groups = new LinkedHashMap<Scope, Map<Step, Boolean>>();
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
            boolean reversed = h.transfer() == Direction.INCOMING;
            boolean mapped = !h.peerId().isEmpty();
            boolean outgoing = h.direction() == Direction.OUTGOING;
            var step = new Step(reversed ? h.peerId() : sourceId, reversed ? sourceId : h.peerId(),
                    h.inputState(), h.outputState(), h.position(), state, condition,
                    mapped ? (outgoing ? sourceId : h.peerId()) : null, mapped ? h.type() : null,
                    mapped ? (outgoing ? h.peerId() : sourceId) : null);
            var scope = new Scope(h.goalQuote(), h.actorQuote(), h.objectQuote());
            groups.computeIfAbsent(scope, unused -> new LinkedHashMap<>()).merge(step,
                    state == State.CONDITIONAL && requiredWithExplicitCondition(edge), Boolean::logicalOr);
        }
        var reviews = new ArrayList<FunctionalFlowReview>();
        groups.forEach((scope, values) -> {
            var steps = List.copyOf(values.keySet());
            var connected = path(steps, Set.of());
            Set<Step> guarded = new HashSet<>();
            if (connected.isEmpty()) values.forEach((step, eligible) -> { if (eligible) guarded.add(step); });
            var conditional = guarded.isEmpty() ? List.<Integer>of() : path(steps, guarded);
            reviews.add(new FunctionalFlowReview(scope.goal(), scope.actor(), scope.object(), steps, connected, conditional));
        });
        return List.copyOf(reviews);
    }

    private static int confirmationRank(Edge edge) {
        return edge.unconditionalHandoff() ? 2 : requiredWithExplicitCondition(edge) ? 1 : 0;
    }

    /** Every catalogue guard must be explicitly stated by the source or its independent verifier. */
    private static boolean requiredWithExplicitCondition(Edge edge) {
        var evidence = edge.evidence();
        return evidence.necessity() == Necessity.REQUIRED
                && (!edge.contribution().condition().isBlank() || !evidence.condition().isBlank())
                && evidence.preparedEvidence().stream().flatMap(origin -> origin.hypothesis().conditions().stream())
                    .allMatch(guard -> !guard.isBlank() && (guard.equals(edge.contribution().condition())
                            || guard.equals(evidence.condition())));
    }

    private static boolean functionalRelation(Step step) {
        return step.catalogueRelation() != null && !"ASSIGNED_TO".equals(step.catalogueRelation());
    }

    /** Reachability distinguishes arrivals backed only by role assignments from those with a functional relation. */
    private static List<Integer> path(List<Step> steps, Set<Step> guarded) {
        Map<Endpoint, List<Integer>> followers = new HashMap<>();
        var expanded = new HashSet<Arrival>();
        int[] previous = new int[steps.size() * 2];
        Arrays.fill(previous, -2);
        var queue = new ArrayDeque<Integer>();
        for (int i = 0; i < steps.size(); i++) {
            var step = steps.get(i);
            if (step.state() != State.CHECKED && !guarded.contains(step)) continue;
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
                            && (guarded.isEmpty() || path.stream().anyMatch(index -> guarded.contains(steps.get(index)))))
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
