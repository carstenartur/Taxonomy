package com.taxonomy.analysis.relations;

import com.taxonomy.dto.RelationSearchModel.*;
import com.taxonomy.dto.ExternalHandoffEvidence;
import java.util.*;
import java.util.function.IntPredicate;

/** One targeted search for the missing transfer. Its result is a proposal for normal navigation and verification. */
final class FunctionalGapSearch {
    record Goal(String goalQuote, String actorQuote, String objectQuote) {
        static Goal of(Handoff h) { return new Goal(h.goalQuote(), h.actorQuote(), h.objectQuote()); }
    }
    record Lead(FunctionalHandoffPlanner.Boundary reached, FunctionalHandoffPlanner.Boundary needed,
                Handoff.Branch branch, String condition, Node reviewer, boolean before) {
        Lead(FunctionalHandoffPlanner.Boundary reached, FunctionalHandoffPlanner.Boundary needed,
             Handoff.Branch branch, String condition, Node reviewer) {
            this(reached, needed, branch, condition, reviewer, false);
        }
    }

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
        if (h == null || h.peerId().isEmpty()) return null;
        if (h.position() == Handoff.Position.END) return before(source, assessments);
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

    /** A recorded completion cannot invent its own incoming object. Search its missing input boundary explicitly. */
    private static Lead before(Contribution source, List<SourceAssessment> assessments) {
        var h = source.handoff();
        var required = FunctionalHandoffPlanner.boundary(source, true);
        Node reviewer = null;
        for (var assessment : assessments) {
            if (assessment.node().container() || !assessment.question().isBlank()) continue;
            if (assessment.node().id().equals(required.endpoint())) reviewer = assessment.node();
            for (var candidate : assessment.contributions()) {
                var previous = candidate.handoff();
                if (previous != null && !previous.peerId().isEmpty() && previous.position() != Handoff.Position.END
                        && required.equals(FunctionalHandoffPlanner.boundary(candidate, false))
                        && (h.branch() == null || !h.branch().opposes(previous.branch()))) return null;
            }
        }
        return reviewer == null ? null : new Lead(required, null, h.branch(), source.condition(), reviewer, true);
    }

    /** Only separately obtained, already admitted gap proposals are absent from a normal replay of source extraction. */
    static void retain(String original, List<SourceAssessment> sources, com.taxonomy.dto.RelationSearchReport previous, RelationSearchProtocol protocol) {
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
            var external = new LinkedHashSet<>(source.externalHandoffs());
            if (protocol.reviewsExternalHandoffs()) for (var entry : prior.externalHandoffs())
                if (entry.groundedIn(original) && protocol.gapPeer(entry.predecessor()) != null) external.add(entry);
            if (combined.size() > source.contributions().size() || external.size() > source.externalHandoffs().size())
                sources.set(i, new SourceAssessment(source.node(), List.copyOf(combined), prior.rationale(),
                        source.question(), source.questionOwner(), true, List.copyOf(external), source.operationalDesign()));
        }
    }

    /** Preparation has no target queue yet. Protect the initial path and an independent admitted branch. */
    int initialReviewAllowance(Contribution predecessor, com.taxonomy.dto.RelationSearchReport previous) {
        var checked = new HashSet<Contribution>();
        if (previous != null) for (Edge edge : previous.result().edges())
            if (edge.confirmedHandoff()) checked.add(edge.contribution());
        Contribution firstStart = null, branch = null;
        for (var source : sources) for (var part : source.contributions()) {
            var handoff = part.handoff();
            if (!part.equals(predecessor) && !checked.contains(part) && part.gapPredecessorKey() == null
                    && handoff != null && handoff.groundedIn(original)
                    && !handoff.peerId().isEmpty() && protocol.gapPeer(part) != null) {
                if (branch == null && handoff.branch() != null) branch = part;
                if (firstStart == null && predecessor.handoff().position() == Handoff.Position.END
                        && handoff.position() == Handoff.Position.START) firstStart = part;
            }
        }
        return (branch == null ? 0 : 2) + (firstStart == null || firstStart.equals(branch) ? 0 : 2);
    }

    List<Intent> discover(Contribution predecessor, com.taxonomy.dto.RelationSearchProgress.Step budgetPhase,
                          int reviewAllowance) {
        if (attempted) return List.of();
        if (protocol.reviewsExternalHandoffs()) {
            for (var source : sources) for (var entry : source.externalHandoffs()) {
                if (!entry.predecessor().equals(predecessor) || !entry.groundedIn(original)) continue;
                if (entry.review() == null && funded.test(reviewAllowance)) {
                    attempted = true;
                    review(entry, budgetPhase);
                }
                return List.of();
            }
        }
        var lead = lead(predecessor, sources);
        if (lead == null || !funded.test(reviewAllowance)) return List.of();
        attempted = true;
        var answer = protocol.searchGap(original, lead, budgetPhase);
        if (answer == null) return List.of();
        var accepted = new ArrayList<Contribution>();
        var intents = new ArrayList<Intent>();
        for (var proposal : answer.contributions()) {
            var h = proposal.handoff();
            if (!lead.before() && protocol.reviewsExternalHandoffs() && lead.needed() == null
                    && ExternalHandoffEvidence.continues(predecessor, proposal)) {
                var entry = new ExternalHandoffEvidence(predecessor, proposal, null);
                if (entry.groundedIn(original)) {
                    store(entry);
                    review(entry, budgetPhase);
                    break;
                }
            }
            if (h == null || h.peerId().isEmpty()
                    || h.position() == (lead.before() ? Handoff.Position.END : Handoff.Position.START)
                    || !lead.reached().equals(FunctionalHandoffPlanner.boundary(proposal, !lead.before()))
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
                        prior.question(), prior.questionOwner(), true, prior.externalHandoffs(), prior.operationalDesign()));
                break;
            }
        }
        return List.copyOf(intents);
    }

    private void review(ExternalHandoffEvidence entry, com.taxonomy.dto.RelationSearchProgress.Step phase) {
        var reviewPhase = phase == com.taxonomy.dto.RelationSearchProgress.Step.SOURCES ? phase
                : com.taxonomy.dto.RelationSearchProgress.Step.VERIFY;
        var independent = protocol.reviewExternal(original, entry, reviewPhase);
        if (independent != null) store(new ExternalHandoffEvidence(entry.predecessor(), entry.proposal(), independent));
    }

    private void store(ExternalHandoffEvidence entry) {
        for (int i = 0; i < sources.size(); i++) {
            var source = sources.get(i);
            if (!source.node().equals(entry.proposal().source())) continue;
            var entries = new ArrayList<>(source.externalHandoffs());
            entries.removeIf(old -> old.predecessor().equals(entry.predecessor()) && old.proposal().equals(entry.proposal()));
            entries.add(entry);
            sources.set(i, new SourceAssessment(source.node(), source.contributions(), source.rationale(), source.question(),
                    source.questionOwner(), source.flowPeersOffered(), entries, source.operationalDesign()));
            return;
        }
    }
}
