package com.taxonomy.analysis.cluster;

import com.taxonomy.analysis.dag.*;
import com.taxonomy.analysis.service.*;
import com.taxonomy.analysis.usecase.AnalyzeRequirementCommand;
import com.taxonomy.analysis.usecase.FunctionalDesignAnalysis;
import com.taxonomy.catalog.provenance.CatalogueSourceJournal;
import com.taxonomy.catalog.repository.TaxonomyNodeRepository;
import com.taxonomy.catalog.service.CatalogueOverlayService;
import com.taxonomy.catalog.service.LocalEmbeddingService;
import com.taxonomy.catalog.snapshot.*;
import com.taxonomy.dto.*;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Real task admission, ownership, progress persistence and aggregation; no external provider calls. */
class FunctionalDesignClusterProgressTest {
    private static final String SOURCE = "A clerk sends the map to an editor.";
    private static final TaxonomyShardRoot CP = TaxonomyShardRoot.of("CP"), IP = TaxonomyShardRoot.of("IP");
    private static final String ANSWER = """
            {"steps":[{"id":"S1","passage":1,"actor":"A clerk","role":"sender","action":"Send the map",
             "object":"the map","inputState":"Map ready","outputState":"Map delivered","condition":"","kind":"FUNCTION"}],
             "transfers":[],"gaps":[]}
            """;

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void firstSourceWorkerRetainsItsDesignAcrossRedeliveryAndOtherRootsDoNotAskAgain(boolean candidates) {
        try (var fixture = new Fixture(candidates, false)) {
            var task = fixture.db.task(CP);
            var first = fixture.worker.score(fixture.store.start(task), task, () -> false);
            // The provider response and validated source progress committed, but the scoring task's effect did not.
            var redelivery = fixture.worker.score(fixture.store.start(task), task, () -> false);
            assertThat(redelivery.getFunctionalDesign()).isEqualTo(first.getFunctionalDesign());
            fixture.store.accept(fixture.db.complete(task, redelivery));
            var next = fixture.db.task(IP);
            fixture.store.accept(fixture.db.complete(next, fixture.worker.score(fixture.store.start(next), next, () -> false)));

            assertThat(fixture.order).containsExactly("design", "CP", "CP", "IP");
            assertThat(fixture.store.rootResults(fixture.context).getFunctionalDesign()).isEqualTo(first.getFunctionalDesign());
            assertThat(fixture.store.callDiagnostics().summaries(fixture.context).calls())
                    .singleElement().satisfies(call -> assertThat(call.node()).isEqualTo("FUNCTIONAL_DESIGN"));
            verify(fixture.llm).callLlmRaw(anyString(), any());
        }
    }

    @Test
    void retainedCandidateSourceGetsItsMissingDesignWithoutRescoringTheCanonicalNodes() {
        try (var fixture = new Fixture(true, true)) {
            var task = fixture.db.task(CP);
            var result = fixture.worker.score(fixture.store.start(task), task, () -> false);
            fixture.store.accept(fixture.db.complete(task, result));

            var aggregate = fixture.store.rootResults(fixture.context);
            assertThat(fixture.order).containsExactly("design");
            assertThat(aggregate.getRawScores()).containsExactlyInAnyOrderEntriesOf(Map.of("CP", 70d, "IP", 60d));
            assertThat(aggregate.getFunctionalDesign().matches(SOURCE)).isTrue();
            assertThat(aggregate.getFunctionalDesign().unassessedSources()).isEmpty();
            assertThat(aggregate.getFunctionalDesign().steps()).hasSize(1);
            verify(fixture.llm, never()).analyzeWithBudget(anyString(), any());
            verify(fixture.llm, never()).unscoredCandidateBase(any());
        }
    }

    @Test
    void distributedContinuationKeepsItsExistingQuestionOwnerPlanningForRetainedQuestions() {
        try (var fixture = new Fixture(true, true, true)) {
            var task = fixture.db.task(CP);
            var result = fixture.worker.score(fixture.store.start(task), task, () -> false);
            fixture.store.accept(fixture.db.complete(task, result));
            assertThat(fixture.order).containsExactly("design");
            assertThat(result.getFunctionalDesign().steps()).hasSize(1);
            assertThat(result.getFunctionalDesign().clarifications()).extracting(FunctionalDesign.Clarification::question)
                    .containsExactly("Who confirms that the map was received?");
            assertThat(result.getFunctionalDesign().status()).isEqualTo(FunctionalDesign.Status.PARTIAL);
            verify(fixture.llm).callLlmRaw(anyString(), any());
            verify(fixture.llm, never()).analyzeWithBudget(anyString(), any());
        }
    }

    @Test
    void cancellationKeepsCommittedFunctionalProgressEvenBeforeTheRootEffectAndPreventsRedeliveryCalls() {
        try (var fixture = new Fixture(false, false)) {
            var task = fixture.db.task(CP);
            var result = fixture.worker.score(fixture.store.start(task), task, () -> false);
            fixture.store.cancel(fixture.context);
            var cancelled = fixture.store.snapshot(fixture.context);
            assertThat(cancelled.state()).isEqualTo(ClusterAnalysisState.CANCELLED);
            assertThat(cancelled.result().getFunctionalDesign()).isEqualTo(result.getFunctionalDesign());
            var signals = new ClusterAnalysisSignals();
            var delivery = new ClusterAnalysisService(fixture.store, fixture.worker, signals).prepare(task);
            assertThat(delivery.completion().outcome()).isEqualTo(AnalysisTaskOutcome.STOPPED);
            verify(fixture.llm).callLlmRaw(anyString(), any());
        }
    }

    @Test
    void anAlreadyCancelledWorkerCannotStartTheFunctionalProviderCall() {
        try (var fixture = new Fixture(false, false)) {
            var task = fixture.db.task(CP);
            var input = fixture.store.start(task);
            assertThatThrownBy(() -> fixture.worker.score(input, task, () -> true))
                    .isInstanceOfSatisfying(AnalysisStoppedException.class,
                            stopped -> assertThat(stopped.reason()).isEqualTo(AnalysisStoppedException.Reason.CANCELLED));
            verify(fixture.llm, never()).callLlmRaw(anyString(), any());
            verify(fixture.llm, never()).analyzeWithBudget(anyString(), any());
        }
    }

    @Test
    void restoringAnInterruptedWorkerKeepsItsAlreadyAcceptedFunctionalSources() {
        try (var fixture = new Fixture(false, false);
             var restored = new ClusterAnalysisStoreTest.Database()) {
            var task = fixture.db.task(CP);
            var result = fixture.worker.score(fixture.store.start(task), task, () -> false);
            var archive = ClusterAnalysisBackupRestoreTest.archive(fixture.db, fixture.context.operationId());
            var target = new AnalysisOperationContext("restored-functional", fixture.context.authority(),
                    fixture.context.requirement(), "restored-functional");
            new ClusterAnalysisBackupRestorer(restored.em, restored.transactions, fixture.mapper).restore(archive, target,
                    fixture.store.command(fixture.context));
            assertThat(restored.store.snapshot(target).result().getFunctionalDesign()).isEqualTo(result.getFunctionalDesign());
            assertThat(restored.sent).isEmpty();
        }
    }

    private static final class Fixture implements AutoCloseable {
        final ClusterAnalysisStoreTest.Database db = new ClusterAnalysisStoreTest.Database();
        final ObjectMapper mapper = new ObjectMapper();
        final LlmService llm = mock(LlmService.class);
        final List<String> order = new ArrayList<>();
        final AnalysisOperationContext context;
        final ClusterAnalysisStore store;
        final FrozenClusterAnalysisComputation worker;

        Fixture(boolean candidates, boolean retained) {
            this(candidates, retained, false);
        }

        Fixture(boolean candidates, boolean retained, boolean clarified) {
            var old = ClusterAnalysisStoreTest.context("functional-worker");
            context = new AnalysisOperationContext(old.operationId(), new AnalysisSourceAuthority("repo", "workspace", "draft", "a".repeat(40)),
                    RequirementReference.adHoc(SOURCE), old.correlationId());
            var original = ClusterAnalysisStoreTest.command(SOURCE);
            var command = new AnalyzeRequirementCommand(SOURCE, true, 20, "CUSTOM_OPENAI", original.username(),
                    original.workspaceContext(), null, original.analysisScope()).withAnalysisLanguage(AnalysisLanguage.ENGLISH);
            var source = DurableClusterAnalysisExecution.source(context);
            var inputs = new LinkedHashMap<TaxonomyShardRoot, String>();
            for (var root : TaxonomyShardRoot.DEFAULT_ROOTS) inputs.put(root, mapper.writeValueAsString(
                    DurableClusterAnalysisExecutionTest.root(source, root.code())));
            var selected = Map.of(CP, inputs.get(CP), IP, inputs.get(IP));
            if (candidates) {
                var model = new AnalysisModelBinding(AnalysisModelBinding.State.BRIEF_UNASSIGNED, "repo",
                        com.taxonomy.model.WorkspaceOverlayScope.keyFor("workspace"), "draft", "a".repeat(40), 1L,
                        "GIT_CHECKPOINT", "a".repeat(64), DurableClusterAnalysisExecutionTest.provenance().id(), "1",
                        Set.of("CP", "IP"), command.analysisScope(), null, Map.of(), List.of(), Set.of(), null);
                command = command.withModelBinding(model).withCandidateCohort(new CandidateCohort(model.analysisCatalogueRevision(),
                        "CATALOGUE_LEXICAL", List.of()));
            }
            if (retained) {
                var previous = new AnalysisResult(Map.of("CP", 70d, "IP", 60d), List.of(node("CP"), node("IP")));
                previous.setStatus("SUCCESS");
                previous.setFunctionalDesign(new FunctionalDesign(com.taxonomy.identity.StableIdentityHash.sha256(SOURCE),
                        FunctionalDesign.Status.PARTIAL, List.of(), List.of(),
                        clarified ? List.of("Passage 1: Who confirms that the map was received?") : List.of(),
                        List.of(new com.taxonomy.reformulation.Statement.SourceSpan(0, SOURCE.length(), SOURCE)),
                        clarified ? List.of(new FunctionalDesign.Clarification(
                                new com.taxonomy.reformulation.Statement.SourceSpan(0, SOURCE.length(), SOURCE),
                                "Who confirms that the map was received?")) : List.of()));
                var proxy = new org.springframework.aop.framework.ProxyFactory(
                        new com.taxonomy.analysis.recovery.AnalysisContinuationStore(db.em, mapper));
                proxy.setProxyTargetClass(true);
                proxy.addAdvice(new org.springframework.transaction.interceptor.TransactionInterceptor(db.transactions,
                        new org.springframework.transaction.annotation.AnnotationTransactionAttributeSource()));
                var saved = (com.taxonomy.analysis.recovery.AnalysisContinuationStore) proxy.getProxy();
                store = new ClusterAnalysisStore(db.em, db.transactions, mapper, db.dispatch, saved);
                var request = new AnalysisRequest(SOURCE);
                request.setProvider(command.provider()); request.setIncludeArchitectureView(true); request.setMaxArchitectureNodes(20);
                request.setAnalysisScope(command.analysisScope()); request.setAnalysisLanguage(command.analysisLanguage());
                request.setModelBinding(command.modelBinding()); request.setCandidateCohort(command.candidateCohort());
                request.setContinuationId(java.util.UUID.randomUUID().toString());
                var sourceClaim = saved.begin(request, command.workspaceContext(), "a".repeat(64), previous.getTree());
                var sourceResult = saved.complete(sourceClaim, previous, previous.getTree());
                String sourceId = request.getContinuationId();
                request.setContinuationId(java.util.UUID.randomUUID().toString());
                request.setRelationSourceContinuationId(sourceId); request.setRelationSourceVersion(sourceResult.getRecovery().version());
                request.setAnalysisScope(new AnalysisScope(command.analysisScope().taxonomyRoots(), AnalysisMode.FULL));
                var claim = saved.begin(request, command.workspaceContext(), "b".repeat(64), sourceResult.getTree());
                command = new AnalyzeRequirementCommand(SOURCE, true, 20, command.provider(), command.username(),
                        command.workspaceContext(), null, request.getAnalysisScope(), null,
                        new com.taxonomy.analysis.recovery.AnalysisContinuationBinding(claim.id(), claim.token(), "b".repeat(64),
                                "c".repeat(64), "d".repeat(64)))
                        .withAnalysisLanguage(command.analysisLanguage()).withModelBinding(command.modelBinding())
                        .withCandidateCohort(command.candidateCohort()).withRetainedAnalysis(claim.retainedAnalysis());
                when(llm.recoveryPolicyFingerprint("CUSTOM_OPENAI")).thenReturn("c".repeat(64));
            } else store = db.store;
            store.admit(context, command, null, selected, candidates ? selected : inputs);
            var embeddings = mock(LocalEmbeddingService.class);
            var providers = new LlmProviderConfig(embeddings);
            ReflectionTestUtils.setField(providers, "customLlmUrl", "https://fixture.invalid/chat/completions");
            ReflectionTestUtils.setField(providers, "customLlmModel", "fixture");
            var snapshots = new CatalogueSnapshotService(mock(TaxonomyNodeRepository.class),
                    new CatalogueOverlayService(mapper, new DefaultResourceLoader(), false, "unused"),
                    CatalogueRuntimePolicy.fullCatalogue(), mock(CatalogueSourceJournal.class));
            when(llm.getActiveProviderId()).thenReturn(LlmProvider.CUSTOM_OPENAI.id());
            when(llm.callLlmRaw(anyString(), any())).thenAnswer(call -> {
                assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
                assertThat(AnalysisRunControl.active()).isTrue();
                assertThat(providers.getActiveProviderId()).isEqualTo(LlmProvider.CUSTOM_OPENAI.id());
                assertThat(FrozenCatalogueContext.current().source()).isEqualTo(source);
                order.add("design"); return ANSWER;
            });
            when(llm.analyzeWithBudget(eq(SOURCE), any())).thenAnswer(call -> result(call.getArgument(1), true));
            when(llm.unscoredCandidateBase(any())).thenAnswer(call -> result(call.getArgument(0), false));
            worker = new FrozenClusterAnalysisComputation(store, snapshots, llm, providers,
                    () -> new AnalysisMemoryGuard(new AnalysisMemoryGuard.Policy(80, 92, 16 * 1024 * 1024, 5000, 1800000),
                            () -> new AnalysisMemoryGuard.Sample(64 * 1024 * 1024, 512 * 1024 * 1024), () -> 0),
                    mapper, embeddings, new FunctionalDesignAnalysis(llm, mock(AiPromptBudgetPolicy.class)));
        }

        private AnalysisResult result(AnalysisScope scope, boolean scored) {
            String root = scope.taxonomyRoots().iterator().next(); order.add(root);
            var result = new AnalysisResult(scored ? Map.of(root, 70d) : Map.of(), List.of(node(root)));
            result.setStatus("SUCCESS"); result.setProvider("CUSTOM_OPENAI"); return result;
        }

        @Override public void close() { db.close(); }
    }

    private static TaxonomyNodeDto node(String code) {
        var node = new TaxonomyNodeDto(); node.setCode(code); node.setTaxonomyRoot(code); node.setNameEn("Frozen " + code);
        node.setAnalysisRole("CATEGORY"); node.setClassificationConfidence(1d); return node;
    }
}
