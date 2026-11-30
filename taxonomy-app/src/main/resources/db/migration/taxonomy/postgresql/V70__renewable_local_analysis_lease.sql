-- Existing continuations keep their original fixed deadline. Only a new local claim sets this field.
ALTER TABLE analysis_continuation ADD COLUMN local_lease_until BIGINT;
