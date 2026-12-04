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
    @Operation(summary = "Compare exact source passages and check retained analysis eligibility")
    public Comparison compare(@PathVariable Long projectId, @PathVariable Long requirementId, @RequestBody Request request) {
        return service.compare(projectId, requirementId, request, workspaces.resolveCurrentUsername(),
                workspaces.resolveUnambiguousContextForRead());
    }

    @PostMapping("/export")
    @Operation(summary = "Download the current complete version and evidence comparison")
    public ResponseEntity<Comparison> export(@PathVariable Long projectId, @PathVariable Long requirementId, @RequestBody Request request) {
        return ResponseEntity.ok().header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=version-comparison.json")
                .body(compare(projectId, requirementId, request));
    }

    @PostMapping("/select")
    @Operation(summary = "Recheck the reviewed context and select the original completed snapshot")
    public Comparison select(@PathVariable Long projectId, @PathVariable Long requirementId, @RequestBody Request request) {
        return service.select(projectId, requirementId, request, workspaces.resolveCurrentUsername(), workspaces.resolveCurrentContext());
    }
}
