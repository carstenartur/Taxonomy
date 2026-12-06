package com.taxonomy.acceptance;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;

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
        if (System.getProperty("taxonomy.reference.baselineSeries") != null) {
            var baseline = ReferenceBudgetEvaluation.evaluate(requiredPath("taxonomy.reference.baselineSeries"),
                    requiredPath("taxonomy.reference.oracle"));
            if (System.getProperty("taxonomy.reference.baselineSpool") != null) {
                ReferenceRelayEvidence.attach(baseline, requiredPath("taxonomy.reference.baselineSeries"),
                        requiredPath("taxonomy.reference.baselineSpool"), requiredPath("taxonomy.reference.source"));
            }
            result = compare(baseline, result);
        }
        Files.write(requiredPath("taxonomy.reference.output"), JsonMapper.builder().build()
                .writerWithDefaultPrettyPrinter().writeValueAsBytes(result), StandardOpenOption.CREATE_NEW);
    }

    static ObjectNode compare(ObjectNode baseline, ObjectNode candidate) {
        var paired = JsonMapper.builder().build().createObjectNode();
        if (!baseline.required("oracleSha256").equals(candidate.required("oracleSha256"))
                || !baseline.required("caseId").equals(candidate.required("caseId"))) {
            throw new IllegalArgumentException("Compare the same case under the same independent oracle");
        }
        if (!baseline.required("submittedAnalysisSettings").equals(candidate.required("submittedAnalysisSettings"))) {
            throw new IllegalArgumentException("Submitted native analysis settings differ");
        }
        JsonNode old = baseline.required("observations").valueStream().reduce((a, b) -> b).orElseThrow();
        JsonNode current = candidate.required("observations").valueStream().reduce((a, b) -> b).orElseThrow();
        for (String key : List.of("sourceSha256", "taxonomyFingerprint", "provider", "model", "analysisScope", "callsPerSlice", "maxTotalCalls")) {
            if (!old.required(key).equals(current.required(key))) {
                throw new IllegalArgumentException("Native run settings differ: " + key);
            }
        }
        if (old.required("snapshotId").equals(current.required("snapshotId"))) {
            throw new IllegalArgumentException("The comparison needs independently executed snapshots");
        }
        paired.set("baseline", baseline);
        paired.set("candidate", candidate);
        return paired;
    }

    private static Path requiredPath(String name) {
        String value = System.getProperty(name);
        if (value == null || value.isBlank()) throw new IllegalArgumentException("Set -D" + name);
        return Path.of(value);
    }
}
