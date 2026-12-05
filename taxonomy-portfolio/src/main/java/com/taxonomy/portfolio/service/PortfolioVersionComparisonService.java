package com.taxonomy.portfolio.service;

import com.taxonomy.analysis.recovery.AnalysisContinuationService;
import com.taxonomy.analysis.service.AnalysisLanguageContext;
import com.taxonomy.analysis.usecase.AnalysisAdmissionModelPort;
import com.taxonomy.analysis.usecase.AnalysisRequestModelAdmission;
import com.taxonomy.dto.*;
import com.taxonomy.portfolio.dto.PortfolioDtos.AnalysisModelSelection;
import com.taxonomy.portfolio.dto.PortfolioDtos.SnapshotDetail;
import com.taxonomy.portfolio.model.PortfolioTypes.AnalysisStatus;
import com.taxonomy.portfolio.model.ProjectRequirementVersion;
import com.taxonomy.portfolio.repository.ProjectRequirementVersionRepository;
import com.taxonomy.portfolio.repository.RequirementAnalysisJobItemRepository;
import com.taxonomy.workspace.service.WorkspaceAccessService;
import com.taxonomy.workspace.service.WorkspaceContext;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PortfolioVersionComparisonService {
    public record Request(Long sourceVersionId, String snapshotId, Long targetVersionId,
                          AnalysisModelSelection model, Boolean candidateReview, Long expectedRequirementRevision,
                          AnalysisLanguage analysisLanguage) {
        public Request(Long sourceVersionId, String snapshotId, Long targetVersionId, AnalysisModelSelection model,
                Boolean candidateReview, Long expectedRequirementRevision) {
            this(sourceVersionId, snapshotId, targetVersionId, model, candidateReview, expectedRequirementRevision, null);
        }
    }
    public record Comparison(Long projectId, Long requirementId, Long sourceVersionId, String sourceSha256,
            Long targetVersionId, String targetSha256, String snapshotId, long requirementRevision,
            Instant comparedAt, String decision, VersionPassageComparison passages) { }

    private final ProjectPortfolioService projects;
    private final ProjectRequirementVersionRepository versions;
    private final PortfolioAnalysisPersistenceService persistence;
    private final RequirementAnalysisJobItemRepository items;
    private final AnalysisAdmissionModelPort models;
    private final AnalysisContinuationService continuations;
    private final PortfolioDecisionBasis decisions;
    private final CopilotResultPersistenceService selection;
    private final WorkspaceAccessService workspaces;

    public PortfolioVersionComparisonService(ProjectPortfolioService projects, ProjectRequirementVersionRepository versions,
            PortfolioAnalysisPersistenceService persistence, RequirementAnalysisJobItemRepository items,
            java.util.Optional<AnalysisAdmissionModelPort> models,
            AnalysisContinuationService continuations, PortfolioDecisionBasis decisions, CopilotResultPersistenceService selection,
            WorkspaceAccessService workspaces) {
        this.projects = projects;
        this.versions = versions;
        this.persistence = persistence;
        this.items = items;
        this.models = models.orElse(null);
        this.continuations = continuations;
        this.decisions = decisions;
        this.selection = selection;
        this.workspaces = workspaces;
    }

    /** The normal provider admission may lock a project binding even during this provider-free comparison. */
    @Transactional
    public Comparison compare(Long projectId, Long requirementId, Request request, String actor, WorkspaceContext scope) {
        return evaluate(projectId, requirementId, request, actor, scope, false);
    }

    record DutyInput(String scopeKey, long revision, String source, String target, AnalysisModelBinding model,
                     RequirementEvidenceRegister originalEvidence) {}

    /** Freeze authorized source data before inference and verify again before returning the review. */
    @Transactional(readOnly = true)
    public DutyInput dutyInput(Long projectId, Long requirementId, Request request, String actor, WorkspaceContext scope) {
        if (scope == null || actor == null || !actor.equals(scope.username()) || scope.workspaceId() != null
                && !workspaces.canReadWorkspaceMetadata(scope.workspaceId(), actor))
            throw PortfolioException.notFound("Analysis workspace not found");
        if (request == null || request.sourceVersionId() == null || request.targetVersionId() == null)
            throw PortfolioException.validation("Explicit source and target versions are required");
        var requirement = projects.requireRequirement(projectId, requirementId, actor, scope);
        if (!Objects.equals(request.expectedRequirementRevision(), requirement.getRowVersion()))
            throw PortfolioException.conflict("REQUIREMENT_CHANGED");
        var source = version(requirementId, request.sourceVersionId(), requirement.getScopeKey());
        var target = version(requirementId, request.targetVersionId(), requirement.getScopeKey());
        var snapshot = request.snapshotId() == null ? null : persistence.getSnapshot(projectId, request.snapshotId(), actor, scope);
        if (snapshot != null && (!requirementId.equals(snapshot.summary().requirementId())
                || !source.getId().equals(snapshot.summary().requirementVersionId())))
            throw PortfolioException.notFound("Analysis snapshot not found for the selected source version");
        var evidence = snapshot == null || snapshot.analysis() == null ? null : snapshot.analysis().getRequirementEvidence();
        if (evidence != null) evidence.requireSource(source.getText());
        var choice = request.model();
        var model = AnalysisRequestModelAdmission.capture(models, scope, choice == null ? null : choice.expectedCommit(),
                choice == null ? null : choice.expectedSemanticRevision(), AnalysisScope.orDefault(choice == null ? null : choice.scope()));
        if (model != null) com.taxonomy.analysis.usecase.AdmittedCatalogue.requireWorkspace(model, scope);
        return new DutyInput(requirement.getScopeKey(), requirement.getRowVersion(), source.getText(), target.getText(), model, evidence);
    }

    @Transactional
    public Comparison select(Long projectId, Long requirementId, Request request, String actor, WorkspaceContext scope) {
        // This physical fence clears stale managed entities and prevents concurrent branch or lifecycle
        // changes until the selection commits. Ownership is checked again by the ordinary admission path.
        if (scope == null || scope.workspaceId() == null || !Objects.equals(scope.username(), actor)
                || !workspaces.lockSelectedBranch(scope))
            throw PortfolioException.notFound("Analysis workspace not found");
        var checked = evaluate(projectId, requirementId, request, actor, scope, true);
        if (!"REUSABLE".equals(checked.decision())) throw PortfolioException.conflict(checked.decision());
        selection.selectCurrentSnapshot(projectId, requirementId, checked.snapshotId(), actor, scope);
        // The project/version lock fences portfolio writes. Re-read independent mutable authorities after
        // changing the pointer; a stale selection rolls back with this transaction.
        var after = evaluate(projectId, requirementId, request, actor, scope, true);
        if (!"REUSABLE".equals(after.decision())) throw PortfolioException.conflict(after.decision());
        return after;
    }

    private Comparison evaluate(Long projectId, Long requirementId, Request request, String actor, WorkspaceContext scope,
            boolean selecting) {
        if (request == null || request.sourceVersionId() == null || request.targetVersionId() == null)
            throw PortfolioException.validation("Explicit source and target version IDs are required");
        var requirement = selecting ? projects.requireRequirementForUpdate(projectId, requirementId, actor, scope)
                : projects.requireRequirement(projectId, requirementId, actor, scope);
        if (selecting && (request.expectedRequirementRevision() == null
                || !Objects.equals(request.expectedRequirementRevision(), requirement.getRowVersion())
                && !Objects.equals(request.snapshotId(), requirement.getCurrentAnalysisSnapshotId())))
            throw PortfolioException.conflict("REQUIREMENT_CHANGED");
        var source = version(requirementId, request.sourceVersionId(), requirement.getScopeKey());
        var target = version(requirementId, request.targetVersionId(), requirement.getScopeKey());
        var snapshot = request.snapshotId() == null ? null : persistence.getSnapshot(projectId, request.snapshotId(), actor, scope);
        if (snapshot != null && (!requirementId.equals(snapshot.summary().requirementId())
                || !source.getId().equals(snapshot.summary().requirementVersionId())))
            throw PortfolioException.notFound("Analysis snapshot not found for the selected source version");
        var register = snapshot == null || snapshot.analysis() == null ? null : snapshot.analysis().getRequirementEvidence();
        var delta = VersionPassageComparison.compare(source.getText(), target.getText(), register);
        String problem;
        if (!source.getText().equals(target.getText())) problem = "WHOLE_SOURCE_CHANGED";
        else if (snapshot == null) problem = "NO_SOURCE_SNAPSHOT";
        else if (!target.getId().equals(requirement.getCurrentVersionId())) problem = "TARGET_NOT_CURRENT";
        else if (register == null || !source.getId().equals(target.getId())) problem = "CONTEXT_UNRECORDED";
        else problem = snapshotProblem(projectId, requirementId, target, request, snapshot, actor, scope);
        return new Comparison(projectId, requirementId, source.getId(), source.getContentHash(), target.getId(),
                target.getContentHash(), request.snapshotId(), requirement.getRowVersion(), Instant.now(),
                problem == null ? "REUSABLE" : problem, delta);
    }

    private ProjectRequirementVersion version(Long requirement, Long id, String scope) {
        return versions.findByIdAndRequirementIdAndScopeKey(id, requirement, scope)
                .orElseThrow(() -> PortfolioException.notFound("Requirement version not found"));
    }

    private String snapshotProblem(Long projectId, Long requirementId, ProjectRequirementVersion target, Request request,
            SnapshotDetail snapshot, String actor, WorkspaceContext scope) {
        var result = snapshot.analysis();
        var recovery = result.getRecovery();
        var summary = snapshot.summary();
        if (summary.status() != AnalysisStatus.SUCCESS || !"SUCCESS".equals(result.getStatus())
                || result.getAnalysisCoverage() == null || result.getAnalysisCoverage().hasOpenEvaluations()) return "SOURCE_INCOMPLETE";
        var relation = result.getRelationSearchReport();
        if (relation != null && (!relation.stopReason().isBlank() || !relation.result().unfinished().isEmpty())) return "SOURCE_INCOMPLETE";
        if (recovery == null || scope.workspaceId() == null) return "CONTEXT_UNRECORDED";
        var item = items.findByJobIdAndProjectIdAndScopeKeyAndRequirementId(summary.jobId(), projectId,
                target.getScopeKey(), requirementId).orElse(null);
        if (item == null || item.getStatus() != AnalysisStatus.SUCCESS || !summary.id().equals(item.getSnapshotId())
                || !target.getId().equals(item.getRequirementVersionId())
                || !ProjectAnalysisContinuationService.journalId(target.getScopeKey(), summary.jobId(), item.getId(),
                        target.getId(), item.getAttempt()).equals(recovery.id())) return "CONTEXT_UNRECORDED";

        var invocation = persistence.currentProvider(projectId, List.of(new ProjectProviderBinding.Target(requirementId, target.getId())),
                null, actor, scope);
        if (invocation == null || !Objects.equals(invocation.id(), summary.provider())) return "PROVIDER_CHANGED";
        var selected = request.model();
        var requestedScope = AnalysisScope.orDefault(selected == null ? null : selected.scope());
        var model = AnalysisRequestModelAdmission.capture(models, scope, selected == null ? null : selected.expectedCommit(),
                selected == null ? null : selected.expectedSemanticRevision(), requestedScope);
        if (model == null || model.state() != AnalysisModelBinding.State.RESOLVED || model.semanticRevision() == null
                || model.commit() == null || model.modelSha256() == null
                || model.analysisCatalogueRevision() == null || model.catalogueDefinitionVersion() == null) return "CONTEXT_UNRECORDED";
        if (!model.equals(result.getModelBinding())) return "PROJECT_MODEL_CHANGED";
        var current = new AnalysisRequest();
        current.setBusinessText(target.getText());
        current.setProvider(invocation.id());
        current.setModelBinding(model);
        current.setAnalysisScope(requestedScope);
        current.setMaxArchitectureNodes(25);
        current.setIncludeArchitectureView(true);
        current.setAnalysisLanguage(AnalysisLanguageContext.resolveCurrentRequest(request.analysisLanguage()));
        current.setAnalysisReasonLength(persistence.currentReasonLength());
        boolean candidate = Boolean.TRUE.equals(request.candidateReview());
        if (candidate != result.hasCandidateReview()) return "CANDIDATES_CHANGED";
        // Semantic candidate retrieval may build an index or embed the query even during preview.
        if (candidate) return "CANDIDATE_BASIS_UNVERIFIED";
        return continuations.portfolioReuseProblem(result, current, new AnalysisContinuationService.PortfolioAdmission(
                null, invocation.id(), invocation.binding(), decisions.capture(target, invocation.id(), scope)), actor, scope);
    }
}
