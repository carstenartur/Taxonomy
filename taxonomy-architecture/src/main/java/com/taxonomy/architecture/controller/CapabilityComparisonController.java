package com.taxonomy.architecture.controller;

import com.taxonomy.architecture.service.CapabilityMigration;
import com.taxonomy.architecture.service.CapabilityMigration.Assignment;
import io.swagger.v3.oas.annotations.Operation;
import java.util.List;
import java.util.stream.Stream;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** Stateless comparison of supplied variants. No persisted project access. */
@RestController
public class CapabilityComparisonController {
    public record Variants(List<Assignment> current, List<Assignment> target, CapabilityMigration.Catalogue catalogue) {
        public Variants(List<Assignment> current, List<Assignment> target) {
            this(current, target, null);
        }
    }

    @Operation(summary = "Compare current and target capability assignments",
            description = "Returns service dependencies, migration order and coverage findings without writing to a workspace. "
                    + "Supply at most 500 assignments in total and 100 prerequisites per assignment. "
                    + "An optional catalogue (name, version, ids) checks exact reference membership. "
                    + "Unknown dependencies and cycles return HTTP 400.")
    @PostMapping("/api/architecture/capability-comparison")
    public CapabilityMigration.Comparison compare(@RequestBody Variants variants) {
        if (variants.current() == null || variants.target() == null
                || variants.current().size() + variants.target().size() > 500
                || Stream.concat(variants.current().stream(), variants.target().stream())
                    .anyMatch(a -> a == null || a.owner() == null || a.reference() == null
                            || a.prerequisites().size() > 100)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Check assignments and limits");
        }
        try {
            return CapabilityMigration.compare(variants.current(), variants.target(), variants.catalogue());
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, ex.getMessage(), ex);
        }
    }
}
