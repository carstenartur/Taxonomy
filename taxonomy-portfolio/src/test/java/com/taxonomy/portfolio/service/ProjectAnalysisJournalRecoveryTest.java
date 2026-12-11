package com.taxonomy.portfolio.service;

import com.taxonomy.analysis.recovery.AnalysisCheckpointSession;
import com.taxonomy.analysis.recovery.AnalysisContinuationService;
import com.taxonomy.analysis.recovery.AnalysisContinuationStore;
import com.taxonomy.analysis.recovery.RelationCallDispatch;
import com.taxonomy.analysis.service.AnalysisStoppedException;
import com.taxonomy.analysis.service.AnalysisMemoryGuard;
import com.taxonomy.analysis.service.AnalysisRunControl;
import com.taxonomy.analysis.service.LlmCompletionOptions;
import com.taxonomy.analysis.relations.RelationSearchBudgetSettings;
import com.taxonomy.analysis.usecase.AnalyzeRequirementCommand;
import com.taxonomy.dto.AnalysisResult;
import com.taxonomy.portfolio.dto.PortfolioDtos.*;
import com.taxonomy.portfolio.model.*;
import com.taxonomy.workspace.service.WorkspaceContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Path;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;

import static com.taxonomy.portfolio.model.PortfolioTypes.AnalysisStatus;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;

/** Actual SQL/journal claims and the normal portfolio worker; crashes are injected only in this fixture. */
class ProjectAnalysisJournalRecoveryTest {
    @TempDir Path database;

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void anInterruptedBudgetCycleRecoversItsCurrentJournalWithoutRepeatingAcceptedAnswers(boolean timeBudget) throws Exception {
        try (var f = fixture()) {
            var interrupted = strandBudgetCycle(f, "lost-budget-" + timeBudget, timeBudget, false);
            var lost = interrupted.lost();
            var original = interrupted.original();
            String snapshotBefore = f.json.writeValueAsString(original.analysis());
            var acceptedPrompts = List.copyOf(f.prompts);
            var acceptedQuestions = original.analysis().getRecovery().openQuestions();
            var acceptedEvidence = new LinkedHashMap<String, String>();
            for (var question : acceptedQuestions)
                acceptedEvidence.put(question.key(), f.questionEvidence(lost.claim().id(), question.key()));
            var live = recovery(f, lost);
            assertThat(live.available()).as("A live claim is never taken over").isFalse();
            assertThat(live.reason()).contains("claim", "expired");
            assertThat(live.actions()).isEmpty();

            expire(f, lost);
            f.restart();
            var view = recovery(f, lost);
            assertThat(view.available()).as(view.reason()).isTrue();
            assertThat(view.state()).isEqualTo("STOPPED");
            assertThat(view.continuationId()).isEqualTo(original.analysis().getRecovery().id());
            assertThat(view.continuationVersion()).isGreaterThan(original.analysis().getRecovery().version());
            assertThat(view.actions()).contains("CONTINUE");
            assertThat(view.questions()).noneMatch(question -> question.outcomeUncertain());
            assertThat(f.current(lost.job()).items().getFirst().snapshotId()).isEqualTo(original.summary().id());
            assertThat(f.prompts).containsExactlyElementsOf(acceptedPrompts);
            assertThat(f.queue).isEmpty();

            assertThatThrownBy(() -> recover(f, lost, new RecoverAnalysisRequest(view.attempt(), view.requirementVersionId(),
                    view.continuationId(), original.analysis().getRecovery().version(), "CONTINUE", List.of(), original.summary().id())))
                    .isInstanceOf(PortfolioException.class).hasMessageContaining("revision");
            assertThatThrownBy(() -> recover(f, lost, request(view, "CONTINUE", List.of())))
                    .isInstanceOf(PortfolioException.class).hasMessageContaining("identity");
            int spent = f.prompts.size();
            when(f.relationBudgets.snapshot()).thenReturn(new RelationSearchBudgetSettings.Snapshot(1, spent, false, 32, 512));
            assertThat(recovery(f, lost).available()).as("Interrupted work retains cumulative funding").isFalse();
            assertThatThrownBy(() -> recover(f, lost, new RecoverAnalysisRequest(view.attempt(), view.requirementVersionId(),
                    view.continuationId(), view.continuationVersion(), "CONTINUE", List.of(), original.summary().id())))
                    .isInstanceOf(PortfolioException.class).hasMessageContaining(spent + "/" + spent);
            when(f.relationBudgets.snapshot()).thenReturn(new RelationSearchBudgetSettings.Snapshot(128, 4096, false, 32, 512));
            var decision = new RecoverAnalysisRequest(view.attempt(), view.requirementVersionId(), view.continuationId(),
                    view.continuationVersion(), "CONTINUE", List.of(), original.summary().id());
            recover(f, lost, decision);
            f.runQueued();

            var completed = f.current(lost.job());
            var saved = f.snapshot(completed).analysis();
            assertThat(completed.status()).as(completed.errorSummary()).isEqualTo(AnalysisStatus.PARTIAL);
            assertThat(completed.items().getFirst().attempt()).isEqualTo(lost.work().attempt() + 1);
            assertThat(saved.getRecovery().id()).isEqualTo(view.continuationId());
            assertThat(saved.getRecovery().state()).isEqualTo("COMPLETED_WITH_GAPS");
            assertThat(saved.getRecovery().openQuestions()).containsAll(acceptedQuestions);
            for (var question : acceptedQuestions)
                assertThat(f.questionEvidence(view.continuationId(), question.key())).isEqualTo(acceptedEvidence.get(question.key()));
            assertThat(saved.getRelationSearchReport().budget().spentCalls()).isEqualTo(f.prompts.size());
            assertThat(f.prompts).startsWith(acceptedPrompts.toArray(String[]::new)).doesNotHaveDuplicates();
            assertThat(f.classifications).hasValue(1);
            assertThat(f.json.writeValueAsString(f.service.getSnapshot(f.projectId, original.summary().id(), "owner", f.scope).analysis()))
                    .isEqualTo(snapshotBefore);
        }
    }

    @Test
    void aBudgetSnapshotAloneCannotAuthorizeRecoveryOfANewJournalGeneration() throws Exception {
        try (var f = fixture()) {
            when(f.relationBudgets.snapshot()).thenReturn(new RelationSearchBudgetSettings.Snapshot(1, 4096, false, 32, 512));
            var first = f.start("budget-not-started");
            var saved = f.snapshot(first);
            var budget = f.eligibility(first);
            assertThat(budget.available()).as(budget.reason()).isTrue();
            f.continueWith(first, new ContinueAnalysisRequest(budget.snapshotId(), budget.continuationVersion()));
            f.queue.clear();
            var work = f.workQueue.pending(first.id(), f.projectId, PortfolioScope.key("owner", f.scope)).getFirst();
            assertThat(f.current(first).items().getFirst().status()).isEqualTo(AnalysisStatus.RUNNING);
            assertThat(f.journals.read(saved.analysis().getRecovery().id(), f.scope).recovery().version())
                    .isEqualTo(saved.analysis().getRecovery().version());

            var view = f.service.getRecovery(first.id(), f.projectId, work.itemId(), "owner", f.scope);

            assertThat(view.available()).isFalse();
            assertThat(view.reason()).contains("no newer interrupted budget cycle");
            assertThat(view.actions()).isEmpty();
            assertThatThrownBy(() -> f.service.enqueueRecovery(first.id(), f.projectId, work.itemId(),
                    new RecoverAnalysisRequest(view.attempt(), view.requirementVersionId(), view.continuationId(),
                            view.continuationVersion(), "CONTINUE", List.of(), saved.summary().id()), "owner", f.scope))
                    .isInstanceOf(PortfolioException.class).hasMessageContaining("no newer interrupted budget cycle");
            assertThat(f.prompts).hasSize(1);
            assertThat(f.queue).isEmpty();
        }
    }

    @ParameterizedTest @ValueSource(strings = {"RETRY", "SKIP"})
    void anInterruptedBudgetCycleRequiresAnExplicitDecisionForAnUncertainProviderAttempt(String action) throws Exception {
        try (var f = fixture()) {
            var interrupted = strandBudgetCycle(f, "uncertain-budget-" + action, true, true);
            var lost = interrupted.lost();
            String snapshot = interrupted.original().summary().id();
            var acceptedPrompts = List.copyOf(f.prompts);
            expire(f, lost);
            f.restart();
            var view = recovery(f, lost);
            assertThat(view.available()).as(view.reason()).isTrue();
            assertThat(view.state()).isEqualTo("PAUSED");
            assertThat(view.actions()).containsExactly("RETRY", "SKIP");
            var uncertain = view.questions().stream().filter(question -> question.outcomeUncertain()).toList();
            assertThat(uncertain).hasSize(1);
            String key = uncertain.getFirst().key();
            assertThat(f.questionState(view.continuationId(), key)).isEqualTo("FAILED");
            assertThatThrownBy(() -> recover(f, lost, new RecoverAnalysisRequest(view.attempt(), view.requirementVersionId(),
                    view.continuationId(), view.continuationVersion(), "CONTINUE", List.of(), snapshot)))
                    .isInstanceOf(PortfolioException.class).hasMessageContaining("decision");
            assertThatThrownBy(() -> recover(f, lost, new RecoverAnalysisRequest(view.attempt(), view.requirementVersionId(),
                    view.continuationId(), view.continuationVersion(), action, List.of(), snapshot)))
                    .isInstanceOf(PortfolioException.class).hasMessageContaining("identities");
            assertThat(f.prompts).containsExactlyElementsOf(acceptedPrompts);
            when(f.relationBudgets.snapshot()).thenReturn(new RelationSearchBudgetSettings.Snapshot(128, 4096, false, 32, 512));
            recover(f, lost, new RecoverAnalysisRequest(view.attempt(), view.requirementVersionId(), view.continuationId(),
                    view.continuationVersion(), action, List.of(key), snapshot));
            f.runQueued();
            var completed = f.current(lost.job());
            assertThat(completed.items().getFirst().attempt()).isEqualTo(lost.work().attempt() + 1);
            assertThat(f.snapshot(completed).analysis().getRecovery().id()).isEqualTo(view.continuationId());
            assertThat(f.questionState(view.continuationId(), key)).isEqualTo("RETRY".equals(action) ? "SUCCESS" : "SKIPPED");
            assertThat(f.prompts).startsWith(acceptedPrompts.toArray(String[]::new)).doesNotHaveDuplicates();
            assertThat(f.snapshot(completed).analysis().getRelationSearchReport().budget().spentCalls())
                    .as("The unanswered original attempt remains charged").isEqualTo(f.prompts.size() + 1);
            assertThat(f.classifications).hasValue(1);
        }
    }

    @Test
    void interruptionBeforeJournalCreationReturnsUnavailableWithoutRollingBackTheObservation() throws Exception {
        try (var f = fixture()) {
            var queued = f.service.enqueueProject(f.projectId, new AnalyzeProjectRequest(
                    List.of(f.requirementId), false, "CUSTOM_OPENAI", 100, "lost-before-journal"), "owner", f.scope);
            f.queue.clear();
            var work = f.workQueue.pending(queued.id(), f.projectId, PortfolioScope.key("owner", f.scope)).getFirst();
            assertThat(f.current(queued).items().getFirst().status()).isEqualTo(AnalysisStatus.RUNNING);

            var observed = f.service.getRecovery(queued.id(), f.projectId, work.itemId(), "owner", f.scope);

            assertThat(observed.available()).isFalse();
            assertThat(observed.queued()).isFalse();
            assertThat(observed.continuationId()).isNull();
            assertThat(observed.actions()).isEmpty();
            assertThat(observed.reason()).contains("no retained local question journal", "ordinary retry");
            assertThat(observed.requirementVersionId()).isEqualTo(work.requirementVersionId());
            assertThat(observed.attempt()).isEqualTo(1);
            assertThat(f.current(queued).items().getFirst().attempt()).isEqualTo(1);
            assertThat(f.current(queued).items().getFirst().snapshotId()).isNull();
            assertThat(f.classifications).hasValue(0);
            assertThat(f.prompts).isEmpty();
            assertThat(f.queue).isEmpty();
            assertThat(f.service.listSnapshots(f.projectId, f.requirementId, "owner", f.scope)).isEmpty();
            String journalId = ProjectAnalysisContinuationService.journalId(PortfolioScope.key("owner", f.scope),
                    queued.id(), work.itemId(), work.requirementVersionId(), 1);
            assertThat(f.journals.originalRequest(journalId, f.scope)).isEmpty();
        }
    }

    @Test
    void expiredInitialAttemptReusesPaidAnswersAndPublishesItsOriginalRequirement() throws Exception {
        try (var f = fixture()) {
            var lost = strand(f, "lost-initial", false);
            expire(f, lost);
            var decision = recovery(f, lost);
            assertThat(decision.available()).as(decision.reason()).isTrue();
            assertThat(decision.actions()).contains("CONTINUE");
            assertThat(f.classifications).hasValue(1);
            f.transaction(em -> {
                var requirement = em.find(ProjectRequirement.class, f.requirementId);
                var next = f.version(requirement, 2);
                em.persist(next); em.flush(); requirement.pointToVersion(next.getId(), Instant.now());
            });
            var accepted = recover(f, lost, request(decision, "CONTINUE", List.of()));
            assertThat(accepted.status()).isEqualTo(AnalysisStatus.PENDING);
            assertThat(f.current(lost.job()).items().getFirst().attempt()).isEqualTo(1);
            assertThat(f.classifications).hasValue(1);
            f.runQueued();
            var completed = f.current(lost.job());
            assertThat(completed.status()).as(completed.errorSummary()).isEqualTo(AnalysisStatus.PARTIAL);
            assertThat(completed.items().getFirst().attempt()).isEqualTo(2);
            var snapshot = f.snapshot(completed);
            assertThat(snapshot.summary().requirementVersionId()).isEqualTo(lost.work().requirementVersionId());
            assertThat(snapshot.analysis().getRecovery().id()).isEqualTo(lost.claim().id());
            assertThat(f.classifications).as("Accepted classification is replayed without another provider call").hasValue(1);
            assertThat(f.prompts).isNotEmpty().allSatisfy(prompt -> assertThat(prompt)
                    .contains(ProjectAnalysisBudgetContinuationTest.Fixture.TEXT).doesNotContain("retains access history"));
        }
    }

    @Test
    void healthyJournalIsNotTakenOverBecauseThePortfolioItemIsOld() throws Exception {
        try (var f = fixture()) {
            var lost = strand(f, "still-owned", false);
            var view = recovery(f, lost);
            assertThat(view.state()).isEqualTo("RUNNING");
            assertThat(view.available()).isFalse();
            assertThat(view.reason()).contains("claim", "expired");
            assertThat(view.actions()).isEmpty();
            assertThatThrownBy(() -> recover(f, lost, request(view, "CONTINUE", List.of())))
                    .isInstanceOf(PortfolioException.class).hasMessageContaining("claim");
            assertThat(f.current(lost.job()).items().getFirst().attempt()).isEqualTo(1);
            assertThat(f.classifications).hasValue(1);
        }
    }

    @Test
    void expiredLocalWorkerCannotFailThePortfolioItemAfterAnUnrelatedProviderException() throws Exception {
        try (var f = fixture(); var context = new org.springframework.context.annotation.AnnotationConfigApplicationContext()) {
            Class<?> heartbeat = Class.forName("com.taxonomy.analysis.recovery.AnalysisContinuationHeartbeat");
            context.getBeanFactory().registerSingleton("analysisContinuationStore", f.journals);
            context.register(heartbeat);
            context.refresh();
            ReflectionTestUtils.setField(f.continuation, "heartbeat", context.getBean(heartbeat));
            var job = f.service.enqueueProject(f.projectId, new AnalyzeProjectRequest(
                    List.of(f.requirementId), false, "CUSTOM_OPENAI", 100, "expired-provider-failure"), "owner", f.scope);
            var item = job.items().getFirst();
            String journalId = ProjectAnalysisContinuationService.journalId(PortfolioScope.key("owner", f.scope),
                    job.id(), item.id(), item.requirementVersionId(), item.attempt());
            doAnswer(call -> {
                f.transaction(em -> assertThat(em.createQuery("update AnalysisContinuationRun r set r.localLeaseUntil=1 where r.id=:id")
                        .setParameter("id", journalId).executeUpdate()).isEqualTo(1));
                throw new IllegalStateException("Provider disconnected after worker authority expired");
            }).when(f.llm).analyzeWithBudget(ProjectAnalysisBudgetContinuationTest.Fixture.TEXT);

            f.runQueued();

            var retained = f.current(job);
            assertThat(retained.status()).isEqualTo(AnalysisStatus.RUNNING);
            assertThat(retained.items()).singleElement().satisfies(original -> {
                assertThat(original.status()).isEqualTo(AnalysisStatus.RUNNING);
                assertThat(original.snapshotId()).isNull();
                assertThat(original.attempt()).isEqualTo(item.attempt());
            });
            assertThat(f.service.getRecovery(job.id(), f.projectId, item.id(), "owner", f.scope).actions())
                    .containsExactly("CONTINUE");
        }
    }

    @Test
    void exactTenantVersionAndOriginalJournalAreRequired() throws Exception {
        try (var f = fixture()) {
            var lost = strand(f, "scope", false);
            expire(f, lost);
            var view = recovery(f, lost);
            var other = new WorkspaceContext("owner", "foreign-workspace", "draft", "repository");
            assertThatThrownBy(() -> f.service.getRecovery(lost.job().id(), f.projectId, lost.work().itemId(), "owner", other))
                    .isInstanceOf(PortfolioException.class);
            assertThatThrownBy(() -> f.service.enqueueRecovery(lost.job().id(), f.projectId, lost.work().itemId(),
                    request(view, "CONTINUE", List.of()), "owner", other)).isInstanceOf(PortfolioException.class);
            assertThatThrownBy(() -> recover(f, lost, new RecoverAnalysisRequest(view.attempt(), Long.MAX_VALUE,
                    view.continuationId(), view.continuationVersion(), "CONTINUE", List.of())))
                    .isInstanceOf(PortfolioException.class).hasMessageContaining("identity");
            assertThatThrownBy(() -> recover(f, lost, new RecoverAnalysisRequest(view.attempt(), view.requirementVersionId(),
                    "00000000-0000-0000-0000-000000000000", view.continuationVersion(), "CONTINUE", List.of())))
                    .isInstanceOf(PortfolioException.class).hasMessageContaining("identity");
            assertThatThrownBy(() -> recover(f, lost, new RecoverAnalysisRequest(view.attempt(), view.requirementVersionId(),
                    view.continuationId(), view.continuationVersion() - 1, "CONTINUE", List.of())))
                    .isInstanceOf(PortfolioException.class).hasMessageContaining("revision");
            assertThat(f.classifications).hasValue(1);
            assertThat(f.queue).isEmpty();
        }
    }

    @ParameterizedTest @ValueSource(strings = {"RETRY", "SKIP"})
    void interruptedProviderAttemptNeedsAnExplicitDecisionAndStaleWorkersLoseBothFences(String action) throws Exception {
        try (var f = fixture()) {
            var lost = strand(f, "uncertain", true);
            expire(f, lost);
            var view = recovery(f, lost);
            assertThat(view.state()).isEqualTo("PAUSED");
            assertThat(view.questions()).singleElement().satisfies(question -> assertThat(question.outcomeUncertain()).isTrue());
            assertThat(view.actions()).doesNotContain("CONTINUE").contains("RETRY", "SKIP");
            assertThatThrownBy(() -> recover(f, lost, request(view, "CONTINUE", List.of())))
                    .isInstanceOf(PortfolioException.class).hasMessageContaining("decision");
            assertThatThrownBy(() -> recover(f, lost, request(view, "SKIP", List.of())))
                    .isInstanceOf(PortfolioException.class).hasMessageContaining("question");
            String key = view.questions().getFirst().key();
            recover(f, lost, request(view, action, List.of(key)));
            f.runQueued();
            var completed = f.current(lost.job());
            assertThat(completed.items().getFirst().snapshotId()).isNotNull();
            assertThat(f.questionState(lost.claim().id(), key)).isEqualTo("SKIP".equals(action) ? "SKIPPED" : "SUCCESS");
            assertThat(f.classifications).hasValue(1);
            assertThat(f.prompts).as("Accepted relationship answers are also replayed without provider calls").doesNotHaveDuplicates();
            assertThat(f.snapshot(completed).analysis().getRelationSearchReport().budget().spentCalls())
                    .as("The uncertain original call stays charged in the cumulative journal ledger")
                    .isEqualTo(f.prompts.size() + 1);
            assertThatThrownBy(() -> f.journals.complete(lost.claim(), new AnalysisResult(), f.tree))
                    .isInstanceOf(org.springframework.web.server.ResponseStatusException.class)
                    .hasMessageContaining("superseded");
            assertThatThrownBy(() -> f.claims.persistSnapshot(lost.work(), java.util.UUID.randomUUID().toString(),
                    "stale-session", new AnalysisResult(), null, null, null, "CUSTOM_OPENAI", null, "prompt", "tree",
                    "owner", f.scope, 1L)).isInstanceOf(PortfolioException.class).hasMessageContaining("no longer active");
            assertThat(f.service.listSnapshots(f.projectId, f.requirementId, "owner", f.scope)).hasSize(1);
        }
    }

    @ParameterizedTest @ValueSource(strings = {"RETRY", "SKIP"})
    void aSavedMemoryStopRetainsTheSnapshotAndRecoversOnlyExplicitQuestions(String action) throws Exception {
        try (var f = fixture()) {
            var calls = new java.util.concurrent.atomic.AtomicInteger();
            doAnswer(call -> {
                // The stop interrupts an already dispatched provider request with an unknown outcome.
                RelationCallDispatch.start();
                if (calls.incrementAndGet() == 3)
                    throw new AnalysisStoppedException(AnalysisStoppedException.Reason.MEMORY_PRESSURE);
                return f.answer(call.getArgument(0));
            }).when(f.llm).callLlmRaw(anyString(), any(LlmCompletionOptions.class));
            boolean afterBudgetCycle = "SKIP".equals(action);
            if (afterBudgetCycle)
                when(f.relationBudgets.snapshot()).thenReturn(new RelationSearchBudgetSettings.Snapshot(1, 4096, false, 32, 512));
            var first = f.start("memory-stop");
            if (afterBudgetCycle) {
                var budget = f.eligibility(first);
                assertThat(budget.available()).as(budget.reason()).isTrue();
                when(f.relationBudgets.snapshot()).thenReturn(new RelationSearchBudgetSettings.Snapshot(24, 4096, false, 32, 512));
                f.continueWith(first, new ContinueAnalysisRequest(budget.snapshotId(), budget.continuationVersion()));
                f.runQueued();
            }
            var job = f.current(first);
            var original = f.snapshot(job);
            String before = f.json.writeValueAsString(original.analysis());
            var item = job.items().getFirst();
            assertThat(item.status()).isEqualTo(AnalysisStatus.PARTIAL);
            assertThat(f.eligibility(job).available()).isFalse();
            var view = f.service.getRecovery(job.id(), f.projectId, item.id(), "owner", f.scope);
            assertThat(view.available()).as(view.reason()).isTrue();
            assertThat(view.actions()).containsExactly("RETRY", "SKIP");
            var uncertain = view.questions().stream().filter(q -> q.outcomeUncertain()).findFirst().orElseThrow();
            assertThatThrownBy(() -> f.service.enqueueRecovery(job.id(), f.projectId, item.id(),
                    new RecoverAnalysisRequest(view.attempt(), view.requirementVersionId(), view.continuationId(),
                            view.continuationVersion(), "CONTINUE", List.of(), item.snapshotId()), "owner", f.scope))
                    .isInstanceOf(PortfolioException.class).hasMessageContaining("decision");
            assertThatThrownBy(() -> f.service.enqueueRecovery(job.id(), f.projectId, item.id(),
                    request(view, action, List.of(uncertain.key())), "owner", f.scope))
                    .isInstanceOf(PortfolioException.class).hasMessageContaining("identity");
            var decision = new RecoverAnalysisRequest(view.attempt(), view.requirementVersionId(), view.continuationId(),
                    view.continuationVersion(), action, List.of(uncertain.key()), item.snapshotId());
            when(f.relationBudgets.snapshot()).thenReturn(new RelationSearchBudgetSettings.Snapshot(1, 3, false, 32, 512));
            assertThat(f.service.getRecovery(job.id(), f.projectId, item.id(), "owner", f.scope).reason()).contains("3/3");
            assertThatThrownBy(() -> f.service.enqueueRecovery(job.id(), f.projectId, item.id(), decision, "owner", f.scope))
                    .isInstanceOf(PortfolioException.class).hasMessageContaining("3/3");
            when(f.relationBudgets.snapshot()).thenReturn(new RelationSearchBudgetSettings.Snapshot(24, 4096, false, 32, 512));
            f.service.enqueueRecovery(job.id(), f.projectId, item.id(), decision, "owner", f.scope);
            f.service.enqueueRecovery(job.id(), f.projectId, item.id(), decision, "owner", f.scope);
            assertThat(f.prompts).hasSize(2);
            f.runQueued();
            var completed = f.current(job);
            assertThat(completed.items().getFirst().attempt()).isEqualTo(item.attempt() + 1);
            assertThat(f.snapshot(completed).analysis().getRecovery().id()).isEqualTo(view.continuationId());
            assertThat(f.questionState(view.continuationId(), uncertain.key())).isEqualTo("RETRY".equals(action) ? "SUCCESS" : "SKIPPED");
            assertThat(f.prompts).doesNotHaveDuplicates();
            assertThat(f.classifications).hasValue(1);
            assertThat(f.service.listSnapshots(f.projectId, f.requirementId, "owner", f.scope)).hasSize(afterBudgetCycle ? 3 : 2);
            assertThat(f.json.writeValueAsString(f.service.getSnapshot(f.projectId, original.summary().id(), "owner", f.scope).analysis()))
                    .isEqualTo(before);
        }
    }

    @Test
    void queuedRecoverySurvivesRestartWithoutChangingTheCopilotPassIdentity() throws Exception {
        try (var f = fixture()) {
            String operation = "c".repeat(64);
            var key = new CopilotOperationKey(false, operation, 1, 1, AnalysisAutomationProfile.EXHAUSTIVE, false, false);
            var lost = strand(f, key.value(), false);
            assertThat(f.copilot.getOperation(f.projectId, operation, "owner", f.scope).status()).isEqualTo(AnalysisStatus.RUNNING);
            expire(f, lost);
            var view = recovery(f, lost);
            recover(f, lost, request(view, "CONTINUE", List.of()));
            assertThat(recovery(f, lost).queued()).isTrue();
            f.restart();
            f.service.enqueueRetryFailed(lost.job().id(), f.projectId, "owner", f.scope);
            f.runQueued();
            var completed = f.current(lost.job());
            assertThat(completed.id()).isEqualTo(lost.job().id());
            assertThat(completed.idempotencyKey()).isEqualTo(key.value());
            assertThat(completed.items().getFirst().attempt()).isEqualTo(2);
            assertThat(f.snapshot(completed).analysis().getRecovery().id()).isEqualTo(lost.claim().id());
            assertThat(f.classifications).hasValue(1);
            var observed = f.copilot.resumeOperation(f.projectId, operation, "owner", f.scope);
            assertThat(observed.jobs()).singleElement().satisfies(job -> assertThat(job.id()).isEqualTo(lost.job().id()));
            assertThat(observed.status()).isEqualTo(AnalysisStatus.PARTIAL);
        }
    }

    @Test
    void changedProviderPolicyRejectsHandoffBeforeTheAttemptOrPaidJournalAdvances() throws Exception {
        try (var f = fixture()) {
            var lost = strand(f, "provider-change", false);
            expire(f, lost);
            recover(f, lost, request(recovery(f, lost), "CONTINUE", List.of()));
            when(f.llm.recoveryPolicyFingerprint(any())).thenReturn("changed-provider-policy");
            f.runQueued();
            assertThat(f.current(lost.job()).items().getFirst().attempt()).isEqualTo(1);
            assertThat(f.current(lost.job()).items().getFirst().snapshotId()).isNull();
            assertThat(f.classifications).hasValue(1);
            assertThat(recovery(f, lost).reason()).containsIgnoringCase("policy");
        }
    }

    @Test
    void anotherJournalDecisionInvalidatesTheQueuedRevisionWithoutTakingItsWorkerClaim() throws Exception {
        try (var f = fixture()) {
            var lost = strand(f, "revision-race", false);
            expire(f, lost);
            var view = recovery(f, lost);
            recover(f, lost, request(view, "CONTINUE", List.of()));
            var saved = f.journals.read(lost.claim().id(), f.scope).request();
            saved.setContinuationAction("CONTINUE"); saved.setContinuationVersion(view.continuationVersion());
            try (var separatelyAdmitted = f.continuation.beginPortfolio(saved, "owner", f.scope, 100,
                    f.binding, f.service.admitOwner("owner", f.scope))) {
                f.runQueued();
                assertThat(f.current(lost.job()).items().getFirst().attempt()).isEqualTo(1);
                assertThat(f.current(lost.job()).items().getFirst().snapshotId()).isNull();
                assertThat(f.classifications).hasValue(1);
                assertThat(recovery(f, lost).reason()).contains("revision");
            }
        }
    }

    @ParameterizedTest @ValueSource(booleans = {true, false})
    void changedSourceOrCohortIsRejectedBeforeAReplacementClaim(boolean changeCohort) throws Exception {
        try (var f = fixture()) {
            var lost = strand(f, "source-mismatch", false);
            expire(f, lost);
            var saved = f.journals.read(lost.claim().id(), f.scope).request();
            if (changeCohort) saved.setCandidateCohort(new com.taxonomy.dto.CandidateCohort("fixture", "CATALOGUE_LEXICAL", List.of()));
            else saved.setBusinessText("A different requirement must never be substituted for retained paid work.");
            // Corrupt retained source metadata to prove the boundary rejects it, not a caller-controlled request.
            f.transaction(em -> assertThat(em.createQuery("update AnalysisContinuationRun r set r.requestJson=:request where r.id=:id")
                    .setParameter("request", f.json.writeValueAsString(saved)).setParameter("id", lost.claim().id())
                    .executeUpdate()).isEqualTo(1));
            var view = recovery(f, lost);
            assertThat(view.available()).isFalse();
            assertThat(view.reason()).contains("original requirement");
            assertThatThrownBy(() -> recover(f, lost, request(view, "CONTINUE", List.of())))
                    .isInstanceOf(PortfolioException.class).hasMessageContaining("original requirement");
            assertThat(f.classifications).hasValue(1);
        }
    }

    @Test
    void substitutedFrozenModelCannotBeAdoptedByTheOriginalPortfolioJob() throws Exception {
        try (var f = fixture()) {
            var lost = strand(f, "model-mismatch", false);
            expire(f, lost);
            var saved = f.journals.read(lost.claim().id(), f.scope).request();
            saved.setModelBinding(new com.taxonomy.dto.AnalysisModelBinding(
                    com.taxonomy.dto.AnalysisModelBinding.State.RESOLVED, "repository", "owned-workspace", "draft",
                    "a".repeat(40), 2L, "PROJECT_DSL", "b".repeat(64), "catalogue-v1", "1", java.util.Set.of("BP", "IP"),
                    com.taxonomy.dto.AnalysisScope.full(), "another-model", java.util.Map.of(), List.of(), java.util.Set.of(), null));
            f.transaction(em -> assertThat(em.createQuery("update AnalysisContinuationRun r set r.requestJson=:request where r.id=:id")
                    .setParameter("request", f.json.writeValueAsString(saved)).setParameter("id", lost.claim().id())
                    .executeUpdate()).isEqualTo(1));
            var view = recovery(f, lost);
            assertThat(view.available()).isFalse();
            assertThatThrownBy(() -> recover(f, lost, request(view, "CONTINUE", List.of())))
                    .isInstanceOf(PortfolioException.class).hasMessageContaining("model");
            assertThat(f.current(lost.job()).items().getFirst().attempt()).isEqualTo(1);
            assertThat(f.classifications).hasValue(1);
        }
    }

    @Test
    void aSecondCrashFindsTheValidatedOriginalJournalInsteadOfDerivingANewOne() throws Exception {
        try (var f = fixture()) {
            var lost = strand(f, "second-crash", false);
            expire(f, lost);
            var firstDecision = recovery(f, lost);
            var queued = recover(f, lost, request(firstDecision, "CONTINUE", List.of()));
            f.queue.clear();
            var handoff = f.journalRecovery.claim(PortfolioAnalysisRecoveryReceipt.id(lost.work().itemId(), 2),
                    queued, "owner", f.scope, f.binding, f.service.admitOwner("owner", f.scope));
            var secondClaim = (AnalysisContinuationStore.Claim) ReflectionTestUtils.getField(handoff.execution(), "claim");
            ((AnalysisCheckpointSession) ReflectionTestUtils.getField(handoff.execution(), "session")).close();
            var twiceLost = new Stranded(f.current(lost.job()), handoff.work(), secondClaim);
            expire(f, twiceLost);
            var secondDecision = recovery(f, twiceLost);
            assertThat(secondDecision.attempt()).isEqualTo(2);
            assertThat(secondDecision.continuationId()).isEqualTo(firstDecision.continuationId());
            recover(f, twiceLost, request(secondDecision, "CONTINUE", List.of()));
            f.runQueued();
            var completed = f.current(lost.job());
            assertThat(completed.items().getFirst().attempt()).isEqualTo(3);
            assertThat(f.snapshot(completed).analysis().getRecovery().id()).isEqualTo(firstDecision.continuationId());
            assertThat(f.classifications).hasValue(1);
        }
    }

    @ParameterizedTest @ValueSource(strings = {"ROLLBACK", "COMMIT_FAILURE"})
    void aFailedHandoffTransactionClearsItsWorkerJournalBeforeTheThreadCanBeReused(String failure) throws Exception {
        try (var f = fixture()) {
            var lost = strand(f, "handoff-transaction", false);
            expire(f, lost);
            var decision = recovery(f, lost);
            var queued = recover(f, lost, request(decision, "CONTINUE", List.of()));
            f.queue.clear();
            var execution = new java.util.concurrent.atomic.AtomicReference<AnalysisContinuationService.Execution>();
            Runnable admit = () -> new org.springframework.transaction.support.TransactionTemplate(f.transactions)
                    .executeWithoutResult(status -> {
                        var claimed = f.journalRecovery.claim(PortfolioAnalysisRecoveryReceipt.id(lost.work().itemId(), 2),
                                queued, "owner", f.scope, f.binding, f.service.admitOwner("owner", f.scope));
                        execution.set(claimed.execution());
                        assertThat(AnalysisCheckpointSession.active()).isTrue();
                        if ("ROLLBACK".equals(failure)) status.setRollbackOnly();
                        else org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                                new org.springframework.transaction.support.TransactionSynchronization() {
                                    @Override public void beforeCommit(boolean readOnly) {
                                        throw new IllegalStateException("Injected failure after the handoff method returned");
                                    }
                                });
                    });
            try {
                if ("ROLLBACK".equals(failure)) admit.run();
                else assertThatThrownBy(admit::run).isInstanceOf(IllegalStateException.class)
                        .hasMessageContaining("after the handoff method returned");
                assertThat(AnalysisCheckpointSession.active())
                        .as("A rolled-back handoff must not leak its journal into the next task on this worker thread")
                        .isFalse();
                assertThat(f.current(lost.job()).items().getFirst().attempt()).isEqualTo(1);
                assertThat(recovery(f, lost).queued()).isTrue();
                var retained = f.journals.read(lost.claim().id(), f.scope).recovery();
                assertThat(retained.version()).isEqualTo(decision.continuationVersion());
                assertThat(retained.state()).isEqualTo(decision.state());
                assertThat(f.classifications).hasValue(1);
            } finally {
                // Also isolate the expected RED run from later tests before the completion guard exists.
                if (execution.get() != null) execution.get().close();
            }
        }
    }

    private ProjectAnalysisBudgetContinuationTest.Fixture fixture() throws Exception {
        return new ProjectAnalysisBudgetContinuationTest.Fixture(database);
    }

    private record Stranded(AnalysisJobView job, PortfolioAnalysisWorkQueue.WorkItem work,
                            AnalysisContinuationStore.Claim claim) { }

    private record BudgetStranded(Stranded lost, SnapshotDetail original) { }

    private BudgetStranded strandBudgetCycle(ProjectAnalysisBudgetContinuationTest.Fixture f, String key,
                                             boolean timeBudget, boolean uncertain) {
        f.clarifySource = true;
        f.clarifyRelation = true;
        when(f.relationBudgets.snapshot()).thenReturn(new RelationSearchBudgetSettings.Snapshot(
                timeBudget ? 128 : 1, 4096, false, 32, 512));
        var policy = new AnalysisMemoryGuard.Policy(85, 95, 16L * 1024 * 1024, 0, 1800);
        var sample = new AnalysisMemoryGuard.Sample(32L * 1024 * 1024, 512L * 1024 * 1024);
        AnalysisJobView first;
        if (timeBudget) {
            try (var control = AnalysisRunControl.worker(key, () -> false,
                    new AnalysisMemoryGuard(policy, () -> sample, () -> f.prompts.size() * 100L))) {
                first = f.start(key);
            }
        } else first = f.start(key);
        var original = f.snapshot(first);
        if (timeBudget) assertThat(original.analysis().getRelationSearchReport().stopReason()).startsWith("TIME_LIMIT:");
        else assertThat(original.analysis().getRelationSearchReport().result().unfinished())
                .anyMatch(work -> work.reason().equals("CALL_BUDGET"));
        assertThat(f.service.getRecovery(first.id(), f.projectId, first.items().getFirst().id(), "owner", f.scope).available())
                .as("A stopped snapshot continues through the existing budget decision").isFalse();
        var budget = f.eligibility(first);
        assertThat(budget.available()).as(budget.reason()).isTrue();
        when(f.relationBudgets.snapshot()).thenReturn(new RelationSearchBudgetSettings.Snapshot(128, 4096, false, 32, 512));
        f.continueWith(first, new ContinueAnalysisRequest(budget.snapshotId(), budget.continuationVersion()));
        f.queue.clear();
        var work = f.workQueue.pending(first.id(), f.projectId, PortfolioScope.key("owner", f.scope)).getFirst();
        assertThat(work.continuationSnapshotId()).isEqualTo(original.summary().id());
        var running = f.current(first);
        assertThat(running.items().getFirst().status()).isEqualTo(AnalysisStatus.RUNNING);
        AnalysisContinuationService.Execution abandoned = f.portfolioContinuations.begin(work, running, "owner", f.scope,
                f.binding, f.service.admitOwner("owner", f.scope));
        var claim = (AnalysisContinuationStore.Claim) ReflectionTestUtils.getField(abandoned, "claim");
        int acceptedBefore = f.prompts.size();
        if (uncertain) {
            var calls = new java.util.concurrent.atomic.AtomicInteger();
            doAnswer(call -> {
                if (calls.incrementAndGet() == 3) throw new SimulatedProcessLoss();
                return f.answer(call.getArgument(0));
            }).when(f.llm).callLlmRaw(anyString(), any(LlmCompletionOptions.class));
        }
        var observer = new AnalysisRunControl.Observer() {
            @Override public void phase(String phase, String node) { }
            @Override public long started(String provider, String node) { return 0; }
            @Override public void completed(long id, com.taxonomy.dto.LlmCallDetail detail, long duration) { }
            @Override public void failed(long id, String failure, long duration) { }
            @Override public void stopped(AnalysisStoppedException.Reason reason) { }
            @Override public void relations(com.taxonomy.dto.RelationSearchProgress progress) {
                if (uncertain || f.prompts.size() < acceptedBefore + 2) return;
                boolean[] inFlight = {false};
                f.transaction(em -> inFlight[0] = em.createQuery("select count(q) from AnalysisQuestionCheckpoint q "
                                + "where q.run.id=:id and q.state='ATTEMPT'", Long.class)
                        .setParameter("id", claim.id()).getSingleResult() > 0);
                // This boundary follows the durable answer; the other fixture crashes inside the provider call.
                if (!inFlight[0]) throw new SimulatedProcessLoss();
            }
        };
        try (var control = AnalysisRunControl.worker(observer, () -> false,
                new AnalysisMemoryGuard(policy, () -> sample, () -> 0L))) {
            assertThatThrownBy(() -> f.useCase.analyze(abandoned.bind(new AnalyzeRequirementCommand(
                    work.requirementText(), true, 100, "CUSTOM_OPENAI", "owner", f.scope, null))))
                    .isInstanceOf(SimulatedProcessLoss.class);
        } finally {
            // Deliberately model process loss: no journal settlement and no new immutable snapshot.
            ((AnalysisCheckpointSession) ReflectionTestUtils.getField(abandoned, "session")).close();
            doAnswer(call -> f.answer(call.getArgument(0))).when(f.llm).callLlmRaw(anyString(), any(LlmCompletionOptions.class));
        }
        assertThat(f.prompts).hasSize(acceptedBefore + 2);
        assertThat(f.current(first).items().getFirst().snapshotId()).isEqualTo(original.summary().id());
        assertThat(f.service.listSnapshots(f.projectId, f.requirementId, "owner", f.scope)).hasSize(1);
        return new BudgetStranded(new Stranded(running, work, claim), original);
    }

    private Stranded strand(ProjectAnalysisBudgetContinuationTest.Fixture f, String key, boolean uncertain) {
        var queued = f.service.enqueueProject(f.projectId, new AnalyzeProjectRequest(
                List.of(f.requirementId), false, "CUSTOM_OPENAI", 100, key), "owner", f.scope);
        f.queue.clear();
        var work = f.workQueue.pending(queued.id(), f.projectId, PortfolioScope.key("owner", f.scope)).getFirst();
        var current = f.current(queued);
        AnalysisContinuationService.Execution abandoned = f.portfolioContinuations.begin(work, current, "owner", f.scope,
                f.binding, f.service.admitOwner("owner", f.scope));
        f.llm.analyzeWithBudget(ProjectAnalysisBudgetContinuationTest.Fixture.TEXT);
        if (uncertain) {
            var calls = new java.util.concurrent.atomic.AtomicInteger();
            doAnswer(call -> {
                if (calls.incrementAndGet() == 3) throw new SimulatedProcessLoss();
                return f.answer(call.getArgument(0));
            }).when(f.llm).callLlmRaw(anyString(), any(LlmCompletionOptions.class));
            assertThatThrownBy(() -> f.useCase.analyze(abandoned.bind(new AnalyzeRequirementCommand(
                    work.requirementText(), true, 100, "CUSTOM_OPENAI", "owner", f.scope, null))))
                    .isInstanceOf(SimulatedProcessLoss.class);
            assertThat(f.prompts).hasSize(2);
            doAnswer(call -> f.answer(call.getArgument(0))).when(f.llm).callLlmRaw(anyString(), any(LlmCompletionOptions.class));
        }
        var claim = (AnalysisContinuationStore.Claim) ReflectionTestUtils.getField(abandoned, "claim");
        // A process crash loses thread-local scope without invoking Execution.close/interrupted.
        ((AnalysisCheckpointSession) ReflectionTestUtils.getField(abandoned, "session")).close();
        return new Stranded(current, work, claim);
    }

    private static final class SimulatedProcessLoss extends Error { }

    private void expire(ProjectAnalysisBudgetContinuationTest.Fixture f, Stranded lost) {
        // Deterministic test clock fault injection only; production never edits claim deadlines.
        f.transaction(em -> assertThat(em.createQuery("update AnalysisContinuationRun r set r.claimUntil=0 where r.id=:id")
                .setParameter("id", lost.claim().id()).executeUpdate()).isEqualTo(1));
    }

    private AnalysisJournalRecoveryView recovery(ProjectAnalysisBudgetContinuationTest.Fixture f, Stranded lost) {
        return f.service.getRecovery(lost.job().id(), f.projectId, lost.work().itemId(), "owner", f.scope);
    }

    private AnalysisJobView recover(ProjectAnalysisBudgetContinuationTest.Fixture f, Stranded lost, RecoverAnalysisRequest request) {
        return f.service.enqueueRecovery(lost.job().id(), f.projectId, lost.work().itemId(), request, "owner", f.scope);
    }

    private RecoverAnalysisRequest request(AnalysisJournalRecoveryView view, String action, List<String> questions) {
        return new RecoverAnalysisRequest(view.attempt(), view.requirementVersionId(), view.continuationId(),
                view.continuationVersion(), action, questions);
    }
}
