-- Leave retained journals unmarked. Their original interactive or portfolio origin is unknown.
ALTER TABLE analysis_continuation ADD COLUMN interactive_started_at BIGINT;
ALTER TABLE analysis_continuation ADD COLUMN interactive_operation_id VARCHAR(36);
