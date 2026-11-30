package com.taxonomy.analysis.recovery;

import com.taxonomy.dto.AnalysisRequest;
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
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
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
