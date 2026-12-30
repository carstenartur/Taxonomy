package com.taxonomy.portfolio.workbench;

import com.taxonomy.portfolio.dto.PortfolioDtos.RequirementView;
import com.taxonomy.dto.DocumentLanguage;
import com.taxonomy.editor.ArchitectureWorkspaceRedirect;
import com.taxonomy.model.WorkspaceOverlayScope;
import com.taxonomy.portfolio.service.PortfolioException;
import com.taxonomy.portfolio.service.ProjectPortfolioService;
import com.taxonomy.portfolio.workbench.ArchitectureSnapshotExportService.Artifact;
import com.taxonomy.portfolio.workbench.ArchitectureWorkbenchDtos.Projection;
import com.taxonomy.workspace.service.WorkspaceContext;
import com.taxonomy.workspace.service.WorkspaceResolver;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.beans.factory.annotation.Qualifier;
import com.taxonomy.extension.api.report.ReportRenderContext;
import com.taxonomy.extension.api.report.ReportRendererExtension;
import com.taxonomy.reporting.api.document.ArchitectureInventory;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.util.MultiValueMap;
import org.springframework.util.LinkedMultiValueMap;

import java.nio.charset.StandardCharsets;

/** Page and API adapter for the read-only architecture workbench. */
@Controller
@Tag(name = "Architecture Workbench")
public class ArchitectureWorkbenchController {

    private static final MediaType SVG =
            MediaType.parseMediaType("image/svg+xml");
    private static final String SNAPSHOT_HEADER =
            "X-Taxonomy-Snapshot-Id";
    private static final String SNAPSHOT_STATUS_HEADER =
            "X-Taxonomy-Snapshot-Status";
    private static final String WORKSPACE_HEADER =
            "X-Taxonomy-Workspace-Id";
    private static final String BRANCH_HEADER =
            "X-Taxonomy-Branch";
    private static final String COMMIT_HEADER =
            "X-Taxonomy-Commit-Sha";
    private static final String EXPORT_PROFILE_HEADER =
            "X-Taxonomy-Exporter-Profile";
    private static final String CANONICAL_GRAPH_HEADER =
            "X-Taxonomy-Canonical-Graph-Sha256";
    private static final String ARTIFACT_HEADER =
            "X-Taxonomy-Artifact-Sha256";

    private final ArchitectureWorkbenchService service;
    private final ArchitectureSnapshotExportService snapshotExportService;
    private final ProjectPortfolioService projectService;
    private final WorkspaceResolver workspaceResolver;
    private final ReportRendererExtension csvRenderer;
    private final ReportRendererExtension excelRenderer;

    public ArchitectureWorkbenchController(
            ArchitectureWorkbenchService service,
            ArchitectureSnapshotExportService snapshotExportService,
            ProjectPortfolioService projectService,
            WorkspaceResolver workspaceResolver,
            @Qualifier("architectureCsv") ReportRendererExtension csvRenderer,
            @Qualifier("architectureExcel") ReportRendererExtension excelRenderer) {
        this.service = service;
        this.snapshotExportService = snapshotExportService;
        this.projectService = projectService;
        this.workspaceResolver = workspaceResolver;
        this.csvRenderer = csvRenderer;
        this.excelRenderer = excelRenderer;
    }

    @GetMapping("/architecture/workbench")
    public String workbenchPage(@RequestParam MultiValueMap<String,String> coordinates) {
        return ArchitectureWorkspaceRedirect.snapshot(coordinates);
    }

    public String workbenchPage(Long projectId, String snapshotId, Model model) {
        var coordinates = new LinkedMultiValueMap<String,String>();
        if (projectId != null) coordinates.set("projectId",projectId.toString());
        if (snapshotId != null) coordinates.set("snapshotId",snapshotId);
        return workbenchPage(coordinates);
    }

    @GetMapping("/projects/{projectId}/requirements/{requirementId}/architecture")
    public String currentRequirementArchitecture(
            @PathVariable Long projectId,
            @PathVariable Long requirementId,
            @RequestParam MultiValueMap<String,String> requestedCoordinates) {
        RequestScope scope = scope();
        RequirementView requirement = projectService.getRequirement(
                projectId,
                requirementId,
                scope.username(),
                scope.context());
        String snapshotId = requirement.currentAnalysisSnapshotId();
        if (snapshotId == null || snapshotId.isBlank()) {
            throw PortfolioException.conflict(
                    "Requirement " + requirement.requirementKey()
                            + " has no current architecture snapshot. "
                            + "Analyze the current version first.");
        }
        // Use the already authorized effective scope, never stale incoming source pins.
        var coordinates = new LinkedMultiValueMap<>(requestedCoordinates);
        String workspaceId = scope.context().workspaceId() == null ? "" : scope.context().workspaceId();
        String scopeKey = workspaceId.isBlank() ? WorkspaceOverlayScope.CENTRAL_SCOPE_KEY : workspaceId;
        coordinates.set("projectId",projectId.toString()); coordinates.set("sourceProjectId",projectId.toString());
        coordinates.set("requirementId",requirementId.toString()); coordinates.set("sourceRequirementId",requirementId.toString());
        coordinates.set("snapshotId",snapshotId); coordinates.set("sourceSnapshotId",snapshotId);
        coordinates.set("workspaceId",workspaceId); coordinates.set("sourceWorkspaceId",workspaceId);
        coordinates.set("workspaceScopeKey",scopeKey); coordinates.set("sourceWorkspaceScopeKey",scopeKey);
        coordinates.set("repositoryId",scope.context().repositoryId()); coordinates.set("sourceRepositoryId",scope.context().repositoryId());
        coordinates.set("branch",scope.context().currentBranch()); coordinates.set("sourceBranch",scope.context().currentBranch());
        // The current requirement version can differ from the snapshot's captured version.
        // The authoritative workbench projection supplies that version after the redirect.
        coordinates.remove("requirementVersionId"); coordinates.remove("sourceRequirementVersionId");
        return ArchitectureWorkspaceRedirect.snapshot(coordinates);
    }

    public String currentRequirementArchitecture(Long projectId, Long requirementId) {
        return currentRequirementArchitecture(projectId,requirementId,new LinkedMultiValueMap<>());
    }

    @GetMapping("/api/projects/{projectId}/architecture-workbench/{snapshotId}")
    @ResponseBody
    @Operation(
            summary = "Load one immutable architecture snapshot "
                    + "as a render-ready scene",
            description = "Loads the retained analysis snapshot as a render-ready scene in the authorized project and workspace. Uses the snapshot's recorded evidence and source context, not a new analysis of the current requirement.")
    public Projection projection(
            @PathVariable Long projectId,
            @PathVariable String snapshotId) {
        RequestScope scope = scope();
        return service.load(
                projectId,
                snapshotId,
                scope.username(),
                scope.context());
    }

    @GetMapping(
            value = "/api/projects/{projectId}/architecture-workbench/"
                    + "{snapshotId}.svg",
            produces = "image/svg+xml")
    @ResponseBody
    @Operation(
            summary = "Export the architecture snapshot "
                    + "as deterministic standalone SVG",
            description = "Renders the authorized immutable analysis snapshot as a deterministic standalone SVG attachment. No viewport crop, live editor mutation or new model invocation is performed.")
    public ResponseEntity<String> svg(
            @PathVariable Long projectId,
            @PathVariable String snapshotId,
            @RequestParam(required = false) String language) {
        RequestScope scope = scope();
        var projection = service.load(projectId, snapshotId, scope.username(), scope.context());
        String content = service.renderSvg(projection, DocumentLanguage.optionalOverride(language));
        return ResponseEntity.ok()
                .contentType(SVG)
                .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        disposition(projection.exportLabel().fileName("architecture.svg")))
                .body(content);
    }

    public ResponseEntity<byte[]> pdf(Long projectId, String snapshotId, String language) {
        return pdf(projectId, snapshotId, language, com.taxonomy.export.FunctionalDesignSections.Profile.BRIEF);
    }

    @GetMapping(
            value = "/api/projects/{projectId}/architecture-workbench/"
                    + "{snapshotId}.pdf",
            produces = MediaType.APPLICATION_PDF_VALUE)
    @ResponseBody
    @Operation(summary = "Export the architecture snapshot as a vector PDF",
            description = "Renders the authorized immutable analysis snapshot as a downloadable PDF diagram. Uses the saved snapshot and does not rerun its requirement analysis.")
    public ResponseEntity<byte[]> pdf(
            @PathVariable Long projectId,
            @PathVariable String snapshotId,
            @RequestParam(required = false) String language,
            @RequestParam(defaultValue = "BRIEF") com.taxonomy.export.FunctionalDesignSections.Profile profile) {
        RequestScope scope = scope();
        var projection = service.load(projectId, snapshotId, scope.username(), scope.context());
        byte[] content = service.renderPdf(projection, DocumentLanguage.optionalOverride(language), scope.username(), profile);
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .contentLength(content.length)
                .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        disposition(projection.exportLabel().fileName("architecture.pdf")))
                .body(content);
    }

    @GetMapping(value = "/api/projects/{projectId}/architecture-workbench/{snapshotId}/functional-design.taxdsl",
            produces = "text/plain;charset=UTF-8")
    @ResponseBody
    @Operation(summary = "Download the retained functional design for editing in Taxonomy",
            description = "Exports the saved steps, handoffs, source references and open questions as editable UTF-8 TaxDSL.")
    public ResponseEntity<byte[]> functionalDesignDsl(@PathVariable Long projectId, @PathVariable String snapshotId) {
        var request = scope();
        var projection = service.load(projectId, snapshotId, request.username(), request.context());
        var content = FunctionalDesignDsl.render(projection.functionalDesign(), projection.requirementText(),
                projection.snapshotId(), projection.requirementKey(), projection.requirementTitle()).getBytes(StandardCharsets.UTF_8);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .contentType(new MediaType("text", "plain", StandardCharsets.UTF_8)).contentLength(content.length)
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition(projection.exportLabel().fileName("functional-design.taxdsl")))
                .body(content);
    }

    @GetMapping(value = "/api/projects/{projectId}/architecture-workbench/{snapshotId}.csv", produces = "text/csv")
    @ResponseBody
    @Operation(summary = "Export the retained architecture inventory as CSV",
            description = "Downloads the retained snapshot inventory, catalogue evidence and source-bound functional steps and transfers as CSV")
    public ResponseEntity<byte[]> csv(@PathVariable Long projectId, @PathVariable String snapshotId,
                                      @RequestParam(required = false) String language) {
        return inventory(projectId, snapshotId, language, false);
    }

    @GetMapping(value = "/api/projects/{projectId}/architecture-workbench/{snapshotId}.xlsx",
            produces = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
    @ResponseBody
    @Operation(summary = "Export retained architecture elements and directed relationships as an Excel workbook",
            description = "Downloads the retained snapshot as an Excel workbook with architecture elements, directed relationships, catalogue evidence and an editable functional design")
    public ResponseEntity<byte[]> excel(@PathVariable Long projectId, @PathVariable String snapshotId,
                                        @RequestParam(required = false) String language) {
        return inventory(projectId, snapshotId, language, true);
    }

    private ResponseEntity<byte[]> inventory(Long projectId, String snapshotId, String language, boolean excel) {
        var request = scope();
        var projection = service.load(projectId, snapshotId, request.username(), request.context());
        var locale = ArchitectureWorkbenchService.diagramLocale(projection, DocumentLanguage.optionalOverride(language));
        var renderer = excel ? excelRenderer : csvRenderer;
        var metadata = new java.util.LinkedHashMap<String,String>();
        metadata.put("snapshot_id", projection.snapshotId());
        metadata.put("project_id", java.util.Objects.toString(projection.projectId(), ""));
        metadata.put("requirement_id", java.util.Objects.toString(projection.requirementId(), ""));
        if (projection.exportProvenance() != null) {
            var provenance = projection.exportProvenance();
            metadata.put("requirement_version_id", java.util.Objects.toString(provenance.requirementVersionId(), ""));
            metadata.put("repository_id", provenance.repositoryId());
            metadata.put("taxonomy_fingerprint", provenance.taxonomyFingerprint());
        }
        metadata.put("branch", projection.branchName());
        metadata.put("commit", projection.commitSha());
        var inventory = new ArchitectureInventory(projection.diagram(), projection.nodeReasons(), projection.relationReasons(),
                metadata, "de".equals(locale.getLanguage()), projection.assessmentSource() == null ? null :
                        projection.assessmentSource().requirementEvidence(), projection.requirementText(), projection.functionalDesign(),
                projection.assessmentSource() == null ? null :
                        projection.assessmentSource().guidanceFor(projection.requirementText(), projection.scene()));
        var bytes = renderer.render(ReportRenderContext.ofPayload(inventory)).bytes();
        var format = renderer.descriptor();
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(format.contentType())).contentLength(bytes.length)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        disposition(projection.exportLabel().fileName("architecture." + format.fileExtension())))
                .body(bytes);
    }

    @GetMapping(value = "/api/projects/{projectId}/architecture-workbench/{snapshotId}.archimate.zip",
            produces = "application/zip")
    @ResponseBody
    @Operation(summary = "Export experimental ArchiMate XML with the exact mapping profile and loss manifest",
            description = "Exports an ArchiMate bundle for the authorized saved snapshot, retaining the registered export profile and provenance metadata. No remote import or new analysis is triggered.")
    public ResponseEntity<byte[]> archiMateBundle(@PathVariable Long projectId, @PathVariable String snapshotId,
                                                  @RequestParam(name = "language", required = false) String language) {
        RequestScope scope = scope();
        return artifactResponse(snapshotExportService.exportArchiMateBundle(
                projectId, snapshotId, scope.username(), scope.context(), DocumentLanguage.optionalOverride(language)));
    }

    @GetMapping(
            value = "/api/projects/{projectId}/architecture-workbench/"
                    + "{snapshotId}.archimate.xml",
            produces = MediaType.APPLICATION_XML_VALUE)
    @ResponseBody
    @Operation(
            summary = "Export the exact persisted architecture snapshot "
                    + "as the schema-validated ArchiMate 3.1 supported subset",
            description = "Exports the authorized saved architecture snapshot as an ArchiMate exchange attachment, with source and artifact provenance headers. Export does not import or approve the architecture in another tool.")
    public ResponseEntity<byte[]> archiMate(
            @PathVariable Long projectId,
            @PathVariable String snapshotId,
            @RequestParam(name = "language", required = false) String language) {
        RequestScope scope = scope();
        Artifact artifact = snapshotExportService.exportArchiMate(
                projectId,
                snapshotId,
                scope.username(),
                scope.context(), DocumentLanguage.optionalOverride(language));
        return artifactResponse(artifact);
    }

    @GetMapping(
            value = "/api/projects/{projectId}/architecture-workbench/"
                    + "{snapshotId}.vsdx",
            produces = "application/vnd.ms-visio.drawing")
    @ResponseBody
    @Operation(
            summary = "Export the exact persisted architecture snapshot "
                    + "as an experimental bounded Visio 2012 VSDX package",
            description = "Exports the authorized saved architecture snapshot as a Visio attachment with source and artifact provenance headers. This uses frozen analysis evidence rather than the current mutable editor graph.")
    public ResponseEntity<byte[]> visio(
            @PathVariable Long projectId,
            @PathVariable String snapshotId,
            @RequestParam(name = "language", required = false) String language) {
        RequestScope scope = scope();
        Artifact artifact = snapshotExportService.exportVisio(
                projectId,
                snapshotId,
                scope.username(),
                scope.context(), DocumentLanguage.optionalOverride(language));
        return artifactResponse(artifact);
    }

    @GetMapping(value = "/api/projects/{projectId}/architecture-workbench/{snapshotId}.visio.zip",
            produces = "application/zip")
    @ResponseBody
    @Operation(summary = "Export the exact persisted snapshot as a ZIP bundle containing experimental VSDX, mapping profile and loss manifest",
            description = "Exports a Visio bundle for the authorized saved snapshot, retaining its source identity and artifact metadata. The download does not modify the snapshot or publish it to a remote application.")
    public ResponseEntity<byte[]> visioBundle(@PathVariable Long projectId, @PathVariable String snapshotId,
                                            @RequestParam(name = "language", required = false) String language) {
        RequestScope scope = scope();
        return artifactResponse(snapshotExportService.exportVisioBundle(projectId, snapshotId, scope.username(), scope.context(),
                DocumentLanguage.optionalOverride(language)));
    }

    private RequestScope scope() {
        return new RequestScope(
                workspaceResolver.resolveCurrentUsername(),
                workspaceResolver.resolveCurrentContext());
    }

    private static ResponseEntity<byte[]> artifactResponse(Artifact artifact) {
        byte[] content = artifact.content();
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(artifact.mediaType()))
                .contentLength(content.length)
                .cacheControl(CacheControl.noStore())
                .eTag("\"sha256-" + artifact.artifactSha256() + "\"")
                .header(
                        HttpHeaders.CONTENT_DISPOSITION,
                        disposition(artifact.fileName()))
                .header(SNAPSHOT_HEADER, artifact.snapshotId())
                .header(
                        SNAPSHOT_STATUS_HEADER,
                        artifact.snapshotStatus().name())
                .header(WORKSPACE_HEADER, artifact.workspaceId())
                .header(BRANCH_HEADER, artifact.branchName())
                .header(COMMIT_HEADER, artifact.commitSha())
                .header(
                        EXPORT_PROFILE_HEADER,
                        artifact.exporterProfile())
                .header(
                        CANONICAL_GRAPH_HEADER,
                        artifact.canonicalGraphSha256())
                .header(ARTIFACT_HEADER, artifact.artifactSha256())
                .header("X-Content-Type-Options", "nosniff")
                .body(content);
    }

    private static String disposition(String fileName) {
        return ContentDisposition.attachment()
                .filename(fileName, StandardCharsets.UTF_8)
                .build()
                .toString();
    }

    private record RequestScope(String username, WorkspaceContext context) {
    }
}
