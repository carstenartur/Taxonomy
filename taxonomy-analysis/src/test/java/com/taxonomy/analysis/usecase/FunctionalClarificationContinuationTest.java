package com.taxonomy.analysis.usecase;

import com.taxonomy.analysis.recovery.AnalysisCheckpointSession;
import com.taxonomy.analysis.service.AiPromptBudgetPolicy;
import com.taxonomy.analysis.service.LlmProvider;
import com.taxonomy.analysis.service.LlmService;
import com.taxonomy.dto.AnalysisLanguage;
import com.taxonomy.dto.AnalysisResult;
import com.taxonomy.dto.FunctionalDesign;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.reformulation.Statement.SourceSpan;
import com.taxonomy.workspace.service.WorkspaceContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class FunctionalClarificationContinuationTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String SOURCE = "Title.\nPrepare evidence.\nRead evidence.\nCompare evidence.\nRetain evidence.\nDisplay evidence.\nAssumption.\nPreserve scope.";

    @Test
    void savedMixedPacketClarificationsDoNotSpendTheNextContinuation() {
        var llm = mock(LlmService.class);
        when(llm.getActiveProviderId()).thenReturn(LlmProvider.CUSTOM_OPENAI.id());
        var calls = new AtomicInteger();
        when(llm.callLlmRaw(anyString(), any())).thenAnswer(call -> {
            calls.incrementAndGet();
            return mixedReply(call.getArgument(0));
        });
        var service = new FunctionalDesignAnalysis(llm, mock(AiPromptBudgetPolicy.class));
        var command = command(SOURCE);
        var initial = new AnalysisResult();
        service.complete(command, initial);
        assertThat(calls.get()).isEqualTo(2);
        var original = initial.getFunctionalDesign();
        assertThat(original.steps()).hasSize(6);
        assertThat(original.unassessedSources()).extracting(span -> span.exactText())
                .containsExactly("Title.", "Assumption.");
        assertThat(original.status()).isEqualTo(FunctionalDesign.Status.PARTIAL);
        assertThat(original.fullyAssessed(SOURCE)).isFalse();
        assertThat(original.clarifications()).extracting(FunctionalDesign.Clarification::source)
                .containsExactlyElementsOf(original.unassessedSources());

        var resumed = JSON.readValue(JSON.writeValueAsBytes(initial), AnalysisResult.class);
        int before = calls.get();
        service.complete(command, resumed);

        assertThat(calls.get() - before).as("Saved human clarifications do not use the next provider-call envelope").isZero();
        assertThat(resumed.getFunctionalDesign()).isEqualTo(original);
    }

    @Test
    void questionOnlyPassageRemainsOpenWithoutRepeatingAcceptedClarification() {
        var fixture = new Fixture("Title.");
        var initial = fixture.complete(null);
        assertThat(initial.steps()).isEmpty();
        assertThat(initial.status()).isEqualTo(FunctionalDesign.Status.PARTIAL);
        assertThat(initial.fullyAssessed(fixture.source)).isFalse();
        assertThat(initial.unassessedSources()).containsExactlyElementsOf(FunctionalDesign.passages(fixture.source, Locale.ENGLISH));
        assertThat(fixture.complete(initial)).isEqualTo(initial);
        assertThat(fixture.prompts).hasSize(1);
    }

    @Test
    void mixedClarificationAndTechnicallyUnassessedPassagesOnlyRetryTheUnassessedSource() {
        var fixture = new Fixture("Title.\nPrepare evidence.");
        doAnswer(call -> {
            String prompt = call.getArgument(0); fixture.prompts.add(prompt);
            return fixture.prompts.size() == 1
                    ? "{\"steps\":[],\"transfers\":[],\"gaps\":[{\"passage\":1,\"question\":\"Which details define this title?\"}]}"
                    : mixedReply(prompt);
        }).when(fixture.llm).callLlmRaw(anyString(), any());
        var initial = fixture.complete(null);
        assertThat(initial.unassessedSources()).hasSize(2);
        assertThat(initial.clarifications()).hasSize(1);
        var resumed = fixture.complete(initial);
        assertThat(fixture.prompts).hasSize(2);
        assertThat(packet(fixture.prompts.getLast()).path("passages").propertyNames()).containsExactly("2");
        assertThat(resumed.steps()).singleElement().satisfies(step -> assertThat(step.source().exactText()).isEqualTo("Prepare evidence."));
        assertThat(resumed.clarifications()).isEqualTo(initial.clarifications());
        assertThat(resumed.unassessedSources()).containsExactly(initial.unassessedSources().getFirst());
        assertThat(resumed.status()).isEqualTo(FunctionalDesign.Status.PARTIAL);
    }

    @Test
    void legacyJsonWithoutTypedEvidenceConservativelyRetriesOpenPassages() {
        var fixture = new Fixture(SOURCE);
        var initial = fixture.complete(null);
        var json = (tools.jackson.databind.node.ObjectNode) JSON.valueToTree(initial);
        json.remove("clarifications");
        var historical = JSON.treeToValue(json, FunctionalDesign.class);
        assertThat(historical.clarifications()).isEmpty();
        assertThat(JSON.valueToTree(historical).has("clarifications")).isFalse();
        fixture.complete(historical);
        assertThat(fixture.prompts).hasSize(4);
        assertThat(packet(fixture.prompts.get(2)).path("passages").propertyNames()).containsExactly("1");
        assertThat(packet(fixture.prompts.get(3)).path("passages").propertyNames()).containsExactly("7");
    }

    @Test
    void malformedEnvelopeCannotAuthorizeSkippingAnOtherwiseValidQuestion() {
        var fixture = new Fixture("Title.");
        doAnswer(call -> {
            fixture.prompts.add(call.getArgument(0));
            return "{\"steps\":{},\"transfers\":[],\"gaps\":[{\"passage\":1,\"question\":\"Who reviews the title?\"}]}";
        }).when(fixture.llm).callLlmRaw(anyString(), any());
        var initial = fixture.complete(null);
        assertThat(initial.clarifications()).isEmpty();
        fixture.complete(initial);
        assertThat(fixture.prompts).hasSize(2);
    }

    @Test
    void changedSourceAndNonmatchingPassageCannotBorrowClarificationPermission() {
        var fixture = new Fixture("Title.");
        var initial = fixture.complete(null);
        var changed = new Fixture("Different title.");
        assertThat(initial.matches(changed.source)).isFalse();
        changed.complete(initial);
        assertThat(changed.prompts).hasSize(1);
        var fragment = new FunctionalDesign(initial.sourceSha256(), initial.status(), initial.steps(), initial.transfers(),
                initial.gaps(), initial.unassessedSources(), List.of(new FunctionalDesign.Clarification(
                        new SourceSpan(0, 2, "Ti"), "Who reviews this fragment?")));
        assertThat(fragment.matches(fixture.source)).isTrue();
        fixture.complete(fragment);
        assertThat(fixture.prompts).hasSize(2);
        var foreign = new FunctionalDesign(initial.sourceSha256(), initial.status(), initial.steps(), initial.transfers(),
                initial.gaps(), initial.unassessedSources(), List.of(new FunctionalDesign.Clarification(
                        new SourceSpan(0, 6, "Other."), "Who reviews this other source?")));
        assertThat(foreign.matches(fixture.source)).isFalse();
        fixture.complete(foreign);
        assertThat(fixture.prompts).hasSize(3);
    }

    @Test
    void retentionCannotSilentlyDropAcceptedClarificationEvidence() {
        var fixture = new Fixture(SOURCE);
        var initial = fixture.complete(null);
        var older = new FunctionalDesign(initial.sourceSha256(), initial.status(), initial.steps(), initial.transfers(),
                initial.gaps(), initial.unassessedSources());
        assertThat(initial.retains(older)).isTrue();
        assertThat(older.retains(initial)).isFalse();
        assertThatThrownBy(() -> new FunctionalDesign.Clarification(initial.unassessedSources().getFirst(), " "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new FunctionalDesign.Clarification(initial.unassessedSources().getFirst(), "?".repeat(801)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void committedRetrySurvivesACrashAfterSupersedingReadyButBeforeSavingTheDesign() {
        String source = "A clerk prepares and archives the invoice.";
        // The missing transfers array fails envelope validation, but S1 already covers the entire source.
        var saved = FunctionalDesignAnalysis.propose(source, Locale.ENGLISH, null, prompt -> """
                {"steps":[{"id":"S1","passage":1,"actor":"A clerk","role":"","action":"Prepare","object":"the invoice",
                "inputState":"","outputState":"Prepared","condition":"","kind":"FUNCTION"}],"gaps":[]}
                """);
        assertThat(saved.fullyAssessed(source)).isTrue();
        assertThat(saved.clarifications()).isEmpty();
        String retry = """
                {"steps":[{"id":"S2","passage":1,"actor":"A clerk","role":"","action":"Archive","object":"the invoice",
                "inputState":"Prepared","outputState":"Archived","condition":"","kind":"FUNCTION"}],
                "transfers":[{"fromStep":"S1","toStep":"S2","object":"the invoice","state":"Prepared",
                "firstPassage":1,"passage":1,"reference":""}],"gaps":[]}
                """;
        var store = mock(AnalysisCheckpointSession.Store.class);
        when(store.previousFunctionalDesign()).thenReturn(saved);
        when(store.pendingFunctionalPackets()).thenReturn(List.of());
        when(store.functionalAnswers()).thenReturn(List.of(new AnalysisCheckpointSession.FunctionalAnswer(
                FunctionalDesign.passages(source, Locale.ENGLISH), retry, false)));
        var llm = mock(LlmService.class);
        var budget = mock(AiPromptBudgetPolicy.class);
        var service = new FunctionalDesignAnalysis(llm, budget);
        try (var session = new AnalysisCheckpointSession(store)) {
            var result = new AnalysisResult();
            service.completeBound(command(source), result);
            var recovered = result.getFunctionalDesign();
            assertThat(recovered.retains(saved)).isTrue();
            assertThat(recovered.steps()).extracting(FunctionalDesign.Step::id).containsExactly("S1", "S2");
            assertThat(recovered.transfers()).singleElement().satisfies(link -> assertThat(link.connects(
                    recovered.steps().getFirst(), recovered.steps().getLast())).isTrue());
            assertThat(AnalysisCheckpointSession.previousFunctionalDesign()).isEqualTo(recovered);
            service.complete(command(source), result);
            assertThat(result.getFunctionalDesign()).isEqualTo(recovered);
        }
        verifyNoInteractions(llm, budget);
        verify(store, never()).prepare(any());
    }

    @Test
    void partialDesignWithoutClarificationsReplaysTheCommittedPacketBeforeScheduling() {
        String source = "Prepare the invoice.\nArchive the invoice.";
        var stored = FunctionalDesignAnalysis.propose(source, Locale.ENGLISH, null, prompt -> """
                {"steps":[{"id":"S1","passage":1,"actor":"","role":"","action":"Prepare","object":"the invoice",
                "inputState":"","outputState":"Prepared","condition":"","kind":"FUNCTION"}],"transfers":[],"gaps":[]}
                """);
        assertThat(stored.clarifications()).isEmpty();
        assertThat(stored.unassessedSources()).hasSize(1);
        var store = mock(AnalysisCheckpointSession.Store.class);
        when(store.previousFunctionalDesign()).thenReturn(stored);
        when(store.functionalAnswers()).thenReturn(List.of(new AnalysisCheckpointSession.FunctionalAnswer(
                stored.unassessedSources(), """
                {"steps":[{"id":"S2","passage":2,"actor":"","role":"","action":"Archive","object":"the invoice",
                "inputState":"Prepared","outputState":"Archived","condition":"","kind":"FUNCTION"}],"transfers":[],"gaps":[]}
                """, false)));
        var fixture = new Fixture(source);
        try (var session = new AnalysisCheckpointSession(store)) {
            var recovered = fixture.complete(null);
            assertThat(recovered.retains(stored)).isTrue();
            assertThat(recovered.fullyAssessed(source)).isTrue();
            assertThat(recovered.steps()).extracting(FunctionalDesign.Step::id).containsExactly("S1", "S2");
            assertThat(recovered.gaps()).isEmpty();
        }
        assertThat(fixture.prompts).isEmpty();
        verify(store, never()).prepare(any());
    }

    @Test
    void fullyAssessedRetryCannotEraseSavedTechnicalFailure() {
        assertMalformedCommittedReplyRemainsPartial(true, "not-json");
    }

    @Test
    void malformedCommittedReplyBeforeSavingTheDesignRemainsPartial() {
        assertMalformedCommittedReplyRemainsPartial(false, "not-json");
    }

    @Test
    void validJsonWithoutAFunctionalEnvelopeCannotEraseSavedTechnicalFailure() {
        assertMalformedCommittedReplyRemainsPartial(true, "[]");
    }

    private static void assertMalformedCommittedReplyRemainsPartial(boolean savedFailure, String reply) {
        String source = "A clerk prepares and archives the invoice.";
        String technicalGap = "Functional analysis unavailable for passage 1–1";
        var spans = FunctionalDesign.passages(source, Locale.ENGLISH);
        var first = new FunctionalDesign.Step("S1", "A clerk", "", "Prepare", "the invoice", "", "Prepared", "",
                com.taxonomy.dto.RequirementDuty.Kind.FUNCTION, spans.getFirst(),
                new FunctionalDesign.Derivation(FunctionalDesign.Origin.MODEL));
        var saved = new FunctionalDesign(StableIdentityHash.sha256(source), savedFailure
                ? FunctionalDesign.Status.PARTIAL : FunctionalDesign.Status.PROPOSED,
                List.of(first), List.of(), savedFailure ? List.of(technicalGap) : List.of(), List.of());
        assertThat(saved.fullyAssessed(source)).isTrue();
        var store = mock(AnalysisCheckpointSession.Store.class);
        when(store.previousFunctionalDesign()).thenReturn(saved);
        when(store.pendingFunctionalPackets()).thenReturn(List.of());
        when(store.functionalAnswers()).thenReturn(List.of(new AnalysisCheckpointSession.FunctionalAnswer(spans, reply, true)));
        var llm = mock(LlmService.class);
        var budget = mock(AiPromptBudgetPolicy.class);
        var service = new FunctionalDesignAnalysis(llm, budget);
        try (var session = new AnalysisCheckpointSession(store)) {
            var result = new AnalysisResult();
            service.completeBound(command(source), result);
            var recovered = result.getFunctionalDesign();
            assertThat(recovered.status()).isEqualTo(FunctionalDesign.Status.PARTIAL);
            assertThat(recovered.gaps()).contains(technicalGap);
            assertThat(recovered.retains(saved)).isTrue();
            assertThat(recovered.fullyAssessed(source)).isTrue();
            service.complete(command(source), result);
            assertThat(result.getFunctionalDesign()).isEqualTo(recovered);
        }
        verifyNoInteractions(llm, budget);
        verify(store, never()).prepare(any());
    }

    @Test
    void partialDesignKeepsItsTechnicalFailureWhenTheCommittedReplyCannotBeParsed() {
        String source = "A clerk prepares the invoice.\nA clerk archives the invoice.";
        String technicalGap = "Functional analysis unavailable for passage 2–2";
        var spans = FunctionalDesign.passages(source, Locale.ENGLISH);
        var first = new FunctionalDesign.Step("S1", "A clerk", "", "Prepare", "the invoice", "", "Prepared", "",
                com.taxonomy.dto.RequirementDuty.Kind.FUNCTION, spans.getFirst(),
                new FunctionalDesign.Derivation(FunctionalDesign.Origin.MODEL));
        var saved = new FunctionalDesign(StableIdentityHash.sha256(source), FunctionalDesign.Status.PARTIAL,
                List.of(first), List.of(), List.of(technicalGap), List.of(spans.getLast()));
        var store = mock(AnalysisCheckpointSession.Store.class);
        when(store.previousFunctionalDesign()).thenReturn(saved);
        when(store.functionalAnswers()).thenReturn(List.of(new AnalysisCheckpointSession.FunctionalAnswer(
                List.of(spans.getLast()), "not-json", true)));
        var llm = mock(LlmService.class);
        var budget = mock(AiPromptBudgetPolicy.class);
        try (var session = new AnalysisCheckpointSession(store)) {
            var result = new AnalysisResult();
            new FunctionalDesignAnalysis(llm, budget).complete(command(source), result);
            var recovered = result.getFunctionalDesign();
            assertThat(recovered.status()).isEqualTo(FunctionalDesign.Status.PARTIAL);
            assertThat(recovered.gaps()).contains(technicalGap);
            assertThat(recovered.unassessedSources()).isEqualTo(saved.unassessedSources());
            assertThat(recovered.retains(saved)).isTrue();
        }
        verify(llm).isMockMode();
        verifyNoMoreInteractions(llm);
        verifyNoInteractions(budget);
        verify(store, never()).prepare(any());
    }

    @Test
    void authorizedReadyRetryClosesReplayedTechnicalFailureInTheSameCompletion() {
        String source = "A clerk prepares and archives the invoice.";
        var spans = FunctionalDesign.passages(source, Locale.ENGLISH);
        var first = new FunctionalDesign.Step("S1", "A clerk", "", "Prepare", "the invoice", "", "Prepared", "",
                com.taxonomy.dto.RequirementDuty.Kind.FUNCTION, spans.getFirst(),
                new FunctionalDesign.Derivation(FunctionalDesign.Origin.MODEL));
        var saved = new FunctionalDesign(StableIdentityHash.sha256(source), FunctionalDesign.Status.PARTIAL,
                List.of(first), List.of(), List.of("Functional analysis unavailable for passage 1–1"), List.of());
        var store = mock(AnalysisCheckpointSession.Store.class);
        when(store.previousFunctionalDesign()).thenReturn(saved);
        when(store.pendingFunctionalPackets()).thenReturn(List.of(spans));
        when(store.functionalAnswers()).thenReturn(List.of(new AnalysisCheckpointSession.FunctionalAnswer(spans, "not-json", true)));
        when(store.prepare(any())).thenAnswer(call -> new AnalysisCheckpointSession.Checkpoint(call.getArgument(0), "ATTEMPT", null));
        var llm = mock(LlmService.class);
        when(llm.getActiveProviderId()).thenReturn(LlmProvider.CUSTOM_OPENAI.id());
        when(llm.callLlmRaw(anyString(), any())).thenReturn("""
                {"steps":[{"id":"S2","passage":1,"actor":"A clerk","role":"","action":"Archive","object":"the invoice",
                "inputState":"Prepared","outputState":"Archived","condition":"","kind":"FUNCTION"}],
                "transfers":[{"fromStep":"S1","toStep":"S2","object":"the invoice","state":"Prepared",
                "firstPassage":1,"passage":1,"reference":""}],"gaps":[]}
                """);
        var budget = mock(AiPromptBudgetPolicy.class);
        try (var session = new AnalysisCheckpointSession(store)) {
            var result = new AnalysisResult();
            new FunctionalDesignAnalysis(llm, budget).complete(command(source), result);
            var recovered = result.getFunctionalDesign();
            assertThat(recovered.status()).isEqualTo(FunctionalDesign.Status.PROPOSED);
            assertThat(recovered.gaps()).isEmpty();
            assertThat(recovered.retains(saved)).isTrue();
            assertThat(recovered.steps()).extracting(FunctionalDesign.Step::id).containsExactly("S1", "S2");
            assertThat(recovered.transfers()).hasSize(1);
        }
        verify(llm, times(1)).callLlmRaw(anyString(), any());
        verify(budget, times(1)).requireWithinBudget(anyString(), anyString());
        verify(store, times(1)).prepare(any());
        verify(store, times(1)).finish(any(), eq("SUCCESS"), any());
    }

    @Test
    void replayKeepsDuplicateIdsAmbiguousAndCannotReviveTheirRejectedTransfer() {
        String source = "A clerk sends the map and an editor receives the map.\nTitle.";
        String reply = """
                {"steps":[
                  {"id":"S1","passage":1,"actor":"A clerk","role":"sender","action":"Send the map","object":"the map","inputState":"Ready","outputState":"Delivered","condition":"","kind":"FUNCTION"},
                  {"id":"S2","passage":1,"actor":"an editor","role":"recipient","action":"Receive the map","object":"the map","inputState":"Delivered","outputState":"Read","condition":"","kind":"FUNCTION"},
                  {"id":"S1","passage":1,"actor":"A clerk","role":"sender","action":"Send the map","object":"the map","inputState":"Ready","outputState":"Delivered","condition":"","kind":"FUNCTION"}],
                 "transfers":[{"fromStep":"S1","toStep":"S2","object":"the map","state":"Delivered","firstPassage":1,"passage":1,"reference":""}],
                 "gaps":[{"passage":2,"question":"Which details define this title?"}]}
                """;
        var original = FunctionalDesignAnalysis.propose(source, Locale.ENGLISH, null, prompt -> reply);
        assertThat(original.steps()).hasSize(2);
        assertThat(original.transfers()).isEmpty();
        assertThat(original.clarifications()).hasSize(1);
        var store = new com.taxonomy.analysis.recovery.AnalysisCheckpointSession.Store() {
            public com.taxonomy.analysis.recovery.AnalysisCheckpointSession.Checkpoint prepare(
                    com.taxonomy.analysis.recovery.AnalysisCheckpointSession.Question question) {
                throw new AssertionError("Reconstruction must not dispatch another question");
            }
            public void finish(com.taxonomy.analysis.recovery.AnalysisCheckpointSession.Question question, String state,
                    com.taxonomy.dto.LlmCallDetail detail) { throw new AssertionError("Only saved evidence is replayed"); }
            public void checkActive() { }
            public FunctionalDesign previousFunctionalDesign() { return original; }
            public List<com.taxonomy.analysis.recovery.AnalysisCheckpointSession.FunctionalAnswer> functionalAnswers() {
                return List.of(new com.taxonomy.analysis.recovery.AnalysisCheckpointSession.FunctionalAnswer(
                        FunctionalDesign.passages(source, Locale.ENGLISH), reply, false));
            }
        };
        var llm = mock(LlmService.class);
        try (var session = new com.taxonomy.analysis.recovery.AnalysisCheckpointSession(store)) {
            var result = new AnalysisResult();
            new FunctionalDesignAnalysis(llm, mock(AiPromptBudgetPolicy.class)).complete(command(source), result);
            assertThat(result.getFunctionalDesign()).isEqualTo(original);
        }
        verify(llm).isMockMode();
        verifyNoMoreInteractions(llm);
    }

    private static final class Fixture {
        final String source;
        final List<String> prompts = new ArrayList<>();
        final LlmService llm = mock(LlmService.class);
        final FunctionalDesignAnalysis service = new FunctionalDesignAnalysis(llm, mock(AiPromptBudgetPolicy.class));
        Fixture(String source) {
            this.source = source;
            when(llm.getActiveProviderId()).thenReturn(LlmProvider.CUSTOM_OPENAI.id());
            when(llm.callLlmRaw(anyString(), any())).thenAnswer(call -> {
                String prompt = call.getArgument(0); prompts.add(prompt); return mixedReply(prompt);
            });
        }
        FunctionalDesign complete(FunctionalDesign previous) {
            var result = new AnalysisResult(); result.setFunctionalDesign(previous);
            service.complete(command(source), result);
            assertThat(result.getFunctionalDesign().sourceSha256()).isEqualTo(StableIdentityHash.sha256(source));
            return result.getFunctionalDesign();
        }
    }

    private static tools.jackson.databind.JsonNode packet(String prompt) {
        return JSON.readTree(prompt.split("\nINPUT\n", 2)[1]);
    }

    private static AnalyzeRequirementCommand command(String source) {
        return new AnalyzeRequirementCommand(source, true, 20, "CUSTOM_OPENAI", "editor",
                new WorkspaceContext("editor", "review", "draft"))
                .withAnalysisLanguage(AnalysisLanguage.ENGLISH);
    }

    private static String mixedReply(String prompt) {
        var packet = packet(prompt);
        int next = Integer.parseInt(packet.path("nextStepId").asText().substring(1));
        var steps = new ArrayList<Map<String, Object>>();
        var gaps = new ArrayList<Map<String, Object>>();
        for (String key : packet.path("passages").propertyNames()) {
            int passage = Integer.parseInt(key);
            if (passage == 1 || passage == 7) {
                gaps.add(Map.of("passage", passage, "question", passage == 1
                        ? "Which details define this title?" : "Which assumptions have been reviewed?"));
            } else {
                steps.add(Map.of("id", "S" + next++, "passage", passage, "actor", "", "role", "",
                        "object", "", "condition", "", "inputState", "", "outputState", "",
                        "action", packet.path("passages").path(key).asText(), "kind", "CONSTRAINT"));
            }
        }
        return JSON.writeValueAsString(Map.of("steps", steps, "transfers", List.of(), "gaps", gaps));
    }
}
