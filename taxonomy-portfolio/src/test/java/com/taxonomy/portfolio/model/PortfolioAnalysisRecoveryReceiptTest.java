package com.taxonomy.portfolio.model;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PortfolioAnalysisRecoveryReceiptTest {
    private static final Instant CREATED = Instant.parse("2026-11-30T10:00:00Z");
    private static final String JOURNAL = "8ad92492-025f-4fd3-90fa-7fe042c54135";
    private static final String DECISION =
            "{\"continuationVersion\":17,\"action\":\"RETRY\",\"questions\":[\"paid-answer-17\"]}";
    private static final String REVISED_DECISION =
            "{\"continuationVersion\":18,\"action\":\"SKIP\",\"questions\":[\"paid-answer-17\"]}";

    @Test
    void recordsExactOriginalWorkAndNextAttemptWithoutFollowingLaterItemChanges() throws Exception {
        var item = originalItem();
        var receipt = new PortfolioAnalysisRecoveryReceipt(item, JOURNAL, DECISION);

        assertOriginalIdentity(receipt);
        assertThat(receipt.getState()).isEqualTo("QUEUED");
        assertThat(receipt.getDecisionJson()).isEqualTo(DECISION);
        assertThat(receipt.getErrorMessage()).isNull();
        assertThat(item.getAttempt()).isEqualTo(2);

        var newerVersion = version(item.getRequirement(), 32L, 2);
        item.prepareRetry(newerVersion);

        assertThat(item.getAttempt()).isEqualTo(3);
        assertThat(item.getRequirementVersionId()).isEqualTo(32L);
        assertOriginalIdentity(receipt);
        assertThat(receipt.getDecisionJson()).isEqualTo(DECISION);
    }

    @ParameterizedTest
    @ValueSource(strings = {"QUEUED", "CLAIMED"})
    void alreadyAdmittedDecisionCannotBeOverwritten(String state) throws Exception {
        var receipt = receipt();
        if (state.equals("CLAIMED")) receipt.claimed();

        assertThatThrownBy(() -> receipt.queue(REVISED_DECISION))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("already admitted");

        assertThat(receipt.getState()).isEqualTo(state);
        assertThat(receipt.getDecisionJson()).isEqualTo(DECISION);
        assertThat(receipt.getErrorMessage()).isNull();
        assertOriginalIdentity(receipt);
    }

    @Test
    void rejectedDecisionCanBeRequeuedWithoutChangingItsOriginalWork() throws Exception {
        var receipt = receipt();
        receipt.reject("Provider binding changed before admission");
        assertThat(receipt.getState()).isEqualTo("REJECTED");
        assertThat(receipt.getErrorMessage()).isEqualTo("Provider binding changed before admission");

        receipt.queue(REVISED_DECISION);

        assertThat(receipt.getState()).isEqualTo("QUEUED");
        assertThat(receipt.getDecisionJson()).isEqualTo(REVISED_DECISION);
        assertThat(receipt.getErrorMessage()).isNull();
        assertOriginalIdentity(receipt);
    }

    @Test
    void claimedDecisionIgnoresALateAdmissionFailure() throws Exception {
        var receipt = receipt();
        receipt.claimed();

        receipt.reject("Stale worker observed a different admission outcome");

        assertThat(receipt.getState()).isEqualTo("CLAIMED");
        assertThat(receipt.getErrorMessage()).isNull();
        assertThat(receipt.getDecisionJson()).isEqualTo(DECISION);
        assertOriginalIdentity(receipt);
    }

    @Test
    void repeatedRejectionPreservesTheOriginalFailure() throws Exception {
        var receipt = receipt();
        receipt.reject("Original journal revision changed");

        receipt.reject("Late replacement failure");

        assertThat(receipt.getState()).isEqualTo("REJECTED");
        assertThat(receipt.getErrorMessage()).isEqualTo("Original journal revision changed");
        assertThat(receipt.getDecisionJson()).isEqualTo(DECISION);
        assertOriginalIdentity(receipt);
    }

    @Test
    void rejectionWithoutADiagnosticRetainsAnActionableFallback() throws Exception {
        var receipt = receipt();

        receipt.reject(null);

        assertThat(receipt.getState()).isEqualTo("REJECTED");
        assertThat(receipt.getErrorMessage()).isEqualTo("Recovery admission failed");
        assertThat(receipt.getDecisionJson()).isEqualTo(DECISION);
        assertOriginalIdentity(receipt);
    }

    @ParameterizedTest
    @CsvSource({"1999,1999", "2000,2000", "2001,2000"})
    void boundsTheStoredDiagnosticWithoutChangingTheDecision(int length, int retainedLength) throws Exception {
        var receipt = receipt();
        String reason = "Provider binding differs: " + "x".repeat(length - 26);
        assertThat(reason).hasSize(length);

        receipt.reject(reason);

        assertThat(receipt.getState()).isEqualTo("REJECTED");
        assertThat(receipt.getErrorMessage()).hasSize(retainedLength).startsWith("Provider binding differs: ");
        assertThat(reason).startsWith(receipt.getErrorMessage());
        assertThat(receipt.getDecisionJson()).isEqualTo(DECISION);
        assertOriginalIdentity(receipt);
    }

    private static PortfolioAnalysisRecoveryReceipt receipt() throws Exception {
        return new PortfolioAnalysisRecoveryReceipt(originalItem(), JOURNAL, DECISION);
    }

    private static RequirementAnalysisJobItem originalItem() throws Exception {
        var project = new ArchitectureProject("scope-a", "workspace-a", "owner", "PROJECT-1",
                "Recovery project", "Retained exact-item recovery", null, CREATED);
        persistentId(project, 11L);
        var requirement = new ProjectRequirement(project, "REQ-1", "Original requirement", null,
                1, null, null, null, "owner", CREATED);
        persistentId(requirement, 21L);
        var originalVersion = version(requirement, 31L, 1);
        var job = new RequirementAnalysisJob("job-1", project, "recovery-test", "CUSTOM_OPENAI",
                100, "owner", "workspace-a", 1, CREATED);
        var item = new RequirementAnalysisJobItem(job, requirement, originalVersion);
        persistentId(item, 41L);
        item.prepareRetry(originalVersion);
        return item;
    }

    private static ProjectRequirementVersion version(ProjectRequirement requirement, Long id, int number)
            throws Exception {
        var version = new ProjectRequirementVersion(requirement, number, "Immutable requirement " + number,
                "content-hash-" + number, "Authored revision", "owner", CREATED,
                null, null, null, null, null, null);
        persistentId(version, id);
        return version;
    }

    private static void persistentId(Object entity, Long id) throws Exception {
        // Supply only database-generated identity; every domain transition uses the real model.
        var field = entity.getClass().getDeclaredField("id");
        field.setAccessible(true);
        field.set(entity, id);
    }

    private static void assertOriginalIdentity(PortfolioAnalysisRecoveryReceipt receipt) {
        assertThat(receipt.getId()).isEqualTo("41:3");
        assertThat(receipt.getScopeKey()).isEqualTo("scope-a");
        assertThat(receipt.getProjectId()).isEqualTo(11L);
        assertThat(receipt.getJobId()).isEqualTo("job-1");
        assertThat(receipt.getItemId()).isEqualTo(41L);
        assertThat(receipt.getRequirementId()).isEqualTo(21L);
        assertThat(receipt.getRequirementVersionId()).isEqualTo(31L);
        assertThat(receipt.getSourceAttempt()).isEqualTo(2);
        assertThat(receipt.getTargetAttempt()).isEqualTo(3);
        assertThat(receipt.getContinuationId()).isEqualTo(JOURNAL);
    }
}
