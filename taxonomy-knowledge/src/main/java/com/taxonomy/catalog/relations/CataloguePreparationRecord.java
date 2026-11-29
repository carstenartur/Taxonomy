package com.taxonomy.catalog.relations;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "catalogue_rel_preparation", indexes = @Index(name = "ix_cat_prep_source", columnList = "source_key,created_ms"))
public class CataloguePreparationRecord {
    @Id @Column(length = 36) String id;
    @Column(name = "source_key", nullable = false, length = 64) String sourceKey;
    @Column(name = "config_key", nullable = false, length = 64) String configKey;
    @Column(name = "created_ms", nullable = false) long createdMs;
    @Column(name = "lease_token", length = 36) String leaseToken;
    @Column(name = "lease_until", nullable = false) long leaseUntil;
    @Column(name = "claim_size", nullable = false) int claimSize;
    @Version @Column(name = "row_version", nullable = false) long rowVersion;
    @JdbcTypeCode(SqlTypes.LONG32VARBINARY) @Column(nullable = false) byte[] progress;
    protected CataloguePreparationRecord() {}
}
