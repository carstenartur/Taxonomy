package com.taxonomy.portfolio.service;

import com.taxonomy.analysis.service.LlmTransportMeter;
import com.taxonomy.portfolio.dto.RequirementIntakeDtos.Candidate;
import com.taxonomy.portfolio.dto.RequirementIntakeDtos.Classification;
import com.taxonomy.portfolio.dto.RequirementIntakeDtos.Status;
import com.taxonomy.portfolio.service.IntakeBenchmark.Decision;
import com.taxonomy.portfolio.service.IntakeBenchmark.Rates;
import com.taxonomy.portfolio.service.IntakeBenchmark.Sample;
import com.taxonomy.portfolio.service.RequirementIntakeCorpusTest.Example;
import com.taxonomy.portfolio.service.RequirementIntakeCorpusTest.Observation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class IntakeBenchmarkTest {
    private static final Rates RATES = new Rates(BigDecimal.ONE, BigDecimal.TEN);
    private static final LlmTransportMeter.Usage TOKENS = new LlmTransportMeter.Usage(100L, 10L, 110L, null, null, false);

    @Test
    void reportsOnlyPairedOutcomesButCountsAllAttemptsIncludingFailures() throws IOException {
        var rows = List.of(sample("hit", Status.COMPLETE, true, TOKENS),
                sample("hard-negative", Status.COMPLETE, false, TOKENS),
                sample("unpaired", Status.COMPLETE, true, TOKENS),
                sample("failure", Status.PARTIAL, true, null));
        var run = IntakeBenchmark.summarize(rows, Set.of("hit", "hard-negative"),
                new IntakeBenchmark.Review(RATES, List.of()));
        assertThat(run.complete()).isEqualTo(3);
        assertThat(run.pairedScores().getFirst()).isEqualTo(new IntakeBenchmark.Metrics("ALL", 1, 0, 1, 1, 1, 1, 2, 1));
        assertThat(run.pairedScores().getLast().falseSuggestions()).isNull();
        assertThat(run.humanReuse().accepted()).isNull();
        assertThat(run.usage()).isEqualTo(new IntakeBenchmark.Usage(4, 3, null, null, null));
        assertThat(IntakeBenchmark.usage(rows.subList(0, 2), RATES).estimatedEur()).isEqualByComparingTo("0.0004");
        assertThat(IntakeBenchmark.usage(rows.subList(0, 2), null).estimatedEur()).isNull();

        String root = System.getProperty("taxonomy.intake.compareDirectory");
        if (root != null) {
            var report = IntakeBenchmark.compare(Path.of(root, "baseline"), Path.of(root, "reference"));
            var output = Files.createDirectories(Path.of("target", "intake-evaluation")).resolve("comparison.json");
            Files.writeString(output, IntakeBenchmark.JSON.writerWithDefaultPrettyPrinter().writeValueAsString(report));
            assertThat(report.pairedComplete()).as("Incomplete pairs in %s", output).isEqualTo(report.selected());
            assertThat(report.recordedDependencyImpact().exactCases()).isEqualTo(report.recordedDependencyImpact().cases().size());
        }
    }

    @Test
    void checksRawObservationsAgainstTheVersionedSource(@TempDir Path run) throws IOException {
        var corpus = RequirementIntakeCorpusTest.readCorpus();
        var example = corpus.cases().getFirst();
        var original = corpus.requirements().requirements().stream().filter(r -> r.key().equals(example.key()))
                .findFirst().orElseThrow();
        var source = new Candidate("requirement:" + original.id(), "REQUIREMENT", "intake-home", null, "draft",
                1L, "INTAKE", original.id(), original.versionId(), original.key(), original.key(), original.text(),
                RequirementIntakeService.inputHash(original.text()), Classification.DUPLICATE, "Same text",
                List.of(original.text()), List.of());
        var row = new Observation(corpus.sha256(), example, Status.COMPLETE, null, "CUSTOM_OPENAI", "test", source,
                source.classification(), 1, true, true, true, null, List.of(source),
                sample("transport", Status.COMPLETE, true, TOKENS).row().attempts(), 13);
        var file = Files.createDirectory(run.resolve("live")).resolve(example.id() + ".json");
        String raw = IntakeBenchmark.JSON.writeValueAsString(row);
        Files.writeString(file, raw);
        var result = IntakeBenchmark.read(run, corpus, List.of(example));
        assertThat(result).containsExactly(new Sample(row, RequirementIntakeService.inputHash(raw)));
        // The labelled ALARM source stays identical while a different candidate changes.
        var other = new RequirementIntakeCorpusTest.Corpus(corpus.requirements(), corpus.architecture(),
                corpus.sourceDsl().replace("Library returns sorter", "Book sorter"));
        assertThat(other.sha256()).isNotEqualTo(corpus.sha256());
        assertThatIllegalArgumentException().isThrownBy(() -> IntakeBenchmark.read(run, other, List.of(example)))
                .withMessageContaining("capture-time corpus");
        Files.writeString(file, raw.replace("\"corpusSha256\":\"" + corpus.sha256() + "\",", ""));
        assertThatIllegalArgumentException().isThrownBy(() -> IntakeBenchmark.read(run, corpus, List.of(example)))
                .withMessageContaining("capture-time corpus");
        Files.writeString(file, raw.replace("intake-home", "other-tenant"));
        assertThatIllegalArgumentException().isThrownBy(() -> IntakeBenchmark.read(run, corpus, List.of(example)));
        Files.writeString(file, raw.replace("\"HTTP\"", "\"RECORDING_REPLAY\""));
        assertThatIllegalArgumentException().isThrownBy(() -> IntakeBenchmark.read(run, corpus, List.of(example)));
    }

    @Test
    void requiresAnExplicitDecisionBoundToTheSpecificSuggestionAndRun() {
        var samples = List.of(sample("hit", Status.COMPLETE, true, TOKENS));
        var decision = new Decision("hit", "requirement:1", "reviewer", Instant.EPOCH, true, "Reuse existing source");
        var accepted = IntakeBenchmark.acceptance(samples, List.of(decision));
        assertThat(accepted.accepted()).isOne();
        assertThat(accepted.reviewed()).isOne();
        assertThatIllegalArgumentException().isThrownBy(() -> IntakeBenchmark.acceptance(samples, List.of(decision, decision)));
        assertThatIllegalArgumentException().isThrownBy(() -> IntakeBenchmark.acceptance(
                List.of(sample("other", Status.COMPLETE, true, TOKENS)), List.of(decision)));
        assertThatIllegalArgumentException().isThrownBy(() -> IntakeBenchmark.acceptance(
                List.of(sample("hit", Status.PARTIAL, true, TOKENS)), List.of(decision)));
    }

    private static Sample sample(String id, Status status, boolean positive, LlmTransportMeter.Usage usage) {
        var example = new Example(id, null, "A", positive ? Classification.DUPLICATE : Classification.NONE,
                "A", "A", "A");
        var source = new Candidate("requirement:1", "REQUIREMENT", "repo", null, "draft", 1L, "P", 1L,
                1L, "A", "A", "A", "hash", Classification.DUPLICATE, "Same text", List.of("A"), List.of(), null, null);
        var call = new LlmTransportMeter.Observation(id, "CUSTOM_OPENAI", LlmTransportMeter.Source.HTTP, 0,
                200, LlmTransportMeter.Outcome.RESPONSE, 12, usage);
        return new Sample(new Observation("test-digest", example, status, null, call.provider(), "test", source, source.classification(),
                2, true, true, positive, positive ? null : 2, List.of(source), List.of(call), 13), id);
    }
}
