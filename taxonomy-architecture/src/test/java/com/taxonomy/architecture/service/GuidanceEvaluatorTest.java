package com.taxonomy.architecture.service;

import com.taxonomy.architecture.service.GuidanceEvaluator.Constraint;
import com.taxonomy.architecture.service.GuidanceEvaluator.Edge;
import com.taxonomy.architecture.service.GuidanceEvaluator.Graph;
import com.taxonomy.architecture.service.GuidanceEvaluator.Rule;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static com.taxonomy.architecture.service.GuidanceEvaluator.evaluate;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GuidanceEvaluatorTest {
    private static Rule activities() {
        return new Rule("L4", "Activities", 133, "26", List.of("node", "activity"),
                List.of("activity control activity", "node/role performs activity"), List.of("event"),
                false, List.of(
                    new Constraint("activity", List.of("node performs activity", "node holds role performs activity"), null),
                    new Constraint("activity", List.of("activity control activity"), "either")), null);
    }

    @Test
    void perActivityRequiresAHolderOrADirectPerformerAndEitherSideOfControl() {
        var types = Map.of("unit", "node", "role1", "role", "x", "activity", "y", "activity");
        var edges = new ArrayList<>(List.of(new Edge("x", "control", "y"),
                new Edge("role1", "performs", "x"), new Edge("unit", "performs", "y"),
                new Edge("role1", "holds", "unit")));
        var partial = new Graph("accepted", types, edges, null, true);
        edges.add(new Edge("unit", "holds", "role1"));
        var result = evaluate(List.of(activities()), partial).getFirst();
        assertEquals("GAPS", result.status());
        assertEquals(List.of("x · node performs activity | node holds role performs activity"), result.missing());
        var complete = evaluate(List.of(activities()), new Graph("accepted", types, edges, null, true)).getFirst();
        assertEquals("OBSERVED", complete.status());
        assertEquals(List.of("activity control activity · x → y", "node/role performs activity · role1 → x"),
                complete.witnesses());
    }

    @Test
    void allOriginsSurviveConvergingPathsWithoutEnumeratingWalks() {
        String route = "office authorizes/permits actor" + " delegates actor".repeat(35) + " issues permit";
        var rule = new Rule("D1", "Decisions", 4, "1", List.of("office", "permit"), List.of(route),
                null, false, List.of(new Constraint("office", List.of(route), "first")), null);
        var graph = new Graph("district", Map.of("a", "office", "b", "office", "x", "actor",
                "y", "actor", "z", "actor", "p", "permit"), List.of(
                new Edge("a", "permits", "x"), new Edge("b", "authorizes", "x"),
                new Edge("x", "delegates", "y"), new Edge("x", "delegates", "z"),
                new Edge("y", "delegates", "x"), new Edge("y", "delegates", "z"),
                new Edge("z", "delegates", "x"), new Edge("z", "delegates", "y"),
                new Edge("y", "issues", "p")), null, true);
        var result = evaluate(List.of(rule), graph).getFirst();
        assertEquals("OBSERVED", result.status());
        assertEquals("district", result.scope());
        assertEquals(1, result.witnesses().size());
        assertTrue(result.witnesses().getFirst().endsWith("y → p"));
    }

    @Test
    void adapterVocabularyIsIndependentOfTheInstancesAndFollowsTheWholePath() {
        var rule = new Rule("D", "Delegation", 5, "2", List.of("task", "person/office"), List.of(),
                List.of(), false, List.of(new Constraint("task",
                List.of("person holds role/post performs task", "office performs task"), null)), null);
        var declarations = new ArrayList<>(List.of(new Edge("person", "holds", "role"),
                new Edge("post", "performs", "task"), new Edge("office", "", "office")));
        var empty = new Graph("narrow", Map.of(), List.of(), declarations, true);
        var result = evaluate(List.of(rule), empty).getFirst();
        assertEquals("INCONCLUSIVE", result.status());
        assertEquals(List.of("person holds role/post performs task | office performs task"), result.unmapped());
        assertEquals(rule.required(), result.missing());
        declarations.add(new Edge("office", "performs", "task"));
        var supported = new Graph("wider", Map.of(), List.of(), declarations, true);
        var gaps = evaluate(List.of(rule), supported).getFirst();
        assertEquals("GAPS", gaps.status());
        assertEquals(List.of("task", "person/office"), gaps.missing());
        assertTrue(gaps.unmapped().isEmpty());
    }

    @Test
    void partialEvidenceCannotProveAbsenceAndManualViewsStayManual() {
        var manual = new Rule("diagram", "Picture", 8, "3", List.of(), List.of(), null, true, null, null);
        var rule = new Rule("C1-S1", "Contribution", 125, "21", List.of("service", "capability"),
                List.of("service enables/contributesTo capability"), null, false, null, null);
        var types = Map.of("s", "service", "c", "capability");
        var vocabulary = List.of(new Edge("service", "contributesTo", "capability"));
        var partial = new Graph("analysis", types, List.of(), vocabulary, false);
        var findings = evaluate(List.of(rule, manual, rule), partial);
        assertEquals(2, findings.size());
        assertEquals("INCONCLUSIVE", findings.getFirst().status());
        assertEquals(rule.relations(), findings.getFirst().missing());
        assertEquals("MANUAL", findings.getLast().status());
        var positive = new Graph("analysis", types, List.of(new Edge("s", "contributesTo", "c")), vocabulary, false);
        assertEquals("OBSERVED", evaluate(List.of(rule), positive).getFirst().status());
    }

    @Test
    void sameTypeTransitionsAreRepresentableButInstanceSelfLoopsAreNotWitnesses() {
        var rule = new Rule("C1", "Taxonomy", 88, "4", List.of("capability"),
                List.of("capability specializes capability"), null, false, null, List.of("specializes"));
        var vocabulary = List.of(new Edge("capability", "specializes", "capability"));
        var types = Map.of("a", "capability", "b", "capability");
        var loop = new Graph("model", types, List.of(new Edge("a", "specializes", "a")), vocabulary, true);
        var result = evaluate(List.of(rule), loop).getFirst();
        assertEquals("GAPS", result.status());
        assertEquals(List.of("capability specializes capability", "cycle · specializes"), result.missing());
        var cycle = new Graph("model", types, List.of(new Edge("a", "specializes", "b"),
                new Edge("b", "specializes", "a")), vocabulary, true);
        assertEquals(List.of("cycle · specializes"), evaluate(List.of(rule), cycle).getFirst().missing());
        var tree = new Graph("model", types, List.of(new Edge("a", "specializes", "b"),
                new Edge("b", "dependsOn", "a")), null, true);
        assertEquals("OBSERVED", evaluate(List.of(rule), tree).getFirst().status());
    }

    @Test
    void rejectsUnresolvedEndpoints() {
        assertThrows(IllegalArgumentException.class, () -> new Graph("broken", Map.of("p", "person"),
                List.of(new Edge("p", "performs", "absent")), null, true));
    }
}
