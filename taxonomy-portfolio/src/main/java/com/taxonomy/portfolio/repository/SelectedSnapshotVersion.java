package com.taxonomy.portfolio.repository;

import java.time.Instant;

/** Only the provenance needed to describe the selected snapshot in a portfolio row. */
public record SelectedSnapshotVersion(String snapshotId, Long requirementId, Long versionId, Instant createdAt) { }
