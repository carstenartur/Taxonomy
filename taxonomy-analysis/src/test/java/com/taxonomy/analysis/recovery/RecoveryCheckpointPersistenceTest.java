package com.taxonomy.analysis.recovery;

import org.junit.jupiter.api.Test;

class RecoveryCheckpointPersistenceTest {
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
    @Test void supersedingCorrectionsRequiresTheCurrentUncancelledClaim() {
        RecoveryCheckpointPersistenceProbe.supersessionIsClaimBound();
    }
}
