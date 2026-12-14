-- V1's generated, unnamed column check has a database-specific identifier.
-- Preserve the values and the column position while replacing only that column.
alter table req_element_mapping add column next_mapping_origin varchar(32) before mapping_origin;
update req_element_mapping set next_mapping_origin = mapping_origin;
alter table req_element_mapping alter column next_mapping_origin set not null;
alter table req_element_mapping drop column mapping_origin;
alter table req_element_mapping alter column next_mapping_origin rename to mapping_origin;
alter table req_element_mapping add constraint ck_req_element_mapping_origin
    check (mapping_origin in ('DIRECT','PROPAGATED','ENRICHED','GAP_PROPOSAL','FRAGMENT_PROPOSAL','MANUAL'));
