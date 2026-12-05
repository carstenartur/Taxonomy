package com.taxonomy.analysis.relations;

import com.taxonomy.dto.RelationSearchModel.*;
import com.taxonomy.dto.RelationSearchReport;
import java.util.*;

/** Gives an open operational transfer its own concrete, budgeted navigation and verification turn. */
final class FunctionalHandoffPlanner {
    private FunctionalHandoffPlanner() { }

    static List<Intent> prioritize(String original, List<Intent> baseline, List<Node> offered, boolean concrete,
                                    RelationSearchReport previous, boolean reviewBranches, boolean protectBranchReview) {
        var peers = new HashMap<String, Node>();
        for (Node node : offered) if (!node.container()) peers.put(node.id(), node);
        var direct = new LinkedHashSet<Intent>();
        var alreadyChecked = new HashSet<Contribution>();
        if (previous != null) for (var edge : previous.result().edges())
            if (fullyChecked(edge)) alreadyChecked.add(edge.contribution());
        var dependencies = new HashSet<String>();
        for (Intent route : baseline) if (route.contribution().gapPredecessorKey() != null)
            dependencies.add(route.contribution().gapPredecessorKey());
        if (!dependencies.isEmpty()) alreadyChecked.removeIf(source -> dependencies.contains(key(source)));
        for (Intent route : baseline) {
            var source = route.contribution();
            var h = source.handoff();
            if (h == null || alreadyChecked.contains(source) || !h.groundedIn(original)
                    || route.direction() != h.direction() || !route.type().equals(h.type())) continue;
            var peer = peers.get(h.peerId());
            if (peer == null || !route.roots().getFirst().root().equals(peer.root())
                    || concrete && !route.roots().contains(peer)) continue;
            direct.add(new Intent(source, route.type(), route.direction(), List.of(peer)));
        }
        if (direct.isEmpty()) return baseline;
        // Prefer proposals whose start state is already reached by a separately checked transfer.
        var frontier = new HashMap<Boundary, List<Edge>>();
        if (previous != null) for (var edge : previous.result().edges())
            if (eligiblePredecessor(edge, reviewBranches))
                frontier.computeIfAbsent(boundary(edge.contribution(), false), unused -> new ArrayList<>()).add(edge);
        // Anchor one initial path. After that, an explicit branch gets a turn before an
        // unrelated additional start. Verified compatible continuations still come first.
        var firstStart = direct.stream().filter(intent -> intent.contribution().handoff().position() == Handoff.Position.START)
                .findFirst().orElse(null);
        var result = new LinkedHashSet<Intent>();
        direct.stream().sorted(Comparator.comparingInt(intent -> {
            var contribution = intent.contribution();
            if (contribution.gapPredecessorKey() != null) return 5;
            var predecessors = frontier.get(boundary(contribution, true));
            if (predecessors != null && predecessors.stream().anyMatch(edge -> compatible(edge, contribution))) return 0;
            boolean start = contribution.handoff().position() == Handoff.Position.START;
            if (start && (!protectBranchReview || intent.equals(firstStart))) return 1;
            if (protectBranchReview && contribution.handoff().branch() != null) return 2;
            return start ? 3 : 4;
        })).forEach(result::add);
        result.addAll(baseline);
        return List.copyOf(result);
    }

    static String key(Contribution source) {
        return RelationSearchEngine.contributionKey(source, source.handoff().type(), source.handoff().direction());
    }

    static boolean eligiblePredecessor(Edge edge, boolean reviewBranches) {
        return edge != null && (edge.unconditionalHandoff() || reviewBranches && edge.requiredConditionalHandoff());
    }

    static boolean compatible(Edge predecessor, Contribution next) {
        String required = next.gapPredecessorKey();
        if (required != null && !required.equals(key(predecessor.contribution()))) return false;
        var earlier = predecessor.contribution().handoff().branch();
        return earlier == null || !earlier.opposes(next.handoff().branch());
    }

    static boolean fullyChecked(Edge edge) {
        return edge != null && edge.confirmedHandoff() && edge.unconditionalHandoff();
    }

    record Boundary(String goal, String actor, String object, String endpoint, String state) { }
    static Boundary boundary(Contribution source, boolean start) {
        var h = source.handoff();
        boolean fromSource = start == (h.transfer() == Direction.OUTGOING);
        return new Boundary(h.goalQuote(), h.actorQuote(), h.objectQuote(), fromSource ? source.source().id() : h.peerId(),
                start ? h.inputState() : h.outputState());
    }

    static String directPeer(Intent intent) {
        var h = intent.contribution().handoff();
        if (h == null || intent.roots().size() != 1) return null;
        var peer = intent.roots().getFirst();
        return !peer.container() && h.matches(peer.id(), intent.type(), intent.direction()) ? peer.id() : null;
    }
}
