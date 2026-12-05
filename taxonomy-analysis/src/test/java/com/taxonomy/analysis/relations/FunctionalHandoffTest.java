package com.taxonomy.analysis.relations;

import com.taxonomy.analysis.recovery.AnalysisCheckpointSession;
import com.taxonomy.dto.FunctionalFlowReview;
import com.taxonomy.dto.RelationSearchModel.*;
import com.taxonomy.dto.RelationSearchReport;
import com.taxonomy.relations.service.RelationCompatibilityMatrix;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import java.util.*;
import java.util.function.Function;
import static org.assertj.core.api.Assertions.*;

/** The fixture answers catalogue questions only; independently test the proposed operational path and budget. */
class FunctionalHandoffTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String GOAL = "The office must receive the identified record.";
    private static final Node ROOT = new Node("CR", "CR", "Services", "", true);
    private static final Node FIRST = node("CR-1"), SECOND = node("CR-2"), THIRD = node("CR-3");
    private static final List<Node> NODES = List.of(FIRST, SECOND, THIRD);
    private static final Map<String, Double> SCORES = Map.of("CR-1", 90d, "CR-2", 80d, "CR-3", 70d);
    private static final RelationSearchProtocol.Templates TEMPLATES = RelationSearchProtocol.Templates.DEFAULT.withFunctionalHandoffs(true);

    private static Node node(String id) { return new Node(id, "CR", "Service " + id, "Participates in retrieval", false); }
    private static RequirementRelationSearch.Options options(int calls) {
        return new RequirementRelationSearch.Options(new Limits(calls, 3, 10, 60), 8, 120_000, null,
                RequirementRelationSearch.BatchSchedule.FAIR_INTENTS_ORDERED_DESCENT_V1, TEMPLATES);
    }
    private static RequirementRelationSearch engine(Function<String, String> complete) {
        return engine(complete, Map.of());
    }

    private static RequirementRelationSearch engine(Function<String, String> complete, Map<Node, List<Node>> descendants) {
        var catalogue = new RequirementRelationSearch.InputCatalogue() {
            public Node find(String id) { return NODES.stream().filter(n -> n.id().equals(id)).findFirst().orElse(null); }
            public List<Node> roots() { return List.of(ROOT); }
            public List<Node> children(Node parent) { return root(parent) ? NODES : descendants.getOrDefault(parent, List.of()); }
            private boolean root(Node n) { return n.equals(ROOT); }
        };
        return new RequirementRelationSearch(catalogue, new RelationCompatibilityMatrix(), complete, () -> {});
    }
    private static Handoff proposal(String id) {
        String peer = id.equals("CR-1") ? "CR-2" : "CR-3";
        return new Handoff(GOAL, "office", "record", id.equals("CR-1") ? "requested" : "identified",
                id.equals("CR-1") ? "identified" : "delivered", peer, "DEPENDS_ON", Direction.OUTGOING,
                Direction.OUTGOING, id.equals("CR-1") ? Handoff.Position.START : Handoff.Position.END);
    }

    private static String answer(String prompt, boolean attest, List<String> stages) {
        var input = JSON.readTree(prompt.substring(prompt.lastIndexOf("INPUT\n") + 6));
        if (input.has("nodes")) {
            stages.add("SOURCES");
            List<Map<String, Object>> choices = new ArrayList<>();
            for (var node : input.path("nodes")) {
                String id = node.path("id").asString();
                boolean explicit = !id.equals("CR-3");
                var part = new LinkedHashMap<String, Object>();
                part.put("text", "Fulfill the retrieval operation"); part.put("requirementQuote", GOAL); part.put("condition", "");
                if (input.has("flowPeers") && explicit) part.put("handoff", proposal(id));
                choices.add(Map.of("nodeId", id, "outcome", explicit ? "EXPLICIT" : "REJECT",
                        "contributions", explicit ? List.of(part) : List.of(), "rationale", "Offered capability reviewed", "question", ""));
            }
            return JSON.writeValueAsString(Map.of("selections", choices));
        }
        var answers = new ArrayList<Map<String, Object>>();
        boolean verify = input.path("phase").asString().equals("VERIFY");
        for (var candidate : input.path("candidates")) {
            String id = candidate.path("id").asString();
            var d = new LinkedHashMap<String, Object>();
            boolean match = input.path("functionalHandoff").path("peerId").asString("").equals(id);
            stages.add(input.path("phase").asString() + " " + id);
            d.put("targetId", id); d.put("outcome", match ? verify ? "VERIFIED" : "MATCH" : "REJECT");
            d.put("rationale", "The identified object and the role at the transfer were reviewed."); d.put("question", "");
            if (verify) {
                if (input.has("functionalHandoff")) d.put("handoffConfirmed", attest);
            } else {
                d.put("contribution", match ? "Provides this identified object" : "");
                d.put("requirementQuote", match ? GOAL : ""); d.put("necessity", match ? "REQUIRED" : null);
                d.put("condition", ""); d.put("alternativeGroup", "");
            }
            answers.add(d);
        }
        return JSON.writeValueAsString(Map.of("decisions", answers));
    }

    @Test void localBudgetCanReachTwoCheckedTransfersWithoutTraversingTheEntireCatalogue() {
        var stages = new ArrayList<String>();
        var report = engine(prompt -> answer(prompt, true, stages)).search(GOAL, SCORES, options(5));
        assertThat(report.stopReason()).isEmpty();
        assertThat(stages).containsExactly("SOURCES", "NAVIGATE CR-2", "VERIFY CR-2", "NAVIGATE CR-3", "VERIFY CR-3");
        assertThat(report.totalCalls()).isEqualTo(5);
        assertThat(report.getFunctionalFlows()).singleElement().satisfies(f -> assertThat(f.connectedPath()).containsExactly(0, 1));
        assertThat(report.result().unfinished()).isNotEmpty();
        var restored = JSON.readValue(JSON.writeValueAsBytes(report), RelationSearchReport.class);
        assertThat(restored).isEqualTo(report);
        assertThat(restored.getFunctionalFlows()).isEqualTo(report.getFunctionalFlows());
    }

    @Test void aConfirmedOutputAdvancesItsMatchingEndBeforeAnotherStartInTheSameRun() {
        var stages = new ArrayList<String>();
        var engine = engine(prompt -> {
            String raw = answer(prompt, true, stages);
            var json = JSON.readTree(raw);
            if (!json.has("selections")) return raw;
            for (var choice : json.path("selections")) {
                if (!choice.path("nodeId").asString().equals("CR-3")) continue;
                var third = (tools.jackson.databind.node.ObjectNode) choice;
                third.put("outcome", "EXPLICIT");
                var competingStart = new Handoff(GOAL, "office", "record", "another request", "received",
                        FIRST.id(), "DEPENDS_ON", Direction.OUTGOING, Direction.OUTGOING, Handoff.Position.START);
                third.set("contributions", JSON.valueToTree(List.of(Map.of("text", "A separate operation begins",
                        "requirementQuote", GOAL, "condition", "", "handoff", competingStart))));
            }
            return JSON.writeValueAsString(json);
        });
        var report = engine.search(GOAL, SCORES, options(5));
        assertThat(stages).containsExactly("SOURCES", "NAVIGATE CR-2", "VERIFY CR-2", "NAVIGATE CR-3", "VERIFY CR-3");
        assertThat(report.getFunctionalFlows()).singleElement().satisfies(flow -> {
            assertThat(flow.connectedPath()).hasSize(2);
            assertThat(flow.steps()).filteredOn(step -> step.inputState().equals("another request"))
                    .extracting(FunctionalFlowReview.Step::state).containsExactly(FunctionalFlowReview.State.OPEN);
        });
    }

    @Test void aConfirmedGuardPrioritizesItsCompatibleSuccessorWithoutDroppingTheOppositeRoute() {
        String requirement = GOAL + " Deliver on approval. Keep blocked on refusal.";
        var stages = new ArrayList<String>();
        var engine = engine(prompt -> {
            var json = JSON.readTree(answer(prompt, true, stages));
            if (!json.has("selections")) return JSON.writeValueAsString(json);
            for (var choice : json.path("selections")) {
                if (choice.path("nodeId").asString().equals(THIRD.id())) continue;
                var parts = (tools.jackson.databind.node.ArrayNode) choice.path("contributions");
                var part = (tools.jackson.databind.node.ObjectNode) parts.get(0);
                part.put("condition", "on approval");
                var handoff = (tools.jackson.databind.node.ObjectNode) part.path("handoff");
                handoff.set("branch", JSON.valueToTree(new Handoff.Branch("approval", true, "on approval")));
                if (choice.path("nodeId").asString().equals(SECOND.id())) {
                    // Alphabetically first but impossible after the approved arrival.
                    var opposite = part.deepCopy();
                    opposite.put("text", "Block on refusal");
                    opposite.put("condition", "on refusal");
                    ((tools.jackson.databind.node.ObjectNode) opposite.path("handoff")).set("branch",
                            JSON.valueToTree(new Handoff.Branch("approval", false, "on refusal")));
                    parts.add(opposite);
                }
            }
            return JSON.writeValueAsString(json);
        });
        var report = engine.search(requirement, SCORES, options(5));
        assertThat(report.totalCalls()).isEqualTo(5);
        var flow = report.getFunctionalFlows().getFirst();
        assertThat(flow.connectedPath()).isEmpty();
        assertThat(flow.conditionReview().state()).isEqualTo(FunctionalFlowReview.Compatibility.BRANCH_CONSISTENT);
        assertThat(flow.steps()).filteredOn(step -> step.condition().equals("on refusal")).singleElement()
                .satisfies(step -> assertThat(step.state()).isEqualTo(FunctionalFlowReview.State.OPEN));
        var restored = JSON.readValue(JSON.writeValueAsBytes(report), RelationSearchReport.class);
        assertThat(restored.getFunctionalFlows()).isEqualTo(report.getFunctionalFlows());
    }

    @Test void branchEvidenceRequiresUniqueSourceQuotesAndASupportedFrozenPolicy() {
        var input = (tools.jackson.databind.node.ObjectNode) JSON.valueToTree(proposal(FIRST.id()));
        input.set("branch", JSON.valueToTree(new Handoff.Branch("consent", true, "on consent")));
        var peers = FunctionalHandoffProtocol.peers(NODES);
        assertThat(FunctionalHandoffProtocol.parse(input, GOAL + " Act on consent.", FIRST, peers, true).branch().holds()).isTrue();
        for (String bad : List.of(GOAL, GOAL + " Act on consent and retain consent."))
            assertThatThrownBy(() -> FunctionalHandoffProtocol.parse(input, bad, FIRST, peers, true))
                    .isInstanceOf(RelationSearchEngine.InvalidResponseException.class);
        assertThatThrownBy(() -> FunctionalHandoffProtocol.parse(input, GOAL + " Act on consent.", FIRST, peers, false))
                .isInstanceOf(RelationSearchEngine.InvalidResponseException.class);
    }

    @Test void aConfirmedConditionalTransferCannotCompleteAnUnconditionalPath() {
        var engine = engine(prompt -> {
            String raw = answer(prompt, true, new ArrayList<>());
            var json = JSON.readTree(raw);
            if (!json.has("selections")) return raw;
            for (var choice : json.path("selections")) {
                if (choice.path("nodeId").asString().equals(SECOND.id())) {
                    var contribution = (tools.jackson.databind.node.ObjectNode) choice.path("contributions").get(0);
                    contribution.put("condition", "Pending independent approval");
                }
            }
            return JSON.writeValueAsString(json);
        });
        var report = engine.search(GOAL, SCORES, options(5));
        assertThat(report.getFunctionalFlows()).singleElement().satisfies(flow -> {
            assertThat(flow.connectedPath()).isEmpty();
            assertThat(flow.steps()).filteredOn(step -> step.position() == Handoff.Position.END)
                    .singleElement().satisfies(step -> {
                        assertThat(step.state()).isEqualTo(FunctionalFlowReview.State.CONDITIONAL);
                        assertThat(step.condition()).isEqualTo("Pending independent approval");
                    });
        });
    }

    @Test void anExistingStructuralDependencyWithAnUnconfirmedHandoffLeavesBothStepsOpen() {
        var report = engine(prompt -> answer(prompt, false, new ArrayList<>())).search(GOAL, SCORES, options(5));
        assertThat(report.result().edges()).hasSize(2);
        assertThat(report.getFunctionalFlows()).singleElement().satisfies(f -> {
            assertThat(f.connectedPath()).isEmpty();
            assertThat(f.steps()).extracting(FunctionalFlowReview.Step::state).containsOnly(FunctionalFlowReview.State.OPEN);
        });
    }

    @Test void distributedWorkBindsTheExactConcretePeerAndReproducesTheSameQualifiedPath() {
        var engine = engine(prompt -> answer(prompt, true, new ArrayList<>()));
        var plan = engine.prepare("ticket", GOAL, SCORES, List.of("scores"), options(8), true);
        plan = JSON.readValue(JSON.writeValueAsBytes(plan), RelationSearchDistribution.Plan.class);
        var results = new ArrayList<RelationSearchDistribution.WorkResult>();
        while (true) {
            var wave = RelationSearchDistribution.ready(plan, results);
            if (wave.isEmpty()) break;
            for (var work : wave.reversed()) results.add(engine.evaluate(GOAL, plan, work));
        }
        var report = RelationSearchDistribution.combine(plan, results);
        assertThat(report.totalCalls()).isLessThanOrEqualTo(8);
        assertThat(report.getFunctionalFlows()).singleElement().satisfies(f -> assertThat(f.connectedPath()).containsExactly(0, 1));
        assertThat(plan.items().getFirst().directPeer()).isEqualTo("CR-2");
    }

    @Test void aDirectDistributedGrantKeepsRequestedRefinementAtItsNamedPeer() {
        var child = node("CR-child");
        var engine = engine(prompt -> {
            var json = JSON.readTree(answer(prompt, true, new ArrayList<>()));
            for (var decision : json.path("decisions")) {
                var d = (tools.jackson.databind.node.ObjectNode) decision;
                if (!d.path("targetId").asString().equals(SECOND.id())) continue;
                d.put("outcome", "DESCEND");
                d.put("contribution", ""); d.put("requirementQuote", ""); d.putNull("necessity");
            }
            return JSON.writeValueAsString(json);
        }, Map.of(SECOND, List.of(child)));
        var plan = engine.prepare("refinement", GOAL, SCORES, List.of("scores"), options(8), true);
        var work = RelationSearchDistribution.ready(plan, List.of()).getFirst();
        assertThat(plan.items().get(work.ordinal()).directPeer()).isEqualTo(SECOND.id());
        var result = engine.evaluate(GOAL, plan, work);
        assertThat(result.result().trace()).extracting(Trace::targetId).containsExactly(SECOND.id());
        assertThat(result.result().unfinished()).singleElement().satisfies(open -> {
            assertThat(open.targets()).containsExactly(SECOND.id());
            assertThat(open.reason()).isEqualTo("ENDPOINT_REFINEMENT");
        });
        assertThatCode(() -> RelationSearchDistribution.ready(plan, List.of(result))).doesNotThrowAnyException();
    }

    @Test void aDisconnectedObjectStateCannotCompleteAPathEvenWhenBothEdgesAreChecked() {
        var engine = engine(prompt -> {
            String raw = answer(prompt, true, new ArrayList<>());
            return raw.replace("\"inputState\":\"identified\"", "\"inputState\":\"a different record is identified\"");
        });
        var flow = engine.search(GOAL, SCORES, options(5)).getFunctionalFlows().getFirst();
        assertThat(flow.connectedPath()).isEmpty();
        assertThat(flow.steps()).extracting(FunctionalFlowReview.Step::state).containsOnly(FunctionalFlowReview.State.CHECKED);
    }

    @Test void malformedImportedVerificationStaysOpenAndDoesNotBreakReportSerialization() {
        var actual = engine(prompt -> answer(prompt, true, new ArrayList<>())).search(GOAL, SCORES, options(5));
        var json = (tools.jackson.databind.node.ObjectNode) JSON.valueToTree(actual);
        for (var item : json.path("result").path("edges"))
            ((tools.jackson.databind.node.ObjectNode) item.path("evidence")).putNull("condition");
        var report = JSON.treeToValue(json, RelationSearchReport.class);
        assertThat(report.getFunctionalFlows().getFirst().steps()).extracting(FunctionalFlowReview.Step::state)
                .containsOnly(FunctionalFlowReview.State.OPEN);
        assertThat(JSON.writeValueAsString(report)).contains("functionalFlows");
    }

    @Test void wrongOperationalDirectionOrAnotherActorDoesNotJoinTwoConfirmedEdges() {
        for (String replacement : List.of("\"transfer\":\"INCOMING\"", "\"actorQuote\":\"The office\"")) {
            var engine = engine(prompt -> {
                String raw = answer(prompt, true, new ArrayList<>());
                if (!raw.contains("\"selections\"")) return raw;
                var json = JSON.readTree(raw);
                json.path("selections").forEach(choice -> {
                    if (choice.path("nodeId").asString().equals("CR-2")) {
                        var handoff = (tools.jackson.databind.node.ObjectNode) choice.path("contributions").get(0).path("handoff");
                        if (replacement.contains("INCOMING")) handoff.put("transfer", "INCOMING");
                        else handoff.put("actorQuote", "The office");
                    }
                });
                return JSON.writeValueAsString(json);
            });
            assertThat(engine.search(GOAL, SCORES, options(5)).getFunctionalFlows()).isNotEmpty()
                    .allSatisfy(flow -> assertThat(flow.connectedPath()).isEmpty());
        }
    }

    @Test void aMappedPeerRequiresBothDirectionsAndNeverAbortsTheWholeBatch() {
        var peers = FunctionalHandoffProtocol.peers(NODES);
        var json = (tools.jackson.databind.node.ObjectNode) JSON.valueToTree(proposal("CR-1"));
        json.putNull("direction");
        assertThatThrownBy(() -> FunctionalHandoffProtocol.parse(json, GOAL, FIRST, peers))
                .isInstanceOf(RelationSearchEngine.InvalidResponseException.class);
    }

    @Test void packingAndDispatchAgreeAtTheByteLimitWithAndWithoutOptionalPeerContext() {
        String original = "Un échange pour l’archive 文書 📂.";
        var batch = List.of(FIRST, SECOND);
        var sizing = new RelationSearchProtocol((step, ids, prompt) -> "", "test", (step, ids) -> {},
                120_000, TEMPLATES);
        int minimum = sizing.minimumSourceRequestSize(original, batch);
        var routes = new RelationTargetRoutes(NODES, List.of(ROOT), new RelationCompatibilityMatrix(), false, null);
        for (int limit : List.of(minimum - 1, minimum, minimum + 1, 120_000)) {
            var queries = new ArrayList<String>();
            var protocol = new RelationSearchProtocol((step, ids, prompt) -> {
                assertThat(RelationSearchProtocol.requestCharacters(prompt)).isLessThanOrEqualTo(limit);
                if (ids.size() == batch.size()) queries.add(prompt);
                return JSON.writeValueAsString(Map.of("selections", ids.stream().map(id -> Map.of(
                        "nodeId", id, "outcome", "REJECT", "rationale", "No direct function", "question", "",
                        "contributions", List.of())).toList()));
            }, "test", (step, ids) -> {}, limit, TEMPLATES);
            protocol.offerFlowPeers(NODES, routes, Set.of());
            protocol.contributionsRecovering(original, batch, ignored -> {});
            assertThat(queries).hasSize(minimum <= limit ? 1 : 0);
            if (!queries.isEmpty()) assertThat(queries.getFirst().contains("\"flowPeers\"")).isEqualTo(limit == 120_000);
        }
    }

    @Test void thePeerDirectoryUsesAdmittedRoutesAndPrefersAnAssessedChildToItsParent() {
        var incompatible = new Node("XX-1", "XX", "Unrelated area", "", false);
        var offered = List.of(FIRST, SECOND, incompatible, THIRD);
        var routes = new RelationTargetRoutes(offered, List.of(ROOT), new RelationCompatibilityMatrix(), false, null);
        var queries = new ArrayList<String>();
        var protocol = new RelationSearchProtocol((step, ids, prompt) -> {
            queries.add(prompt);
            return JSON.writeValueAsString(Map.of("selections", List.of(Map.of("nodeId", FIRST.id(), "outcome", "REJECT",
                    "contributions", List.of(), "rationale", "No direct function", "question", ""))));
        }, "test", (step, ids) -> {}, 120_000, TEMPLATES);
        protocol.offerFlowPeers(offered, routes, Set.of(SECOND.id()));
        protocol.contributions(GOAL, List.of(FIRST));
        String prompt = queries.getFirst();
        var input = JSON.readTree(prompt.substring(prompt.lastIndexOf("INPUT\n") + 6));
        assertThat(input.path("flowPeers")).extracting(n -> n.path("id").asString())
                .containsExactly(THIRD.id(), SECOND.id());
    }

    /** Initially the receiver reports its required outcome but knows neither its counterpart nor an admitted route. */
    private static String gapReply(String prompt, List<String> calls, boolean correctState, boolean proveEnd, boolean proveStart) {
        var input = JSON.readTree(prompt.substring(prompt.lastIndexOf("INPUT\n") + 6));
        if (!input.has("nodes")) {
            String phase = input.path("phase").asString();
            calls.add(phase);
            boolean end = input.path("functionalHandoff").path("position").asString("").equals("END");
            return answer(prompt, end ? proveEnd : proveStart, new ArrayList<>());
        }
        boolean gap = input.has("reachedBoundary");
        calls.add(gap ? "GAP" : "SOURCES");
        var reply = JSON.readTree(answer(prompt, true, new ArrayList<>()));
        for (var row : reply.path("selections")) {
            var entry = (tools.jackson.databind.node.ObjectNode) row;
            String id = entry.path("nodeId").asString();
            if (id.equals(FIRST.id())) continue;
            var parts = entry.putArray("contributions");
            if (id.equals(SECOND.id())) {
                entry.put("outcome", "REJECT");
                continue;
            }
            entry.put("outcome", "EXPLICIT");
            var part = parts.addObject();
            part.put("text", "The receiving office needs the identified record");
            part.put("requirementQuote", GOAL); part.put("condition", "");
            var handoff = new Handoff(GOAL, "office", "record",
                    gap && correctState ? "identified" : "unresolved input", "delivered",
                    gap ? SECOND.id() : "", gap ? "DEPENDS_ON" : "", gap ? Direction.OUTGOING : null,
                    gap ? Direction.INCOMING : null, Handoff.Position.END);
            part.set("handoff", JSON.valueToTree(handoff));
            if (gap) {
                assertThat(input.path("reachedBoundary").path("endpoint").asString()).isEqualTo(SECOND.id());
                assertThat(input.path("reachedBoundary").path("state").asString()).isEqualTo("identified");
                assertThat(input.path("flowPeers")).extracting(peer -> peer.path("id").asString()).containsExactly(SECOND.id());
            }
        }
        return JSON.writeValueAsString(reply);
    }

    @Test void aCheckedStepDiscoversAnAbsentCounterpartFromTheReceivingSideInsideTheSameBudget() {
        var calls = new ArrayList<String>();
        var engine = engine(prompt -> gapReply(prompt, calls, true, true, true));
        var report = engine.search(GOAL, SCORES, options(6));
        assertThat(calls).containsExactly("SOURCES", "NAVIGATE", "VERIFY", "GAP", "NAVIGATE", "VERIFY");
        assertThat(report.totalCalls()).isEqualTo(6);
        assertThat(report.result().edges()).hasSize(2);
        assertThat(report.getFunctionalFlows()).singleElement().satisfies(flow -> {
            assertThat(flow.connectedPath()).hasSize(2);
            var end = flow.steps().get(flow.connectedPath().getLast());
            assertThat(end.sourceId()).isEqualTo(SECOND.id());
            assertThat(end.targetId()).isEqualTo(THIRD.id());
        });
        assertThat(JSON.readValue(JSON.writeValueAsBytes(report), RelationSearchReport.class)).isEqualTo(report);
    }

    private static String externalReply(String prompt, List<String> calls, String decision) {
        var input = JSON.readTree(prompt.substring(prompt.lastIndexOf("INPUT\n") + 6));
        if (input.has("externalHandoffReview")) {
            calls.add("EXTERNAL");
            assertThat(RelationSearchProtocol.completionOptions(prompt, 100).schemaName()).isEqualTo("external_handoff_review_v1");
            assertThat(input.path("node").path("id").asString()).isEqualTo(SECOND.id());
            assertThat(input.path("proposal").path("inputState")).isEqualTo(input.path("predecessor").path("outputState"));
            if (decision.isEmpty()) return "{}";
            return JSON.writeValueAsString(Map.of("decision", decision, "recipientQuote", "office", "rationale", "Reviewed transfer of the identified record to the office."));
        }
        if (!input.has("nodes")) return answer(prompt, true, calls);
        boolean gap = input.has("reachedBoundary");
        calls.add(gap ? "GAP" : "SOURCES");
        var reply = JSON.readTree(answer(prompt, true, new ArrayList<>()));
        for (var row : reply.path("selections")) {
            if (row.path("nodeId").asString().equals(FIRST.id())) continue;
            var item = (tools.jackson.databind.node.ObjectNode) row;
            var parts = item.putArray("contributions");
            item.put("outcome", gap ? "EXPLICIT" : "REJECT");
            if (!gap) continue;
            assertThat(item.path("nodeId").asString()).isEqualTo(SECOND.id());
            var part = parts.addObject();
            part.put("text", "Deliver the identified record to the office");
            part.put("requirementQuote", GOAL);
            part.put("condition", "");
            part.set("handoff", JSON.valueToTree(new Handoff(GOAL, "office", "record", "identified", "delivered",
                    "", "", null, null, Handoff.Position.END)));
        }
        return JSON.writeValueAsString(reply);
    }

    @Test void independentlyReviewsAnExternalRecipientWithoutMakingACatalogueEdge() {
        for (String decision : List.of("VERIFIED_DESIGN", "REJECTED", "OPEN", "")) {
            var calls = new ArrayList<String>();
            var report = engine(prompt -> externalReply(prompt, calls, decision)).search(GOAL, SCORES, options(6));
            assertThat(calls).containsSubsequence("NAVIGATE CR-2", "VERIFY CR-2", "GAP", "EXTERNAL");
            assertThat(report.totalCalls()).isLessThanOrEqualTo(6);
            assertThat(report.result().edges()).hasSize(1);
            assertThat(report.getExternalHandoffs()).singleElement().satisfies(view -> {
                assertThat(view.state().name()).isEqualTo(decision.isEmpty() ? "OPEN" : decision);
                assertThat(view.sourceId()).isEqualTo(SECOND.id());
            });
            assertThat(report.getFunctionalFlows()).allSatisfy(flow -> assertThat(flow.connectedPath()).isEmpty());
            var restored = JSON.readValue(JSON.writeValueAsBytes(report), RelationSearchReport.class);
            assertThat(restored.getExternalHandoffs()).isEqualTo(report.getExternalHandoffs());
            assertThat(restored.externalHandoffs(Set.of(SECOND.id()))).isEmpty();
            assertThat(restored.externalHandoffs(Set.of(FIRST.id(), SECOND.id()))).isEqualTo(report.getExternalHandoffs());
        }
    }

    @Test void aContinuedExternalReviewKeepsTheIndependentReceiptAndConfirmedPredecessor() {
        var journal = new AutomaticRelationBudgetTest.Journal();
        var calls = new ArrayList<String>();
        var engine = engine(prompt -> externalReply(prompt, calls, "VERIFIED_DESIGN"));
        try (var session = new AnalysisCheckpointSession(journal)) {
            var first = engine.search(GOAL, SCORES, options(6));
            journal.previous = JSON.readValue(JSON.writeValueAsBytes(first), RelationSearchReport.class);
            calls.clear();
            var continued = engine.search(GOAL, SCORES, options(6));
            assertThat(calls).doesNotContain("EXTERNAL");
            assertThat(continued.getExternalHandoffs()).isEqualTo(first.getExternalHandoffs());
        }
    }

    @Test void externalEndCanBeProposedByTheReachedNodeWithNoAdmittedCataloguePeer() {
        var calls = new ArrayList<String>();
        var protocol = new RelationSearchProtocol((step, ids, prompt) -> {
            var data = JSON.readTree(prompt.substring(prompt.lastIndexOf("INPUT\n") + 6));
            assertThat(data.path("flowPeers").isEmpty()).isTrue();
            return externalReply(prompt, calls, "VERIFIED_DESIGN");
        }, "test", (step, ids) -> {}, 120_000, TEMPLATES);
        protocol.offerFlowPeers(List.of(SECOND), new RelationTargetRoutes(List.of(SECOND), List.of(ROOT),
                new RelationCompatibilityMatrix(), false, null), Set.of());
        var lead = new FunctionalGapSearch.Lead(new FunctionalHandoffPlanner.Boundary(GOAL, "office", "record",
                SECOND.id(), "identified"), null, null, "", SECOND);
        var answer = protocol.searchGap(GOAL, lead, com.taxonomy.dto.RelationSearchProgress.Step.NAVIGATE);
        assertThat(answer.contributions()).singleElement().satisfies(end -> {
            assertThat(end.handoff().position()).isEqualTo(Handoff.Position.END);
            assertThat(end.handoff().peerId()).isEmpty();
        });
        assertThat(calls).containsExactly("GAP");
    }

    @Test void distributedPreparationKeepsTheDesignOpenUntilTheMatchingWorkerReturns() {
        var calls = new ArrayList<String>();
        var engine = engine(prompt -> externalReply(prompt, calls, "VERIFIED_DESIGN"));
        var plan = engine.prepare("external-end", GOAL, SCORES, List.of("scores"), options(12), true);
        plan = JSON.readValue(JSON.writeValueAsBytes(plan), RelationSearchDistribution.Plan.class);
        assertThat(calls).containsSubsequence("GAP", "EXTERNAL");
        var initial = RelationSearchDistribution.combine(plan, List.of());
        assertThat(initial.getExternalHandoffs()).singleElement().satisfies(e -> assertThat(e.state().name()).isEqualTo("OPEN"));
        var completed = new ArrayList<RelationSearchDistribution.WorkResult>();
        while (true) {
            var wave = RelationSearchDistribution.ready(plan, completed);
            if (wave.isEmpty()) break;
            for (var work : wave) completed.add(engine.evaluate(GOAL, plan, work));
        }
        var report = RelationSearchDistribution.combine(plan, completed);
        assertThat(report.getExternalHandoffs()).singleElement().satisfies(e -> assertThat(e.state().name()).isEqualTo("VERIFIED_DESIGN"));
        assertThat(report.result().edges()).hasSize(1);
        assertThat(report.totalCalls()).isLessThanOrEqualTo(12);
    }

    @Test void frozenExternalPolicyAndTightBudgetsDoNotTriggerAReview() {
        var limited = options(4);
        var old = new RequirementRelationSearch.Options(options(6).limits(), 8, 120_000, null,
                limited.standaloneBatchSchedule(), TEMPLATES.withoutExternalHandoffReview());
        for (var mode : List.of(limited, old)) {
            var calls = new ArrayList<String>();
            var report = engine(prompt -> externalReply(prompt, calls, "VERIFIED_DESIGN")).search(GOAL, SCORES, mode);
            assertThat(calls).doesNotContain("EXTERNAL");
            assertThat(report.getExternalHandoffs()).isEmpty();
            assertThat(report.totalCalls()).isLessThanOrEqualTo(mode.limits().maxCalls());
        }
    }

    private static final String REJECTION = "Act on rejection after an approval decision.";
    private static final String NOTICE = "Notify the clerk.";
    private static final String GUARDED_GOAL = GOAL + " " + NOTICE + " " + REJECTION;

    private static String branchAndGapReply(String prompt, List<String> calls) {
        var input = JSON.readTree(prompt.substring(prompt.lastIndexOf("INPUT\n") + 6));
        var reply = JSON.readTree(gapReply(prompt, calls, true, true, true));
        if (input.has("reachedBoundary")) return JSON.writeValueAsString(reply);
        if (input.has("nodes")) {
            for (var row : reply.path("selections")) {
                if (!SECOND.id().equals(row.path("nodeId").asString())) continue;
                var source = (tools.jackson.databind.node.ObjectNode) row;
                source.put("outcome", "EXPLICIT");
                var parts = source.putArray("contributions");
                for (var goal : List.of(NOTICE, REJECTION)) {
                    var branch = goal.equals(REJECTION) ? new Handoff.Branch("approval decision", false, "on rejection") : null;
                    var handoff = new Handoff(goal, "office", "record", "pending", "reported", FIRST.id(), "DEPENDS_ON",
                            Direction.OUTGOING, Direction.OUTGOING, Handoff.Position.END, branch);
                    var part = parts.addObject();
                    part.put("text", branch == null ? "Notify the responsible clerk" : "Block after rejection");
                    part.put("requirementQuote", goal);
                    part.put("condition", branch == null ? "" : branch.conditionQuote());
                    part.set("handoff", JSON.valueToTree(handoff));
                }
            }
        } else {
            var handoff = input.path("functionalHandoff");
            var goal = handoff.path("goalQuote").asString("");
            if (goal.equals(NOTICE) || goal.equals(REJECTION)) {
                calls.set(calls.size() - 1, calls.getLast() + (goal.equals(REJECTION) ? " branch" : " notice"));
                if (input.path("phase").asString().equals("NAVIGATE"))
                    for (var decision : reply.path("decisions"))
                        ((tools.jackson.databind.node.ObjectNode) decision).put("requirementQuote", goal);
            }
        }
        return JSON.writeValueAsString(reply);
    }

    @Test void theLastMatchedExceptionCanBeVerifiedAlongsideTheConnectedResultWithinTheSameNineCalls() {
        var settings = options(9);
        var oldTemplates = TEMPLATES.withoutGroundedBranchBudget();
        var frozen = new RequirementRelationSearch.Options(settings.limits(), settings.maxSources(),
                settings.maxPromptCharacters(), null, settings.standaloneBatchSchedule(), oldTemplates);
        assertThat(RelationSearchProtocol.promptPolicyFingerprint(oldTemplates))
                .isNotEqualTo(RelationSearchProtocol.promptPolicyFingerprint(TEMPLATES));
        for (var mode : List.of(frozen, settings)) {
            var calls = new ArrayList<String>();
            var report = engine(prompt -> branchAndGapReply(prompt, calls)).search(GUARDED_GOAL, SCORES, mode);
            assertThat(report.totalCalls()).isEqualTo(9);
            assertThat(report.getFunctionalFlows()).anyMatch(flow -> flow.connectedPath().size() == 2);
            assertThat(calls).containsSubsequence("GAP", "NAVIGATE", "VERIFY");
            assertThat(calls).contains("NAVIGATE branch");
            if (mode == frozen) {
                assertThat(calls).endsWith("NAVIGATE branch").doesNotContain("VERIFY branch");
                assertThat(report.result().edges()).noneMatch(edge -> edge.contribution().handoff().branch() != null);
            } else {
                assertThat(calls).containsSubsequence("NAVIGATE branch", "VERIFY branch", "NAVIGATE notice");
                assertThat(report.result().edges()).filteredOn(edge -> edge.contribution().handoff().branch() != null)
                        .singleElement().satisfies(edge -> assertThat(edge.requiredConditionalHandoff()).isTrue());
            }
        }
    }

    @Test void aSeparateStartCannotUseTheExplicitBranchTurnAfterTheFirstPathIsAnchored() {
        var anchor = new Contribution(FIRST, "Receive the object", GOAL, "", proposal(FIRST.id()));
        var otherStart = new Contribution(SECOND, "Send a notification", NOTICE, "",
                new Handoff(NOTICE, "office", "record", "pending", "reported", THIRD.id(), "DEPENDS_ON",
                        Direction.OUTGOING, Direction.OUTGOING, Handoff.Position.START));
        var guard = new Contribution(THIRD, "Block after rejection", REJECTION, "on rejection",
                new Handoff(REJECTION, "office", "record", "unapproved", "blocked", FIRST.id(), "DEPENDS_ON",
                        Direction.OUTGOING, Direction.OUTGOING, Handoff.Position.END,
                        new Handoff.Branch("approval decision", false, "on rejection")));
        var routes = List.of(anchor, otherStart, guard).stream()
                .map(part -> new Intent(part, "DEPENDS_ON", Direction.OUTGOING, List.of(ROOT))).toList();
        for (boolean protect : List.of(false, true)) {
            var ordered = FunctionalHandoffPlanner.prioritize(GUARDED_GOAL, routes, NODES, false, null, true, protect);
            assertThat(ordered.subList(0, 3)).extracting(Intent::contribution)
                    .containsExactlyElementsOf(protect ? List.of(anchor, guard, otherStart) : List.of(anchor, otherStart, guard));
        }
    }

    @Test void aGapCannotSpendTheOnlyIndependentBranchReviewInLocalOrPreparedWork() {
        var workBound = new RequirementRelationSearch.Options(new Limits(20, 3, 10, 5), 8, 120_000, null,
                RequirementRelationSearch.BatchSchedule.FAIR_INTENTS_ORDERED_DESCENT_V1, TEMPLATES);
        for (var budget : List.of(options(6), workBound)) for (boolean distributed : List.of(false, true)) {
            var calls = new ArrayList<String>();
            var engine = engine(prompt -> branchAndGapReply(prompt, calls));
            RelationSearchReport report;
            if (distributed) {
                var plan = engine.prepare("guarded-budget", GUARDED_GOAL, SCORES, List.of("scores"), budget, true);
                plan = JSON.readValue(JSON.writeValueAsBytes(plan), RelationSearchDistribution.Plan.class);
                var completed = new ArrayList<RelationSearchDistribution.WorkResult>();
                while (true) {
                    var wave = RelationSearchDistribution.ready(plan, completed);
                    if (wave.isEmpty()) break;
                    for (var work : wave.reversed()) completed.add(engine.evaluate(GUARDED_GOAL, plan, work));
                }
                report = RelationSearchDistribution.combine(plan, completed);
            } else {
                report = engine.search(GUARDED_GOAL, SCORES, budget);
            }
            assertThat(calls).containsSubsequence("NAVIGATE branch", "VERIFY branch").doesNotContain("GAP");
            assertThat(report.totalCalls()).isEqualTo(calls.size()).isLessThanOrEqualTo(6);
            assertThat(report.result().edges()).anyMatch(edge -> edge.requiredConditionalHandoff()
                    && edge.contribution().handoff().branch().conditionQuote().equals("on rejection"));
        }
    }

    @Test void anInventedStateOrUnsupportedTransferCannotCloseTheGap() {
        for (boolean correctState : List.of(false, true)) {
            var calls = new ArrayList<String>();
            var report = engine(prompt -> gapReply(prompt, calls, correctState, false, true)).search(GOAL, SCORES, options(7));
            assertThat(Collections.frequency(calls, "GAP")).isOne();
            assertThat(report.getFunctionalFlows()).allSatisfy(flow -> assertThat(flow.connectedPath()).isEmpty());
            assertThat(report.totalCalls()).isLessThanOrEqualTo(7);
        }
    }

    @Test void aNewBridgeMustConnectBothTheVerifiedOutputAndTheInputOfAnExistingResultWitness() {
        var fourth = node("CR-4");
        var nodes = List.of(FIRST, SECOND, THIRD, fourth);
        var catalogue = new RequirementRelationSearch.InputCatalogue() {
            public Node find(String id) { return nodes.stream().filter(n -> n.id().equals(id)).findFirst().orElse(null); }
            public List<Node> roots() { return List.of(ROOT); }
            public List<Node> children(Node parent) { return parent.equals(ROOT) ? nodes : List.of(); }
        };
        for (boolean correctDelivery : List.of(true, false)) {
            var calls = new ArrayList<String>();
            var engine = new RequirementRelationSearch(catalogue, new RelationCompatibilityMatrix(), prompt -> {
                var input = JSON.readTree(prompt.substring(prompt.lastIndexOf("INPUT\n") + 6));
                var reply = JSON.readTree(gapReply(prompt, calls, true, true, true));
                for (var row : reply.path("selections")) {
                    var choice = (tools.jackson.databind.node.ObjectNode) row;
                    if (choice.path("nodeId").asString().equals(fourth.id())) {
                        choice.put("outcome", "REJECT"); choice.putArray("contributions"); continue;
                    }
                    if (!choice.path("nodeId").asString().equals(THIRD.id())) continue;
                    var part = (tools.jackson.databind.node.ObjectNode) choice.path("contributions").get(0);
                    if (input.has("reachedBoundary")) {
                        assertThat(input.path("neededBoundary").path("endpoint").asString()).isEqualTo(THIRD.id());
                        assertThat(input.path("neededBoundary").path("state").asString()).isEqualTo("retrieved");
                        part.set("handoff", JSON.valueToTree(new Handoff(GOAL, "office", "record", "identified",
                                correctDelivery ? "retrieved" : "access granted", SECOND.id(), "DEPENDS_ON", Direction.OUTGOING,
                                Direction.INCOMING, Handoff.Position.INTERMEDIATE)));
                    } else {
                        part.set("handoff", JSON.valueToTree(new Handoff(GOAL, "office", "record", "retrieved", "delivered",
                                fourth.id(), "DEPENDS_ON", Direction.OUTGOING, Direction.OUTGOING, Handoff.Position.END)));
                    }
                }
                return JSON.writeValueAsString(reply);
            }, () -> {});
            var report = engine.search(GOAL, Map.of(FIRST.id(), 95d, SECOND.id(), 90d, THIRD.id(), 80d, fourth.id(), 70d), options(8));
            assertThat(Collections.frequency(calls, "GAP")).isOne();
            assertThat(report.getFunctionalFlows().getFirst().connectedPath()).hasSize(correctDelivery ? 3 : 0);
            assertThat(report.totalCalls()).isLessThanOrEqualTo(8);
        }
    }

    @Test void aGapProviderFailurePreservesTheSettledPredecessor() {
        var engine = engine(prompt -> {
            if (prompt.contains("\"reachedBoundary\"")) throw new IllegalStateException("provider unavailable");
            return gapReply(prompt, new ArrayList<>(), true, true, true);
        });
        var report = engine.search(GOAL, SCORES, options(8));
        assertThat(report.result().edges()).singleElement().satisfies(edge -> assertThat(edge.unconditionalHandoff()).isTrue());
        assertThat(report.getFunctionalFlows().getFirst().connectedPath()).isEmpty();
        assertThat(report.stopReason()).isNotBlank();
    }

    @Test void aVerifiedSavedPrefixCanDiscoverTheMissingReturnOnContinuation() {
        var journal = new AutomaticRelationBudgetTest.Journal();
        var calls = new ArrayList<String>();
        var engine = engine(prompt -> gapReply(prompt, calls, true, true, true));
        try (var session = new AnalysisCheckpointSession(journal)) {
            journal.previous = engine.search(GOAL, SCORES, options(3));
            assertThat(journal.previous.result().edges()).hasSize(1);
            calls.clear();
            var report = engine.search(GOAL, SCORES, options(8));
            assertThat(calls).doesNotContain("SOURCES");
            assertThat(calls).contains("GAP");
            assertThat(report.getFunctionalFlows().getFirst().connectedPath()).hasSize(2);
            assertThat(report.result().edges()).anyMatch(edge -> edge.contribution().gapPredecessorKey() != null);
        }
    }

    @Test void aStructuralOnlyPredecessorAndAnInsufficientBudgetDoNotStartAnAdaptiveQuestion() {
        for (boolean proveStart : List.of(false, true)) {
            var calls = new ArrayList<String>();
            int budget = proveStart ? 5 : 9;
            var report = engine(prompt -> gapReply(prompt, calls, true, true, proveStart)).search(GOAL, SCORES, options(budget));
            assertThat(calls).doesNotContain("GAP");
            assertThat(report.totalCalls()).isLessThanOrEqualTo(budget);
            assertThat(report.getFunctionalFlows()).allSatisfy(flow -> assertThat(flow.connectedPath()).isEmpty());
        }
    }

    @Test void distributedPreparationFreezesADiscoveredLeadAndTheTargetGrantsVerifyItIndependently() {
        var calls = new ArrayList<String>();
        var engine = engine(prompt -> gapReply(prompt, calls, true, true, true));
        var plan = engine.prepare("gap-test", GOAL, SCORES, List.of("scores"), options(11), true);
        plan = JSON.readValue(JSON.writeValueAsBytes(plan), RelationSearchDistribution.Plan.class);
        assertThat(calls).containsExactly("SOURCES", "GAP");
        var results = new ArrayList<RelationSearchDistribution.WorkResult>();
        while (true) {
            var ready = RelationSearchDistribution.ready(plan, results);
            if (ready.isEmpty()) break;
            for (var work : ready.reversed()) results.add(engine.evaluate(GOAL, plan, work));
        }
        var report = RelationSearchDistribution.combine(plan, results);
        assertThat(report.getFunctionalFlows()).singleElement().satisfies(flow -> assertThat(flow.connectedPath()).hasSize(2));
        assertThat(calls.stream().filter("VERIFY"::equals).count()).isGreaterThanOrEqualTo(2);
        assertThat(report.totalCalls()).isEqualTo(calls.size()).isLessThanOrEqualTo(11);
    }

    @Test void distributedWorkCannotDispatchAReverseLeadBeforeItsSpecificPredecessorIsConfirmed() {
        var calls = new ArrayList<String>();
        var engine = engine(prompt -> gapReply(prompt, calls, true, true, false));
        var plan = engine.prepare("gap-rejected", GOAL, SCORES, List.of("scores"), options(12), true);
        assertThat(plan.sources()).flatMap(SourceAssessment::contributions).anyMatch(c -> c.gapPredecessorKey() != null);
        var results = new ArrayList<RelationSearchDistribution.WorkResult>();
        while (true) {
            var ready = RelationSearchDistribution.ready(plan, results);
            if (ready.isEmpty()) break;
            for (var grant : ready) {
                var part = RelationSearchDistribution.intent(plan, plan.items().get(grant.ordinal())).contribution();
                assertThat(part.gapPredecessorKey()).isNull();
                results.add(engine.evaluate(GOAL, plan, grant));
            }
        }
        assertThat(RelationSearchDistribution.combine(plan, results).getFunctionalFlows().getFirst().connectedPath()).isEmpty();
    }

    @Test void absentRepeatedAndForeignAnchorsCannotBecomeFlowPlans() {
        var peers = FunctionalHandoffProtocol.peers(NODES);
        JsonNode json = JSON.valueToTree(proposal("CR-1"));
        assertThatThrownBy(() -> FunctionalHandoffProtocol.parse(json, GOAL + GOAL, FIRST, peers)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FunctionalHandoffProtocol.parse(json, "Other requirement", FIRST, peers)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FunctionalHandoffProtocol.parse(json, GOAL, FIRST, List.of())).isInstanceOf(IllegalArgumentException.class);
    }
}
