package com.taxonomy.portfolio.workbench;

import com.taxonomy.portfolio.dto.PortfolioDtos.SnapshotSummary;
import com.taxonomy.portfolio.service.PortfolioException;
import com.taxonomy.workspace.service.WorkspaceContext;

import java.util.Objects;

/** The authorized snapshot exists, but it contains no diagram to display. */
public final class MissingSnapshotArchitecture extends PortfolioException {
    private final SnapshotSummary snapshot;
    private final String repositoryId;

    public MissingSnapshotArchitecture(SnapshotSummary snapshot, WorkspaceContext context) {
        super(Kind.CONFLICT, "SNAPSHOT_ARCHITECTURE_EMPTY",
                "Snapshot " + snapshot.id() + " contains no persisted architecture view. "
                        + "Review the saved analysis for its status and available assessments.", null);
        this.snapshot = snapshot;
        this.repositoryId = Objects.equals(snapshot.workspaceId(), context.workspaceId())
                && Objects.equals(snapshot.branchName(), context.currentBranch()) ? context.repositoryId() : null;
    }

    public SnapshotSummary snapshot() {
        return snapshot;
    }

    public String repositoryId() {
        return repositoryId;
    }
}
