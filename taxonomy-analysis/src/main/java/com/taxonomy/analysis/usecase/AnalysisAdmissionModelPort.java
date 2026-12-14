package com.taxonomy.analysis.usecase;

import com.taxonomy.catalog.snapshot.CataloguePreviewRelationIndex.ProjectRelation;
import com.taxonomy.dto.AnalysisModelBinding;
import com.taxonomy.dto.AnalysisScope;
import com.taxonomy.dto.CandidateCohort.RejectedRelation;
import com.taxonomy.dto.OrganizationBlockMatch;
import com.taxonomy.workspace.service.WorkspaceContext;

import java.util.List;
import java.util.Set;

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

    /** In-process only. A worker receives the bounded matches, never a document or a live repository lookup. */
    @FunctionalInterface
    interface OrganizationBlocks {
        OrganizationBlocks NONE = (source, admitted, rejected) -> List.of();

        List<OrganizationBlockMatch> match(String source, Set<String> admitted, Set<RejectedRelation> rejected);
    }

    /** The binding and assertions originate from the same authorized, immutable model document. */
    record PreviewAdmission(AnalysisModelBinding binding, List<ProjectRelation> projectRelations, boolean publishedCheckpoint,
                            OrganizationBlocks organizationBlocks) {
        public PreviewAdmission(AnalysisModelBinding binding, List<ProjectRelation> projectRelations, boolean publishedCheckpoint) {
            this(binding, projectRelations, publishedCheckpoint, OrganizationBlocks.NONE);
        }

        public PreviewAdmission(AnalysisModelBinding binding, List<ProjectRelation> projectRelations) {
            this(binding, projectRelations, binding != null && binding.commit() != null && "GIT_CHECKPOINT".equals(binding.modelSource()));
        }

        public PreviewAdmission {
            projectRelations = List.copyOf(projectRelations);
            java.util.Objects.requireNonNull(organizationBlocks);
        }
    }
}
