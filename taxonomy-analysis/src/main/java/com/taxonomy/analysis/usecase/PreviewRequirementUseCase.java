package com.taxonomy.analysis.usecase;

import com.taxonomy.analysis.service.AiPromptBudgetPolicy;
import com.taxonomy.analysis.service.AnalysisRuntimeSettings;
import com.taxonomy.catalog.snapshot.CataloguePreviewRelationIndex;
import com.taxonomy.catalog.snapshot.RetainedCataloguePreview;
import com.taxonomy.dto.AnalysisMode;
import com.taxonomy.dto.AnalysisModelBinding;
import com.taxonomy.dto.AnalysisScope;
import com.taxonomy.dto.CatalogueAnalysisPreview;
import com.taxonomy.dto.CatalogueAnalysisPreview.Request;
import com.taxonomy.workspace.service.WorkspaceResolver;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.Set;

/** The host exposes this use case only when both analysis and architecture admission are installed. */
@Service
@Lazy
public class PreviewRequirementUseCase {
    @org.springframework.beans.factory.annotation.Autowired
    private com.taxonomy.dto.AdministrativeSourceLookup administrativeCatalogue;

    private final AnalysisAdmissionModelPort models;
    private final WorkspaceResolver workspaces;
    private final AnalysisRuntimeSettings settings;
    private final RetainedCataloguePreview catalogues;
    private final CataloguePreviewRelationIndex relationships;

    public PreviewRequirementUseCase(AnalysisAdmissionModelPort models, WorkspaceResolver workspaces,
                                     AnalysisRuntimeSettings settings, RetainedCataloguePreview catalogues,
                                     CataloguePreviewRelationIndex relationships) {
        this.models = models;
        this.workspaces = workspaces;
        this.settings = settings;
        this.catalogues = catalogues;
        this.relationships = relationships;
    }

    public CatalogueAnalysisPreview preview(Request request) {
        if (request == null || request.businessText() == null || request.businessText().isBlank()
                || request.businessText().length() > AiPromptBudgetPolicy.businessTextLimit(settings)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A requirement within the configured length limit is required");
        }
        var selection = admit(request);
        String text = request.businessText();
        var ranking = com.taxonomy.dto.RequirementDutyHints.scope(text).call(() -> {
            var whole = selection.catalogue().query(text, selection.roots());
            if (com.taxonomy.dto.CandidateRetrievalPlan.sourceSpans(text,
                    com.taxonomy.dto.CandidateRetrievalPlan.DUTY_POLICY).size() <= 1) return whole;
            return PassageCandidateRanking.capture(text, selection.roots(), RetainedCataloguePreview.PREVIEW_PER_ROOT,
                    query -> text.equals(query) ? whole : selection.catalogue().lexicalCandidates(query, selection.roots(),
                            RetainedCataloguePreview.PREVIEW_PER_ROOT)).ranking();
        });
        var binding = selection.binding();
        var fragments = request.architectureFragments() ? selection.catalogue().prepareFragments(text, binding) : null;
        var seeds = fragments != null ? fragments.augmentForFragments(
                ranking, selection.roots(), RetainedCataloguePreview.PREVIEW_PER_ROOT) : ranking;
        var preview = selection.relationships().expand(seeds, selection.roots(), RetainedCataloguePreview.PREVIEW_PER_ROOT)
                .at(binding.analysisCatalogueRevision(), binding.commit(), binding.semanticRevision(), selection.publishedCheckpoint());
        String edition = com.taxonomy.dto.CatalogueElementOrigin.revision(binding);
        preview = preview.withCatalogueTerms(node -> selection.catalogue().catalogueOrigin(node.code(), node.taxonomyRoot(), edition),
                node -> node.architectureCandidate() ? selection.catalogue().catalogueTerm(node.code(), node.taxonomyRoot()) : null);
        if (request.publicAdministrationRevision() != null)
            preview = preview.withAdministrativeSources(request.publicAdministrationRevision(),
                    administrativeCatalogue.search(request.publicAdministrationRevision(), text, selection.workspace()));
        if (fragments == null) return preview;
        var codes = preview.nodes().stream().filter(CatalogueAnalysisPreview.Node::architectureCandidate)
                .map(CatalogueAnalysisPreview.Node::code).collect(java.util.stream.Collectors.toSet());
        return preview.withArchitectureFragments(fragments.architectureFragments(codes, preview.relationships()));
    }

    public void prepare(Request request) {
        admit(request).catalogue().prepare();
    }

    private record Selection(AnalysisModelBinding binding, Set<String> roots, RetainedCataloguePreview.Selection catalogue,
                             CataloguePreviewRelationIndex.Selection relationships, boolean publishedCheckpoint,
                             com.taxonomy.dto.AdministrativeSourceLookup.Scope workspace) { }

    private Selection admit(Request request) {
        if (request == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A preview selection is required");
        var workspace = workspaces.resolveUnambiguousContextForRead();
        var modelScope = new AnalysisScope(Set.of(), AnalysisMode.FULL, request.architectureFragments());
        var admitted = models.capturePreview(workspace, request.expectedCommit(), request.expectedSemanticRevision(), modelScope);
        var binding = AnalysisRequestModelAdmission.requireExpected(admitted.binding(), request.expectedCommit(),
                request.expectedSemanticRevision());
        String revision = AdmittedCatalogue.revision(binding);
        var source = AdmittedCatalogue.previewSource(binding, workspace);
        AnalysisScope scope;
        try {
            scope = new AnalysisScope(request.taxonomyRoots(), AnalysisMode.TAXONOMIES_ONLY);
            scope.validateRoots(binding.rootCodes());
        } catch (IllegalArgumentException invalid) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, invalid.getMessage(), invalid);
        }
        try {
            var catalogue = catalogues.open(source, revision);
            var relationIndex = relationships.open(binding, catalogue.snapshots(), admitted.projectRelations());
            return new Selection(binding, scope.taxonomyRoots().isEmpty() ? binding.rootCodes() : scope.taxonomyRoots(), catalogue, relationIndex, admitted.publishedCheckpoint(), workspace);
        } catch (IllegalArgumentException | IllegalStateException unavailable) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "The retained catalogue is unavailable", unavailable);
        }
    }
}
