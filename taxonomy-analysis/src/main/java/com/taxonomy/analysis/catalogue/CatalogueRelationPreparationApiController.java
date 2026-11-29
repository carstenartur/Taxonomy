package com.taxonomy.analysis.catalogue;

import com.taxonomy.catalog.relations.CatalogueRelationPreparationStore.Decision;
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

    @Operation(summary = "Create or resume catalogue relation preparation")
    @PostMapping
    public ResponseEntity<Preparation> start(@RequestBody(required = false) StartRequest request) {
        var input = request == null ? new StartRequest(null, null, null) : request;
        return response(preparation.start(input.sourceRoots(), input.perSource(), input.provider()));
    }

    @Operation(summary = "Read latest catalogue relation preparation")
    @GetMapping
    public ResponseEntity<Preparation> latest() {
        return preparation.latest().map(CatalogueRelationPreparationApiController::response)
                .orElseGet(() -> ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build());
    }

    @Operation(summary = "Read catalogue relation preparation status")
    @GetMapping("/{id}")
    public ResponseEntity<Preparation> read(@PathVariable String id) {
        return response(preparation.read(canonicalId(id)));
    }

    @Operation(summary = "Advance catalogue relation preparation by one bounded model batch")
    @PostMapping("/{id}/advance")
    public ResponseEntity<Preparation> advance(@PathVariable String id) {
        return response(preparation.advance(canonicalId(id)));
    }

    @Operation(summary = "Inspect retained catalogue relation decisions")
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

    public record StartRequest(Set<String> sourceRoots, Integer perSource, String provider) {}
}
