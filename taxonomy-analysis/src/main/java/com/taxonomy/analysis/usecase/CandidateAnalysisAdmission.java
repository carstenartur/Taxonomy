package com.taxonomy.analysis.usecase;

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

    public CandidateAnalysisAdmission(RetainedCataloguePreview previews) {
        this.previews = previews;
    }

    public CandidateCohort capture(String text, AnalysisModelBinding model, WorkspaceContext workspace, AnalysisScope scope) {
        String revision = AdmittedCatalogue.revision(model);
        scope.validateRoots(model.rootCodes());
        var selection = previews.open(AdmittedCatalogue.previewSource(model, workspace), revision);
        var ranking = selection.candidates(text, scope.taxonomyRoots(), CANDIDATES_PER_ROOT);
        var codes = ranking.nodes().stream().filter(node -> node.score() != null && node.architectureCandidate())
                .map(CatalogueAnalysisPreview.Node::code).limit(CandidateCohort.MAX_CANDIDATES).toList();
        return new CandidateCohort(revision, ranking.method(), codes);
    }
}
