package com.taxonomy.analysis.catalogue;

import com.taxonomy.catalog.relations.CatalogueRelationPreparationStore.Decision;
import com.taxonomy.catalog.relations.CatalogueReleaseCoverage;
import org.springframework.core.io.ClassPathResource;
import com.taxonomy.catalog.relations.CatalogueRelationPreparationStore.Preparation;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;

/** Shared preparations are classified under admin:configuration by the application API policy. */
@RestController
@RequestMapping("/api/admin/catalogue-relations/preparations")
public class CatalogueRelationPreparationApiController {
    private final PrepareCatalogueRelationsUseCase preparation;

    CatalogueRelationPreparationApiController(PrepareCatalogueRelationsUseCase preparation) {
        this.preparation = preparation;
    }

    @Operation(summary = "Create or resume catalogue relation preparation",
            description = "Creates or returns the matching shared preparation for the current catalogue, source roots, candidate limit and provider configuration. Model evaluation starts through explicit advance requests.")
    @PostMapping
    public ResponseEntity<Preparation> start(@RequestBody(required = false) StartRequest request) {
        var input = request == null ? new StartRequest(null, null, null, null, null) : request;
        return response(preparation.start(input.sourceRoots(), input.perSource(), input.provider(), Boolean.TRUE.equals(input.skipPublished()),
                Boolean.TRUE.equals(input.skipInsufficientEvidence())));
    }

    @Operation(summary = "Read the coverage of the release installed for the active catalogue",
            description = "Returns source and publication evidence coverage for the installed release, including available FitSM and standard candidate plan summaries. Returns HTTP 204 when no validated release matches the active catalogue.")
    @GetMapping("/release")
    public ResponseEntity<CatalogueReleaseCoverage> release() {
        return preparation.releaseCoverage().map(CatalogueRelationPreparationApiController::response)
                .orElseGet(() -> ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build());
    }

    @Operation(summary = "Download the release source index for the active catalogue",
            description = "Downloads the installed release source index as a JSON attachment after validating the active catalogue against the release. Returns HTTP 404 when no matching release is available.")
    @GetMapping(value = "/release/index", produces = "application/json")
    public ResponseEntity<ClassPathResource> releaseIndex() {
        if (preparation.releaseCoverage().isEmpty()) return ResponseEntity.notFound().build();
        return download(CatalogueReleaseCoverage.RESOURCE);
    }

    @Operation(summary = "Download the FitSM process inputs, outputs and open mappings for the active catalogue",
            description = "Downloads the installed FitSM process inventory and its reviewed mappings as a JSON attachment. Returns HTTP 404 when the active catalogue has no validated release or the FitSM inventory is unavailable.")
    @GetMapping(value = "/release/fitsm", produces = "application/json")
    public ResponseEntity<ClassPathResource> fitSmIndex() {
        if (preparation.releaseCoverage().map(CatalogueReleaseCoverage::fitSm).isEmpty()) return ResponseEntity.notFound().build();
        return download(CatalogueReleaseCoverage.FITSM_RESOURCE);
    }

    @Operation(summary = "Download the editorial pair decisions and their original catalogue evidence",
            description = "Downloads the installed editorial review ledger as a tab-separated attachment, including pair decisions and their original catalogue evidence. Returns HTTP 404 when no validated release matches the active catalogue.")
    @GetMapping(value = "/release/decisions", produces = "text/tab-separated-values")
    public ResponseEntity<ClassPathResource> editorialDecisions() {
        if (preparation.releaseCoverage().isEmpty()) return ResponseEntity.notFound().build();
        return download(CatalogueReleaseCoverage.REVIEW_RESOURCE);
    }

    @Operation(summary = "Download every ranked pair and its editorial status in the installed standard workbook",
            description = "Downloads the ranked candidate pairs and their editorial statuses as a tab-separated attachment for the active workbook. Returns HTTP 404 when no validated release matches the catalogue or its standard candidate plan is unavailable.")
    @GetMapping(value = "/release/plan", produces = "text/tab-separated-values")
    public ResponseEntity<ClassPathResource> standardPlan() {
        return preparation.releaseCoverage().map(CatalogueReleaseCoverage::standardPlan)
                .map(plan -> download(plan.resourcePath()))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    private static ResponseEntity<ClassPathResource> download(String path) {
        var file = new ClassPathResource(path);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .header("Content-Disposition", "attachment; filename=" + file.getFilename()).body(file);
    }

    @Operation(summary = "Read latest catalogue relation preparation",
            description = "Returns the most recently created shared preparation and its retained progress, or HTTP 204 when no preparation exists.")
    @GetMapping
    public ResponseEntity<Preparation> latest() {
        return preparation.latest().map(CatalogueRelationPreparationApiController::response)
                .orElseGet(() -> ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build());
    }

    @Operation(summary = "Read catalogue relation preparation status",
            description = "Reads retained status, source and provider identity, and progress counters for the specified preparation UUID.")
    @GetMapping("/{id}")
    public ResponseEntity<Preparation> read(@PathVariable String id) {
        return response(preparation.read(canonicalId(id)));
    }

    @Operation(summary = "Advance catalogue relation preparation by one bounded model batch",
            description = "Processes at most one bounded model batch after verifying the retained catalogue, provider and policy identities, then saves its decisions and progress.")
    @PostMapping("/{id}/advance")
    public ResponseEntity<Preparation> advance(@PathVariable String id) {
        return response(preparation.advance(canonicalId(id)));
    }

    @Operation(summary = "Inspect retained catalogue relation decisions",
            description = "Returns a page of saved preparation decisions filtered by outcome. Pagination uses a zero-based offset and a limit from 1 to 256; the default is 25 SOURCE_CONFLICT decisions.")
    @GetMapping("/{id}/outcomes")
    public ResponseEntity<List<Decision>> outcomes(@PathVariable String id, @RequestParam(defaultValue = "SOURCE_CONFLICT") String outcome,
                                                   @RequestParam(defaultValue = "0") int offset,
                                                   @RequestParam(defaultValue = "25") int limit) {
        return response(preparation.outcomes(canonicalId(id), outcome, offset, limit));
    }

    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<Map<String, String>> status(ResponseStatusException failure) {
        return ResponseEntity.status(failure.getStatusCode()).cacheControl(CacheControl.noStore())
                .body(Map.of("code", failure.getReason()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<Map<String, String>> invalid() {
        return status(new ResponseStatusException(HttpStatus.BAD_REQUEST, "INVALID_PREPARATION_REQUEST"));
    }

    @ExceptionHandler(NoSuchElementException.class)
    ResponseEntity<Map<String, String>> missing() {
        return status(new ResponseStatusException(HttpStatus.NOT_FOUND, "PREPARATION_NOT_FOUND"));
    }

    private static String canonicalId(String id) {
        String normalized = UUID.fromString(id).toString();
        if (!normalized.equals(id)) throw new IllegalArgumentException("Invalid preparation identifier");
        return normalized;
    }

    private static <T> ResponseEntity<T> response(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }

    public record StartRequest(Set<String> sourceRoots, Integer perSource, String provider, Boolean skipPublished, Boolean skipInsufficientEvidence) {}
}
