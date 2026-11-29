package com.taxonomy.catalog.relations;

import jakarta.persistence.*;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "catalogue_rel_pair", uniqueConstraints = @UniqueConstraint(columnNames = {"preparation_id","position_no"}),
        indexes = {
            @Index(name = "ix_cat_pair_reuse", columnList = "reuse_key,outcome"),
            @Index(name = "ix_cat_pair_pending", columnList = "preparation_id,outcome,position_no"),
            @Index(name = "ix_cat_pair_src", columnList = "preparation_id,source_code,outcome"),
            @Index(name = "ix_cat_pair_dst", columnList = "preparation_id,target_code,outcome"),
            @Index(name = "ix_cat_pair_claim", columnList = "preparation_id,completed_token"),
            @Index(name = "ix_cat_pair_hyp", columnList = "preparation_id,hypothesis_id")})
public class CataloguePairRecord {
    @Id @Column(length = 36) String id;
    @Column(name = "preparation_id", nullable = false, length = 36) String preparationId;
    @Column(name = "position_no", nullable = false) int position;
    @Column(name = "reuse_key", nullable = false, length = 64) String reuseKey;
    @Column(name = "source_code", nullable = false) String sourceCode;
    @Column(name = "target_code", nullable = false) String targetCode;
    @Column(name = "source_uuid", nullable = false) String sourceUuid;
    @Column(name = "target_uuid", nullable = false) String targetUuid;
    @Column(length = 24) String outcome;
    @Column(name = "completed_token", length = 36) String completedToken;
    @Column(name = "hypothesis_id", length = 64) String hypothesisId;
    @JdbcTypeCode(SqlTypes.LONG32VARBINARY) @Column(name = "pair_payload", nullable = false) byte[] pair;
    @JdbcTypeCode(SqlTypes.LONG32VARBINARY) @Column(name = "decision_payload") byte[] decision;
    protected CataloguePairRecord() {}
}
