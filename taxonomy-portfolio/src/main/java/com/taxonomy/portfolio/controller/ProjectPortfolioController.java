package com.taxonomy.portfolio.controller;

import com.taxonomy.portfolio.dto.PortfolioDtos.AnalysisJobView;
import com.taxonomy.portfolio.dto.PortfolioDtos.AnalyzeProjectRequest;
import com.taxonomy.portfolio.dto.PortfolioDtos.CreateProjectRequest;
import com.taxonomy.portfolio.dto.PortfolioDtos.CreateRequirementRequest;
import com.taxonomy.portfolio.dto.PortfolioDtos.CreateRequirementVersionRequest;
import com.taxonomy.portfolio.dto.PortfolioDtos.ImportRequirementCandidate;
import com.taxonomy.portfolio.dto.PortfolioDtos.ImportRequirementsRequest;
import com.taxonomy.portfolio.dto.PortfolioDtos.ImportRequirementsResult;
import com.taxonomy.portfolio.dto.PortfolioDtos.ProjectView;
import com.taxonomy.portfolio.dto.PortfolioDtos.RequirementVersionView;
import com.taxonomy.portfolio.dto.PortfolioDtos.RequirementView;
import com.taxonomy.portfolio.dto.PortfolioDtos.UpdateProjectRequest;
import com.taxonomy.portfolio.dto.PortfolioDtos.UpdateRequirementRequest;
import com.taxonomy.portfolio.service.PortfolioException;
import com.taxonomy.portfolio.service.ProjectPortfolioService;
import com.taxonomy.portfolio.service.ProjectRequirementAnalysisService;
import com.taxonomy.portfolio.service.AnalysisExecutionPermission;
import com.taxonomy.workspace.service.WorkspaceContext;
import com.taxonomy.workspace.service.WorkspaceResolver;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Project and stable requirement identities with immutable text versions. */
@RestController
@RequestMapping("/api/projects")
@Tag(name = "Project Requirement Portfolio")
public class ProjectPortfolioController {

    private final ProjectPortfolioService projectService;
    private final ProjectRequirementAnalysisService analysisService;
    private final WorkspaceResolver workspaceResolver;
    private final int maximumImportRequirements;
    private final long maximumImportCharacters;
    private AnalysisExecutionPermission analysisExecutionPermission = actor -> true;

    @Autowired(required = false)
    void analysisExecutionPermission(AnalysisExecutionPermission permission) {
        this.analysisExecutionPermission = permission;
    }

    public ProjectPortfolioController(ProjectPortfolioService projectService,
                                      ProjectRequirementAnalysisService analysisService,
                                      WorkspaceResolver workspaceResolver,
                                      @Value("${taxonomy.portfolio.max-import-requirements:100}")
                                      int maximumImportRequirements,
                                      @Value("${taxonomy.portfolio.max-import-characters:500000}")
                                      long maximumImportCharacters) {
        this.projectService = projectService;
        this.analysisService = analysisService;
        this.workspaceResolver = workspaceResolver;
        this.maximumImportRequirements = Math.max(1, maximumImportRequirements);
        this.maximumImportCharacters = Math.max(1L, maximumImportCharacters);
    }

    @PostMapping
    @Operation(summary = "Create a project",
            description = "Creates a project owned/scoped according to the authenticated workspace context. Returns 201 and the project's Location; requirements and analyses are created separately.")
    public ResponseEntity<ProjectView> createProject(@RequestBody CreateProjectRequest request) {
        RequestScope scope = scope();
        ProjectView project = projectService.createProject(request, scope.username(), scope.context());
        return ResponseEntity.created(PortfolioResourceLocation.forPath("/api/projects/" + project.id())).body(project);
    }

    @GetMapping
    @Operation(summary = "List projects in the current workspace",
            description = "Lists projects visible to the authenticated user in the current workspace. Repository or workspace identifiers from another context do not expand the result.")
    public List<ProjectView> listProjects() {
        RequestScope scope = readScope();
        return projectService.listProjects(scope.username(), scope.context());
    }

    @GetMapping("/analysis-jobs/recent")
    @Operation(summary = "Resume my project analyses in the current workspace",
            description = "Lists the current user's active jobs and 20 most recently finished jobs across "
                    + "visible projects in this repository, workspace and branch. Reading never starts new work.")
    public List<AnalysisJobView> recentAnalysisJobs() {
        RequestScope scope = readScope();
        return analysisService.listRecentJobs(scope.username(), scope.context());
    }

    @GetMapping("/{projectId}")
    @Operation(summary = "Read one project",
            description = "Reads one project after validating visibility in the authenticated workspace. This read does not create a project or provision analysis work.")
    public ProjectView getProject(@PathVariable Long projectId) {
        RequestScope scope = readScope();
        return projectService.getProject(projectId, scope.username(), scope.context());
    }

    @PatchMapping("/{projectId}")
    @Operation(summary = "Update project metadata",
            description = "Updates the authorized project's metadata from the supplied request. This command does not change immutable requirement versions or analysis snapshots.")
    public ProjectView updateProject(@PathVariable Long projectId,
                                     @RequestBody UpdateProjectRequest request) {
        RequestScope scope = scope();
        return projectService.updateProject(projectId, request, scope.username(), scope.context());
    }

    @PostMapping("/{projectId}/requirements")
    @Operation(summary = "Create one project requirement and its initial immutable version",
            description = "Creates a requirement and its initial immutable text version in the authorized project. Returns 201 with a Location for the requirement; analysis is a separate action.")
    public ResponseEntity<RequirementView> createRequirement(
            @PathVariable Long projectId,
            @RequestBody CreateRequirementRequest request) {
        RequestScope scope = scope();
        RequirementView requirement = projectService.createRequirement(
                projectId, request, scope.username(), scope.context());
        return ResponseEntity.created(PortfolioResourceLocation.forPath(
                "/api/projects/" + projectId + "/requirements/" + requirement.id()))
                .body(requirement);
    }

    @PostMapping("/{projectId}/requirements/import")
    @Operation(summary = "Import candidates as separate requirements, optionally queue their analysis",
            description = "Imports a bounded list of reviewed candidates as separate project requirements. Optional analyzeAfterImport queues analysis of the imported IDs only; 201 confirms the import, not completion of the optional job.")
    public ResponseEntity<ImportRequirementsResult> importRequirements(
            @PathVariable Long projectId,
            @RequestBody ImportRequirementsRequest request) {
        validateImportRequest(request);
        String actor = workspaceResolver.resolveCurrentUsername();
        if (request.analyzeAfterImport() && !analysisExecutionPermission.mayExecute(actor)) {
            return ResponseEntity.status(403).build();
        }
        RequestScope scope = new RequestScope(actor, workspaceResolver.resolveCurrentContext());
        List<RequirementView> requirements = projectService.importRequirements(
                projectId, request.requirements(), scope.username(), scope.context());
        var job = request.analyzeAfterImport()
                ? analysisService.enqueueProject(
                        projectId,
                        new AnalyzeProjectRequest(
                                requirements.stream().map(RequirementView::id).toList(),
                                false,
                                request.provider(),
                                request.maxArchitectureNodes(),
                                request.idempotencyKey(), request.analysisLanguage()),
                        scope.username(),
                        scope.context())
                : null;
        return ResponseEntity.status(201).body(new ImportRequirementsResult(requirements, job));
    }

    @GetMapping("/{projectId}/requirements")
    @Operation(summary = "List project requirements",
            description = "Lists requirements belonging to the authorized project in the current workspace. Returns recorded requirement state without starting analysis.")
    public List<RequirementView> listRequirements(@PathVariable Long projectId) {
        RequestScope scope = readScope();
        return projectService.listRequirements(projectId, scope.username(), scope.context());
    }

    @GetMapping("/{projectId}/requirements/{requirementId}")
    @Operation(summary = "Read one project requirement",
            description = "Reads the specified requirement only within its authorized project and workspace, including the current recorded version information. Does not recalculate analysis results.")
    public RequirementView getRequirement(@PathVariable Long projectId,
                                          @PathVariable Long requirementId) {
        RequestScope scope = readScope();
        return projectService.getRequirement(
                projectId, requirementId, scope.username(), scope.context());
    }

    @PatchMapping("/{projectId}/requirements/{requirementId}")
    @Operation(summary = "Update requirement metadata without rewriting historical text",
            description = "Updates requirement metadata within the authorized project. Text history remains immutable; use the version-creation operation to change the requirement text.")
    public RequirementView updateRequirement(@PathVariable Long projectId,
                                             @PathVariable Long requirementId,
                                             @RequestBody UpdateRequirementRequest request) {
        RequestScope scope = scope();
        return projectService.updateRequirement(
                projectId, requirementId, request, scope.username(), scope.context());
    }

    @PostMapping("/{projectId}/requirements/{requirementId}/versions")
    @Operation(summary = "Create or select an immutable requirement text version",
            description = "Creates or selects the immutable version for the supplied requirement text and records it as the current version. Returns 201 and a version Location without rewriting older text or rerunning saved analyses.")
    public ResponseEntity<RequirementVersionView> addRequirementVersion(
            @PathVariable Long projectId,
            @PathVariable Long requirementId,
            @RequestBody CreateRequirementVersionRequest request) {
        RequestScope scope = scope();
        RequirementVersionView version = projectService.addRequirementVersion(
                projectId, requirementId, request, scope.username(), scope.context());
        return ResponseEntity.created(PortfolioResourceLocation.forPath(
                "/api/projects/" + projectId + "/requirements/" + requirementId
                        + "/versions/" + version.id()))
                .body(version);
    }

    @GetMapping("/{projectId}/requirements/{requirementId}/versions")
    @Operation(summary = "List immutable requirement versions",
            description = "Lists the retained immutable text versions of this requirement after authorizing its project and workspace. Reading history does not select a new active version.")
    public List<RequirementVersionView> listRequirementVersions(
            @PathVariable Long projectId,
            @PathVariable Long requirementId) {
        RequestScope scope = readScope();
        return projectService.listRequirementVersions(
                projectId, requirementId, scope.username(), scope.context());
    }

    private void validateImportRequest(ImportRequirementsRequest request) {
        if (request == null || request.requirements() == null || request.requirements().isEmpty()) {
            throw PortfolioException.validation("At least one requirement candidate is required");
        }
        if (request.requirements().size() > maximumImportRequirements) {
            throw PortfolioException.validation(
                    "Import contains " + request.requirements().size()
                            + " candidates; maximum is " + maximumImportRequirements);
        }

        long characters = 0L;
        for (ImportRequirementCandidate candidate : request.requirements()) {
            if (candidate == null) continue;
            characters += length(candidate.text());
            if (candidate.source() != null) {
                characters += length(candidate.source().originalText());
            }
            if (characters > maximumImportCharacters) {
                throw PortfolioException.validation(
                        "Import text payload exceeds " + maximumImportCharacters + " characters");
            }
        }
    }

    private static int length(String value) {
        return value != null ? value.length() : 0;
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
