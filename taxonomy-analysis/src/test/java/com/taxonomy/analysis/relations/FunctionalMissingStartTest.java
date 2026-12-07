package com.taxonomy.analysis.relations;

import com.taxonomy.dto.FunctionalFlowReview;
import com.taxonomy.dto.RelationSearchModel.*;
import com.taxonomy.dto.RelationSearchReport;
import com.taxonomy.relations.service.RelationCompatibilityMatrix;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;

/** A named end result cannot stand in for the missing, independently checked beginning. */
class FunctionalMissingStartTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String ORIGINAL = "The office receives the identified record.";
    private static final Node ROOT = new Node("CR", "CR", "Services", "", true);
    private static final Node ORIGIN = node("CR-1"), BRIDGE = node("CR-2"), DESTINATION = node("CR-3");
    private static final List<Node> NODES = List.of(ORIGIN, BRIDGE, DESTINATION);
    private static final Map<String, Double> SCORES = Map.of(ORIGIN.id(), 90d, BRIDGE.id(), 80d, DESTINATION.id(), 70d);

    private static Node node(String id) { return new Node(id, "CR", id, "Catalogue function for an identified record", false); }

    private static RequirementRelationSearch.Options options(int calls) {
        return new RequirementRelationSearch.Options(new Limits(calls, 3, 10, 60), 8, 120_000, null,
                RequirementRelationSearch.BatchSchedule.FAIR_INTENTS_ORDERED_DESCENT_V1,
                RelationSearchProtocol.Templates.DEFAULT.withFunctionalHandoffs(true));
    }

    private static RequirementRelationSearch engine(Function<String, String> completion) {
        var catalogue = new RequirementRelationSearch.InputCatalogue() {
            public Node find(String id) { return NODES.stream().filter(n -> n.id().equals(id)).findFirst().orElse(null); }
            public List<Node> roots() { return List.of(ROOT); }
            public List<Node> children(Node parent) { return parent.equals(ROOT) ? NODES : List.of(); }
        };
        return new RequirementRelationSearch(catalogue, new RelationCompatibilityMatrix(), completion, () -> {});
    }

    private static String answer(String prompt, List<String> stages, String boundaryState,
                                 String objectQuote, boolean confirmEnd, boolean confirmStart) {
        var input = JSON.readTree(prompt.substring(prompt.lastIndexOf("INPUT\n") + 6));
        if (input.has("nodes")) {
            boolean backward = input.has("requiredBeforeBoundary");
            stages.add(backward ? "BACKWARD" : "SOURCES");
            var choices = new ArrayList<Map<String, Object>>();
            for (var node : input.path("nodes")) {
                String id = node.path("id").asString();
                var parts = new ArrayList<Map<String, Object>>();
                if (id.equals(BRIDGE.id())) {
                    var handoff = new Handoff(ORIGINAL, "office", backward ? objectQuote : "record",
                            backward ? "requested" : "identified", backward ? boundaryState : "delivered",
                            backward ? ORIGIN.id() : DESTINATION.id(), "DEPENDS_ON", Direction.OUTGOING,
                            backward ? Direction.INCOMING : Direction.OUTGOING,
                            backward ? Handoff.Position.START : Handoff.Position.END);
                    parts.add(Map.of("text", "Transfer the same identified record", "requirementQuote", ORIGINAL,
                            "condition", "", "handoff", handoff));
                }
                choices.add(Map.of("nodeId", id, "outcome", parts.isEmpty() ? "REJECT" : "EXPLICIT",
                        "contributions", parts, "rationale", "Review of the concrete catalogue function", "question", ""));
            }
            if (backward) {
                assertThat(input.path("requiredBeforeBoundary").path("endpoint").asString()).isEqualTo(BRIDGE.id());
                assertThat(input.path("requiredBeforeBoundary").path("state").asString()).isEqualTo("identified");
                assertThat(input.path("flowPeers")).extracting(n -> n.path("id").asString()).contains(ORIGIN.id());
            }
            return JSON.writeValueAsString(Map.of("selections", choices));
        }
        boolean verify = input.path("phase").asString().equals("VERIFY");
        stages.add(input.path("phase").asString());
        var decisions = new ArrayList<Map<String, Object>>();
        for (var candidate : input.path("candidates")) {
            String id = candidate.path("id").asString();
            boolean match = input.path("functionalHandoff").path("peerId").asString().equals(id);
            var decision = new LinkedHashMap<String, Object>();
            decision.put("targetId", id);
            decision.put("outcome", match ? verify ? "VERIFIED" : "MATCH" : "REJECT");
            decision.put("rationale", "Independently reviewed transfer and object identity");
            decision.put("question", "");
            if (verify) {
                if (input.has("functionalHandoff")) decision.put("handoffConfirmed",
                        input.path("functionalHandoff").path("position").asString().equals("END") ? confirmEnd : confirmStart);
            } else {
                decision.put("contribution", match ? "Transfer the same identified record" : "");
                decision.put("requirementQuote", match ? ORIGINAL : "");
                decision.put("necessity", match ? "REQUIRED" : null);
                decision.put("condition", "");
                decision.put("alternativeGroup", "");
            }
            decisions.add(decision);
        }
        return JSON.writeValueAsString(Map.of("decisions", decisions));
    }

    @Test void checkedEndSearchesForItsMissingBeginningAndVerifiesBothTransfers() {
        var stages = new ArrayList<String>();
        var report = engine(prompt -> answer(prompt, stages, "identified", "record", true, true))
                .search(ORIGINAL, SCORES, options(6));
        assertThat(stages).containsExactly("SOURCES", "NAVIGATE", "VERIFY", "BACKWARD", "NAVIGATE", "VERIFY");
        assertThat(report.totalCalls()).isEqualTo(6);
        assertThat(report.getFunctionalFlows()).singleElement().satisfies(flow -> {
            assertThat(flow.connectedPath()).containsExactly(1, 0);
            assertThat(flow.steps().get(1).sourceId()).isEqualTo(ORIGIN.id());
            assertThat(flow.steps().get(1).targetId()).isEqualTo(BRIDGE.id());
            assertThat(flow.steps().get(1).catalogueSourceId()).isEqualTo(BRIDGE.id());
        });
        assertThat(JSON.readValue(JSON.writeValueAsBytes(report), RelationSearchReport.class)).isEqualTo(report);
    }

    @Test void unmatchedStateOrObjectCannotSupplyTheMissingBeginning() {
        for (var variant : List.of(List.of("unrelated", "record"), List.of("identified", "office"))) {
            var stages = new ArrayList<String>();
            var report = engine(prompt -> answer(prompt, stages, variant.get(0), variant.get(1), true, true))
                    .search(ORIGINAL, SCORES, options(6));
            assertThat(stages).contains("BACKWARD");
            assertThat(report.result().edges()).noneMatch(edge -> edge.contribution().gapPredecessorKey() != null);
            assertThat(report.getFunctionalFlows()).allSatisfy(flow -> assertThat(flow.connectedPath()).isEmpty());
        }
    }

    @Test void structuralOnlyEndAndAnInsufficientBudgetCannotStartTheAdaptiveQuestion() {
        for (boolean confirmed : List.of(false, true)) {
            var stages = new ArrayList<String>();
            int budget = confirmed ? 5 : 8;
            var report = engine(prompt -> answer(prompt, stages, "identified", "record", confirmed, true))
                    .search(ORIGINAL, SCORES, options(budget));
            assertThat(stages).doesNotContain("BACKWARD");
            assertThat(report.totalCalls()).isLessThanOrEqualTo(budget);
            assertThat(report.getFunctionalFlows()).allSatisfy(flow -> assertThat(flow.connectedPath()).isEmpty());
        }
    }

    @Test void aWrongOperationalDirectionOrUnsupportedCatalogueRouteCannotBeUsedAsABeginning() {
        for (var mutation : List.of(Map.entry("transfer", "OUTGOING"), Map.entry("type", "CONSUMES"),
                Map.entry("goalQuote", "identified record"), Map.entry("actorQuote", "record"))) {
            var stages = new ArrayList<String>();
            var report = engine(prompt -> {
                var input = JSON.readTree(prompt.substring(prompt.lastIndexOf("INPUT\n") + 6));
                var response = JSON.readTree(answer(prompt, stages, "identified", "record", true, true));
                if (input.has("requiredBeforeBoundary"))
                    for (var row : response.path("selections")) for (var part : row.path("contributions"))
                        ((tools.jackson.databind.node.ObjectNode) part.path("handoff")).put(mutation.getKey(), mutation.getValue());
                return JSON.writeValueAsString(response);
            }).search(ORIGINAL, SCORES, options(6));
            assertThat(stages).contains("BACKWARD");
            assertThat(report.result().edges()).noneMatch(edge -> edge.contribution().gapPredecessorKey() != null);
            assertThat(report.getFunctionalFlows()).allSatisfy(flow -> assertThat(flow.connectedPath()).isEmpty());
        }
    }

    @Test void aBeginningFromTheOppositeBranchCannotCompleteTheRecordedEnd() {
        String guarded = ORIGINAL + " On approval proceed; on refusal block.";
        for (boolean sameBranch : List.of(false, true)) {
            var stages = new ArrayList<String>();
            var report = engine(prompt -> {
                var input = JSON.readTree(prompt.substring(prompt.lastIndexOf("INPUT\n") + 6));
                var response = JSON.readTree(answer(prompt, stages, "identified", "record", true, true));
                if (input.has("nodes")) {
                    boolean approved = !input.has("requiredBeforeBoundary") || sameBranch;
                    String condition = approved ? "On approval" : "on refusal";
                    for (var row : response.path("selections")) for (var part : row.path("contributions")) {
                        ((tools.jackson.databind.node.ObjectNode) part).put("condition", condition);
                        ((tools.jackson.databind.node.ObjectNode) part.path("handoff")).set("branch",
                                JSON.valueToTree(new Handoff.Branch("approval", approved, condition)));
                    }
                }
                return JSON.writeValueAsString(response);
            }).search(guarded, SCORES, options(6));
            assertThat(stages).contains("BACKWARD");
            assertThat(report.getFunctionalFlows()).singleElement().satisfies(flow -> {
                assertThat(flow.connectedPath()).isEmpty();
                assertThat(flow.conditionalPath().isEmpty()).isEqualTo(!sameBranch);
                if (sameBranch) assertThat(flow.conditionReview().state()).isEqualTo(FunctionalFlowReview.Compatibility.BRANCH_CONSISTENT);
            });
        }
    }

    @Test void serializedDiagnosticsAreDerivedAndCannotReplaceTheActualRecordedEvidence() {
        var original = new FunctionalFlowReview(ORIGINAL, "office", "record", List.of(new FunctionalFlowReview.Step(
                BRIDGE.id(), DESTINATION.id(), "identified", "delivered", Handoff.Position.END,
                FunctionalFlowReview.State.CHECKED, "", BRIDGE.id(), "DEPENDS_ON", DESTINATION.id())), List.of());
        var json = (tools.jackson.databind.node.ObjectNode) JSON.valueToTree(original);
        assertThat(json.path("pathDiagnostics").get(0).path("kind").asString()).isEqualTo("MISSING_START");
        json.putArray("pathDiagnostics");
        var restored = JSON.treeToValue(json, FunctionalFlowReview.class);
        assertThat(restored).isEqualTo(original);
        assertThat(restored.getPathDiagnostics()).isEqualTo(original.getPathDiagnostics());
        json.remove("pathDiagnostics");
        assertThat(JSON.treeToValue(json, FunctionalFlowReview.class)).isEqualTo(original);
    }

    @Test void rejectingTheIndependentBeginningReviewLeavesTheFlowOpen() {
        var stages = new ArrayList<String>();
        var report = engine(prompt -> answer(prompt, stages, "identified", "record", true, false))
                .search(ORIGINAL, SCORES, options(6));
        assertThat(stages).contains("BACKWARD");
        assertThat(report.getFunctionalFlows()).allSatisfy(flow -> assertThat(flow.connectedPath()).isEmpty());
    }

    @Test void distributedPreparationRequiresTheNamedEndBeforeDispatchingTheBeginning() {
        for (boolean confirmEnd : List.of(false, true)) {
            var stages = new ArrayList<String>();
            var engine = engine(prompt -> answer(prompt, stages, "identified", "record", confirmEnd, true));
            var plan = engine.prepare("backward-start", ORIGINAL, SCORES, List.of("scores"), options(11), true);
            plan = JSON.readValue(JSON.writeValueAsBytes(plan), RelationSearchDistribution.Plan.class);
            assertThat(stages).containsExactly("SOURCES", "BACKWARD");
            var results = new ArrayList<RelationSearchDistribution.WorkResult>();
            while (true) {
                var ready = RelationSearchDistribution.ready(plan, results);
                if (ready.isEmpty()) break;
                for (var work : ready) {
                    var part = RelationSearchDistribution.intent(plan, plan.items().get(work.ordinal())).contribution();
                    if (!confirmEnd) assertThat(part.gapPredecessorKey()).isNull();
                    results.add(engine.evaluate(ORIGINAL, plan, work));
                }
            }
            var report = RelationSearchDistribution.combine(plan, results);
            assertThat(report.totalCalls()).isLessThanOrEqualTo(11);
            assertThat(report.getFunctionalFlows()).singleElement().satisfies(flow ->
                    assertThat(flow.connectedPath().isEmpty()).isEqualTo(!confirmEnd));
        }
    }
}
