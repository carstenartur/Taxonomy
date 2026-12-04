package com.taxonomy.portfolio.controller;

import com.taxonomy.portfolio.service.PortfolioVersionComparisonService;
import com.taxonomy.portfolio.service.PortfolioVersionComparisonService.Comparison;
import com.taxonomy.portfolio.service.PortfolioVersionComparisonService.Request;
import com.taxonomy.workspace.service.WorkspaceResolver;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/projects/{projectId}/requirements/{requirementId}/version-comparison")
public class RequirementVersionComparisonController {
    private final WorkspaceResolver workspaces;
    private final PortfolioVersionComparisonService service;

    public RequirementVersionComparisonController(WorkspaceResolver workspaces, PortfolioVersionComparisonService service) {
        this.workspaces = workspaces;
        this.service = service;
    }

    @PostMapping
    @Operation(summary = "Compare exact source passages and check retained analysis eligibility",
            description = "Compare explicit source and target versions within the caller’s authorized requirement and workspace. "
                    + "An optional source snapshot is checked against current analysis options and retained execution evidence. "
                    + "Does not run a model or change the selected snapshot.")
    public Comparison compare(@PathVariable Long projectId, @PathVariable Long requirementId, @RequestBody Request request) {
        return service.compare(projectId, requirementId, request, workspaces.resolveCurrentUsername(),
                workspaces.resolveUnambiguousContextForRead());
    }

    @PostMapping("/export")
    @Operation(summary = "Download the current complete version and evidence comparison",
            description = "Recompute the authorized version comparison for the supplied version IDs, optional source snapshot "
                    + "and current analysis options. Return the result as a JSON attachment without selecting a snapshot or running a model.")
    public ResponseEntity<Comparison> export(@PathVariable Long projectId, @PathVariable Long requirementId, @RequestBody Request request) {
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=version-comparison.json")
                .body(compare(projectId, requirementId, request));
    }

    @PostMapping("/select")
    @Operation(summary = "Recheck the reviewed context and select the original completed snapshot",
            description = "Within the caller’s writable workspace, require the reviewed requirement revision, current target version "
                    + "and original completed snapshot. Recheck eligibility under a transaction before and after updating the selected "
                    + "snapshot; reject stale or ineligible selections without committing the change. Does not run a model.")
    public Comparison select(@PathVariable Long projectId, @PathVariable Long requirementId, @RequestBody Request request) {
        return service.select(projectId, requirementId, request, workspaces.resolveCurrentUsername(), workspaces.resolveCurrentContext());
    }
}
