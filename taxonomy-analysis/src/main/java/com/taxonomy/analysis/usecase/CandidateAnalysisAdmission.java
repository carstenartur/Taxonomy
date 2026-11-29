package com.taxonomy.analysis.usecase;

import com.taxonomy.catalog.snapshot.CataloguePreviewRelationIndex;
import com.taxonomy.catalog.snapshot.RetainedCataloguePreview;
import com.taxonomy.dto.AnalysisModelBinding;
import com.taxonomy.dto.AnalysisScope;
import com.taxonomy.dto.CandidateCohort;
import com.taxonomy.dto.CatalogueAnalysisPreview;
import com.taxonomy.workspace.service.WorkspaceContext;
import org.springframework.stereotype.Service;

/** Admits server-ranked candidates against the same immutable catalogue as the preview. */
@Service
public class CandidateAnalysisAdmission {
    private static final int CANDIDATES_PER_ROOT = 16;
    private final RetainedCataloguePreview previews;

    private final CataloguePreviewRelationIndex relationships;
    private final java.util.Optional<AnalysisAdmissionModelPort> models;

    public CandidateAnalysisAdmission(RetainedCataloguePreview previews, CataloguePreviewRelationIndex relationships,
                                      java.util.Optional<AnalysisAdmissionModelPort> models) {
        this.relationships = relationships;
        this.models = models;
        this.previews = previews;
    }

    public CandidateCohort capture(String text, AnalysisModelBinding model, WorkspaceContext workspace, AnalysisScope scope) {
        String revision = AdmittedCatalogue.revision(model);
        scope.validateRoots(model.rootCodes());
        var selection = previews.open(AdmittedCatalogue.previewSource(model, workspace), revision);
        var admitted = models.orElseThrow().capturePreview(workspace, model.commit(), model.semanticRevision(), scope);
        if (!model.equals(admitted.binding()))
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT,
                    "The selected architecture changed during candidate admission");
        var roots = scope.taxonomyRoots().isEmpty() ? model.rootCodes() : scope.taxonomyRoots();
        var direct = selection.candidates(text, roots, CANDIDATES_PER_ROOT);
        var relationIndex = relationships.open(model, selection.snapshots(), admitted.projectRelations());
        var ranking = relationIndex.expand(direct, roots, CANDIDATES_PER_ROOT);
        var codes = ranking.nodes().stream().filter(CatalogueAnalysisPreview.Node::architectureCandidate)
                .map(CatalogueAnalysisPreview.Node::code).limit(CandidateCohort.MAX_CANDIDATES).toList();
        return new CandidateCohort(revision, ranking.method(), codes, java.util.Set.of(), ranking.preparedFocus(),
                relationIndex.rejectedWithin(java.util.Set.copyOf(codes)));
    }
}
