package com.taxonomy.analysis.service;

import com.taxonomy.dto.LlmCallDetail;
import com.taxonomy.workspace.service.WorkspaceContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.MockedStatic;
import org.springframework.core.env.StandardEnvironment;
import java.util.Map;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.mockStatic;

class AnalysisProgressRegistryTest {
    private final AnalysisProgressRegistry registry = new AnalysisProgressRegistry(new StandardEnvironment());
    private final WorkspaceContext scope = new WorkspaceContext("alice", "work-a", "draft", "repo-a");
    private MockedStatic<AnalysisMemoryGuard> memory;

    @BeforeEach
    void controlHeapSample() {
        // Progress contracts need stable resource conditions, independent of other tests' allocations.
        memory = mockStatic(AnalysisMemoryGuard.class);
        memory.when(AnalysisMemoryGuard::heapSample)
                .thenReturn(new AnalysisMemoryGuard.Sample(64L * 1024 * 1024, 512L * 1024 * 1024));
    }

    @AfterEach
    void releaseHeapSample() {
        memory.close();
    }

    @Test void stoppedRunRetainsTheHeapSampleThatTriggeredMemoryPressure() {
        long mib = 1024L * 1024;
        try (var handle = registry.open(null, "alice", scope, null)) {
            memory.when(AnalysisMemoryGuard::heapSample)
                    .thenReturn(new AnalysisMemoryGuard.Sample(506 * mib, 512 * mib));
            assertThatThrownBy(AnalysisRunControl::checkpoint)
                    .isInstanceOf(AnalysisStoppedException.class).hasMessageContaining("MEMORY_PRESSURE");

            // A GC or another job changing the heap must not rewrite this stop's evidence.
            memory.when(AnalysisMemoryGuard::heapSample)
                    .thenReturn(new AnalysisMemoryGuard.Sample(64 * mib, 512 * mib));
            handle.finish("PARTIAL");
            var stopped = registry.snapshot(handle.id(), "alice", scope);
            assertThat(stopped.stopReason()).isEqualTo("MEMORY_PRESSURE");
            assertThat(stopped.memory().usedBytes()).isEqualTo(506 * mib);
            assertThat(stopped.memory().warning()).isTrue();

            memory.when(AnalysisMemoryGuard::heapSample)
                    .thenReturn(new AnalysisMemoryGuard.Sample(128 * mib, 512 * mib));
            assertThat(registry.snapshot(handle.id(), "alice", scope).memory()).isEqualTo(stopped.memory());
        }
    }

    @Test void completedRunFreezesItsFinalMemoryReading() {
        long mib = 1024L * 1024;
        try (var handle = registry.open(null, "alice", scope, null)) {
            handle.finish("SUCCESS");
            var completed = registry.snapshot(handle.id(), "alice", scope);
            assertThat(completed.memory().usedBytes()).isEqualTo(64 * mib);
            memory.when(AnalysisMemoryGuard::heapSample)
                    .thenReturn(new AnalysisMemoryGuard.Sample(506 * mib, 512 * mib));
            assertThat(registry.snapshot(handle.id(), "alice", scope).memory()).isEqualTo(completed.memory());
            assertThat(completed.stopReason()).isNull();
        }
    }

    @Test void runningRunStillReportsCurrentMemory() {
        long mib = 1024L * 1024;
        try (var handle = registry.open(null, "alice", scope, null)) {
            assertThat(registry.snapshot(handle.id(), "alice", scope).memory().usedBytes()).isEqualTo(64 * mib);
            memory.when(AnalysisMemoryGuard::heapSample)
                    .thenReturn(new AnalysisMemoryGuard.Sample(128 * mib, 512 * mib));
            assertThat(registry.snapshot(handle.id(), "alice", scope).memory().usedBytes()).isEqualTo(128 * mib);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void completedAndReplayedAssessmentsPublishTheirWholeReasonsBeforeTheRunEnds(boolean replayed) {
        try (var handle = registry.open(null, "alice", scope, null)) {
            var answer = detail("CP", "prompt", "response");
            String reason = "Complete saved explanation. ".repeat(400) + "\nFINAL REASON LINE";
            answer.setReasons(Map.of("CP", reason));
            if (replayed) AnalysisRunControl.assessment(answer);
            else AnalysisRunControl.call("MOCK", "CP", () -> answer);

            var payload = new tools.jackson.databind.ObjectMapper().convertValue(
                    registry.snapshot(handle.id(), "alice", scope), Map.class);
            assertThat(payload).containsEntry("status", "RUNNING")
                    .containsEntry("rawScores", Map.of("CP", 80d))
                    .containsEntry("reasons", Map.of("CP", reason));
        }
    }

    @Test void completedCountSurvivesPreviewEvictionAndRepeatedAnswers() {
        try (var handle = registry.open(null, "alice", scope, null)) {
            var scores = new java.util.LinkedHashMap<String, Double>();
            for (int i = 0; i < 9000; i++) scores.put("CP-" + i, 1d);
            var answer = detail("CP", "prompt", "response");
            answer.setScores(scores);
            AnalysisRunControl.call("MOCK", "CP", () -> answer);
            AnalysisRunControl.call("MOCK", "CP", () -> answer);
            var snapshot = registry.snapshot(handle.id(), "alice", scope);
            assertThat(snapshot.rawScores()).hasSize(8192);
            assertThat(snapshot.evaluatedNodes()).isEqualTo(9000);
        }
    }

    @Test void reasonPreviewIsBoundedWithoutPublishingPartialExplanationsOrUnretainedCodes() {
        try (var handle = registry.open(null, "alice", scope, null)) {
            var scores = new java.util.LinkedHashMap<String, Double>();
            var reasons = new java.util.LinkedHashMap<String, String>();
            String reason = "Vollständige Begründung. ".repeat(10) + "FINAL LINE";
            for (int i = 0; i < 9000; i++) {
                scores.put("fixture-" + i, 1d);
                reasons.put("fixture-" + i, reason);
            }
            var answer = detail("CP", "prompt", "response");
            answer.setScores(scores); answer.setReasons(reasons);
            AnalysisRunControl.call("MOCK", "CP", () -> answer);
            var snapshot = registry.snapshot(handle.id(), "alice", scope);
            var payload = new tools.jackson.databind.ObjectMapper().convertValue(snapshot, Map.class);
            assertThat(payload).containsEntry("reasonsTruncated", true);
            @SuppressWarnings("unchecked")
            Map<String, String> retained = (Map<String, String>) payload.get("reasons");
            assertThat(retained).isNotEmpty();
            assertThat(retained.keySet()).isSubsetOf(snapshot.rawScores().keySet());
            assertThat(retained.values()).containsOnly(reason);
            assertThat(retained.values().stream().mapToInt(value -> value.getBytes(java.nio.charset.StandardCharsets.UTF_8).length).sum())
                    .isLessThanOrEqualTo(1024 * 1024);
        }
    }

    @Test void emptyOrFailedLaterReasonsDoNotEraseTheCompletedExplanation() {
        try (var handle = registry.open(null, "alice", scope, null)) {
            AnalysisRunControl.call("MOCK", "CP", () -> detail("CP", "prompt", "response"));
            for (String missing : new String[]{null, "", "   "}) {
                var answer = detail("CP", "prompt", "response");
                answer.setReasons(java.util.Collections.singletonMap("CP", missing));
                AnalysisRunControl.call("MOCK", "CP", () -> answer);
            }
            var failed = detail("CP", "prompt", "response");
            failed.setError("Incomplete response");
            failed.setReasons(Map.of("CP", "Unaccepted replacement"));
            AnalysisRunControl.call("MOCK", "CP", () -> failed);
            var payload = new tools.jackson.databind.ObjectMapper().convertValue(
                    registry.snapshot(handle.id(), "alice", scope), Map.class);
            assertThat(payload).containsEntry("reasons", Map.of("CP", "reason"));
        }
    }
    @Test void failedFallbackZerosDoNotCompleteAssessments() {
        try (var handle = registry.open(null, "alice", scope, null)) {
            var answer = detail("CP", "prompt", "");
            answer.setScores(Map.of("CP", 0d));
            answer.setError("Invalid JSON");
            AnalysisRunControl.call("MOCK", "CP", () -> answer);
            assertThat(registry.snapshot(handle.id(), "alice", scope).evaluatedNodes()).isZero();
        }
    }
    @Test void validRootClarificationIsVisibleWithoutCountingAnExclusion() {
        try (var handle = registry.open(null, "alice", scope, null)) {
            var answer = tools.jackson.databind.json.JsonMapper.builder()
                    .disable(tools.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build()
                    .readValue("""
                            {"scores":{},"reasons":{"CO":"The connection requirement is open."},
                             "rootAssessments":{"CO":{"status":"UNRESOLVED","score":null,
                               "reason":"The connection requirement is open.","question":"Must terminals connect online?"}},
                             "provider":"MOCK","rawResponse":"valid root clarification",
                             "error":"ROOT_UNRESOLVED: The connection requirement is open. Must terminals connect online?"}
                            """, LlmCallDetail.class);
            AnalysisRunControl.call("MOCK", "CO", () -> answer);
            var snapshot = registry.snapshot(handle.id(), "alice", scope);
            assertThat(snapshot.calls().getFirst().status()).isEqualTo("CLARIFICATION");
            assertThat(snapshot.rawScores()).doesNotContainKey("CO");
            assertThat(snapshot.evaluatedNodes()).isZero();
            assertThat(registry.callDetail(handle.id(), snapshot.calls().getFirst().id(), "alice", scope).error())
                    .contains("Must terminals connect online?");
        }
    }
    @Test void progressIsVisibleBeforeTheProviderReturns() {
        try(var handle=registry.open(null,"alice",scope,null)) {
            AnalysisRunControl.call("MOCK","CP", () -> {
                var snapshot=registry.snapshot(handle.id(),"alice",scope);
                assertThat(snapshot.status()).isEqualTo("RUNNING");
                assertThat(snapshot.calls()).hasSize(1);
                assertThat(snapshot.calls().getFirst().status()).isEqualTo("STARTED");
                return detail("CP", "prompt", "response");
            });
            var snapshot=registry.snapshot(handle.id(),"alice",scope);
            assertThat(snapshot.rawScores()).containsEntry("CP",80d);
            assertThat(snapshot.calls().getFirst().status()).isEqualTo("COMPLETED");
            handle.finish("SUCCESS");
            assertThat(registry.snapshot(handle.id(),"alice",scope).status()).isEqualTo("COMPLETED");
        }
        assertThat(AnalysisRunControl.active()).isFalse();
    }
    @Test void ownerWorkspaceRepositoryAndBranchAreAllRequired() {
        try(var handle=registry.open(null,"alice",scope,null)) {
            assertThatThrownBy(() -> registry.snapshot(handle.id(),"bob",scope)).hasMessageContaining("404");
            for(var other:new WorkspaceContext[]{
                    new WorkspaceContext("alice","work-b","draft","repo-a"),
                    new WorkspaceContext("alice","work-a","draft","repo-b"),
                    new WorkspaceContext("alice","work-a","other","repo-a")}) {
                assertThatThrownBy(() -> registry.snapshot(handle.id(),"alice",other)).hasMessageContaining("404");
                assertThatThrownBy(() -> registry.cancel(handle.id(),"alice",other)).hasMessageContaining("404");
            }
            assertThat(registry.snapshot(handle.id(),"alice",scope).status()).isEqualTo("RUNNING");
        }
    }
    @Test void duplicateIdsNeverStartASecondAnalysis() {
        String id=UUID.randomUUID().toString();
        try(var first=registry.open(id,"alice",scope,null)) {
            assertThatThrownBy(() -> registry.open(id,"alice",scope,null)).hasMessageContaining("409");
        }
    }
    @Test void cancellingStopsTheNextCallWithoutExecutingItsBody() {
        try(var handle=registry.open(null,"alice",scope,null)) {
            registry.cancel(handle.id(),"alice",scope);
            assertThatThrownBy(() -> AnalysisRunControl.call("MOCK","CP", () -> {
                throw new AssertionError("provider must not be called");
            })).isInstanceOf(AnalysisStoppedException.class).hasMessageContaining("CANCELLED");
        }
        assertThat(AnalysisRunControl.active()).isFalse();
    }
    @Test void retainedCallsAndRawTranscriptsStayBounded() {
        try(var handle=registry.open(null,"alice",scope,null)) {
            for(int i=0;i<100;i++) {
                final int index=i;
                AnalysisRunControl.call("MOCK","CP", () -> detail("CP-"+index,"p".repeat(20000),"r".repeat(20000)));
            }
            var snapshot=registry.snapshot(handle.id(),"alice",scope);
            assertThat(snapshot.calls()).hasSize(32);
            assertThat(snapshot.omittedCalls()).isEqualTo(68);
            assertThat(snapshot.rawScores()).hasSize(100);
            var call=registry.callDetail(handle.id(),snapshot.calls().getFirst().id(),"alice",scope);
            assertThat(call.prompt().length()).isLessThanOrEqualTo(8192);
            assertThat(call.response().length()).isLessThanOrEqualTo(8192);
            assertThat(call.truncated()).isTrue();
        }
    }
    @Test void currentContextIsRestoredAfterNestedScopes() {
        try(var outer=registry.open(null,"alice",scope,null)) {
            try(var inner=registry.open(null,"alice",scope,null)) {
                AnalysisRunControl.phase("INNER",null);
            }
            AnalysisRunControl.phase("OUTER",null);
            assertThat(registry.snapshot(outer.id(),"alice",scope).phase()).isEqualTo("OUTER");
        }
        assertThat(AnalysisRunControl.active()).isFalse();
    }
    @Test void terminalRetentionIsBoundedButLiveRunsAreNotEvicted() {
        try(var active=registry.open(null,"alice",scope,null)) {
            for(int i=0;i<40;i++) {
                try(var completed=registry.open(null,"alice",scope,null)) { completed.finish("SUCCESS"); }
            }
            assertThat(registry.recent("alice",scope,null,null)).hasSizeLessThanOrEqualTo(16);
            assertThat(registry.snapshot(active.id(),"alice",scope).status()).isEqualTo("RUNNING");
        }
    }
    private static LlmCallDetail detail(String code,String prompt,String response) {
        var detail=new LlmCallDetail();
        detail.setScores(Map.of(code,80));detail.setReasons(Map.of(code,"reason"));
        detail.setPrompt(prompt);detail.setRawResponse(response);detail.setProvider("MOCK");
        return detail;
    }
}
