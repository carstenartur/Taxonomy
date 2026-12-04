package com.taxonomy.acceptance;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

/** Opt-in, read-only evaluation of a real campaign. Give every evaluation its own output file. */
@EnabledIfSystemProperty(named = "taxonomy.reference.series", matches = ".+")
class ReferenceBudgetCampaignTest {
    @Test
    void writeRecordedBudgetReview() throws Exception {
        var result = ReferenceBudgetEvaluation.evaluate(Path.of(System.getProperty("taxonomy.reference.series")),
                requiredPath("taxonomy.reference.oracle"));
        if (System.getProperty("taxonomy.reference.spool") != null) {
            ReferenceRelayEvidence.attach(result, requiredPath("taxonomy.reference.series"),
                    requiredPath("taxonomy.reference.spool"), requiredPath("taxonomy.reference.source"));
        }
        Files.write(requiredPath("taxonomy.reference.output"), JsonMapper.builder().build()
                .writerWithDefaultPrettyPrinter().writeValueAsBytes(result), StandardOpenOption.CREATE_NEW);
    }

    private static Path requiredPath(String name) {
        String value = System.getProperty(name);
        if (value == null || value.isBlank()) throw new IllegalArgumentException("Set -D" + name);
        return Path.of(value);
    }
}
