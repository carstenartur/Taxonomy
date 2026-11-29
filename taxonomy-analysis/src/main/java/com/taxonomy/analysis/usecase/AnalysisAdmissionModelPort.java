package com.taxonomy.analysis.usecase;

import com.taxonomy.catalog.snapshot.CataloguePreviewRelationIndex.ProjectRelation;
import com.taxonomy.dto.AnalysisModelBinding;
import com.taxonomy.dto.AnalysisScope;
import com.taxonomy.workspace.service.WorkspaceContext;

import java.util.List;

/** Read at admission under the authenticated request. Workers replay the operation's saved binding. */
@FunctionalInterface
public interface AnalysisAdmissionModelPort {
    AnalysisModelBinding capture(WorkspaceContext authorizedWorkspace, String expectedCommit,
                                 Long expectedSemanticRevision, AnalysisScope scope);

    default PreviewAdmission capturePreview(WorkspaceContext authorizedWorkspace, String expectedCommit,
                                            Long expectedSemanticRevision, AnalysisScope scope) {
        return new PreviewAdmission(capture(authorizedWorkspace, expectedCommit, expectedSemanticRevision, scope),
                List.of());
    }

    /** The binding and assertions originate from the same authorized, immutable model document. */
    record PreviewAdmission(AnalysisModelBinding binding, List<ProjectRelation> projectRelations) {
        public PreviewAdmission {
            projectRelations = List.copyOf(projectRelations);
        }
    }
}
