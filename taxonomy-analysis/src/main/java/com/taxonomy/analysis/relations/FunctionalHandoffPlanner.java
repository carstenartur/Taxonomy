package com.taxonomy.analysis.relations;

import com.taxonomy.dto.RelationSearchModel.*;
import com.taxonomy.dto.RelationSearchReport;
import java.util.*;

/** Gives an open operational transfer its own concrete, budgeted navigation and verification turn. */
final class FunctionalHandoffPlanner {
    private FunctionalHandoffPlanner() { }

    static List<Intent> prioritize(String original, List<Intent> baseline, List<Node> offered, boolean concrete,
                                    RelationSearchReport previous) {
        var peers = new HashMap<String, Node>();
        for (Node node : offered) if (!node.container()) peers.put(node.id(), node);
        var direct = new LinkedHashSet<Intent>();
        var alreadyChecked = new HashSet<Contribution>();
        if (previous != null) for (var edge : previous.result().edges())
            if (fullyChecked(edge)) alreadyChecked.add(edge.contribution());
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
        var frontier = new HashSet<Boundary>();
        if (previous != null) for (var edge : previous.result().edges())
            if (fullyChecked(edge))
                frontier.add(boundary(edge.contribution(), false));
        var result = new LinkedHashSet<Intent>();
        direct.stream().sorted(Comparator.comparingInt(intent -> {
            var contribution = intent.contribution();
            if (frontier.contains(boundary(contribution, true))) return 0;
            return contribution.handoff().position() == Handoff.Position.START ? 1 : 2;
        })).forEach(result::add);
        result.addAll(baseline);
        return List.copyOf(result);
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
