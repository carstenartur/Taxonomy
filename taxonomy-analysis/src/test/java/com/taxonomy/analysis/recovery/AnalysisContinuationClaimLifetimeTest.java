package com.taxonomy.analysis.recovery;

import com.taxonomy.dto.AnalysisRequest;
import com.taxonomy.dto.AnalysisResult;
import com.taxonomy.dto.LlmCallDetail;
import com.taxonomy.workspace.service.WorkspaceContext;
import jakarta.persistence.EntityManager;
import org.hibernate.SessionFactory;
import org.hibernate.cfg.Configuration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Real Spring configuration and persisted claim fencing without a wall-clock long run. */
class AnalysisContinuationClaimLifetimeTest {
    private static final String DURATION_PROPERTY = "taxonomy.analysis.runtime.maximum-duration-seconds";
    private static final WorkspaceContext SCOPE = new WorkspaceContext("claim-owner", "claim-workspace", "draft", "claim-repository");
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static SessionFactory factory;

    @BeforeAll static void database() {
        factory = new Configuration()
                .addAnnotatedClass(AnalysisContinuationRun.class).addAnnotatedClass(AnalysisQuestionCheckpoint.class)
                .setProperty("hibernate.connection.driver_class", "org.hsqldb.jdbc.JDBCDriver")
                .setProperty("hibernate.connection.url", "jdbc:hsqldb:mem:claim-lifetime-" + UUID.randomUUID())
                .setProperty("hibernate.hbm2ddl.auto", "create-drop")
                .setProperty("hibernate.search.enabled", "false")
                .buildSessionFactory();
    }

    @AfterAll static void closeDatabase() { if (factory != null) factory.close(); }

    @Test void lastInteractiveStartWinsAcrossSessionsEvenIfAnOlderWorkerFinishesLater() {
        var scope = new WorkspaceContext("alice", "personal", "draft", "repo");
        String firstOperation = UUID.randomUUID().toString();
        var first = transaction(em -> store(em, 600L).beginInteractive(
                request(UUID.randomUUID().toString()), scope, "a".repeat(64), List.of(), false, firstOperation));
        var distributed = transaction(em -> store(em, 600L).read(first.id(), scope));
        assertThat(distributed.progressOperationId()).isEqualTo(firstOperation);
        updateClaim(first, row -> row.interactiveStartedAt = 1L);
        String secondOperation = UUID.randomUUID().toString();
        var second = transaction(em -> store(em, 600L).beginInteractive(
                request(UUID.randomUUID().toString()), scope, "b".repeat(64), List.of(), true, secondOperation));
        var result = new AnalysisResult();
        result.setStatus("SUCCESS");
        transaction(em -> store(em, 600L).complete(first, result, List.of()));
        // Later local claims from portfolio work or integrations cannot replace the UI run.
        transaction(em -> store(em, 600L).beginLocal(
                request(UUID.randomUUID().toString()), scope, "c".repeat(64), List.of()));
        var before = transaction(em -> em.find(AnalysisContinuationRun.class, second.id()));
        var latest = transaction(em -> store(em, 600L).latestInteractive(scope, null)).orElseThrow();
        assertThat(latest.recovery().id()).isEqualTo(second.id());
        assertThat(latest.recovery().state()).isEqualTo("RUNNING");
        assertThat(latest.progressOperationId()).isEqualTo(secondOperation);
        assertThat(latest.result()).isNull();
        var poll = transaction(em -> store(em, 600L).observe(second.id(), scope));
        assertThat(poll.progressOperationId()).isEqualTo(secondOperation);
        assertThat(poll.result()).isNull();
        assertThat(transaction(em -> store(em, 600L).read(second.id(), scope)).result()).isNotNull();
        var after = transaction(em -> em.find(AnalysisContinuationRun.class, second.id()));
        assertThat(after.version).isEqualTo(before.version);
        assertThat(after.claimToken).isEqualTo(before.claimToken);
        assertThat(after.localLeaseUntil).isEqualTo(before.localLeaseUntil);
        var atReset = transaction(em -> store(em, 600L).latestInteractive(scope, before.interactiveStartedAt));
        assertThat(atReset).isEmpty();
        var afterReset = transaction(em -> store(em, 600L).latestInteractive(scope, before.interactiveStartedAt - 1));
        assertThat(afterReset.orElseThrow().recovery().id()).isEqualTo(second.id());
        for (var other : List.of(
                new WorkspaceContext("bob", "personal", "draft", "repo"),
                new WorkspaceContext("alice", "other", "draft", "repo"),
                new WorkspaceContext("alice", "personal", "main", "repo"),
                new WorkspaceContext("alice", "personal", "draft", "other"))) {
            var foreign = transaction(em -> store(em, 600L).latestInteractive(other, null));
            assertThat(foreign).isEmpty();
        }
        transaction(em -> store(em, 600L).complete(second, result, List.of()));
        var completed = transaction(em -> store(em, 600L).latestInteractive(scope, null)).orElseThrow();
        assertThat(completed.recovery().id()).isEqualTo(second.id());
        assertThat(completed.progressOperationId()).isNull();
        assertThat(completed.result()).isNotNull();
        assertThat(transaction(em -> store(em, 600L).observe(second.id(), scope)).result()).isNotNull();
        assertThat(completed.recovery().state()).isEqualTo("COMPLETED");
    }

    @Test void onlyAnAcceptedDecisionReplacesTheLiveOperationAndPollingStillExpiresClaims() {
        var scope = new WorkspaceContext("alice", "personal", "retry", "repo");
        String operation = UUID.randomUUID().toString();
        String id = UUID.randomUUID().toString();
        String hash = "d".repeat(64);
        var first = transaction(em -> store(em, 600L).beginInteractive(request(id), scope, hash, List.of(), true, operation));
        assertConflict(() -> transaction(em -> store(em, 600L).beginInteractive(
                request(id), scope, hash, List.of(), true, UUID.randomUUID().toString())));
        assertThat(transaction(em -> store(em, 600L).observe(id, scope)).progressOperationId()).isEqualTo(operation);

        updateClaim(first, row -> row.localLeaseUntil = 1L);
        var stopped = transaction(em -> store(em, 600L).observe(id, scope));
        assertThat(stopped.recovery().state()).isEqualTo("STOPPED");
        assertThat(stopped.progressOperationId()).isNull();
        assertThat(stopped.result()).isNotNull();

        var next = request(id);
        next.setContinuationAction("CONTINUE");
        next.setContinuationVersion(stopped.recovery().version());
        String nextOperation = UUID.randomUUID().toString();
        transaction(em -> store(em, 600L).beginInteractive(next, scope, hash, List.of(), true, nextOperation));
        var resumed = transaction(em -> store(em, 600L).latestInteractive(scope, null)).orElseThrow();
        assertThat(resumed.progressOperationId()).isEqualTo(nextOperation);
    }

    @Test void configuredThreeHourRunCanKeepScoringAndCountingRelationsBeyondThirtyFiveMinutes() {
        var claim = begin(10_800L);
        var first = question("first");
        prepare(claim, first, 10_800L);
        finish(claim, first, "accepted before the long wait", 10_800L);

        ageClaim(claim, Duration.ofMinutes(36));
        var next = question("after-thirty-five-minutes");
        assertThat(prepare(claim, next, 10_800L).state()).isEqualTo("ATTEMPT");
        finish(claim, next, "accepted after the former fixed expiry", 10_800L);
        transaction(em -> { store(em, 10_800L).beforeRelationCall(claim, 10); return null; });

        int spent = transaction(em -> store(em, 10_800L).relationCallsSpent(claim));
        assertThat(spent).isEqualTo(1);
        assertThat(transaction(em -> store(em, 10_800L).detail(claim.id(), first.key(), SCOPE)).getRawResponse())
                .isEqualTo("accepted before the long wait");
        assertThat(transaction(em -> store(em, 10_800L).detail(claim.id(), next.key(), SCOPE)).getRawResponse())
                .isEqualTo("accepted after the former fixed expiry");
    }

    @ParameterizedTest
    @CsvSource({"1800,34,36", "60,5,7"})
    void eachConfiguredRuntimeRetainsOnlyItsExistingFiveMinuteSettlementReserve(long seconds, int beforeMinutes, int afterMinutes) {
        var claim = begin(seconds);
        ageClaim(claim, Duration.ofMinutes(beforeMinutes));
        var accepted = question("within-reserve");
        assertThat(prepare(claim, accepted, seconds).state()).isEqualTo("ATTEMPT");
        finish(claim, accepted, "retained evidence", seconds);
        ageClaim(claim, Duration.ofMinutes(afterMinutes - beforeMinutes));
        assertConflict(() -> prepare(claim, question("beyond-reserve"), seconds));
    }

    @Test void expiredLongRunStillRequiresAnExplicitDecisionAndFencesLateReplies() {
        var claim = begin(10_800L);
        var accepted = question("accepted");
        prepare(claim, accepted, 10_800L); finish(claim, accepted, "keep this answer", 10_800L);
        var uncertain = question("in-flight");
        prepare(claim, uncertain, 10_800L);
        ageClaim(claim, Duration.ofMinutes(186));

        assertConflict(() -> prepare(claim, question("new-work"), 10_800L));
        var expired = transaction(em -> store(em, 10_800L).read(claim.id(), SCOPE));
        assertThat(expired.recovery().state()).isEqualTo("PAUSED");
        assertThat(expired.recovery().completedCalls()).isEqualTo(1);
        assertThat(expired.recovery().openQuestions()).singleElement()
                .satisfies(open -> { assertThat(open.key()).isEqualTo(uncertain.key()); assertThat(open.outcomeUncertain()).isTrue(); });
        assertConflict(() -> finish(claim, uncertain, "too late after expiry was observed", 10_800L));
        assertThat(transaction(em -> store(em, 10_800L).detail(claim.id(), accepted.key(), SCOPE)).getRawResponse())
                .isEqualTo("keep this answer");
    }

    @Test void aNewLocalWorkerCannotPublishAfterItsHardDeadlineBeforeRecoveryChecks() {
        var claim = beginLocal(60L);
        ageClaim(claim, Duration.ofMinutes(7));
        var lateResult = new AnalysisResult(Map.of(), List.of());
        lateResult.setStatus("SUCCESS");

        assertConflict(() -> transaction(em -> store(em, 60L).complete(claim, lateResult, List.of())));
    }

    @Test void aHeartbeatRenewsAnInFlightProviderRequestWithoutChangingReviewRevision() throws Exception {
        var claim = beginLocal(10_800L);
        var pending = question("slow-provider");
        prepare(claim, pending, 10_800L);
        updateClaim(claim, row -> row.localLeaseUntil = System.currentTimeMillis() + 15_000L);
        var before = transaction(em -> em.find(AnalysisContinuationRun.class, claim.id()));
        var renewed = new CountDownLatch(1);
        try (var heartbeat = new AnalysisContinuationHeartbeat(pulse -> {
            boolean alive = renew(pulse);
            if (alive) renewed.countDown();
            return alive;
        }, Duration.ofMillis(20))) {
            heartbeat.watch(claim);
            assertThat(renewed.await(5, TimeUnit.SECONDS)).isTrue();
            var after = transaction(em -> em.find(AnalysisContinuationRun.class, claim.id()));
            assertThat(after.localLeaseUntil).isGreaterThan(before.localLeaseUntil);
            assertThat(after.claimUntil).isEqualTo(before.claimUntil);
            assertThat(after.version).isEqualTo(before.version);
            finish(claim, pending, "arrived after a renewal", 10_800L);
            var result = new AnalysisResult(Map.of(), List.of());
            result.setStatus("SUCCESS");
            var settled = transaction(em -> store(em, 10_800L).complete(claim, result, List.of()));
            assertThat(settled.getRecovery().state()).isEqualTo("COMPLETED");
            assertThat(renew(claim)).isFalse();
        }
    }

    @Test void aBlockedRenewalDoesNotStarveAnotherClaimOrStartDuplicateRenewals() {
        var blocked = beginLocal(10_800L);
        var healthy = beginLocal(10_800L);
        var entered = new CountDownLatch(1);
        var stopped = new CountDownLatch(1);
        var healthyPulses = new CountDownLatch(2);
        var blockedCalls = new AtomicInteger();
        var neverOpens = new CountDownLatch(1);
        try (var heartbeat = new AnalysisContinuationHeartbeat(claim -> {
            if (blocked.token().equals(claim.token())) {
                blockedCalls.incrementAndGet();
                entered.countDown();
                try {
                    neverOpens.await();
                } catch (InterruptedException wrapped) {
                    Thread.currentThread().interrupt();
                } finally {
                    stopped.countDown();
                }
                return false;
            }
            boolean alive = renew(claim);
            if (alive) healthyPulses.countDown();
            return alive;
        }, Duration.ofMillis(20))) {
            heartbeat.watch(blocked);
            assertThat(await(entered, 5_000)).isTrue();
            heartbeat.watch(healthy);
            assertThat(await(healthyPulses, 5_000)).isTrue();
            assertThat(blockedCalls).hasValue(1);
        }
        assertThat(await(stopped, 5_000)).isTrue();
    }

    @Test void theLeaseStartsHeartbeatingAfterCommitEvenWhileWorkWaitsForAdmission() {
        var manager = new JpaTransactionManager(factory);
        var transactions = new TransactionTemplate(manager);
        var store = new AnalysisContinuationStore(SharedEntityManagerCreator.createSharedEntityManager(factory), MAPPER);
        var pulse = new CountDownLatch(1);
        try (var heartbeat = new AnalysisContinuationHeartbeat(claim -> {
            pulse.countDown();
            return renew(claim);
        }, Duration.ofMillis(20))) {
            var service = new AnalysisContinuationService(store, null, null, null, MAPPER, heartbeat);
            var execution = new AtomicReference<AnalysisContinuationService.Execution>();
            try {
                transactions.executeWithoutResult(status -> {
                    var request = request(UUID.randomUUID().toString());
                    execution.set(service.new Execution(store.beginLocal(request, SCOPE, "0".repeat(64), List.of())));
                    assertThat(await(pulse, 120)).isFalse();
                });
                assertThat(await(pulse, 5_000)).isTrue();
            } finally {
                if (execution.get() != null)
                    transactions.executeWithoutResult(status -> execution.get().close());
            }
        }
    }

    @Test void missedHeartbeatFencesProviderReplyAndCompletionBeforeAnyRecoveryRead() {
        var claim = beginLocal(10_800L);
        var accepted = question("retained-answer");
        prepare(claim, accepted, 10_800L);
        finish(claim, accepted, "retained evidence", 10_800L);
        var pending = question("lost-provider-request");
        prepare(claim, pending, 10_800L);
        updateClaim(claim, row -> row.localLeaseUntil = 1L);

        assertThat(renew(claim)).isFalse();
        String state = transaction(em -> store(em, 10_800L).state(claim));
        assertThat(state).isEqualTo("CANCELLED");
        assertThatThrownBy(() -> prepare(claim, question("never-admitted"), 10_800L))
                .isInstanceOf(AnalysisContinuationStore.LocalClaimLost.class);
        assertThatThrownBy(() -> finish(claim, pending, "late answer", 10_800L))
                .isInstanceOf(AnalysisContinuationStore.LocalClaimLost.class);
        assertThatThrownBy(() -> transaction(em -> {
            store(em, 10_800L).beforeRelationCall(claim, 10); return null;
        })).isInstanceOf(AnalysisContinuationStore.LocalClaimLost.class);
        assertThatThrownBy(() -> transaction(em -> store(em, 10_800L).complete(claim, new AnalysisResult(), List.of())))
                .isInstanceOf(AnalysisContinuationStore.LocalClaimLost.class);

        var observed = transaction(em -> store(em, 10_800L).read(claim.id(), SCOPE));
        assertThat(observed.recovery().state()).isEqualTo("PAUSED");
        assertThat(observed.recovery().completedCalls()).isEqualTo(1);
        assertThat(observed.recovery().openQuestions()).singleElement().satisfies(question -> {
            assertThat(question.key()).isEqualTo(pending.key());
            assertThat(question.outcomeUncertain()).isTrue();
        });
        assertThat(transaction(em -> store(em, 10_800L).detail(claim.id(), accepted.key(), SCOPE)).getRawResponse())
                .isEqualTo("retained evidence");
    }

    @Test void renewalCannotGoBeyondTheHardDeadlineOrRestoreAnExpiredClaim() {
        var claim = beginLocal(10_800L);
        long hardDeadline = System.currentTimeMillis() + 50_000L;
        updateClaim(claim, row -> {
            row.claimUntil = hardDeadline;
            row.localLeaseUntil = hardDeadline - 10_000L;
        });
        assertThat(renew(claim)).isTrue();
        var capped = transaction(em -> em.find(AnalysisContinuationRun.class, claim.id()));
        assertThat(capped.localLeaseUntil).isEqualTo(hardDeadline);
        updateClaim(claim, row -> row.claimUntil = 1L);
        assertThat(renew(claim)).isFalse();
        assertThat(transaction(em -> em.find(AnalysisContinuationRun.class, claim.id())).localLeaseUntil)
                .isEqualTo(hardDeadline);
    }

    @Test void aSuccessorAndCancellationFenceOldLocalWorkersAndTheirHeartbeats() {
        var old = beginLocal(10_800L);
        updateClaim(old, row -> row.localLeaseUntil = 1L);
        var stopped = transaction(em -> store(em, 10_800L).read(old.id(), SCOPE));
        var request = request(old.id());
        request.setContinuationVersion(stopped.recovery().version());
        request.setContinuationAction("CONTINUE");
        var successor = transaction(em -> store(em, 10_800L).beginLocal(request, SCOPE, "0".repeat(64), List.of()));
        assertThat(successor.token()).isNotEqualTo(old.token());
        assertThat(renew(old)).isFalse();
        boolean interrupted = transaction(em -> store(em, 10_800L).interruptLocal(old));
        assertThat(interrupted).isFalse();
        var successorHeartbeat = new CountDownLatch(1);
        try (var heartbeat = new AnalysisContinuationHeartbeat(pulse -> {
            boolean alive = renew(pulse);
            if (alive && successor.token().equals(pulse.token())) successorHeartbeat.countDown();
            return alive;
        }, Duration.ofMillis(200))) {
            heartbeat.watch(successor);
            heartbeat.watch(old);
            assertThat(await(successorHeartbeat, 5_000)).isTrue();
        }
        updateClaim(successor, row -> row.localLeaseUntil = 1L);
        var cancelled = transaction(em -> store(em, 10_800L).cancel(old.id(), SCOPE));
        assertThat(cancelled.recovery().state()).isEqualTo("CANCELLED");
        assertThat(renew(successor)).isFalse();
        assertThatThrownBy(() -> transaction(em -> store(em, 10_800L).complete(successor, new AnalysisResult(), List.of())))
                .isInstanceOf(AnalysisContinuationStore.LocalClaimLost.class);
    }

    @Test void anExistingStaticClaimKeepsItsDeadlineAndRemainsProtectedAfterRestart() {
        var legacy = begin(10_800L);
        ageClaim(legacy, Duration.ofMinutes(36));
        var before = transaction(em -> em.find(AnalysisContinuationRun.class, legacy.id()));
        assertThat(before.localLeaseUntil).isNull();
        assertThat(renew(legacy)).isFalse();
        var sameRun = transaction(em -> store(em, 60L).read(legacy.id(), SCOPE));
        assertThat(sameRun.recovery().state()).isEqualTo("RUNNING");
        var after = transaction(em -> em.find(AnalysisContinuationRun.class, legacy.id()));
        assertThat(after.claimUntil).isEqualTo(before.claimUntil);
        assertThat(after.version).isEqualTo(before.version);
    }

    @Test void aLongerClaimCannotRestoreCancelledProviderAuthority() {
        var claim = begin(10_800L);
        var pending = question("pending-at-cancel");
        prepare(claim, pending, 10_800L);
        ageClaim(claim, Duration.ofMinutes(36));
        var cancelled = transaction(em -> store(em, 10_800L).cancel(claim.id(), SCOPE));
        assertThat(cancelled.recovery().state()).isEqualTo("CANCELLED");
        assertConflict(() -> prepare(claim, question("after-cancel"), 10_800L));
        assertConflict(() -> finish(claim, pending, "late cancelled answer", 10_800L));
    }

    @Test void resumedLongRunRetainsTheNewTokenFenceAgainstThePreviousWorker() {
        var old = begin(10_800L);
        var pending = question("pending-at-interruption");
        prepare(old, pending, 10_800L);
        transaction(em -> { store(em, 10_800L).interrupted(old); return null; });
        var paused = transaction(em -> store(em, 10_800L).read(old.id(), SCOPE));
        var retry = request(old.id());
        retry.setContinuationAction("RETRY"); retry.setContinuationVersion(paused.recovery().version());
        retry.setContinuationQuestion(pending.key());
        var resumed = transaction(em -> store(em, 10_800L).begin(retry, SCOPE, "0".repeat(64), List.of()));
        assertThat(resumed.token()).isNotEqualTo(old.token());
        ageClaim(resumed, Duration.ofMinutes(36));
        assertThat(prepare(resumed, pending, 10_800L).state()).isEqualTo("ATTEMPT");
        assertConflict(() -> finish(old, pending, "obsolete worker response", 10_800L));
        finish(resumed, pending, "current worker response", 10_800L);
        assertThat(transaction(em -> store(em, 10_800L).detail(old.id(), pending.key(), SCOPE)).getRawResponse())
                .isEqualTo("current worker response");
    }

    @Test void anAlreadyStartedReplyCanStillBeRetainedBeforeExpiryRevocationWithoutAuthorizingNewWork() {
        var claim = begin(60L);
        var pending = question("last-provider-reply");
        prepare(claim, pending, 60L);
        ageClaim(claim, Duration.ofMinutes(36));
        // A runtime guard may retain an arrived reply before committing its partial result.
        finish(claim, pending, "arrived evidence", 60L);
        assertConflict(() -> prepare(claim, question("unfunded-new-work"), 60L));
        var expired = transaction(em -> store(em, 60L).read(claim.id(), SCOPE));
        assertThat(expired.recovery().state()).isEqualTo("STOPPED");
        assertThat(expired.recovery().completedCalls()).isEqualTo(1);
        assertConflict(() -> finish(claim, pending, "overwrite after revocation", 60L));
    }

    @ParameterizedTest @ValueSource(longs = {0, -1, Long.MAX_VALUE})
    void invalidOrOverflowingRuntimeCannotCreateAnUnboundedClaim(long seconds) {
        assertThatThrownBy(() -> begin(seconds)).hasRootCauseInstanceOf(IllegalArgumentException.class);
    }

    private static AnalysisContinuationStore.Claim begin(long seconds) {
        var request = request(UUID.randomUUID().toString());
        return transaction(em -> store(em, seconds).begin(request, SCOPE, "0".repeat(64), List.of()));
    }

    private static AnalysisContinuationStore.Claim beginLocal(long seconds) {
        var request = request(UUID.randomUUID().toString());
        return transaction(em -> store(em, seconds).beginLocal(request, SCOPE, "0".repeat(64), List.of()));
    }

    private static boolean await(CountDownLatch latch, long milliseconds) {
        try {
            return latch.await(milliseconds, TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError(interrupted);
        }
    }

    private static boolean renew(AnalysisContinuationStore.Claim claim) {
        return transaction(em -> new AnalysisContinuationStore(em, MAPPER).renewLocal(claim));
    }

    private static void updateClaim(AnalysisContinuationStore.Claim claim, Consumer<AnalysisContinuationRun> update) {
        transaction(em -> { update.accept(em.find(AnalysisContinuationRun.class, claim.id())); return null; });
    }

    private static AnalysisRequest request(String id) {
        var request = new AnalysisRequest(); request.setContinuationId(id); request.setContinuationAction("START");
        request.setBusinessText("Retain the original evidence for a long-running analysis."); request.setProvider("MOCK");
        return request;
    }

    private static AnalysisContinuationStore store(EntityManager em, long seconds) {
        try (var context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("claim-runtime", Map.of(DURATION_PROPERTY, seconds)));
            // Borrowed transaction resources are not owned or closed by this container.
            context.getBeanFactory().registerSingleton("entityManager", em);
            context.getBeanFactory().registerSingleton("objectMapper", MAPPER);
            context.registerBean(AnalysisContinuationStore.class); context.refresh();
            return context.getBean(AnalysisContinuationStore.class);
        }
    }

    private static AnalysisCheckpointSession.Question question(String identity) {
        return new AnalysisCheckpointSession.Question(AnalysisCheckpointSession.digest(identity),
                AnalysisCheckpointSession.digest("input", identity), "MOCK", List.of("BP"), "Assess " + identity);
    }

    private static AnalysisCheckpointSession.Checkpoint prepare(AnalysisContinuationStore.Claim claim,
            AnalysisCheckpointSession.Question question, long seconds) {
        return transaction(em -> store(em, seconds).prepare(claim, question));
    }

    private static void finish(AnalysisContinuationStore.Claim claim, AnalysisCheckpointSession.Question question,
            String answer, long seconds) {
        var detail = new LlmCallDetail(); detail.setProvider("MOCK"); detail.setPrompt(question.prompt());
        detail.setRawResponse(answer); detail.setScores(Map.of("BP", 100));
        transaction(em -> { store(em, seconds).finish(claim, question, "SUCCESS", detail); return null; });
    }

    private static void ageClaim(AnalysisContinuationStore.Claim claim, Duration elapsed) {
        // Move only its persisted absolute deadline relative to real wall time;
        // checkpoint checks and token/state transitions remain production code.
        transaction(em -> { em.find(AnalysisContinuationRun.class, claim.id()).claimUntil -= elapsed.toMillis(); return null; });
    }

    private static void assertConflict(Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(ResponseStatusException.class,
                failure -> assertThat(failure.getStatusCode().value()).isEqualTo(409));
    }

    private static <T> T transaction(Function<EntityManager, T> action) {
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
}
