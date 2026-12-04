package com.taxonomy.dto;

import com.taxonomy.dto.RelationSearchModel.*;
import java.util.*;

/** Model-reviewed design evidence for a single quoted outcome, actor and business object. */
public record FunctionalFlowReview(String goalQuote, String actorQuote, String objectQuote,
                                    List<Step> steps, List<Integer> connectedPath) {
    public enum State { OPEN, CONDITIONAL, CHECKED }
    public record Step(String sourceId, String targetId, String inputState, String outputState,
                       Handoff.Position position, State state, String condition) {}
    private record Scope(String goal, String actor, String object) {}
    private record Endpoint(String id, String state) {}

    public FunctionalFlowReview {
        steps = List.copyOf(steps);
        connectedPath = List.copyOf(connectedPath);
    }

    static List<FunctionalFlowReview> evaluate(List<SourceAssessment> assessments, List<Edge> edges) {
        var confirmations = new HashMap<Contribution, Edge>();
        for (Edge edge : edges) {
            if (!edge.confirmedHandoff()) continue;
            confirmations.merge(edge.contribution(), edge, (first, second) ->
                    first.unconditionalHandoff() ? first : second);
        }
        var groups = new LinkedHashMap<Scope, Set<Step>>();
        for (var assessment : assessments) for (var source : assessment.contributions()) {
            var h = source.handoff();
            if (h == null || !assessment.node().equals(source.source())) continue;
            var edge = confirmations.get(source);
            State state = edge == null ? State.OPEN : edge.unconditionalHandoff() ? State.CHECKED : State.CONDITIONAL;
            String condition = source.condition();
            if (edge != null && !edge.evidence().condition().isBlank()
                    && !edge.evidence().condition().equals(condition))
                condition = condition.isEmpty() ? edge.evidence().condition() : condition + " / " + edge.evidence().condition();
            boolean reversed = h.transfer() == Direction.INCOMING;
            var step = new Step(reversed ? h.peerId() : source.source().id(), reversed ? source.source().id() : h.peerId(),
                    h.inputState(), h.outputState(), h.position(), state, condition);
            groups.computeIfAbsent(new Scope(h.goalQuote(), h.actorQuote(), h.objectQuote()), unused -> new LinkedHashSet<>()).add(step);
        }
        var reviews = new ArrayList<FunctionalFlowReview>();
        groups.forEach((scope, values) -> {
            var steps = List.copyOf(values);
            reviews.add(new FunctionalFlowReview(scope.goal(), scope.actor(), scope.object(), steps, path(steps)));
        });
        return List.copyOf(reviews);
    }

    /** Connect both the operational endpoint and the state delivered there. Never traverse an open step. */
    private static List<Integer> path(List<Step> steps) {
        Map<Endpoint, List<Integer>> followers = new HashMap<>();
        int[] previous = new int[steps.size()];
        Arrays.fill(previous, -2);
        var queue = new ArrayDeque<Integer>();
        for (int i = 0; i < steps.size(); i++) {
            var step = steps.get(i);
            if (step.state() != State.CHECKED) continue;
            if (step.position() == Handoff.Position.START) { previous[i] = -1; queue.add(i); }
            else followers.computeIfAbsent(new Endpoint(step.sourceId(), step.inputState()), unused -> new ArrayList<>()).add(i);
        }
        while (!queue.isEmpty()) {
            int index = queue.remove();
            var step = steps.get(index);
            if (step.position() == Handoff.Position.END) {
                var path = new ArrayList<Integer>();
                for (int i = index; i >= 0; i = previous[i]) path.add(i);
                return List.copyOf(path.reversed());
            }
            var next = followers.remove(new Endpoint(step.targetId(), step.outputState()));
            if (next != null) for (int child : next) {
                previous[child] = index;
                queue.add(child);
            }
        }
        return List.of();
    }
}
