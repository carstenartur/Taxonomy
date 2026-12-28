package com.taxonomy.composition.architecture;

import com.taxonomy.dsl.model.CatalogueDefinition;
import java.io.IOException;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GuidanceCatalogueTest {
    @Test
    void shippedProjectionUsesLegalDirectedCatalogueRelations() throws IOException {
        var definition = CatalogueDefinition.standard();
        try (var stream = getClass().getResourceAsStream("/static/architecture-guidance/naf41.json")) {
            assertNotNull(stream);
            var catalogue = JsonMapper.builder().build().readTree(stream).path("catalogue");
            var types = catalogue.path("types");
            var relations = catalogue.path("relations");
            assertTrue(types.isObject() && relations.isObject());
            assertFalse(relations.isEmpty());
            for (var key : relations.propertyNames()) {
                var parts = key.split(" ");
                assertEquals(3, parts.length, key);
                assertTrue(types.has(parts[0]) && types.has(parts[2]), key);
                assertTrue(definition.allows(parts[0], parts[1], parts[2]), key);
            }
        }
    }
}
