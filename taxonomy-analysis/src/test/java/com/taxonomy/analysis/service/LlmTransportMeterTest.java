package com.taxonomy.analysis.service;

import com.taxonomy.analysis.reformulation.NodeReformulationService;
import com.taxonomy.reformulation.NodeSynthesisInput;
import com.taxonomy.reformulation.ReformulationBaseline;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.ExpectedCount;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class LlmTransportMeterTest {
    private static final String URL = "https://meter.invalid/v1/chat/completions";
    private static final String PROMPT = "PRIVATE_REQUIREMENT";
    private static final String KEY = "fixture-secret";
    private static final String USAGE = "\"usage\":{\"prompt_tokens\":42,\"completion_tokens\":15,\"total_tokens\":57,"
            + "\"prompt_tokens_details\":{\"cached_tokens\":20},\"completion_tokens_details\":{\"reasoning_tokens\":5}}";
    private final ObjectMapper json = new ObjectMapper();

    @Test void continuationCeilingCountsEveryRetryAndRetainsTheLastReturnedAnswer() {
        var http = new RestTemplate(); var server = MockRestServiceServer.bindTo(http).build();
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        server.expect(requestTo(URL)).andRespond(withSuccess("{\"answer\":\"retained\"}", MediaType.APPLICATION_JSON));
        var events = new ArrayList<LlmTransportMeter.Observation>();
        try (var limit = LlmTransportMeter.limitInferenceCalls(2); var observed = LlmTransportMeter.open(events::add)) {
            assertThat(gateway(http, null).sendHttpRequest(PROMPT, KEY)).isEqualTo("{\"answer\":\"retained\"}");
            assertThatThrownBy(() -> gateway(http, null).sendHttpRequest("next question", KEY))
                    .isInstanceOfSatisfying(AnalysisStoppedException.class, stop ->
                            assertThat(stop.reason()).isEqualTo(AnalysisStoppedException.Reason.CALL_BUDGET));
        }
        assertThat(events).hasSize(2);
        assertThat(events.getLast().outcome()).isEqualTo(LlmTransportMeter.Outcome.RESPONSE);
        server.verify();
    }

    @Test void exhaustedAllowanceReleasesUnsentFunctionalQuestionBeforeProviderAdmission() {
        var http = new RestTemplate(); var server = MockRestServiceServer.bindTo(http).build();
        var quotas = mock(ProviderRateQuotas.class);
        var gateway = gateway(http, null); gateway.configureProviderQuotas(quotas);
        var journal = mock(LlmTransportMeter.Journal.class);
        var released = new ArrayList<String>();
        var store = new com.taxonomy.analysis.recovery.AnalysisCheckpointSession.Store() {
            public com.taxonomy.analysis.recovery.AnalysisCheckpointSession.Checkpoint prepare(
                    com.taxonomy.analysis.recovery.AnalysisCheckpointSession.Question question) {
                return new com.taxonomy.analysis.recovery.AnalysisCheckpointSession.Checkpoint(question, "ATTEMPT", null);
            }
            public void finish(com.taxonomy.analysis.recovery.AnalysisCheckpointSession.Question question,
                    String state, com.taxonomy.dto.LlmCallDetail detail) { throw new AssertionError("No response was sent"); }
            public void releaseUnsent(com.taxonomy.analysis.recovery.AnalysisCheckpointSession.Question question,
                    com.taxonomy.dto.LlmCallDetail detail, boolean debited) {
                assertThat(question.key()).startsWith("F"); assertThat(debited).isFalse(); released.add(detail.getError());
            }
            public void checkActive() { }
        };
        try (var session = new com.taxonomy.analysis.recovery.AnalysisCheckpointSession(store);
             var limit = LlmTransportMeter.limitInferenceCalls(0); var recorded = LlmTransportMeter.openJournal(journal)) {
            assertThatThrownBy(() -> com.taxonomy.analysis.recovery.AnalysisCheckpointSession.evaluateEvidence(
                    "FUNCTIONAL_DESIGN", "CUSTOM_OPENAI", List.of(), PROMPT, () -> {
                        var detail = new com.taxonomy.dto.LlmCallDetail();
                        detail.setRawResponse(gateway.sendHttpRequest(PROMPT, KEY)); return detail;
                    })).isInstanceOf(AnalysisStoppedException.class);
        }
        assertThat(released).containsExactly("CALL_BUDGET");
        verify(quotas).requiredBudget(any()); verifyNoMoreInteractions(quotas);
        verifyNoInteractions(journal); server.verify();
    }

    @Test void capturedWorkersShareOneAllowanceInsteadOfReceivingEachTheirOwnCopy() throws Exception {
        var http = new RestTemplate(); var server = MockRestServiceServer.bindTo(http).build();
        server.expect(requestTo(URL)).andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
        try (var limit = LlmTransportMeter.limitInferenceCalls(1); var workers = Executors.newFixedThreadPool(2)) {
            var attempt = LlmTransportMeter.capture(() -> {
                try { gateway(http, null).sendHttpRequest(PROMPT, KEY); return true; }
                catch (AnalysisStoppedException stop) {
                    assertThat(stop.reason()).isEqualTo(AnalysisStoppedException.Reason.CALL_BUDGET); return false;
                }
            });
            var first = workers.submit(attempt::get); var second = workers.submit(attempt::get);
            assertThat(List.of(first.get(), second.get())).containsExactlyInAnyOrder(true, false);
        }
        server.verify();
    }

    @Test void replayAndTokenCountingDoNotConsumeInferenceAllowance() {
        var http = new RestTemplate(); var server = MockRestServiceServer.bindTo(http).build();
        var replay = mock(LlmRecordReplayService.class);
        when(replay.isReplayMode()).thenReturn(true); when(replay.replay(PROMPT)).thenReturn(Optional.of("{}"));
        try (var limit = LlmTransportMeter.limitInferenceCalls(0)) {
            assertThat(gateway(http, replay).sendHttpRequest(PROMPT, KEY)).isEqualTo("{}");
            assertThat(LlmTransportMeter.exchangeCount(null, "OPENAI", 0, json,
                    () -> org.springframework.http.ResponseEntity.ok("{\"input_tokens\":10}"))).isNotNull();
            assertThatThrownBy(() -> gateway(http, null).sendHttpRequest(PROMPT, KEY)).isInstanceOf(AnalysisStoppedException.class);
        }
        server.verify();
    }

    @Test void journalFailureBeforeSendDoesNotSpendTheOnlyInferenceSlot() {
        var http = new RestTemplate(); var server = MockRestServiceServer.bindTo(http).build();
        server.expect(requestTo(URL)).andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
        var journal = mock(LlmTransportMeter.Journal.class);
        doThrow(new IllegalStateException("fixture unavailable")).when(journal).started(any());
        try (var limit = LlmTransportMeter.limitInferenceCalls(1)) {
            try (var recorded = LlmTransportMeter.openJournal(journal)) {
                assertThatThrownBy(() -> gateway(http, null).sendHttpRequest(PROMPT, KEY))
                        .isInstanceOf(LlmTransportMeter.JournalStartException.class);
            }
            assertThat(gateway(http, null).sendHttpRequest(PROMPT, KEY)).isEqualTo("{}");
        }
        server.verify();
    }

    @Test void recordsEveryHttpRetryRatherThanOneLogicalGatewayCall() {
        var http = new RestTemplate(); var server = MockRestServiceServer.bindTo(http).build();
        server.expect(requestTo(URL)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        server.expect(requestTo(URL)).andRespond(withSuccess("{" + USAGE + "}", MediaType.APPLICATION_JSON));
        var events = new ArrayList<LlmTransportMeter.Observation>();
        try (var ignored = LlmTransportMeter.open(events::add)) { gateway(http, null).sendHttpRequest(PROMPT, KEY); }
        server.verify();
        assertThat(events).as("Both actual HTTP attempts, including the failed attempt").hasSize(2);
        assertThat(events.get(0).outcome()).isEqualTo(LlmTransportMeter.Outcome.HTTP_ERROR);
        assertThat(events.get(0).statusCode()).isEqualTo(503);
        assertThat(events.get(0).retryIndex()).isZero();
        assertThat(events.get(1).retryIndex()).isEqualTo(1);
        assertThat(events.get(0).invocationId()).isEqualTo(events.get(1).invocationId());
        var usage = events.get(1).usage();
        assertThat(usage.inputTokens()).isEqualTo(42L); assertThat(usage.outputTokens()).isEqualTo(15L);
        assertThat(usage.totalTokens()).isEqualTo(57L); assertThat(usage.cachedInputTokens()).isEqualTo(20L);
        assertThat(usage.reasoningTokens()).isEqualTo(5L); assertThat(usage.invalid()).isFalse();
        assertThat(events).allSatisfy(e -> { assertThat(e.durationMillis()).isNotNegative();
            assertThat(e.toString()).doesNotContain(PROMPT, KEY, URL); });
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2})
    void recordsGeminiRateLimitWithoutTurningItIntoSuccess(int maxRetries) {
        var http = new RestTemplate(); var server = MockRestServiceServer.bindTo(http).build();
        server.expect(ExpectedCount.times(maxRetries + 1), requestTo(URL + "?key=" + KEY))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS).header("Retry-After", "0"));
        var config = mock(LlmProviderConfig.class); when(config.getGeminiUrl()).thenReturn(URL + "?key=");
        AnalysisRuntimeSettings settings = (key, fallback) ->
                "llm.retry.max".equals(key) ? maxRetries : fallback;
        var gateway = new GeminiGateway(config, http, json, new LlmResponseParser(json), settings, null, null);
        var events = new ArrayList<LlmTransportMeter.Observation>();
        try (var ignored = LlmTransportMeter.open(events::add)) {
            assertThatThrownBy(() -> gateway.sendHttpRequest(PROMPT, KEY)).isInstanceOf(LlmRateLimitException.class);
        }
        server.verify();
        assertThat(events).as("Every physical 429 attempt is counted, including exhausted retries")
                .hasSize(maxRetries + 1);
        for (int attempt = 0; attempt < events.size(); attempt++) {
            var event = events.get(attempt);
            assertThat(event.retryIndex()).isEqualTo(attempt);
            assertThat(event.invocationId()).isEqualTo(events.getFirst().invocationId());
            assertThat(event.statusCode()).isEqualTo(429);
            assertThat(event.outcome()).isEqualTo(LlmTransportMeter.Outcome.HTTP_ERROR);
            assertThat(event.usage().inputTokens()).isNull();
            assertThat(event.usage().outputTokens()).isNull();
            assertThat(event.usage().totalTokens()).isNull();
            assertThat(event.toString()).doesNotContain(PROMPT, KEY, URL);
        }
    }

    @Test void preservesReportedGeminiTotalsWithoutInferringBillingOrAddingReasoningTwice() {
        var http = new RestTemplate(); var server = MockRestServiceServer.bindTo(http).build();
        String body = "{\"usageMetadata\":{\"promptTokenCount\":20,\"candidatesTokenCount\":60,"
                + "\"totalTokenCount\":100,\"cachedContentTokenCount\":10,\"thoughtsTokenCount\":20}}";
        server.expect(requestTo(URL + "?key=" + KEY)).andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
        var config = mock(LlmProviderConfig.class); when(config.getGeminiUrl()).thenReturn(URL + "?key=");
        var events = new ArrayList<LlmTransportMeter.Observation>();
        try (var ignored = LlmTransportMeter.open(events::add)) {
            new GeminiGateway(config, http, json, new LlmResponseParser(json), null, null, null).sendHttpRequest(PROMPT, KEY);
        }
        server.verify(); assertThat(events).hasSize(1); var usage = events.getFirst().usage();
        assertThat(usage.inputTokens()).isEqualTo(20L); assertThat(usage.outputTokens()).isEqualTo(60L);
        assertThat(usage.totalTokens()).isEqualTo(100L); assertThat(usage.cachedInputTokens()).isEqualTo(10L);
        assertThat(usage.reasoningTokens()).isEqualTo(20L);
    }

    @Test void replayNeverCountsHistoricTokensAsNewHttpUsage() {
        var http = new RestTemplate(); var server = MockRestServiceServer.bindTo(http).build();
        var replay = mock(LlmRecordReplayService.class);
        when(replay.isReplayMode()).thenReturn(true); when(replay.replay(PROMPT)).thenReturn(Optional.of("{" + USAGE + "}"));
        var events = new ArrayList<LlmTransportMeter.Observation>();
        try (var ignored = LlmTransportMeter.open(events::add)) { gateway(http, replay).sendHttpRequest(PROMPT, KEY); }
        server.verify(); assertThat(events).hasSize(1);
        assertThat(events.getFirst().source()).isEqualTo(LlmTransportMeter.Source.RECORDING_REPLAY);
        assertThat(events.getFirst().statusCode()).isNull();
        assertThat(events.getFirst().usage().totalTokens()).isNull();
    }

    @Test void missingAndInvalidUsageAreNotReportedAsZero() {
        for (String body : List.of("{}", "{\"usage\":{\"prompt_tokens\":-1,\"completion_tokens\":\"15\",\"total_tokens\":1.5}}",
                "{\"usage\":{\"prompt_tokens\":9223372036854775808}}")) {
            var http = new RestTemplate(); var server = MockRestServiceServer.bindTo(http).build();
            server.expect(requestTo(URL)).andRespond(withSuccess(body, MediaType.APPLICATION_JSON));
            var events = new ArrayList<LlmTransportMeter.Observation>();
            try (var ignored = LlmTransportMeter.open(events::add)) { gateway(http, null).sendHttpRequest(PROMPT, KEY); }
            server.verify(); assertThat(events).hasSize(1); var usage = events.getFirst().usage();
            assertThat(usage.inputTokens()).isNull(); assertThat(usage.outputTokens()).isNull(); assertThat(usage.totalTokens()).isNull();
            assertThat(usage.invalid()).isEqualTo(!body.equals("{}"));
        }
    }

    @Test void parserRepairIsASecondInvocationAndStillRecordsUsageFromRejectedWording() {
        var http = new RestTemplate(); var server = MockRestServiceServer.bindTo(http).build();
        String valid = "{\"summary\":\"Proposed wording\",\"statementProposals\":[],\"preservedStatementIds\":[],"
                + "\"questionProposals\":[],\"preservedQuestionIds\":[],\"uncoveredSourceRefs\":[],\"conflictCandidates\":[]}";
        server.expect(requestTo(URL)).andRespond(withSuccess(envelope("{"), MediaType.APPLICATION_JSON));
        server.expect(requestTo(URL)).andRespond(withSuccess(envelope(valid), MediaType.APPLICATION_JSON));
        var config = mock(LlmProviderConfig.class); when(config.getActiveProviderId()).thenReturn(LlmProvider.CUSTOM_OPENAI.id());
        when(config.isProviderConfigured(LlmProvider.CUSTOM_OPENAI.id())).thenReturn(true); when(config.getApiKey(LlmProvider.CUSTOM_OPENAI.id())).thenReturn(KEY);
        var transport = gateway(http, null);
        var registry = mock(LlmGatewayRegistry.class); when(registry.getGatewayById(LlmProvider.CUSTOM_OPENAI.id())).thenReturn(transport);
        var scope = new ReformulationBaseline.Scope("repository", "workspace", "draft", 1L, 1L);
        var baseline = ReformulationBaseline.freeze(new ReformulationBaseline.Source(scope, 1L, PROMPT),
                new ReformulationBaseline.Snapshot(scope, "snapshot", 1L, "{}"), Map.of(), "en", "test");
        var input = new NodeSynthesisInput(baseline, "@document", null, "Source-only input", List.of(), List.of(),
                List.of(), Map.of(), List.of(), List.of(), "Preserve original");
        var events = new ArrayList<LlmTransportMeter.Observation>();
        try (var ignored = LlmTransportMeter.open(events::add)) {
            assertThat(new NodeReformulationService(registry, config, json).synthesize(input).summary()).isEqualTo("Proposed wording");
        }
        server.verify(); assertThat(events).hasSize(2);
        assertThat(events.get(0).invocationId()).isNotEqualTo(events.get(1).invocationId());
        assertThat(events).allSatisfy(e -> { assertThat(e.retryIndex()).isZero(); assertThat(e.usage().inputTokens()).isEqualTo(42L); });
    }

    @Test void dutyEvidenceCorrectionHasItsOwnQuotaReservationJournalAttemptAndUsage() {
        String source = "Das Amt muss die Akte speichern.";
        String valid = """
                {"CP-1":{"score":100,"reason":"Supported function","assessments":[{
                "requirementQuote":"Das Amt muss die Akte speichern.","subjectKinds":["PROCESS"],"requirementKinds":["FUNCTIONAL"],
                "contributionType":"DIRECT_SUBJECT","evidenceStatus":"SUPPORTED","evidenceBasis":"EXPLICIT",
                "necessity":"REQUIRED","scope":"DELIVERY","condition":"","rationale":"The source requires storage.","question":"",
                "duty":{"quote":"Das Amt muss die Akte speichern.","kind":"FUNCTION","actor":"Das Amt","object":"die Akte",
                "condition":"","requiredEvidence":"Verify durable record storage."}}]}}
                """;
        var http = new RestTemplate();
        var server = MockRestServiceServer.bindTo(http).build();
        server.expect(requestTo(URL)).andRespond(withSuccess(envelope(
                valid.replace("\"actor\":\"Das Amt\"", "\"actor\":\"The authority\"")), MediaType.APPLICATION_JSON));
        server.expect(requestTo(URL)).andRespond(withSuccess(envelope(valid), MediaType.APPLICATION_JSON));
        var transport = gateway(http, null);
        var quotas = mock(ProviderRateQuotas.class);
        var reservations = new ArrayList<ProviderRateQuotas.Reservation>();
        when(quotas.tryReserve(any(), anyString(), isNull(), any())).thenAnswer(call -> {
            call.<Runnable>getArgument(3).run();
            var reservation = mock(ProviderRateQuotas.Reservation.class);
            when(reservation.id()).thenReturn(call.getArgument(1));
            reservations.add(reservation);
            return new ProviderRateQuotas.Decision(reservation, 0);
        });
        transport.configureProviderQuotas(quotas);
        var config = mock(LlmProviderConfig.class);
        when(config.getActiveProviderId()).thenReturn(LlmProvider.CUSTOM_OPENAI.id());
        when(config.getApiKey(LlmProvider.CUSTOM_OPENAI.id())).thenReturn(KEY);
        when(config.isCustomLlmStructuredOutputEnabled()).thenReturn(true);
        when(config.getCustomLlmMaxOutputTokens()).thenReturn(4096);
        var registry = mock(LlmGatewayRegistry.class);
        when(registry.getGatewayById(LlmProvider.CUSTOM_OPENAI.id())).thenReturn(transport);
        var templates = new PromptTemplateService();
        templates.loadDefaults();
        var service = new LlmService(config, registry, json,
                mock(com.taxonomy.catalog.service.TaxonomyService.class), templates,
                mock(com.taxonomy.catalog.service.LocalEmbeddingService.class), mock(SavedAnalysisService.class));
        var node = new com.taxonomy.catalog.model.TaxonomyNode();
        node.setCode("CP-1"); node.setParentCode("CP"); node.setTaxonomyRoot("CP"); node.setNameEn("Storage capability");
        var events = new ArrayList<LlmTransportMeter.Observation>();
        var attempts = new ArrayList<LlmTransportMeter.Attempt>();
        var completions = new ArrayList<LlmTransportMeter.Attempt>();
        var journal = new LlmTransportMeter.Journal() {
            public void started(LlmTransportMeter.Attempt attempt) { attempts.add(attempt); }
            public void completed(LlmTransportMeter.Attempt attempt, LlmTransportMeter.Observation result) { completions.add(attempt); }
        };
        try (var observed = LlmTransportMeter.open(events::add); var recorded = LlmTransportMeter.openJournal(journal)) {
            var result = service.analyzeSingleBatchDetailed(source, List.of(node), 100);
            assertThat(result.getError()).isNull();
            assertThat(result.getNodeAssessments().get("CP-1").getFirst().duty().actor()).isEqualTo("Das Amt");
        }
        server.verify();
        assertThat(events).hasSize(2);
        assertThat(events.getFirst().invocationId()).isNotEqualTo(events.getLast().invocationId());
        assertThat(attempts).hasSize(2).containsExactlyElementsOf(completions);
        assertThat(reservations).hasSize(2);
        for (int i = 0; i < reservations.size(); i++) {
            var reservation = reservations.get(i);
            assertThat(attempts.get(i).id()).isEqualTo(reservation.id());
            verify(reservation).beforeTransport();
            verify(reservation).settle(events.get(i).usage());
        }
        assertThat(events).allSatisfy(event -> {
            assertThat(event.source()).isEqualTo(LlmTransportMeter.Source.HTTP);
            assertThat(event.retryIndex()).isZero();
            assertThat(event.usage().inputTokens()).isEqualTo(42L);
        });
    }

    @Test void nestedAndCapturedScopesNeverLeakIntoUnrelatedWork() throws Exception {
        var http = new RestTemplate(); var server = MockRestServiceServer.bindTo(http).build();
        for (int i = 0; i < 5; i++) server.expect(requestTo(URL)).andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
        var gateway = gateway(http, null); var outer = new CopyOnWriteArrayList<LlmTransportMeter.Observation>();
        var inner = new ArrayList<LlmTransportMeter.Observation>();
        try (var worker = Executors.newSingleThreadExecutor()) {
            java.util.function.Supplier<String> captured;
            try (var ignored = LlmTransportMeter.open(outer::add)) {
                gateway.sendHttpRequest(PROMPT, KEY);
                try (var nested = LlmTransportMeter.open(inner::add)) { gateway.sendHttpRequest(PROMPT, KEY); }
                captured = LlmTransportMeter.capture(() -> gateway.sendHttpRequest(PROMPT, KEY));
                gateway.sendHttpRequest(PROMPT, KEY);
            }
            worker.submit(captured::get).get();
            worker.submit(() -> gateway.sendHttpRequest(PROMPT, KEY)).get();
        }
        server.verify(); assertThat(outer).hasSize(3); assertThat(inner).hasSize(1);
    }

    @Test void observerFailureDoesNotCauseASecondProviderRequest() {
        var http = new RestTemplate(); var server = MockRestServiceServer.bindTo(http).build();
        server.expect(requestTo(URL)).andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));
        try (var ignored = LlmTransportMeter.open(e -> { throw new IllegalStateException("Observer failure"); })) {
            assertThat(gateway(http, null).sendHttpRequest(PROMPT, KEY)).isEqualTo("{}");
        }
        server.verify();
    }

    private OpenAiCompatibleGateway gateway(RestTemplate http, LlmRecordReplayService replay) {
        var settings = mock(AnalysisRuntimeSettings.class);
        when(settings.getInt(anyString(), anyInt())).thenAnswer(call -> call.getArgument(0).equals("llm.retry.max") ? 1 : call.getArgument(1));
        return new OpenAiCompatibleGateway(LlmProvider.CUSTOM_OPENAI, URL, "fixture-model", 0, http, json,
                new LlmResponseParser(json), settings, null, replay);
    }
    private String envelope(String content) {
        return "{\"choices\":[{\"message\":{\"content\":" + json.writeValueAsString(content) + "}}]," + USAGE + "}";
    }
}
