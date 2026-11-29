package com.taxonomy.composition.reformulation;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;

import com.taxonomy.composition.demo.ProductDemoProviderBinding;
import com.taxonomy.export.reformulation.ReformulationReportRenderer;
import com.taxonomy.export.reformulation.ReformulationDocxPort;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.portfolio.reformulation.ReformulationReportService;
import com.taxonomy.portfolio.reformulation.ReformulationReportService.Report;
import com.taxonomy.portfolio.service.PortfolioException;
import com.taxonomy.workspace.service.WorkspaceResolver;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.SerializationFeature;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.TreeMap;

/** Explicit historical revision/receipt downloads; no live architecture or model lookup. */
@com.taxonomy.shared.features.ConditionalOnFeature({"portfolio"})
@RestController
@Tag(name = "Reformulation reports")
@RequestMapping("/api/projects/{projectId}/requirements/{requirementId}/reformulations/{proposalId}")
public class ReformulationReportController {
    private final ReformulationReportService reports;
    private final WorkspaceResolver resolver;
    private final ObjectMapper json;
    private final ReformulationDocxPort docx;

    public ReformulationReportController(ReformulationReportService reports, WorkspaceResolver resolver, ObjectMapper json,
            ReformulationDocxPort docx) {
        this.reports = reports;
        this.resolver = resolver;
        this.json = json.rebuild().enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS).build();
        this.docx = docx;
    }

    @GetMapping("/revisions/{revision}/export")
    @Operation(summary = "Export a saved reformulation revision",
            description = "Downloads the exact historical proposal revision using format json, md, html or docx. Uses frozen source evidence rather than a new model call; exporting is not adoption. Response headers include an attachment filename and content SHA-256.")
    @ApiResponse(responseCode = "200", description = "Operation completed")
    public ResponseEntity<byte[]> revision(@Parameter(description = "Project containing the scoped resource") @PathVariable Long projectId, @Parameter(description = "Requirement within the selected project") @PathVariable Long requirementId,
            @Parameter(description = "Existing reformulation proposal identifier") @PathVariable String proposalId, @Parameter(description = "Exact retained revision number or commit, as required by this endpoint") @PathVariable long revision, @Parameter(description = "Export format: json, md, html or docx") @RequestParam(defaultValue = "json") String format) {
        return response(reports.revision(projectId, requirementId, proposalId, revision,
                resolver.resolveCurrentUsername(), resolver.resolveCurrentContext()), format,
                projectId, requirementId);
    }

    @GetMapping("/adoptions/{commandId}/export")
    @Operation(summary = "Export a recorded reformulation adoption",
            description = "Downloads the historical adoption receipt identified by commandId with its reviewed text, preview and provenance. Supports json, md, html and docx without rerunning synthesis or changing requirement versions.")
    @ApiResponse(responseCode = "200", description = "Operation completed")
    public ResponseEntity<byte[]> adoption(@Parameter(description = "Project containing the scoped resource") @PathVariable Long projectId, @Parameter(description = "Requirement within the selected project") @PathVariable Long requirementId,
            @Parameter(description = "Existing reformulation proposal identifier") @PathVariable String proposalId, @Parameter(description = "Recorded idempotent adoption command identifier") @PathVariable String commandId, @Parameter(description = "Export format: json, md, html or docx") @RequestParam(defaultValue = "json") String format) {
        return response(reports.adoption(projectId, requirementId, proposalId, commandId,
                resolver.resolveCurrentUsername(), resolver.resolveCurrentContext()), format,
                projectId, requirementId);
    }

    private ResponseEntity<byte[]> response(Report report, String format, Long projectId, Long requirementId) {
        MediaType type = switch (format) {
            case "json" -> new MediaType("application", "json", StandardCharsets.UTF_8);
            case "md" -> new MediaType("text", "markdown", StandardCharsets.UTF_8);
            case "html" -> new MediaType("text", "html", StandardCharsets.UTF_8);
            case "docx" -> MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.wordprocessingml.document");
            default -> throw PortfolioException.validation("Supported report formats: json, md, html, docx");
        };
        String evidence = json.writerWithDefaultPrettyPrinter().writeValueAsString(report);
        var revision = report.revision();
        var metadata = new TreeMap<String, String>();
        metadata.put("Proposal", report.proposalId());
        metadata.put("Project / Requirement", report.source().projectId() + " / " + report.source().requirementId());
        metadata.put("Source version", Long.toString(report.source().versionId()));
        metadata.put("Source SHA-256", report.source().originalTextHash());
        metadata.put("Analysis snapshot", report.source().analysisSnapshotId());
        metadata.put("Proposal revision", Long.toString(revision.number()));
        metadata.put("Saved by", revision.actor());
        metadata.put("Saved at", revision.createdAt().toString());
        metadata.put("Revision rationale", revision.rationale());
        String identity = "revision-" + revision.number();
        Integer versionRequiringAnalysis = null;
        if (report.adoption() != null) {
            var adopted = report.adoption();
            if (adopted.analysisNeedsRefresh()) versionRequiringAnalysis = adopted.targetVersionNumber();
            metadata.put("Adoption command", adopted.commandId());
            metadata.put("Adopted by", adopted.actor());
            metadata.put("Adopted at", adopted.adoptedAt().toString());
            metadata.put("Adoption rationale", adopted.rationale());
            metadata.put("Target version", Integer.toString(adopted.targetVersionNumber()));
            metadata.put("Target version ID", Long.toString(adopted.targetVersionId()));
            metadata.put("Warnings acknowledged", Boolean.toString(adopted.warningsAcknowledged()));
            metadata.put("Unresolved question IDs", adopted.unresolvedQuestionIds().toString());
            metadata.put("Preview SHA-256", report.preview().hash());
            identity = "adoption-" + adopted.commandId();
        }
        var baseline = format.equals("docx") ? reports.frozenBaseline(projectId, requirementId, report.proposalId(),
                resolver.resolveCurrentUsername(), resolver.resolveCurrentContext()) : null;
        if (baseline != null && baseline.frozenContext().containsKey("inheritedDecisionContext"))
            metadata.put("Inherited decision context", baseline.frozenContext().get("inheritedDecisionContext"));
        boolean demo = ProductDemoProviderBinding.isReplayProvider(report.source().analysisProvider());
        var input = new ReformulationReportRenderer.Input(report.source().language(), report.adoption() != null, demo,
                metadata, report.source().originalText(), report.reviewedText(), revision.sections(), revision.statements(),
                revision.questions(), revision.answers(), revision.validation(), evidence, versionRequiringAnalysis);
        byte[] bytes = switch (format) {
            case "json" -> (evidence + "\n").getBytes(StandardCharsets.UTF_8);
            case "md" -> ReformulationReportRenderer.markdown(input).getBytes(StandardCharsets.UTF_8);
            case "html" -> ReformulationReportRenderer.html(input).getBytes(StandardCharsets.UTF_8);
            case "docx" -> docx.render(input, reports.frozenArchitecture(baseline));
            default -> throw new IllegalStateException("Validated format changed");
        };
        // Identity comes only from the authorized persisted record; no user-supplied title in headers.
        String filename = (demo ? "DEMO-" : "") + "reformulation-" + report.proposalId() + "-" + identity + "." + format;
        return ResponseEntity.ok().contentType(type).cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(filename).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .header("Content-Security-Policy", "default-src 'none'; style-src 'unsafe-inline'; base-uri 'none'; form-action 'none'")
                .header("X-Content-SHA256", sha256(bytes))
                .body(bytes);
    }
    private static String sha256(byte[] bytes) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
        catch (java.security.NoSuchAlgorithmException error) { throw new IllegalStateException(error); }
    }
}
