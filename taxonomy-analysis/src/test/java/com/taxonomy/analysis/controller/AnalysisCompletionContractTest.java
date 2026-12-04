package com.taxonomy.analysis.controller;

import com.taxonomy.analysis.service.AnalysisProgressRegistry;
import com.taxonomy.analysis.service.AnalysisMemoryGuard;
import com.taxonomy.analysis.usecase.*;
import com.taxonomy.catalog.service.TaxonomyService;
import com.taxonomy.dto.AnalysisCoverage;
import com.taxonomy.dto.AnalysisRequest;
import com.taxonomy.dto.AnalysisResult;
import com.taxonomy.versioning.service.RepositoryStateService;
import com.taxonomy.workspace.service.WorkspaceContext;
import com.taxonomy.workspace.service.WorkspaceResolver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;
import org.springframework.context.MessageSource;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Actual HTTP and SSE controller boundaries, including the losing side of completion races. */
class AnalysisCompletionContractTest {
    private final WorkspaceContext scope = new WorkspaceContext("alice", "alice-ws", "draft");
    private final String id = UUID.randomUUID().toString();
    private final AnalysisProgressRegistry registry = new AnalysisProgressRegistry(new MockEnvironment());
    private final TaxonomyService taxonomy = mock(TaxonomyService.class);
    private final ExecutorService executor = mock(ExecutorService.class);
    private final AnalyzeRequirementUseCase analyze = mock(AnalyzeRequirementUseCase.class);
    private final StreamRequirementAnalysisUseCase stream = mock(StreamRequirementAnalysisUseCase.class);
    private final WorkspaceResolver resolver = mock(WorkspaceResolver.class);
    private final AnalysisSseEventMapper mapper = spy(new AnalysisSseEventMapper());
    private final ObjectMapper json = spy(new ObjectMapper());
    private final AtomicReference<Runnable> queued = new AtomicReference<>();
    private MockMvc mvc;
    private MockedStatic<AnalysisMemoryGuard> heapMetrics;

    @BeforeEach void setup() {
        // Completion races must not depend on unrelated JVM heap peaks. Workers run on this thread.
        heapMetrics = mockStatic(AnalysisMemoryGuard.class);
        heapMetrics.when(AnalysisMemoryGuard::heapSample)
                .thenReturn(new AnalysisMemoryGuard.Sample(64L * 1024 * 1024, 1024L * 1024 * 1024));
        when(taxonomy.isInitialized()).thenReturn(true);
        when(resolver.resolveCurrentUsername()).thenReturn("alice");
        when(resolver.resolveCurrentContext()).thenReturn(scope);
        doAnswer(invocation -> { queued.set(invocation.getArgument(0)); return null; })
                .when(executor).execute(any());
        var controller = new AnalysisApiController(taxonomy, executor, json, analyze, stream,
                mock(AnalyzeNodeChildrenUseCase.class), mock(JustifyLeafUseCase.class), mapper,
                mock(RepositoryStateService.class), resolver, mock(MessageSource.class));
        ReflectionTestUtils.setField(controller, "analysisProgressRegistry", registry);
        mvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @AfterEach void closeHeapMetrics() {
        heapMetrics.close();
    }

    private AnalysisResult result(String status) {
        var result = new AnalysisResult(Map.of("CP", 80d), List.of());
        result.setReasons(Map.of("CP", "completed provider explanation"));
        result.setWarnings(List.of("existing warning"));
        result.setErrorMessage("existing diagnostic");
        result.setStatus(status);
        result.freezeRequirementEvidence("resilient communications");
        return result;
    }

    @ParameterizedTest @ValueSource(strings = {"SUCCESS", "PARTIAL", "ERROR"})
    void httpResultPreservesEvidenceAndReflectsCancellationAcceptedBeforeFinalization(String status) throws Exception {
        var result = result(status);
        when(analyze.analyze(any())).thenAnswer(invocation -> {
            registry.cancel(id, "alice", scope);
            return new AnalyzeRequirementResult(result);
        });
        mvc.perform(post("/api/analyze").header(AnalysisApiController.ANALYSIS_OPERATION_ID_HEADER, id)
                        .contentType("application/json").content("{\"businessText\":\"resilient communications\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("PARTIAL"))
                .andExpect(jsonPath("$.rawScores.CP").value(80))
                .andExpect(jsonPath("$.reasons.CP").value("completed provider explanation"))
                .andExpect(jsonPath("$.errorMessage", org.hamcrest.Matchers.containsString("CANCELLED")))
                .andExpect(jsonPath("$.errorMessage", org.hamcrest.Matchers.containsString("existing diagnostic")))
                .andExpect(jsonPath("$.requirementEvidence.stopReason", org.hamcrest.Matchers.containsString("existing diagnostic")))
                .andExpect(jsonPath("$.requirementEvidence.stopReason", org.hamcrest.Matchers.containsString("CANCELLED")));
        assertThat(result.getWarnings()).contains("existing warning");
        assertThat(result.getWarnings()).anyMatch(warning -> warning.contains("CANCELLED"));
        assertThat(registry.snapshot(id, "alice", scope).status()).isEqualTo("CANCELLED");
    }

    @Test void completedHttpResultCannotBeRewrittenByLaterCancellation() throws Exception {
        when(analyze.analyze(any())).thenReturn(new AnalyzeRequirementResult(result("SUCCESS")));
        mvc.perform(post("/api/analyze").header(AnalysisApiController.ANALYSIS_OPERATION_ID_HEADER, id)
                        .contentType("application/json").content("{\"businessText\":\"resilient communications\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("SUCCESS"));
        assertThat(registry.cancel(id, "alice", scope).status()).isEqualTo("COMPLETED");
    }

    @ParameterizedTest @ValueSource(strings = {"complete", "error", "throw"})
    void streamTerminalReflectsTheSameCancellationDecisionAsTheRegistry(String ending) throws Exception {
        doAnswer(invocation -> {
            AnalysisStreamEventHandler emit = invocation.getArgument(1);
            registry.cancel(id, "alice", scope);
            if ("throw".equals(ending)) throw new IllegalStateException("provider failure");
            if ("complete".equals(ending)) emit.handle(new AnalysisStreamEvent.Complete(
                    "SUCCESS", Map.of("CP", 80d), List.of("existing warning"), List.of(), List.of(), 1234L));
            else emit.handle(new AnalysisStreamEvent.Error("ERROR", "existing diagnostic", Map.of("CP", 80d),
                    List.of("existing warning"), List.of(), List.of(), Map.of("CP", "completed explanation"), 1234L));
            return null;
        }).when(stream).stream(any(), any());
        String body = executeStream();
        assertThat(body).contains("\"status\":\"PARTIAL\"", "CANCELLED")
                .doesNotContain("\"status\":\"SUCCESS\"");
        if (!"throw".equals(ending)) assertThat(body).contains("\"analysisDurationMillis\":1234");
        else assertMeasuredDuration(body);
        if (!"throw".equals(ending)) assertThat(body).contains("\"CP\":80", "existing warning");
        if ("error".equals(ending)) assertThat(body).contains("completed explanation", "existing diagnostic");
        assertThat(registry.snapshot(id, "alice", scope).status()).isEqualTo("CANCELLED");
    }

    @Test void finalizationPrecedesTerminalBytesAndLateCancellationCannotChangeIt() throws Exception {
        doAnswer(invocation -> {
            AnalysisStreamEvent event = invocation.getArgument(0);
            if (event instanceof AnalysisStreamEvent.Complete) {
                assertThat(registry.snapshot(id, "alice", scope).status()).isEqualTo("RUNNING");
            }
            return invocation.callRealMethod();
        }).when(mapper).map(any());
        doAnswer(invocation -> {
            assertThat(registry.snapshot(id, "alice", scope).status()).isEqualTo("COMPLETED");
            assertThat(registry.cancel(id, "alice", scope).status()).isEqualTo("COMPLETED");
            return invocation.callRealMethod();
        }).when(json).writeValueAsString(any());
        doAnswer(invocation -> {
            AnalysisStreamEventHandler emit = invocation.getArgument(1);
            emit.handle(new AnalysisStreamEvent.Complete("SUCCESS", Map.of("CP", 80d), List.of(), List.of(), List.of(),
                    Map.of("CP", "completed provider explanation"), null, null));
            // A late duplicate/error cannot reopen or contradict the finalized stream.
            emit.handle(new AnalysisStreamEvent.Error("ERROR", "late duplicate", Map.of(), List.of(), List.of(), List.of()));
            return null;
        }).when(stream).stream(any(), any());
        assertThat(executeStream()).contains("\"status\":\"SUCCESS\"", "\"reasons\":{\"CP\":\"completed provider explanation\"}")
                .doesNotContain("late duplicate");
        verify(mapper, times(1)).map(any());
    }

    @Test void cancellationAcceptedDuringTerminalPreparationWinsBeforeAnyTerminalBytes() throws Exception {
        doAnswer(invocation -> {
            registry.cancel(id, "alice", scope);
            return invocation.callRealMethod();
        }).when(mapper).map(any());
        doAnswer(invocation -> {
            AnalysisStreamEventHandler emit = invocation.getArgument(1);
            emit.handle(new AnalysisStreamEvent.Complete("SUCCESS", Map.of("CP", 80d), List.of(), List.of(), List.of()));
            return null;
        }).when(stream).stream(any(), any());
        assertThat(executeStream()).contains("\"status\":\"PARTIAL\"", "\"stopReason\":\"CANCELLED: Analysis stopped cooperatively\"", "\"CP\":80")
                .doesNotContain("\"status\":\"SUCCESS\"");
        assertThat(registry.snapshot(id, "alice", scope).status()).isEqualTo("CANCELLED");
    }

    @Test void streamWithoutTerminalCallbackStillClosesWithAnExplicitFailure() throws Exception {
        assertThat(executeStream()).contains("\"status\":\"ERROR\"");
        assertThat(registry.snapshot(id, "alice", scope).status()).isEqualTo("ERROR");
    }

    @ParameterizedTest @ValueSource(strings = {"header", "query"})
    void centralScopeCannotReserveOrScheduleFullStreamingAnalysis(String pin) throws Exception {
        when(resolver.resolveCurrentContext()).thenReturn(new WorkspaceContext("alice", null, "draft"));
        var request = get("/api/analyze-stream").param("businessText", "resilient communications")
                .header(AnalysisApiController.ANALYSIS_OPERATION_ID_HEADER, id);
        if ("header".equals(pin)) request.header("X-Taxonomy-Workspace-Id", "");
        else request.param("workspaceId", "");
        mvc.perform(request).andExpect(status().isForbidden());
        verifyNoInteractions(executor, stream);
        assertThat(registry.recent("alice", new WorkspaceContext("alice", null, "draft"), null, null)).isEmpty();
    }

    @ParameterizedTest @CsvSource({"complete,8765", "error,8765", "cancelled,8765",
            "complete,", "error,", "cancelled,"})
    void terminalMappingFailureStillDeliversOneClosedEvidenceBearingTerminalEvent(String ending, Long duration) throws Exception {
        String clarification = "CLARIFICATION:The requirement does not specify remote communication. "
                + "Must time-recording terminals send their data to a central service?";
        var coverage = new AnalysisCoverage(Map.of(
                "CP", new AnalysisCoverage.NodeAssessment(AnalysisCoverage.State.RELEVANT, 80d, 80d,
                        AnalysisCoverage.Descendants.COMPLETE, null),
                "CO", new AnalysisCoverage.NodeAssessment(AnalysisCoverage.State.UNKNOWN, null, null,
                        AnalysisCoverage.Descendants.UNASSESSED, clarification)), 1, 1, 1);
        doThrow(new IllegalStateException("catalogue projection unavailable")).when(mapper).map(any());
        doAnswer(invocation -> {
            AnalysisStreamEventHandler emit = invocation.getArgument(1);
            if ("cancelled".equals(ending)) registry.cancel(id, "alice", scope);
            if ("complete".equals(ending)) {
                emit.handle(new AnalysisStreamEvent.Complete("PARTIAL", Map.of("CP", 80d),
                        List.of("retained warning"), List.of(), List.of(), Map.of("CP", "retained reason"), duration, coverage));
            } else {
                emit.handle(new AnalysisStreamEvent.Error("PARTIAL", "retained diagnostic", Map.of("CP", 80d),
                        List.of("retained warning"), List.of(), List.of(), Map.of("CP", "retained reason"), duration, coverage));
            }
            return null;
        }).when(stream).stream(any(), any());
        String body = executeStream();
        assertThat(body).contains("event:error", "\"CP\":80", "retained warning", "scoreSemanticsUnavailable");
        if (duration == null) assertMeasuredDuration(body);
        else assertThat(body).contains("\"analysisDurationMillis\":" + duration);
        assertThat(body.split("event:error", -1)).hasSize(2);
        assertThat(body).doesNotContain("catalogue projection unavailable", "\"status\":\"SUCCESS\"");
        assertThat(body).contains("retained reason");
        if (!"complete".equals(ending)) assertThat(body).contains("retained diagnostic");
        String terminal = body.lines().filter(line -> line.startsWith("data:")).reduce((first, last) -> last).orElseThrow();
        var payload = new ObjectMapper().readTree(terminal.substring(5));
        var co = payload.path("analysisCoverage").path("nodes").path("CO");
        assertThat(co.path("state").asText()).isEqualTo("UNKNOWN");
        assertThat(co.path("score").isNull()).isTrue();
        assertThat(co.path("effectiveRelevance").isNull()).isTrue();
        assertThat(co.path("reason").asText()).isEqualTo(clarification);
        assertThat(payload.path("analysisCoverage").path("failedOrBlockedNodes").asInt()).isEqualTo(1);
        assertThat(payload.path("rawScores").has("CO")).isFalse();
        verify(mapper, times(1)).map(any());
        verify(taxonomy, never()).getFingerprintTree();
        assertThat(registry.snapshot(id, "alice", scope).status())
                .isEqualTo("cancelled".equals(ending) ? "CANCELLED" : "ERROR");
        assertThat(com.taxonomy.analysis.service.AnalysisRunControl.active()).isFalse();
    }

    @ParameterizedTest @ValueSource(strings = {"error", "completion", "timeout"})
    void disconnectRemainsCancelledEvenWhenProviderConsumesTheInterrupt(String signal) throws Exception {
        MvcResult pending = mvc.perform(get("/api/analyze-stream").param("businessText", "resilient communications")
                        .header(AnalysisApiController.ANALYSIS_OPERATION_ID_HEADER, id))
                .andExpect(request().asyncStarted()).andReturn();
        doAnswer(invocation -> {
            var async = (org.springframework.mock.web.MockAsyncContext) pending.getRequest().getAsyncContext();
            var event = new jakarta.servlet.AsyncEvent(async, new java.io.IOException("connection closed"));
            for (var listener : async.getListeners()) {
                if ("error".equals(signal)) listener.onError(event);
                else if ("timeout".equals(signal)) listener.onTimeout(event);
                else listener.onComplete(event);
            }
            // Some HTTP clients consume the transient interrupt when handling failed I/O.
            Thread.interrupted();
            assertThat(registry.snapshot(id, "alice", scope).status()).isEqualTo("CANCELLING");
            assertThat(org.junit.jupiter.api.Assertions.assertThrows(
                    com.taxonomy.analysis.service.AnalysisStoppedException.class,
                    com.taxonomy.analysis.service.AnalysisRunControl::checkpoint).reason())
                    .isEqualTo(com.taxonomy.analysis.service.AnalysisStoppedException.Reason.CANCELLED);
            throw new com.taxonomy.analysis.service.AnalysisStoppedException(
                    com.taxonomy.analysis.service.AnalysisStoppedException.Reason.CANCELLED);
        }).when(stream).stream(any(), any());
        try { queued.get().run(); } finally { Thread.interrupted(); }
        assertThat(registry.snapshot(id, "alice", scope).status()).isEqualTo("CANCELLED");
        assertThat(com.taxonomy.analysis.service.AnalysisRunControl.active()).isFalse();
    }

    @ParameterizedTest @ValueSource(ints = {1, 2})
    void nonTerminalMapperFailureClosesThroughTheRealStreamingUseCase(int failAt) throws Exception {
        var provider = mock(com.taxonomy.analysis.service.LlmProviderConfig.class);
        when(provider.isMockMode()).thenReturn(true);
        when(provider.getActiveProviderName()).thenReturn("Mock");
        var llm = new com.taxonomy.analysis.service.LlmService(provider,
                mock(com.taxonomy.analysis.service.LlmGatewayRegistry.class), new ObjectMapper(), taxonomy,
                mock(com.taxonomy.analysis.service.PromptTemplateService.class),
                mock(com.taxonomy.catalog.service.LocalEmbeddingService.class),
                mock(com.taxonomy.analysis.service.SavedAnalysisService.class));
        var first = new com.taxonomy.catalog.model.TaxonomyNode();
        first.setCode("CP"); first.setNameEn("Capabilities"); first.setTaxonomyRoot("CP");
        var second = new com.taxonomy.catalog.model.TaxonomyNode();
        second.setCode("BP"); second.setNameEn("Processes"); second.setTaxonomyRoot("BP");
        when(taxonomy.getRootNodes()).thenReturn(List.of(first, second));
        when(taxonomy.getChildrenOf(any())).thenReturn(List.of());
        var lookups = new java.util.concurrent.atomic.AtomicInteger();
        when(taxonomy.getFingerprintTree()).thenAnswer(invocation -> {
            if (lookups.incrementAndGet() >= failAt) throw new IllegalStateException("catalogue failed");
            return List.of();
        });
        var realStream = new StreamRequirementAnalysisUseCase(llm,
                mock(com.taxonomy.analysis.service.AiPromptBudgetPolicy.class));
        var realMapper = new AnalysisSseEventMapper(taxonomy, System::nanoTime, 0);
        var controller = new AnalysisApiController(taxonomy, executor, new ObjectMapper(), analyze, realStream,
                mock(AnalyzeNodeChildrenUseCase.class), mock(JustifyLeafUseCase.class), realMapper,
                mock(RepositoryStateService.class), resolver, mock(MessageSource.class));
        ReflectionTestUtils.setField(controller, "analysisProgressRegistry", registry);
        mvc = MockMvcBuilders.standaloneSetup(controller).build();
        String body = executeStream();
        assertThat(body.split("event:error", -1)).hasSize(2);
        assertThat(body).contains("\"status\":\"ERROR\"", "scoreSemanticsUnavailable", "\"CP\":")
                .doesNotContain("event:complete");
        String finalData = body.lines().filter(line -> line.startsWith("data:")).reduce((a, b) -> b).orElseThrow();
        var payload = new ObjectMapper().readTree(finalData.substring(5));
        assertThat(payload.get("rawScores").has("CP")).isTrue();
        assertThat(payload.get("reasons").get("CP").asText()).isNotBlank();
        if (failAt == 2) assertThat(payload.get("rawScores").has("BP")).isTrue();
        assertThat(lookups.get()).isEqualTo(failAt + 1);
        assertThat(registry.snapshot(id, "alice", scope).status()).isEqualTo("ERROR");
        assertThat(com.taxonomy.analysis.service.AnalysisRunControl.active()).isFalse();
    }

    @ParameterizedTest @ValueSource(strings = {"silent", "provider", "failure", "stopped"})
    void controllerGeneratedTerminalEventsCarryWorkerDuration(String ending) throws Exception {
        doAnswer(invocation -> {
            switch (ending) {
                case "provider" -> throw new UnknownAnalysisProviderException("test-provider");
                case "failure" -> throw new IllegalStateException("provider failed");
                case "stopped" -> throw new com.taxonomy.analysis.service.AnalysisStoppedException(
                        com.taxonomy.analysis.service.AnalysisStoppedException.Reason.CANCELLED);
                default -> { }
            }
            return null;
        }).when(stream).stream(any(), any());
        String body = executeStream();
        assertThat(body.split("event:error", -1)).hasSize(2);
        assertMeasuredDuration(body);
    }

    private void assertMeasuredDuration(String body) throws Exception {
        String terminal = body.lines().filter(line -> line.startsWith("data:"))
                .reduce((first, last) -> last).orElseThrow();
        var duration = new ObjectMapper().readTree(terminal.substring(5)).get("analysisDurationMillis");
        assertThat(duration).as("Every accepted worker publishes its measured duration").isNotNull();
        assertThat(duration.isIntegralNumber()).isTrue();
        assertThat(duration.asLong()).isNotNegative();
    }

    private String executeStream() throws Exception {
        MvcResult pending = mvc.perform(get("/api/analyze-stream").param("businessText", "resilient communications")
                        .header(AnalysisApiController.ANALYSIS_OPERATION_ID_HEADER, id))
                .andExpect(request().asyncStarted()).andReturn();
        assertThat(queued.get()).isNotNull();
        queued.get().run();
        assertThatCode(() -> pending.getAsyncResult(1000))
                .as("Every accepted worker must publish a terminal result")
                .doesNotThrowAnyException();
        return mvc.perform(asyncDispatch(pending)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }
}
