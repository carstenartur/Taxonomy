package com.taxonomy.portfolio.controller;

import com.taxonomy.portfolio.service.PortfolioPassageDutyReview;
import com.taxonomy.portfolio.service.PortfolioVersionComparisonService;
import com.taxonomy.workspace.service.WorkspaceResolver;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/projects/{projectId}/requirements/{requirementId}/version-comparison")
public class RequirementDutyReviewController {
    private final WorkspaceResolver workspaces;
    private final PortfolioPassageDutyReview reviews;

    public RequirementDutyReviewController(WorkspaceResolver workspaces, PortfolioPassageDutyReview reviews) {
        this.workspaces = workspaces;
        this.reviews = reviews;
    }

    @PostMapping("/duties")
    @Operation(summary = "Review the impact of edits on duty candidates",
            description = "Run a bounded local semantic comparison for explicitly selected source and target versions. "
                    + "Shows reused and freshly evaluated target passages, related changed passages and historical duty witnesses "
                    + "that require review. The response binds to both source hashes and records the local inference identity.")
    public PortfolioPassageDutyReview.Result duties(@PathVariable Long projectId, @PathVariable Long requirementId,
            @RequestBody PortfolioVersionComparisonService.Request request) {
        return reviews.review(projectId, requirementId, request, workspaces.resolveCurrentUsername(),
                workspaces.resolveUnambiguousContextForRead());
    }
}
