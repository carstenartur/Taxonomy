package com.taxonomy.portfolio.workbench;

import com.taxonomy.portfolio.dto.PortfolioDtos.SnapshotSummary;
import com.taxonomy.portfolio.service.PortfolioException;

/** The authorized snapshot exists, but it contains no diagram to display. */
public final class MissingSnapshotArchitecture extends PortfolioException {
    private final SnapshotSummary snapshot;

    public MissingSnapshotArchitecture(SnapshotSummary snapshot) {
        super(Kind.CONFLICT, "SNAPSHOT_ARCHITECTURE_EMPTY",
                "Snapshot " + snapshot.id() + " contains no persisted architecture view. "
                        + "Review the saved analysis for its status and available assessments.", null);
        this.snapshot = snapshot;
    }

    public SnapshotSummary snapshot() {
        return snapshot;
    }
}
