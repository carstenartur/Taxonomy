-- Preserve the complete catalogue evidence selected for project proposal review.
alter table relation_proposal add column prepared_hypothesis_json clob;
