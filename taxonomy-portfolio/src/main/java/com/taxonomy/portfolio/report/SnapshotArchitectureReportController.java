package com.taxonomy.portfolio.report;

import com.taxonomy.portfolio.service.PortfolioException;
import com.taxonomy.reporting.render.document.ArchitectureReportDocxRenderer;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import com.taxonomy.workspace.service.WorkspaceResolver;

import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

import java.util.Locale;

/** Reproducible architecture Word download from one saved analysis. */
@RestController
@Tag(name = "Snapshot architecture reports")
@RequestMapping("/api/projects/{projectId}/snapshots/{snapshotId}/architecture-report")
public class SnapshotArchitectureReportController {
    private final SnapshotWordReportService reports;
    private final ArchitectureReportDocxRenderer renderer;
    private final WorkspaceResolver resolver;

    public SnapshotArchitectureReportController(
            SnapshotWordReportService reports,
            ArchitectureReportDocxRenderer renderer,
            WorkspaceResolver resolver) {
        this.reports = reports;
        this.renderer = renderer;
        this.resolver = resolver;
    }

    public ResponseEntity<byte[]> export(Long projectId, String snapshotId, String language) {
        return export(projectId, snapshotId, language, com.taxonomy.export.FunctionalDesignSections.Profile.BRIEF);
    }

    @GetMapping("/docx")
    @Operation(summary = "Download a frozen architecture report as Word",
            description = "Loads the immutable project-analysis snapshot in the authenticated workspace and renders a DOCX attachment. Does not run another analysis. Optional language overrides the recorded analysis language; legacy snapshots use the current locale. Response headers identify the snapshot and graph, data and analysis fingerprints.")
    @ApiResponse(responseCode = "200", description = "Operation completed")
    public ResponseEntity<byte[]> export(
            @Parameter(description = "Project containing the scoped resource") @PathVariable Long projectId,
            @Parameter(description = "Immutable analysis snapshot identifier") @PathVariable String snapshotId,
            @Parameter(description = "Optional BCP-47 report language; otherwise the recorded analysis language, then current locale for legacy snapshots") @RequestParam(required = false) String language,
            @RequestParam(defaultValue = "BRIEF") com.taxonomy.export.FunctionalDesignSections.Profile profile) {
        Locale locale = com.taxonomy.reporting.render.decision.DecisionReportLanguage.optionalOverride(language);
        var source =
                reports.load(
                        projectId,
                        snapshotId,
                        resolver.resolveCurrentUsername(),
                        resolver.resolveCurrentContext(),
                        locale);
        if (source.architecture() == null) {
            throw PortfolioException.conflict("No architecture view is available for this snapshot's analysis scope.");
        }
        var evidence = source.architecture().evidence();
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .contentType(
                        MediaType.parseMediaType(
                                "application/vnd.openxmlformats-officedocument.wordprocessingml.document"))
                .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"" + source.label().fileName("taxonomy-architecture-report-v")
                                + evidence.requirementVersionNumber()
                                + ".docx\"")
                .header("X-Taxonomy-Snapshot-Id", evidence.snapshotId())
                .header("X-Taxonomy-Graph-SHA256", evidence.graphSha256())
                .header(
                        "X-Taxonomy-Data-SHA256",
                        source.decision().metadata().taxonomyDataFingerprintSha256())
                .header(
                        "X-Taxonomy-Analysis-SHA256",
                        source.decision().metadata().analysisSnapshotFingerprintSha256())
                .body(renderer.render(source.architecture(), profile));
    }
}
