package com.taxonomy.dto;

import com.taxonomy.dto.ExternalHandoffEvidence.State;
import com.taxonomy.dto.RelationSearchModel.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ExternalHandoffEvidenceTest {
    private static final Node PRODUCER = new Node("A", "R", "Preparation", "Prepare offers", false);
    private static final Node DESPATCH = new Node("B", "R", "Despatch", "Send offers", false);
    private static final String GOAL = "After cancellation the first person on the list receives an offer.";
    private static final Handoff.Branch GUARD = new Handoff.Branch("cancellation", true, "After cancellation");
    private static ExternalHandoffEvidence reviewed(Contribution before, Contribution end) {
        return new ExternalHandoffEvidence(before, end, null).reviewed(State.VERIFIED_DESIGN, "the first person on the list",
                "Reviewed recipient, guarded transfer and states.");
    }

    private static Contribution predecessor(String relation) {
        return new Contribution(PRODUCER, "Prepare the offer", GOAL, GUARD.conditionQuote(),
                new Handoff(GOAL, "person", "offer", "cancelled", "prepared", "B", relation,
                        Direction.INCOMING, Direction.OUTGOING, Handoff.Position.START, GUARD));
    }

    private static Contribution end(String actor, String object, String before, Handoff.Branch guard) {
        return new Contribution(DESPATCH, "Deliver the offer to the first person on the list", GOAL,
                guard == null ? "" : guard.conditionQuote(), new Handoff(GOAL, actor, object, before, "offered",
                "", "", null, null, Handoff.Position.END, guard));
    }

    private static Edge edge(Contribution before, boolean verified, String condition) {
        var decision = new Decision("B", Outcome.VERIFIED, "The offer is made ready", GOAL, Necessity.REQUIRED,
                condition, "", "Specific transfer was reviewed", "", List.of(), null, verified);
        return new Edge(before, DESPATCH, before.handoff().type(), Direction.INCOMING, decision);
    }

    private static State state(ExternalHandoffEvidence evidence, List<Edge> edges) {
        var assessment = new SourceAssessment(DESPATCH, List.of(), "", "", null, true, List.of(evidence));
        return ExternalHandoffEvidence.project(List.of(assessment), edges, null).getFirst().state();
    }

    @Test void aConcreteEndMatchesTheSameActorsObjectStateAndEntireGuard() {
        var predecessor = predecessor("CONSUMES");
        var valid = end("person", "offer", "prepared", GUARD);
        assertTrue(reviewed(predecessor, valid).groundedIn(GOAL));
        for (var other : List.of(end("the list", "offer", "prepared", GUARD), end("person", "list", "prepared", GUARD),
                end("person", "offer", "requested", GUARD), end("person", "offer", "prepared", null),
                end("person", "offer", "prepared", new Handoff.Branch("cancellation", false, "After cancellation")))) {
            assertFalse(ExternalHandoffEvidence.continues(predecessor, other));
        }
        assertThrows(IllegalArgumentException.class, () -> new ExternalHandoffEvidence(predecessor, valid, null)
                .reviewed(State.VERIFIED_DESIGN, "the auditor", "Unquoted recipient"));
    }

    @Test void anIndependentReviewNeedsTheExactVerifiedFunctionalPredecessor() {
        var before = predecessor("CONSUMES");
        var end = end("person", "offer", "prepared", GUARD);
        var entry = reviewed(before, end);
        var confirmed = edge(before, true, GUARD.conditionQuote());
        var changedEnd = new Contribution(DESPATCH, "A different proposed transfer", end.quote(), end.condition(), end.handoff());
        assertThrows(IllegalArgumentException.class, () -> new ExternalHandoffEvidence(before, changedEnd, entry.review()));
        assertEquals(State.VERIFIED_DESIGN, state(entry, List.of(confirmed)));
        assertEquals(State.OPEN, state(entry, List.of()));
        assertEquals(State.OPEN, state(entry, List.of(edge(before, false, ""))));
        assertEquals(State.OPEN, state(entry, List.of(edge(before, true, "After a supervisor authorizes it"))));
        assertEquals(State.OPEN, state(entry, List.of(edge(new Contribution(PRODUCER, "Another proposal", GOAL,
                GUARD.conditionQuote(), before.handoff()), true, ""))));
        var role = predecessor("ASSIGNED_TO");
        assertEquals(State.OPEN, state(reviewed(role, end), List.of(edge(role, true, ""))));
        assertEquals(State.OPEN, state(new ExternalHandoffEvidence(before, end, null), List.of(confirmed)));
    }
}
