package com.taxonomy.analysis.controller;

import com.taxonomy.analysis.cluster.*;
import com.taxonomy.analysis.dag.AnalysisOperationContext;
import com.taxonomy.analysis.service.AnalysisProgressRegistry;
import com.taxonomy.analysis.usecase.*;
import com.taxonomy.catalog.service.TaxonomyService;
import com.taxonomy.dto.*;
import com.taxonomy.versioning.service.RepositoryStateService;
import com.taxonomy.workspace.service.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.MessageSource;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.*;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ClusterAnalysisApiControllerTest {
    private final TaxonomyService taxonomy = mock(TaxonomyService.class);
    private final ExecutorService executor = mock(ExecutorService.class);
    private final AnalyzeRequirementUseCase analyze = mock(AnalyzeRequirementUseCase.class);
    private final StreamRequirementAnalysisUseCase stream = mock(StreamRequirementAnalysisUseCase.class);
    private final AnalysisSseEventMapper localMapper = mock(AnalysisSseEventMapper.class);
    private final RepositoryStateService state = mock(RepositoryStateService.class);
    private final WorkspaceResolver workspace = mock(WorkspaceResolver.class);
    private final AnalysisProgressRegistry localRegistry = mock(AnalysisProgressRegistry.class);
    private final WorkspaceContext source = new WorkspaceContext("alice", "workspace", "draft", "repository");
    private final ViewContext view = new ViewContext("commit", "draft", null, false, false, false);
    private MockMvc mvc;
    private AnalysisApiController controller;

    @BeforeEach void setup() {
        controller = new AnalysisApiController(taxonomy, executor, new ObjectMapper(), analyze, stream,
                mock(AnalyzeNodeChildrenUseCase.class), mock(JustifyLeafUseCase.class), localMapper,
                state, workspace, mock(MessageSource.class));
        ReflectionTestUtils.setField(controller, "clusterExecution", mock(ClusterAnalysisExecution.class));
        ReflectionTestUtils.setField(controller, "analysisProgressRegistry", localRegistry);
        mvc = MockMvcBuilders.standaloneSetup(controller).build();
        when(taxonomy.isInitialized()).thenReturn(true);
        when(workspace.resolveCurrentUsername()).thenReturn("alice");
        when(workspace.resolveCurrentContext()).thenReturn(source);
        when(state.resolveWorkspaceBranch("alice")).thenReturn("draft");
        when(state.getViewContext("alice", "draft", source)).thenReturn(view);
        doAnswer(i -> { i.<Runnable>getArgument(0).run(); return null; }).when(executor).execute(any());
    }

    @Test void postKeepsClientOperationAndExactViewWithoutOpeningALocalRun() throws Exception {
        String operation = UUID.randomUUID().toString();
        var result = new AnalysisResult(Map.of("CP", 71), List.of()); result.setStatus("SUCCESS");
        when(analyze.analyze(any(), any(), eq(view))).thenAnswer(i -> {
            AnalysisOperationContext context = i.getArgument(1);
            assertThat(context.operationId()).isEqualTo(operation);
            assertThat(context.authority().sourceCommit()).isEqualTo("commit");
            assertThat(context.authority().workspaceId()).isEqualTo("workspace");
            return new AnalyzeRequirementResult(result);
        });
        mvc.perform(post("/api/analyze").header(AnalysisApiController.ANALYSIS_OPERATION_ID_HEADER, operation)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"businessText\":\"requirement\",\"provider\":\"MOCK\"}"))
                .andExpect(status().isOk()).andExpect(header().string(AnalysisApiController.ANALYSIS_OPERATION_ID_HEADER, operation))
                .andExpect(jsonPath("$.rawScores.CP").value(71));
        verifyNoInteractions(localRegistry);
        verify(analyze, never()).analyze(any());
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void continuationReplayReturnsItsOriginalOperationWhenTheRequestHeaderIsOmittedOrDifferent(boolean conflictingHeader) throws Exception {
        var continuation = mock(com.taxonomy.analysis.recovery.AnalysisContinuationService.class);
        var replay = mock(com.taxonomy.analysis.recovery.AnalysisContinuationService.Execution.class);
        String originalOperation = "1cd8d504-e494-4d50-bc4b-583e56e5f66c";
        var retained = new AnalysisResult(Map.of("CP", 42), List.of());
        retained.setAnalysisOperationId(originalOperation);
        retained.setViewContext(new ViewContext("original-commit", "draft", null, false, false, false));
        when(replay.replay()).thenReturn(retained);
        when(continuation.beginDistributed(any(), eq("alice"), eq(source), anyInt(), isNull())).thenReturn(replay);
        ReflectionTestUtils.setField(controller, "continuationService", continuation);
        var request = post("/api/analyze").contentType(MediaType.APPLICATION_JSON).content(
                "{\"businessText\":\"Original requirement\",\"resumable\":true,\"continuationId\":\"same-continuation\"}");
        if (conflictingHeader) request.header(AnalysisApiController.ANALYSIS_OPERATION_ID_HEADER, "6b1873fb-79b2-46ea-9ac4-f7f08f873704");

        mvc.perform(request)
                .andExpect(status().isOk())
                .andExpect(header().string(AnalysisApiController.ANALYSIS_OPERATION_ID_HEADER, originalOperation))
                .andExpect(jsonPath("$.analysisOperationId").value(originalOperation))
                .andExpect(jsonPath("$.viewContext.basedOnCommit").value("original-commit"))
                .andExpect(jsonPath("$.rawScores.CP").value(42));

        assertThat(retained.getAnalysisOperationId()).isEqualTo(originalOperation);
        verify(continuation).beginDistributed(any(), eq("alice"), eq(source), anyInt(), isNull());
        verify(replay).close();
        verifyNoInteractions(analyze, localRegistry);
        verify(state, never()).getViewContext(any(), any(), any());
    }

    @Test void resumableDecisionsKeepTheExistingContinuationProtocolInClusterMode() throws Exception {
        var continuation = mock(com.taxonomy.analysis.recovery.AnalysisContinuationService.class);
        var replay = mock(com.taxonomy.analysis.recovery.AnalysisContinuationService.Execution.class);
        var result = new AnalysisResult(Map.of("CP", 42), List.of());
        when(replay.replay()).thenReturn(result);
        when(continuation.beginDistributed(any(), eq("alice"), eq(source), anyInt(), isNull())).thenReturn(replay);
        ReflectionTestUtils.setField(controller, "continuationService", continuation);
        mvc.perform(post("/api/analyze").contentType(MediaType.APPLICATION_JSON).content(
                        "{\"businessText\":\"requirement\",\"resumable\":true,\"continuationId\":\"same-continuation\",\"continuationAction\":\"RETRY\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.rawScores.CP").value(42));
        verify(continuation).beginDistributed(argThat(request -> "same-continuation".equals(request.getContinuationId())
                && "RETRY".equals(request.getContinuationAction())), eq("alice"), eq(source), anyInt(), isNull());
        verify(replay).close();
        verifyNoInteractions(analyze, localRegistry);
    }

    @Test void aResumablePostUsesTheOrdinaryClusterPathWithItsDurableBinding() throws Exception {
        var continuation = mock(com.taxonomy.analysis.recovery.AnalysisContinuationService.class);
        var execution = mock(com.taxonomy.analysis.recovery.AnalysisContinuationService.Execution.class);
        var binding = new com.taxonomy.analysis.recovery.AnalysisContinuationBinding(UUID.randomUUID().toString(), UUID.randomUUID().toString(),
                "a".repeat(64), "b".repeat(64), "c".repeat(64));
        when(execution.binding()).thenReturn(binding);
        when(execution.bind(any())).thenAnswer(i -> i.<AnalyzeRequirementCommand>getArgument(0).withContinuationBinding(binding));
        String operation = UUID.randomUUID().toString();
        when(continuation.begin(any(), eq("alice"), eq(source), anyInt(), eq(operation))).thenReturn(execution);
        when(continuation.beginDistributed(any(), eq("alice"), eq(source), anyInt(), eq(operation))).thenReturn(execution);
        var result = new AnalysisResult(Map.of("CP", 81), List.of()); result.setStatus("SUCCESS");
        when(analyze.analyze(any())).thenReturn(new AnalyzeRequirementResult(result));
        when(execution.complete(any())).thenReturn(result);
        when(analyze.analyze(any(), any(), eq(view))).thenAnswer(i -> {
            AnalyzeRequirementCommand command = i.getArgument(0);
            assertThat(command.continuationBinding()).isEqualTo(binding);
            assertThat(com.taxonomy.analysis.recovery.AnalysisCheckpointSession.active()).isFalse();
            return new AnalyzeRequirementResult(result);
        });
        ReflectionTestUtils.setField(controller, "continuationService", continuation);
        mvc.perform(post("/api/analyze").header("X-Analysis-Interactive", "true")
                .header(AnalysisApiController.ANALYSIS_OPERATION_ID_HEADER, operation).contentType(MediaType.APPLICATION_JSON).content(
                "{\"businessText\":\"requirement\",\"provider\":\"MOCK\",\"resumable\":true,\"continuationId\":\"" + binding.id() + "\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.rawScores.CP").value(81));
        verify(analyze).analyze(any(), any(), eq(view));
        verify(analyze, never()).analyze(any());
        verify(continuation).beginDistributed(any(), eq("alice"), eq(source), anyInt(), eq(operation));
        verifyNoInteractions(localRegistry);
        verify(execution, never()).complete(any());
    }

    @Test void postUsesProvisionedMainBranchWhenLegacyUserStateStillNamesDraft() throws Exception {
        var selected = selectProvisionedMain();
        when(analyze.analyze(any(), any(), any())).thenAnswer(i -> {
            AnalyzeRequirementCommand command = i.getArgument(0);
            AnalysisOperationContext operation = i.getArgument(1);
            ViewContext captured = i.getArgument(2);
            assertThat(command.workspaceContext()).isEqualTo(selected);
            assertThat(operation.authority().branch()).isEqualTo("main");
            assertThat(operation.authority().sourceCommit()).isEqualTo("main-commit");
            assertThat(captured.basedOnBranch()).isEqualTo("main");
            var result = new AnalysisResult(Map.of("CP", 71), List.of());
            result.setStatus("SUCCESS");
            return new AnalyzeRequirementResult(result);
        });

        mvc.perform(post("/api/analyze").param("workspaceId", selected.workspaceId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"businessText\":\"requirement\",\"provider\":\"MOCK\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.rawScores.CP").value(71));

        verify(state).getViewContext("alice", "main", selected);
        verify(state, never()).resolveWorkspaceBranch(anyString());
    }

    @Test void streamUsesProvisionedMainBranchWhenLegacyUserStateStillNamesDraft() throws Exception {
        var selected = selectProvisionedMain();
        doAnswer(i -> {
            AnalysisOperationContext operation = i.getArgument(1);
            AnalyzeRequirementCommand command = i.getArgument(2);
            ViewContext captured = i.getArgument(3);
            assertThat(command.workspaceContext()).isEqualTo(selected);
            assertThat(operation.authority().branch()).isEqualTo("main");
            assertThat(operation.authority().sourceCommit()).isEqualTo("main-commit");
            assertThat(captured.basedOnBranch()).isEqualTo("main");
            i.<AnalysisStreamEventHandler>getArgument(4).handle(
                    new AnalysisStreamEvent.DurableSnapshot(snapshot(operation.operationId(), true)));
            return null;
        }).when(stream).stream(any(), any(), any(), any(), any());

        mvc.perform(get("/api/analyze-stream").param("businessText", "requirement")
                        .param("workspaceId", selected.workspaceId()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("\"sequence\":5")));

        verify(state).getViewContext("alice", "main", selected);
        verify(state, never()).resolveWorkspaceBranch(anyString());
    }

    private WorkspaceContext selectProvisionedMain() {
        var selected = new WorkspaceContext("alice", "workspace", "main", "repository");
        when(workspace.resolveCurrentContext()).thenReturn(selected);
        when(state.getViewContext(eq("alice"), anyString(), eq(selected))).thenAnswer(i -> {
            String branch = i.getArgument(1);
            return new ViewContext("main".equals(branch) ? "main-commit" : null,
                    branch, null, false, false, false);
        });
        return selected;
    }

    @Test void streamUsesDurableRevisionAndFrozenResultWithoutGlobalMapper() throws Exception {
        String operation = UUID.randomUUID().toString();
        doAnswer(i -> {
            AnalysisOperationContext context = i.getArgument(1);
            AnalyzeRequirementCommand command = i.getArgument(2);
            assertThat(context.operationId()).isEqualTo(operation);
            assertThat(command.workspaceContext()).isEqualTo(source);
            assertThat(i.<ViewContext>getArgument(3)).isEqualTo(view);
            AnalysisStreamEventHandler handler = i.getArgument(4);
            handler.handle(new AnalysisStreamEvent.DurableSnapshot(snapshot(operation, false)));
            handler.handle(new AnalysisStreamEvent.DurableSnapshot(snapshot(operation, true)));
            return null;
        }).when(stream).stream(any(), any(), any(), any(), any());
        mvc.perform(get("/api/analyze-stream").param("businessText", "requirement")
                        .header(AnalysisApiController.ANALYSIS_OPERATION_ID_HEADER, operation))
                .andExpect(status().isOk()).andExpect(content().string(containsString("\"sequence\":2")))
                .andExpect(content().string(containsString("\"sequence\":5")))
                .andExpect(content().string(containsString("\"totalScores\":{\"CP\":71.0}")))
                .andExpect(content().string(containsString("\"architectureView\"")))
                .andExpect(content().string(containsString("Frozen title")));
        verifyNoInteractions(localMapper, localRegistry);
        verify(stream, never()).stream(any(), any());
    }

    @Test void disconnectedQueuedObserverStillAdmitsWithoutInterruptOrCancellation() throws Exception {
        var queued = new AtomicReference<Runnable>();
        doAnswer(i -> { queued.set(i.getArgument(0)); return null; }).when(executor).execute(any());
        doAnswer(i -> {
            assertThat(Thread.currentThread().isInterrupted()).isFalse();
            AnalysisOperationContext context = i.getArgument(1);
            AnalysisStreamEventHandler handler = i.getArgument(4);
            assertThatThrownBy(() -> handler.handle(new AnalysisStreamEvent.DurableSnapshot(snapshot(context.operationId(), false))))
                    .isInstanceOf(ClusterAnalysisObservationDetachedException.class);
            throw new ClusterAnalysisObservationDetachedException();
        }).when(stream).stream(any(), any(), any(), any(), any());
        var pending = mvc.perform(get("/api/analyze-stream").param("businessText", "requirement"))
                .andExpect(request().asyncStarted()).andReturn();
        var async = (org.springframework.mock.web.MockAsyncContext) pending.getRequest().getAsyncContext();
        for (var listener : async.getListeners()) listener.onComplete(new jakarta.servlet.AsyncEvent(async));
        queued.get().run();
        verify(stream).stream(any(), any(), any(), any(), any());
        verifyNoInteractions(localRegistry);
        assertThat(Thread.currentThread().isInterrupted()).isFalse();
    }

    private static ClusterAnalysisStore.Snapshot snapshot(String operation, boolean terminal) {
        var result = new AnalysisResult(Map.of("CP", 71), List.of()); result.setStatus("SUCCESS");
        var view = new RequirementArchitectureView(); view.setViewTitle("Frozen title"); result.setArchitectureView(view);
        return new ClusterAnalysisStore.Snapshot(operation, terminal ? ClusterAnalysisState.COMPLETED : ClusterAnalysisState.RUNNING,
                terminal ? 5 : 2, terminal ? 1 : 0, 1, terminal ? 0 : 1, 0, 1, 2, List.of(), terminal ? result : null);
    }
}
