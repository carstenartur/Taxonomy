package com.taxonomy.portfolio.report;

import com.taxonomy.reporting.api.decision.DecisionRationaleReport;
import com.taxonomy.reporting.api.decision.DecisionReportOptions;
import com.taxonomy.diagram.VisioDrawingOptions;
import com.taxonomy.reporting.api.decision.DecisionReportScope;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import com.taxonomy.dto.AnalysisScope;
import com.taxonomy.reporting.api.decision.DecisionRationaleReportPlugin;
import com.taxonomy.reporting.render.decision.DecisionReportTemplateHeaders;
import com.taxonomy.reporting.render.document.ReportRendererRegistry;
import com.taxonomy.extension.api.report.ReportFormatDescriptor;
import com.taxonomy.extension.api.report.ReportRenderContext;
import com.taxonomy.extension.api.report.ReportRenderResult;
import com.taxonomy.extension.api.report.ReportRendererExtension;
import com.taxonomy.portfolio.service.PortfolioException;
import com.taxonomy.portfolio.service.ProjectProviderBinding;
import com.taxonomy.portfolio.service.SnapshotExportLabel;
import com.taxonomy.workspace.service.WorkspaceContext;
import com.taxonomy.workspace.service.WorkspaceResolver;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Download API for reports generated from immutable project-analysis snapshots. */
@RestController
@RequestMapping("/api/projects/{projectId}/snapshots/{snapshotId}/decision-report")
@Tag(name = "Decision Rationale Report")
public class DecisionRationaleSnapshotReportController {

    private final DecisionRationaleSnapshotReportService snapshotReportService;
    private final ReportRendererRegistry reportRendererRegistry;
    private final SnapshotWordReportService wordReportService;
    private final WorkspaceResolver workspaceResolver;

    public DecisionRationaleSnapshotReportController(DecisionRationaleSnapshotReportService service,
            ReportRendererRegistry registry,WorkspaceResolver resolver) {
        this(service,registry,resolver,null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public DecisionRationaleSnapshotReportController(
            DecisionRationaleSnapshotReportService snapshotReportService,
            ReportRendererRegistry reportRendererRegistry,
            WorkspaceResolver workspaceResolver, SnapshotWordReportService wordReportService) {
        this.snapshotReportService = snapshotReportService;
        this.wordReportService = wordReportService;
        this.reportRendererRegistry = reportRendererRegistry;
        this.workspaceResolver = workspaceResolver;
    }

    private ProjectProviderBinding providerBinding = ProjectProviderBinding.NONE;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setProviderBinding(ProjectProviderBinding binding) {
        providerBinding = binding;
    }

    @GetMapping("/formats")
    @Operation(summary = "List report formats available for an immutable analysis snapshot",
            description = "Lists the registered decision-rationale report formats and their descriptors. This capability read does not load a snapshot, generate a document or start analysis.")
    public List<ReportFormatDescriptor> listFormats() {
        return reportRendererRegistry.listDescriptors(
                DecisionRationaleReportPlugin.REPORT_TYPE_ID);
    }

    public record AvailableOptions(String snapshotId, AnalysisScope analysisScope, List<DecisionReportScope.Root> roots,
            String analysisLanguage, String language) {}

    @GetMapping("/options")
    @Operation(summary = "Read export options for a frozen decision report",
            description = "Derives available taxonomy roots and the original analysis scope from the authorized immutable snapshot. Optional language selects report labels. Reading options neither reruns analysis nor changes the saved result.")
    @ApiResponse(responseCode = "200", description = "Operation completed")
    public ResponseEntity<AvailableOptions> options(@Parameter(description = "Project containing the scoped resource") @PathVariable Long projectId, @Parameter(description = "Immutable analysis snapshot identifier") @PathVariable String snapshotId,
            @Parameter(description = "Optional BCP-47 report language; otherwise the recorded analysis language, then the current locale for legacy snapshots") @RequestParam(required = false) String language) {
        var context = workspaceResolver.resolveCurrentContext();
        String username = workspaceResolver.resolveCurrentUsername();
        var report = snapshotReportService.generate(projectId, snapshotId, username, context,
                resolveLocale(language), new DecisionReportOptions(DecisionReportOptions.Profile.COMPACT, null, null, null, null));
        var recorded = snapshotReportService.recordedAnalysisLanguage(projectId, snapshotId, username, context);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new AvailableOptions(
                report.metadata().analysisSnapshotId(), report.scope().analysisScope(), report.scope().availableRoots(),
                recorded == null ? null : recorded.value(), report.languageTag()));
    }

    /** Uses the same default presentation as a download without explicit report settings. */
    public ResponseEntity<byte[]> export(Long projectId, String snapshotId, String formatId, String language) {
        return export(projectId, snapshotId, formatId, language, null, null, null, null, null, null, null, null, false, false);
    }

    public ResponseEntity<byte[]> export(Long projectId, String snapshotId, String formatId, String language,
            DecisionReportOptions.Profile profile, Set<String> taxonomyRoots, DecisionReportOptions.Contents contents,
            DecisionReportOptions.TreeLayout treeLayout, Set<DecisionReportOptions.Section> sections) {
        return export(projectId, snapshotId, formatId, language, profile, taxonomyRoots, contents, treeLayout,
                sections, null, null, null, false, false);
    }

    public ResponseEntity<byte[]> export(Long projectId, String snapshotId, String formatId, String language,
            DecisionReportOptions.Profile profile, Set<String> taxonomyRoots, DecisionReportOptions.Contents contents,
            DecisionReportOptions.TreeLayout treeLayout, Set<DecisionReportOptions.Section> sections,
            boolean showResponsibilities) {
        return export(projectId, snapshotId, formatId, language, profile, taxonomyRoots, contents, treeLayout,
                sections, showResponsibilities, null, null, false, false);
    }

    @GetMapping("/{formatId}")
    @Operation(
            summary = "Download a hierarchical decision rationale for one immutable snapshot",
            description = "Replays the frozen requirement text, taxonomy hierarchy, scores, AI reasons, "
                    + "provider and Git provenance stored with the selected snapshot.")
    public ResponseEntity<byte[]> export(
            @Parameter(description = "Project containing the scoped resource") @PathVariable Long projectId,
            @Parameter(description = "Immutable analysis snapshot identifier") @PathVariable String snapshotId,
            @Parameter(description = "Registered report or diagram format identifier") @PathVariable String formatId,
            @Parameter(description = "Optional BCP-47 report language such as de or en")
            @RequestParam(required = false) String language,
            @RequestParam(required = false) DecisionReportOptions.Profile profile,
            @RequestParam(required = false) Set<String> taxonomyRoots,
            @RequestParam(required = false) DecisionReportOptions.Contents contents,
            @RequestParam(required = false) DecisionReportOptions.TreeLayout treeLayout,
            @RequestParam(required = false) Set<DecisionReportOptions.Section> sections,
            @RequestParam(required = false) Boolean showResponsibilities,
            @RequestParam(name = "visio.mode", required = false) VisioDrawingOptions.Mode drawingMode,
            @RequestParam(name = "visio.paper", required = false) VisioDrawingOptions.Paper paper,
            @RequestParam(name = "visio.appendix", defaultValue = "false") boolean appendix,
            @RequestParam(name = "visio.shortReasons", defaultValue = "false") boolean shortReasons) {
        ReportRendererExtension renderer = reportRendererRegistry.findByFormatId(
                        DecisionRationaleReportPlugin.REPORT_TYPE_ID, formatId)
                .orElseThrow(() -> PortfolioException.notFound(
                        "Unknown decision-report format: " + formatId));
        WorkspaceContext context = workspaceResolver.resolveCurrentContext();
        String username = workspaceResolver.resolveCurrentUsername();
        ReportFormatDescriptor format = renderer.descriptor();
        String normalizedFormat = format.id().strip().toLowerCase(Locale.ROOT);
        boolean word = "docx".equals(normalizedFormat);
        boolean drawing = "visio".equals(normalizedFormat) || "visio-pdf".equals(normalizedFormat);
        DecisionReportOptions.Visio visio = drawing
                ? new DecisionReportOptions.Visio(drawingMode, paper, appendix, shortReasons) : null;
        boolean useDefault = profile == null && taxonomyRoots == null && contents == null && treeLayout == null
                && sections == null && !Boolean.TRUE.equals(showResponsibilities) && !drawing;
        DecisionReportOptions options = useDefault && (word || "html".equals(normalizedFormat))
                ? DecisionReportOptions.brief() : useDefault ? null
                : new DecisionReportOptions(profile, taxonomyRoots, contents, treeLayout, sections, showResponsibilities, visio);
        // A general decision report may contain recorded assessments without a saved diagram.
        if (options == null && wordReportService != null) options = DecisionReportOptions.full();
        DecisionRationaleReport report;
        if (options == null) {
            report = snapshotReportService.generate(projectId, snapshotId, username, context, resolveLocale(language));
        } else if (options.includes(DecisionReportOptions.Section.ARCHITECTURE) && wordReportService != null) {
            report = (word && !options.usesBriefLayout()
                    ? wordReportService.load(projectId, snapshotId, username, context, resolveLocale(language), options)
                    : wordReportService.loadEvidence(projectId, snapshotId, username, context, resolveLocale(language), options)).decision();
        } else report = snapshotReportService.generate(projectId, snapshotId, username, context, resolveLocale(language), options);
        var label = SnapshotExportLabel.forReplay(providerBinding.isRecordedReplay(report.metadata().analysisProvider()));
        if (label == SnapshotExportLabel.DEMO) {
            report = report.withTitle(label.title(report.title()));
        }
        ReportRenderResult rendered = renderer.render(ReportRenderContext.ofPayload(report));
        String filename = label.fileName(DecisionRationaleReportPlugin.BASE_FILENAME)
                + "-v" + valueOrUnknown(report.metadata().requirementVersionNumber())
                + "." + format.fileExtension();
        ResponseEntity.BodyBuilder response = ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"" + filename + "\"")
                .header("X-Taxonomy-Snapshot-Id", report.metadata().analysisSnapshotId())
                .header("X-Taxonomy-Data-SHA256",
                        report.metadata().taxonomyDataFingerprintSha256())
                .header("X-Taxonomy-Analysis-SHA256",
                        report.metadata().analysisSnapshotFingerprintSha256());
        if(report.architecture()!=null)response.header("X-Taxonomy-Graph-SHA256",report.architecture().evidence().graphSha256());
        DecisionReportTemplateHeaders.apply(response, rendered);
        return response
                .contentType(MediaType.parseMediaType(format.contentType()))
                .body(rendered.bytes());
    }

    private Locale resolveLocale(String language) {
        return com.taxonomy.reporting.render.decision.DecisionReportLanguage.optionalOverride(language);
    }

    private String valueOrUnknown(Object value) {
        return value == null ? "unknown" : String.valueOf(value);
    }
}
