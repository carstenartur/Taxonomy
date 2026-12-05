package com.taxonomy.analysis.relations;

import com.taxonomy.dto.RelationSearchModel.*;
import java.util.*;
import java.util.function.IntPredicate;

/** One targeted search for the missing transfer. Its result is a proposal for normal navigation and verification. */
final class FunctionalGapSearch {
    record Goal(String goalQuote, String actorQuote, String objectQuote) {
        static Goal of(Handoff h) { return new Goal(h.goalQuote(), h.actorQuote(), h.objectQuote()); }
    }
    record Lead(FunctionalHandoffPlanner.Boundary reached, FunctionalHandoffPlanner.Boundary needed,
                Handoff.Branch branch, String condition, Node reviewer) {}

    private final String original;
    private final List<SourceAssessment> sources;
    private final RelationSearchProtocol protocol;
    private final IntPredicate funded;
    private boolean attempted;

    FunctionalGapSearch(String original, List<SourceAssessment> sources, RelationSearchProtocol protocol,
                        IntPredicate funded) {
        this.original = original;
        this.sources = sources;
        this.protocol = protocol;
        this.funded = funded;
    }

    static Lead lead(Contribution source, List<SourceAssessment> assessments) {
        var h = source.handoff();
        if (h == null || h.peerId().isEmpty() || h.position() == Handoff.Position.END) return null;
        var reached = FunctionalHandoffPlanner.boundary(source, false);
        Node reachedNode = null, resultNode = null;
        FunctionalHandoffPlanner.Boundary needed = null;
        for (var assessment : assessments) {
            var node = assessment.node();
            if (node.id().equals(reached.endpoint()) && assessment.question().isBlank()) reachedNode = node;
            if (node.container() || !assessment.question().isBlank()) continue;
            for (var proposal : assessment.contributions()) {
                var end = proposal.handoff();
                if (end == null || end.position() == Handoff.Position.START || !Goal.of(h).equals(Goal.of(end))
                        || h.branch() != null && h.branch().opposes(end.branch())) continue;
                if (!end.peerId().isEmpty()) {
                    var input = FunctionalHandoffPlanner.boundary(proposal, true);
                    if (reached.equals(input)) return null;
                    if (end.position() == Handoff.Position.END && needed == null && !input.endpoint().equals(reached.endpoint()))
                        needed = input;
                } else if (end.position() == Handoff.Position.END && resultNode == null && !node.id().equals(reached.endpoint())) {
                    resultNode = node;
                }
            }
        }
        if (needed != null) {
            for (var assessment : assessments)
                if (assessment.node().id().equals(needed.endpoint()) && !assessment.node().container() && assessment.question().isBlank())
                    return new Lead(reached, needed, h.branch(), source.condition(), assessment.node());
        }
        if (resultNode != null) return new Lead(reached, null, h.branch(), source.condition(), resultNode);
        if (reachedNode == null || reachedNode.container()) return null;
        return new Lead(reached, null, h.branch(), source.condition(), reachedNode);
    }

    /** Only separately obtained, already admitted gap proposals are absent from a normal replay of source extraction. */
    static void retain(List<SourceAssessment> sources, com.taxonomy.dto.RelationSearchReport previous, RelationSearchProtocol protocol) {
        if (previous == null) return;
        var historical = new HashMap<Node, SourceAssessment>();
        previous.sources().forEach(value -> historical.put(value.node(), value));
        for (int i = 0; i < sources.size(); i++) {
            var source = sources.get(i);
            var prior = historical.get(source.node());
            if (prior == null || !source.question().isBlank()) continue;
            var combined = new LinkedHashSet<>(source.contributions());
            for (var proposal : prior.contributions())
                if (proposal.gapPredecessorKey() != null && protocol.gapPeer(proposal) != null) combined.add(proposal);
            if (combined.size() > source.contributions().size())
                sources.set(i, new SourceAssessment(source.node(), List.copyOf(combined), prior.rationale(),
                        source.question(), source.questionOwner(), true));
        }
    }

    /** Preparation has no target queue yet. Leave one independent, admitted branch room to match and verify. */
    int initialReviewAllowance(Contribution predecessor, com.taxonomy.dto.RelationSearchReport previous) {
        var checked = new HashSet<Contribution>();
        if (previous != null) for (Edge edge : previous.result().edges())
            if (edge.confirmedHandoff()) checked.add(edge.contribution());
        for (var source : sources) for (var part : source.contributions()) {
            var handoff = part.handoff();
            if (!part.equals(predecessor) && !checked.contains(part) && part.gapPredecessorKey() == null
                    && handoff != null && handoff.branch() != null && handoff.groundedIn(original)
                    && !handoff.peerId().isEmpty() && protocol.gapPeer(part) != null) return 2;
        }
        return 0;
    }

    List<Intent> discover(Contribution predecessor, com.taxonomy.dto.RelationSearchProgress.Step budgetPhase,
                          int reviewAllowance) {
        if (attempted) return List.of();
        var lead = lead(predecessor, sources);
        if (lead == null || !funded.test(reviewAllowance)) return List.of();
        attempted = true;
        var answer = protocol.searchGap(original, lead, budgetPhase);
        if (answer == null) return List.of();
        var accepted = new ArrayList<Contribution>();
        var intents = new ArrayList<Intent>();
        for (var proposal : answer.contributions()) {
            var h = proposal.handoff();
            if (h == null || h.peerId().isEmpty() || h.position() == Handoff.Position.START
                    || !lead.reached().equals(FunctionalHandoffPlanner.boundary(proposal, true))
                    || lead.branch() != null && lead.branch().opposes(h.branch())
                    || lead.needed() != null && (h.position() != Handoff.Position.INTERMEDIATE
                        || !lead.needed().equals(FunctionalHandoffPlanner.boundary(proposal, false)))) continue;
            var peer = protocol.gapPeer(proposal);
            if (peer == null) continue;
            String predecessorKey = FunctionalHandoffPlanner.key(predecessor);
            var scoped = new Contribution(proposal.source(), proposal.text(), proposal.quote(), proposal.condition(), h, predecessorKey);
            accepted.add(scoped);
            intents.add(new Intent(scoped, h.type(), h.direction(), List.of(peer)));
            break; // One hypothesis per search. Independently verify it before widening.
        }
        if (!accepted.isEmpty()) {
            for (int i = 0; i < sources.size(); i++) {
                var prior = sources.get(i);
                if (!prior.node().equals(answer.node())) continue;
                var combined = new LinkedHashSet<>(prior.contributions());
                combined.addAll(accepted);
                if (combined.size() == prior.contributions().size()) break;
                sources.set(i, new SourceAssessment(prior.node(), List.copyOf(combined), prior.rationale() + "\n" + answer.rationale(),
                        prior.question(), prior.questionOwner(), true));
                break;
            }
        }
        return List.copyOf(intents);
    }
}
