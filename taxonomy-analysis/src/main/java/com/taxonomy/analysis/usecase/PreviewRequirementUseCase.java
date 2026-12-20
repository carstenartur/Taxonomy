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
import com.taxonomy.dto.RelationNeighborhood;
import com.taxonomy.workspace.service.WorkspaceResolver;
import org.springframework.context.annotation.Lazy;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Objects;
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
        requireText(request);
        var selection = admit(request);
        String text = request.businessText();
        var ranking = com.taxonomy.dto.RequirementDutyHints.scope(text).call(() -> {
            var retrieve = selection.catalogue().interactiveQueries(text, selection.roots());
            if (com.taxonomy.dto.CandidateRetrievalPlan.sourceSpans(text,
                    com.taxonomy.dto.CandidateRetrievalPlan.DUTY_POLICY).size() <= 1) return retrieve.apply(text);
            return PassageCandidateRanking.capture(text, selection.roots(), RetainedCataloguePreview.PREVIEW_PER_ROOT,
                    retrieve).ranking();
        });
        var binding = selection.binding();
        var fragments = request.architectureFragments() ? selection.catalogue().prepareFragments(text, binding) : null;
        var seeds = fragments != null ? fragments.augmentForFragments(
                ranking, selection.roots(), RetainedCataloguePreview.PREVIEW_PER_ROOT) : ranking;
        var preview = selection.relationships().expandLive(seeds, selection.roots(), RetainedCataloguePreview.PREVIEW_PER_ROOT, text)
                .at(binding.analysisCatalogueRevision(), binding.commit(), binding.semanticRevision(), selection.publishedCheckpoint());
        String edition = com.taxonomy.dto.CatalogueElementOrigin.revision(binding);
        preview = preview.withCatalogueTerms(node -> selection.catalogue().catalogueOrigin(node.code(), node.taxonomyRoot(), edition),
                node -> node.architectureCandidate() ? selection.catalogue().catalogueTerm(node.code(), node.taxonomyRoot()) : null)
                .withResponsibilities(binding.responsibilities());
        if (request.publicAdministrationRevision() != null)
            preview = preview.withAdministrativeSources(request.publicAdministrationRevision(),
                    administrativeCatalogue.search(request.publicAdministrationRevision(), text, selection.workspace()));
        if (fragments == null) return preview;
        var codes = preview.nodes().stream().filter(CatalogueAnalysisPreview.Node::architectureCandidate)
                .filter(node -> !"RECORDED_RELATION".equals(node.retrievalProvenance()))
                .map(CatalogueAnalysisPreview.Node::code).collect(java.util.stream.Collectors.toSet());
        preview = preview.withArchitectureFragments(fragments.architectureFragments(codes, preview.relationships()));
        if (RetainedCataloguePreview.permitsArchitectureFragments(binding))
            preview = preview.withOrganizationBlocks(selection.organizationBlocks().match(
                    text, codes, selection.relationships().rejectedWithin(codes)));
        var language = com.taxonomy.dto.AnalysisLanguage.fromLocale(
                org.springframework.context.i18n.LocaleContextHolder.getLocale());
        return preview.withFunctionalPreview(FunctionalDesignAnalysis.preview(text, language, preview.architectureFragments()));
    }

    public void prepare(Request request) {
        admit(request).catalogue().prepare();
    }

    /** A draft and its last Git parent may differ. Reuse the preview admission and its retained index. */
    public CatalogueAnalysisPreview.Neighborhood neighbors(List<String> codes, long revision, String expectedCommit) {
        Set<String> seeds;
        try {
            seeds = RelationNeighborhood.seeds(codes);
        } catch (IllegalArgumentException invalid) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, invalid.getMessage(), invalid);
        }
        var selection = admit(new Request(null, Set.of(), expectedCommit, revision));
        var binding = selection.binding();
        if (!"WORKSPACE_REVISION".equals(binding.modelSource())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Expected a workspace revision");
        }
        var page = selection.relationships().neighbors(seeds);
        return selection.neighborhood(page);
    }

    private void requireText(Request request) {
        if (request == null || request.businessText() == null || request.businessText().isBlank()
                || request.businessText().length() > AiPromptBudgetPolicy.businessTextLimit(settings)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A requirement within the configured length limit is required");
        }
    }

    record ExplanationSource(AnalysisModelBinding binding, com.taxonomy.workspace.service.WorkspaceContext workspace,
                             java.util.List<com.taxonomy.catalog.model.TaxonomyNode> path) { }

    /** Resolve every path element from the exact preview generation; no current global catalogue fallback. */
    ExplanationSource explanationSource(Request request, String expectedCatalogueRevision, String nodeCode) {
        requireText(request);
        if (expectedCatalogueRevision == null || expectedCatalogueRevision.isBlank()
                || nodeCode == null || nodeCode.isBlank()
                || request.expectedCommit() == null && request.expectedSemanticRevision() == null)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The preview node and its source revision are required");
        var selection = admit(request);
        if (!expectedCatalogueRevision.equals(selection.binding().analysisCatalogueRevision()))
            throw new ResponseStatusException(HttpStatus.CONFLICT, "The preview catalogue has changed");
        var nodes = new java.util.HashMap<String, com.taxonomy.catalog.snapshot.RootCatalogueSnapshot.Node>();
        selection.catalogue().snapshots().stream().filter(root -> selection.roots().contains(root.rootCode()))
                .forEach(root -> root.nodes().forEach(node -> nodes.put(node.code(), node)));
        var node = nodes.get(nodeCode);
        if (node == null) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "The node is outside the preview scope");
        var path = new java.util.ArrayList<com.taxonomy.catalog.model.TaxonomyNode>();
        while (node != null) {
            path.addFirst(node.detached());
            node = node.parentCode() == null ? null : nodes.get(node.parentCode());
        }
        return new ExplanationSource(selection.binding(), selection.workspace(), java.util.List.copyOf(path));
    }

    private record Selection(AnalysisModelBinding binding, Set<String> roots, RetainedCataloguePreview.Selection catalogue,
                             CataloguePreviewRelationIndex.Selection relationships, boolean publishedCheckpoint,
                             com.taxonomy.workspace.service.WorkspaceContext workspace,
                             AnalysisAdmissionModelPort.OrganizationBlocks organizationBlocks) {
        CatalogueAnalysisPreview.Neighborhood neighborhood(RelationNeighborhood<CatalogueAnalysisPreview.Relationship> page) {
            return new CatalogueAnalysisPreview.Neighborhood(binding.repositoryId(), Objects.toString(workspace.workspaceId(), ""),
                    binding.branch(), binding.semanticRevision(), binding.commit(), binding.modelSha256(),
                    binding.analysisCatalogueRevision(), page.relations(), page.truncated());
        }
    }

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
            return new Selection(binding, scope.taxonomyRoots().isEmpty() ? binding.rootCodes() : scope.taxonomyRoots(), catalogue,
                    relationIndex, admitted.publishedCheckpoint(), workspace, admitted.organizationBlocks());
        } catch (IllegalArgumentException | IllegalStateException unavailable) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "The retained catalogue is unavailable", unavailable);
        }
    }
}
