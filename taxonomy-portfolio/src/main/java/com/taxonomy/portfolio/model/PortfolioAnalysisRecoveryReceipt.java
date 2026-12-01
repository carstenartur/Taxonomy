package com.taxonomy.portfolio.model;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import java.time.Instant;

/** Durable, exact-item recovery instruction. Accepted journal rows are never copied here. */
@Entity
@Table(name = "portfolio_analysis_recovery", indexes = {
        @Index(name = "idx_portfolio_recovery_queue", columnList = "scope_key,project_id,job_id,state")
}, uniqueConstraints = @UniqueConstraint(name = "uq_portfolio_recovery_attempt",
        columnNames = {"scope_key", "item_id", "target_attempt"}))
public class PortfolioAnalysisRecoveryReceipt {
    @Id @Column(length = 64) private String id;
    @Column(name = "scope_key", nullable = false, length = PortfolioTenantIdentity.MAX_SCOPE_KEY_LENGTH)
    private String scopeKey;
    @Column(name = "project_id", nullable = false) private Long projectId;
    @Column(name = "job_id", nullable = false, length = 36) private String jobId;
    @Column(name = "item_id", nullable = false) private Long itemId;
    @Column(name = "requirement_id", nullable = false) private Long requirementId;
    @Column(name = "requirement_version_id", nullable = false) private Long requirementVersionId;
    @Column(name = "source_attempt", nullable = false) private int sourceAttempt;
    @Column(name = "target_attempt", nullable = false) private int targetAttempt;
    @Column(name = "continuation_id", nullable = false, length = 36) private String continuationId;
    @JdbcTypeCode(SqlTypes.LONG32VARCHAR) @Column(name = "decision_json", nullable = false) private String decisionJson;
    @Column(nullable = false, length = 16) private String state;
    @Column(name = "error_message", length = 2000) private String errorMessage;
    @Column(name = "created_at", nullable = false) private Instant createdAt;
    @Column(name = "claimed_at") private Instant claimedAt;
    @Version @Column(name = "row_version", nullable = false) private long rowVersion;

    protected PortfolioAnalysisRecoveryReceipt() { }

    public PortfolioAnalysisRecoveryReceipt(RequirementAnalysisJobItem item, String continuationId, String decisionJson) {
        this.id = id(item.getId(), Math.addExact(item.getAttempt(), 1));
        this.scopeKey = item.getScopeKey(); this.projectId = item.getProjectId(); this.jobId = item.getJobId();
        this.itemId = item.getId(); this.requirementId = item.getRequirementId();
        this.requirementVersionId = item.getRequirementVersionId();
        this.sourceAttempt = item.getAttempt(); this.targetAttempt = Math.addExact(sourceAttempt, 1);
        this.continuationId = continuationId;
        queue(decisionJson);
    }

    public static String id(Long itemId, int targetAttempt) { return itemId + ":" + targetAttempt; }
    public void queue(String decisionJson) {
        if (state != null && !"REJECTED".equals(state)) throw new IllegalStateException("Recovery decision is already admitted");
        this.decisionJson = decisionJson; this.state = "QUEUED"; this.errorMessage = null;
        this.createdAt = Instant.now(); this.claimedAt = null;
    }
    public void claimed() { this.state = "CLAIMED"; this.claimedAt = Instant.now(); this.errorMessage = null; }
    public void reject(String reason) {
        if (!"QUEUED".equals(state)) return;
        this.state = "REJECTED";
        this.errorMessage = reason == null ? "Recovery admission failed" : reason.substring(0, Math.min(2000, reason.length()));
    }
    public String getId() { return id; }
    public String getScopeKey() { return scopeKey; }
    public Long getProjectId() { return projectId; }
    public String getJobId() { return jobId; }
    public Long getItemId() { return itemId; }
    public Long getRequirementId() { return requirementId; }
    public Long getRequirementVersionId() { return requirementVersionId; }
    public int getSourceAttempt() { return sourceAttempt; }
    public int getTargetAttempt() { return targetAttempt; }
    public String getContinuationId() { return continuationId; }
    public String getDecisionJson() { return decisionJson; }
    public String getState() { return state; }
    public String getErrorMessage() { return errorMessage; }
}
