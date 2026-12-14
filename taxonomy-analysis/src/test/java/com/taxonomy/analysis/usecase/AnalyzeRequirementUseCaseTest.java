package com.taxonomy.analysis.usecase;

import com.taxonomy.analysis.service.AiPromptBudgetPolicy;
import com.taxonomy.analysis.service.AiTargetCatalogService;
import com.taxonomy.analysis.service.LlmProviderConfig;
import com.taxonomy.analysis.service.AnalysisRelationGenerator;
import com.taxonomy.analysis.service.AnalysisStoppedException;
import com.taxonomy.analysis.service.LlmProvider;
import com.taxonomy.analysis.service.LlmService;
import com.taxonomy.analysis.service.LlmGateway;
import com.taxonomy.analysis.service.LlmGatewayRegistry;
import com.taxonomy.analysis.service.PromptBudgetExceededException;
import com.taxonomy.analysis.service.PromptTemplateService;
import com.taxonomy.analysis.service.SavedAnalysisService;
import com.taxonomy.architecture.service.RequirementArchitectureViewService;
import com.taxonomy.catalog.service.LocalEmbeddingService;
import com.taxonomy.catalog.service.TaxonomyService;
import com.taxonomy.dto.AnalysisCoverage;
import com.taxonomy.dto.AnalysisLanguage;
import com.taxonomy.dto.AnalysisRecoveryView;
import com.taxonomy.dto.RelationSearchModel;
import com.taxonomy.dto.RelationSearchProgress;
import com.taxonomy.dto.RelationSearchReport;
import com.taxonomy.dto.AnalysisProvenance;
import com.taxonomy.dto.AnalysisCopilotResult;
import com.taxonomy.dto.AnalysisResult;
import com.taxonomy.dto.AnalysisModelBinding;
import com.taxonomy.dto.ArchitectureFragmentMatch;
import com.taxonomy.dto.CandidateCohort;
import com.taxonomy.dto.CandidateRetrievalPlan;
import com.taxonomy.dto.NodeOrigin;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.reformulation.Statement.SourceSpan;
import com.taxonomy.catalog.snapshot.CatalogueSnapshotService;
import com.taxonomy.catalog.snapshot.CatalogueSourceIdentity;
import com.taxonomy.catalog.snapshot.FrozenCatalogueContext;
import com.taxonomy.catalog.snapshot.RootCatalogueSnapshot;
import com.taxonomy.dto.RelationHypothesisDto;
import com.taxonomy.dto.RequirementArchitectureView;
import com.taxonomy.dto.ViewContext;
import com.taxonomy.dto.TaxonomyNodeDto;
import com.taxonomy.architecture.service.ArchitectureReportMetadataPort;
import com.taxonomy.export.DiagramViewMetadata;
import com.taxonomy.export.DiagramSelectionConfig;
import com.taxonomy.relations.service.HypothesisService;
import com.taxonomy.versioning.service.RepositoryStateService;
import com.taxonomy.workspace.service.WorkspaceContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.BeforeEach;
import com.taxonomy.dto.AnalysisScope;
import com.taxonomy.dto.AnalysisMode;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AnalyzeRequirementUseCaseTest {

    @Mock
    private LlmService llmService;

    @Mock
    private AiPromptBudgetPolicy promptBudgetPolicy;

    @Mock
    private RequirementArchitectureViewService architectureViewService;

    @Mock
    private AnalysisRelationGenerator analysisRelationGenerator;

    @Mock
    private HypothesisService hypothesisService;

    @Mock
    private RepositoryStateService repositoryStateService;

    @Mock
    private ArchitectureReportMetadataPort preferencesService;

    @InjectMocks
    private AnalyzeRequirementUseCase useCase;

    @Mock private com.taxonomy.analysis.relations.RequirementRelationSearchService requirementRelationSearchService;

    @BeforeEach
    void injectOptionalRelationSearch() {
        org.springframework.test.util.ReflectionTestUtils.setField(useCase, "requirementRelationSearch", requirementRelationSearchService);
    }

    @Test
    void relationsExtensionUsesRetainedScoresAndNeverRunsNodeScoring() {
        var sourceNode = node("BP", null, "Business Processes", 0);
        sourceNode.setAnalysisRole("CATEGORY"); sourceNode.setClassificationConfidence(1d);
        var original = new AnalysisResult(Map.of("BP", 20d), List.of(sourceNode)); original.setStatus("SUCCESS");
        original.setCopilot(new AnalysisCopilotResult(1, "COMPLETED", null, null, null,
                List.of("Reports for the earlier node-only result")));
        original.setReasons(Map.of("BP", "Original explanation.\nKeep it exactly."));
        var view = new ViewContext("commit", "draft", null, false, false, false);
        original.setViewContext(view);
        var command = new AnalyzeRequirementCommand("requirement", false, 20, "MOCK", "alice",
                new WorkspaceContext("alice", "alice-ws", "draft"), null,
                new AnalysisScope(java.util.Set.of("BP"), AnalysisMode.FULL)).withRetainedAnalysis(original);
        when(repositoryStateService.getViewContext("alice", "draft", command.workspaceContext())).thenReturn(view);
        var snapshots = org.mockito.Mockito.mock(com.taxonomy.catalog.snapshot.CatalogueSnapshotService.class);
        org.springframework.test.util.ReflectionTestUtils.setField(useCase, "catalogueSnapshots", snapshots);
        when(snapshots.captureRoots(any(), any())).thenAnswer(call -> {
            var n = new com.taxonomy.catalog.model.TaxonomyNode(); n.setCode("BP"); n.setTaxonomyRoot("BP"); n.setNameEn("Business Processes"); n.setLevel(0);
            var unused = new com.taxonomy.catalog.provenance.CatalogueSourceJournal.InputReference(com.taxonomy.catalog.provenance.CatalogueSourceJournal.Use.NOT_RETAINED, null, 0);
            var provenance = new com.taxonomy.catalog.provenance.CatalogueSourceJournal.Snapshot("00000000-0000-0000-0000-000000000001", java.time.Instant.EPOCH,
                    unused, new com.taxonomy.catalog.provenance.CatalogueSourceJournal.InputReference(com.taxonomy.catalog.provenance.CatalogueSourceJournal.Use.NOT_USED, null, 0), unused);
            return List.of(new com.taxonomy.catalog.snapshot.RootCatalogueSnapshot(com.taxonomy.catalog.snapshot.RootCatalogueSnapshot.SCHEMA_VERSION, call.getArgument(0), "BP",
                    List.of(com.taxonomy.catalog.snapshot.RootCatalogueSnapshot.Node.capture(n,
                    new com.taxonomy.catalog.service.CatalogueOverlayService.NodeMetadata("CATEGORY", List.of(), 1, false, null), false)),
                    new com.taxonomy.catalog.service.CatalogueOverlayService.OverlayMetadata(false, "fixture", null, null, null, 0), provenance));
        });
        var progress = new com.taxonomy.analysis.service.AnalysisProgressRegistry(new org.springframework.core.env.StandardEnvironment());
        String operationId = java.util.UUID.randomUUID().toString();
        when(analysisRelationGenerator.generate(original.getScores())).thenAnswer(call -> {
            var snapshot = progress.snapshot(operationId, "alice", command.workspaceContext());
            assertThat(snapshot.nodeProgress()).as("Retained source coverage is visible during relation work").isNotNull();
            assertThat(snapshot.nodeProgress().assessed()).isEqualTo(1);
            assertThat(snapshot.nodeProgress().open()).isZero();
            assertThat(snapshot.calls()).as("Seeding source coverage does not fabricate provider calls").isEmpty();
            assertThat(snapshot.phase()).isEqualTo("RELATIONS");
            return List.of();
        });
        AnalysisResult extended;
        try (var run = progress.open(operationId, "alice", command.workspaceContext(), null)) {
            extended = useCase.analyze(command).analysisResult();
        }
        assertThat(extended.getRawScores()).containsExactlyEntriesOf(original.getRawScores());
        assertThat(extended.getCopilot()).as("Earlier reports do not describe newly extended relation evidence").isNull();
        assertThat(original.getCopilot()).as("The immutable source is preserved").isNotNull();
        assertThat(extended.getReasons()).containsExactlyEntriesOf(original.getReasons());
        verify(llmService, never()).analyzeWithBudget(any());
        verify(llmService, never()).analyzeWithBudget(any(), any());
        verify(analysisRelationGenerator).generate(original.getScores());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void localAnalysisBindsOnlyPreparedEvidenceAtTheAdmittedCommit(boolean projectionReady) {
        var roots = java.util.Set.of("BP");
        var scope = new AnalysisScope(roots, AnalysisMode.TAXONOMIES_ONLY);
        var workspace = new WorkspaceContext("alice", "work", "draft", "library");
        var model = new AnalysisModelBinding(AnalysisModelBinding.State.BRIEF_UNASSIGNED,
                "library", "work", "draft", "a".repeat(40), 6L, "GIT_CHECKPOINT", "a".repeat(64),
                "e06e72f0-aa75-49a8-aa31-9bd632bdf377", "library-v1", roots, scope, null,
                Map.of(), List.of(), java.util.Set.of(), null);
        var command = new AnalyzeRequirementCommand("Reading room", false, 20, "LOCAL_ONNX", "alice",
                workspace, null, scope).withModelBinding(model);
        var identity = new CatalogueSourceIdentity("library", "work", "draft", model.commit());
        var snapshots = org.mockito.Mockito.mock(CatalogueSnapshotService.class);
        org.springframework.test.util.ReflectionTestUtils.setField(useCase, "catalogueSnapshots", snapshots);
        var root = org.mockito.Mockito.mock(RootCatalogueSnapshot.class);
        when(root.rootCode()).thenReturn("BP");
        when(snapshots.captureRevision(identity, model.analysisCatalogueRevision(), java.util.Set.of())).thenReturn(List.of(root));
        when(llmService.getActiveProviderId()).thenReturn(com.taxonomy.analysis.service.LlmProvider.LOCAL_ONNX.id());
        when(llmService.isAvailable()).thenReturn(true);
        var prepared = org.mockito.Mockito.mock(RootCatalogueSnapshot.class);
        when(snapshots.prepareLocalScoring(identity, roots, List.of(root), "alice"))
                .thenReturn(projectionReady ? java.util.Optional.of(List.of(prepared)) : java.util.Optional.empty());
        if (!projectionReady) {
            assertThatThrownBy(() -> useCase.analyze(command))
                    .isInstanceOf(org.springframework.web.server.ResponseStatusException.class)
                    .hasMessageContaining("409 CONFLICT");
            verify(snapshots, never()).bind(any(), any(), any());
            verify(llmService, never()).analyzeWithBudget(any(), any());
            return;
        }
        var archived = org.mockito.Mockito.mock(FrozenCatalogueContext.Scope.class);
        when(snapshots.bind(identity, roots, List.of(prepared))).thenReturn(archived);
        var assessed = assessedBusinessProcess();
        when(llmService.analyzeWithBudget("Reading room", scope)).thenReturn(assessed);
        assertThat(useCase.analyze(command).analysisResult()).isSameAs(assessed);
        var order = org.mockito.Mockito.inOrder(snapshots, llmService, archived);
        order.verify(snapshots).bind(identity, roots, List.of(prepared));
        order.verify(llmService).analyzeWithBudget("Reading room", scope);
        order.verify(archived).close();
    }

    @Test
    void taxonomyOnlyScopeSkipsRelationsAndProjectsRetainedArchitecture() {
        var scope = new AnalysisScope(java.util.Set.of("BP"), AnalysisMode.TAXONOMIES_ONLY);
        var command = new AnalyzeRequirementCommand("requirement", true, 20, null, "alice",
                new WorkspaceContext("alice", "alice-ws", "draft"), null, scope);
        var evidence = assessedBusinessProcess();
        var viewContext = new ViewContext("commit", "draft", null, false, false, false);
        when(llmService.analyzeWithBudget("requirement", scope)).thenReturn(evidence);
        when(repositoryStateService.getViewContext("alice", "draft", command.workspaceContext())).thenReturn(viewContext);
        when(preferencesService.resolve()).thenReturn(DiagramViewMetadata.fromConfig(DiagramSelectionConfig.trace(), "trace"));
        var result = useCase.analyze(command).analysisResult();
        assertThat(result.getAnalysisScope()).isEqualTo(scope);
        assertThat(result.getProvisionalRelations()).isEmpty();
        assertThat(result.getRelationSearchReport()).isNull();
        // The explicitly requested view only projects retained assessments; no relation is inferred.
        assertThat(result.getStatus()).isEqualTo("SUCCESS");
        assertThat(result.getArchitectureView()).isNotNull();
        assertThat(result.getArchitectureView().getAnalysisStatus()).isEqualTo("SUCCESS");
        assertThat(result.getArchitectureView().getIncludedElements()).extracting("nodeCode")
                .containsExactly("BP-1017");
        assertThat(result.getArchitectureView().getIncludedRelationships()).isEmpty();
        assertThat(result.getRawScores()).containsExactlyEntriesOf(Map.of("BP-1017", 20d));
        assertThat(result.getViewContext()).isSameAs(viewContext);
        assertThat(result.getCopilot().state()).isEqualTo("SKIPPED_SCOPE");
        verifyNoInteractions(requirementRelationSearchService, analysisRelationGenerator, hypothesisService,
                architectureViewService);
        verify(llmService).requireProviderAdmissible(null, false);
        verify(llmService).analyzeWithBudget("requirement", scope);
        verify(llmService).clearRequestProvider();
    }

    @ParameterizedTest
    @CsvSource({"TIME_LIMIT,true,false", "CALL_BUDGET,true,false", "CANCELLED,false,false", "MEMORY_PRESSURE,false,false",
            "TIME_LIMIT,true,true", "CALL_BUDGET,true,true", "CANCELLED,false,true", "MEMORY_PRESSURE,false,true"})
    void designBudgetStopCanStillProjectFrozenOptionsWithoutAnotherProviderCall(
            AnalysisStoppedException.Reason reason, boolean expectOptions, boolean afterCandidateBase) {
        String text = "Users must sign in.";
        String method = "CATALOGUE_LEXICAL";
        var source = new SourceSpan(0, text.length(), text);
        var signIn = node("CR-1006", "CR", "Authentication", 4);
        signIn.setTaxonomyRoot("CR");
        signIn.setState("approved");
        signIn.setUuid("ba82b230-5e03-44bc-897a-ea5890dae4cb");
        var codes = List.of(signIn.getCode());
        var fragment = new ArchitectureFragmentMatch("CONTINUITY_ACCESS", ArchitectureFragmentMatch.VERSION,
                ArchitectureFragmentMatch.Status.SUGGESTED, List.of(new ArchitectureFragmentMatch.Role(
                        "signIn", true, ArchitectureFragmentMatch.Finding.PRESENT, source)),
                List.of(new ArchitectureFragmentMatch.Binding(signIn.getCode(), signIn.getUuid(), "signIn", signIn.getState())),
                List.of());
        var policy = CandidateRetrievalPlan.WORKFLOW_REVIEW_POLICY;
        var queries = CandidateRetrievalPlan.sourceSpans(text, policy).stream()
                .map(span -> new CandidateRetrievalPlan.Query(span, method, codes)).toList();
        var plan = new CandidateRetrievalPlan(policy, StableIdentityHash.sha256(text), queries.size(),
                codes, queries, Map.of(), List.of(fragment));
        var scope = new AnalysisScope(Set.of("CR"), AnalysisMode.FULL, true);
        var workspace = new WorkspaceContext("alice", "work", "draft", "library");
        var model = new AnalysisModelBinding(AnalysisModelBinding.State.BRIEF_UNASSIGNED,
                "library", "work", "draft", "a".repeat(40), 6L, "GIT_CHECKPOINT", "a".repeat(64),
                "e06e72f0-aa75-49a8-aa31-9bd632bdf377", "library-v1", scope.taxonomyRoots(), scope, null,
                Map.of(), List.of(), Set.of(), null);
        var command = new AnalyzeRequirementCommand(text, true, 20, "CUSTOM_OPENAI", "alice", workspace, null, scope)
                .withModelBinding(model).withCandidateCohort(new CandidateCohort(model.analysisCatalogueRevision(),
                        method, codes, Set.of(), null, Set.of(), plan));
        var snapshots = org.mockito.Mockito.mock(CatalogueSnapshotService.class);
        var root = org.mockito.Mockito.mock(RootCatalogueSnapshot.class);
        when(root.rootCode()).thenReturn("CR");
        when(snapshots.captureRevision(any(), eq(model.analysisCatalogueRevision()), anySet())).thenReturn(List.of(root));
        var design = org.mockito.Mockito.mock(FunctionalDesignAnalysis.class);
        org.springframework.test.util.ReflectionTestUtils.setField(useCase, "catalogueSnapshots", snapshots);
        org.springframework.test.util.ReflectionTestUtils.setField(useCase, "functionalDesign", design);
        if (!afterCandidateBase)
            org.mockito.Mockito.doThrow(new AnalysisStoppedException(reason)).when(design).complete(any(), any());
        when(preferencesService.resolve()).thenReturn(DiagramViewMetadata.fromConfig(DiagramSelectionConfig.trace(), "trace"));
        var candidateBaseReturned = new java.util.concurrent.atomic.AtomicBoolean();
        if (expectOptions || afterCandidateBase) when(llmService.unscoredCandidateBase(scope)).thenAnswer(call -> {
            candidateBaseReturned.set(true);
            return new AnalysisResult(Map.of(), List.of(signIn));
        });
        var stopped = new java.util.ArrayList<AnalysisStoppedException.Reason>();
        var providerCalls = new java.util.concurrent.atomic.AtomicInteger();
        var observer = new com.taxonomy.analysis.service.AnalysisRunControl.Observer() {
            public void checkpoint() {
                if (candidateBaseReturned.get() && reason == AnalysisStoppedException.Reason.CALL_BUDGET)
                    throw new AnalysisStoppedException(reason);
            }
            public void phase(String phase, String node) { }
            public long started(String provider, String node) { return providerCalls.incrementAndGet(); }
            public void completed(long id, com.taxonomy.dto.LlmCallDetail detail, long duration) { }
            public void failed(long id, String failure, long duration) { }
            public void stopped(AnalysisStoppedException.Reason value) { stopped.add(value); }
        };
        long mib = 1024L * 1024;
        var guard = new com.taxonomy.analysis.service.AnalysisMemoryGuard(
                new com.taxonomy.analysis.service.AnalysisMemoryGuard.Policy(80, 90, 16 * mib, 0, 1),
                () -> new com.taxonomy.analysis.service.AnalysisMemoryGuard.Sample(
                        (candidateBaseReturned.get() && reason == AnalysisStoppedException.Reason.MEMORY_PRESSURE ? 99 : 10) * mib,
                        100 * mib),
                () -> candidateBaseReturned.get() && reason == AnalysisStoppedException.Reason.TIME_LIMIT ? 1L : 0L);

        AnalysisResult result;
        try (var run = afterCandidateBase ? com.taxonomy.analysis.service.AnalysisRunControl.worker(observer,
                () -> candidateBaseReturned.get() && reason == AnalysisStoppedException.Reason.CANCELLED, guard) : null) {
            result = useCase.analyze(command).analysisResult();
        }
        if (afterCandidateBase) {
            assertThat(candidateBaseReturned).isTrue();
            assertThat(stopped).containsExactly(reason);
        }
        assertThat(providerCalls).hasValue(0);
        assertThat(result.getStatus()).isEqualTo("PARTIAL");
        assertThat(result.getErrorMessage()).startsWith(reason.name());
        assertThat(result.getRawScores()).isEmpty();
        assertThat(result.getArchitectureView().getIncludedRelationships()).isEmpty();
        if (expectOptions) {
            assertThat(result.getArchitectureView().getIncludedElements()).singleElement().satisfies(element -> {
                assertThat(element.getOrigin()).isEqualTo(NodeOrigin.FRAGMENT_PROPOSAL);
                assertThat(element.getFragmentProposal().evidence()).isEqualTo(source);
            });
        } else {
            if (!afterCandidateBase) verify(llmService, never()).unscoredCandidateBase(any());
            assertThat(result.getArchitectureView().getIncludedElements()).isEmpty();
        }
        verify(llmService, never()).analyzeWithBudget(any());
        verify(llmService, never()).analyzeWithBudget(any(), any());
        verifyNoInteractions(requirementRelationSearchService, analysisRelationGenerator, hypothesisService);
        if (afterCandidateBase) {
            // A stop must retain an existing measured projection, independently of new local options.
            var assessed = assessedBusinessProcess();
            assessed.setTree(List.of(assessed.getTree().getFirst(), signIn));
            var prior = PartialArchitectureProjection.complete(assessed, null, 20);
            var existing = prior.getIncludedElements().getFirst();
            assessed.setStatus("PARTIAL"); assessed.setErrorMessage(result.getErrorMessage());
            var projected = PartialArchitectureProjection.project(assessed, command, ignored -> prior);
            assertThat(projected.getIncludedElements()).contains(existing);
            assertThat(existing.getOrigin()).isEqualTo(NodeOrigin.DIRECT_SCORED);
            assertThat(existing.recordedRelevance()).isEqualTo(.2);
            assertThat(assessed.getRawScores()).containsExactlyEntriesOf(Map.of("BP-1017", 20d));
            assertThat(assessed.getStatus()).isEqualTo("PARTIAL");
            assertThat(assessed.getErrorMessage()).isEqualTo(result.getErrorMessage());
            assertThat(projected.getIncludedElements()).filteredOn(e -> e.getOrigin() == NodeOrigin.FRAGMENT_PROPOSAL)
                    .hasSize(expectOptions ? 1 : 0);
        }
    }

    @Test
    void clusterCallerCapturesTheAuthorizedBranchWithoutAnActiveWorkspace() {
        var cluster = org.mockito.Mockito.mock(com.taxonomy.analysis.cluster.ClusterAnalysisExecution.class);
        org.springframework.test.util.ReflectionTestUtils.setField(useCase, "clusterExecution", cluster);
        var selected = new WorkspaceContext("alice", "alice-ws", "main", "repository");
        var command = new AnalyzeRequirementCommand("requirement", false, 20, "MOCK", "alice",
                selected, null, new AnalysisScope(java.util.Set.of("CP"), AnalysisMode.TAXONOMIES_ONLY));
        var providers = org.mockito.Mockito.mock(LlmProviderConfig.class);
        when(providers.isMockMode()).thenReturn(true);
        var target = new AiTargetCatalogService(providers).activeTarget();
        when(promptBudgetPolicy.requireWithinBudget("requirement", "MOCK"))
                .thenReturn(target);
        when(repositoryStateService.getViewContext(org.mockito.ArgumentMatchers.eq("alice"),
                any(), org.mockito.ArgumentMatchers.eq(selected))).thenAnswer(i -> {
            String branch = i.getArgument(1);
            return new ViewContext("main".equals(branch) ? "main-commit" : null,
                    branch, null, false, false, false);
        });
        when(cluster.execute(any(), any(), any(), any())).thenAnswer(i -> {
            com.taxonomy.analysis.dag.AnalysisOperationContext operation = i.getArgument(0);
            ViewContext captured = i.getArgument(2);
            assertThat(operation.authority().branch()).isEqualTo("main");
            assertThat(operation.authority().sourceCommit()).isEqualTo("main-commit");
            assertThat(captured.basedOnBranch()).isEqualTo("main");
            var recorded = new AnalysisResult(Map.of("CP", 71d), List.of());
            recorded.setAnalysisOperationId(operation.operationId());
            recorded.setAnalysisProviderId("MOCK");
            return recorded;
        });

        var result = useCase.analyze(command).analysisResult();
        assertThat(result.getRawScores()).containsEntry("CP", 71d);
        assertThat(result.getAnalysisModelName()).as("Older durable results do not acquire a current server model").isNull();

        verify(repositoryStateService).getViewContext("alice", "main", selected);
        verify(repositoryStateService, never()).resolveWorkspaceBranch(any());
        verify(llmService).resolveAnalysisReasonLength(null);
        verify(llmService).requireProviderAdmissible(org.mockito.ArgumentMatchers.any(), anyBoolean());
        verifyNoMoreInteractions(llmService);
    }

    @Test
    void selectedFullScopeStillSearchesRelationsFromOnlySelectedScoringEvidence() {
        var scope = new AnalysisScope(java.util.Set.of("BP"), AnalysisMode.FULL);
        var command = new AnalyzeRequirementCommand("requirement", false, 20, null, "alice",
                new WorkspaceContext("alice", "alice-ws", "draft"), null, scope);
        var evidence = new AnalysisResult(Map.of("BP", 20d), List.of());
        var report = new com.taxonomy.dto.RelationSearchReport(1, com.taxonomy.identity.StableIdentityHash.sha256("requirement"),
                "test", List.of(), new com.taxonomy.dto.RelationSearchModel.Result(List.of(), List.of(), List.of(), 0, 0, 0),
                0, 0, 0, List.of(), "");
        when(llmService.analyzeWithBudget("requirement", scope)).thenReturn(evidence);
        when(requirementRelationSearchService.isEnabled()).thenReturn(true);
        when(requirementRelationSearchService.search("requirement", Map.of("BP", 20d))).thenReturn(report);
        var result = useCase.analyze(command).analysisResult();
        assertThat(result.getAnalysisScope()).isEqualTo(scope);
        assertThat(result.getRelationSearchReport()).isSameAs(report);
        assertThat(result.getRequirementEvidence().getOverview().unvisited()).isEqualTo(1);
        verify(requirementRelationSearchService).search("requirement", Map.of("BP", 20d));
        verifyNoInteractions(analysisRelationGenerator, hypothesisService, architectureViewService);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void primaryDiagnosticSeparatesFailedScoringFromAnUnstartedRelationSearch(boolean checkpointed) {
        var scope = new AnalysisScope(java.util.Set.of("IP"), AnalysisMode.FULL);
        var command = new AnalyzeRequirementCommand("Warnportal", false, 20, null, "alice",
                new WorkspaceContext("alice", "work", "draft"), null, scope).withAnalysisLanguage(AnalysisLanguage.GERMAN);
        var evidence = new AnalysisResult(Map.of("IP", 70), List.of());
        evidence.setStatus("PARTIAL");
        String failure = "Failed to parse LLM response: Requirement quote must occur verbatim in the original analysed text";
        evidence.setAnalysisCoverage(new AnalysisCoverage(Map.of(
                "IP-1000", unknown(checkpointed ? "FAILED:some-key" : "FAILED:" + failure),
                "IP-1001", unknown("BLOCKED_BY:IP-1000")), 0, 2, 2));
        if (checkpointed) {
            evidence.setRecovery(new AnalysisRecoveryView("id", 1L, "PAUSED", 0, 1, null,
                    List.of(new AnalysisRecoveryView.OpenQuestion("some-key", List.of("IP-1000"), failure, 1, false, false))));
        }
        var progress = new RelationSearchProgress(0, 0, 0, 0, 0, 0, 0, 64, 0,
                RelationSearchProgress.Step.PAUSED, null, List.of());
        var report = new RelationSearchReport(1, "hash", "policy", List.of(),
                new RelationSearchModel.Result(List.of(), List.of(), List.of(), 0, 0, 1), 0, 64, 1,
                List.of("ROOT_SOURCE_UNRESOLVED IP: identify a concrete contribution."), "", progress, List.of());
        when(llmService.analyzeWithBudget("Warnportal", scope)).thenReturn(evidence);
        when(requirementRelationSearchService.isEnabled()).thenReturn(true);
        when(requirementRelationSearchService.search("Warnportal", evidence.getScores())).thenReturn(report);

        var result = useCase.analyze(command).analysisResult();

        assertThat(result.getStatus()).isEqualTo("PARTIAL");
        assertThat(result.getErrorMessage()).contains("IP-1000", "Belegzitat", "unbewertet")
                .doesNotContain("RELATION_SEARCH_PARTIAL", "some-key", "0/64");
        assertThat(result.getWarnings()).anySatisfy(warning -> assertThat(warning)
                .startsWith("RELATION_SEARCH_PARTIAL:").contains("konkreter Beitrag").doesNotContain("0/64"));
        assertThat(result.getRelationSearchReport()).isSameAs(report);
        assertThat(result.getRequirementEvidence().getOverview().unvisited()).isEqualTo(1);
    }

    private static AnalysisCoverage.NodeAssessment unknown(String reason) {
        return new AnalysisCoverage.NodeAssessment(AnalysisCoverage.State.UNKNOWN, null, null,
                AnalysisCoverage.Descendants.UNASSESSED, reason);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void scoringClarificationIsPrimaryUnlessRelationBudgetNeedsItsContinuationDiagnostic(boolean budgetStopped) {
        var scope = new AnalysisScope(java.util.Set.of("IP"), AnalysisMode.FULL);
        var command = new AnalyzeRequirementCommand("Warnportal", false, 20, null, "alice",
                new WorkspaceContext("alice", "work", "draft"), null, scope);
        var evidence = new AnalysisResult(Map.of("IP", 70), List.of());
        evidence.setStatus("PARTIAL");
        evidence.setAnalysisCoverage(new AnalysisCoverage(Map.of("IP-1000", unknown("CLARIFICATION:Which role approves?")), 0, 1, 1));
        var report = new RelationSearchReport(1, "hash", "policy", List.of(),
                new RelationSearchModel.Result(List.of(), List.of(), List.of(), budgetStopped ? 2 : 0, 0, 1),
                budgetStopped ? 2 : 0, 2, 1, budgetStopped ? List.of() : List.of("ROOT_SOURCE_UNRESOLVED IP"),
                budgetStopped ? "CALL_BUDGET" : "");
        when(llmService.analyzeWithBudget("Warnportal", scope)).thenReturn(evidence);
        when(requirementRelationSearchService.isEnabled()).thenReturn(true);
        when(requirementRelationSearchService.search("Warnportal", evidence.getScores())).thenReturn(report);

        var result = useCase.analyze(command).analysisResult();

        assertThat(result.getStatus()).isEqualTo("PARTIAL");
        if (budgetStopped) assertThat(result.getErrorMessage()).startsWith("RELATION_SEARCH_PARTIAL: 2/2").contains("CALL_BUDGET");
        else assertThat(result.getErrorMessage()).contains("IP-1000", "Which role approves?").doesNotContain("0/2");
        assertThat(result.getRelationSearchReport()).isSameAs(report);
        assertThat(result.getRequirementEvidence().getOverview().unvisited()).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {"MEMORY_PRESSURE", "MEMORY_PRESSURE: completed evidence retained; no further model evaluations."})
    void recordedRelationInterruptionIsThePrimaryDiagnosticAndRetainsCompletedWork(String stop) {
        var scope = new AnalysisScope(java.util.Set.of("BP"), AnalysisMode.FULL);
        var command = new AnalyzeRequirementCommand("requirement", false, 20, null, "alice",
                new WorkspaceContext("alice", "work", "draft"), null, scope);
        var evidence = assessedBusinessProcess();
        var report = new RelationSearchReport(1, "hash", "policy", List.of(),
                new RelationSearchModel.Result(List.of(), List.of(), List.of(), 1, 0, 0), 1, 12, 0,
                List.of("SOURCE_LIMIT: 43 sources remain unassessed."), stop);
        when(llmService.analyzeWithBudget("requirement", scope)).thenReturn(evidence);
        when(requirementRelationSearchService.isEnabled()).thenReturn(true);
        when(requirementRelationSearchService.search("requirement", evidence.getScores())).thenReturn(report);

        var result = useCase.analyze(command).analysisResult();

        assertThat(result.getStatus()).isEqualTo("PARTIAL");
        assertThat(result.getErrorMessage()).startsWith("MEMORY_PRESSURE:");
        if (stop.contains(":")) assertThat(result.getErrorMessage()).isEqualTo(stop);
        assertThat(result.getRequirementEvidence().stopReason()).isEqualTo(result.getErrorMessage());
        assertThat(result.getWarnings()).anyMatch(warning -> warning.contains("1/12 evaluation attempts"));
        assertThat(result.getRelationSearchReport()).isSameAs(report);
        assertThat(result.getRawScores()).containsEntry("BP-1017", 20d);
    }

    @Test
    void cooperativeStopInsideTheRelationTaskKeepsPartialEvidenceAndProjectsOnlyRetainedAssessments() {
        var scope = new AnalysisScope(java.util.Set.of("BP"), AnalysisMode.FULL);
        var command = new AnalyzeRequirementCommand("requirement", true, 20, null, "alice",
                new WorkspaceContext("alice", "alice-ws", "draft"), null, scope);
        var evidence = assessedBusinessProcess();
        evidence.setStatus("SUCCESS");
        var viewContext = new ViewContext("commit", "draft", null, false, false, false);
        when(llmService.analyzeWithBudget("requirement", scope)).thenReturn(evidence);
        when(repositoryStateService.getViewContext("alice", "draft", command.workspaceContext())).thenReturn(viewContext);
        when(requirementRelationSearchService.isEnabled()).thenReturn(true);
        when(requirementRelationSearchService.search("requirement", Map.of("BP-1017", 20d))).thenThrow(
                new com.taxonomy.analysis.service.AnalysisStoppedException(
                        com.taxonomy.analysis.service.AnalysisStoppedException.Reason.CANCELLED));
        when(preferencesService.resolve()).thenReturn(DiagramViewMetadata.fromConfig(DiagramSelectionConfig.trace(), "trace"));

        var result = useCase.analyze(command).analysisResult();

        assertThat(result.getStatus()).isEqualTo("PARTIAL");
        assertThat(result.getErrorMessage()).startsWith("CANCELLED");
        assertThat(result.getArchitectureView()).isNotNull();
        assertThat(result.getArchitectureView().getAnalysisStatus()).isEqualTo("PARTIAL");
        assertThat(result.getArchitectureView().getIncludedElements()).extracting("nodeCode")
                .containsExactly("BP-1017");
        assertThat(result.getArchitectureView().getIncludedRelationships()).isEmpty();
        assertThat(result.getRawScores()).containsExactlyEntriesOf(Map.of("BP-1017", 20d));
        assertThat(result.getViewContext()).isSameAs(viewContext);
        verifyNoInteractions(architectureViewService);
        // Exact read authority is resolved once and reported on the result.
        verify(repositoryStateService, org.mockito.Mockito.times(1))
                .getViewContext("alice", "draft", command.workspaceContext());
        verify(llmService).requireProviderAdmissible(null, false);
        verify(llmService).analyzeWithBudget("requirement", scope);
        verify(requirementRelationSearchService).search("requirement", Map.of("BP-1017", 20d));
        assertThat(com.taxonomy.analysis.dag.inprocess.InProcessAnalysisOperation.current()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"evidence", "partial", "rendering-fallback"})
    void finalWorkingViewRetainsExactSubmittedTextAcrossAssemblyPaths(String path) {
        String source = "  Original submitted input\nÜnicode: Österreich.  ";
        var scope = new AnalysisScope(java.util.Set.of("BP"),
                path.equals("evidence") ? AnalysisMode.FULL : AnalysisMode.TAXONOMIES_ONLY);
        var command = new AnalyzeRequirementCommand(source, true, 20, null, "alice",
                new WorkspaceContext("alice", "alice-ws", "draft"), null, scope);
        var assessment = assessedBusinessProcess();
        if (path.equals("partial")) assessment.setStatus("PARTIAL");
        when(llmService.analyzeWithBudget(source, scope)).thenReturn(assessment);
        when(repositoryStateService.getViewContext("alice", "draft", command.workspaceContext()))
                .thenReturn(new ViewContext("commit", "draft", null, false, false, false));
        if (path.equals("evidence")) {
            var report = new com.taxonomy.dto.RelationSearchReport(1, com.taxonomy.identity.StableIdentityHash.sha256(source), "fixture", List.of(),
                    new com.taxonomy.dto.RelationSearchModel.Result(List.of(), List.of(), List.of(), 0, 0, 1),
                    0, 2, 1, List.of(), "");
            when(requirementRelationSearchService.isEnabled()).thenReturn(true);
            when(requirementRelationSearchService.search(source, assessment.getScores())).thenReturn(report);
            when(architectureViewService.buildFromEvidence(eq(assessment.getScores()), eq(assessment.getScoreDetails()),
                    eq(20), eq(report), anySet(), eq(source)))
                    .thenReturn(new RequirementArchitectureView());
        }
        if (path.equals("rendering-fallback")) when(preferencesService.resolve()).thenThrow(new IllegalStateException("fixture metadata unavailable"));
        else when(preferencesService.resolve()).thenReturn(DiagramViewMetadata.fromConfig(DiagramSelectionConfig.trace(), "trace"));

        var result = useCase.analyze(command).analysisResult();

        assertThat(result.getArchitectureView()).isNotNull();
        assertThat(result.getArchitectureView().getOriginalRequirementText()).isEqualTo(source);
        assertThat(result.getRawScores()).containsExactlyEntriesOf(Map.of("BP-1017", 20d));
        if (!path.equals("evidence")) verifyNoInteractions(architectureViewService);
        else verify(architectureViewService).buildFromEvidence(eq(assessment.getScores()), eq(assessment.getScoreDetails()),
                eq(20), eq(assessment.getRelationSearchReport()), anySet(), eq(source));
        verify(llmService).analyzeWithBudget(source, scope);
        verify(llmService, never()).analyzeWithBudget(any());
    }

    private static AnalysisResult assessedBusinessProcess() {
        var root = node("BP-1000", null, "Business Processes", 1);
        var support = node("BP-1327", "BP-1000", "Enable", 2);
        var analysis = node("BP-1060", "BP-1327", "Analytical Support", 3);
        var assessed = node("BP-1017", "BP-1060", "Acquire Data", 4);
        root.getChildren().add(support);
        support.getChildren().add(analysis);
        analysis.getChildren().add(assessed);
        var result = new AnalysisResult(Map.of("BP-1017", 20d), List.of(root));
        result.setStatus("SUCCESS");
        return result;
    }

    private static TaxonomyNodeDto node(String code, String parentCode, String name, int level) {
        var node = new TaxonomyNodeDto();
        node.setCode(code); node.setTaxonomyRoot("BP"); node.setParentCode(parentCode);
        node.setNameEn(name); node.setLevel(level);
        return node;
    }

    @Test
    void analyzeCoordinatesScoringPersistenceArchitectureMetadataAndViewContext() {
        AnalyzeRequirementCommand command = new AnalyzeRequirementCommand(
                "Need secure voice comms", true, 7, "gemini",
                "alice", new WorkspaceContext("alice", "alice-ws", "draft"));
        AnalysisResult analysisResult = new AnalysisResult();
        analysisResult.setScores(Map.of("CP", 80d, "CR", 70d));
        analysisResult.setStatus("SUCCESS");

        List<RelationHypothesisDto> provisionalRelations = List.of(
                new RelationHypothesisDto("CP", "Capabilities", "CR", "Communications",
                        "REALIZES", 0.56, "compatibility matrix"));
        RequirementArchitectureView architectureView = new RequirementArchitectureView();
        ViewContext viewContext = new ViewContext("abc123", "draft", Instant.now(), true, false, false);

        when(llmService.analyzeWithBudget(command.businessText())).thenReturn(analysisResult);
        when(analysisRelationGenerator.generate(analysisResult.getScores())).thenReturn(provisionalRelations);
        when(architectureViewService.build(
                analysisResult.getScores(),
                command.businessText(),
                command.maxArchitectureNodes(),
                provisionalRelations)).thenReturn(architectureView);
        when(preferencesService.resolve()).thenReturn(DiagramViewMetadata.fromConfig(DiagramSelectionConfig.trace(), "trace"));
        when(repositoryStateService.getViewContext("alice", "draft", command.workspaceContext())).thenReturn(viewContext);

        AnalyzeRequirementResult result = useCase.analyze(command);

        assertThat(result.analysisResult()).isSameAs(analysisResult);
        assertThat(analysisResult.getProvisionalRelations()).isEqualTo(provisionalRelations);
        assertThat(analysisResult.getArchitectureView()).isSameAs(architectureView);
        assertThat(architectureView.getViewTitle()).isEqualTo("archview.policy.title.trace");
        assertThat(architectureView.getViewDescription()).isEqualTo("archview.policy.desc.trace");
        assertThat(architectureView.isContainmentEnabled()).isFalse();
        assertThat(architectureView.getActiveRules()).isEmpty();
        assertThat(analysisResult.getViewContext()).isSameAs(viewContext);

        verify(promptBudgetPolicy).requireWithinBudget(
                command.businessText(), command.provider());
        verify(llmService).setRequestProviderId(LlmProvider.GEMINI.id());
        verify(hypothesisService).persistFromAnalysis(
                provisionalRelations, null, command.workspaceContext());
        verify(llmService).clearRequestProvider();
    }

    @ParameterizedTest
    @CsvSource({"false,false", "true,false", "true,true"})
    void adHocAnalysisRecordsItsResolvedModelAndPreservesAnExecutionIdentity(
            boolean providerRecorded, boolean modelRecorded) {
        var scope = new AnalysisScope(java.util.Set.of("BP"), AnalysisMode.TAXONOMIES_ONLY);
        var workspace = new WorkspaceContext("alice", "alice-ws", "draft");
        var command = new AnalyzeRequirementCommand("requirement", false, 20, "CUSTOM_OPENAI",
                "alice", workspace, null, scope);
        var evidence = assessedBusinessProcess();
        if (providerRecorded) evidence.setAnalysisProviderId("CUSTOM_OPENAI");
        if (modelRecorded) evidence.setAnalysisModelName("Original/recorded-model");
        var providers = org.mockito.Mockito.mock(LlmProviderConfig.class);
        when(providers.getActiveProviderId()).thenReturn(LlmProvider.CUSTOM_OPENAI.id());
        when(providers.getOpenAiCompatibleModel(LlmProvider.CUSTOM_OPENAI)).thenReturn("Qwen/selected-model");
        var target = new AiTargetCatalogService(providers).activeTarget();
        when(promptBudgetPolicy.requireWithinBudget("requirement", "CUSTOM_OPENAI")).thenReturn(target);
        when(llmService.analyzeWithBudget("requirement", scope)).thenReturn(evidence);
        when(repositoryStateService.getViewContext("alice", "draft", workspace))
                .thenReturn(new ViewContext("abc123", "draft", Instant.EPOCH, false, false, false));

        var result = useCase.analyze(command).analysisResult();

        assertThat(result.getAnalysisProviderId()).isEqualTo("CUSTOM_OPENAI");
        assertThat(result.getAnalysisModelName()).isEqualTo(modelRecorded
                ? "Original/recorded-model" : "Qwen/selected-model");
    }

    @Test
    void inProcessMockExecutionDoesNotClaimTheRequestedGeminiModel() {
        var fixture = inProcessProviderFixture();

        var result = fixture.useCase().analyze(fixture.command()).analysisResult();

        assertThat(result.getStatus()).isEqualTo("SUCCESS");
        assertThat(result.getRawScores()).containsExactlyEntriesOf(Map.of("CP", 58d));
        assertThat(result.getProvider()).isEqualTo("Mock");
        verifyNoInteractions(fixture.gateways(), fixture.embedding());
        assertThat(result.getAnalysisProviderId()).isEqualTo("MOCK");
        assertThat(result.getAnalysisModelName()).isEqualTo("taxonomy-deterministic-v1");
        assertThat(fixture.providers().isMockMode()).isTrue();
        assertThat(fixture.providers().getActiveProviderId()).isEqualTo(LlmProvider.OPENAI.id());
    }

    @Test
    void inProcessExplicitGeminiBindingKeepsItsExecutedRemoteIdentity() {
        var fixture = inProcessProviderFixture();
        var gateway = org.mockito.Mockito.mock(LlmGateway.class);
        when(fixture.gateways().getGatewayById(LlmProvider.GEMINI.id())).thenReturn(gateway);
        when(fixture.templates().renderRootPrompt(eq("CP"), eq(fixture.command().businessText()), any()))
                .thenReturn("Assess the frozen capability root");
        when(gateway.sendHttpRequest("Assess the frozen capability root", "test-key")).thenReturn("remote-response");
        when(gateway.extractResponseText("remote-response")).thenReturn("{\"CP\":75}");

        AnalysisResult result;
        try (var binding = fixture.providers().withRequestProvider("GEMINI", null)) {
            result = fixture.useCase().analyze(fixture.command()).analysisResult();
        }

        assertThat(result.getStatus()).isEqualTo("SUCCESS");
        assertThat(result.getRawScores()).containsExactlyEntriesOf(Map.of("CP", 75d));
        assertThat(result.getProvider()).isEqualTo("Gemini");
        assertThat(result.getAnalysisProviderId()).isEqualTo("GEMINI");
        assertThat(result.getAnalysisModelName()).isEqualTo("gemini-3-flash-preview");
        verify(gateway).sendHttpRequest("Assess the frozen capability root", "test-key");
        verifyNoInteractions(fixture.embedding());
        assertThat(fixture.providers().isMockMode()).isTrue();
        assertThat(fixture.providers().getActiveProviderId()).isEqualTo(LlmProvider.OPENAI.id());
    }

    @Test
    void clusterAdmissionKeepsTheRequestedRemoteBudgetDespiteCoordinatorMockMode() {
        var embedding = org.mockito.Mockito.mock(LocalEmbeddingService.class);
        var providers = new LlmProviderConfig(embedding);
        org.springframework.test.util.ReflectionTestUtils.setField(providers, "llmMock", true);
        org.springframework.test.util.ReflectionTestUtils.setField(providers, "customLlmUrl", "https://provider.invalid/chat/completions");
        org.springframework.test.util.ReflectionTestUtils.setField(providers, "customLlmModel", "small-context-model");
        org.springframework.test.util.ReflectionTestUtils.setField(providers, "customLlmContextWindowTokens", 8);
        org.springframework.test.util.ReflectionTestUtils.setField(providers, "customLlmMaxOutputTokens", 4);
        var gateways = org.mockito.Mockito.mock(LlmGatewayRegistry.class);
        var actualLlm = new LlmService(providers, gateways, new tools.jackson.databind.ObjectMapper(),
                org.mockito.Mockito.mock(TaxonomyService.class), org.mockito.Mockito.mock(PromptTemplateService.class),
                embedding, org.mockito.Mockito.mock(SavedAnalysisService.class));
        var actualUseCase = new AnalyzeRequirementUseCase(actualLlm,
                new AiPromptBudgetPolicy(new AiTargetCatalogService(providers)), architectureViewService,
                analysisRelationGenerator, hypothesisService, repositoryStateService, preferencesService);
        var cluster = org.mockito.Mockito.mock(com.taxonomy.analysis.cluster.ClusterAnalysisExecution.class);
        org.springframework.test.util.ReflectionTestUtils.setField(actualUseCase, "clusterExecution", cluster);
        var command = new AnalyzeRequirementCommand("Need secure voice comms", false, 20, "CUSTOM_OPENAI", "alice",
                new WorkspaceContext("alice", "alice-ws", "draft"), null,
                new AnalysisScope(java.util.Set.of("CP"), AnalysisMode.TAXONOMIES_ONLY));
        var view = new ViewContext("abc123", "draft", Instant.EPOCH, false, false, false);
        var context = AnalysisOperationContexts.create("remote-budget", command, view);

        assertThatThrownBy(() -> actualUseCase.analyze(command, context, view))
                .isInstanceOfSatisfying(PromptBudgetExceededException.class, failure ->
                        assertThat(failure.getMaxInputCharacters()).isEqualTo(16));

        verifyNoInteractions(cluster, gateways, embedding);
    }

    private InProcessProviderFixture inProcessProviderFixture() {
        var embedding = org.mockito.Mockito.mock(LocalEmbeddingService.class);
        var providers = new LlmProviderConfig(embedding);
        org.springframework.test.util.ReflectionTestUtils.setField(providers, "llmMock", true);
        org.springframework.test.util.ReflectionTestUtils.setField(providers, "llmProviderConfig", "OPENAI");
        org.springframework.test.util.ReflectionTestUtils.setField(providers, "geminiApiKey", "test-key");
        var gateways = org.mockito.Mockito.mock(LlmGatewayRegistry.class);
        var taxonomy = org.mockito.Mockito.mock(TaxonomyService.class);
        var root = new com.taxonomy.catalog.model.TaxonomyNode();
        root.setCode("CP"); root.setTaxonomyRoot("CP"); root.setNameEn("Capability packages"); root.setLevel(0);
        var tree = node("CP", null, "Capability packages", 0);
        when(taxonomy.getRootNodes()).thenReturn(List.of(root));
        when(taxonomy.getFullTree()).thenReturn(List.of(tree));
        when(taxonomy.applyScores(eq(tree), any())).thenReturn(tree);
        var templates = org.mockito.Mockito.mock(PromptTemplateService.class);
        var actualLlm = new LlmService(providers, gateways, new tools.jackson.databind.ObjectMapper(), taxonomy,
                templates, embedding, org.mockito.Mockito.mock(SavedAnalysisService.class));
        var actualUseCase = new AnalyzeRequirementUseCase(actualLlm,
                new AiPromptBudgetPolicy(new AiTargetCatalogService(providers)), architectureViewService,
                analysisRelationGenerator, hypothesisService, repositoryStateService, preferencesService);
        var workspace = new WorkspaceContext("alice", "alice-ws", "draft");
        var command = new AnalyzeRequirementCommand("Need secure voice comms", false, 20, "GEMINI", "alice",
                workspace, null, new AnalysisScope(java.util.Set.of("CP"), AnalysisMode.TAXONOMIES_ONLY));
        when(repositoryStateService.getViewContext("alice", "draft", workspace))
                .thenReturn(new ViewContext("abc123", "draft", Instant.EPOCH, false, false, false));
        return new InProcessProviderFixture(actualUseCase, command, providers, gateways, templates, embedding);
    }

    private record InProcessProviderFixture(AnalyzeRequirementUseCase useCase, AnalyzeRequirementCommand command,
            LlmProviderConfig providers, LlmGatewayRegistry gateways, PromptTemplateService templates,
            LocalEmbeddingService embedding) { }

    @ParameterizedTest
    @CsvSource(nullValues = "omitted", value = {
            "MOCK,unused,taxonomy-deterministic-v1",
            "CUSTOM_OPENAI,Qwen/Qwen2.5-1.5B-Instruct,Qwen/Qwen2.5-1.5B-Instruct",
            "CUSTOM_OPENAI,/private/models/model.gguf,omitted"})
    void projectAnalysisKeepsAdmittedTargetAndDefersHypothesisPersistence(
            String provider, String configuredModel, String publicModel) {
        WorkspaceContext workspace = new WorkspaceContext("alice", "alice-ws", "draft");
        AnalyzeRequirementCommand command = new AnalyzeRequirementCommand(
                "Need secure voice comms",
                false,
                20,
                null,
                "alice",
                workspace,
                new AnalysisProvenance(
                        41L,
                        7L,
                        "snapshot-1",
                        "portfolio:snapshot-1"));
        AnalysisResult analysisResult = new AnalysisResult();
        analysisResult.setScores(Map.of("CP", 80d, "CR", 70d));
        List<RelationHypothesisDto> provisionalRelations = List.of(
                new RelationHypothesisDto("CP", "Capabilities", "CR", "Communications",
                        "REALIZES", 0.56, "compatibility matrix"));
        ViewContext viewContext = new ViewContext(
                "abc123", "draft", Instant.now(), true, false, false);

        var providers = org.mockito.Mockito.mock(LlmProviderConfig.class);
        if ("MOCK".equals(provider)) {
            when(providers.isMockMode()).thenReturn(true);
        } else {
            when(providers.getActiveProviderId()).thenReturn(LlmProvider.CUSTOM_OPENAI.id());
            when(providers.getOpenAiCompatibleModel(LlmProvider.CUSTOM_OPENAI)).thenReturn(configuredModel);
        }
        var target = new AiTargetCatalogService(providers).activeTarget();
        when(promptBudgetPolicy.requireWithinBudget(command.businessText(), command.provider())).thenReturn(target);
        when(llmService.analyzeWithBudget(command.businessText())).thenReturn(analysisResult);
        when(analysisRelationGenerator.generate(analysisResult.getScores()))
                .thenReturn(provisionalRelations);
        when(repositoryStateService.getViewContext("alice", "draft", workspace))
                .thenReturn(viewContext);

        AnalyzeRequirementResult result = useCase.analyze(command);

        assertThat(result.analysisResult().getAnalysisProviderId()).isEqualTo(provider);
        assertThat(result.analysisResult().getAnalysisModelName()).isEqualTo(publicModel);
        assertThat(result.analysisResult().getProvisionalRelations())
                .isEqualTo(provisionalRelations);
        assertThat(result.analysisResult().getViewContext()).isSameAs(viewContext);
        verify(promptBudgetPolicy).requireWithinBudget(
                command.businessText(), command.provider());
        verify(hypothesisService, never()).persistFromAnalysis(
                any(), any(), any(WorkspaceContext.class));
        verifyNoInteractions(architectureViewService, preferencesService);
        verify(llmService).clearRequestProvider();
    }

    @Test
    void analyzeSkipsPersistenceAndArchitectureViewWhenNotApplicable() {
        AnalyzeRequirementCommand command = new AnalyzeRequirementCommand(
                "Need secure voice comms", false, 20, null,
                "alice", new WorkspaceContext("alice", "alice-ws", "draft"));
        AnalysisResult analysisResult = new AnalysisResult();
        analysisResult.setScores(Map.of("CP", 80d));
        ViewContext viewContext = new ViewContext("abc123", "draft", Instant.now(), true, false, false);

        when(llmService.analyzeWithBudget(command.businessText())).thenReturn(analysisResult);
        when(analysisRelationGenerator.generate(analysisResult.getScores())).thenReturn(List.of());
        when(repositoryStateService.getViewContext("alice", "draft", command.workspaceContext())).thenReturn(viewContext);

        AnalyzeRequirementResult result = useCase.analyze(command);

        assertThat(result.analysisResult().getArchitectureView()).isNull();
        assertThat(result.analysisResult().getProvisionalRelations()).isEmpty();
        verify(promptBudgetPolicy).requireWithinBudget(
                command.businessText(), command.provider());
        verify(hypothesisService, never()).persistFromAnalysis(
                any(), any(), any(WorkspaceContext.class));
        verifyNoInteractions(architectureViewService, preferencesService);
        verify(llmService).clearRequestProvider();
    }

    @Test
    void analyzeClearsProviderOverrideWhenProviderIsUnknown() {
        org.mockito.Mockito.doThrow(new IllegalArgumentException("No executable LLM provider registered"))
                .when(llmService).setRequestProviderId(new com.taxonomy.extension.api.llm.ProviderId("unknown"));
        AnalyzeRequirementCommand command = new AnalyzeRequirementCommand(
                "Need secure voice comms", false, 20, "unknown",
                "alice", WorkspaceContext.SHARED);

        assertThatThrownBy(() -> useCase.analyze(command))
                .isInstanceOf(UnknownAnalysisProviderException.class)
                .hasMessage("Unknown provider: unknown");

        verify(llmService).clearRequestProvider();
        verifyNoInteractions(promptBudgetPolicy, analysisRelationGenerator,
                architectureViewService, hypothesisService,
                repositoryStateService, preferencesService);
    }

    @Test
    void analyzeUsesTheExplicitSharedContextForViewResolution() {
        AnalyzeRequirementCommand command = new AnalyzeRequirementCommand(
                "Need secure voice comms", false, 20, null,
                "alice", WorkspaceContext.SHARED);
        AnalysisResult analysisResult = new AnalysisResult();
        analysisResult.setScores(Map.of("CP", 80d));
        ViewContext viewContext = new ViewContext(null, "draft", null, true, false, false);

        when(llmService.analyzeWithBudget(command.businessText())).thenReturn(analysisResult);
        when(analysisRelationGenerator.generate(analysisResult.getScores())).thenReturn(List.of());
        when(repositoryStateService.getViewContext("system", "draft", WorkspaceContext.SHARED)).thenReturn(viewContext);

        AnalyzeRequirementResult result = useCase.analyze(command);

        assertThat(result.analysisResult().getViewContext()).isSameAs(viewContext);
        verify(promptBudgetPolicy).requireWithinBudget(
                command.businessText(), command.provider());
        verify(repositoryStateService, never()).resolveWorkspaceBranch(any());
        verify(repositoryStateService).getViewContext("system", "draft", WorkspaceContext.SHARED);
        verify(llmService).clearRequestProvider();
    }
}
