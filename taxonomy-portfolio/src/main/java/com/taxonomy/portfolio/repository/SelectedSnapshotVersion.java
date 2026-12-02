package com.taxonomy.portfolio.repository;

import com.taxonomy.portfolio.model.PortfolioTypes.AnalysisStatus;

import java.time.Instant;

/** Provenance and content status for a portfolio row, without loading snapshot payloads. */
public record SelectedSnapshotVersion(String snapshotId, Long requirementId, Long versionId, Instant createdAt,
                                      AnalysisStatus status) {
    public SelectedSnapshotVersion(String snapshotId, Long requirementId, Long versionId, Instant createdAt) {
        this(snapshotId, requirementId, versionId, createdAt, null);
    }
}
