package com.taxonomy.dto;

/**
 * Optional business identity attached to an analysis request.
 *
 * <p>Ad-hoc analyses use {@code null}. Project analyses supply all fields so
 * generated hypotheses and evidence can be traced back to the immutable
 * snapshot that caused them.</p>
 */
public record AnalysisProvenance(
        Long projectId,
        Long requirementId,
        String snapshotId,
        String analysisSessionId,
        Long requirementVersionId,
        @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
        String portfolioJobId,
        @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
        Long portfolioItemId,
        @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
        Integer portfolioAttempt) {

    /** Historical and ad-hoc observations have no exact Portfolio claim binding. */
    public AnalysisProvenance(Long projectId, Long requirementId, String snapshotId, String analysisSessionId,
            Long requirementVersionId) {
        this(projectId, requirementId, snapshotId, analysisSessionId, requirementVersionId, null, null, null);
    }

    public AnalysisProvenance(Long projectId, Long requirementId, String snapshotId, String analysisSessionId) {
        this(projectId, requirementId, snapshotId, analysisSessionId, null);
    }

    public AnalysisProvenance {
        if (analysisSessionId != null && analysisSessionId.isBlank()) {
            throw new IllegalArgumentException("analysisSessionId must not be blank");
        }
        if (snapshotId != null && snapshotId.isBlank()) {
            throw new IllegalArgumentException("snapshotId must not be blank");
        }
    }
}
