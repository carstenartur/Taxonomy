package com.taxonomy.analysis.usecase;

import com.taxonomy.analysis.cluster.*;
import com.taxonomy.analysis.dag.*;
import com.taxonomy.analysis.service.*;
import com.taxonomy.architecture.service.*;
import com.taxonomy.dto.*;
import com.taxonomy.relations.service.HypothesisService;
import com.taxonomy.workspace.service.*;
import org.junit.jupiter.api.Test;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ClusterAnalysisUseCaseTest {
    private final LlmService llm = mock(LlmService.class);
    private final AiPromptBudgetPolicy budget = mock(AiPromptBudgetPolicy.class);
    private final ClusterAnalysisExecution execution = mock(ClusterAnalysisExecution.class);
    private final WorkspaceViewContextReadPort views = mock(WorkspaceViewContextReadPort.class);
    private final AnalyzeRequirementCommand command = new AnalyzeRequirementCommand("requirement", true, 8, "MOCK", "alice",
            new WorkspaceContext("alice", "workspace", "draft", "repo"), null,
            new AnalysisScope(Set.of("CP"), AnalysisMode.FULL)).withAnalysisReasonLength(AnalysisReasonLength.STANDARD).withAnalysisLanguage(AnalysisLanguage.ENGLISH);
    private final ViewContext view = new ViewContext("commit", "draft", null, false, false, false);
    private final ClusterAnalysisExecution.ResumeScope resumeScope =
            new ClusterAnalysisExecution.ResumeScope("alice", "repo", "workspace", "draft");

    @Test
    void admittedHistoricalOrUncommittedModelKeepsItsOwnIdentityWhenHeadMoves() {
        var scope = command.analysisScope();
        var moved = new ViewContext("b".repeat(40), "draft", null, false, false, false);
        for (String recordedCommit : java.util.Arrays.asList("a".repeat(40), null)) {
            var binding = new AnalysisModelBinding(AnalysisModelBinding.State.MODEL_UNCOMMITTED, "repo", "workspace",
                    "draft", recordedCommit, 4L, "WORKSPACE_REVISION", "c".repeat(64), "generation-A", "1",
                    Set.of("CP"), scope, null, Map.of(), List.of(), Set.of(), null);
            var submitted = command.withModelBinding(binding);
            var admitted = AnalysisOperationContexts.create("model-selection", submitted, moved);
            assertThat(admitted.authority().sourceCommit()).isEqualTo(recordedCommit);
            assertThat(admitted.authority().semanticModelSha256()).isEqualTo(recordedCommit == null ? binding.modelSha256() : null);
            assertThat(AnalysisOperationContexts.selectedView(submitted, moved).basedOnCommit()).isEqualTo(recordedCommit);
        }
    }

    @Test
    void missingHistoricalWorkbookStopsAtAdmission() {
        var unresolved = new AnalysisModelBinding(AnalysisModelBinding.State.CATALOGUE_UNRESOLVED,
                "repo", "workspace", "draft", "a".repeat(40), 1L, "GIT_CHECKPOINT", "c".repeat(64),
                "missing-workbook", null, Set.of(), command.analysisScope(), null, Map.of(), List.of(), Set.of(), null);
        assertThatThrownBy(() -> AnalysisRequestModelAdmission.capture((workspace, commit, revision, scope) -> unresolved,
                command.workspaceContext(), unresolved.commit(), 1L, command.analysisScope()))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class)
                .hasMessageContaining("409");
    }

    @Test
    void analyzeUsesExactDurableResultWithoutLocalScoringRelationsOrSecondEnrichment() {
        var architecture = mock(RequirementArchitectureViewService.class);
        var generator = mock(AnalysisRelationGenerator.class);
        var hypotheses = mock(HypothesisService.class);
        var metadata = mock(ArchitectureReportMetadataPort.class);
        var registry = mock(AnalysisProgressRegistry.class);
        var usecase = new AnalyzeRequirementUseCase(llm, budget, architecture, generator, hypotheses, views, metadata);
        ReflectionTestUtils.setField(usecase, "clusterExecution", execution);
        ReflectionTestUtils.setField(usecase, "analysisProgressRegistry", registry);
        when(views.resolveWorkspaceBranch("alice")).thenReturn("draft");
        when(views.getViewContext("alice", "draft", command.workspaceContext())).thenReturn(view);
        var result = new AnalysisResult(Map.of("CP", 66), List.of());
        result.setArchitectureView(new RequirementArchitectureView()); result.setViewContext(view);
        when(execution.execute(any(), eq(command), same(view), any())).thenAnswer(invocation -> {
            AnalysisOperationContext context = invocation.getArgument(0);
            assertThat(context.authority()).isEqualTo(new AnalysisSourceAuthority("repo", "workspace", "draft", "commit"));
            assertThat(context.requirement().matches(command.businessText())).isTrue();
            return result;
        });
        assertThat(usecase.analyze(command).analysisResult()).isSameAs(result);
        verify(budget).requireWithinBudget("requirement", "MOCK");
        verifyNoInteractions(architecture, generator, hypotheses, metadata, registry);
        verify(llm).requireProviderAdmissible(org.mockito.ArgumentMatchers.any(), anyBoolean());
        verifyNoMoreInteractions(llm);
    }

    @Test
    void clusteredProjectResultKeepsTheTargetAdmittedBeforeExecution() {
        var usecase = new AnalyzeRequirementUseCase(llm, budget, null, null, null, views, null);
        ReflectionTestUtils.setField(usecase, "clusterExecution", execution);
        var project = new AnalyzeRequirementCommand("requirement", false, 8, "MOCK", "alice",
                command.workspaceContext(), new AnalysisProvenance(1L, 2L, "snapshot", "portfolio:snapshot"),
                command.analysisScope()).withAnalysisReasonLength(AnalysisReasonLength.STANDARD);
        var context = AnalysisOperationContexts.create("project-analysis", project, view);
        var providers = mock(LlmProviderConfig.class);
        when(providers.isMockMode()).thenReturn(true);
        var admittedTarget = new AiTargetCatalogService(providers).activeTarget();
        when(budget.requireWithinBudget("requirement", "MOCK")).thenReturn(admittedTarget);
        var result = new AnalysisResult();
        when(execution.execute(eq(context), eq(project), same(view), any())).thenReturn(result);

        var recorded = usecase.analyze(project, context, view).analysisResult();

        assertThat(recorded.getAnalysisProviderId()).isEqualTo("MOCK");
        assertThat(recorded.getAnalysisModelName()).isEqualTo("taxonomy-deterministic-v1");

        result.setAnalysisProviderId("CUSTOM_OPENAI");
        result.setAnalysisModelName("model-recorded-at-execution");
        var retained = usecase.analyze(project, context, view).analysisResult();
        assertThat(retained.getAnalysisProviderId()).isEqualTo("CUSTOM_OPENAI");
        assertThat(retained.getAnalysisModelName()).isEqualTo("model-recorded-at-execution");
    }

    @Test
    void activeQuestionContinuationKeepsItsExistingCheckpointExecution() {
        var usecase = new AnalyzeRequirementUseCase(llm, budget, null, null, null, views, null);
        ReflectionTestUtils.setField(usecase, "clusterExecution", execution);
        var local = new AnalyzeRequirementCommand(command.businessText(), false, 8, "MOCK", command.username(),
                command.workspaceContext(), null, new AnalysisScope(Set.of("CP"), AnalysisMode.TAXONOMIES_ONLY));
        var result = new AnalysisResult(Map.of("CP", 66), List.of());
        when(llm.analyzeWithBudget(local.businessText(), local.analysisScope())).thenReturn(result);
        try (var checkpoint = new com.taxonomy.analysis.recovery.AnalysisCheckpointSession(
                mock(com.taxonomy.analysis.recovery.AnalysisCheckpointSession.Store.class))) {
            assertThat(usecase.analyze(local).analysisResult()).isSameAs(result);
        }
        verifyNoInteractions(execution);
        verify(llm).clearRequestProvider();
    }

    @Test
    void controllerSuppliedOperationIdentityIsPreserved() {
        var usecase = new AnalyzeRequirementUseCase(llm, budget, null, null, null, views, null);
        ReflectionTestUtils.setField(usecase, "clusterExecution", execution);
        var context = AnalysisOperationContexts.create("client-operation", command, view);
        var result = new AnalysisResult();
        when(execution.execute(eq(context), eq(command), eq(view), any())).thenReturn(result);
        assertThat(usecase.analyze(command, context, view).analysisResult()).isSameAs(result);
        verifyNoInteractions(views);
        verify(llm).requireProviderAdmissible(org.mockito.ArgumentMatchers.any(), anyBoolean());
        verifyNoMoreInteractions(llm);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.NullAndEmptySource
    void deliveryResumesRetainedAnalysisWithoutCapturingSourceOrReadingProviderSettings(String historicalModel) {
        var usecase = new AnalyzeRequirementUseCase(llm, budget, null, null, null, views, null);
        ReflectionTestUtils.setField(usecase, "clusterExecution", execution);
        var result = new AnalysisResult();
        result.setStatus("ERROR");
        result.setAnalysisModelName(historicalModel);
        var central = new WorkspaceContext("mail-owner", null, "main", "primary");
        var centralResume = new ClusterAnalysisExecution.ResumeScope("mail-owner", "primary", null, "main");
        when(execution.resumeUnpublished("mail-existing", centralResume, command.businessText()))
                .thenReturn(Optional.of(result));

        assertThat(usecase.analyzeUnpublished("mail-existing", central, command.businessText(),
                () -> { throw new AssertionError("An admitted operation must not be rebuilt"); }).analysisResult()).isSameAs(result);
        assertThat(result.getAnalysisModelName()).isEqualTo(historicalModel);
        assertThat(result.getAnalysisProviderId()).isNull();
        verifyNoInteractions(views, llm, budget);
    }

    @Test
    void deliveryOnlyAdmitsWhenTheLookupReturnsAnAbsentOperation() {
        var usecase = new AnalyzeRequirementUseCase(llm, budget, null, null, null, views, null);
        ReflectionTestUtils.setField(usecase, "clusterExecution", execution);
        when(execution.resumeUnpublished("mail-new", resumeScope, command.businessText()))
                .thenReturn(Optional.empty());
        when(views.getViewContext("alice", "draft", command.workspaceContext())).thenReturn(view);
        var result = new AnalysisResult();
        var context = AnalysisOperationContexts.create("mail-new", command, view);
        when(execution.execute(eq(context), eq(command), eq(view), any())).thenReturn(result);

        assertThat(usecase.analyzeUnpublished("mail-new", command.workspaceContext(), command.businessText(),
                () -> command).analysisResult()).isSameAs(result);

        var unavailable = new IllegalStateException("Durable state is unavailable");
        when(execution.resumeUnpublished("mail-existing", resumeScope, command.businessText()))
                .thenThrow(unavailable);
        assertThatThrownBy(() -> usecase.analyzeUnpublished("mail-existing", command.workspaceContext(), command.businessText(),
                () -> { throw new AssertionError("An unavailable lookup must never admit new work"); })).isSameAs(unavailable);
        verify(execution, times(1)).execute(any(), any(), any(), any());
    }

    @Test
    void streamForwardsPersistedSnapshotAndRestoresLocaleEvenWhenDetached() {
        var usecase = new StreamRequirementAnalysisUseCase(llm, budget);
        ReflectionTestUtils.setField(usecase, "clusterExecution", execution);
        var context = AnalysisOperationContexts.create("stream", command, view);
        var stream = new StreamRequirementAnalysisCommand(command.businessText(), "MOCK", Locale.GERMAN, command.analysisScope());
        var result = new AnalysisResult(Map.of("CP", 66), List.of()); result.setStatus("SUCCESS");
        var snapshot = new ClusterAnalysisStore.Snapshot("stream", ClusterAnalysisState.COMPLETED, 5, 1, 1, 0, 0, 1, 2, List.of(), result);
        var events = new ArrayList<AnalysisStreamEvent>();
        Locale before = LocaleContextHolder.getLocale();
        when(execution.execute(eq(context), eq(command), eq(view), any())).thenAnswer(i -> {
            assertThat(LocaleContextHolder.getLocale()).isEqualTo(Locale.GERMAN);
            i.<Consumer<ClusterAnalysisStore.Snapshot>>getArgument(3).accept(snapshot);
            return result;
        });
        usecase.stream(stream, context, command, view, events::add);
        assertThat(events).containsExactly(new AnalysisStreamEvent.DurableSnapshot(snapshot));
        assertThat(LocaleContextHolder.getLocale()).isEqualTo(before);
        assertThatThrownBy(() -> usecase.stream(stream, context, command, view,
                event -> { throw new ClusterAnalysisObservationDetachedException(); }))
                .isInstanceOf(ClusterAnalysisObservationDetachedException.class);
        assertThat(LocaleContextHolder.getLocale()).isEqualTo(before);
        verifyNoInteractions(llm);
    }
}
