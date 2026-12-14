package com.taxonomy.portfolio.service;

import com.taxonomy.analysis.recovery.AnalysisCheckpointSession;
import com.taxonomy.analysis.recovery.AnalysisContinuationRun;
import com.taxonomy.analysis.recovery.AnalysisContinuationService;
import com.taxonomy.analysis.recovery.AnalysisContinuationStore;
import com.taxonomy.analysis.recovery.AnalysisQuestionCheckpoint;
import com.taxonomy.analysis.relations.RelationSearchBudgetSettings;
import com.taxonomy.analysis.relations.RequirementRelationSearchService;
import com.taxonomy.analysis.service.*;
import com.taxonomy.analysis.usecase.AnalysisAdmissionModelPort;
import com.taxonomy.analysis.usecase.AnalyzeRequirementUseCase;
import com.taxonomy.architecture.service.*;
import com.taxonomy.catalog.model.TaxonomyNode;
import com.taxonomy.catalog.service.TaxonomyService;
import com.taxonomy.catalog.snapshot.CatalogueSnapshotService;
import com.taxonomy.catalog.snapshot.RootCatalogueSnapshot;
import com.taxonomy.dto.*;
import com.taxonomy.portfolio.dto.PortfolioDtos.*;
import com.taxonomy.portfolio.model.*;
import com.taxonomy.portfolio.repository.*;
import com.taxonomy.portfolio.reformulation.ReformulationPositiveReviewGuard;
import com.taxonomy.relations.service.AnalysisHypothesisLinkPort;
import com.taxonomy.relations.service.HypothesisService;
import com.taxonomy.relations.service.RelationCompatibilityMatrix;
import com.taxonomy.workspace.model.UserWorkspace;
import com.taxonomy.workspace.service.*;
import jakarta.persistence.EntityManager;
import org.hibernate.SessionFactory;
import org.hibernate.cfg.Configuration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.core.task.support.TaskExecutorAdapter;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Path;
import java.sql.DriverManager;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.stream.IntStream;

import static com.taxonomy.dto.RelationSearchModel.*;
import static com.taxonomy.portfolio.service.PortfolioSnapshotEvidenceReaderTest.packedAnalysis;
import static com.taxonomy.portfolio.model.PortfolioTypes.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Real SQL, claims, durable questions, relation procedure and immutable snapshots; no external provider. */
class ProjectAnalysisBudgetContinuationTest {
    @TempDir Path database;

    @ParameterizedTest
    @ValueSource(strings = {"retained-clarifications", "unassessed", "question-only"})
    void functionalProgressSharesTheActualTwentyFourCallContinuationEnvelope(String mode) throws Exception {
        boolean newFunctionalWork = "unassessed".equals(mode);
        boolean questionOnly = "question-only".equals(mode);
        try (var f = new Fixture(database)) {
            String source = "Title.\nThe business process reads existing evidence.\nPrepare evidence.\nRead evidence.\n"
                    + "Compare evidence.\nRetain evidence.\nAssumption.\nPreserve scope.";
            f.explicitSources = f.scores.keySet().stream().filter(code -> code.startsWith("BP-"))
                    .collect(java.util.stream.Collectors.toSet());
            f.transaction(em -> {
                var requirement = em.find(ProjectRequirement.class, f.requirementId);
                var version = new ProjectRequirementVersion(requirement, 2, source,
                        com.taxonomy.identity.StableIdentityHash.sha256(source), "functional continuation", "owner", Instant.now(),
                        null, null, null, null, null, null);
                em.persist(version); em.flush(); requirement.pointToVersion(version.getId(), Instant.now());
            });
            ReflectionTestUtils.setField(f.useCase, "functionalDesign",
                    new com.taxonomy.analysis.usecase.FunctionalDesignAnalysis(f.llm, mock(AiPromptBudgetPolicy.class)));
            var http = new org.springframework.web.client.RestTemplate();
            var server = org.springframework.test.web.client.MockRestServiceServer.bindTo(http).build();
            var config = mock(LlmProviderConfig.class);
            String url = "https://continuation.invalid/v1/chat/completions";
            when(config.getOpenAiCompatibleUrl(LlmProvider.CUSTOM_OPENAI)).thenReturn(url);
            when(config.getOpenAiCompatibleModel(LlmProvider.CUSTOM_OPENAI)).thenReturn("fixture");
            when(config.getCustomOpenAiConfigurationStatus()).thenReturn(new LlmProviderConfig.CustomOpenAiConfigurationStatus(true, "READY", "fixture"));
            when(config.isCustomLlmStructuredOutputEnabled()).thenReturn(true);
            var gateway = new LlmGatewayRegistry(config, http, f.json,
                    (key, fallback) -> "llm.retry.max".equals(key) ? 0 : fallback, null, null, null).getGateway(LlmProvider.CUSTOM_OPENAI);
            var wirePrompts = new ArrayList<String>();
            var resume = new java.util.concurrent.atomic.AtomicBoolean();
            server.expect(org.springframework.test.web.client.ExpectedCount.manyTimes(),
                    org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo(url)).andRespond(request -> {
                var body = f.json.readTree(((org.springframework.mock.http.client.MockClientHttpRequest) request).getBodyAsString());
                String prompt = body.at("/messages/0/content").asText();
                wirePrompts.add(prompt);
                String answer = prompt.startsWith("functional_design_v1:")
                        ? functionalAnswer(f.json, prompt, !newFunctionalWork, resume.get(), questionOnly) : f.answer(prompt);
                return org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess(
                        f.json.writeValueAsString(Map.of("choices", List.of(Map.of("message", Map.of("content", answer))))),
                        org.springframework.http.MediaType.APPLICATION_JSON).createResponse(request);
            });
            doAnswer(call -> gateway.extractResponseText(gateway.sendHttpRequest(call.getArgument(0), "fixture", call.getArgument(1))))
                    .when(f.llm).callLlmRaw(anyString(), any(LlmCompletionOptions.class));

            var first = f.start("shared-functional-call-budget");
            var original = f.snapshot(first).analysis();
            assertThat(original.getFunctionalDesign().steps()).hasSize(questionOnly ? 0 : 6);
            assertThat(original.getFunctionalDesign().unassessedSources()).hasSize(questionOnly ? 8 : 2);
            assertThat(original.getFunctionalDesign().clarifications()).hasSize(questionOnly ? 8 : newFunctionalWork ? 0 : 2);
            assertThat(wirePrompts.stream().filter(p -> p.startsWith("functional_design_v1:"))).hasSize(2);
            var eligibility = f.eligibility(first);
            assertThat(eligibility.available()).as(eligibility.reason()).isTrue();
            if (questionOnly) {
                var questions = original.getRecovery().openQuestions();
                assertThat(questions).hasSize(2).allSatisfy(question -> assertThat(question.key()).startsWith("F"));
                String run = original.getRecovery().id(), key = questions.getFirst().key();
                String firstReply = f.questionEvidence(run, key);
                var own = f.journals.detail(run, key, f.scope);
                var unrelated = f.journals.detail(run, questions.getLast().key(), f.scope);
                unrelated.setPrompt(own.getPrompt());
                var payloads = new com.taxonomy.analysis.recovery.AnalysisCheckpointPayloadCodec(f.json);
                String unrelatedReply = payloads.encodeDetail(f.json.writeValueAsString(unrelated), own.getPrompt());
                f.transaction(em -> em.createQuery("update AnalysisQuestionCheckpoint q set q.detailJson=:detail where q.run.id=:run and q.questionKey=:key")
                        .setParameter("detail", unrelatedReply).setParameter("run", run).setParameter("key", key).executeUpdate());
                assertThat(f.eligibility(first).available()).as("Another packet's question cannot authorize this F checkpoint").isFalse();
                f.transaction(em -> em.createQuery("update AnalysisQuestionCheckpoint q set q.detailJson=:detail where q.run.id=:run and q.questionKey=:key")
                        .setParameter("detail", firstReply).setParameter("run", run).setParameter("key", key).executeUpdate());
                for (String state : List.of("FAILED", "UNASSESSED")) {
                    f.transaction(em -> em.createQuery("update AnalysisQuestionCheckpoint q set q.state=:state where q.run.id=:run and q.questionKey=:key")
                            .setParameter("state", state).setParameter("run", run).setParameter("key", key).executeUpdate());
                    assertThat(f.eligibility(first).available()).as("Typed sibling evidence cannot authorize a " + state + " attempt").isFalse();
                }
                f.transaction(em -> em.createQuery("update AnalysisQuestionCheckpoint q set q.state='CLARIFICATION' where q.run.id=:run and q.questionKey=:key")
                        .setParameter("run", run).setParameter("key", key).executeUpdate());
                assertThat(f.eligibility(first).available()).as(f.eligibility(first).reason()).isTrue();
                var legacy = f.json.readValue(f.json.writeValueAsString(original), AnalysisResult.class);
                var design = legacy.getFunctionalDesign();
                legacy.setFunctionalDesign(new FunctionalDesign(design.sourceSha256(), design.status(), design.steps(), design.transfers(),
                        design.gaps(), design.unassessedSources()));
                assertThat(ProjectAnalysisContinuationService.budgetProblem(legacy)).as("A display prefix without typed evidence is insufficient").isNotNull();
            }
            int before = wirePrompts.size();
            resume.set(true);
            f.continueWith(first, new ContinueAnalysisRequest(eligibility.snapshotId(), eligibility.continuationVersion()));
            f.runQueued();
            var continued = f.current(first);
            var result = f.snapshot(continued).analysis();
            var added = wirePrompts.subList(before, wirePrompts.size());
            assertThat(added.size()).as("The unchanged continuation envelope includes every F and R HTTP request; job=%s item=%s analysis=%s",
                    continued.status(), continued.items().getFirst().errorMessage(), result.getErrorMessage()).isEqualTo(24);
            assertThat(added.stream().filter(p -> p.startsWith("functional_design_v1:"))).hasSize(newFunctionalWork ? 2 : 0);
            assertThat(result.getRelationSearchReport().totalCalls()).isEqualTo(newFunctionalWork ? 22 : 24);
            assertThat(result.getRelationSearchReport().budget().spentCalls()).isEqualTo(newFunctionalWork ? 46 : 48);
            assertThat(result.getFunctionalDesign().steps()).hasSize(questionOnly ? 0 : newFunctionalWork ? 8 : 6)
                    .containsAll(original.getFunctionalDesign().steps());
            assertThat(result.getFunctionalDesign().clarifications()).isEqualTo(original.getFunctionalDesign().clarifications());
            assertThat(result.getFunctionalDesign().unassessedSources()).hasSize(questionOnly ? 8 : newFunctionalWork ? 0 : 2);
            if (!newFunctionalWork) assertThat(result.getFunctionalDesign()).isEqualTo(original.getFunctionalDesign());
            assertThat(result.getRecovery().state()).isEqualTo("STOPPED");
            assertThat(f.eligibility(continued).available()).as(f.eligibility(continued).reason()).isTrue();
            var nextCycle = f.eligibility(continued);
            int nextStart = wirePrompts.size();
            f.continueWith(continued, new ContinueAnalysisRequest(nextCycle.snapshotId(), nextCycle.continuationVersion()));
            f.runQueued();
            var afterNext = f.snapshot(f.current(continued)).analysis();
            assertThat(wirePrompts.size() - nextStart).as("A newly authorized cycle receives one fresh allowance").isEqualTo(24);
            assertThat(wirePrompts.subList(nextStart, wirePrompts.size())).noneMatch(prompt -> prompt.startsWith("functional_design_v1:"));
            assertThat(afterNext.getFunctionalDesign()).isEqualTo(result.getFunctionalDesign());
            assertThat(afterNext.getRelationSearchReport().budget().spentCalls()).isEqualTo(newFunctionalWork ? 70 : 72);
            assertThat(f.classifications.get()).isEqualTo(1);
            server.verify();
        }
    }

    private static String functionalAnswer(JsonMapper json, String prompt, boolean questions, boolean resumed, boolean questionOnly) {
        var packet = json.readTree(prompt.split("\nINPUT\n", 2)[1]);
        int next = Integer.parseInt(packet.path("nextStepId").asText().substring(1));
        var steps = new ArrayList<Map<String, Object>>();
        var gaps = new ArrayList<Map<String, Object>>();
        for (String key : packet.path("passages").propertyNames()) {
            int passage = Integer.parseInt(key);
            if (questionOnly || passage == 1 || passage == 7) {
                if (questions) gaps.add(Map.of("passage", passage, "question", passage == 1
                        ? "Which details define this title?" : "Which assumptions have been reviewed?"));
                if (questions || !resumed) continue;
            }
            steps.add(Map.of("id", "S" + next++, "passage", passage, "actor", "", "role", "", "object", "", "condition", "",
                    "inputState", "", "outputState", "", "action", packet.path("passages").path(key).asText(), "kind", "CONSTRAINT"));
        }
        return json.writeValueAsString(Map.of("steps", steps, "transfers", List.of(), "gaps", gaps));
    }

    @Test
    void explicitContinuationAfterTheRunDeadlineReusesAnswersAndPreservesOpenQuestions() throws Exception {
        try (var f = new Fixture(database)) {
            f.clarifySource = true;
            f.clarifyRelation = true;
            when(f.relationBudgets.snapshot()).thenReturn(new RelationSearchBudgetSettings.Snapshot(128, 256, false, 128, 512));
            var policy = new AnalysisMemoryGuard.Policy(85, 95, 16L * 1024 * 1024, 0, 1800);
            var sample = new AnalysisMemoryGuard.Sample(32L * 1024 * 1024, 512L * 1024 * 1024);
            AnalysisJobView first;
            // Advance only the real guard's clock. Provider replies and journal transitions use the ordinary path.
            try (var control = AnalysisRunControl.worker("time-budget-reference", () -> false,
                    new AnalysisMemoryGuard(policy, () -> sample, () -> f.prompts.size() * 100L))) {
                first = f.start("time-budget-reference");
            }
            assertThat(first.status()).isEqualTo(AnalysisStatus.PARTIAL);
            var original = f.snapshot(first).analysis();
            var report = original.getRelationSearchReport();
            var recovery = original.getRecovery();
            assertThat(report.stopReason()).startsWith("TIME_LIMIT:");
            assertThat(report.totalCalls()).isEqualTo(18);
            assertThat(report.budget().spentCalls()).isEqualTo(18);
            assertThat(report.progress().assessedSources()).isEqualTo(33);
            assertThat(report.result().unfinished()).anyMatch(work -> work.reason().equals("INTERRUPTED") && work.question().isEmpty());
            assertThat(recovery.state()).isEqualTo("STOPPED");
            assertThat(recovery.openQuestions()).isNotEmpty().allMatch(question ->
                    question.error().startsWith("RELATION_UNRESOLVED:") && !question.outcomeUncertain() && !question.skipped());
            var acceptedQueries = List.copyOf(f.prompts);
            var acceptedQuestions = recovery.openQuestions();
            var acceptedEvidence = new LinkedHashMap<String, String>();
            for (var question : acceptedQuestions)
                acceptedEvidence.put(question.key(), f.questionEvidence(recovery.id(), question.key()));

            var eligibility = f.eligibility(first);
            assertThat(eligibility.available()).as(eligibility.reason()).isTrue();
            assertThat(f.prompts).containsExactlyElementsOf(acceptedQueries);
            assertThat(f.queue).isEmpty();
            assertThatThrownBy(() -> f.continueWith(first, new ContinueAnalysisRequest(
                    first.items().getFirst().snapshotId(), recovery.version() - 1))).isInstanceOf(PortfolioException.class);
            assertThat(f.queue).isEmpty();
            f.continueWith(first, new ContinueAnalysisRequest(eligibility.snapshotId(), eligibility.continuationVersion()));
            // A user-authorized cycle receives a fresh deadline; accumulated provider spend is retained.
            try (var control = AnalysisRunControl.worker("time-budget-reference-resumed", () -> false,
                    new AnalysisMemoryGuard(policy, () -> sample, () -> f.prompts.size() * 100L))) {
                f.runQueued();
            }
            var completed = f.current(first);
            var latest = f.snapshot(completed).analysis();
            assertThat(completed.status()).isEqualTo(AnalysisStatus.PARTIAL);
            assertThat(latest.getRecovery().id()).isEqualTo(recovery.id());
            assertThat(latest.getRecovery().state()).isEqualTo("COMPLETED_WITH_GAPS");
            assertThat(latest.getRecovery().openQuestions()).containsAll(acceptedQuestions);
            for (var question : acceptedQuestions) {
                assertThat(f.questionState(recovery.id(), question.key())).isEqualTo("CLARIFICATION");
                assertThat(f.questionEvidence(recovery.id(), question.key())).isEqualTo(acceptedEvidence.get(question.key()));
            }
            assertThat(latest.getRelationSearchReport().result().unfinished()).noneMatch(work -> work.reason().equals("INTERRUPTED"));
            assertThat(latest.getRelationSearchReport().budget().spentCalls()).isEqualTo(f.prompts.size()).isLessThanOrEqualTo(256);
            assertThat(f.prompts).startsWith(acceptedQueries.toArray(String[]::new)).doesNotHaveDuplicates();
            assertThat(f.classifications.get()).isEqualTo(1);
            assertThat(f.eligibility(completed).available()).isFalse();
            assertThat(f.snapshot(first).analysis().getRecovery().openQuestions()).containsExactlyElementsOf(acceptedQuestions);
            assertThat(f.snapshot(first).analysis().getRelationSearchReport()).isEqualTo(report);
        }
    }

    @Test
    void exhaustedTotalRefusesReadAndEnqueueUntilTheConfiguredLimitIsRaised() throws Exception {
        try (var f = new Fixture(database)) {
            when(f.relationBudgets.snapshot()).thenReturn(new RelationSearchBudgetSettings.Snapshot(1, 1, false, 32, 512));
            var job = f.start("exhausted-total");
            var item = job.items().getFirst();
            var saved = f.snapshot(job).analysis();
            assertThat(saved.getRelationSearchReport().budget().spentCalls()).isEqualTo(1);
            var request = new ContinueAnalysisRequest(item.snapshotId(), saved.getRecovery().version());
            int providerCalls = f.prompts.size();

            for (int attempt = 0; attempt < 2; attempt++) {
                var decision = f.eligibility(job);
                assertThat(decision.available()).isFalse();
                assertThat(decision.reason()).startsWith("TOTAL_CALL_BUDGET:").contains("1/1");
                assertThatThrownBy(() -> f.continueWith(job, request)).isInstanceOfSatisfying(PortfolioException.class,
                        error -> {
                            assertThat(error.getKind()).isEqualTo(PortfolioException.Kind.CONFLICT);
                            assertThat(error.getMessage()).isEqualTo(decision.reason());
                        });
            }
            assertThat(f.current(job).items().getFirst().attempt()).isEqualTo(item.attempt());
            assertThat(f.current(job).items().getFirst().snapshotId()).isEqualTo(item.snapshotId());
            assertThat(f.prompts).hasSize(providerCalls);
            assertThat(f.queue).isEmpty();

            when(f.relationBudgets.snapshot()).thenReturn(new RelationSearchBudgetSettings.Snapshot(1, 2, false, 32, 512));
            var funded = f.eligibility(job);
            assertThat(funded.available()).as(funded.reason()).isTrue();
            assertThat(f.continueWith(job, request).status()).isEqualTo(AnalysisStatus.PENDING);
            f.runQueued();
            var continued = f.snapshot(f.current(job)).analysis();
            assertThat(continued.getRecovery().id()).isEqualTo(saved.getRecovery().id());
            assertThat(continued.getRelationSearchReport().budget().spentCalls()).isEqualTo(2);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void historicalProjectAndJournalUseTheLedgerOrItsOriginalFallbackBeforeEnqueue(boolean initialized) throws Exception {
        try (var f = new Fixture(database)) {
            when(f.relationBudgets.snapshot()).thenReturn(new RelationSearchBudgetSettings.Snapshot(12, 48, false, 32, 512));
            var job = f.start("historical-funding");
            var item = job.items().getFirst();
            var analysis = f.snapshot(job).analysis();
            var recovery = analysis.getRecovery();
            var report = analysis.getRelationSearchReport();
            var historical = new RelationSearchReport(report.schemaVersion(), report.originalSha256(), report.policy(),
                    report.sources(), report.result(), initialized ? 12 : 48, 12, report.durationMillis(),
                    report.warnings(), report.stopReason(), report.progress().withBudget(null), report.tasks(), null);
            analysis.setRelationSearchReport(historical);
            String json = f.json.writeValueAsString(analysis);
            // Recreate historical persistence in both sources consulted by read and admission.
            f.transaction(em -> {
                em.createNativeQuery("update req_analysis_snapshot set analysis_payload=:payload where id=:id")
                        .setParameter("payload", json).setParameter("id", item.snapshotId()).executeUpdate();
                em.createNativeQuery("update analysis_continuation set result_json=:payload, relation_calls_spent="
                                + (initialized ? "48" : "null") + " where id=:id")
                        .setParameter("payload", json).setParameter("id", recovery.id()).executeUpdate();
            });
            var decision = f.eligibility(job);
            assertThat(decision.available()).isFalse();
            assertThat(decision.reason()).startsWith("TOTAL_CALL_BUDGET: 48/48");
            var request = new ContinueAnalysisRequest(item.snapshotId(), recovery.version());
            assertThatThrownBy(() -> f.continueWith(job, request)).isInstanceOfSatisfying(PortfolioException.class,
                    error -> {
                        assertThat(error.getKind()).isEqualTo(PortfolioException.Kind.CONFLICT);
                        assertThat(error.getMessage()).isEqualTo(decision.reason());
                    });
            assertThat(f.queue).isEmpty();
            assertThat(f.current(job).items().getFirst().attempt()).isEqualTo(item.attempt());
            if (!initialized) f.transaction(em -> assertThat(em.createNativeQuery(
                    "select count(*) from analysis_continuation where id=:id and relation_calls_spent is null", Long.class)
                    .setParameter("id", recovery.id()).getSingleResult()).isEqualTo(1L));

            when(f.relationBudgets.snapshot()).thenReturn(new RelationSearchBudgetSettings.Snapshot(12, 49, false, 32, 512));
            var funded = f.eligibility(job);
            assertThat(funded.available()).as(funded.reason()).isTrue();
            f.continueWith(job, request);
            f.runQueued();
            var continued = f.snapshot(f.current(job)).analysis();
            assertThat(continued.getRecovery().id()).isEqualTo(recovery.id());
            assertThat(continued.getRelationSearchReport().budget().spentCalls()).isEqualTo(49);
        }
    }

    @ParameterizedTest
    @CsvSource({"false,false", "false,true", "true,false", "true,true"})
    void aZeroStartBudgetCannotQueueAnEmptyManualOrAutomaticCycle(boolean automatic, boolean historical) throws Exception {
        try (var f = new Fixture(database)) {
            when(f.relationBudgets.snapshot()).thenReturn(new RelationSearchBudgetSettings.Snapshot(0, 48, automatic, 32, 512));
            var job = f.start("zero-slice");
            var item = job.items().getFirst();
            var saved = f.snapshot(job).analysis();
            assertThat(saved.getRelationSearchReport().budget().spentCalls()).isZero();
            if (historical) {
                saved.setRelationSearchReport(saved.getRelationSearchReport().withBudget(null));
                String json = f.json.writeValueAsString(saved);
                f.transaction(em -> {
                    em.createNativeQuery("update req_analysis_snapshot set analysis_payload=:payload where id=:id")
                            .setParameter("payload", json).setParameter("id", item.snapshotId()).executeUpdate();
                    em.createNativeQuery("update analysis_continuation set result_json=:payload, relation_calls_spent=null where id=:id")
                            .setParameter("payload", json).setParameter("id", saved.getRecovery().id()).executeUpdate();
                });
            }
            var request = new ContinueAnalysisRequest(item.snapshotId(), saved.getRecovery().version());
            var decision = f.eligibility(job);
            assertThat(decision.available()).isFalse();
            assertThat(decision.reason()).startsWith("CALL_BUDGET:").contains("initial budget");
            assertThatThrownBy(() -> f.continueWith(job, request)).isInstanceOfSatisfying(PortfolioException.class,
                    error -> {
                        assertThat(error.getKind()).isEqualTo(PortfolioException.Kind.CONFLICT);
                        assertThat(error.getMessage()).isEqualTo(decision.reason());
                    });
            assertThat(f.queue).isEmpty();
            assertThat(f.current(job).items().getFirst().snapshotId()).isEqualTo(item.snapshotId());
            assertThat(f.current(job).items().getFirst().attempt()).isEqualTo(item.attempt());
            when(f.relationBudgets.snapshot()).thenReturn(new RelationSearchBudgetSettings.Snapshot(1, 48, automatic, 32, 512));
            var funded = f.eligibility(job);
            assertThat(funded.available()).as(funded.reason()).isTrue();
            f.continueWith(job, request);
            f.runQueued();
            var continued = f.snapshot(f.current(job)).analysis();
            assertThat(continued.getRecovery().id()).isEqualTo(saved.getRecovery().id());
            assertThat(continued.getRelationSearchReport().budget().spentCalls()).isBetween(1, 48);
        }
    }

    @Test
    void queuedBoundWorkspaceRetainsItsOwnerForOneAuthorizedBudgetCycle() throws Exception {
        var actor = UUID.randomUUID();
        var requestThread = Thread.currentThread();
        var enabled = new java.util.concurrent.atomic.AtomicBoolean(true);
        var access = new WorkspaceActorAccess() {
            @Override public void requireActive(String username) { }
            @Override public Optional<UUID> currentOwnerPrincipal(String username) {
                if (Thread.currentThread() != requestThread) throw new AssertionError("Worker consulted the request login");
                return Optional.of(actor);
            }
            @Override public AnalysisOwner admitAnalysisOwner(String username, UserWorkspace workspace) {
                UUID admitted = currentOwnerPrincipal(username).orElseThrow();
                assertThat(workspace.getOwnerPrincipalId()).isEqualTo(admitted.toString());
                return AnalysisOwner.forWorkspace(username, workspace.getWorkspaceId(), admitted, () -> {
                    if (!enabled.get()) throw new org.springframework.security.access.AccessDeniedException("Owner disabled");
                });
            }
        };
        try (var f = new Fixture(database, null, actor, access);
             var worker = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            var pending = f.service.enqueueProject(f.projectId, new AnalyzeProjectRequest(
                    List.of(f.requirementId), false, "CUSTOM_OPENAI", 100, "bound-worker"), "owner", f.scope);
            worker.submit(f::runQueued).get();
            var partial = f.current(pending);
            assertThat(partial.status()).as(partial.errorSummary()).isEqualTo(AnalysisStatus.PARTIAL);
            var decision = f.eligibility(partial);
            assertThat(decision.available()).as(decision.reason()).isTrue();
            f.continueWith(partial, new ContinueAnalysisRequest(decision.snapshotId(), decision.continuationVersion()));
            worker.submit(f::runQueued).get();
            var completed = f.current(pending);
            assertThat(completed.status()).as(completed.errorSummary()).isEqualTo(AnalysisStatus.SUCCESS);
            assertThat(f.snapshot(completed).analysis().getRecovery().id()).isEqualTo(decision.continuationId());

            var admitted = f.service.admitOwner("owner", f.scope);
            var verification = new CopilotOperationKey(false, "a".repeat(64), 2, 2,
                    com.taxonomy.portfolio.model.AnalysisAutomationProfile.EXHAUSTIVE, true, true);
            var firstPass = new CopilotOperationKey(false, verification.operationId(), 1, 2,
                    verification.profile(), true, true);
            var first = worker.submit(() -> f.service.enqueueAdmittedPass(f.projectId, f.requirementId,
                    firstPass, "CUSTOM_OPENAI", 100, "owner", f.scope, admitted)).get();
            worker.submit(f::runQueued).get();
            var second = worker.submit(() -> f.service.enqueueAdmittedPass(f.projectId, f.requirementId,
                    verification, "CUSTOM_OPENAI", 100, "owner", f.scope, admitted)).get();
            worker.submit(f::runQueued).get();
            assertThat(f.current(second).items().getFirst().snapshotId()).isNotNull();
            assertThat(first.id()).isNotEqualTo(second.id());

            int calls = f.prompts.size();
            var revoked = f.service.enqueueProject(f.projectId, new AnalyzeProjectRequest(
                    List.of(f.requirementId), false, "CUSTOM_OPENAI", 100, "revoked-worker"), "owner", f.scope);
            enabled.set(false);
            assertThatThrownBy(() -> worker.submit(() -> f.service.enqueueAdmittedPass(f.projectId, f.requirementId,
                    verification, "CUSTOM_OPENAI", 100, "owner", f.scope, admitted)).get())
                    .hasCauseInstanceOf(org.springframework.security.access.AccessDeniedException.class);
            worker.submit(f::runQueued).get();
            assertThat(f.current(revoked).status()).isEqualTo(AnalysisStatus.FAILED);
            assertThat(f.prompts).hasSize(calls);
            assertThat(f.current(revoked).items().getFirst().snapshotId()).isNull();
        }
    }

    @Test
    void continuationReadChecksExactIdentityWithoutHydratingUnusedPayloads() throws Exception {
        try (var f = new Fixture(database)) {
            String note = "Unused continuation enrichment evidence Ä水😀. ".repeat(160);
            var gap = new GapAnalysisView();
            gap.setBusinessText(Fixture.TEXT); gap.setNotes(List.of("GAP " + note));
            var pattern = new PatternDetectionView();
            pattern.setNodeCode("BP"); pattern.setNotes(List.of("PATTERN " + note));
            var recommendation = new ArchitectureRecommendation();
            recommendation.setBusinessText(Fixture.TEXT);
            recommendation.setNotes(List.of("RECOMMENDATION " + note));
            // The canonical completion producer persists these large reports; the
            // read-path test must not rewrite an immutable snapshot after creation.
            AnalysisJobView job;
            try (var reports = mockConstruction(AnalysisCopilotService.class, (service, context) ->
                    when(service.analyze(any(), anyString())).thenReturn(new AnalysisCopilotResult(
                            1, "SKIPPED_PARTIAL", gap, pattern, recommendation, List.of())))) {
                job = f.start("continuation-payload-read");
            }
            var item = job.items().getFirst();
            assertThat(job.status()).isEqualTo(AnalysisStatus.PARTIAL);
            assertThat(item.status()).isEqualTo(AnalysisStatus.PARTIAL);
            try (var connection = DriverManager.getConnection(f.url);
                 var statement = connection.prepareStatement("select job_id, project_id, scope_key, requirement_id, "
                         + "requirement_version_id, analysis_payload, gap_payload, pattern_payload, recommendation_payload "
                         + "from req_analysis_snapshot where id=?")) {
                statement.setString(1, item.snapshotId());
                try (var rows = statement.executeQuery()) {
                    assertThat(rows.next()).isTrue();
                    assertThat(rows.getString(1)).isEqualTo(job.id());
                    assertThat(rows.getLong(2)).isEqualTo(f.projectId);
                    assertThat(rows.getString(3)).isEqualTo(PortfolioScope.key("owner", f.scope));
                    assertThat(rows.getLong(4)).isEqualTo(f.requirementId);
                    assertThat(rows.getLong(5)).isEqualTo(item.requirementVersionId());
                    assertThat(rows.getString(6)).isNotBlank();
                    for (int column = 7; column <= 9; column++)
                        assertThat(rows.getString(column)).contains("Unused continuation enrichment evidence");
                    assertThat(rows.next()).isFalse();
                }
            }
            assertThatThrownBy(() -> f.service.getContinuation(job.id(), f.projectId, item.id(), "owner",
                    new WorkspaceContext("owner", "other-workspace", "draft", "repository")))
                    .isInstanceOfSatisfying(PortfolioException.class, error ->
                            assertThat(error.getKind()).isEqualTo(PortfolioException.Kind.NOT_FOUND));
            assertThatThrownBy(() -> f.service.getContinuation("other-job", f.projectId, item.id(), "owner", f.scope))
                    .isInstanceOfSatisfying(PortfolioException.class, error ->
                            assertThat(error.getKind()).isEqualTo(PortfolioException.Kind.NOT_FOUND));
            assertThatThrownBy(() -> f.service.getContinuation(job.id(), f.projectId, Long.MAX_VALUE, "owner", f.scope))
                    .isInstanceOfSatisfying(PortfolioException.class, error ->
                            assertThat(error.getKind()).isEqualTo(PortfolioException.Kind.NOT_FOUND));

            var bindingChecks = new AtomicInteger();
            f.providerBinding = (project, targets, requested, username, context) -> {
                assertThat(project).isEqualTo(f.projectId);
                assertThat(username).isEqualTo("owner");
                assertThat(context).isEqualTo(f.scope);
                assertThat(requested).isNull();
                assertThat(targets).containsExactly(new ProjectProviderBinding.Target(
                        f.requirementId, item.requirementVersionId()));
                bindingChecks.incrementAndGet();
                return Optional.of(job.provider());
            };
            int callsBefore = f.prompts.size();
            f.sql.clear();
            var eligibility = f.eligibility(job);
            var selects = f.sql.stream().map(sql -> sql.toLowerCase(Locale.ROOT))
                    .filter(sql -> sql.stripLeading().startsWith("select")).toList();
            assertThat(eligibility.available()).as(eligibility.reason()).isTrue();
            assertThat(eligibility.snapshotId()).isEqualTo(item.snapshotId());
            assertThat(eligibility.requirementVersionId()).isEqualTo(item.requirementVersionId());
            assertThat(eligibility.continuationId()).isNotBlank();
            assertThat(eligibility.continuationVersion()).isNotNegative();
            assertThat(eligibility.state()).isEqualTo("STOPPED");
            assertThat(bindingChecks).hasValue(1);
            assertThat(f.prompts).hasSize(callsBefore);
            assertThat(f.classifications).hasValue(1);
            assertThat(f.queue).isEmpty();
            assertThat(selects).as("Continuation eligibility needs no enrichment or requirement-text LOB")
                    .noneMatch(sql -> sql.contains("gap_payload") || sql.contains("pattern_payload")
                            || sql.contains("recommendation_payload") || sql.contains("requirement_text")
                            || sql.contains("source_fragment_ids") || sql.contains("original_text"));
            assertThat(selects.stream().filter(sql -> sql.contains("analysis_payload")).toList())
                    .singleElement().satisfies(sql -> {
                        String normalized = sql.replaceAll("\\s+", " ");
                        assertThat(normalized).contains(" where ");
                        assertThat(normalized.substring(normalized.indexOf(" where ")).replaceAll("\\s+", ""))
                                .contains(".id=", ".job_id=", ".project_id=", ".scope_key=",
                                        ".requirement_id=", ".requirement_version_id=");
                    });
            assertThat(selects.stream().filter(sql -> sql.contains("req_analysis_item")).toList())
                    .as("Job, item, current version and snapshot identity come from one scalar statement")
                    .singleElement().satisfies(sql -> assertThat(sql)
                            .contains("req_analysis_job", "project_requirement", "req_analysis_snapshot", "current_version_id"));

            f.sql.clear();
            var prepared = f.continueWith(job, new ContinueAnalysisRequest(
                    eligibility.snapshotId(), eligibility.continuationVersion()));
            assertThat(prepared.status()).isEqualTo(AnalysisStatus.PENDING);
            assertThat(f.prompts).hasSize(callsBefore);
            assertThat(f.classifications).hasValue(1);
            assertThat(f.queue).hasSize(1);
            assertThat(f.sql.stream().map(sql -> sql.toLowerCase(Locale.ROOT))
                    .filter(sql -> sql.stripLeading().startsWith("select")).toList())
                    .as("Preparing a cycle needs its complete analysis, without hydrating unrelated enrichment CLOBs")
                    .noneMatch(sql -> sql.contains("gap_payload") || sql.contains("pattern_payload")
                            || sql.contains("recommendation_payload"));
        }
    }

    @ParameterizedTest @ValueSource(booleans = {false, true})
    void matchingSnapshotOnlyBindsOnceAcrossEligibilityPrepareAndBegin(boolean packed) throws Exception {
        try (var f = new Fixture(database)) {
            var first = f.start("repeat-continuation-evidence");
            if (packed) f.replaceWithPackedAnalysis(first.items().getFirst().snapshotId());
            var decision = f.eligibility(first);
            assertThat(decision.available()).as(decision.reason()).isTrue();
            assertThat(f.eligibility(first)).isEqualTo(decision);
            f.continueWith(first, new ContinueAnalysisRequest(decision.snapshotId(), decision.continuationVersion()));
            f.runQueued();
            var completed = f.current(first);
            assertThat(completed.status()).as(completed.errorSummary()).isEqualTo(AnalysisStatus.SUCCESS);
            assertThat(completed.items().getFirst().attempt()).isEqualTo(2);
            verify(f.snapshotCodec, times(1)).read(any(java.io.Reader.class), eq(AnalysisResult.class));
        }
    }

    @Test
    void explicitCycleSurvivesDatabaseRestartAndCompletesSavedSnapshotWithoutRepeatingSuccessfulQuestions() throws Exception {
        try (var f = new Fixture(database)) {
            var first = f.start("regular");
            assertThat(first.status()).isEqualTo(AnalysisStatus.PARTIAL);
            var original = f.snapshot(first);
            var originalJson = f.json.writeValueAsString(original.analysis());
            var report = original.analysis().getRelationSearchReport();
            assertThat(report.maxCalls()).isEqualTo(24);
            assertThat(report.totalCalls()).isEqualTo(24);
            assertThat(report.progress().totalSources()).isEqualTo(33);
            assertThat(report.progress().assessedSources()).isEqualTo(32);
            assertThat(report.result().unfinished()).anyMatch(work -> work.reason().equals("CALL_BUDGET"));
            assertThat(original.analysis().getRecovery().state()).isEqualTo("STOPPED");
            assertThat(f.prompts).hasSize(24).doesNotHaveDuplicates();
            assertThat(f.classifications.get()).isEqualTo(1);

            var eligibility = f.eligibility(first);
            assertThat(eligibility.available()).as(eligibility.reason()).isTrue();
            int callsBeforeDecision = f.prompts.size();
            assertThatThrownBy(() -> f.continueWith(first,
                    new ContinueAnalysisRequest(eligibility.snapshotId(), eligibility.continuationVersion() - 1)))
                    .isInstanceOf(PortfolioException.class).hasMessageContaining("revision");
            assertThat(f.prompts).hasSize(callsBeforeDecision);
            assertThat(f.current(first).status()).isEqualTo(AnalysisStatus.PARTIAL);

            var accepted = f.continueWith(first, new ContinueAnalysisRequest(
                    eligibility.snapshotId(), eligibility.continuationVersion()));
            assertThat(accepted.status()).isEqualTo(AnalysisStatus.PENDING);
            assertThat(accepted.items().getFirst().snapshotId()).isEqualTo(eligibility.snapshotId());
            assertThat(accepted.items().getFirst().attempt()).isEqualTo(2);
            assertThat(f.prompts).hasSize(callsBeforeDecision);
            assertThatThrownBy(() -> f.continueWith(first, new ContinueAnalysisRequest(
                    eligibility.snapshotId(), eligibility.continuationVersion())))
                    .isInstanceOf(PortfolioException.class);
            assertThat(f.queue).hasSize(1);

            // Destroy the factory, SQL connections, repositories, services and in-memory worker queue.
            f.restart();
            assertThat(f.current(first).status()).isEqualTo(AnalysisStatus.PENDING);
            assertThat(f.eligibility(first).available()).isFalse();
            assertThat(f.prompts).hasSize(callsBeforeDecision);
            // Re-dispatch only the already authorized persisted PENDING claim.
            f.service.enqueueRetryFailed(first.id(), f.projectId, "owner", f.scope);
            f.runQueued();
            var completed = f.current(first);
            assertThat(completed.status()).as(completed.errorSummary()).isEqualTo(AnalysisStatus.SUCCESS);
            assertThat(completed.id()).isEqualTo(first.id());
            assertThat(completed.items().getFirst().requirementVersionId())
                    .isEqualTo(first.items().getFirst().requirementVersionId());
            var latest = f.snapshot(completed);
            assertThat(latest.analysis().getRecovery().id()).isEqualTo(eligibility.continuationId());
            assertThat(latest.analysis().getRecovery().state()).isEqualTo("COMPLETED");
            assertThat(latest.analysis().getRecovery().openQuestions()).isEmpty();
            assertThat(latest.analysis().getRelationSearchReport().maxCalls()).isEqualTo(24);
            assertThat(latest.analysis().getRelationSearchReport().totalCalls()).isBetween(1, 24);
            assertThat(latest.analysis().getRelationSearchReport().progress().assessedSources()).isEqualTo(33);
            assertThat(latest.analysis().getRelationSearchReport().isSearchExhausted()).isTrue();
            assertThat(latest.analysis().getRelationSearchReport().result().edges())
                    .extracting(Edge::sourceId).containsExactlyInAnyOrder("BP-000", "BP-001", "BP-002", "BP-003", "BP-032");
            assertThat(latest.relationMappings()).hasSize(5);
            assertThat(latest.analysis().getScores()).containsEntry("BP-032", 0.5d);
            assertThat(f.prompts).doesNotHaveDuplicates();
            assertThat(f.classifications.get()).isEqualTo(1);
            assertThat(f.service.listSnapshots(f.projectId, f.requirementId, "owner", f.scope)).hasSize(2);
            assertThat(f.json.writeValueAsString(f.service.getSnapshot(f.projectId,
                    original.summary().id(), "owner", f.scope).analysis())).isEqualTo(originalJson);
            assertThat(f.eligibility(completed).available()).isFalse();
            assertThatThrownBy(() -> f.continueWith(first,
                    new ContinueAnalysisRequest(eligibility.snapshotId(), eligibility.continuationVersion())))
                    .isInstanceOf(PortfolioException.class);
            assertThat(AnalysisCheckpointSession.active()).isFalse();
        }
    }

    @Test
    void sourceCohortLimitAlsoRequiresAnExplicitActionEvenWithUnusedCallBudget() throws Exception {
        try (var f = new Fixture(database)) {
            f.explicitSources = Set.of("BP-032");
            var first = f.start("cohort");
            var report = f.snapshot(first).analysis().getRelationSearchReport();
            assertThat(first.status()).isEqualTo(AnalysisStatus.PARTIAL);
            assertThat(report.totalCalls()).isEqualTo(11);
            assertThat(report.warnings()).anyMatch(warning -> warning.startsWith("SOURCE_LIMIT:"));
            assertThat(report.progress().pendingSearches()).isGreaterThan(0);
            var decision = f.eligibility(first);
            assertThat(decision.available()).as(decision.reason()).isTrue();
            f.continueWith(first, new ContinueAnalysisRequest(decision.snapshotId(), decision.continuationVersion()));
            f.runQueued();
            var completed = f.current(first);
            assertThat(completed.status()).as(completed.errorSummary()).isEqualTo(AnalysisStatus.SUCCESS);
            assertThat(f.snapshot(completed).relationMappings()).singleElement()
                    .satisfies(edge -> assertThat(edge.sourceCode()).isEqualTo("BP-032"));
            assertThat(f.prompts).doesNotHaveDuplicates();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"closed", "changed"})
    void changedProjectProviderAdmissionCannotQueueAnotherCycle(String change) throws Exception {
        try (var f = new Fixture(database)) {
            var first = f.start("provider-admission");
            var decision = f.eligibility(first);
            var before = f.json.writeValueAsString(f.snapshot(first).analysis());
            int calls = f.prompts.size();
            List<ProjectProviderBinding.Target> expected = List.of(new ProjectProviderBinding.Target(
                    f.requirementId, first.items().getFirst().requirementVersionId()));
            f.providerBinding = (projectId, targets, requested, username, context) -> {
                assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
                assertThat(projectId).isEqualTo(f.projectId);
                assertThat(targets).isEqualTo(expected);
                assertThat(username).isEqualTo("owner");
                assertThat(context).isEqualTo(f.scope);
                if (change.equals("closed")) throw PortfolioException.conflict("Project provider binding is closed");
                return Optional.of("ANOTHER_PROVIDER");
            };
            assertThatThrownBy(() -> f.continueWith(first,
                    new ContinueAnalysisRequest(decision.snapshotId(), decision.continuationVersion())))
                    .isInstanceOfSatisfying(PortfolioException.class, problem -> {
                        assertThat(problem.getKind()).isEqualTo(PortfolioException.Kind.CONFLICT);
                        assertThat(problem.getMessage()).containsIgnoringCase(change);
                    });
            assertThat(f.eligibility(first).available()).isFalse();
            assertThat(f.queue).isEmpty();
            assertThat(f.prompts).hasSize(calls);
            assertThat(f.current(first).items().getFirst().attempt()).isEqualTo(first.items().getFirst().attempt());
            assertThat(f.current(first).status()).isEqualTo(AnalysisStatus.PARTIAL);
            assertThat(f.json.writeValueAsString(f.snapshot(first).analysis())).isEqualTo(before);
        }
    }

    @Test
    void providerAdmissionIsRecheckedBeforeAQueuedContinuationOpensItsJournal() throws Exception {
        try (var f = new Fixture(database)) {
            var first = f.start("provider-closed-while-queued");
            var decision = f.eligibility(first);
            var before = f.json.writeValueAsString(f.snapshot(first).analysis());
            int calls = f.prompts.size();
            f.continueWith(first, new ContinueAnalysisRequest(decision.snapshotId(), decision.continuationVersion()));
            f.providerBinding = (projectId, targets, requested, username, context) -> {
                throw PortfolioException.conflict("Project provider binding is closed");
            };
            f.runQueued();
            assertThat(f.current(first).status()).isEqualTo(AnalysisStatus.FAILED);
            assertThat(f.current(first).errorSummary()).contains("closed");
            assertThat(f.prompts).hasSize(calls);
            assertThat(f.classifications.get()).isEqualTo(1);
            assertThat(f.json.writeValueAsString(f.snapshot(first).analysis())).isEqualTo(before);
        }
    }

    @Test
    void unchangedProjectBindingContinuesWithExactlyTheFrozenProviderAndRequirementVersion() throws Exception {
        try (var f = new Fixture(database)) {
            var first = f.start("provider-still-admitted");
            var decision = f.eligibility(first);
            AtomicInteger admissions = new AtomicInteger();
            f.providerBinding = (projectId, targets, requested, username, context) -> {
                assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
                assertThat(targets).containsExactly(new ProjectProviderBinding.Target(f.requirementId,
                        first.items().getFirst().requirementVersionId()));
                admissions.incrementAndGet();
                return Optional.of(first.provider());
            };
            f.continueWith(first, new ContinueAnalysisRequest(decision.snapshotId(), decision.continuationVersion()));
            f.runQueued();
            var completed = f.current(first);
            assertThat(completed.status()).as(completed.errorSummary()).isEqualTo(AnalysisStatus.SUCCESS);
            assertThat(completed.provider()).isEqualTo(first.provider());
            assertThat(completed.items().getFirst().requirementVersionId())
                    .isEqualTo(first.items().getFirst().requirementVersionId());
            assertThat(f.snapshot(completed).analysis().getRecovery().id()).isEqualTo(decision.continuationId());
            assertThat(f.prompts).doesNotHaveDuplicates();
            assertThat(admissions).hasPositiveValue();
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void acceptedClarificationSurvivesRestartWhileIndependentBudgetWorkCompletes(boolean sourceQuestion) throws Exception {
        try (var f = new Fixture(database)) {
            f.explicitSources = Set.of("BP-000", "BP-032");
            f.clarifySource = sourceQuestion;
            f.clarifyRelation = !sourceQuestion;
            var first = f.start("open-domain-question");
            var original = f.snapshot(first);
            var recovery = original.analysis().getRecovery();
            assertThat(first.status()).isEqualTo(AnalysisStatus.PARTIAL);
            assertThat(recovery.state()).isEqualTo("STOPPED");
            assertThat(recovery.openQuestions()).singleElement().satisfies(question -> {
                assertThat(question.error()).contains(Fixture.OPEN_QUESTION);
                assertThat(question.skipped()).isFalse();
                assertThat(question.outcomeUncertain()).isFalse();
            });
            assertThat(original.analysis().getRelationSearchReport().warnings())
                    .anyMatch(warning -> warning.startsWith("SOURCE_LIMIT:"));
            var question = recovery.openQuestions().getFirst();
            String originalEvidence = f.questionEvidence(recovery.id(), question.key());
            assertThat(f.questionState(recovery.id(), question.key())).isEqualTo("CLARIFICATION");
            int callsBeforeDecision = f.prompts.size();

            f.restart();
            var decision = f.eligibility(first);
            assertThat(decision.available()).as(decision.reason()).isTrue();
            assertThat(f.prompts).hasSize(callsBeforeDecision);
            f.continueWith(first, new ContinueAnalysisRequest(decision.snapshotId(), decision.continuationVersion()));
            f.runQueued();
            var completed = f.current(first);
            var latest = f.snapshot(completed);
            assertThat(completed.status()).isEqualTo(AnalysisStatus.PARTIAL);
            assertThat(latest.analysis().getRecovery().state()).isEqualTo("COMPLETED_WITH_GAPS");
            assertThat(latest.analysis().getRecovery().openQuestions()).containsExactly(question);
            assertThat(f.questionState(recovery.id(), question.key())).isEqualTo("CLARIFICATION");
            assertThat(f.questionEvidence(recovery.id(), question.key())).isEqualTo(originalEvidence);
            var report = latest.analysis().getRelationSearchReport();
            assertThat(report.maxCalls()).isEqualTo(24);
            assertThat(report.totalCalls()).isBetween(1, 24);
            assertThat(report.progress().assessedSources()).isEqualTo(33);
            assertThat(report.progress().pendingSearches()).isZero();
            assertThat(report.progress().unresolvedSearches()).isGreaterThan(0);
            assertThat(report.isSearchExhausted()).isFalse();
            assertThat(report.result().edges()).anyMatch(edge -> edge.sourceId().equals("BP-032"));
            assertThat(f.prompts).doesNotHaveDuplicates();
            assertThat(f.classifications.get()).isEqualTo(1);
            assertThat(f.eligibility(completed).available()).isFalse();
            assertThatThrownBy(() -> f.continueWith(completed, new ContinueAnalysisRequest(
                    latest.summary().id(), latest.analysis().getRecovery().version())))
                    .isInstanceOf(PortfolioException.class);
            assertThat(f.service.listSnapshots(f.projectId, f.requirementId, "owner", f.scope)).hasSize(2);
            assertThat(f.service.getSnapshot(f.projectId, original.summary().id(), "owner", f.scope)
                    .analysis().getRecovery().openQuestions()).containsExactly(question);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"UNASSESSED", "FAILED", "ATTEMPT", "UNKNOWN"})
    void aClarificationLikeErrorCannotDisguiseABlockingPersistedQuestionState(String actualState) throws Exception {
        try (var f = new Fixture(database)) {
            f.explicitSources = Set.of("BP-000", "BP-032");
            f.clarifyRelation = true;
            var first = f.start("blocked-checkpoint-state");
            assertThat(f.eligibility(first).available()).isTrue();
            var recovery = f.snapshot(first).analysis().getRecovery();
            assertThat(recovery.openQuestions()).hasSize(1);
            f.transaction(em -> assertThat(em.createQuery("update AnalysisQuestionCheckpoint q set q.state=:state "
                            + "where q.run.id=:id and q.state='CLARIFICATION'")
                    .setParameter("id", recovery.id()).setParameter("state", actualState).executeUpdate()).isEqualTo(1));
            int calls = f.prompts.size();
            assertThat(f.eligibility(first).available()).isFalse();
            assertThatThrownBy(() -> f.continueWith(first, new ContinueAnalysisRequest(
                    first.items().getFirst().snapshotId(), recovery.version())))
                    .isInstanceOf(PortfolioException.class);
            assertThat(f.prompts).hasSize(calls);
            assertThat(f.current(first).items().getFirst().attempt()).isEqualTo(1);
        }
    }

    @Test
    void newerRequirementVersionCannotReuseOldContinuationAuthority() throws Exception {
        try (var f = new Fixture(database)) {
            var first = f.start("version");
            var decision = f.eligibility(first);
            int calls = f.prompts.size();
            Long oldVersion = first.items().getFirst().requirementVersionId();
            f.transaction(em -> {
                var requirement = em.find(ProjectRequirement.class, f.requirementId);
                var next = f.version(requirement, 2);
                em.persist(next); em.flush(); requirement.pointToVersion(next.getId(), Instant.now());
            });
            assertThat(f.eligibility(first).available()).isFalse();
            assertThat(f.eligibility(first).reason()).contains("version changed");
            assertThatThrownBy(() -> f.continueWith(first,
                    new ContinueAnalysisRequest(decision.snapshotId(), decision.continuationVersion())))
                    .isInstanceOf(PortfolioException.class).hasMessageContaining("version changed");
            assertThat(f.current(first).items().getFirst().requirementVersionId()).isEqualTo(oldVersion);
            assertThat(f.prompts).hasSize(calls);
            var next = f.start("version-new");
            assertThat(next.items().getFirst().requirementVersionId()).isNotEqualTo(oldVersion);
            assertThat(f.snapshot(next).analysis().getRecovery().id()).isNotEqualTo(decision.continuationId());
        }
    }

    @Test
    void aChangedWorkerVersionTakesPrecedenceOverMalformedLegacyPolicyInputs() throws Exception {
        try (var f = new Fixture(database)) {
            var first = f.start("worker-version-precedence");
            var decision = f.eligibility(first);
            assertThat(decision.available()).as(decision.reason()).isTrue();
            f.continueWith(first, new ContinueAnalysisRequest(decision.snapshotId(), decision.continuationVersion()));
            f.transaction(em -> {
                var requirement = em.find(ProjectRequirement.class, f.requirementId);
                var next = f.version(requirement, 2);
                em.persist(next);
                em.flush();
                requirement.pointToVersion(next.getId(), Instant.now());
            });
            f.replaceAnalysisWithLegacyWarning(decision.snapshotId());
            int calls = f.prompts.size();
            f.runQueued();
            var rejected = f.current(first);
            assertThat(rejected.status()).isEqualTo(AnalysisStatus.FAILED);
            assertThat(rejected.errorSummary()).contains("requirement version or continuation snapshot changed");
            assertThat(f.prompts).hasSize(calls);
        }
    }

    @Test
    void pinnedRequirementVersionCanResumeAfterANewerVersionBecomesCurrent() throws Exception {
        var binding = new AnalysisModelBinding(AnalysisModelBinding.State.RESOLVED, "repository", "owned-workspace",
                "draft", "a".repeat(40), 2L, "PROJECT_DSL", "b".repeat(64), "catalogue-v1",
                "1", Set.of("BP", "IP"), AnalysisScope.full(), "brief-1", Map.of(), List.of(), Set.of(), null);
        try (var f = new Fixture(database, binding)) {
            var version = new TransactionTemplate(f.transactions).execute(status ->
                    f.shared.find(ProjectRequirement.class, f.requirementId).getCurrentVersionId());
            var first = f.service.analyzeProject(f.projectId, new AnalyzeProjectRequest(List.of(f.requirementId),
                    false, "CUSTOM_OPENAI", 100, "pinned-version", null, version), "owner", f.scope);
            assertThat(first.status()).as(first.errorSummary()).isEqualTo(AnalysisStatus.PARTIAL);
            assertThat(f.snapshot(first).analysis().getModelBinding()).isEqualTo(binding);
            f.transaction(em -> {
                var requirement = em.find(ProjectRequirement.class, f.requirementId);
                var next = f.version(requirement, 2);
                em.persist(next);
                em.flush();
                requirement.pointToVersion(next.getId(), Instant.now());
            });
            var decision = f.eligibility(first);
            assertThat(decision.available()).as(decision.reason()).isTrue();
            assertThat(decision.requirementVersionId()).isEqualTo(version);
            assertThatThrownBy(() -> f.continueWith(first,
                    new ContinueAnalysisRequest("another-snapshot", decision.continuationVersion())))
                    .isInstanceOf(PortfolioException.class).hasMessageContaining("refresh before continuing");
            int originalCalls = f.prompts.size();
            f.continueWith(first, new ContinueAnalysisRequest(decision.snapshotId(), decision.continuationVersion()));
            f.runQueued();
            var resumed = f.current(first);
            var result = f.snapshot(resumed);
            assertThat(resumed.items().getFirst().attempt()).isEqualTo(2);
            assertThat(result.summary().id()).isNotEqualTo(decision.snapshotId());
            assertThat(result.summary().requirementVersionId()).isEqualTo(version);
            assertThat(result.analysis().getRecovery().id()).isEqualTo(decision.continuationId());
            assertThat(result.analysis().getModelBinding()).isEqualTo(binding);
            assertThat(f.prompts.subList(originalCalls, f.prompts.size())).isNotEmpty()
                    .allSatisfy(prompt -> assertThat(prompt).contains(Fixture.TEXT).doesNotContain("retains access history"));
        }
    }

    @Test
    void queuedContinuationCanBeCancelledWithoutConsumingAnotherCycle() throws Exception {
        try (var f = new Fixture(database)) {
            var first = f.start("cancel");
            var decision = f.eligibility(first);
            f.continueWith(first, new ContinueAnalysisRequest(decision.snapshotId(), decision.continuationVersion()));
            f.jobControl.cancel(first.id(), f.projectId, "owner", f.scope);
            int calls = f.prompts.size();
            f.runQueued();
            assertThat(f.current(first).status()).isEqualTo(AnalysisStatus.CANCELLED);
            assertThat(f.eligibility(first).available()).isFalse();
            assertThatThrownBy(() -> f.continueWith(first,
                    new ContinueAnalysisRequest(decision.snapshotId(), decision.continuationVersion())))
                    .isInstanceOf(PortfolioException.class);
            assertThat(f.prompts).hasSize(calls);
            assertThat(f.service.listSnapshots(f.projectId, f.requirementId, "owner", f.scope)).hasSize(1);
        }
    }

    @Test
    void anotherTenantCannotReadOrPrepareThePartialItem() throws Exception {
        try (var f = new Fixture(database)) {
            var first = f.start("tenant");
            var decision = f.eligibility(first);
            var other = new WorkspaceContext("owner", "another-workspace", "draft", "repository");
            assertThatThrownBy(() -> f.service.getContinuation(first.id(), f.projectId,
                    first.items().getFirst().id(), "owner", other)).isInstanceOf(PortfolioException.class);
            assertThatThrownBy(() -> f.service.enqueueContinuation(first.id(), f.projectId,
                    first.items().getFirst().id(), new ContinueAnalysisRequest(decision.snapshotId(), decision.continuationVersion()),
                    "owner", other)).isInstanceOf(PortfolioException.class);
            assertThat(f.prompts).hasSize(24);
            assertThat(f.current(first).items().getFirst().attempt()).isEqualTo(1);
        }
    }

    @Test
    void switchingToArtemisCannotSilentlyRunALocalContinuation() throws Exception {
        try (var f = new Fixture(database)) {
            var first = f.start("transport");
            var decision = f.eligibility(first);
            f.replaceAnalysisWithLegacyWarning(decision.snapshotId());
            f.transport = "artemis";
            f.restart();
            var rejected = f.eligibility(first);
            assertThat(rejected.available()).isFalse();
            assertThat(rejected.reason()).contains("Artemis");
            assertThat(rejected.continuationId()).isEqualTo("legacy");
            assertThatThrownBy(() -> f.continueWith(first,
                    new ContinueAnalysisRequest(decision.snapshotId(), decision.continuationVersion())))
                    .isInstanceOf(PortfolioException.class).hasMessageContaining("Artemis");
            assertThat(f.prompts).hasSize(24);
        }
    }

    @Test
    void copilotReevaluatesExistingPassSnapshotsWhileKeepingVerificationJournalsIndependent() throws Exception {
        try (var f = new Fixture(database)) {
            String operationId = "a".repeat(64);
            var key = new CopilotOperationKey(false, operationId, 1, 2, AnalysisAutomationProfile.EXHAUSTIVE, false, false);
            var first = f.start(key.value());
            var firstQueries = List.copyOf(f.prompts);
            var second = f.start(key.forPass(2).value());
            var firstRecovery = f.eligibility(first);
            var secondRecovery = f.eligibility(second);
            assertThat(firstRecovery.continuationId()).isNotEqualTo(secondRecovery.continuationId());
            assertThat(f.prompts.subList(24, 48)).isEqualTo(firstQueries);
            assertThat(f.classifications.get()).isEqualTo(2);
            var partial = f.copilot.resumeOperation(f.projectId, operationId, "owner", f.scope);
            assertThat(partial.status()).isEqualTo(AnalysisStatus.PARTIAL);
            assertThat(partial.jobs()).hasSize(2);

            f.continueWith(first, new ContinueAnalysisRequest(firstRecovery.snapshotId(), firstRecovery.continuationVersion()));
            assertThat(f.copilot.getOperation(f.projectId, operationId, "owner", f.scope).status()).isEqualTo(AnalysisStatus.PENDING);
            f.runQueued();
            var once = f.copilot.resumeOperation(f.projectId, operationId, "owner", f.scope);
            assertThat(once.status()).isEqualTo(AnalysisStatus.PARTIAL);
            assertThat(once.selectedSnapshotId()).isEqualTo(f.current(first).items().getFirst().snapshotId());
            assertThat(once.jobs()).extracting(AnalysisJobView::status)
                    .containsExactly(AnalysisStatus.SUCCESS, AnalysisStatus.PARTIAL);
            assertThat(f.current(second).items().getFirst().attempt()).isEqualTo(1);
            var firstTail = List.copyOf(f.prompts.subList(48, f.prompts.size()));
            assertThat(firstTail).doesNotContainAnyElementsOf(firstQueries);

            f.continueWith(second, new ContinueAnalysisRequest(secondRecovery.snapshotId(), secondRecovery.continuationVersion()));
            int beforeLast = f.prompts.size();
            f.runQueued();
            var completed = f.copilot.resumeOperation(f.projectId, operationId, "owner", f.scope);
            assertThat(completed.status()).isEqualTo(AnalysisStatus.SUCCESS);
            assertThat(completed.verificationPasses()).isEqualTo(2);
            assertThat(completed.jobs()).hasSize(2);
            assertThat(completed.selectedSnapshotId()).isIn(f.current(first).items().getFirst().snapshotId(),
                    f.current(second).items().getFirst().snapshotId());
            assertThat(completed.selectedSnapshotId()).isNotIn(firstRecovery.snapshotId(), secondRecovery.snapshotId());
            assertThat(f.prompts.subList(beforeLast, f.prompts.size())).isEqualTo(firstTail);
            assertThat(f.classifications.get()).isEqualTo(2);
            assertThat(f.service.listSnapshots(f.projectId, f.requirementId, "owner", f.scope)).hasSize(4);
        }
    }

    @Test
    void cancellationOfAnotherCopilotPassAlsoBlocksBudgetContinuation() throws Exception {
        try (var f = new Fixture(database)) {
            var key = new CopilotOperationKey(false, "b".repeat(64), 1, 2, AnalysisAutomationProfile.EXHAUSTIVE, false, false);
            var first = f.start(key.value());
            var second = f.start(key.forPass(2).value());
            var decision = f.eligibility(first);
            var secondDecision = f.eligibility(second);
            f.continueWith(second, new ContinueAnalysisRequest(secondDecision.snapshotId(), secondDecision.continuationVersion()));
            f.jobControl.cancel(second.id(), f.projectId, "owner", f.scope);
            assertThat(f.eligibility(first).available()).isFalse();
            assertThat(f.eligibility(first).reason()).contains("cancelled");
            assertThatThrownBy(() -> f.continueWith(first,
                    new ContinueAnalysisRequest(decision.snapshotId(), decision.continuationVersion())))
                    .isInstanceOf(PortfolioException.class).hasMessageContaining("cancelled");
            assertThat(f.prompts).hasSize(48);
        }
    }

    static final class Fixture implements AutoCloseable {
        static final String TEXT = "The business process reads existing evidence.";
        static final String OPEN_QUESTION = "Which existing evidence is retained as a recognized record?";
        final WorkspaceContext scope = new WorkspaceContext("owner", "owned-workspace", "draft", "repository");
        final JsonMapper json = JsonMapper.builder().build();
        final AtomicInteger classifications = new AtomicInteger();
        final RelationSearchBudgetSettings relationBudgets = mock(RelationSearchBudgetSettings.class);
        final List<String> prompts = new ArrayList<>();
        final List<String> sql = new ArrayList<>();
        final ArrayDeque<Runnable> queue = new ArrayDeque<>();
        final String url;
        final TaxonomyService catalogue = mock(TaxonomyService.class);
        final Map<String, TaxonomyNode> nodes = new LinkedHashMap<>();
        final Map<String, Double> scores = new LinkedHashMap<>();
        final List<TaxonomyNodeDto> tree;
        final LlmService llm = mock(LlmService.class);
        Set<String> explicitSources = Set.of("BP-000", "BP-001", "BP-002", "BP-003", "BP-032");
        boolean clarifySource;
        boolean clarifyRelation;
        String transport = "local";
        ProjectProviderBinding providerBinding = ProjectProviderBinding.NONE;
        SessionFactory factory;
        JpaTransactionManager transactions;
        EntityManager shared;
        PortfolioJsonCodec snapshotCodec;
        PortfolioAnalysisPersistenceService persistence;
        ProjectRequirementAnalysisService service;
        PortfolioAnalysisWorkQueue workQueue;
        PortfolioAnalysisClaimPersistenceService claims;
        ProjectAnalysisContinuationService portfolioContinuations;
        AnalysisContinuationStore journals;
        AnalysisContinuationService continuation;
        AnalyzeRequirementUseCase useCase;
        ProjectAnalysisJournalRecoveryService journalRecovery;
        CopilotJobControlService jobControl;
        CopilotAutomationService copilot;
        Long projectId;
        Long requirementId;

        final AnalysisModelBinding binding;
        final UUID boundOwner;
        final WorkspaceActorAccess workspaceActors;

        Fixture(Path directory) throws Exception {
            this(directory, null);
        }

        Fixture(Path directory, AnalysisModelBinding binding) throws Exception {
            this(directory, binding, null, WorkspaceActorAccess.unavailable());
        }

        Fixture(Path directory, AnalysisModelBinding binding, UUID boundOwner, WorkspaceActorAccess workspaceActors) throws Exception {
            this.binding = binding;
            this.boundOwner = boundOwner;
            this.workspaceActors = workspaceActors;
            url = "jdbc:hsqldb:file:" + directory.resolve("continuation");
            node("BP", "BP", null); node("IP", "IP", null); node("IP-record", "IP", "IP");
            for (int i = 0; i < 33; i++) {
                String id = "BP-%03d".formatted(i); node(id, "BP", "BP"); scores.put(id, 0.5d);
            }
            scores.put("BP", 16.5d); scores.put("IP", 0d);
            TaxonomyNodeDto bp = dto(nodes.get("BP"));
            bp.setChildren(IntStream.range(0, 33).mapToObj(i -> dto(nodes.get("BP-%03d".formatted(i)))).toList());
            TaxonomyNodeDto ip = dto(nodes.get("IP")); ip.setChildren(List.of(dto(nodes.get("IP-record"))));
            tree = List.of(bp, ip);
            when(catalogue.getFullTree()).thenReturn(tree);
            when(catalogue.getNodeByCode(anyString())).thenAnswer(call -> nodes.get(call.getArgument(0)));
            when(catalogue.getRootNodes()).thenReturn(List.of(nodes.get("IP")));
            when(catalogue.getChildrenOf(anyString())).thenAnswer(call -> childrenOf(call.getArgument(0)));
            // Keep production context capture around the fixture's explicit scalar catalogue.
            // Both catalogue views use the same children when determining endpoint specificity.
            TaxonomyService relationCatalogue = new TaxonomyService(null, null, null) {
                @Override public TaxonomyNode getNodeByCode(String code) { return nodes.get(code); }
                @Override public List<TaxonomyNode> getChildrenOf(String parentCode) { return childrenOf(parentCode); }
            };
            when(catalogue.getRelationAssessmentDescriptions(anyList())).thenAnswer(call ->
                    relationCatalogue.getRelationAssessmentDescriptions(call.getArgument(0)));
            when(llm.getActiveProviderName()).thenReturn("CUSTOM_OPENAI");
            when(llm.getActiveProviderId()).thenReturn(LlmProvider.CUSTOM_OPENAI.id());
            when(llm.supportsGenerativeCompletion()).thenReturn(true);
            when(llm.recoveryPolicyFingerprint(any())).thenReturn("reference-provider-and-prompts-v1");
            when(llm.analyzeWithBudget(anyString())).thenAnswer(call -> {
                String original = call.getArgument(0);
                var detail = AnalysisCheckpointSession.evaluate("root-and-children-reference", llm.getActiveProviderName(),
                        List.copyOf(scores.keySet()), original, () -> {
                            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
                            classifications.incrementAndGet();
                            var reply = new LlmCallDetail(); reply.setScores(scores);
                            reply.setReasons(Map.of("BP-032", "A separately requested low-share contribution"));
                            reply.setProvider(llm.getActiveProviderName()); reply.setPrompt(original); reply.setRawResponse(json.writeValueAsString(scores));
                            return reply;
                        });
                var result = new AnalysisResult(detail.getScores(), tree);
                result.setReasons(detail.getReasons()); result.setStatus("SUCCESS"); return result;
            });
            when(llm.callLlmRaw(anyString(), any(LlmCompletionOptions.class))).thenAnswer(call -> answer(call.getArgument(0)));
            open(true);
            transaction(em -> {
                var project = new ArchitectureProject(PortfolioScope.key("owner", scope), scope.workspaceId(), "owner",
                        "REFERENCE", "Continuation reference", "", ProjectStatus.PLANNING, Instant.now());
                em.persist(project); em.flush(); projectId = project.getId();
                var requirement = new ProjectRequirement(project, "R1", "Read evidence", RequirementStatus.DRAFT,
                        1, Criticality.MEDIUM, RequirementType.FUNCTIONAL, ReviewStatus.PROPOSED, "owner", Instant.now());
                em.persist(requirement); em.flush(); requirementId = requirement.getId();
                var version = version(requirement, 1); em.persist(version); em.flush();
                requirement.pointToVersion(version.getId(), Instant.now());
            });
        }

        private void open(boolean create) {
            Configuration configuration = new Configuration();
            configuration.getProperties().put("hibernate.session_factory.statement_inspector",
                    (org.hibernate.resource.jdbc.spi.StatementInspector) statement -> {
                        sql.add(statement);
                        return statement;
                    });
            for (Class<?> entity : List.of(ArchitectureProject.class, ProjectRequirement.class,
                    ProjectRequirementVersion.class, RequirementAnalysisJob.class, RequirementAnalysisJobItem.class,
                    RequirementAnalysisSnapshot.class, SnapshotReference.class,
                    RequirementElementMapping.class, RequirementRelationMapping.class,
                    AnalysisContinuationRun.class, AnalysisQuestionCheckpoint.class, UserWorkspace.class,
                    PortfolioAnalysisRecoveryReceipt.class)) configuration.addAnnotatedClass(entity);
            factory = configuration.setProperty("hibernate.connection.driver_class", "org.hsqldb.jdbc.JDBCDriver")
                    .setProperty("hibernate.connection.url", url).setProperty("hibernate.hbm2ddl.auto", create ? "create" : "validate")
                    .setProperty("hibernate.search.enabled", "false").buildSessionFactory();
            transactions = new JpaTransactionManager(factory);
            shared = SharedEntityManagerCreator.createSharedEntityManager(factory);
            var repositories = new JpaRepositoryFactory(shared);
            var projects = repositories.getRepository(ArchitectureProjectRepository.class);
            var requirements = repositories.getRepository(ProjectRequirementRepository.class);
            var versions = repositories.getRepository(ProjectRequirementVersionRepository.class);
            var jobs = repositories.getRepository(RequirementAnalysisJobRepository.class);
            var items = repositories.getRepository(RequirementAnalysisJobItemRepository.class);
            var snapshots = repositories.getRepository(RequirementAnalysisSnapshotRepository.class);
            var codec = new PortfolioJsonCodec(json);
            var fingerprints = mock(PortfolioFingerprintService.class);
            when(fingerprints.taxonomyFingerprint()).thenReturn("catalogue-v1");
            when(fingerprints.promptFingerprint()).thenReturn("prompts-v1");
            var projectTarget = new ProjectPortfolioService(projects, requirements, versions,
                    mock(ProjectSolutionRepository.class), mock(ProjectConflictRepository.class), fingerprints,
                    codec, mock(ReformulationPositiveReviewGuard.class));
            ReflectionTestUtils.setField(projectTarget, "entityManager", shared);
            var projectService = proxied(projectTarget);
            var bindings = new org.springframework.beans.factory.support.DefaultListableBeanFactory();
            bindings.registerSingleton("providerBinding", (ProjectProviderBinding) (projectId, targets, requested, username, context) ->
                    providerBinding.admittedProvider(projectId, targets, requested, username, context));
            persistence = proxied(new PortfolioAnalysisPersistenceService(projects, requirements, versions, jobs, items,
                    snapshots, repositories.getRepository(RequirementElementMappingRepository.class),
                    repositories.getRepository(RequirementRelationMappingRepository.class), mock(AnalysisHypothesisLinkPort.class),
                    codec, new PortfolioSnapshotSelectionReader(shared, codec), new PortfolioSnapshotEvidenceReader(shared, codec),
                    bindings.getBeanProvider(ProjectProviderBinding.class)));
            claims = proxied(new PortfolioAnalysisClaimPersistenceService(items, persistence, mock(HypothesisService.class)));
            workQueue = proxied(new PortfolioAnalysisWorkQueue(jobs, items, codec));
            var recovery = proxied(new PortfolioAnalysisRecoveryService(jobs, items, projectService, persistence));
            var budget = mock(AiPromptBudgetPolicy.class);
            var relations = new RequirementRelationSearchService(catalogue, new RelationCompatibilityMatrix(), llm, budget);
            // Exercise explicit manual continuation with fixed source and prompt packing.
            when(relationBudgets.snapshot()).thenReturn(new RelationSearchBudgetSettings.Snapshot(24, 4096, false, 32, 512));
            ReflectionTestUtils.setField(relations, "budgetSettings", relationBudgets);
            ReflectionTestUtils.setField(relations, "batchSize", 3);
            ReflectionTestUtils.setField(relations, "maxPromptCharacters", 16_000);
            if (create) transaction(em -> {
                var workspace = new UserWorkspace();
                workspace.setUsername("owner");
                workspace.setWorkspaceId(scope.workspaceId());
                workspace.setCreatedAt(Instant.now());
                if (boundOwner != null) workspace.assignOwnerPrincipal(boundOwner);
                em.persist(workspace);
            });
            var workspaces = mock(WorkspaceManager.class);
            when(workspaces.getWorkspaceById(scope.workspaceId())).thenAnswer(call -> shared.createQuery(
                    "from UserWorkspace where workspaceId = :id", UserWorkspace.class)
                    .setParameter("id", scope.workspaceId()).getSingleResult());
            journals = proxied(new AnalysisContinuationStore(shared, json));
            continuation = new AnalysisContinuationService(journals,
                    catalogue, llm, workspaces, json);
            ReflectionTestUtils.setField(continuation, "relations", relations);
            ReflectionTestUtils.setField(continuation, "workspaceActors", workspaceActors);
            snapshotCodec = spy(codec);
            var portfolio = new ProjectAnalysisContinuationService(continuation, workspaces, projectService, persistence, jobs, items,
                    requirements, snapshots, new PortfolioSnapshotEvidenceReader(shared, snapshotCodec), transport);
            portfolio.configureWorkspaceActors(workspaceActors);
            var local = proxied(portfolio);
            portfolioContinuations = local;
            journalRecovery = proxied(new ProjectAnalysisJournalRecoveryService(projectService, persistence,
                    jobs, items, repositories.getRepository(PortfolioAnalysisRecoveryReceiptRepository.class),
                    local, continuation, journals, codec, transactions, transport));
            var projection = new RequirementArchitectureViewService(new com.taxonomy.architecture.pipeline.ArchitectureViewPipeline(
                    null, new com.taxonomy.architecture.pipeline.ArchitecturePipelineInvariantValidator()));
            useCase = new AnalyzeRequirementUseCase(llm, budget, projection,
                    mock(AnalysisRelationGenerator.class), mock(HypothesisService.class), mock(WorkspaceViewContextReadPort.class),
                    () -> com.taxonomy.export.DiagramViewMetadata.fromConfig(com.taxonomy.export.DiagramSelectionConfig.trace(), "trace"));
            ReflectionTestUtils.setField(useCase, "requirementRelationSearch", relations);
            if (binding != null) {
                AnalysisAdmissionModelPort model = (authorizedWorkspace, commit, revision, requestedScope) -> binding;
                persistence.admissionModels(model);
                ReflectionTestUtils.setField(continuation, "admissionModels", model);
                var archives = mock(CatalogueSnapshotService.class);
                var roots = binding.rootCodes().stream().map(code -> {
                    var root = mock(RootCatalogueSnapshot.class);
                    when(root.rootCode()).thenReturn(code);
                    return root;
                }).toList();
                when(archives.captureRevision(any(), eq(binding.catalogueRevision()), eq(Set.of()))).thenReturn(roots);
                ReflectionTestUtils.setField(continuation, "catalogueSnapshots", archives);
                ReflectionTestUtils.setField(useCase, "catalogueSnapshots", archives);
            }
            service = new ProjectRequirementAnalysisService(projectService, persistence, claims, workQueue, recovery, useCase,
                    mock(ArchitectureGapService.class), mock(ArchitecturePatternService.class), mock(ArchitectureRecommendationService.class),
                    fingerprints, llm, new TaskExecutorAdapter(queue::add), 100, 100, 900);
            service.budgetContinuations(local);
            service.journalRecoveries(journalRecovery);
            jobControl = proxied(new CopilotJobControlService(jobs, persistence, shared));
            var policy = mock(AiAutomationPolicy.class);
            when(policy.costPolicy()).thenReturn(AiCostPolicy.METERED);
            copilot = new CopilotAutomationService(service, projectService, fingerprints, policy, new CopilotResultSelector(),
                    proxied(new CopilotResultPersistenceService(requirements, snapshots, items)), mock(CopilotCompletionService.class),
                    jobControl, mock(java.util.concurrent.ExecutorService.class));
        }

        String answer(String prompt) {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            assertThat(prompt.length()).isLessThanOrEqualTo(16_000);
            prompts.add(prompt);
            var input = json.readTree(prompt.substring(prompt.lastIndexOf("INPUT\n") + 6));
            String original = input.path("original").asString();
            if (input.has("nodes")) {
                assertThat(input.get("nodes").size()).isLessThanOrEqualTo(3);
                var selections = new ArrayList<Map<String, Object>>();
                for (var node : input.get("nodes")) {
                    String id = node.path("id").asString();
                    boolean clarify = clarifySource && id.equals("BP-001");
                    boolean explicit = !clarify && explicitSources.contains(id);
                    selections.add(Map.of("nodeId", id, "outcome", clarify ? "UNRESOLVED" : explicit ? "EXPLICIT" : "REJECT",
                            "contributions", explicit ? List.of(Map.of("text", "read existing evidence", "quote", original, "condition", "")) : List.of(),
                            "rationale", explicit ? "This process reads the requested evidence" : "No distinct function is assigned to this context",
                            "question", clarify ? OPEN_QUESTION : ""));
                }
                return json.writeValueAsString(Map.of("selections", selections));
            }
            Query query = json.treeToValue(input, Query.class);
            assertThat(query.candidates()).hasSizeLessThanOrEqualTo(3);
            return json.writeValueAsString(Map.of("decisions", query.candidates().stream().map(node -> {
                if (clarifyRelation && query.contribution().source().id().equals("BP-000")
                        && query.type().equals("CONSUMES") && !node.container())
                    return new Decision(node.id(), Outcome.UNRESOLVED, "", "", null, "", "",
                            "The requirement does not define the evidence product's scope", OPEN_QUESTION);
                if (!query.type().equals("CONSUMES"))
                    return new Decision(node.id(), Outcome.REJECT, "", "", null, "", "",
                            "Reading existing evidence does not establish this relation", "");
                if (node.container())
                    return new Decision(node.id(), Outcome.DESCEND, "", "", null, "", "",
                            "Look for the existing evidence record within this category", "");
                return new Decision(node.id(), query.phase() == Phase.VERIFY ? Outcome.VERIFIED : Outcome.MATCH,
                            "existing evidence access", original, Necessity.REQUIRED, "", "", "Only existing evidence is read", "");
            }).toList()));
        }

        AnalysisJobView start(String key) { return service.analyzeProject(projectId,
                new AnalyzeProjectRequest(List.of(requirementId), false, "CUSTOM_OPENAI", 100, key), "owner", scope); }
        AnalysisJobView current(AnalysisJobView job) { return service.getJob(job.id(), projectId, "owner", scope); }
        SnapshotDetail snapshot(AnalysisJobView job) { return service.getSnapshot(projectId, job.items().getFirst().snapshotId(), "owner", scope); }
        AnalysisContinuationView eligibility(AnalysisJobView job) { return service.getContinuation(job.id(), projectId, job.items().getFirst().id(), "owner", scope); }
        AnalysisJobView continueWith(AnalysisJobView job, ContinueAnalysisRequest request) {
            return service.enqueueContinuation(job.id(), projectId, job.items().getFirst().id(), request, "owner", scope);
        }
        void runQueued() { while (!queue.isEmpty()) queue.remove().run(); }
        void replaceWithPackedAnalysis(String snapshotId) throws Exception {
            String source;
            try (var connection = DriverManager.getConnection(url);
                 var query = connection.prepareStatement("select analysis_payload from req_analysis_snapshot where id=?")) {
                query.setString(1, snapshotId);
                try (var rows = query.executeQuery()) {
                    assertThat(rows.next()).isTrue();
                    source = rows.getString(1);
                }
            }
            String packed = packedAnalysis(source);
            transaction(em -> assertThat(em.createNativeQuery(
                    "update req_analysis_snapshot set analysis_payload = :payload where id = :id")
                    .setParameter("payload", packed).setParameter("id", snapshotId).executeUpdate()).isEqualTo(1));
        }
        void replaceAnalysisWithLegacyWarning(String snapshotId) {
            // Fault injection at the persistence boundary for historically nullable policy data.
            var legacy = new AnalysisResult();
            legacy.setStatus("PARTIAL");
            legacy.setRecovery(new AnalysisRecoveryView("legacy", 1, "STOPPED", 0, 0, null, List.of()));
            legacy.setWarnings(Collections.singletonList(null));
            transaction(em -> assertThat(em.createNativeQuery(
                    "update req_analysis_snapshot set analysis_payload = :payload where id = :id")
                    .setParameter("payload", json.writeValueAsString(legacy))
                    .setParameter("id", snapshotId).executeUpdate()).isEqualTo(1));
        }
        String questionEvidence(String run, String question) { return questionColumn(run, question, "detailJson"); }
        String questionState(String run, String question) { return questionColumn(run, question, "state"); }
        private String questionColumn(String run, String question, String column) {
            return new TransactionTemplate(transactions).execute(status -> shared.createQuery(
                            "select q." + column + " from AnalysisQuestionCheckpoint q where q.run.id=:run and q.questionKey=:question", String.class)
                    .setParameter("run", run).setParameter("question", question).getSingleResult());
        }
        void transaction(Consumer<EntityManager> operation) { new TransactionTemplate(transactions).executeWithoutResult(status -> operation.accept(shared)); }
        ProjectRequirementVersion version(ProjectRequirement requirement, int number) {
            String text = number == 1 ? TEXT : TEXT + " The archive retains access history.";
            String hash;
            try { hash = HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(java.nio.charset.StandardCharsets.UTF_8))); }
            catch (java.security.NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
            return new ProjectRequirementVersion(requirement, number, text, hash, "reference", "owner", Instant.now(),
                    null, null, null, null, null, null);
        }
        @SuppressWarnings("unchecked") <T> T proxied(T target) {
            var proxy = new ProxyFactory(target); proxy.setProxyTargetClass(true);
            proxy.addAdvice(new TransactionInterceptor(transactions, new AnnotationTransactionAttributeSource()));
            return (T) proxy.getProxy();
        }
        private List<TaxonomyNode> childrenOf(String parentCode) {
            return nodes.values().stream().filter(node -> Objects.equals(node.getParentCode(), parentCode)).toList();
        }
        void node(String id, String root, String parent) {
            var node = new TaxonomyNode(); node.setCode(id); node.setNameEn(id); node.setDescriptionEn("Reference evidence function " + id);
            node.setTaxonomyRoot(root); node.setParentCode(parent); node.setLevel(parent == null ? 0 : 1); nodes.put(id, node);
        }
        TaxonomyNodeDto dto(TaxonomyNode node) {
            var dto = new TaxonomyNodeDto(); dto.setCode(node.getCode()); dto.setNameEn(node.getNameEn());
            dto.setDescriptionEn(node.getDescriptionEn()); dto.setTaxonomyRoot(node.getTaxonomyRoot());
            dto.setParentCode(node.getParentCode()); dto.setLevel(node.getLevel()); return dto;
        }
        void restart() throws Exception { close(); queue.clear(); open(false); }
        @Override public void close() throws Exception {
            factory.close();
            try (var connection = DriverManager.getConnection(url); var statement = connection.createStatement()) {
                statement.execute("SHUTDOWN");
            }
        }
    }
}
