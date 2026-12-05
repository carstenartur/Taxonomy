package com.taxonomy.analysis.relations;

import com.taxonomy.analysis.dag.TaxonomyShardRoot;
import com.taxonomy.dto.RelationSearchModel.*;
import com.taxonomy.dto.RelationSearchProgress.State;
import com.taxonomy.dto.RelationSearchProgress.Task;
import com.taxonomy.dto.RelationSearchReport;
import com.taxonomy.dsl.model.CatalogueDefinition;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AdaptiveRelationGapTest {
    private static final String GOAL = "The office delivers the record.";
    private static final String TYPE = "DEPENDS_ON";
    private static final Node ROOT = new Node("CR", "CR", "Services", "", true);
    private static final Node SENDER = node("CR-1"), RECEIVER = node("CR-2"), ARCHIVE = node("CR-3");
    private static final Direction OUT = Direction.OUTGOING;

    @Test
    void competingTransfersToTheSameBoundaryCannotDropTheLaterPredecessorsGap() {
        var first = start("First transfer");
        var second = start("Second transfer");
        var required = start("Required transfer");
        var continuation = gap(required);
        var options = new RequirementRelationSearch.Options(new Limits(12, 3, 10, 20), 8, 120_000, null,
                RequirementRelationSearch.BatchSchedule.FAIR_INTENTS_ORDERED_DESCENT_V1,
                RelationSearchProtocol.Templates.DEFAULT.withFunctionalHandoffs(true));
        var plan = new RelationSearchDistribution.Plan(1, "two-waves", "original", List.of("scores"), options,
                List.of(SENDER, RECEIVER, ARCHIVE), List.of(ROOT),
                List.of(new SourceAssessment(SENDER, List.of(first, second, required), "", ""),
                        new SourceAssessment(RECEIVER, List.of(continuation), "", "")),
                List.of(item(0, 0, 0, RECEIVER), item(1, 0, 1, RECEIVER), item(2, 0, 2, RECEIVER),
                        item(3, 1, 0, ARCHIVE)), 1, 0, List.of(), "", true);

        var initial = RelationSearchDistribution.ready(plan, List.of());
        assertEquals(List.of(0, 1), initial.stream().map(RelationSearchDistribution.Work::ordinal).toList());
        var firstResult = confirmed(initial.getFirst(), first, RECEIVER);
        var secondResult = confirmed(initial.getLast(), second, RECEIVER);
        var next = RelationSearchDistribution.ready(plan, List.of(secondResult, firstResult));
        assertEquals(List.of(2), next.stream().map(RelationSearchDistribution.Work::ordinal).toList());
        var predecessorResult = confirmed(next.getFirst(), required, RECEIVER);
        var last = RelationSearchDistribution.ready(plan, List.of(secondResult, predecessorResult, firstResult));
        assertEquals(List.of(3), last.stream().map(RelationSearchDistribution.Work::ordinal).toList());
    }

    @Test
    void newGapWorkOnAnInitiallyRejectedReceiverUpdatesCompletionAndUnresolvedCounts() {
        var progress = new RelationWorkPlan(List.of(RECEIVER), List.of(ROOT), CatalogueDefinition.standard(), 8, false);
        progress.assessed(new SourceAssessment(RECEIVER, List.of(), "No initial contribution", ""));
        assertEquals(1, progress.snapshot().completedSearches());

        var part = gap(start("Admitted transfer"));
        var intent = new Intent(part, TYPE, OUT, List.of(ARCHIVE));
        progress.expect(List.of(intent));
        assertEquals(State.PENDING, progress.tasks().getFirst().state());
        assertEquals(0, progress.snapshot().completedSearches());
        assertEquals(1, progress.snapshot().taxonomies().getFirst().pending());
        progress.started(new Query(GOAL, part, TYPE, OUT, Phase.NAVIGATE, List.of(ARCHIVE), null), 0);
        assertEquals(State.RUNNING, progress.tasks().getFirst().state());
        progress.finished(intent, false);
        progress.finish(false);
        assertEquals(State.UNRESOLVED, progress.tasks().getFirst().state());
        assertEquals(1, progress.snapshot().unresolvedSearches());
        assertEquals(0, progress.snapshot().taxonomies().getFirst().completed());
        assertEquals(1, progress.snapshot().sourceTaxonomies().getFirst().unresolved());
    }

    @Test
    void aCheckpointSettlesOnlyTheGapsAlreadyIncludedInItsCompletedTask() {
        var oldPart = gap(start("Original predecessor"));
        var newPart = gap(start("A separately confirmed predecessor"));
        var oldIntent = new Intent(oldPart, TYPE, OUT, List.of(ARCHIVE));
        var newIntent = new Intent(newPart, TYPE, OUT, List.of(ARCHIVE));
        var previous = new RelationSearchReport(2, "original", "policy",
                List.of(new SourceAssessment(RECEIVER, List.of(oldPart), "", "")),
                new Result(List.of(), List.of(), List.of(), 0, 0, 0), 0, 8, 0, List.of(), "", null,
                List.of(new Task(RECEIVER.id(), ROOT.id(), State.COMPLETED)));
        var progress = new RelationWorkPlan(List.of(RECEIVER), List.of(ROOT), CatalogueDefinition.standard(), 8, false);
        progress.restore(previous);
        progress.expect(List.of(oldIntent));
        assertTrue(progress.previouslyCompleted(oldIntent, ROOT.id()));
        assertEquals(State.COMPLETED, progress.tasks().getFirst().state());

        progress.expect(List.of(newIntent));
        assertFalse(progress.previouslyCompleted(newIntent, ROOT.id()));
        progress.started(new Query(GOAL, newPart, TYPE, OUT, Phase.NAVIGATE, List.of(ARCHIVE), null), 0);
        progress.finish(false);
        assertEquals(State.PENDING, progress.tasks().getFirst().state());
        assertEquals(0, progress.snapshot().completedSearches());
    }

    private static Node node(String id) {
        return new Node(id, "CR", id, "", false);
    }

    private static Contribution start(String text) {
        return new Contribution(SENDER, text, GOAL, "", new Handoff(GOAL, "office", "record", "requested",
                "identified", RECEIVER.id(), TYPE, OUT, OUT, Handoff.Position.START));
    }

    private static Contribution gap(Contribution required) {
        return new Contribution(RECEIVER, "Deliver the record", GOAL, "", new Handoff(GOAL, "office", "record",
                "identified", "delivered", ARCHIVE.id(), TYPE, OUT, OUT, Handoff.Position.END),
                FunctionalHandoffPlanner.key(required));
    }

    private static RelationSearchDistribution.Item item(int ordinal, int source, int part, Node peer) {
        return new RelationSearchDistribution.Item(ordinal, source, part, TYPE, OUT, TaxonomyShardRoot.of("CR"), 2, peer.id());
    }

    private static RelationSearchDistribution.WorkResult confirmed(RelationSearchDistribution.Work grant, Contribution part, Node peer) {
        var decision = new Decision(peer.id(), Outcome.VERIFIED, part.text(), GOAL, Necessity.REQUIRED, "", "",
                "Transfer verified", "").withHandoffConfirmation(true);
        var edge = new Edge(part, peer, TYPE, OUT, decision);
        return new RelationSearchDistribution.WorkResult(grant, new Result(List.of(edge), List.of(), List.of(), 2, 1, 0), 2, "");
    }
}
