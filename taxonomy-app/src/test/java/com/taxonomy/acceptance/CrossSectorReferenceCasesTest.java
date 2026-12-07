package com.taxonomy.acceptance;

import com.taxonomy.dto.DeferredDesignChoice;
import com.taxonomy.dto.RequirementEvidenceRegister;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** Source retention in the native snapshot schema; substantive judgments require an independent review of a run. */
class CrossSectorReferenceCasesTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void independentlyReviewedFinancialCaseRetainsItsFrozenInputAndOracle() throws Exception {
        Path docs = docs();
        var input = Files.readAllBytes(docs.resolve("cross-sector-acceptance/inputs/FIBF-001.txt"));
        var oracleBytes = Files.readAllBytes(docs.resolve("reference-path-oracles/FIBF-001.json"));
        assertThat(ReferenceBudgetEvaluation.digest(oracleBytes))
                .isEqualTo("d48d3f4c2788dcf5c02aa0cc354f9f39bd6a9b08f977024e40355fb1d00355d3");
        var oracle = JSON.readTree(oracleBytes);
        assertThat(ReferenceBudgetEvaluation.digest(input)).isEqualTo(oracle.required("sourceSha256").asString());
        String source = new String(input, java.nio.charset.StandardCharsets.UTF_8);
        for (var criterion : oracle.required("criteria")) {
            if (criterion.has("sourceQuote")) assertThat(source).containsOnlyOnce(criterion.required("sourceQuote").asString());
        }
        var decision = oracle.required("expectedSourceDecision");
        assertThat(source.substring(decision.required("start").asInt(), decision.required("end").asInt()))
                .isEqualTo(decision.required("quote").asString());
    }

    private static Path docs() {
        Path path = Path.of("docs/testing");
        return Files.isDirectory(path) ? path : Path.of("..").resolve(path);
    }

    @ParameterizedTest
    @ValueSource(strings = {"RET-001", "PRUEF-001", "KAL-001"})
    void originalDutiesRemainSearchableAndTheRegisterRecordsTheIndependentlySpecifiedDecision(String id) throws Exception {
        Path docs = docs();
        var oracle = JSON.readTree(docs.resolve("reference-path-oracles/" + id + ".json").toFile());
        String original = Files.readString(docs.resolve("cross-sector-acceptance/inputs/" + id + ".txt"));
        var evidence = RequirementEvidenceRegister.freeze(original, Map.of(), null, "");
        evidence.requireSource(original);
        var persisted = JSON.readTree(JSON.writeValueAsBytes(evidence));
        assertThat(oracle.path("caseId").asString()).isEqualTo(id);
        assertThat(persisted.path("sourceSha256")).isEqualTo(oracle.required("sourceSha256"));

        var decision = oracle.required("expectedSourceDecision");
        int start = decision.required("start").asInt(), end = decision.required("end").asInt();
        String deferred = decision.required("quote").asString();
        assertThat(original.substring(start, end)).isEqualTo(deferred);
        assertThat(persisted.at("/outcomeTrace/sourceDecisions").valueStream().toList()).containsExactly(decision);

        var searchable = DeferredDesignChoice.catalogueWording(original);
        var paths = new HashSet<String>();
        var duties = new HashSet<String>();
        for (var criterion : oracle.required("criteria")) {
            var criterionId = criterion.required("id").asString();
            assertThat(criterion.required("description").asString()).isNotBlank();
            assertThat(criterion.required("positiveWitness").asString()).isNotBlank();
            assertThat(criterion.required("counterexample").asString()).isNotBlank();
            if ("PATH".equals(criterion.required("kind").asString())) {
                assertThat(paths.add(criterionId)).isTrue();
            } else {
                assertThat(criterion.required("kind").asString()).isEqualTo("DUTY");
                assertThat(duties.add(criterionId)).isTrue();
                var quote = criterion.required("sourceQuote").asString();
                assertThat(original).containsOnlyOnce(quote);
                if (!quote.equals(deferred)) assertThat(searchable).contains(quote);
            }
        }
        assertThat(duties).hasSize(6).doesNotContainAnyElementsOf(paths);
        assertThat(paths).hasSize(2).containsExactlyInAnyOrder(oracle.at("/benchmarkPaths/main").asString(),
                oracle.at("/benchmarkPaths/exception").asString());
    }
}
