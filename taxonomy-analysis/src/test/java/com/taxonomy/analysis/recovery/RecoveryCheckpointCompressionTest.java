package com.taxonomy.analysis.recovery;

import com.taxonomy.analysis.relations.RelationSearchProtocol;
import com.taxonomy.analysis.service.AnalysisStoppedException;
import com.taxonomy.dto.AnalysisPercentages;
import com.taxonomy.dto.AnalysisResult;
import com.taxonomy.dto.LlmCallDetail;
import com.taxonomy.dto.RelationSearchModel.Contribution;
import com.taxonomy.dto.RelationSearchModel.Direction;
import com.taxonomy.dto.RelationSearchModel.Node;
import com.taxonomy.dto.RelationSearchModel.Outcome;
import com.taxonomy.dto.RelationSearchModel.Phase;
import com.taxonomy.dto.RelationSearchModel.Query;
import com.taxonomy.dto.RequirementNodeAssessment;
import com.taxonomy.dto.RequirementNodeAssessment.*;
import com.taxonomy.dto.RootAssessment;
import com.taxonomy.workspace.service.WorkspaceContext;
import jakarta.persistence.EntityManager;
import org.aopalliance.intercept.MethodInterceptor;
import org.hibernate.SessionFactory;
import org.hibernate.cfg.Configuration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.ObjectMapper;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

/** Real SQL checks for the representation boundary; provider answers remain complete logical values. */
class RecoveryCheckpointCompressionTest {
    private static final int FIELD_LIMIT = 2_000_000;
    private static final long RUN_LIMIT = 24_000_000;
    private static final WorkspaceContext SCOPE = new WorkspaceContext("owner", "workspace", "draft", "repository");

    private record Stored(String nodes, String prompt, String detail, String state, int attempts, String hash,
                          long payloadCharacters, long version, String runState) { }

    private static final class Database implements AutoCloseable {
        final String id = UUID.randomUUID().toString();
        final String token = UUID.randomUUID().toString();
        final ObjectMapper mapper = new ObjectMapper();
        final List<String> sql = new ArrayList<>();
        final SessionFactory factory = new Configuration()
                .addAnnotatedClass(AnalysisContinuationRun.class).addAnnotatedClass(AnalysisQuestionCheckpoint.class)
                .setProperty("hibernate.connection.driver_class", "org.hsqldb.jdbc.JDBCDriver")
                .setProperty("hibernate.connection.url", "jdbc:hsqldb:mem:compressed-checkpoints-" + id)
                .setProperty("hibernate.hbm2ddl.auto", "create-drop")
                .setProperty("hibernate.search.enabled", "false")
                .setProperty("hibernate.generate_statistics", "true")
                .setStatementInspector(statement -> { sql.add(statement); return statement; })
                .buildSessionFactory();

        Database() {
            transaction(em -> {
                var run = new AnalysisContinuationRun(); run.id = id; run.username = SCOPE.username();
                run.workspaceId = SCOPE.workspaceId(); run.branchName = SCOPE.currentBranch(); run.repositoryId = SCOPE.repositoryId();
                run.inputHash = "0".repeat(64); run.requestJson = "{}"; run.state = "RUNNING"; run.claimToken = token;
                run.claimUntil = System.currentTimeMillis() + 120_000;
                run.resultJson = mapper.writeValueAsString(new AnalysisResult(Map.of(), List.of()));
                em.persist(run); return null;
            });
            resetSql();
        }
        AnalysisContinuationStore store(EntityManager em) { return new AnalysisContinuationStore(em, mapper); }
        AnalysisContinuationStore.Claim claim() { return new AnalysisContinuationStore.Claim(id, token, null); }
        <T> T transaction(Function<EntityManager, T> action) {
            try (var em = factory.createEntityManager()) {
                em.getTransaction().begin();
                try {
                    T result = action.apply(em); em.getTransaction().commit(); return result;
                } catch (RuntimeException | Error failure) {
                    if (em.getTransaction().isActive()) em.getTransaction().rollback();
                    throw failure;
                }
            }
        }
        Stored stored(AnalysisCheckpointSession.Question input) {
            return transaction(em -> {
                var run = em.find(AnalysisContinuationRun.class, id);
                var q = em.find(AnalysisQuestionCheckpoint.class, id + ":" + input.key());
                return new Stored(q.nodeCodes, q.prompt, q.detailJson, q.state, q.attempts, q.inputHash,
                        run.payloadCharacters, run.version, run.state);
            });
        }
        void legacy(AnalysisCheckpointSession.Question input, String state, String detail) {
            transaction(em -> {
                var run = em.find(AnalysisContinuationRun.class, id);
                var q = new AnalysisQuestionCheckpoint(); q.id = id + ":" + input.key(); q.run = run;
                q.questionKey = input.key(); q.inputHash = input.inputHash(); q.provider = input.provider();
                q.nodeCodes = mapper.writeValueAsString(input.nodes()); q.prompt = input.prompt(); q.detailJson = detail;
                q.state = state; q.attempts = 1; q.startedAt = System.currentTimeMillis();
                run.payloadCharacters += input.prompt().length() + (detail == null ? 0 : detail.length());
                em.persist(q); return null;
            });
        }
        AnalysisCheckpointSession.Store sessionStore() { return sessionStore(claim()); }
        AnalysisCheckpointSession.Store sessionStore(AnalysisContinuationStore.Claim active) {
            return new AnalysisCheckpointSession.Store() {
                @Override public AnalysisCheckpointSession.Checkpoint prepare(AnalysisCheckpointSession.Question question) {
                    return transaction(em -> store(em).prepare(active, question));
                }
                @Override public void finish(AnalysisCheckpointSession.Question question, String state, LlmCallDetail detail) {
                    transaction(em -> { store(em).finish(active, question, state, detail); return null; });
                }
                @Override public void checkActive() {
                    assertEquals("RUNNING", transaction(em -> store(em).state(active)));
                }
            };
        }
        AnalysisContinuationService.Execution localExecution(Runnable afterFinish) {
            var shared = SharedEntityManagerCreator.createSharedEntityManager(factory);
            var proxy = new ProxyFactory(store(shared));
            proxy.setProxyTargetClass(true);
            proxy.addAdvice((MethodInterceptor) invocation -> {
                var result = invocation.proceed();
                if (invocation.getMethod().getName().equals("finish")) afterFinish.run();
                return result;
            });
            var transactions = new TransactionInterceptor();
            transactions.setTransactionManager(new JpaTransactionManager(factory));
            transactions.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
            proxy.addAdvice(transactions);
            var service = new AnalysisContinuationService((AnalysisContinuationStore) proxy.getProxy(), null, null, null, mapper);
            return service.new Execution(claim());
        }
        void resetSql() { sql.clear(); factory.getStatistics().clear(); }
        @Override public void close() { factory.close(); }
    }

    private static AnalysisCheckpointSession.Question category(String prompt) {
        return new AnalysisCheckpointSession.Question(AnalysisCheckpointSession.digest(AnalysisPercentages.POLICY, "CATEGORY", "BP"),
                AnalysisCheckpointSession.digest(AnalysisPercentages.POLICY, "MOCK", prompt), "MOCK", List.of("BP"), prompt);
    }

    private static LlmCallDetail detail(String prompt) {
        var detail = new LlmCallDetail(); detail.setProvider("MOCK"); detail.setPrompt(prompt);
        detail.setScores(Map.of("BP", .125)); detail.setReasons(Map.of("BP", "Original assessment with fractional relevance"));
        detail.setRawResponse("Original raw reply: \"quoted\" \\ line\nÄöü 😀\uD800 end");
        return detail;
    }

    @Test void rootReviewRetainsInitialWireEvidenceInOneUnfinishedQuestionAcrossSessions() {
        try (var db = new Database()) {
            String prompt = "Check the full original requirement.";
            var question = new AnalysisCheckpointSession.Question(
                    AnalysisCheckpointSession.digest(AnalysisPercentages.POLICY, "ROOT_RELEVANCE", "BP"),
                    AnalysisCheckpointSession.digest(AnalysisPercentages.POLICY, "MOCK", prompt), "MOCK", List.of("BP"), prompt);
            var first = detail(prompt);
            first.setRawResponse("First wire response with exact punctuation.");
            first.setScores(Map.of("BP", 0d));
            first.setRootAssessments(Map.of("BP", new RootAssessment(RootAssessment.Status.IRRELEVANT, 0d, "No specific contribution.", "")));
            try (var session = new AnalysisCheckpointSession(db.sessionStore())) {
                var stop = assertThrows(AnalysisStoppedException.class, () ->
                        AnalysisCheckpointSession.evaluateRoot("MOCK", List.of("BP"), prompt, review -> {
                            assertNull(review.initialResponse());
                            review.retainInitial(first);
                            assertThrows(IllegalStateException.class, () -> review.retainInitial(first));
                            // The observer may have just seen the transport's independent second vote.
                            throw new AnalysisStoppedException(AnalysisStoppedException.Reason.TIME_LIMIT)
                                    .withCompletedCall(detail("independent second vote"));
                        }));
                assertTrue(stop.partialScores().isEmpty());
                assertNull(stop.completedCallEvidence());
            }
            assertEquals("ATTEMPT", db.stored(question).state());
            var pending = db.transaction(em -> db.store(em).prepare(db.claim(), question));
            assertEquals(0, pending.detail().getScores().size());
            assertEquals(first.getRawResponse(), pending.detail().getRawResponse());
            assertEquals(1L, db.transaction(em -> em.createQuery(
                    "select count(q) from AnalysisQuestionCheckpoint q", Long.class).getSingleResult()).longValue());

            db.transaction(em -> { db.store(em).interrupted(db.claim()); return null; });
            var stopped = db.stored(question);
            assertEquals("FAILED", stopped.state());
            assertEquals("PAUSED", stopped.runState());
            var request = new com.taxonomy.dto.AnalysisRequest();
            request.setContinuationId(db.id);
            request.setContinuationVersion(stopped.version());
            request.setContinuationAction("RETRY");
            request.setContinuationQuestion(question.key());
            var resumedClaim = db.transaction(em -> db.store(em).begin(request, SCOPE, "0".repeat(64), List.of()));

            try (var resumed = new AnalysisCheckpointSession(db.sessionStore(resumedClaim))) {
                var finalResult = AnalysisCheckpointSession.evaluateRoot("MOCK", List.of("BP"), prompt, review -> {
                    assertEquals(first.getScores(), review.initialResponse().getScores());
                    assertEquals(first.getRootAssessments(), review.initialResponse().getRootAssessments());
                    assertEquals(first.getRawResponse(), review.initialResponse().getRawResponse());
                    var combined = detail(prompt);
                    combined.setScores(Map.of());
                    combined.setRootAssessments(Map.of("BP", new RootAssessment(RootAssessment.Status.UNRESOLVED, null,
                            "Two evaluations disagree.", "What operational contribution is required?")));
                    combined.setError("ROOT_UNRESOLVED: What operational contribution is required?");
                    combined.setRawResponse("First and second wire responses");
                    return combined;
                });
                assertTrue(finalResult.getScores().isEmpty());
                assertEquals("CLARIFICATION", db.stored(question).state());
                var replay = AnalysisCheckpointSession.evaluateRoot("MOCK", List.of("BP"), prompt,
                        review -> { throw new AssertionError("Finalized pair must not be repeated on replay"); });
                assertEquals(finalResult.getRawResponse(), replay.getRawResponse());
                assertEquals(finalResult.getRootAssessments(), replay.getRootAssessments());
            }
        }
    }

    @Test void localSuccessUsesOneFreshStateReadAfterFinishing() {
        try (var db = new Database(); var execution = db.localExecution(() -> { })) {
            String prompt = "local assessment";
            var answer = AnalysisCheckpointSession.evaluate("CATEGORY", "MOCK", List.of("BP"), prompt, () -> {
                assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
                assertEquals("ATTEMPT", db.stored(category(prompt)).state());
                db.resetSql();
                return detail(prompt);
            });

            assertEquals(detail(prompt).getRawResponse(), answer.getRawResponse());
            assertEquals(1, db.sql.stream().filter(sql -> sql.matches(
                    "select \\w+\\.state,\\w+\\.claim_until,\\w+\\.local_lease_until from analysis_continuation .*claim_token=\\?"))
                    .count(), db.sql::toString);
            assertEquals(5, db.sql.size(), db.sql::toString);
            assertEquals("SUCCESS", db.stored(category(prompt)).state());
        }
    }

    @Test void localSuccessRejectedByStorageQuotaExposesNoPartialScores() {
        try (var db = new Database(); var execution = db.localExecution(() -> { })) {
            String prompt = "local oversized response";
            var answer = detail(prompt);
            answer.setRawResponse("r".repeat(FIELD_LIMIT + 1));

            var stop = assertThrows(AnalysisStoppedException.class, () -> AnalysisCheckpointSession.evaluate(
                    "CATEGORY", "MOCK", List.of("BP"), prompt, () -> answer));

            assertEquals(AnalysisStoppedException.Reason.AWAITING_DECISION, stop.reason());
            assertTrue(stop.partialScores().isEmpty());
            var stored = db.stored(category(prompt));
            assertEquals("FAILED", stored.state());
            assertEquals("PAUSED", stored.runState());
            assertNull(stored.detail());
        }
    }

    @ParameterizedTest @CsvSource({"PAUSED,AWAITING_DECISION", "CANCELLED,CANCELLED"})
    void localSuccessObservesStateChangedAfterTheAnswerCommits(String state, AnalysisStoppedException.Reason reason) {
        try (var db = new Database()) {
            String prompt = "local response before a state change";
            try (var execution = db.localExecution(() -> {
                assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
                assertEquals("SUCCESS", db.stored(category(prompt)).state());
                db.transaction(em -> { em.find(AnalysisContinuationRun.class, db.id).state = state; return null; });
            })) {
                var stop = assertThrows(AnalysisStoppedException.class, () -> AnalysisCheckpointSession.evaluate(
                        "CATEGORY", "MOCK", List.of("BP"), prompt, () -> detail(prompt)));

                assertEquals(reason, stop.reason());
                var stored = db.stored(category(prompt));
                assertEquals("SUCCESS", stored.state());
                assertNotNull(stored.detail());
                assertEquals(state, stored.runState());
            }
        }
    }

    @Test void completePersistsFullEvidenceWithoutMaterializingTheSerializedDocument(org.junit.jupiter.api.TestReporter report) throws Exception {
        var bean = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        assertTrue(bean.isThreadAllocatedMemorySupported());
        boolean enabled = bean.isThreadAllocatedMemoryEnabled();
        if (!enabled) bean.setThreadAllocatedMemoryEnabled(true);
        try (var db = new Database()) {
            var warmup = new AnalysisResult(Map.of(), List.of()); warmup.setStatus("SUCCESS");
            db.transaction(em -> db.store(em).complete(db.claim(), warmup, List.of()));
            String evidence = "Original complete evidence 水位 🌊\n".repeat(200_000);
            var result = new AnalysisResult(Map.of(), List.of()); result.setStatus("SUCCESS");
            result.setReasons(Map.of("BP", evidence));
            long before = bean.getThreadAllocatedBytes(Thread.currentThread().threadId());
            db.transaction(em -> db.store(em).complete(db.claim(), result, List.of()));
            long allocated = bean.getThreadAllocatedBytes(Thread.currentThread().threadId()) - before;
            report.publishEntry("completionAllocatedBytes", Long.toString(allocated));
            System.out.println("Full-evidence completion allocated bytes: " + allocated);
            assertTrue(allocated < 20_000_000, "Completing a compressible result allocated " + allocated
                    + " bytes; the full serialized UTF-16 document must not be materialized");
            String stored = db.transaction(em -> em.find(AnalysisContinuationRun.class, db.id).resultJson);
            String expected = db.mapper.writeValueAsString(result);
            var persisted = db.mapper.readValue(com.taxonomy.exchange.backup.PortableJsonPayloads.unpack(stored, 24_000_000),
                    AnalysisResult.class);
            // Flushing the result increments the optimistic version; the response then refreshes
            // only its recovery view. Compare the exact frame at its actual persisted revision.
            var expectedAtWrite = db.mapper.readValue(expected, AnalysisResult.class);
            expectedAtWrite.setRecovery(persisted.getRecovery());
            assertEquals(com.taxonomy.exchange.backup.PortableJsonPayloads.pack(
                    db.mapper.writeValueAsString(expectedAtWrite), 24_000_000), stored);
            var restored = db.transaction(em -> db.store(em).read(db.id, SCOPE)).result();
            assertEquals(evidence, restored.getReasons().get("BP"));
            assertEquals(expected, db.mapper.writeValueAsString(restored));
        } finally {
            if (!enabled) bean.setThreadAllocatedMemoryEnabled(false);
        }
    }

    @ParameterizedTest @ValueSource(strings = {"{}", "{\"businessText\":null}"})
    void completionWithoutOriginalTextDoesNotInventRequirementEvidence(String requestJson) {
        try (var db = new Database()) {
            db.transaction(em -> {
                em.find(AnalysisContinuationRun.class, db.id).requestJson = requestJson;
                return null;
            });
            var result = new AnalysisResult(Map.of(), List.of()); result.setStatus("SUCCESS");
            result.setReasons(Map.of("BP", "Retained interpretation is not the missing original requirement."));

            var completed = assertDoesNotThrow(() -> db.transaction(em ->
                    db.store(em).complete(db.claim(), result, List.of())));

            assertNull(completed.getRequirementEvidence());
            assertEquals("COMPLETED", completed.getRecovery().state());
            var restored = db.transaction(em -> db.store(em).read(db.id, SCOPE));
            assertNull(restored.request().getBusinessText());
            assertNull(restored.result().getRequirementEvidence());
            assertEquals(result.getReasons(), restored.result().getReasons());
            assertFalse(db.mapper.readTree(db.mapper.writeValueAsString(restored.result())).has("requirementEvidence"));
            db.transaction(em -> {
                var retained = em.find(AnalysisContinuationRun.class, db.id);
                assertEquals(requestJson, retained.requestJson);
                assertEquals("COMPLETED", retained.state);
                assertEquals(0, retained.claimUntil);
                return null;
            });
        }
    }

    @Test void completionBindsRequirementEvidenceToTheExactAvailableOriginal() {
        try (var db = new Database()) {
            String original = "Keep the audit history.\r\n";
            db.transaction(em -> {
                em.find(AnalysisContinuationRun.class, db.id).requestJson = db.mapper.writeValueAsString(
                        new com.taxonomy.dto.AnalysisRequest(original));
                return null;
            });
            var result = new AnalysisResult(Map.of(), List.of()); result.setStatus("SUCCESS");
            var completed = db.transaction(em -> db.store(em).complete(db.claim(), result, List.of()));
            var recorded = completed.getRequirementEvidence();
            assertNotNull(recorded);
            assertEquals("a19a0faed548c31ff1904b4ceb7acbde3739d7eee2fa0630fc33765f4152cad6", recorded.sourceSha256());
            assertEquals(original, recorded.passages().stream().map(p -> p.span().exactText())
                    .collect(java.util.stream.Collectors.joining()));
            var restored = db.transaction(em -> db.store(em).read(db.id, SCOPE));
            assertEquals(original, restored.request().getBusinessText());
            assertEquals(recorded, restored.result().getRequirementEvidence());
        }
    }

    @Test void serializerQuotaFailureRemains422AndRollsBackTheOriginalDurableResult() {
        try (var db = new Database()) {
            String original = db.transaction(em -> em.find(AnalysisContinuationRun.class, db.id).resultJson);
            var oversized = new AnalysisResult(Map.of(), List.of()); oversized.setStatus("SUCCESS");
            oversized.setReasons(Map.of("BP", "x".repeat(24_000_000)));
            var failure = assertThrows(org.springframework.web.server.ResponseStatusException.class,
                    () -> db.transaction(em -> db.store(em).complete(db.claim(), oversized, List.of())));
            assertEquals(422, failure.getStatusCode().value());
            assertInstanceOf(java.io.IOException.class, failure.getCause());
            db.transaction(em -> {
                var retained = em.find(AnalysisContinuationRun.class, db.id);
                assertEquals(original, retained.resultJson);
                assertEquals("RUNNING", retained.state);
                assertEquals(db.token, retained.claimToken);
                assertTrue(retained.claimUntil > 0);
                return null;
            });
        }
    }

    @Test void compressedEvidenceRestartsWithTheExactPromptReplyAndFractionalAssessment() {
        try (var db = new Database()) {
            String prompt = "Full original prompt with its catalogue, requirement and context.\n".repeat(5_000);
            var input = category(prompt); var expected = detail(prompt); var calls = new AtomicInteger();
            for (int restart = 0; restart < 2; restart++) {
                try (var session = new AnalysisCheckpointSession(db.sessionStore())) {
                    var value = AnalysisCheckpointSession.evaluate("CATEGORY", "MOCK", List.of("BP"), prompt,
                            () -> { calls.incrementAndGet(); return expected; });
                    assertEquals(db.mapper.writeValueAsString(expected), db.mapper.writeValueAsString(value));
                }
            }
            assertEquals(1, calls.get(), "Persisted accepted answers must not cause another provider request");
            var saved = db.stored(input);
            assertTrue(saved.nodes().startsWith("{"), "Compact encoding needs explicit server-owned layout metadata");
            assertTrue(saved.prompt().length() + saved.detail().length() < prompt.length(),
                    "The duplicate prompt and response representation still consumes the logical text budget");
            assertEquals(saved.prompt().length() + saved.detail().length(), saved.payloadCharacters());
            assertEquals(input.inputHash(), saved.hash()); assertEquals(1, saved.attempts());
            var full = db.transaction(em -> db.store(em).detail(db.id, input.key(), SCOPE));
            assertEquals(db.mapper.writeValueAsString(expected), db.mapper.writeValueAsString(full));
        }
    }

    @Test void legacyArraysRemainLiteralAndAcceptedReplayNeverRewritesThem() {
        try (var db = new Database()) {
            String prompt = "{\"encoding\":\"gzip+base64\",\"data\":\"literal provider input, not an envelope\"}";
            var input = category(prompt); String json = db.mapper.writeValueAsString(detail(prompt));
            db.legacy(input, "SUCCESS", json); var before = db.stored(input); db.resetSql();
            try (var session = new AnalysisCheckpointSession(db.sessionStore())) {
                var restored = AnalysisCheckpointSession.evaluate("CATEGORY", "MOCK", List.of("BP"), prompt,
                        () -> { throw new AssertionError("Legacy accepted evidence was repeated"); });
                assertEquals(json, db.mapper.writeValueAsString(restored));
            }
            assertTrue(db.sql.stream().noneMatch(sql -> sql.startsWith("update") || sql.startsWith("insert")));
            assertEquals(before, db.stored(input));
        }
    }

    @Test void anExplicitLegacyRetryTranscodesBothPayloadsAndTheCounterTogether() {
        try (var db = new Database()) {
            String prompt = "Immutable original requirement and catalogue. ".repeat(6_000);
            var input = category(prompt); var oldDetail = detail(prompt); oldDetail.setError("old invalid JSON");
            String originalJson = db.mapper.writeValueAsString(oldDetail);
            db.legacy(input, "READY", originalJson); var before = db.stored(input);
            var retry = db.transaction(em -> db.store(em).prepare(db.claim(), input));
            assertEquals("ATTEMPT", retry.state()); assertEquals(originalJson, db.mapper.writeValueAsString(retry.detail()));
            var saved = db.stored(input);
            assertTrue(saved.nodes().startsWith("{"), "Explicit retry left the large legacy fields uncompressed");
            assertNotEquals(before.prompt(), saved.prompt()); assertNotEquals(before.detail(), saved.detail());
            assertEquals(saved.prompt().length() + saved.detail().length(), saved.payloadCharacters());
            assertEquals(before.version() + 1, saved.version()); assertEquals(2, saved.attempts());
            assertEquals(originalJson, db.mapper.writeValueAsString(db.transaction(em -> db.store(em).detail(db.id, input.key(), SCOPE))));
            db.transaction(em -> { db.store(em).finish(db.claim(), input, "SUCCESS", detail(prompt)); return null; });
            assertEquals(db.mapper.writeValueAsString(detail(prompt)), db.mapper.writeValueAsString(
                    db.transaction(em -> db.store(em).prepare(db.claim(), input)).detail()));
        }
    }

    @Test void failedOwnerBookkeepingRollsBackLegacyTranscodingCompletely() {
        try (var db = new Database()) {
            String prompt = "Original durable context ".repeat(5_000); var input = category(prompt);
            db.legacy(input, "READY", db.mapper.writeValueAsString(detail(prompt))); var before = db.stored(input);
            var failure = assertThrows(IllegalStateException.class, () -> db.transaction(em -> {
                var intercepted = (EntityManager) Proxy.newProxyInstance(EntityManager.class.getClassLoader(),
                        new Class<?>[]{EntityManager.class}, (proxy, method, args) -> {
                            if (method.getName().equals("createQuery") && args[0] instanceof String query
                                    && query.startsWith("update AnalysisContinuationRun")) throw new IllegalStateException("injected owner failure");
                            try { return method.invoke(em, args); }
                            catch (InvocationTargetException cause) { throw cause.getCause(); }
                        });
                return db.store(intercepted).prepare(db.claim(), input);
            }));
            assertEquals("injected owner failure", failure.getMessage()); assertEquals(before, db.stored(input));
        }
    }

    @Test void compressionCannotBypassEitherCompleteLogicalFieldLimit() {
        try (var db = new Database()) {
            var oversized = category("p".repeat(FIELD_LIMIT + 1));
            var refused = db.transaction(em -> db.store(em).prepare(db.claim(), oversized));
            assertEquals("FAILED", refused.state());
            var saved = db.stored(oversized); assertNull(saved.prompt()); assertNull(saved.detail());
            assertEquals(0, saved.payloadCharacters()); assertEquals("PAUSED", saved.runState());
        }
        try (var db = new Database()) {
            String prompt = "p".repeat(500_000); var input = category(prompt);
            db.transaction(em -> db.store(em).prepare(db.claim(), input));
            var tooLarge = detail(prompt); tooLarge.setRawResponse("r".repeat(1_600_000));
            assertTrue(db.mapper.writeValueAsString(tooLarge).length() > FIELD_LIMIT);
            var before = db.stored(input);
            db.transaction(em -> { db.store(em).finish(db.claim(), input, "SUCCESS", tooLarge); return null; });
            var after = db.stored(input);
            assertEquals("FAILED", after.state()); assertEquals("PAUSED", after.runState()); assertNull(after.detail());
            assertEquals(before.payloadCharacters(), after.payloadCharacters()); assertEquals(before.prompt(), after.prompt());
        }
    }

    @Test void moreThan24MillionLogicalCharactersFitOnlyWhenTheirActualStoredTextFits() {
        try (var db = new Database()) {
            long logical = 0;
            for (int index = 0; index < 24; index++) {
                String prompt = "Question " + index + ": " + "Complete catalogue and original requirement. ".repeat(14_000);
                var input = AnalysisCheckpointSession.evidenceQuestion("NAVIGATE", "MOCK", List.of("BP-" + index), prompt);
                var answer = detail(prompt); logical += prompt.length() + db.mapper.writeValueAsString(answer).length();
                var admitted = db.transaction(em -> db.store(em).prepare(db.claim(), input));
                assertEquals("ATTEMPT", admitted.state(), "Normal stored-text capacity stopped at question " + index);
                db.transaction(em -> { db.store(em).finish(db.claim(), input, "SUCCESS", answer); return null; });
                assertEquals("SUCCESS", db.stored(input).state(), "Complete logical answer was not durably accepted at question " + index);
            }
            assertTrue(logical > RUN_LIMIT, "The regression must cross the old plain-text storage boundary");
            db.transaction(em -> {
                var run = em.find(AnalysisContinuationRun.class, db.id);
                long actual = em.createQuery("select q.prompt, q.detailJson from AnalysisQuestionCheckpoint q where q.run.id=:id", Object[].class)
                        .setParameter("id", db.id).getResultList().stream()
                        .mapToLong(row -> ((String) row[0]).length() + ((String) row[1]).length()).sum();
                assertEquals(actual, run.payloadCharacters); assertTrue(actual < RUN_LIMIT); return null;
            });
        }
    }

    @Test void navigationRetainsItsFullExchangeInTheRemainingCheckpointBudget() {
        try (var db = new Database(); var session = new AnalysisCheckpointSession(db.sessionStore())) {
            // Represent a nearly full journal without allocating 24 million characters of other questions.
            // The previous shared instructions consumed 3,733 stored characters for this same exchange.
            db.transaction(em -> {
                em.find(AnalysisContinuationRun.class, db.id).payloadCharacters = RUN_LIMIT - 3_600;
                return null;
            });
            String original = "Consume the latest observation batch and show stale or unavailable data.";
            var source = new Node("BP-1866", "BP", "Prepare Data", "Prepare incoming observations for display.", false);
            var target = new Node("IP-1116", "IP", "Recognized Environmental Pictures",
                    "An assembled environmental picture showing assessed conditions.", false);
            var query = new Query(original, new Contribution(source, "Prepare incoming observations.", original, ""),
                    "CONSUMES", Direction.OUTGOING, Phase.NAVIGATE, List.of(target), null);
            String reply = """
                    {"decisions":[{"targetId":"IP-1116","outcome":"UNRESOLVED","contribution":"","requirementQuote":"",
                    "necessity":null,"condition":"","alternativeGroup":"","rationale":"The original does not identify the input product.",
                    "question":"Is the observation batch already an assembled environmental picture?"}]}
                    """;
            var sent = new AtomicReference<String>();
            var protocol = new RelationSearchProtocol((step, nodes, prompt) -> {
                assertNull(sent.getAndSet(prompt), "Accepted evidence must replay without another provider request");
                return reply;
            }, "MOCK");

            var decisions = protocol.evaluate(query);

            assertEquals(Outcome.UNRESOLVED, decisions.getFirst().outcome());
            assertEquals("Is the observation batch already an assembled environmental picture?", decisions.getFirst().question());
            var question = AnalysisCheckpointSession.evidenceQuestion("NAVIGATE", "MOCK", List.of(target.id()), sent.get());
            var stored = db.stored(question);
            assertEquals("CLARIFICATION", stored.state());
            assertTrue(stored.payloadCharacters() <= RUN_LIMIT);
            var retained = db.transaction(em -> db.store(em).detail(db.id, question.key(), SCOPE));
            assertEquals(sent.get(), retained.getPrompt());
            assertEquals(reply, retained.getRawResponse());
            assertEquals(decisions, protocol.evaluate(query));
        }
    }

    @Test void theActualStoredTextQuotaStillRejectsAReplyWithoutDiscardingPriorEvidence() {
        try (var db = new Database()) {
            for (int index = 0; index < 12; index++) {
                String prompt = ("Legacy " + index + " ").repeat(250_000).substring(0, 1_990_000);
                var input = AnalysisCheckpointSession.evidenceQuestion("NAVIGATE", "MOCK", List.of("BP-" + index), prompt);
                db.legacy(input, "SUCCESS", "{}");
            }
            var input = category("A final short prompt");
            assertEquals("ATTEMPT", db.transaction(em -> db.store(em).prepare(db.claim(), input)).state());
            var before = db.stored(input); assertTrue(before.payloadCharacters() < RUN_LIMIT);
            var answer = detail(input.prompt());
            var noise = new char[350_000]; var random = new Random(42);
            for (int i = 0; i < noise.length; i++) noise[i] = (char) ('!' + random.nextInt(90));
            answer.setRawResponse(new String(noise));
            assertTrue(db.mapper.writeValueAsString(answer).length() < FIELD_LIMIT);
            db.transaction(em -> { db.store(em).finish(db.claim(), input, "SUCCESS", answer); return null; });
            var after = db.stored(input);
            assertEquals("FAILED", after.state()); assertEquals("PAUSED", after.runState());
            assertEquals(before.payloadCharacters(), after.payloadCharacters()); assertEquals(before.prompt(), after.prompt());
            assertNull(after.detail());
        }
    }

    @Test void unknownEncodingIsVisibleAndNeverReinterpretedAsAnAcceptedPlainReply() {
        try (var db = new Database()) {
            var input = category("Original input"); db.legacy(input, "SUCCESS", db.mapper.writeValueAsString(detail(input.prompt())));
            db.transaction(em -> {
                em.find(AnalysisQuestionCheckpoint.class, db.id + ":" + input.key()).nodeCodes = "{\"nodes\":[\"BP\"],\"encoding\":\"unknown\",\"version\":99}";
                return null;
            });
            var before = db.stored(input);
            assertThrows(IllegalArgumentException.class, () -> db.transaction(em -> db.store(em).prepare(db.claim(), input)));
            assertEquals(before, db.stored(input));
        }
    }

    @Test void metadataViewsDecodeOnlyNodeIdentityAndLeaveOpaqueResponsesUnread() {
        try (var db = new Database()) {
            var input = category("Full prompt ".repeat(6_000));
            db.transaction(em -> db.store(em).prepare(db.claim(), input));
            var answer = detail(input.prompt()); answer.setError("unassessed evidence");
            db.transaction(em -> { db.store(em).finish(db.claim(), input, "UNASSESSED", answer); return null; });
            db.transaction(em -> {
                em.find(AnalysisQuestionCheckpoint.class, db.id + ":" + input.key()).detailJson = "corrupt opaque response";
                return null;
            });
            db.resetSql();
            var observed = db.transaction(em -> db.store(em).read(db.id, SCOPE));
            assertEquals(List.of("BP"), observed.recovery().openQuestions().getFirst().nodes());
            assertEquals("unassessed evidence", observed.recovery().openQuestions().getFirst().error());
            assertTrue(db.sql.stream().noneMatch(sql -> sql.startsWith("select")
                    && sql.contains("from analysis_question_checkpoint ")
                    && (sql.contains("prompt_text") || sql.contains("detail_json"))), db.sql.toString());
            assertEquals(0, db.factory.getStatistics().getEntityStatistics(AnalysisQuestionCheckpoint.class.getName()).getLoadCount());
            assertThrows(IllegalArgumentException.class,
                    () -> db.transaction(em -> db.store(em).detail(db.id, input.key(), SCOPE)));
        }
    }

    @Test void clusterCompletionReconstructsItsAcceptedCompressedCategoryEvidence() {
        try (var db = new Database()) {
            db.transaction(em -> { em.find(AnalysisContinuationRun.class, db.id).clusterOperationId = "operation"; return null; });
            var owner = new AnalysisContinuationStore.QuestionOwner("operation", "task", 1,
                    UUID.randomUUID().toString(), "CATEGORY:BP");
            var input = category("Frozen distributed source ".repeat(5_000)); var answer = detail(input.prompt());
            var scoped = db.transaction(em -> db.store(em).prepareDistributed(db.claim(), input, owner)).question();
            db.transaction(em -> { db.store(em).finishDistributed(db.claim(), scoped, "SUCCESS", answer, owner); return null; });
            var saved = db.stored(scoped); assertTrue(saved.nodes().startsWith("{"));
            var result = new AnalysisResult(Map.of(), List.of()); result.setStatus("SUCCESS"); db.resetSql();
            var completed = db.transaction(em -> db.store(em).complete(db.claim(), result, List.of()));
            assertEquals(Map.of("BP", .125), completed.getRawScores()); assertEquals(answer.getReasons(), completed.getReasons());
            var payloadReads = db.sql.stream().filter(sql -> sql.startsWith("select")
                    && sql.contains("from analysis_question_checkpoint ") && sql.contains("detail_json")).toList();
            assertEquals(1, payloadReads.size()); assertTrue(payloadReads.getFirst().contains("node_codes"));
            assertTrue(payloadReads.getFirst().contains("prompt_text"));
            assertTrue(payloadReads.getFirst().contains("state='SUCCESS'"));
            assertTrue(payloadReads.getFirst().contains("question_key not like 'R%'"));
            assertEquals(0, db.factory.getStatistics().getEntityStatistics(AnalysisQuestionCheckpoint.class.getName()).getLoadCount());
            var after = db.stored(scoped);
            assertEquals(saved.prompt(), after.prompt()); assertEquals(saved.detail(), after.detail());
            assertEquals(saved.nodes(), after.nodes()); assertEquals(saved.payloadCharacters(), after.payloadCharacters());
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void clusterSettlementRetainsRootClarificationAndZeroCategoryEvidenceWithoutReadingOpaqueReplies(boolean cancel) {
        try (var db = new Database()) {
            db.transaction(em -> {
                var run = em.find(AnalysisContinuationRun.class, db.id);
                run.clusterOperationId = "operation";
                if (cancel) {
                    var previous = new AnalysisResult(Map.of("BP", 60d), List.of());
                    previous.setReasons(Map.of("BP", "Earlier reason"));
                    previous.setProvider("Earlier provider");
                    run.resultJson = db.mapper.writeValueAsString(previous);
                }
                return null;
            });
            var unresolved = new RequirementNodeAssessment("", List.of(SubjectKind.PROCESS), List.of(RequirementKind.FUNCTIONAL),
                    ContributionType.DIRECT_SUBJECT, EvidenceStatus.UNRESOLVED, EvidenceBasis.UNSPECIFIED,
                    Necessity.UNDETERMINED, Scope.UNSPECIFIED, "", "The destination is unspecified.", "Which site receives backups?");
            var root = detail("Frozen root prompt ".repeat(5_000));
            root.setScores(Map.of());
            root.setReasons(Map.of("CP", unresolved.rationale(), "UA", "An explanation for an unoffered node."));
            root.setError("ROOT_UNRESOLVED: " + unresolved.question());
            root.setRootAssessments(Map.of("CP", new RootAssessment(RootAssessment.Status.UNRESOLVED,
                    null, unresolved.rationale(), unresolved.question())));
            root.setNodeAssessments(Map.of("CP", List.of(unresolved)));
            var category = detail("Frozen category prompt ".repeat(5_000));
            category.setScores(Map.of("BP", 0d));
            category.setNodeAssessments(Map.of("BP", List.of(unresolved)));
            try (var session = new AnalysisCheckpointSession(db.sessionStore())) {
                AnalysisCheckpointSession.evaluate("ROOT_RELEVANCE", "MOCK", List.of("CP"), root.getPrompt(), () -> root);
                AnalysisCheckpointSession.evaluate("CATEGORY", "MOCK", List.of("BP"), category.getPrompt(), () -> category);
            }
            db.legacy(new AnalysisCheckpointSession.Question("opaque-clarification", "opaque-input", "MOCK", List.of("IP"),
                    "Unrelated historical prompt"), "CLARIFICATION", "opaque unrelated reply");
            var untyped = detail("Another unrelated prompt");
            untyped.setReasons(Map.of("UA", "Unverified explanation"));
            untyped.setNodeAssessments(Map.of("UA", List.of(unresolved)));
            db.legacy(new AnalysisCheckpointSession.Question("untyped-clarification", "untyped-input", "MOCK", List.of("UA"),
                    untyped.getPrompt()), "CLARIFICATION", db.mapper.writeValueAsString(untyped));
            var result = new AnalysisResult(Map.of(), List.of());
            result.setStatus("SUCCESS");
            db.resetSql();

            var completed = db.transaction(em -> cancel ? db.store(em).cancel(db.id, SCOPE).result()
                    : db.store(em).complete(db.claim(), result, List.of()));

            assertEquals(cancel ? "CANCELLED" : "PARTIAL", completed.getStatus());
            assertEquals(Map.of("BP", 0d), completed.getRawScores());
            assertEquals(Map.of("BP", List.of(unresolved), "CP", List.of(unresolved)), completed.getNodeAssessments());
            assertEquals(Map.of("BP", category.getReasons().get("BP"), "CP", unresolved.rationale()), completed.getReasons());
            if (cancel) assertEquals(category.getProvider(), completed.getProvider());
            assertEquals(3, completed.getRecovery().openQuestions().size());
            var payloadReads = db.sql.stream().filter(sql -> sql.startsWith("select")
                    && sql.contains("from analysis_question_checkpoint ") && sql.contains("detail_json")).toList();
            assertEquals(1, payloadReads.size(), payloadReads::toString);
            assertEquals(0, db.factory.getStatistics().getEntityStatistics(AnalysisQuestionCheckpoint.class.getName()).getLoadCount());
        }
    }

    @Test void cancellationRetainsCompressedAnswersAndUncertainAttemptsWithoutTranscoding() {
        try (var db = new Database()) {
            var accepted = category("Original accepted prompt ".repeat(5_000)); var answer = detail(accepted.prompt());
            db.transaction(em -> db.store(em).prepare(db.claim(), accepted));
            db.transaction(em -> { db.store(em).finish(db.claim(), accepted, "SUCCESS", answer); return null; });
            var pending = new AnalysisCheckpointSession.Question("2".repeat(64), "3".repeat(64), "MOCK",
                    List.of("CP"), "Full pending prompt ".repeat(5_000));
            db.transaction(em -> db.store(em).prepare(db.claim(), pending));
            var beforeAccepted = db.stored(accepted); var beforePending = db.stored(pending);
            var cancelled = db.transaction(em -> db.store(em).cancel(db.id, SCOPE));
            assertEquals("CANCELLED", cancelled.result().getStatus());
            assertEquals(Map.of("BP", .125), cancelled.result().getRawScores());
            assertEquals(answer.getReasons(), cancelled.result().getReasons());
            assertTrue(cancelled.recovery().openQuestions().getFirst().outcomeUncertain());
            assertEquals(List.of("CP"), cancelled.recovery().openQuestions().getFirst().nodes());
            var afterAccepted = db.stored(accepted); var afterPending = db.stored(pending);
            assertEquals(beforeAccepted.prompt(), afterAccepted.prompt()); assertEquals(beforeAccepted.detail(), afterAccepted.detail());
            assertEquals(beforeAccepted.nodes(), afterAccepted.nodes()); assertEquals(beforePending.prompt(), afterPending.prompt());
            assertEquals(beforePending.nodes(), afterPending.nodes()); assertEquals("FAILED", afterPending.state());
            assertEquals(beforePending.payloadCharacters(), afterPending.payloadCharacters());
        }
    }
}
