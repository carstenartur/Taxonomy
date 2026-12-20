package com.taxonomy.analysis.relations;

import static com.taxonomy.dto.RelationSearchModel.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import org.junit.jupiter.api.Test;

class RelationCoverageOrderTest {
    private static final String ORIGINAL = "Inspect the order. Sign the report.";
    private static final Node AUTHORITY = node("reviewer");
    private static final Node REPORT = node("report");
    private static final Node OTHER = node("warehouse");
    private static final Contribution SIGN = new Contribution(AUTHORITY, "Sign", "Sign the report.", "");
    private static final Contribution SIGNED = new Contribution(REPORT, "Record", "the report", "");
    private static final List<SourceAssessment> SOURCES = List.of(
            new SourceAssessment(AUTHORITY, List.of(SIGN), "reviewer", ""),
            new SourceAssessment(REPORT, List.of(SIGNED), "document", ""));
    private static final Intent OUT = new Intent(SIGN, "PRODUCES", Direction.OUTGOING, List.of(OTHER, REPORT));
    private static final Intent IN = new Intent(SIGNED, "PRODUCES", Direction.INCOMING, List.of(AUTHORITY));

    private static Node node(String id) { return new Node(id, "IP", id, id, false); }

    private static List<Intent> baseline() {
        var result = new ArrayList<Intent>();
        for (int i = 0; i < RelationCoverageOrder.FIRST_ROUND + 2; i++)
            result.add(new Intent(SIGN, "CONSUMES", Direction.OUTGOING, List.of(node("extra-" + i))));
        result.add(OUT);
        result.add(IN);
        return result;
    }

    @Test void newSourceGetsATurnAndTheFirstRoundAndCompletePacketsArePreserved() {
        var before = baseline();
        var after = RelationCoverageOrder.prioritize(ORIGINAL, before, SOURCES, Set.of());
        int n = RelationCoverageOrder.FIRST_ROUND;
        assertEquals(before.subList(0, n), after.subList(0, n));
        assertSame(IN, after.get(n));
        assertSame(OUT, after.get(n + 1));
        assertEquals(before.subList(n, n + 2), after.subList(n + 2, after.size()));
        assertEquals(after, RelationCoverageOrder.prioritize(ORIGINAL, before, SOURCES, Set.of()));
    }

    @Test void ambiguousOrUnsupportedTargetsCannotEarnPriority() {
        var before = baseline();
        assertEquals(before, RelationCoverageOrder.prioritize(ORIGINAL.repeat(2), before, SOURCES, Set.of()));
        assertEquals(before, RelationCoverageOrder.prioritize(ORIGINAL, before, List.of(SOURCES.getFirst()), Set.of("report")));
    }

    @Test void promotionIsBoundedEvenWithManyEquivalentRoutes() {
        var before = baseline();
        for (int i = 0; i < 30; i++) before.add(new Intent(SIGN, "PRODUCES", Direction.OUTGOING,
                List.of(REPORT, node("other-" + i))));
        var after = RelationCoverageOrder.prioritize(ORIGINAL, before, SOURCES, Set.of());
        assertEquals(before.size(), after.size());
        assertEquals(new HashSet<>(before), new HashSet<>(after));
        assertSame(before.get(RelationCoverageOrder.FIRST_ROUND), after.get(RelationCoverageOrder.LIMIT));
    }
}
