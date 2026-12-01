package com.taxonomy.analysis.relations;

import com.taxonomy.analysis.recovery.AnalysisCheckpointSession;
import com.taxonomy.analysis.recovery.RecoveryCheckpointPersistenceProbe;
import com.taxonomy.analysis.service.AnalysisLanguageContext;
import com.taxonomy.analysis.service.LlmIncompleteResponseException;
import com.taxonomy.analysis.service.PromptTemplateService;
import com.taxonomy.dto.AnalysisLanguage;
import com.taxonomy.dto.LlmCallDetail;
import com.taxonomy.dto.QuestionOwner;
import com.taxonomy.dto.RelationSearchModel.Contribution;
import com.taxonomy.dto.RelationSearchModel.Direction;
import com.taxonomy.dto.RelationSearchModel.Intent;
import com.taxonomy.dto.RelationSearchModel.Limits;
import com.taxonomy.dto.RelationSearchModel.Node;
import com.taxonomy.dto.RelationSearchModel.Outcome;
import com.taxonomy.dto.RelationSearchModel.Phase;
import com.taxonomy.dto.RelationSearchModel.Query;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConditionalRootNavigationTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String ORIGINAL = "Store records.";
    private static final Node ROOT = new Node("AREA", "AREA", "Area", "Root's complete catalogue description.", true);
    private static final Node WRAPPER = new Node("AREA-WRAPPER", "AREA", "Wrapper", "Wrapper's complete catalogue description.", true);
    private static final Node SOURCE = new Node("SOURCE-1", "SOURCE", "Source", "Source context.", false);

    @Test
    void compositeResponseSchemaScopesEachDecisionToItsOfferedContainer() {
        String prompt = """
                INPUT
                {"original":"Store records.","phase":"NAVIGATE",
                 "candidates":[{"id":"AREA","root":"AREA","container":true}],
                 "conditionalWrapper":{"id":"AREA-WRAPPER","root":"AREA","container":true}}
                """;
        var options = RelationSearchProtocol.completionOptions(prompt, 512);
        assertEquals("relation_navigate_root_wrapper_v1", options.schemaName());
        var properties = JSON.valueToTree(options.schema()).path("properties");
        var root = properties.path("rootDecision").path("properties").path("targetId").path("enum");
        assertEquals(1, root.size());
        assertEquals("AREA", root.get(0).asString());
        var wrapper = properties.path("wrapperDecision").path("anyOf");
        assertEquals(2, wrapper.size());
        var wrapperIds = wrapper.get(0).path("properties").path("targetId").path("enum");
        assertEquals(1, wrapperIds.size());
        assertEquals("AREA-WRAPPER", wrapperIds.get(0).asString());
        assertEquals("null", wrapper.get(1).path("type").asString());
        assertTrue(options.budgetText(prompt).contains("relation_navigate_root_wrapper_v1"));
    }

    @Test
    void aValidWrapperIsDecodedAsAnIndependentlyScopedOrdinaryDecision() {
        var reply = decode(Map.of("rootDecision", decision(ROOT.id(), "DESCEND", ""),
                "wrapperDecision", decision(WRAPPER.id(), "UNRESOLVED", "Which retention duration is required?")));
        assertEquals(Outcome.DESCEND, reply.root().outcome());
        assertEquals(Outcome.UNRESOLVED, reply.wrapper().outcome());
        assertEquals("Which retention duration is required?", reply.wrapper().question());
        assertEquals(WRAPPER.id(), JSON.readTree(reply.wrapperEvidence()).path("decisions").get(0).path("targetId").asString());
        assertNull(reply.wrapperError());
    }

    @Test
    void aForeignWrapperKeepsTheRootAndProvidesNoDerivedEvidence() {
        var reply = decode(Map.of("rootDecision", decision(ROOT.id(), "DESCEND", ""),
                "wrapperDecision", decision("FOREIGN", "DESCEND", "")));
        assertEquals(Outcome.DESCEND, reply.root().outcome());
        assertNull(reply.wrapper());
        assertNull(reply.wrapperEvidence());
        assertNotNull(reply.wrapperError());
    }

    @Test
    void aRejectedRootBlocksEvenAWellFormedWrapperDecision() {
        var reply = decode(Map.of("rootDecision", decision(ROOT.id(), "REJECT", ""),
                "wrapperDecision", decision(WRAPPER.id(), "DESCEND", "")));
        assertEquals(Outcome.REJECT, reply.root().outcome());
        assertNull(reply.wrapper());
        assertNull(reply.wrapperEvidence());
        assertNotNull(reply.wrapperError());
    }

    @Test
    void pairedAndOrdinaryWalksReportTheSameVisitsAndChargeOneFewerExchange() {
        var ordinaryCalls = new AtomicInteger();
        var ordinary = search(protocol(ordinaryCalls, false), () -> { }, true);
        var pairedCalls = new AtomicInteger();
        var paired = search(protocol(pairedCalls, true), () -> { }, true);
        assertEquals(2, ordinaryCalls.get());
        assertEquals(1, pairedCalls.get());
        assertEquals(ordinary.trace(), paired.trace());
        assertEquals(ordinary.unfinished(), paired.unfinished());
        assertEquals(ordinary.edges(), paired.edges());
        assertEquals(2, paired.visitedBatches());
    }

    @Test
    void aPrefetchedDescentStillRequiresOrdinaryConcreteProposalAndVerification() {
        Node leaf = new Node("AREA-LEAF", "AREA", "Retention Service", "Concrete retention capability.", false);
        var phases = new java.util.ArrayList<com.taxonomy.dto.RelationSearchProgress.Step>();
        var protocol = new RelationSearchProtocol((step, nodes, prompt) -> {
            phases.add(step);
            if (prompt.contains("\"conditionalWrapper\":")) return JSON.writeValueAsString(Map.of(
                    "rootDecision", decision(ROOT.id(), "DESCEND", ""),
                    "wrapperDecision", decision(WRAPPER.id(), "DESCEND", "")));
            assertEquals(List.of(leaf.id()), nodes);
            var finding = decision(leaf.id(), step == com.taxonomy.dto.RelationSearchProgress.Step.VERIFY ? "VERIFIED" : "MATCH", "");
            finding.put("contribution", "Retain the records");
            finding.put("requirementQuote", ORIGINAL);
            finding.put("necessity", "REQUIRED");
            return JSON.writeValueAsString(Map.of("decisions", List.of(finding)));
        }, "MOCK", (step, nodes) -> { }, 16_000, RelationSearchProtocol.Templates.DEFAULT.withConditionalRootNavigation());
        var result = search(protocol, () -> { }, true, node -> node.equals(ROOT) ? List.of(WRAPPER)
                : node.equals(WRAPPER) ? List.of(leaf) : List.of());
        assertEquals(List.of("NAVIGATE", "NAVIGATE", "VERIFY"), phases.stream().map(Enum::name).toList());
        assertEquals(4, result.visitedBatches());
        assertEquals(leaf, result.edges().getFirst().target());
        assertTrue(result.searchExhausted());
    }

    @Test
    void compactPairedEvidenceReplaysWithExactProvenanceAndStillVerifiesTheConcreteEndpoint() {
        Node leaf = new Node("AREA-LEAF", "AREA", "Retention Service", "Concrete retention capability.", false);
        var service = new RequirementRelationSearchService(null, null, null, null);
        ReflectionTestUtils.setField(service, "promptTemplates", new PromptTemplateService());
        var current = service.captureRelationTemplates();
        assertTrue(current.usesCompactInstructions());
        var phases = new java.util.ArrayList<String>();
        try (var language = AnalysisLanguageContext.open(AnalysisLanguage.ENGLISH);
             var journal = new RecoveryCheckpointPersistenceProbe.Journal("RELATION_ANALYSIS:AREA")) {
            for (int delivery = 0; delivery < 2; delivery++) {
                var restored = JSON.readValue(JSON.writeValueAsString(current), RelationSearchProtocol.Templates.class);
                var protocol = new RelationSearchProtocol((step, nodes, prompt) -> {
                    phases.add(step.name());
                    var options = RelationSearchProtocol.completionOptions(prompt, 512);
                    if (prompt.contains("\"conditionalWrapper\":")) {
                        assertEquals("relation_navigate_root_wrapper_v1", options.schemaName());
                        var properties = JSON.valueToTree(options.schema()).path("properties");
                        assertOwnedTargetSchema(properties.path("rootDecision"));
                        assertOwnedTargetSchema(properties.path("wrapperDecision").path("anyOf").get(0));
                        var root = decision(ROOT.id(), "DESCEND", "");
                        var wrapper = decision(WRAPPER.id(), "DESCEND", "");
                        root.put("questionOwner", null);
                        wrapper.put("questionOwner", null);
                        return JSON.writeValueAsString(Map.of("rootDecision", root, "wrapperDecision", wrapper));
                    }
                    assertEquals(List.of(leaf.id()), nodes);
                    assertEquals("relation_" + step.name().toLowerCase(java.util.Locale.ROOT) + "_v2", options.schemaName());
                    var finding = decision(leaf.id(), step == com.taxonomy.dto.RelationSearchProgress.Step.VERIFY ? "VERIFIED" : "MATCH", "");
                    finding.put("contribution", "Retain the records");
                    finding.put("requirementQuote", ORIGINAL);
                    finding.put("necessity", "REQUIRED");
                    finding.put("questionOwner", null);
                    return JSON.writeValueAsString(Map.of("decisions", List.of(finding)));
                }, "MOCK", (step, nodes) -> { }, 16_000, restored);
                try (var session = new AnalysisCheckpointSession(journal)) {
                    var result = search(protocol, () -> { }, delivery == 0, node -> node.equals(ROOT) ? List.of(WRAPPER)
                            : node.equals(WRAPPER) ? List.of(leaf) : List.of());
                    assertEquals(4, result.visitedBatches());
                    assertEquals(leaf, result.edges().getFirst().target());
                    assertTrue(result.searchExhausted());
                }
            }
            assertEquals(List.of("NAVIGATE", "NAVIGATE", "VERIFY"), phases);
            assertEquals(3, journal.reportedCompletedCalls());
            var checkpoints = journal.checkpoints().values();
            var parent = checkpoints.stream().filter(saved -> saved.question().nodes().equals(List.of(ROOT.id()))).findFirst().orElseThrow();
            var child = checkpoints.stream().filter(saved -> saved.question().nodes().equals(List.of(WRAPPER.id()))).findFirst().orElseThrow();
            assertEquals("SUCCESS", child.state());
            assertEquals(0, journal.attempts(child.question().key()));
            assertEquals(parent.question().key(), child.detail().getDerivedRelationEvidence().parentQuestionKey());
            assertEquals(AnalysisCheckpointSession.digest(parent.detail().getRawResponse()),
                    child.detail().getDerivedRelationEvidence().parentResponseDigest());
            assertTrue(RelationSearchProtocol.matchesDerivedWrapper(parent.question().prompt(), child.question().prompt(),
                    parent.detail().getRawResponse(), child.detail().getRawResponse(), child.detail().getError()));
            assertEquals(2, checkpoints.stream().filter(saved -> saved.question().nodes().equals(List.of(leaf.id()))).count());
            checkpoints.stream().filter(saved -> saved.question().nodes().equals(List.of(leaf.id())))
                    .forEach(saved -> assertNull(saved.detail().getDerivedRelationEvidence()));
        }
    }

    @Test
    void localJournalRebuildsTheWrapperOnlyAtItsTurnAndRepeatsNoExchange() {
        try (var journal = new RecoveryCheckpointPersistenceProbe.Journal()) {
            assertDurableReplay(journal);
        }
    }

    @Test
    void distributedJournalRebuildsTheWrapperOnlyAtItsTurnAndRepeatsNoExchange() {
        try (var journal = new RecoveryCheckpointPersistenceProbe.Journal("RELATION_ANALYSIS:AREA")) {
            assertDurableReplay(journal);
        }
    }

    @Test
    void completeLookingTransportTruncationStillRequiresCorrectiveNavigation() {
        var calls = new AtomicInteger();
        var protocol = new RelationSearchProtocol((step, nodes, prompt) -> {
            calls.incrementAndGet();
            if (prompt.contains("\"conditionalWrapper\":")) {
                throw new LlmIncompleteResponseException(JSON.writeValueAsString(Map.of(
                        "rootDecision", decision(ROOT.id(), "DESCEND", ""),
                        "wrapperDecision", decision(WRAPPER.id(), "REJECT", ""))), "length");
            }
            return JSON.writeValueAsString(Map.of("decisions", List.of(decision(ROOT.id(), "REJECT", ""))));
        }, "MOCK", (step, nodes) -> { }, 16_000, RelationSearchProtocol.Templates.DEFAULT.withConditionalRootNavigation());
        var result = search(protocol, () -> { }, true);
        assertEquals(2, calls.get());
        assertEquals(List.of(ROOT.id()), result.trace().stream().map(t -> t.targetId()).toList());
        assertEquals(Outcome.REJECT, result.trace().getFirst().outcome());
    }

    @Test
    void derivedSuccessNeitherInflatesCompletedCallsNorChargesSameDeliveryReplay() {
        var calls = new AtomicInteger();
        try (var journal = new RecoveryCheckpointPersistenceProbe.Journal("RELATION_ANALYSIS:AREA");
             var ignored = new AnalysisCheckpointSession(journal)) {
            var result = search(protocol(calls, true, "REJECT"), () -> { }, true);
            assertTrue(result.searchExhausted());
            assertEquals(1, calls.get());
            assertEquals(1, journal.reportedCompletedCalls());
            var saved = journal.checkpoints().values().stream().filter(q -> q.question().nodes().equals(List.of(WRAPPER.id()))).findFirst().orElseThrow();
            var plain = AnalysisCheckpointSession.evidenceQuestion("NAVIGATE", "MOCK", List.of(WRAPPER.id()), saved.question().prompt());
            assertEquals("SUCCESS", journal.prepare(plain).state());
            assertFalse(journal.prepare(plain).chargeReplay());
        }
    }

    @Test
    void explicitlyRetriedWrapperUsesItsOwnFreshExchange() {
        var calls = new AtomicInteger();
        try (var journal = new RecoveryCheckpointPersistenceProbe.Journal()) {
            try (var ignored = new AnalysisCheckpointSession(journal)) {
                var result = search(protocol(calls, true), () -> { }, true);
                assertEquals(1, result.unfinished().size());
            }
            assertEquals("COMPLETED_WITH_GAPS", journal.complete());
            journal.retryOpen();
            try (var ignored = new AnalysisCheckpointSession(journal)) {
                var result = search(protocol(calls, true, "REJECT"), () -> { }, true);
                assertTrue(result.searchExhausted());
            }
            assertEquals(2, calls.get());
            var wrapper = journal.checkpoints().values().stream().filter(q -> q.question().nodes().equals(List.of(WRAPPER.id()))).findFirst().orElseThrow();
            assertEquals(1, journal.attempts(wrapper.question().key()));
            assertNull(wrapper.detail().getDerivedRelationEvidence());
        }
    }

    @Test
    void adoptionRejectsAChildDiagnosticThatDiffersFromTheOriginalWrapperAnswer() {
        var calls = new AtomicInteger();
        try (var journal = new RecoveryCheckpointPersistenceProbe.Journal()) {
            try (var ignored = new AnalysisCheckpointSession(journal)) {
                var turns = new AtomicInteger();
                assertThrows(RelationSearchEngine.InterruptedSearchException.class,
                        () -> search(protocol(calls, true), () -> {
                            if (turns.incrementAndGet() == 2) throw new IllegalStateException("Stop before wrapper turn");
                        }, true));
            }
            var parent = journal.checkpoints().values().iterator().next();
            String raw = parent.detail().getRawResponse();
            var captured = new java.util.concurrent.atomic.AtomicReference<String>();
            var ownerOnly = new RelationSearchProtocol((step, nodes, prompt) -> {
                captured.set(prompt);
                return JSON.writeValueAsString(Map.of("decisions", List.of(JSON.readTree(raw).path("wrapperDecision"))));
            }, "MOCK", (step, nodes) -> { }, 16_000, RelationSearchProtocol.Templates.DEFAULT.withQuestionOwnership());
            ownerOnly.evaluate(query(WRAPPER));
            assertNotNull(captured.get());
            var child = AnalysisCheckpointSession.evidenceQuestion("NAVIGATE", "MOCK", List.of(WRAPPER.id()), captured.get());
            var detail = new LlmCallDetail();
            detail.setProvider("MOCK"); detail.setPrompt(child.prompt()); detail.setScores(Map.of());
            detail.setRawResponse(JSON.writeValueAsString(Map.of("decisions", List.of(JSON.readTree(raw).path("wrapperDecision")))));
            detail.setError("RELATION_UNRESOLVED: " + WRAPPER.id() + ": Incorrect replacement question");
            assertThrows(ResponseStatusException.class, () -> journal.adoptRelationEvidence(
                    parent.question(), child, AnalysisCheckpointSession.digest(raw), detail));
            assertEquals(1, journal.checkpoints().size());
        }
    }

    private static void assertDurableReplay(RecoveryCheckpointPersistenceProbe.Journal journal) {
        var calls = new AtomicInteger();
        try (var ignored = new AnalysisCheckpointSession(journal)) {
            var turns = new AtomicInteger();
            var interrupted = assertThrows(RelationSearchEngine.InterruptedSearchException.class,
                    () -> search(protocol(calls, true), () -> {
                        if (turns.incrementAndGet() == 2) throw new IllegalStateException("Stop before wrapper turn");
                    }, true));
            assertEquals(List.of(ROOT.id()), interrupted.partialResult().trace().stream().map(t -> t.targetId()).toList());
        }
        var afterRoot = journal.checkpoints();
        assertEquals(1, afterRoot.size(), "The wrapper must not be activated at the root turn");
        var parent = afterRoot.values().iterator().next();
        assertTrue(JSON.readTree(parent.detail().getRawResponse()).has("wrapperDecision"));
        assertEquals(1, journal.attempts(parent.question().key()));
        try (var ignored = new AnalysisCheckpointSession(journal)) {
            var resumed = search(protocol(calls, true), () -> { }, false);
            assertEquals(List.of(ROOT.id(), WRAPPER.id()), resumed.trace().stream().map(t -> t.targetId()).toList());
            assertEquals(1, resumed.unfinished().size());
            assertEquals("Which retention duration is required?", resumed.unfinished().getFirst().question());
            assertEquals(QuestionOwner.ARCHITECTURE, resumed.unfinished().getFirst().questionOwner());
        }
        assertEquals(1, calls.get());
        var adopted = journal.checkpoints().values().stream().filter(saved -> saved.question().nodes().equals(List.of(WRAPPER.id()))).findFirst().orElseThrow();
        assertEquals("CLARIFICATION", adopted.state());
        assertEquals(0, journal.attempts(adopted.question().key()));
        assertEquals(parent.question().key(), adopted.detail().getDerivedRelationEvidence().parentQuestionKey());
        assertEquals(AnalysisCheckpointSession.digest(parent.detail().getRawResponse()),
                adopted.detail().getDerivedRelationEvidence().parentResponseDigest());
    }

    private static RelationSearchProtocol protocol(AtomicInteger calls, boolean paired) {
        return protocol(calls, paired, "UNRESOLVED");
    }

    private static RelationSearchProtocol protocol(AtomicInteger calls, boolean paired, String wrapperOutcome) {
        var owned = RelationSearchProtocol.Templates.DEFAULT.withQuestionOwnership();
        var templates = paired ? owned.withConditionalRootNavigation() : owned;
        return new RelationSearchProtocol((step, nodes, prompt) -> {
            calls.incrementAndGet();
            var root = decision(ROOT.id(), "DESCEND", "");
            var wrapper = decision(WRAPPER.id(), wrapperOutcome,
                    "UNRESOLVED".equals(wrapperOutcome) ? "Which retention duration is required?" : "");
            root.put("questionOwner", null);
            wrapper.put("questionOwner", "UNRESOLVED".equals(wrapperOutcome) ? "ARCHITECTURE" : null);
            if (prompt.contains("\"conditionalWrapper\":")) return JSON.writeValueAsString(Map.of("rootDecision", root, "wrapperDecision", wrapper));
            return JSON.writeValueAsString(Map.of("decisions", List.of(nodes.equals(List.of(ROOT.id())) ? root : wrapper)));
        }, "MOCK", (step, nodes) -> { }, 16_000, templates);
    }

    private static com.taxonomy.dto.RelationSearchModel.Result search(RelationSearchProtocol protocol, Runnable checkpoint, boolean canStart) {
        return search(protocol, checkpoint, canStart, node -> node.equals(ROOT) ? List.of(WRAPPER) : List.of());
    }

    private static com.taxonomy.dto.RelationSearchModel.Result search(RelationSearchProtocol protocol, Runnable checkpoint,
            boolean canStart, com.taxonomy.dto.RelationSearchModel.Catalogue catalogue) {
        var root = query(ROOT);
        var engine = new RelationSearchEngine(catalogue, protocol::evaluateRecovering, checkpoint, new RelationSearchEngine.Observer() { }, true,
                16_000, protocol::decisionRequestCharacters, protocol.wrapperEvaluator(() -> canStart));
        return engine.search(ORIGINAL, List.of(new Intent(root.contribution(), root.type(), root.direction(), List.of(ROOT))),
                new Limits(5, 2, 3, 5));
    }

    private static ConditionalRootNavigation.Reply decode(Map<String, Object> reply) {
        return ConditionalRootNavigation.decode(JSON.valueToTree(reply), query(ROOT), query(WRAPPER),
                (query, raw) -> new RelationSearchProtocol(prompt -> raw).evaluate(query).getFirst());
    }

    private static void assertOwnedTargetSchema(tools.jackson.databind.JsonNode schema) {
        var variants = schema.path("anyOf");
        assertEquals(2, variants.size());
        variants.forEach(variant -> assertTrue(variant.path("required").toString().contains("questionOwner")));
        assertEquals(JSON.valueToTree(Map.of("type", "null")), variants.get(0).path("properties").path("questionOwner"));
        assertEquals(JSON.valueToTree(Map.of("type", "string", "enum", List.of("REQUIREMENT_AUTHOR", "ARCHITECTURE"))),
                variants.get(1).path("properties").path("questionOwner"));
    }

    private static Query query(Node candidate) {
        return new Query(ORIGINAL, new Contribution(SOURCE, "Store the required records", ORIGINAL, ""),
                "REQUIRES", Direction.OUTGOING, Phase.NAVIGATE, List.of(candidate), null);
    }

    private static Map<String, Object> decision(String target, String outcome, String question) {
        var fields = new java.util.LinkedHashMap<String, Object>();
        fields.put("targetId", target);
        fields.put("outcome", outcome);
        fields.put("contribution", "");
        fields.put("requirementQuote", "");
        fields.put("necessity", null);
        fields.put("condition", "");
        fields.put("alternativeGroup", "");
        fields.put("rationale", "Scoped review of the offered container.");
        fields.put("question", question);
        return fields;
    }
}
