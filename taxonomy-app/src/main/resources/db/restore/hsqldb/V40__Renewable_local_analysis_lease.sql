-- Existing continuations keep their original fixed deadline. Only a new local claim sets this field.
alter table analysis_continuation add column local_lease_until bigint;
