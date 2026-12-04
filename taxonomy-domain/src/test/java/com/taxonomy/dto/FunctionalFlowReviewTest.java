package com.taxonomy.dto;

import com.taxonomy.dto.RelationSearchModel.*;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static com.taxonomy.dto.RelationSearchModel.Direction.INCOMING;
import static com.taxonomy.dto.RelationSearchModel.Direction.OUTGOING;
import static com.taxonomy.dto.RelationSearchModel.Handoff.Position.*;
import static com.taxonomy.dto.RelationSearchModel.Necessity.*;
import static org.junit.jupiter.api.Assertions.*;

class FunctionalFlowReviewTest {
    private static final String GUARD = "The recipient has approved the handover";
    private static final String ROLE = "ASSIGNED_TO";
    private static final String FLOW = "PRODUCES";

    private static Node node(String id) {
        return new Node(id, "root", id, "", false);
    }

    private static Edge step(String source, String peer, String relation, Direction direction, Direction transfer,
                             String input, String output, Handoff.Position position, Necessity necessity,
                             String proposedCondition, String verifiedCondition, boolean confirmed) {
        var handoff = new Handoff("Deliver the record", "recipient", "record", input, output,
                peer, relation, direction, transfer, position);
        var contribution = new Contribution(node(source), "Change the record state", "record", proposedCondition, handoff);
        var decision = new Decision(peer, Outcome.VERIFIED, "Accept the record", "record", necessity, verifiedCondition,
                necessity == ALTERNATIVE ? "other route" : "", "The recipient accepts the record", "")
                .withHandoffConfirmation(confirmed);
        return new Edge(contribution, node(peer), relation, direction, decision);
    }

    private static Edge start(String relation) {
        return step("origin", "office", relation, OUTGOING, OUTGOING, "requested", "received",
                START, REQUIRED, "", "", true);
    }

    private static Edge end(String relation, Necessity necessity, String condition, boolean confirmed) {
        return step("office", "target", relation, OUTGOING, OUTGOING, "received", "delivered",
                END, necessity, "", condition, confirmed);
    }

    private static FunctionalFlowReview review(Edge... edges) {
        var sources = Arrays.stream(edges).map(Edge::contribution).map(contribution ->
                new SourceAssessment(contribution.source(), List.of(contribution), "", "")).toList();
        return FunctionalFlowReview.evaluate(sources, List.of(edges)).getFirst();
    }

    @Test void requiredConfirmedGuardsRetainTheirConditionsAndIndependentCatalogueDirections() {
        var first = step("office", "origin", ROLE, OUTGOING, INCOMING, "requested", "received",
                START, REQUIRED, "The office is available", "", true);
        var last = end(FLOW, REQUIRED, GUARD, true);
        var review = review(first, last);

        assertEquals(List.of(), review.connectedPath());
        assertEquals(List.of(0, 1), review.conditionalPath());
        assertThrows(UnsupportedOperationException.class, review.conditionalPath()::clear);
        assertEquals(List.of(FunctionalFlowReview.State.CONDITIONAL, FunctionalFlowReview.State.CONDITIONAL),
                review.steps().stream().map(FunctionalFlowReview.Step::state).toList());
        var step = review.steps().getFirst();
        assertEquals("The office is available", step.condition());
        assertEquals(GUARD, review.steps().getLast().condition());
        assertEquals(List.of("origin", "office"), List.of(step.sourceId(), step.targetId()));
        assertEquals(List.of("office", ROLE, "origin"),
                List.of(step.catalogueSourceId(), step.catalogueRelation(), step.catalogueTargetId()));

        var reversed = step("office", "target", FLOW, INCOMING, OUTGOING, "received", "delivered",
                END, REQUIRED, "", "", true);
        var lastStep = review(first, reversed).steps().getLast();
        assertEquals(List.of("target", FLOW, "office"),
                List.of(lastStep.catalogueSourceId(), lastStep.catalogueRelation(), lastStep.catalogueTargetId()));
    }

    @Test void aConfirmedAssignmentReadBothWaysCannotEstablishDeliveryEvenWithExplicitGuards() {
        for (String condition : List.of("", GUARD)) {
            var first = step("office", "role", ROLE, OUTGOING, INCOMING, "requested", "received",
                    START, REQUIRED, "", condition, true);
            var last = step("office", "role", ROLE, OUTGOING, OUTGOING, "received", "delivered",
                    END, REQUIRED, "", condition, true);
            var review = review(first, last);

            assertTrue(review.connectedPath().isEmpty());
            assertTrue(review.conditionalPath().isEmpty());
            assertEquals(2, review.steps().size());
        }
    }

    @Test void aRoleOnlyArrivalDoesNotShadowAFunctionalArrivalAtTheSameEndpointAndState() {
        var role = start(ROLE);
        var last = end(ROLE, REQUIRED, "", true);
        var functional = start(FLOW);
        var guarded = end(FLOW, REQUIRED, GUARD, true);
        var review = review(role, functional, last, guarded);
        assertEquals(List.of(1, 2), review.connectedPath());
        assertTrue(review.conditionalPath().isEmpty());

        var guardedStart = step("origin", "office", FLOW, OUTGOING, OUTGOING, "requested", "received",
                START, REQUIRED, GUARD, "", true);
        var guardedReview = review(role, guardedStart, last);
        assertTrue(guardedReview.connectedPath().isEmpty());
        assertEquals(List.of(1, 2), guardedReview.conditionalPath());
    }

    @Test void optionalAlternativeUnconfirmedAndWhitespaceOnlyGuardsNeverConnect() {
        for (Edge invalid : List.of(end(FLOW, OPTIONAL, GUARD, true), end(FLOW, ALTERNATIVE, GUARD, true),
                end(FLOW, REQUIRED, GUARD, false), end(FLOW, REQUIRED, "  ", true))) {
            var review = review(start(FLOW), invalid);
            assertTrue(review.connectedPath().isEmpty());
            assertTrue(review.conditionalPath().isEmpty());
        }
    }

    @Test void aSeparatePreparedConditionCannotBeSilentlyCoveredByTheVisibleGuard() {
        var last = end(FLOW, REQUIRED, GUARD, true);
        var hypothesis = new PreparedRelationGraph.Hypothesis("catalogue", "office", null, "target", null,
                FLOW, List.of(), List.of("The record may be released"), "", "", "", "", "");
        var prepared = new PreparedEvidence(hypothesis, List.of(new ConditionAssessment(
                0, Applicability.SATISFIED, "release is permitted", "The source permits release")));
        var decision = last.evidence().withPreparedEvidence(List.of(prepared));
        var review = review(start(FLOW), new Edge(last.contribution(), last.target(), FLOW, OUTGOING, decision));
        assertEquals(FunctionalFlowReview.State.CONDITIONAL, review.steps().getLast().state());
        assertTrue(review.connectedPath().isEmpty());
        assertTrue(review.conditionalPath().isEmpty());
    }

    @Test void aLiterallyStatedAndConfirmedCatalogueGuardCanJoinTheConditionalPath() {
        var last = end(FLOW, REQUIRED, GUARD, true);
        var hypothesis = new PreparedRelationGraph.Hypothesis("catalogue", "office", null, "target", null,
                FLOW, List.of(), List.of(GUARD), "", "", "", "", "");
        var prepared = new PreparedEvidence(hypothesis, List.of(new ConditionAssessment(
                0, Applicability.SATISFIED, "approval is required", "The recipient approves the handover")));
        var decision = last.evidence().withPreparedEvidence(List.of(prepared));
        var review = review(start(FLOW), new Edge(last.contribution(), last.target(), FLOW, OUTGOING, decision));
        assertTrue(review.connectedPath().isEmpty());
        assertEquals(List.of(0, 1), review.conditionalPath());
    }

    @Test void anUnmappedStepCarriesNoCatalogueRelationAndKeepsThePathOpen() {
        var handoff = new Handoff("Deliver the record", "recipient", "record", "received", "delivered",
                "", "", null, null, END);
        var contribution = new Contribution(node("office"), "Identify a recipient", "recipient", "", handoff);
        var source = new SourceAssessment(contribution.source(), List.of(contribution), "", "");
        var review = FunctionalFlowReview.evaluate(List.of(source), List.of()).getFirst();
        var step = review.steps().getFirst();
        assertEquals(FunctionalFlowReview.State.OPEN, step.state());
        assertNull(step.catalogueSourceId());
        assertNull(step.catalogueTargetId());
        assertNull(step.catalogueRelation());
        assertTrue(review.connectedPath().isEmpty());
        assertTrue(review.conditionalPath().isEmpty());
    }

    @Test void repeatingAStepCannotTurnRoleAssignmentsIntoADeliveryPath() {
        var entry = step("origin", "receiving", ROLE, OUTGOING, OUTGOING, "requested", "received",
                START, REQUIRED, "", "", true);
        var classify = step("receiving", "classification", ROLE, OUTGOING, OUTGOING, "received", "classified",
                INTERMEDIATE, REQUIRED, "", "", true);
        var deliver = step("classification", "recipient", ROLE, OUTGOING, OUTGOING, "classified", "delivered",
                END, REQUIRED, "", "", true);

        for (String condition : List.of("", GUARD)) {
            var returnToReceiving = step("classification", "receiving", FLOW, OUTGOING, OUTGOING, "classified", "received",
                    INTERMEDIATE, REQUIRED, "", condition, true);
            var review = review(entry, classify, returnToReceiving, deliver);
            assertTrue(review.connectedPath().isEmpty());
            assertTrue(review.conditionalPath().isEmpty());
        }
    }

    @Test void aGuardCannotBridgeMismatchedObjectStates() {
        var last = step("office", "target", FLOW, OUTGOING, OUTGOING, "awaiting review", "delivered",
                END, REQUIRED, "", GUARD, true);
        var review = review(start(FLOW), last);
        assertTrue(review.connectedPath().isEmpty());
        assertTrue(review.conditionalPath().isEmpty());
    }
}
