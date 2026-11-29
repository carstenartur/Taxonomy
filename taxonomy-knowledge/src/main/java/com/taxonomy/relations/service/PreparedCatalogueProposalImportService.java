package com.taxonomy.relations.service;

import com.taxonomy.catalog.relations.CatalogueRelationPreparationStore;
import com.taxonomy.catalog.snapshot.CatalogueSnapshotService;
import com.taxonomy.catalog.snapshot.RootCatalogueSnapshot;
import com.taxonomy.dto.RelationProposalDto;
import com.taxonomy.workspace.service.RepositoryContext;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;

/** Resolves an explicit shared catalogue reference before creating a project-local review item. */
@Service
public class PreparedCatalogueProposalImportService {
    private final CatalogueSnapshotService snapshots;
    private final CatalogueRelationPreparationStore preparations;
    private final RelationProposalService proposals;

    public PreparedCatalogueProposalImportService(CatalogueSnapshotService snapshots,
            CatalogueRelationPreparationStore preparations, RelationProposalService proposals) {
        this.snapshots = snapshots;
        this.preparations = preparations;
        this.proposals = proposals;
    }

    public RelationProposalDto importHypothesis(String preparationId, String hypothesisId, String catalogueRevision,
                                                 RepositoryContext context) {
        requireUuid(preparationId);
        if (hypothesisId == null || !hypothesisId.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("A prepared hypothesis fingerprint is required");
        }
        requireUuid(catalogueRevision);
        List<RootCatalogueSnapshot> captured;
        try {
            captured = snapshots.captureCatalogueOnly();
        } catch (IllegalStateException unavailable) {
            throw new SourceConflictException();
        }
        if (captured.isEmpty() || !catalogueRevision.equals(captured.getFirst().catalogueProvenance().id())) {
            throw new SourceConflictException();
        }
        var hypothesis = preparations.find(preparationId, captured, hypothesisId)
                .orElseThrow(() -> new NoSuchElementException("Unknown prepared catalogue hypothesis in this revision"));
        return proposals.createFromPreparedInContext(hypothesis, context);
    }

    private static void requireUuid(String value) {
        if (value == null || !UUID.fromString(value).toString().equals(value)) {
            throw new IllegalArgumentException("A canonical UUID is required");
        }
    }

    public static final class SourceConflictException extends RuntimeException {
        public SourceConflictException() { super("Prepared hypothesis source changed"); }
    }
}
