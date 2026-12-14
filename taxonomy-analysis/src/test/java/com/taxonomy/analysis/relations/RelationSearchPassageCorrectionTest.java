package com.taxonomy.analysis.relations;

import com.taxonomy.analysis.recovery.AnalysisCheckpointSession;
import com.taxonomy.analysis.relations.RelationSearchProtocol.Templates;
import com.taxonomy.analysis.service.PromptTemplateService;
import com.taxonomy.dto.LlmCallDetail;
import com.taxonomy.dto.RelationSearchModel.Node;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class RelationSearchPassageCorrectionTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Node SOURCE = new Node("UA-1604", "UA", "Time recording", "Record working time", false);
    private static final String FIRST = "Die Lohnabrechnung selbst gehört ausdrücklich nicht zum Umfang des Projekts.";
    private static final String SECOND = "Beschäftigte dürfen ihre  Arbeitszeiten nur nach persönlicher Anmeldung erfassen.";
    private static final String ORIGINAL = FIRST + "\r\n\t" + SECOND;
    private static final Templates CURRENT = Templates.current(Map.of());
    private static final String BAD_QUOTE = explicit("\"requirementQuote\":\"original substring\"");
    private static final String SELECTED = explicit("\"passageId\":\"P2\"");

    @Test
    void retriesOnlyTheInvalidQuoteAndReplaysTheExactPassageWithoutAnyNewRequests() {
        var saved = new HashMap<String, AnalysisCheckpointSession.Checkpoint>();
        var journal = new AnalysisCheckpointSession.Store() {
            public AnalysisCheckpointSession.Checkpoint prepare(AnalysisCheckpointSession.Question q) {
                return saved.getOrDefault(q.key(), new AnalysisCheckpointSession.Checkpoint(q, "ATTEMPT", null));
            }
            public void finish(AnalysisCheckpointSession.Question q, String state, LlmCallDetail detail) {
                saved.put(q.key(), new AnalysisCheckpointSession.Checkpoint(q, state, detail));
            }
            public void checkActive() { }
        };
        var sent = new ArrayList<String>();
        for (int attempt = 0; attempt < 2; attempt++) {
            try (var session = new AnalysisCheckpointSession(journal)) {
                var result = assess(ORIGINAL, CURRENT, sent, BAD_QUOTE, SELECTED);
                assertTrue(result.failures().isEmpty(), result.failures()::toString);
                var part = result.accepted().getFirst().contributions().getFirst();
                assertEquals(SECOND, part.quote());
                assertEquals("nach Anmeldung", part.condition());
                assertNull(part.handoff());
            }
            assertEquals(2, sent.size());
        }
        assertFalse(input(sent.getFirst()).has("sourcePassages"));
        String retry = sent.getLast();
        assertTrue(RelationSearchProtocol.hasRelationPromptHeader(retry));
        assertEquals(ORIGINAL, input(retry).get("original").asString());
        assertEquals(SOURCE.description(), input(retry).at("/nodes/0/description").asString());
        assertEquals(JSON.valueToTree(Map.of("P1", FIRST, "P2", SECOND)), input(retry).get("sourcePassages"));
        assertTrue(input(retry).has("validationErrors"));
        assertFalse(retry.contains("original substring"));
        var schema = JSON.valueToTree(RelationSearchProtocol.completionOptions(retry, 1024).schema());
        var part = schema.at("/properties/selections/items/anyOf/0/properties/contributions/items");
        assertEquals(JSON.valueToTree(List.of("P1", "P2")), part.at("/properties/passageId/enum"));
        assertFalse(part.path("properties").has("requirementQuote"));
        assertFalse(part.path("properties").has("handoff"));
        assertThrows(IllegalArgumentException.class,
                () -> RelationSearchProtocol.completionOptions(retry.replace("\"P1\"", "\"P9\""), 1024));
    }

    @Test
    void missingForeignOrMixedEvidenceNeverDefaultsToAnyOriginalPassage() {
        for (String evidence : List.of("", "\"passageId\":\"P3\"", "\"passageId\":2", "\"passageId\":\"\"",
                "\"requirementQuote\":\"" + SECOND + "\"", "\"passageId\":\"P2\",\"quote\":\"" + SECOND + "\"")) {
            var sent = new ArrayList<String>();
            var result = assess(ORIGINAL, CURRENT, sent, BAD_QUOTE, explicit(evidence));
            assertEquals(2, sent.size());
            assertTrue(result.accepted().isEmpty(), evidence);
            assertTrue(result.failures().containsKey(SOURCE.id()), evidence);
        }
        var sent = new ArrayList<String>();
        assertTrue(assess(ORIGINAL, CURRENT, sent, SELECTED, SELECTED).accepted().isEmpty());
        assertFalse(input(sent.getLast()).has("sourcePassages"), "only a failed original quote can trigger this retry");
    }

    @Test
    void aRejectionNeedsNoPassageAndCreatesNoContribution() {
        var result = assess(ORIGINAL, CURRENT, new ArrayList<>(), BAD_QUOTE, """
                {"selections":[{"nodeId":"UA-1604","outcome":"REJECT","rationale":"Keine passende Funktion.",
                "question":"","questionOwner":null,"contributions":[]}]}
                """);
        assertTrue(result.failures().isEmpty());
        assertTrue(result.accepted().getFirst().contributions().isEmpty());
    }

    @Test
    void customPoliciesAndHistoricalSnapshotsStillRetryWithFreeQuotes() {
        var service = new RequirementRelationSearchService(null, null, null, null);
        ReflectionTestUtils.setField(service, "promptTemplates", new PromptTemplateService());
        var previous = CURRENT.withoutIndexedSourceCorrection();
        assertFalse(JSON.valueToTree(previous).has("indexedSourceCorrection"));
        assertEquals(CURRENT, JSON.treeToValue(JSON.valueToTree(CURRENT), Templates.class));
        assertNotEquals(service.recoveryPolicyFingerprint(CURRENT), service.recoveryPolicyFingerprint(previous));
        String oldHash = AnalysisCheckpointSession.digest(service.recoveryPolicyFingerprint(previous));
        assertEquals(previous, service.captureRelationTemplates(oldHash));
        for (var policy : List.of(previous, Templates.current(Map.of("relation-sources", "Custom instructions")))) {
            var sent = new ArrayList<String>();
            var result = assess(ORIGINAL, policy, sent, BAD_QUOTE, explicit("\"requirementQuote\":\"" + SECOND + "\""));
            assertTrue(result.failures().isEmpty());
            assertFalse(input(sent.getLast()).has("sourcePassages"));
        }
    }

    @Test
    void duplicatePassagesSingleChoicesAndOversizedDirectoriesUseTheOriginalContract() {
        for (String original : List.of(FIRST + "\n" + FIRST, "x".repeat(150), "界".repeat(3100) + "\n" + SECOND)) {
            var sent = new ArrayList<String>();
            var result = assess(original, CURRENT, sent, BAD_QUOTE, BAD_QUOTE);
            assertEquals(2, sent.size());
            assertFalse(input(sent.getLast()).has("sourcePassages"));
            assertEquals(original, input(sent.getLast()).get("original").asString());
            assertTrue(result.accepted().isEmpty());
        }
    }

    private static RelationSearchProtocol.SourceBatch assess(String original, Templates policy, List<String> sent,
                                                             String first, String retry) {
        return new RelationSearchProtocol((step, ids, prompt) -> {
            sent.add(prompt);
            return sent.size() == 1 ? first : retry;
        }, "fixture", (step, ids) -> {}, 16_000, policy).contributionsRecovering(original, List.of(SOURCE));
    }

    private static JsonNode input(String prompt) {
        return JSON.readTree(prompt.substring(prompt.lastIndexOf("INPUT\n") + 6));
    }

    private static String explicit(String evidence) {
        return """
                {"selections":[{"nodeId":"UA-1604","outcome":"EXPLICIT","rationale":"Erfassung ist gefordert.",
                "question":"","questionOwner":null,"contributions":[{"text":"Arbeitszeit erfassen","condition":"nach Anmeldung"%s}]}]}
                """.formatted(evidence.isEmpty() ? "" : "," + evidence);
    }
}
