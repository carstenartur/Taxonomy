package com.taxonomy.composition.analysis;

import com.taxonomy.analysis.usecase.PreviewRequirementUseCase;
import com.taxonomy.analysis.usecase.JustifyPreviewNodeUseCase;
import com.taxonomy.dto.CatalogueAnalysisPreview;
import com.taxonomy.dto.CatalogueAnalysisPreview.Request;
import com.taxonomy.shared.features.ConditionalOnFeature;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@ConditionalOnFeature({"architecture", "analysis"})
public class CatalogueAnalysisPreviewController {
    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(CatalogueAnalysisPreviewController.class);
    private final PreviewRequirementUseCase preview;
    private final JustifyPreviewNodeUseCase explanations;

    public CatalogueAnalysisPreviewController(PreviewRequirementUseCase preview, JustifyPreviewNodeUseCase explanations) {
        this.preview = preview;
        this.explanations = explanations;
    }

    @Operation(summary = "Preview the requirement against the selected catalogue",
            description = "Computes bounded preliminary matches and vocabulary associations and retrieves recorded links. "
                    + "An ancestor without a direct match has a null score. Nothing is saved as an assessment or architecture relation.")
    @PostMapping("/api/analysis/preview")
    public ResponseEntity<CatalogueAnalysisPreview> preview(@RequestBody Request request) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(preview.preview(request));
    }

    @Operation(summary = "Resolve search neighbours at an exact workspace revision",
            description = "One hop from one to five search hits. Uses the same admitted model and catalogue as live preview.")
    @GetMapping("/api/relations/workspace-neighbors")
    public ResponseEntity<CatalogueAnalysisPreview.Neighborhood> neighbors(@RequestParam("code") List<String> codes,
            @RequestParam long revision, @RequestParam(required = false) String commitId) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(preview.neighbors(codes, revision, commitId));
    }

    @Operation(summary = "Prepare the selected catalogue for interactive analysis",
            description = "Prepares known relationships, vocabulary associations, and local vector inputs. "
                    + "No requirement text is needed. An available embedding model warms asynchronously.")
    @PostMapping("/api/analysis/preview/prepare")
    public ResponseEntity<Void> prepare(@RequestBody Request request) {
        preview.prepare(request);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @Operation(summary = "Explain one live preview node",
            description = "Requests one LLM explanation using the exact preview catalogue path and selected response language. "
                    + "Retrieval scores are not treated as assessments. The requirement, catalogue and model pins must still match.")
    @PostMapping("/api/analysis/preview/justify")
    public ResponseEntity<?> justify(@RequestBody JustifyPreviewNodeUseCase.Request request) {
        try {
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(explanations.justify(request));
        } catch (org.springframework.web.server.ResponseStatusException rejected) {
            throw rejected;
        } catch (Exception failure) {
            LOG.warn("Live preview explanation failed for node {}", request == null ? null : request.nodeCode(), failure);
            var problem = org.springframework.http.ProblemDetail.forStatusAndDetail(
                    org.springframework.http.HttpStatus.BAD_GATEWAY, "The preview explanation could not be generated");
            problem.setType(java.net.URI.create("urn:taxonomy:problem:preview-justification-failed"));
            return ResponseEntity.status(org.springframework.http.HttpStatus.BAD_GATEWAY)
                    .cacheControl(CacheControl.noStore()).body(problem);
        }
    }
}
