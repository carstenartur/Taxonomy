package com.taxonomy.portfolio.repository;

import com.taxonomy.portfolio.model.PortfolioTypes.ActionStatus;
import com.taxonomy.portfolio.model.PortfolioTypes.MappingOrigin;
import com.taxonomy.portfolio.model.PortfolioTypes.ReviewStatus;

import java.time.Instant;

/** Current mapping values and provenance without hydrating immutable snapshot payloads. */
public record CurrentPortfolioElementMappingRow(
        String snapshotId,
        Long requirementId,
        String requirementKey,
        String nodeCode,
        String nodeTitle,
        String taxonomyRoot,
        double directScore,
        double relevance,
        double confidence,
        MappingOrigin mappingOrigin,
        ReviewStatus reviewStatus,
        ActionStatus actionStatus,
        String actionEvidence,
        String decisionBy,
        Instant decisionAt,
        String decisionComment) {
}
