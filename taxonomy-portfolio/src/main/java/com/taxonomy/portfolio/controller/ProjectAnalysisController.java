package com.taxonomy.portfolio.controller;

import com.taxonomy.dto.AnalysisModelBinding;
import com.taxonomy.portfolio.dto.PortfolioDtos.AnalysisJobView;
import com.taxonomy.portfolio.dto.PortfolioDtos.AnalysisContinuationView;
import com.taxonomy.portfolio.dto.PortfolioDtos.AnalyzeProjectRequest;
import com.taxonomy.portfolio.dto.PortfolioDtos.ContinueAnalysisRequest;
import com.taxonomy.portfolio.dto.PortfolioDtos.RecoverAnalysisRequest;
import com.taxonomy.portfolio.dto.PortfolioDtos.AnalysisJournalRecoveryView;
import com.taxonomy.portfolio.dto.PortfolioDtos.ElementMappingView;
import com.taxonomy.portfolio.dto.PortfolioDtos.RelationMappingView;
import com.taxonomy.portfolio.dto.PortfolioDtos.ReviewElementMappingRequest;
import com.taxonomy.portfolio.dto.PortfolioDtos.ReviewRelationMappingRequest;
import com.taxonomy.portfolio.dto.PortfolioDtos.SnapshotDetail;
import com.taxonomy.portfolio.dto.PortfolioDtos.SnapshotDiff;
import com.taxonomy.portfolio.dto.PortfolioDtos.SnapshotSummary;
import com.taxonomy.portfolio.service.PortfolioAnalysisPersistenceService;
import com.taxonomy.portfolio.service.ProjectRequirementAnalysisService;
import com.taxonomy.workspace.service.WorkspaceContext;
import com.taxonomy.workspace.service.WorkspaceResolver;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;

/** Requirement-separated analysis jobs and immutable snapshot history. */
@RestController
@RequestMapping("/api/projects/{projectId}")
@Tag(name = "Project Requirement Analysis")
public class ProjectAnalysisController {

    private final ProjectRequirementAnalysisService analysisService;
    private final PortfolioAnalysisPersistenceService persistenceService;
    private final WorkspaceResolver workspaceResolver;

    public ProjectAnalysisController(ProjectRequirementAnalysisService analysisService,
                                     PortfolioAnalysisPersistenceService persistenceService,
                                     WorkspaceResolver workspaceResolver) {
        this.analysisService = analysisService;
        this.persistenceService = persistenceService;
        this.workspaceResolver = workspaceResolver;
    }

    @PostMapping("/analyses")
    @Operation(summary = "Queue independent analyses for selected or all requirements",
            description = "Queues analysis for the selected requirements of an authorized project, using the requested provider, analysis options and idempotency key. Returns 202 with job information; unselected requirements are not implicitly completed.")
    public ResponseEntity<AnalysisJobView> analyzeProject(@PathVariable Long projectId,
                                                          @RequestBody AnalyzeProjectRequest request) {
        RequestScope scope = scope();
        AnalysisJobView job = analysisService.enqueueProject(
                projectId, request, scope.username(), scope.context());
        return accepted(projectId, job);
    }

    @PostMapping("/requirements/{requirementId}/analyses")
    @Operation(summary = "Queue one requirement analysis and immutable snapshot",
            description = "Queues analysis of this single authorized requirement with the supplied provider and options. The requirement path determines the queued item; the 202 response acknowledges a job, not a completed snapshot.")
    public ResponseEntity<AnalysisJobView> analyzeRequirement(
            @PathVariable Long projectId,
            @PathVariable Long requirementId,
            @RequestBody(required = false) AnalyzeProjectRequest request) {
        RequestScope scope = scope();
        AnalyzeProjectRequest effective = request != null
                ? request : new AnalyzeProjectRequest(List.of(requirementId), false, null, null, null);
        if (effective.requirementVersionId() != null || effective.model() != null || effective.candidateReview()) {
            var pinned = new AnalyzeProjectRequest(List.of(requirementId), false, effective.provider(),
                    effective.maxArchitectureNodes(), effective.idempotencyKey(), effective.analysisLanguage(),
                    effective.requirementVersionId(), effective.model(), effective.candidateReview());
            return accepted(projectId, analysisService.enqueueProject(projectId, pinned, scope.username(), scope.context()));
        }
        AnalysisJobView job = effective.analysisLanguage() != null
                ? analysisService.enqueueRequirement(projectId, requirementId, effective.provider(),
                        effective.maxArchitectureNodes(), effective.idempotencyKey(), scope.username(), scope.context(),
                        effective.analysisLanguage())
                : analysisService.enqueueRequirement(
                projectId,
                requirementId,
                effective.provider(),
                effective.maxArchitectureNodes(),
                effective.idempotencyKey(),
                scope.username(),
                scope.context());
        return accepted(projectId, job);
    }

    @GetMapping("/analysis-jobs/{jobId}/model")
    @Operation(summary = "Read the model recorded for an analysis job",
            description = "Returns the architecture revision, catalogue generation, profile and search scope recorded "
                    + "when the authorized project job was accepted.")
    @ApiResponse(responseCode = "200", description = "Model recorded when the job was accepted",
            content = @Content(mediaType = "application/json", schema = @Schema(implementation = AnalysisModelBinding.class)))
    @ApiResponse(responseCode = "204", description = "The job has no recorded model", content = @Content)
    @ApiResponse(responseCode = "404", description = "The job is unavailable in the selected project and workspace")
    public ResponseEntity<AnalysisModelBinding> admittedModel(
            @Parameter(description = "Project containing the analysis job") @PathVariable Long projectId,
            @Parameter(description = "Identifier returned when the analysis was queued") @PathVariable String jobId) {
        RequestScope scope = readScope();
        var model = persistenceService.admittedModel(jobId, projectId, scope.username(), scope.context());
        return model == null ? ResponseEntity.noContent().build() : ResponseEntity.ok(model);
    }

    @GetMapping("/analysis-jobs")
    @Operation(summary = "List project analysis jobs",
            description = "Lists retained analysis jobs and their item states for the authorized project and workspace. Reading the queue does not enqueue or retry work.")
    public List<AnalysisJobView> listJobs(@PathVariable Long projectId) {
        RequestScope scope = readScope();
        return analysisService.listJobs(projectId, scope.username(), scope.context());
    }

    @GetMapping("/analysis-jobs/{jobId}")
    @Operation(summary = "Read analysis job and item status",
            description = "Reads one authorized project's analysis job with its queued, running and terminal item states. A successful HTTP read is not a statement that the job itself succeeded.")
    public AnalysisJobView getJob(@PathVariable Long projectId,
                                  @PathVariable String jobId) {
        RequestScope scope = readScope();
        return analysisService.getJob(jobId, projectId, scope.username(), scope.context());
    }

    @PostMapping("/analysis-jobs/{jobId}/retry-failed")
    @Operation(summary = "Queue failed or expired requirement analyses for retry",
            description = "Queues a retry for eligible failed or expired items of the specified authorized job. Already successful items are retained rather than rerun merely because another item failed.")
    public ResponseEntity<AnalysisJobView> retryFailed(@PathVariable Long projectId,
                                                       @PathVariable String jobId) {
        RequestScope scope = scope();
        AnalysisJobView job = analysisService.enqueueRetryFailed(
                jobId, projectId, scope.username(), scope.context());
        return accepted(projectId, job);
    }

    @GetMapping("/analysis-jobs/{jobId}/items/{itemId}/continuation")
    @Operation(summary = "Read whether a saved partial item can continue within another budget",
            description = "Reads exact-tenant snapshot and continuation revisions without making provider calls. An execution-budget stop in an unchanged, owned local workspace can continue independent remaining work while retaining accepted clarification questions. Failed or unassessed evidence, cancellation and unsupported cluster execution remain ineligible.")
    public AnalysisContinuationView getContinuation(@PathVariable Long projectId,
            @PathVariable String jobId, @PathVariable Long itemId) {
        RequestScope scope = readScope();
        return analysisService.getContinuation(jobId, projectId, itemId, scope.username(), scope.context());
    }

    @PostMapping("/analysis-jobs/{jobId}/items/{itemId}/continue")
    @Operation(summary = "Continue one budget-stopped requirement analysis",
            description = "Requires the reviewed snapshotId and continuationVersion. Queues one further bounded cycle for that exact immutable requirement version and retained question journal. Successful provider answers are replayed; the normal per-cycle budget is unchanged and no additional verification pass is created.")
    public ResponseEntity<AnalysisJobView> continueAnalysis(@PathVariable Long projectId,
            @PathVariable String jobId, @PathVariable Long itemId,
            @RequestBody ContinueAnalysisRequest request) {
        RequestScope scope = scope();
        return accepted(projectId, analysisService.enqueueContinuation(jobId, projectId, itemId,
                request, scope.username(), scope.context()));
    }

    @GetMapping("/analysis-jobs/{jobId}/items/{itemId}/recovery")
    @Operation(summary = "Check journal recovery after an interrupted worker or a memory-stopped snapshot",
            description = "Checks the exact item and its original question journal. A live journal claim is never taken over. Returns the current revision and explicit question decisions without making provider calls; elapsed claims receive the normal uncertain-outcome bookkeeping.")
    public AnalysisJournalRecoveryView getRecovery(@PathVariable Long projectId,
            @PathVariable String jobId, @PathVariable Long itemId) {
        RequestScope scope = readScope();
        return analysisService.getRecovery(jobId, projectId, itemId, scope.username(), scope.context());
    }

    @PostMapping("/analysis-jobs/{jobId}/items/{itemId}/recover")
    @Operation(summary = "Queue an explicit recovery decision for retained analysis questions",
            description = "Requires the original item attempt, immutable requirement version, journal identity and reviewed journal revision. CONTINUE, RETRY or SKIP preserves accepted answers; uncertain provider attempts require an explicit question selection. A new portfolio attempt and journal claim are acquired atomically on the worker before any provider call. Model, provider and source text cannot be replaced by this request.")
    public ResponseEntity<AnalysisJobView> recoverAnalysis(@PathVariable Long projectId,
            @PathVariable String jobId, @PathVariable Long itemId, @RequestBody RecoverAnalysisRequest request) {
        RequestScope scope = scope();
        return accepted(projectId, analysisService.enqueueRecovery(jobId, projectId, itemId,
                request, scope.username(), scope.context()));
    }

    @GetMapping("/requirements/{requirementId}/snapshots")
    @Operation(summary = "List immutable analysis snapshots for a requirement",
            description = "Lists immutable analysis snapshots for the authorized project requirement. Snapshots retain the requirement version and source context of their original run.")
    public List<SnapshotSummary> listSnapshots(@PathVariable Long projectId,
                                               @PathVariable Long requirementId) {
        RequestScope scope = readScope();
        return analysisService.listSnapshots(
                projectId, requirementId, scope.username(), scope.context());
    }

    @GetMapping("/snapshots/{snapshotId}")
    @Operation(summary = "Replay one immutable analysis snapshot",
            description = "Reads one saved analysis snapshot after checking project, requirement and workspace access. Returns recorded evidence rather than recalculating against the current requirement or architecture.")
    public SnapshotDetail getSnapshot(@PathVariable Long projectId,
                                      @PathVariable String snapshotId) {
        RequestScope scope = readScope();
        return analysisService.getSnapshot(projectId, snapshotId, scope.username(), scope.context());
    }

    @GetMapping("/snapshots/diff")
    @Operation(summary = "Compare two analysis snapshots semantically",
            description = "Compares the two specified saved snapshots of an authorized requirement and reports their recorded differences. This does not run analysis, change either snapshot or adopt mappings.")
    public SnapshotDiff diffSnapshots(@PathVariable Long projectId,
                                      @RequestParam String older,
                                      @RequestParam String newer) {
        RequestScope scope = readScope();
        return analysisService.diffSnapshots(
                projectId, older, newer, scope.username(), scope.context());
    }

    @PatchMapping("/analysis-mappings/elements/{mappingId}")
    @Operation(summary = "Review a requirement-to-taxonomy mapping and classify the action",
            description = "Records a human review/classification of one element mapping belonging to the selected saved snapshot. The snapshot's original analysis evidence is preserved and the action is scoped to this mapping.")
    public ElementMappingView reviewElementMapping(
            @PathVariable Long projectId,
            @PathVariable Long mappingId,
            @RequestBody ReviewElementMappingRequest request) {
        RequestScope scope = scope();
        return persistenceService.reviewElementMapping(
                projectId, mappingId, request, scope.username(), scope.context());
    }

    @PatchMapping("/analysis-mappings/relations/{mappingId}")
    @Operation(summary = "Review a requirement-derived architecture relation",
            description = "Records a human review/classification of a relation mapping from the specified saved snapshot. This review does not by itself create an unrelated globally accepted catalogue relation.")
    public RelationMappingView reviewRelationMapping(
            @PathVariable Long projectId,
            @PathVariable Long mappingId,
            @RequestBody ReviewRelationMappingRequest request) {
        RequestScope scope = scope();
        return persistenceService.reviewRelationMapping(
                projectId, mappingId, request, scope.username(), scope.context());
    }

    private static ResponseEntity<AnalysisJobView> accepted(Long projectId, AnalysisJobView job) {
        URI location = PortfolioResourceLocation.forPath(
                "/api/projects/" + projectId + "/analysis-jobs/" + job.id());
        return ResponseEntity.accepted().location(location).body(job);
    }

    private RequestScope readScope() {
        return new RequestScope(workspaceResolver.resolveCurrentUsername(), workspaceResolver.resolveUnambiguousContextForRead());
    }

    private RequestScope scope() {
        return new RequestScope(
                workspaceResolver.resolveCurrentUsername(),
                workspaceResolver.resolveCurrentContext());
    }

    private record RequestScope(String username, WorkspaceContext context) {
    }
}
