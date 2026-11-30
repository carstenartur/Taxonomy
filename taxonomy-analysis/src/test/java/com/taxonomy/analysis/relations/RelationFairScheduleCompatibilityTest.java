package com.taxonomy.analysis.relations;

import com.taxonomy.analysis.recovery.AnalysisCheckpointSession;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.json.JsonMapper;
import static com.taxonomy.dto.RelationSearchModel.*;
import static com.taxonomy.analysis.relations.RequirementRelationSearch.BatchSchedule.*;
import static org.assertj.core.api.Assertions.*;

class RelationFairScheduleCompatibilityTest {
    private final RequirementRelationSearchService service = new RequirementRelationSearchService(null, null, null, null);

    @Test void freshPolicyDeclaresItsScheduleAndOldPolicyRestoresTheExactPreviousIdentity() {
        String current = service.recoveryPolicyFingerprint();
        assertThat(current).endsWith(RelationRecoveryPolicy.FAIR_INTENT_SCHEDULE_SUFFIX);
        String previous = current.substring(0, current.length() - RelationRecoveryPolicy.FAIR_INTENT_SCHEDULE_SUFFIX.length());
        var resumed = service.compatibleRecoveryPolicy(AnalysisCheckpointSession.digest(previous));
        assertThat(resumed).isNotNull();
        assertThat(resumed.fingerprint()).isEqualTo(previous);
        assertThat(resumed.batchSchedule()).isEqualTo(FAIR_COHORTS_ORDERED_DESCENT);
        assertThat(service.compatibleRecoveryPolicy(AnalysisCheckpointSession.digest(current)).batchSchedule())
                .isEqualTo(FAIR_INTENTS_ORDERED_DESCENT_V1);
    }

    @Test void schedulerBridgeDoesNotPermitChangedQuestionsOrInstructions() {
        String current = service.recoveryPolicyFingerprint();
        String previous = current.substring(0, current.length() - RelationRecoveryPolicy.FAIR_INTENT_SCHEDULE_SUFFIX.length());
        ReflectionTestUtils.setField(service, "maxDepth", 9);
        assertThat(service.compatibleRecoveryPolicy(AnalysisCheckpointSession.digest(previous))).isNull();
        ReflectionTestUtils.setField(service, "maxDepth", 8);
        assertThat(service.compatibleRecoveryPolicy(AnalysisCheckpointSession.digest(previous + "/changed-template"))).isNull();
        assertThat(service.compatibleRecoveryPolicy(AnalysisCheckpointSession.digest(previous), current + "/changed-semantics")).isNull();
    }

    @Test void historicalResourceBridgeStillProvesV8AfterAddingOnlyTheSchedulerVersion() {
        record Fixture(int calls, int work, int sources, Integer batch, Integer prompt) { }
        for (var fixture : java.util.List.of(new Fixture(7, 512, 32, null, null), new Fixture(99, 2048, 64, 3, 16_000))) {
            String saved = historicalV8(fixture.calls(), fixture.work(), fixture.sources(), fixture.batch(), fixture.prompt());
            var restored = RelationRecoveryPolicy.compatible(AnalysisCheckpointSession.digest(saved),
                    historicalV9(fixture.batch(), fixture.prompt()) + RelationRecoveryPolicy.FAIR_INTENT_SCHEDULE_SUFFIX,
                    true, 8, fixture.batch(), fixture.prompt(), 256, fixture.work(), fixture.sources());
            assertThat(restored).as("The scheduler must not disable the frozen v8-to-v9 resource proof").isNotNull();
            assertThat(restored.fingerprint()).isEqualTo(saved);
            assertThat(restored.sourceCohortSize()).isEqualTo(fixture.sources());
            assertThat(restored.batchSchedule()).isEqualTo(FAIR_COHORTS_ORDERED_DESCENT);
        }
    }

    @Test void composedResourceBridgeStillRejectsLaterSemanticsAndUnrecognisedSuffixes() {
        String savedHash = AnalysisCheckpointSession.digest(historicalV8(7, 512, 32, null, null));
        String v9 = historicalV9(null, null);
        String scheduling = RelationRecoveryPolicy.FAIR_INTENT_SCHEDULE_SUFFIX;
        for (String current : java.util.List.of(v9 + "/changed-semantics" + scheduling,
                v9 + "/analysis-language-v1/de" + scheduling,
                v9 + scheduling + scheduling, v9 + scheduling + "/unknown-suffix",
                service.recoveryPolicyFingerprint())) {
            assertThat(RelationRecoveryPolicy.compatible(savedHash, current, true, 8,
                    null, null, 256, 4096, 128)).as(current).isNull();
        }
    }

    /** Frozen migration fixtures: never derive the old semantics from the current service. */
    private static String historicalV9(Integer batch, Integer prompt) {
        return "relation-downwalk-v9/source-call-reservation=half/relation-semantics-v2/relation-source-context-v1/"
                + "provider-profiles/taxonomy-cohorts/custom-defaults=3,16000/true/max-depth=8/standard-batch="
                + (batch == null ? 10 : batch) + "/standard-prompt=" + (prompt == null ? 120_000 : prompt)
                + "/batch-override=" + batch + "/prompt-override=" + prompt;
    }
    private static String historicalV8(int calls, int work, int sources, Integer batch, Integer prompt) {
        return "relation-downwalk-v8/source-call-reservation=half/relation-semantics-v2/relation-source-context-v1/"
                + "provider-profiles/taxonomy-cohorts/custom-defaults=3,16000/true/Options[limits=Limits[maxCalls=" + calls
                + ", maxDepth=8, batchSize=" + (batch == null ? 10 : batch) + ", maxWorkItems=" + work
                + "], maxSources=" + sources + ", maxPromptCharacters=" + (prompt == null ? 120_000 : prompt)
                + "]/batch-override=" + batch + "/prompt-override=" + prompt;
    }

    @Test void savedOptionsKeepEachVersionIncludingTheHistoricalAbsentMarker() {
        var json = JsonMapper.builder().build();
        for (var schedule : RequirementRelationSearch.BatchSchedule.values()) {
            var options = new RequirementRelationSearch.Options(new Limits(20, 8, 10, 100), 8, 16_000, null, schedule);
            var restored = json.readValue(json.writeValueAsString(options), RequirementRelationSearch.Options.class);
            assertThat(restored).isEqualTo(options);
            assertThat(restored.standaloneBatchSchedule()).isEqualTo(schedule);
        }
        var old = json.readValue("{\"limits\":{\"maxCalls\":20,\"maxDepth\":8,\"batchSize\":10,\"maxWorkItems\":100},"
                + "\"maxSources\":8,\"maxPromptCharacters\":16000}", RequirementRelationSearch.Options.class);
        assertThat(old.standaloneBatchSchedule()).isNull();
        assertThat(old.budget()).isNull();
        assertThat(RequirementRelationSearch.reportPolicy(old)).isEqualTo("relation-downwalk-v2/complete-plan/resumable-exchanges");
    }
}
