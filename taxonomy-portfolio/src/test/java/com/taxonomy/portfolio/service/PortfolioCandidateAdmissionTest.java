package com.taxonomy.portfolio.service;

import com.taxonomy.analysis.usecase.CandidateAnalysisAdmission;
import com.taxonomy.dto.*;
import com.taxonomy.portfolio.dto.PortfolioDtos.AnalyzeProjectRequest;
import com.taxonomy.portfolio.model.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.taxonomy.portfolio.model.PortfolioTypes.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class PortfolioCandidateAdmissionTest {
    @TempDir Path database;

    private final AnalysisModelBinding model = new AnalysisModelBinding(AnalysisModelBinding.State.RESOLVED,
            "repository", "owned-workspace", "draft", "a".repeat(40), 2L, "PROJECT_DSL", "b".repeat(64),
            "catalogue-v1", "1", Set.of("BP", "IP"), AnalysisScope.full(), "brief-1", Map.of(), List.of(), Set.of(), null);
    private final CandidateAnalysisAdmission ranker = mock(CandidateAnalysisAdmission.class);
    private final CandidateCohort empty = new CandidateCohort("catalogue-v1", "CATALOGUE_LEXICAL", List.of());
    private final CandidateCohort selected = new CandidateCohort("catalogue-v1", "CATALOGUE_HYBRID",
            List.of("BP-001", "IP-record"), Set.of(), new PreparedRelationGraph.Focus("fixture", "catalogue-v1", false, List.of()),
            Set.of(new CandidateCohort.RejectedRelation("BP-001", "IP-record", "CONSUMES")));

    private Long addSecondRequirement(ProjectAnalysisBudgetContinuationTest.Fixture f) {
        return new org.springframework.transaction.support.TransactionTemplate(f.transactions).execute(status -> {
            var em = f.shared;
            var other = new ProjectRequirement(em.find(ArchitectureProject.class, f.projectId), "R2", "Second",
                    RequirementStatus.DRAFT, 1, Criticality.MEDIUM, RequirementType.FUNCTIONAL, ReviewStatus.PROPOSED,
                    "owner", Instant.now());
            em.persist(other);
            var version = f.version(other, 2);
            em.persist(version); em.flush();
            other.pointToVersion(version.getId(), Instant.now());
            return other.getId();
        });
    }

    @Test void unreadableCohortFailsOnlyItsItemAndTheOtherItemUsesItsFrozenCandidates() throws Exception {
        try (var f = new ProjectAnalysisBudgetContinuationTest.Fixture(database, model)) {
            var second = addSecondRequirement(f);
            ReflectionTestUtils.setField(f.persistence, "candidateAdmission", ranker);
            when(ranker.capturePortfolio(anyString(), eq(model), eq(f.scope), eq(model.scope()), eq("owner"), eq(f.projectId), anyLong())).thenReturn(selected);
            when(f.llm.unscoredCandidateBase(model.scope())).thenAnswer(call -> {
                var base = new AnalysisResult(Map.of(), f.tree);
                base.setStatus("SUCCESS");
                return base;
            });
            var request = new AnalyzeProjectRequest(List.of(f.requirementId, second), false, "MOCK", 25,
                    "invalid-candidate", null, null, null, true);
            var job = f.service.enqueueProject(f.projectId, request, "owner", f.scope);
            var badId = job.items().getFirst().id();
            f.transaction(em -> assertThat(em.createNativeQuery(
                    "update req_analysis_item set candidate_cohort_json = :payload where id = :id")
                    .setParameter("payload", "{broken").setParameter("id", badId).executeUpdate()).isEqualTo(1));
            clearInvocations(ranker);
            for (int attempt = 1; attempt <= 2; attempt++) {
                if (attempt == 2) f.service.enqueueRetryFailed(job.id(), f.projectId, "owner", f.scope);
                f.runQueued();
                var observed = f.service.getJob(job.id(), f.projectId, "owner", f.scope);
                assertThat(observed.status()).isEqualTo(AnalysisStatus.PARTIAL);
                assertThat(observed.failedItems()).isEqualTo(1);
                assertThat(observed.successfulItems() + observed.partialItems()).isEqualTo(1);
                assertThat(observed.startedAt()).isNotNull();
                assertThat(observed.completedAt()).isNotNull();
                var bad = observed.items().getFirst();
                assertThat(bad.id()).isEqualTo(badId);
                assertThat(bad.status()).isEqualTo(AnalysisStatus.FAILED);
                assertThat(bad.attempt()).isEqualTo(attempt);
                assertThat(bad.startedAt()).isNotNull();
                assertThat(bad.completedAt()).isNotNull();
                assertThat(bad.errorMessage()).isEqualTo("The recorded candidate cohort is invalid");
                assertThat(bad.snapshotId()).isNull();
                var good = observed.items().getLast();
                assertThat(good.attempt()).isOne();
                var analysis = f.service.getSnapshot(f.projectId, good.snapshotId(), "owner", f.scope).analysis();
                assertThat(analysis.getCandidateCohortSize()).isEqualTo(selected.codes().size());
                assertThat(analysis.getRelationSearchReport().sources()).extracting(source -> source.node().id())
                        .containsExactlyInAnyOrderElementsOf(selected.codes());
            }
            verify(f.llm).unscoredCandidateBase(model.scope());
            verify(f.llm, never()).analyzeWithBudget(anyString());
            verify(f.llm, never()).analyzeWithBudget(anyString(), any());
            verifyNoInteractions(ranker);
        }
    }

    @Test void newJobFreezesEachVersionOnceAndConflictingKeysCannotRankOrChangeTheJob() throws Exception {
        try (var f = new ProjectAnalysisBudgetContinuationTest.Fixture(database, model)) {
            ReflectionTestUtils.setField(f.persistence, "candidateAdmission", ranker);
            var second = addSecondRequirement(f);
            var ids = List.of(f.requirementId, second);
            String original = ProjectAnalysisBudgetContinuationTest.Fixture.TEXT;
            String revised = original + " The archive retains access history.";
            when(ranker.capturePortfolio(original, model, f.scope, model.scope(), "owner", f.projectId, f.requirementId)).thenReturn(selected);
            when(ranker.capturePortfolio(revised, model, f.scope, model.scope(), "owner", f.projectId, second)).thenThrow(new IllegalStateException("changed model"));
            var key = new CopilotOperationKey(false, "a".repeat(64), 1, 2, AnalysisAutomationProfile.EXHAUSTIVE, false, false);
            var request = new AnalyzeProjectRequest(ids, false, "MOCK", 25, key.value(), null, null, null, true);
            assertThatThrownBy(() -> f.service.enqueueProject(f.projectId, request, "owner", f.scope))
                    .hasMessageContaining("changed model");
            assertThat(f.queue).isEmpty();
            doReturn(empty).when(ranker).capturePortfolio(revised, model, f.scope, model.scope(), "owner", f.projectId, second);
            clearInvocations(ranker);
            var admitted = f.service.enqueueProject(f.projectId, request, "owner", f.scope);
            assertThat(admitted.candidateReview()).isTrue();
            assertThat(f.service.enqueueProject(f.projectId, new AnalyzeProjectRequest(ids.reversed(), false, "MOCK", 25,
                    key.value(), null, null, null, true), "owner", f.scope).id()).isEqualTo(admitted.id());
            for (var different : List.of(new AnalyzeProjectRequest(ids, false, "MOCK", 25, key.value()),
                    new AnalyzeProjectRequest(List.of(f.requirementId), false, "MOCK", 25, key.value(), null, null, null, true))) {
                assertThatThrownBy(() -> f.service.enqueueProject(f.projectId, different, "owner", f.scope))
                        .isInstanceOfSatisfying(PortfolioException.class, failure -> assertThat(failure.getKind())
                                .isEqualTo(PortfolioException.Kind.CONFLICT));
            }
            String scope = PortfolioScope.key("owner", f.scope);
            var claimed = f.workQueue.pending(admitted.id(), f.projectId, scope);
            assertThat(claimed).extracting(PortfolioAnalysisWorkQueue.WorkItem::candidateCohort).containsExactly(selected, empty);
            f.transaction(em -> {
                var requirement = em.find(ProjectRequirement.class, f.requirementId);
                var next = f.version(requirement, 2);
                em.persist(next); em.flush(); requirement.pointToVersion(next.getId(), Instant.now());
            });
            var verification = f.persistence.createOrReuseVerificationPass(f.projectId, f.requirementId, key.forPass(2),
                    "owner", f.scope);
            var pass = f.workQueue.pending(verification.id(), f.projectId, scope).getFirst();
            assertThat(pass.candidateCohort()).isEqualTo(selected);
            assertThat(pass.requirementVersionId()).isEqualTo(claimed.getFirst().requirementVersionId());
            f.persistence.failItem(pass.itemId(), verification.id(), f.projectId, scope, new IllegalStateException("interrupted"));
            f.persistence.completeJob(verification.id(), f.projectId, scope);
            f.service.enqueueRetryFailed(verification.id(), f.projectId, "owner", f.scope);
            var retry = f.workQueue.pending(verification.id(), f.projectId, scope).getFirst();
            assertThat(retry.attempt()).isEqualTo(pass.attempt() + 1);
            assertThat(retry.requirementVersionId()).isEqualTo(pass.requirementVersionId());
            assertThat(retry.candidateCohort()).isEqualTo(selected);
            verify(ranker).capturePortfolio(original, model, f.scope, model.scope(), "owner", f.projectId, f.requirementId);
            verify(ranker).capturePortfolio(revised, model, f.scope, model.scope(), "owner", f.projectId, second);
            verifyNoMoreInteractions(ranker);
        }
    }

    @ParameterizedTest @ValueSource(booleans = {true, false})
    void workersUseTheRecordedCohortEvenWhenNoLocalJournalCanBeOpened(boolean journal) throws Exception {
        try (var f = new ProjectAnalysisBudgetContinuationTest.Fixture(database, model)) {
            if (!journal) f.service.budgetContinuations(null);
            ReflectionTestUtils.setField(f.persistence, "candidateAdmission", ranker);
            when(ranker.capturePortfolio(anyString(), eq(model), eq(f.scope), eq(model.scope()), eq("owner"), eq(f.projectId), anyLong())).thenReturn(selected);
            when(f.llm.unscoredCandidateBase(model.scope())).thenAnswer(call -> {
                var base = new AnalysisResult(Map.of(), f.tree);
                base.setStatus("SUCCESS");
                return base;
            });
            var job = f.service.analyzeProject(f.projectId, new AnalyzeProjectRequest(List.of(f.requirementId), false,
                    "MOCK", 25, "candidate", null, null, null, true), "owner", f.scope);
            assertThat(job.status()).as(job.errorSummary()).isIn(AnalysisStatus.SUCCESS, AnalysisStatus.PARTIAL);
            var result = f.snapshot(job).analysis();
            assertThat(result.getCandidateCohortSize()).isEqualTo(2);
            assertThat(result.getScores()).isEmpty();
            assertThat(result.getCopilot().state()).isEqualTo("SKIPPED_SCOPE");
            assertThat(result.getRelationSearchReport().policy()).isEqualTo("candidate-review-v1");
            assertThat(result.getRelationSearchReport().sources()).extracting(source -> source.node().id())
                    .containsExactlyInAnyOrderElementsOf(selected.codes());
            assertThat(result.getRecovery() != null).isEqualTo(journal);
            verify(f.llm, never()).analyzeWithBudget(anyString());
            verify(f.llm, never()).analyzeWithBudget(anyString(), any());
            verify(ranker).capturePortfolio(ProjectAnalysisBudgetContinuationTest.Fixture.TEXT, model, f.scope, model.scope(), "owner", f.projectId, f.requirementId);
            verifyNoMoreInteractions(ranker);
        }
    }
}
