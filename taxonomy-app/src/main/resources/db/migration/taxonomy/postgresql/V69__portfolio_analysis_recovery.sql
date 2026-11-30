-- Explicit recovery admissions are operational commands, not portable execution authority.
CREATE TABLE portfolio_analysis_recovery (
    id VARCHAR(64) PRIMARY KEY,
    scope_key VARCHAR(1024) NOT NULL,
    project_id BIGINT NOT NULL,
    job_id VARCHAR(36) NOT NULL,
    item_id BIGINT NOT NULL,
    requirement_id BIGINT NOT NULL,
    requirement_version_id BIGINT NOT NULL,
    source_attempt INTEGER NOT NULL,
    target_attempt INTEGER NOT NULL,
    continuation_id VARCHAR(36) NOT NULL,
    decision_json TEXT NOT NULL,
    state VARCHAR(16) NOT NULL,
    error_message VARCHAR(2000),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    claimed_at TIMESTAMP WITH TIME ZONE,
    row_version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_portfolio_recovery_attempt UNIQUE(scope_key, item_id, target_attempt)
);
CREATE INDEX idx_portfolio_recovery_queue ON portfolio_analysis_recovery(scope_key, project_id, job_id, state);
