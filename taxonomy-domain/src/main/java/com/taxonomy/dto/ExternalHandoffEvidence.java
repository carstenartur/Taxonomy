package com.taxonomy.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.taxonomy.dto.RelationSearchModel.Contribution;
import com.taxonomy.dto.RelationSearchModel.Direction;
import com.taxonomy.dto.RelationSearchModel.Edge;
import com.taxonomy.dto.RelationSearchModel.Handoff;
import com.taxonomy.dto.RelationSearchModel.SourceAssessment;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** A proposed delivery to a quoted external recipient, separate from any catalogue edge or runtime receipt. */
public record ExternalHandoffEvidence(Contribution predecessor, Contribution proposal,
                                      @JsonInclude(JsonInclude.Include.NON_NULL) Review review) {
    public enum State { OPEN, REJECTED, VERIFIED_DESIGN }

    public record Review(State decision, String recipientQuote, String rationale, String reviewedProposalId) {
        public Review {
            Objects.requireNonNull(decision);
            Objects.requireNonNull(recipientQuote);
            Objects.requireNonNull(reviewedProposalId);
            if (rationale == null || rationale.isBlank()
                    || decision == State.VERIFIED_DESIGN && recipientQuote.isBlank())
                throw new IllegalArgumentException("A delivery design review must explain its decision and identify its recipient");
        }
    }

    public record View(State state, String sourceId, String predecessorSourceId, String predecessorTargetId,
                       String goalQuote, String actorQuote, String objectQuote, String inputState, String outputState,
                       String condition, String requirementQuote, String recipientQuote, String rationale) { }

    public ExternalHandoffEvidence {
        if (!continues(predecessor, proposal)) throw new IllegalArgumentException("Unrelated external handoff");
        if (review != null && !review.reviewedProposalId().equals(proposalId(predecessor, proposal)))
            throw new IllegalArgumentException("Review belongs to a different external delivery design");
        if (review != null && !review.recipientQuote().isEmpty()
                && !quotedRecipient(proposal.handoff().goalQuote(), review.recipientQuote()))
            throw new IllegalArgumentException("The external recipient must be quoted in the requested outcome");
    }

    public ExternalHandoffEvidence reviewed(State decision, String recipientQuote, String rationale) {
        return new ExternalHandoffEvidence(predecessor, proposal,
                new Review(decision, recipientQuote, rationale, proposalId(predecessor, proposal)));
    }

    /** Bind the independent result to the two original proposals, both catalogue contexts and their exact guards. */
    private static String proposalId(Contribution predecessor, Contribution proposal) {
        var canonical = new StringBuilder("external-end-design-v1");
        for (var part : List.of(predecessor, proposal)) {
            var node = part.source();
            var h = part.handoff();
            var branch = h.branch();
            for (Object field : new Object[]{node.id(), node.root(), node.name(), node.description(), node.container(),
                    node.assessedSourceDescription(), part.text(), part.quote(), part.condition(), part.gapPredecessorKey(),
                    h.goalQuote(), h.actorQuote(), h.objectQuote(), h.inputState(), h.outputState(), h.peerId(), h.type(),
                    h.direction(), h.transfer(), h.position(), branch == null ? null : branch.propositionQuote(),
                    branch == null ? null : branch.holds(), branch == null ? null : branch.conditionQuote()}) {
                if (field == null) canonical.append("-1:");
                else {
                    String value = field.toString();
                    canonical.append(value.length()).append(':').append(value);
                }
            }
        }
        return com.taxonomy.identity.StableIdentityHash.sha256(canonical.toString());
    }

    private static boolean quotedRecipient(String goal, String quote) {
        int start = goal.indexOf(quote);
        if (start < 0 || quote.isBlank() || goal.indexOf(quote, start + 1) >= 0) return false;
        int end = start + quote.length();
        return (start == 0 || !Character.isLetterOrDigit(goal.codePointBefore(start)) || !Character.isLetterOrDigit(quote.codePointAt(0)))
                && (end == goal.length() || !Character.isLetterOrDigit(goal.codePointAt(end))
                        || !Character.isLetterOrDigit(quote.codePointBefore(quote.length())));
    }

    public static boolean continues(Contribution predecessor, Contribution proposal) {
        var before = predecessor == null ? null : predecessor.handoff();
        var end = proposal == null ? null : proposal.handoff();
        if (before == null || end == null || predecessor.source().container() || proposal.source().container()
                || before.peerId().isEmpty() || before.position() == Handoff.Position.END
                || !end.peerId().isEmpty() || end.position() != Handoff.Position.END) return false;
        String reached = before.transfer() == Direction.OUTGOING ? before.peerId() : predecessor.source().id();
        return reached.equals(proposal.source().id()) && before.outputState().equals(end.inputState())
                && before.goalQuote().equals(end.goalQuote()) && before.actorQuote().equals(end.actorQuote())
                && before.objectQuote().equals(end.objectQuote())
                && predecessor.condition().equals(proposal.condition()) && Objects.equals(before.branch(), end.branch());
    }

    public boolean groundedIn(String original) {
        var handoff = proposal.handoff();
        return predecessor.handoff().groundedIn(original) && handoff.groundedIn(original)
                && original.contains(predecessor.quote()) && original.contains(proposal.quote())
                && (proposal.condition().isEmpty() || original.contains(proposal.condition()));
    }

    static List<View> project(List<SourceAssessment> sources, List<Edge> edges, Set<String> included) {
        if (sources.stream().allMatch(s -> s.externalHandoffs().isEmpty())) return List.of();
        var checked = new HashMap<Contribution, List<Edge>>();
        for (Edge edge : edges) {
            if ("ASSIGNED_TO".equals(edge.type()) || !(edge.unconditionalHandoff() || edge.requiredConditionalHandoff())) continue;
            checked.computeIfAbsent(edge.contribution(), unused -> new ArrayList<>()).add(edge);
        }
        var result = new ArrayList<View>();
        var seen = new HashSet<ExternalHandoffEvidence>();
        for (var source : sources) for (var entry : source.externalHandoffs()) {
            if (!source.node().equals(entry.proposal().source()) || !seen.add(entry)) continue;
            var before = entry.predecessor();
            var proposal = entry.proposal();
            var h = proposal.handoff();
            var from = before.handoff().direction() == Direction.OUTGOING ? before.source().id() : before.handoff().peerId();
            var to = before.handoff().direction() == Direction.OUTGOING ? before.handoff().peerId() : before.source().id();
            if (included != null && !(included.contains(from) && included.contains(to) && included.contains(source.node().id()))) continue;
            Review review = entry.review();
            State state = review == null ? State.OPEN : review.decision();
            if (state == State.VERIFIED_DESIGN && checked.getOrDefault(before, List.of()).stream().noneMatch(edge ->
                    (before.handoff().transfer() == Direction.OUTGOING ? edge.target() : before.source()).equals(proposal.source())
                            && (edge.evidence().condition().isEmpty() || edge.evidence().condition().equals(proposal.condition()))
                            && (proposal.condition().isEmpty() || h.branch() != null))) state = State.OPEN;
            result.add(new View(state, source.node().id(), from, to, h.goalQuote(), h.actorQuote(), h.objectQuote(),
                    h.inputState(), h.outputState(), proposal.condition(), proposal.quote(),
                    review == null ? "" : review.recipientQuote(), review == null ? "" : review.rationale()));
        }
        return List.copyOf(result);
    }
}
