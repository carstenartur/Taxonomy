package com.taxonomy.architecture.service;

import com.taxonomy.architecture.controller.CapabilityComparisonController;
import com.taxonomy.architecture.controller.CapabilityComparisonController.Variants;
import com.taxonomy.architecture.service.CapabilityMigration.Assignment;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CapabilityComparisonTest {
    @Test void preservesCoverageAtScaleAndRejectsMissingDependencies() {
        var controller = new CapabilityComparisonController();
        var rows = java.util.stream.IntStream.range(0, 100)
                .mapToObj(i -> new Assignment("Org" + i, "Mail", "Inbox", "IT", "DA", Set.of())).toList();
        var report = controller.compare(new Variants(rows, rows));
        assertEquals(100, report.target().get("Mail").size());
        assertEquals(List.of("Inbox"), report.migrationOrder());
        var invalid = new Assignment("Org", "Mail", "Inbox", "IT", "", Set.of("Login"));
        assertThrows(ResponseStatusException.class, () -> controller.compare(new Variants(rows, List.of(invalid))));
    }
}
