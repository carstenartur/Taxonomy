package com.taxonomy.acceptance;

import com.taxonomy.dto.RequirementEvidenceRegister;
import com.taxonomy.dto.RequirementDuty;
import com.taxonomy.dto.SourceProcessReview;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

import static org.assertj.core.api.Assertions.assertThat;

/** Checks the native report with the requirements reserved before the live responder saw the case. */
class SourceProcessHandoffAcceptanceTest {
    @Test
    void preservedReportSeparatesTheBusinessPathsFromVerifiedCatalogueRelationships() throws Exception {
        Path docs = Path.of("docs/testing/cross-sector-acceptance");
        if (!Files.isDirectory(docs)) docs = Path.of("..").resolve(docs);
        var json = JsonMapper.builder().build();
        var evidence = docs.resolve("source-process");
        var criteria = json.readTree(evidence.resolve("SEAL-003-criteria.json").toFile());
        String original = Files.readString(docs.resolve("inputs/SEAL-003.txt"));
        try (var stream = new GZIPInputStream(Files.newInputStream(evidence.resolve("SEAL-003-report.json.gz")))) {
            var report = json.readTree(stream);
            assertThat(report.required("requirement").asString()).isEqualTo(original);
            var register = json.treeToValue(report.required("requirementEvidence"), RequirementEvidenceRegister.class);
            register.requireSource(original);
            var derived = RequirementEvidenceRegister.freeze(original, Map.of(), null, "").getSourceProcessReview();
            JsonNode projected = json.valueToTree(derived);
            assertThat(projected).isEqualTo(report.at("/requirementEvidence/sourceProcessReview"));
            var steps = derived.clauses();
            assertThat(steps).extracting(SourceProcessReview.Clause::kind).containsExactly(
                    SourceProcessReview.Kind.TRANSFER, SourceProcessReview.Kind.CONDITION, SourceProcessReview.Kind.OTHERWISE);
            assertThat(steps.get(1).condition().text(original)).isEqualTo(criteria.required("condition").asString());
            assertThat(steps.getLast().alternativeTo()).isEqualTo(steps.get(1).span().start());
            var names = List.of("common", "normal", "exception");
            for (int index = 0; index < names.size(); index++) {
                var expected = criteria.required(names.get(index)).valueStream().map(node -> node.asString()).toList();
                var handoff = steps.get(index).transfer();
                assertThat(List.of(handoff.sender(), handoff.object(), handoff.recipient()))
                        .extracting(range -> range.text(original).replaceFirst("(?i)^the ", ""))
                        .containsExactlyElementsOf(expected);
            }
            assertThat(register.getOutcomeTrace().outcomes()).isEmpty();
            assertThat(register.getOutcomeTrace().sourceDecisions()).extracting(d -> d.quote())
                    .contains(criteria.required("open").asString());
            assertThat(register.duties()).anyMatch(d -> d.span().exactText().equals(criteria.required("forbidden").asString())
                    && d.kind() == RequirementDuty.Kind.PROHIBITION
                    && d.state() == RequirementDuty.State.OPEN);
        }
    }
}
