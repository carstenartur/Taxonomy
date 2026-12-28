package com.taxonomy.architecture.service;

import com.taxonomy.architecture.controller.CapabilityComparisonController;
import com.taxonomy.architecture.controller.CapabilityComparisonController.Variants;
import com.taxonomy.architecture.service.CapabilityMigration.Assignment;
import com.taxonomy.architecture.service.CapabilityMigration.Catalogue;
import com.taxonomy.architecture.service.CapabilityMigration.ReferenceStatus;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CapabilityComparisonTest {
    @Test void separatesMissingUncheckedAndUnknownReferencesFromCatalogueMatches() {
        var controller = new CapabilityComparisonController();
        var missing = new Assignment("A", "Identity", "Login", "IT", "", Set.of());
        var known = new Assignment("B", "Chat", "Room", "IT", "DA-1", Set.of("Login"));
        var unknown = new Assignment("C", "Files", "Doc", "IT", "DA-2", Set.of());
        var rows = List.of(missing, known, unknown);
        var original = controller.compare(new Variants(rows, rows));
        assertEquals(List.of(ReferenceStatus.MISSING, ReferenceStatus.UNCHECKED, ReferenceStatus.UNCHECKED),
                original.references().stream().limit(3).map(r -> r.status()).toList());
        var edition = new Catalogue("example", "2026-12", Set.of("DA-1"));
        var report = controller.compare(new Variants(rows, rows, edition));
        assertEquals(original.migrationOrder(), report.migrationOrder());
        assertEquals(6, report.references().size());
        for (int offset : List.of(0, 3)) {
            var checks = report.references();
            assertEquals(ReferenceStatus.MISSING, checks.get(offset).status());
            assertEquals(ReferenceStatus.KNOWN, checks.get(offset + 1).status());
            assertEquals(ReferenceStatus.UNKNOWN, checks.get(offset + 2).status());
            assertEquals("example", checks.get(offset + 2).catalogueName());
            assertEquals("2026-12", checks.get(offset + 2).catalogueVersion());
            assertEquals(offset == 0 ? "Current" : "Target", checks.get(offset).variant());
        }
        assertThrows(IllegalArgumentException.class, () -> new Catalogue("example", " ", Set.of()));
        assertThrows(IllegalArgumentException.class, () -> new Catalogue("", "v1", Set.of()));
        assertThrows(IllegalArgumentException.class, () -> new Catalogue("example", "v1", Set.of(" ")));
    }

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
