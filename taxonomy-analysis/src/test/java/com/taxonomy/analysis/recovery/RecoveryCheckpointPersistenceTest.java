package com.taxonomy.analysis.recovery;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class RecoveryCheckpointPersistenceTest {
    @Test
    void functionalAnswersUseTheClaimJournalAndMalformedAnswersRemainExplicitlyRetryable() {
        RecoveryCheckpointPersistenceProbe.functionalAnswerReplayAndRetry();
    }

    @Test
    void entirelyUngroundedFunctionalAnswersRemainUnassessedAndExplicitlyRetryable() {
        RecoveryCheckpointPersistenceProbe.functionalAnswerReplayAndRetry("""
                {"steps":[{"id":"S1","passage":1,"actor":"An invented actor","role":"sender","action":"Send the map",
                 "object":"the map","inputState":"Map ready","outputState":"Map delivered","condition":"","kind":"FUNCTION"}],
                 "transfers":[],"gaps":[]}
                """, "UNASSESSED");
    }

    @Test
    void functionalQuestionsWithoutStepsRemainClarificationsAndExplicitlyRetryable() {
        RecoveryCheckpointPersistenceProbe.functionalAnswerReplayAndRetry("""
                {"steps":[],"transfers":[],"gaps":[{"passage":1,"question":"Who receives the map?"}]}
                """, "CLARIFICATION");
    }

    @Test
    void explicitlyRetriedMalformedEnvelopeCannotHideBehindItsRetainedFullyAssessedSteps() {
        RecoveryCheckpointPersistenceProbe.functionalAnswerReplayAndRetry("""
                {"steps":[{"id":"S1","passage":1,"actor":"A clerk","role":"sender","action":"Send the map",
                 "object":"the map","inputState":"Map ready","outputState":"Map delivered","condition":"","kind":"FUNCTION"}],
                 "transfers":{},"gaps":[]}
                """, "UNASSESSED");
    }

    @ParameterizedTest
    @ValueSource(strings = {"valid", "invalid", "stop-before-send", "overlapping-ready", "crash-before-result"})
    void onlyTheSelectedFunctionalPacketRetriesAndItsDecisionSurvivesContinuation(String mode) {
        RecoveryCheckpointPersistenceProbe.selectiveFunctionalRetry(mode);
    }

    @ParameterizedTest
    @ValueSource(strings = {"PAUSED_PARTIAL", "PAUSED_FULL", "SUPERSEDED_PARTIAL", "SUPERSEDED_FULL"})
    void evidenceOnlyRetentionDoesNotRequireLiveQuestionAuthority(String mode) {
        RecoveryCheckpointPersistenceProbe.retainAfterClaimStopped(mode);
    }

    @Test
    void aSavedCanonicalCallBudgetDiagnosticResetsOnlyItsNextAuthorizedRelationAttempt() {
        RecoveryCheckpointPersistenceProbe.retainedCallBudgetDiagnosticResetsForAnAuthorizedRelationAttempt();
    }

    @Test
    void continuationCommitKeepsNewlyAssessedSourcesInsteadOfRestoringTheOlderPartial() {
        String text = "A clerk sends the map. An editor reads it.";
        var first = new com.taxonomy.reformulation.Statement.SourceSpan(0, 22, "A clerk sends the map.");
        var second = new com.taxonomy.reformulation.Statement.SourceSpan(23, text.length(), "An editor reads it.");
        var sent = new com.taxonomy.dto.FunctionalDesign.Step("S3", "A clerk", "sender", "Send", "the map", "Ready", "Delivered", "",
                com.taxonomy.dto.RequirementDuty.Kind.FUNCTION, first);
        var received = new com.taxonomy.dto.FunctionalDesign.Step("S9", "An editor", "reader", "Read", "it", "Delivered", "Read", "",
                com.taxonomy.dto.RequirementDuty.Kind.FUNCTION, second);
        var previous = new com.taxonomy.dto.FunctionalDesign(com.taxonomy.identity.StableIdentityHash.sha256(text),
                com.taxonomy.dto.FunctionalDesign.Status.PARTIAL, java.util.List.of(sent), java.util.List.of(),
                java.util.List.of(), java.util.List.of(second));
        var resumed = new com.taxonomy.dto.FunctionalDesign(previous.sourceSha256(),
                com.taxonomy.dto.FunctionalDesign.Status.PROPOSED, java.util.List.of(sent, received), java.util.List.of(),
                java.util.List.of(), java.util.List.of());
        org.assertj.core.api.Assertions.assertThat(RecoveryCheckpointPersistenceProbe.resumedDesign(text, previous, resumed))
                .isEqualTo(resumed);
    }

    @Test
    void extendingOnlyTheRelationBudgetPreservesEveryFunctionalStepSourceAndTransferWithoutProviderCalls() {
        String text = "A clerk sends the map and an editor receives the map.";
        var source = new com.taxonomy.reformulation.Statement.SourceSpan(0,text.length(),text);
        var from = new com.taxonomy.dto.FunctionalDesign.Step("S3","A clerk","sender","Send","the map","Ready","Delivered","",
                com.taxonomy.dto.RequirementDuty.Kind.FUNCTION,source);
        var to = new com.taxonomy.dto.FunctionalDesign.Step("S9","an editor","recipient","Receive","the map","Delivered","Read","",
                com.taxonomy.dto.RequirementDuty.Kind.FUNCTION,source);
        var link = new com.taxonomy.dto.FunctionalDesign.Transfer("S3","S9","the map","Delivered",source);
        var design = new com.taxonomy.dto.FunctionalDesign(com.taxonomy.identity.StableIdentityHash.sha256(text),
                com.taxonomy.dto.FunctionalDesign.Status.PARTIAL,java.util.List.of(from,to),java.util.List.of(link),
                java.util.List.of("Delivery confirmation is open."),java.util.List.of());
        org.assertj.core.api.Assertions.assertThat(RecoveryCheckpointPersistenceProbe.resumedDesign(text, design)).isEqualTo(design);
    }

    @Test void budgetEligibilityReadsOnlyLockedAuthorityAndQuestionStates() {
        RecoveryCheckpointPersistenceProbe.blockingBudgetCheckDoesNotLoadSavedPayloads();
    }
    @Test void budgetEligibilityPreservesOwnerIsolationAndEveryQuestionState() {
        RecoveryCheckpointPersistenceProbe.blockingBudgetCheckPreservesScopeAndStates();
    }
    @Test void recoverySnapshotReadsQuestionMetadataOnceAndPreservesFullEvidence() {
        RecoveryCheckpointPersistenceProbe.recoveryViewReadsQuestionMetadataOnce();
    }
    @Test void recoverySnapshotStillRetiresExpiredProviderClaimsAsUncertain() {
        RecoveryCheckpointPersistenceProbe.recoveryReadStillExpiresAnUncertainAttempt();
    }
    @Test void fractionalEvidenceSurvivesSessionRestartWithoutRepeatingFailedOrSuccessfulCalls() {
        RecoveryCheckpointPersistenceProbe.fractionalCheckpointSurvivesIndependentSessions();
    }
    @Test void questionWritesRequireTheCurrentUncancelledClaim() {
        RecoveryCheckpointPersistenceProbe.checkpointClaimIsStillEnforced();
    }
    @Test void bookkeepingAndQuestionStayInOneTransaction() {
        RecoveryCheckpointPersistenceProbe.bookkeepingFailureRollsBackQuestion();
    }
    @Test void questionBookkeepingNeverHydratesTheSavedResult() {
        RecoveryCheckpointPersistenceProbe.checkpointDoesNotLoadSavedResult();
    }
    @Test void frequentClaimChecksNeverHydrateTheSavedResult() {
        RecoveryCheckpointPersistenceProbe.stateDoesNotLoadSavedResult();
    }
    @Test void questionCheckpointsDoNotRewriteTheFrozenSnapshot() {
        RecoveryCheckpointPersistenceProbe.checkpointDoesNotRewriteSavedResult();
    }
    @Test void cancellationIsFreshAndBoundToTheExecutionClaim() {
        RecoveryCheckpointPersistenceProbe.stateIsFreshAndClaimBound();
    }
    @Test void obsoleteRelationCorrectionsRemainBoundToTheirWorkerNamespace() {
        RecoveryCheckpointPersistenceProbe.supersessionIsNamespaceBound();
    }
    @Test void functionalReplayOptimizationCannotTakeOtherDistributedQuestionOwnership() {
        RecoveryCheckpointPersistenceProbe.functionalReplayIsLocalOnly();
    }
    @Test void supersedingCorrectionsRequiresTheCurrentUncancelledClaim() {
        RecoveryCheckpointPersistenceProbe.supersessionIsClaimBound();
    }
}
