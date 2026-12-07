package com.taxonomy.analysis.recovery;

import com.taxonomy.analysis.relations.RelationSearchProtocol;
import com.taxonomy.analysis.service.AnalysisMemoryGuard;
import com.taxonomy.analysis.service.AnalysisRunControl;
import com.taxonomy.analysis.service.AnalysisStoppedException;
import com.taxonomy.analysis.service.LlmProvider;
import com.taxonomy.analysis.service.LlmIncompleteResponseException;
import com.taxonomy.analysis.service.LlmResponseParser;
import com.taxonomy.analysis.service.OpenAiCompatibleGateway;
import com.taxonomy.dto.LlmCallDetail;
import com.taxonomy.dto.RelationSearchModel.Node;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;
import tools.jackson.databind.ObjectMapper;

import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RelationResourceStopTest {
    private static final long MIB = 1024L * 1024;
    private static final String ORIGINAL = "Das Gremium prüft den Bericht.";
    private static final Node NODE = new Node("IP-1", "IP", "Bericht", "Prüfbericht", false);
    private static final String REPLY = """
            {"selections":[{"nodeId":"IP-1","outcome":"EXPLICIT","contributions":[
            {"text":"Bericht prüfen","quote":"Das Gremium prüft den Bericht.","condition":""}],
            "rationale":"Der Bericht ist Gegenstand der verlangten Prüfung.","question":""}]}
            """;
    private long used = 20;
    private long now;
    private int calls;
    private final Journal journal = new Journal();

    @Test void completedReplyIsValidatedAndCanBeReplayedWithoutAnotherProviderCall() {
        var protocol = protocol(REPLY);
        try (var saved = new AnalysisCheckpointSession(journal)) {
            try (var control = control()) {
                assertThat(protocol.contributions(ORIGINAL, List.of(NODE)).getFirst().contributions()).hasSize(1);
                assertThat(journal.saved.state()).isEqualTo("SUCCESS");
                assertThat(journal.saved.detail().getRawResponse()).isEqualTo(REPLY);
                used = 20;
                assertThatThrownBy(() -> protocol.contributions("Anderer Auftrag.", List.of(NODE)))
                        .isInstanceOf(AnalysisStoppedException.class).hasMessageContaining("MEMORY_PRESSURE");
                assertThat(journal.prepared).isEqualTo(1);
            }
            try (var recovered = control()) {
                assertThat(protocol.contributions(ORIGINAL, List.of(NODE)).getFirst().contributions()).hasSize(1);
                assertThat(calls).isEqualTo(1);
            }
        }
    }

    @Test void unusableReturnedReplyIsRecordedAsUnassessed() {
        try (var saved = new AnalysisCheckpointSession(journal); var control = control()) {
            assertThatThrownBy(() -> protocol(REPLY.replace("Gremium prüft den Bericht.", "Gremium löscht den Bericht."))
                    .contributions(ORIGINAL, List.of(NODE))).isInstanceOf(RuntimeException.class);
            assertThat(journal.saved.state()).isEqualTo("UNASSESSED");
            assertThat(calls).isEqualTo(1);
        }
    }

    @Test void stopBeforeDispatchMakesNoProviderCall() {
        used = 99;
        try (var saved = new AnalysisCheckpointSession(journal); var control = control()) {
            assertThatThrownBy(() -> protocol(REPLY).contributions(ORIGINAL, List.of(NODE)))
                    .isInstanceOf(AnalysisStoppedException.class).hasMessageContaining("MEMORY_PRESSURE");
            assertThat(calls).isZero();
            assertThat(journal.prepared).isZero();
        }
    }

    @ParameterizedTest
    @EnumSource(value = AnalysisStoppedException.Reason.class, names = {"MEMORY_PRESSURE", "TIME_LIMIT"})
    void stoppedDuringPreparationReleasesOnlyTheUnsentCall(AnalysisStoppedException.Reason reason) {
        journal.afterPrepare = () -> {
            if (reason == AnalysisStoppedException.Reason.TIME_LIMIT) now = 5001;
            else used = 99;
        };
        var protocol = protocol(REPLY);
        try (var saved = new AnalysisCheckpointSession(journal)) {
            try (var control = control()) {
                assertThatThrownBy(() -> protocol.contributions(ORIGINAL, List.of(NODE)))
                        .isInstanceOf(AnalysisStoppedException.class).hasMessageContaining(reason.name());
                assertThat(journal.saved.state()).isEqualTo("READY");
                assertThat(journal.spent).isZero();
                assertThat(calls).isZero();
            }
            now = 0; used = 20; journal.afterPrepare = () -> { };
            try (var recovered = control()) {
                assertThat(protocol.contributions(ORIGINAL, List.of(NODE)).getFirst().contributions()).hasSize(1);
                assertThat(calls).isOne();
                assertThat(journal.spent).isOne();
            }
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void gatewayGuardDistinguishesWaitingFromAnActualHttpResponse(boolean stopBeforeHttp) {
        var http = new RestTemplate();
        var server = MockRestServiceServer.bindTo(http).build();
        var json = new ObjectMapper();
        var gateway = new OpenAiCompatibleGateway(LlmProvider.CUSTOM_OPENAI,
                "http://localhost/v1/chat/completions", "fixture", 0, http, json, new LlmResponseParser(json), null, null, null);
        if (!stopBeforeHttp) {
            server.expect(request -> { }).andRespond(request -> {
                calls++;
                used = 99;
                var body = json.writeValueAsString(Map.of("choices", List.of(Map.of("message", Map.of("content", REPLY)))));
                return withSuccess(body, MediaType.APPLICATION_JSON).createResponse(request);
            });
        }
        var protocol = new RelationSearchProtocol(prompt -> {
            AnalysisCheckpointSession.beforeRelationCall(1);
            RelationCallDispatch.trackingGateway();
            return AnalysisRunControl.relationCall("test", prompt, () -> {
                if (stopBeforeHttp) used = 99;
                var answer = new LlmCallDetail();
                answer.setPrompt(prompt);
                answer.setRawResponse(gateway.extractResponseText(gateway.sendHttpRequest(prompt, "fixture")));
                return answer;
            }).getRawResponse();
        });
        try (var saved = new AnalysisCheckpointSession(journal); var control = control()) {
            if (stopBeforeHttp) {
                assertThatThrownBy(() -> protocol.contributions(ORIGINAL, List.of(NODE)))
                        .isInstanceOf(AnalysisStoppedException.class);
                assertThat(journal.saved.state()).isEqualTo("READY");
                assertThat(calls).isZero();
                assertThat(journal.spent).isZero();
            } else {
                assertThat(protocol.contributions(ORIGINAL, List.of(NODE)).getFirst().contributions()).hasSize(1);
                assertThat(journal.saved.state()).isEqualTo("SUCCESS");
                assertThat(calls).isOne();
                assertThat(journal.spent).isOne();
            }
            server.verify();
        }
    }

    @Test void providerTruncationStaysUnassessedEvenWhenItsRetainedJsonLooksComplete() {
        var protocol = new RelationSearchProtocol(prompt -> {
            AnalysisCheckpointSession.beforeRelationCall(1);
            RelationCallDispatch.trackingGateway();
            return AnalysisRunControl.relationCall("test", prompt, () -> {
                RelationCallDispatch.start();
                calls++;
                used = 99;
                throw new LlmIncompleteResponseException(REPLY, "length");
            }).getRawResponse();
        });
        try (var saved = new AnalysisCheckpointSession(journal)) {
            try (var control = control()) {
                assertThatThrownBy(() -> protocol.contributions(ORIGINAL, List.of(NODE)))
                        .isInstanceOf(LlmIncompleteResponseException.class);
                assertThat(journal.saved.state()).isEqualTo("UNASSESSED");
                assertThat(journal.saved.detail().getRawResponse()).isEqualTo(REPLY);
            }
            used = 20;
            try (var recovered = control()) {
                assertThatThrownBy(() -> protocol.contributions(ORIGINAL, List.of(NODE)))
                        .isInstanceOf(LlmIncompleteResponseException.class);
                assertThat(calls).isOne();
                assertThat(journal.spent).isOne();
            }
        }
    }

    @Test void stopDuringTransportKeepsItsReservationAndUncertainAttempt() {
        try (var saved = new AnalysisCheckpointSession(journal); var control = control()) {
            var protocol = new RelationSearchProtocol(prompt -> {
                AnalysisCheckpointSession.beforeRelationCall(1);
                RelationCallDispatch.trackingGateway();
                return AnalysisRunControl.relationCall("test", prompt, () -> {
                    RelationCallDispatch.start(); calls++; used = 99;
                    AnalysisRunControl.checkpoint();
                    throw new AssertionError("Transport should have stopped");
                }).getRawResponse();
            });
            assertThatThrownBy(() -> protocol.contributions(ORIGINAL, List.of(NODE)))
                    .isInstanceOf(AnalysisStoppedException.class).hasMessageContaining("MEMORY_PRESSURE");
            assertThat(calls).isOne();
            assertThat(journal.saved.state()).isEqualTo("ATTEMPT");
            assertThat(journal.spent).isOne();
        }
    }

    @Test void persistedUnsentReservationIsReleasedExactlyOnceInBothExecutionModes() {
        for (boolean distributed : List.of(false, true)) {
            try (var store = distributed ? new RecoveryCheckpointPersistenceProbe.Journal("restore")
                    : new RecoveryCheckpointPersistenceProbe.Journal()) {
                var input = AnalysisCheckpointSession.evidenceQuestion("SOURCES", "test", List.of("IP-1"), ORIGINAL);
                var question = store.prepare(input).question();
                store.beforeRelationCall(1);
                assertThat(store.relationCallsSpent()).isOne();
                var ready = new LlmCallDetail(); ready.setError("TIME_LIMIT"); ready.setScores(Map.of());
                store.releaseUnsent(question, ready, true);
                assertThat(store.checkpoints().get(question.key()).state()).isEqualTo("READY");
                assertThat(store.attempts(question.key())).isZero();
                assertThat(store.relationCallsSpent()).isZero();
                assertThatThrownBy(() -> store.releaseUnsent(question, ready, true)).isInstanceOf(RuntimeException.class);
                assertThat(store.relationCallsSpent()).isZero();
                assertThat(store.prepare(input).state()).isEqualTo("ATTEMPT");
                assertThat(store.attempts(question.key())).isOne();
            }
        }
    }

    private AnalysisRunControl control() {
        var guard = new AnalysisMemoryGuard(new AnalysisMemoryGuard.Policy(80, 92, 16 * MIB, 0, 5000),
                () -> new AnalysisMemoryGuard.Sample(used * MIB, 100 * MIB), () -> now);
        return AnalysisRunControl.worker("reference", () -> false, guard);
    }

    private RelationSearchProtocol protocol(String reply) {
        return new RelationSearchProtocol(prompt -> {
            AnalysisCheckpointSession.beforeRelationCall(1);
            RelationCallDispatch.trackingGateway();
            return AnalysisRunControl.relationCall("test", prompt, () -> {
                RelationCallDispatch.start();
                calls++;
                used = 99;
                var answer = new LlmCallDetail();
                answer.setPrompt(prompt);
                answer.setRawResponse(reply);
                return answer;
            }).getRawResponse();
        });
    }

    private static final class Journal implements AnalysisCheckpointSession.Store {
        private int prepared;
        private int spent;
        private Runnable afterPrepare = () -> { };
        private AnalysisCheckpointSession.Checkpoint saved;

        @Override public AnalysisCheckpointSession.Checkpoint prepare(AnalysisCheckpointSession.Question question) {
            prepared++;
            if (saved != null && saved.question().equals(question) && !"READY".equals(saved.state())) return saved;
            saved = new AnalysisCheckpointSession.Checkpoint(question, "ATTEMPT", null, false);
            afterPrepare.run();
            return saved;
        }

        @Override public void finish(AnalysisCheckpointSession.Question question, String state, LlmCallDetail detail) {
            saved = new AnalysisCheckpointSession.Checkpoint(question, state, detail, false);
        }

        @Override public void beforeRelationCall(int maximum) {
            if (spent >= maximum) throw new AnalysisCheckpointSession.DeferredException("TOTAL_CALL_BUDGET");
            spent++;
        }
        @Override public void releaseUnsent(AnalysisCheckpointSession.Question question, LlmCallDetail detail, boolean debited) {
            finish(question, "READY", detail);
            if (debited) spent--;
        }
        @Override public void checkActive() { }
    }
}
