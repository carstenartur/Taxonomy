package com.taxonomy.portfolio.service;

import com.taxonomy.dsl.command.ArchitectureSemanticPatch;
import com.taxonomy.dsl.requirements.RequirementRealization;
import com.taxonomy.dsl.requirements.RequirementRealization.State;
import com.taxonomy.dsl.requirements.RequirementTrace;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

/** Reassessment of recorded dependencies, independent of provider suggestions or human acceptance rates. */
class RequirementChangeImpactCorpusTest {
    private static final String ISSUE = "BUILD__ISSUE";
    private static final String NUMBER = "BUILD__NUMBER";
    private static final String PARKING = "TRAFFIC__PARKING";
    private static final List<String> REQUIREMENTS = List.of(ISSUE, NUMBER, PARKING);
    private static final String RELATION = "relation:building-kiosk USES permit-sequence";
    private static final String SOURCE = "element:building-kiosk";
    private static final String TARGET = "element:permit-sequence";
    private static final String REGISTER = "element:parking-permit-register";

    record Observation(String id, List<String> changes, List<String> expected, List<String> actual) {}
    record Report(int tp, int fp, int fn, int tn, int exactCases, List<String> requirements, List<Observation> cases) {}

    @Test
    void measuresWhichReviewedRequirementsMustBeReopened() throws IOException {
        var report = measure();
        var directory = Files.createDirectories(Path.of("target", "intake-evaluation"));
        Files.writeString(directory.resolve("impact.json"),
                new ObjectMapper().writerWithDefaultPrettyPrinter().writeValueAsString(report), StandardCharsets.UTF_8);
        assertThat(report.cases()).allSatisfy(row -> assertThat(row.actual()).as(row.id()).isEqualTo(row.expected()));
    }

    static Report measure() throws IOException {
        String base;
        try (var stream = RequirementChangeImpactCorpusTest.class.getResourceAsStream("/intake/architecture-reuse-source.taxdsl")) {
            base = new String(Objects.requireNonNull(stream).readAllBytes(), StandardCharsets.UTF_8);
        }
        // The persisted relation review explicitly binds both endpoints, as supplied by the editor.
        base = reviewed(base, ISSUE, "The walk-in kiosk shall obtain a case number from the sequence service.",
                List.of(RELATION, SOURCE, TARGET));
        base = reviewed(base, NUMBER, "Assign sequential identifiers to building applications.", List.of(TARGET));
        base = reviewed(base, PARKING, "Look up residential parking permits by registration.", List.of(REGISTER));
        var blocks = ArchitectureSemanticPatch.index(base);
        String renumbered = base.replace("Allocates sequential identifiers", "Allocates random identifiers");
        String relation = base.replaceFirst("(relation building-kiosk USES permit-sequence \\{\\s+status: )accepted;",
                "$1proposed;");
        String revised = revise(base, ISSUE, "The kiosk shall request a new case number only after payment.");
        var observations = List.of(
                observe("unchanged", base, base, List.of()),
                observe("format-only", base, base.replace("  title:", "    title:"), List.of()),
                observe("unrelated", base, base.replace("Library returns sorter", "Book sorter"),
                        List.of("element:library-returns-sorter")),
                observe("new-text", base, revised, List.of("requirement:" + ISSUE), ISSUE),
                observe("source-endpoint", base, base.replace("Building application kiosk", "Building desk"),
                        List.of(SOURCE), ISSUE),
                observe("shared-target", base, renumbered, List.of(TARGET), ISSUE, NUMBER),
                observe("relation-status", base, relation, List.of(RELATION), ISSUE),
                observe("relation-deletion", base, ArchitectureSemanticPatch.replace(base, blocks.get(RELATION), null),
                        List.of(RELATION), ISSUE),
                observe("two-projects", base, renumbered.replace("by vehicle registration", "by permit ID"),
                        List.of(TARGET, REGISTER), ISSUE, NUMBER, PARKING));

        int tp = 0, fp = 0, fn = 0, tn = 0, exact = 0;
        for (var observation : observations) {
            if (observation.actual().equals(observation.expected())) exact++;
            for (String id : REQUIREMENTS) {
                boolean detected = observation.actual().contains(id);
                if (observation.expected().contains(id)) {
                    if (detected) tp++;
                    else fn++;
                } else if (detected) fp++;
                else tn++;
            }
        }
        return new Report(tp, fp, fn, tn, exact, REQUIREMENTS, observations);
    }

    private static Observation observe(String id, String before, String after, List<String> changes, String... expected) {
        var diff = ArchitectureSemanticPatch.between(before, after).stream()
                .map(ArchitectureSemanticPatch.BlockChange::id).toList();
        assertThat(diff).as("semantic changes for %s", id).containsExactlyInAnyOrderElementsOf(changes);
        var blocks = ArchitectureSemanticPatch.index(after);
        var affected = new ArrayList<String>();
        for (String requirement : REQUIREMENTS) {
            var assessment = RequirementRealization.evaluate(blocks, requirement);
            assertThat(assessment.state()).as("%s, %s", id, requirement).isIn(State.COMPLETE, State.REVIEW_REQUIRED);
            if (assessment.state() == State.REVIEW_REQUIRED) affected.add(requirement);
        }
        return new Observation(id, diff, List.of(expected), List.copyOf(affected));
    }

    private static String reviewed(String source, String id, String text, List<String> dependencies) {
        var review = new RequirementRealization.Review(1, RequirementRealization.textHash(text), "COMPLETE",
                "REVIEW", "fixture", Instant.EPOCH, "Test fixture for dependency changes", dependencies);
        return RequirementRealization.record(source + "\n" + requirement(id, text, 1), id, review);
    }

    private static String revise(String source, String id, String text) {
        var key = "requirement:" + id;
        var existing = ArchitectureSemanticPatch.index(source).get(key);
        var updated = ArchitectureSemanticPatch.index(requirement(id, text, 2)).get(key);
        return ArchitectureSemanticPatch.replace(source, existing,
                RequirementTrace.retain(RequirementRealization.retain(updated, existing), existing));
    }

    private static String requirement(String id, String text, int version) {
        String[] parts = id.split("__");
        return """
                requirement %s {
                  title: "%s";
                  text: "%s";
                  x-project-key: "%s";
                  x-requirement-key: "%s";
                  x-version: %d;
                  x-content-hash: "%s";
                }
                """.formatted(id, parts[1], text, parts[0], parts[1], version, RequirementRealization.textHash(text));
    }
}
