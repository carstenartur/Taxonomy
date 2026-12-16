package com.taxonomy.analysis.usecase;

import com.taxonomy.catalog.snapshot.CataloguePreviewRelationIndex;
import com.taxonomy.catalog.snapshot.RetainedCataloguePreview;
import com.taxonomy.dto.AnalysisModelBinding;
import com.taxonomy.dto.AnalysisScope;
import com.taxonomy.dto.CandidateCohort;
import com.taxonomy.dto.CandidateRetrievalPlan;
import com.taxonomy.dto.CatalogueAnalysisPreview;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.workspace.service.WorkspaceContext;
import org.springframework.stereotype.Service;

/** Admits server-ranked candidates against the same immutable catalogue as the preview. */
@Service
public class CandidateAnalysisAdmission {
    @org.springframework.beans.factory.annotation.Autowired
    private com.taxonomy.dto.AdministrativeSourceLookup administrativeCatalogue;

    @org.springframework.beans.factory.annotation.Value("${taxonomy.analysis.relations.reviewed-source-quotes:false}")
    private boolean reviewedSourceQuotes;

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

    public static boolean usesFragments(AnalysisScope scope, AnalysisModelBinding binding) {
        return scope.architectureFragments()
                && RetainedCataloguePreview.permitsArchitectureFragments(binding);
    }

    public CandidateCohort capture(String text, AnalysisModelBinding model, WorkspaceContext workspace, AnalysisScope scope) {
        return capture(text, model, workspace, scope, null);
    }

    public CandidateCohort capturePortfolio(String text, AnalysisModelBinding model, WorkspaceContext workspace,
            AnalysisScope scope, String actor, long projectId, long requirementId) {
        return capture(text, model, workspace, scope, new Requirement(actor, projectId, requirementId));
    }

    private record Requirement(String actor, long projectId, long requirementId) {}

    private CandidateCohort capture(String text, AnalysisModelBinding model, WorkspaceContext workspace,
            AnalysisScope scope, Requirement requirement) {
        String revision = AdmittedCatalogue.revision(model);
        scope.validateRoots(model.rootCodes());
        var selection = previews.open(AdmittedCatalogue.previewSource(model, workspace), revision);
        var admitted = models.orElseThrow().capturePreview(workspace, model.commit(), model.semanticRevision(), scope);
        if (!model.equals(admitted.binding()))
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT,
                    "The selected architecture changed during candidate admission");
        var roots = scope.taxonomyRoots().isEmpty() ? model.rootCodes() : scope.taxonomyRoots();
        var balanced = PassageCandidateRanking.capture(text, roots, CANDIDATES_PER_ROOT,
                query -> {
                    var direct = requirement == null || query.equals(text)
                            ? selection.candidates(query, roots, CANDIDATES_PER_ROOT)
                            : selection.passageCandidates(query, roots, CANDIDATES_PER_ROOT, requirement.actor(),
                                    requirement.projectId(), requirement.requirementId(), model.semanticRevision());
                    return selection.forReview(direct, query, roots, CANDIDATES_PER_ROOT);
                }, selection::sourceReviewCandidates);
        var relationIndex = relationships.open(model, selection.snapshots(), admitted.projectRelations());
        var fragmentReview = usesFragments(scope, model) ? selection.prepareFragments(text, model) : null;
        var seeds = fragmentReview != null ? fragmentReview.augmentForFragments(balanced.ranking(),
                roots, CANDIDATES_PER_ROOT) : balanced.ranking();
        var ranking = relationIndex.expand(seeds, roots, CANDIDATES_PER_ROOT, text);
        var codes = CatalogueAnalysisPreview.Ranking.fairCandidates(ranking.nodes(), balanced.whole()).stream()
                .map(CatalogueAnalysisPreview.Node::code).toList();
        var admittedCodes = java.util.Set.copyOf(codes);
        var fragments = fragmentReview != null ? fragmentReview.architectureFragments(
                admittedCodes, ranking.relationships()) : java.util.List.<com.taxonomy.dto.ArchitectureFragmentMatch>of();
        String sourceHash = StableIdentityHash.sha256(text);
        String policy = fragments.stream().anyMatch(f -> com.taxonomy.dto.ProcurementWorkflowDesign.scope(sourceHash, f) != null)
                ? CandidateRetrievalPlan.DECISION_POLARITY_POLICY
                : fragments.isEmpty() ? CandidateRetrievalPlan.ADJACENT_TARGET_POLICY : CandidateRetrievalPlan.WORKFLOW_REVIEW_POLICY;
        var plan = new CandidateRetrievalPlan(policy, sourceHash,
                balanced.totalPassages(), survivingCodes(balanced.whole(), admittedCodes), balanced.queries().stream()
                .map(query -> new CandidateRetrievalPlan.Query(query.span(), query.ranking().method(),
                        survivingCodes(query.ranking(), admittedCodes), query.ranking().nodes().stream()
                                .map(CatalogueAnalysisPreview.Node::code).filter(admittedCodes::contains)
                                .filter(query.corroborated()::contains).distinct().toList())).toList(), selection.scopeNotes(admittedCodes), fragments);
        plan = reviewedSourceQuotes ? plan.withReviewedSourceQuotes(selection::sourceReviewCandidates)
                : plan.withSharedPassagePriority();
        if (scope.publicAdministrationRevision() != null)
            plan = plan.withAdministrativeSources(scope.publicAdministrationRevision(),
                    administrativeCatalogue.search(scope.publicAdministrationRevision(), text, workspace));
        var rejected = relationIndex.rejectedWithin(admittedCodes);
        if (fragmentReview != null && scope.includesRelations())
            plan = plan.withOrganizationBlocks(admitted.organizationBlocks().match(text, admittedCodes, rejected));
        return new CandidateCohort(revision, ranking.method(), codes, java.util.Set.of(), ranking.preparedFocus(), rejected, plan);
    }

    private static java.util.List<String> survivingCodes(CatalogueAnalysisPreview.Ranking ranking, java.util.Set<String> admitted) {
        return ranking.nodes().stream().filter(CatalogueAnalysisPreview.Node::architectureCandidate)
                .map(CatalogueAnalysisPreview.Node::code).filter(admitted::contains).distinct().toList();
    }
}
