package com.taxonomy.portfolio.service;

import com.taxonomy.analysis.service.LlmTransportMeter;
import com.taxonomy.portfolio.dto.RequirementIntakeDtos.Candidate;
import com.taxonomy.portfolio.dto.RequirementIntakeDtos.Classification;
import com.taxonomy.portfolio.dto.RequirementIntakeDtos.Status;
import com.taxonomy.portfolio.service.RequirementIntakeCorpusTest.Corpus;
import com.taxonomy.portfolio.service.RequirementIntakeCorpusTest.Example;
import com.taxonomy.portfolio.service.RequirementIntakeCorpusTest.Observation;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Paired, read-only analysis of the opt-in intake runs. No calls to providers or project mutations. */
final class IntakeBenchmark {
    static final ObjectMapper JSON = new ObjectMapper();
    record Rates(BigDecimal inputEurPerMillion, BigDecimal outputEurPerMillion) {
        Rates {
            require(inputEurPerMillion != null && outputEurPerMillion != null
                    && inputEurPerMillion.signum() >= 0 && outputEurPerMillion.signum() >= 0, "Invalid rates");
        }
    }
    record Decision(String sha256, String candidateId, String reviewer, Instant reviewedAt,
                    Boolean accepted, String reason) {}
    record Review(Rates rates, List<Decision> decisions) {}
    record Usage(int calls, int measuredCalls, Long inputTokens, Long outputTokens, BigDecimal estimatedEur) {}
    record Acceptance(int suggested, int reviewed, Integer accepted, List<Decision> decisions) {}
    record Metrics(String kind, int positives, int top1, int top3, int top5, int supportingQuotes,
                   int negatives, Integer falseSuggestions, Integer negativesWithFalseSuggestions) {}
    record Case(String id, Status status, String code, String sha256, String sourceId, Classification classification,
                Integer visibleRank, boolean identityPreserved, boolean supportingQuotes, Integer falseSuggestions,
                long elapsedMillis, List<String> suggestionIds) {}
    record Run(String model, String provider, int complete, long medianMillis, long p95Millis, Rates rates,
               Usage usage, Acceptance humanReuse, List<Metrics> pairedScores, List<Case> cases) {}
    record Comparison(String corpusSha256, int corpusSize, int selected, int pairedComplete, Run baseline, Run reference,
                      RequirementChangeImpactCorpusTest.Report recordedDependencyImpact) {}
    record Sample(Observation row, String sha256) {
        boolean complete() { return row.status() == Status.COMPLETE; }
        String id() { return row.example().id(); }
        Case summary() {
            return new Case(id(), row.status(), row.code(), sha256, row.candidate().id(), row.actual(),
                    row.rank(), row.identityPreserved(), row.evidence(), row.falseMatches(), row.elapsedMillis(),
                    row.suggestions().stream().map(Candidate::id).toList());
        }
    }

    static Comparison compare(Path baseline, Path reference) throws IOException {
        Corpus corpus = RequirementIntakeCorpusTest.readCorpus();
        var selection = RequirementIntakeCorpusTest.selectedLiveCases(corpus);
        var a = read(baseline, corpus, selection);
        var b = read(reference, corpus, selection);
        var paired = new HashSet<String>();
        for (int i = 0; i < a.size(); i++) {
            var left = a.get(i);
            var right = b.get(i);
            require(left.row().candidate().contentHash().equals(right.row().candidate().contentHash()),
                    "Different source content for " + left.id());
            if (left.complete() && right.complete()) paired.add(left.id());
        }
        var first = summarize(a, paired, review(baseline));
        var second = summarize(b, paired, review(reference));
        require(!first.model().equals(second.model()), "Choose distinct model IDs");
        return new Comparison(corpus.sha256(),
                corpus.cases().size(), selection.size(), paired.size(), first, second,
                RequirementChangeImpactCorpusTest.measure());
    }

    private static Review review(Path run) throws IOException {
        var path = run.resolve("review.json");
        return Files.exists(path) ? JSON.readValue(path.toFile(), Review.class) : new Review(null, List.of());
    }

    static List<Sample> read(Path directory, Corpus corpus, List<Example> selection) throws IOException {
        var live = directory.resolve("live");
        try (var files = Files.list(live)) {
            require(files.filter(path -> path.toString().endsWith(".json")).count() == selection.size(),
                    "Run must contain exactly the selected cases in " + live);
        }
        var result = new ArrayList<Sample>();
        String digest = corpus.sha256();
        for (var example : selection) {
            String raw = Files.readString(live.resolve(example.id() + ".json"));
            var row = JSON.readValue(raw, Observation.class);
            require(digest.equals(row.corpusSha256()), "Missing or different capture-time corpus for " + example.id());
            var source = row.candidate();
            require(example.equals(row.example()) && row.status() != null && row.retrieved() && row.identityPreserved()
                    && source != null && example.candidateKind().equals(source.kind())
                    && RequirementIntakeCorpusTest.expectedIdentity(corpus, example, source)
                    && row.actual() == source.classification()
                    && row.evidence() == RequirementIntakeCorpusTest.hasSupportingQuotes(example, source)
                    && row.elapsedMillis() >= 0 && !row.attempts().isEmpty()
                    && row.attempts().stream().allMatch(call -> call.source() == LlmTransportMeter.Source.HTTP),
                    "Missing HTTP evidence, stale fixture or inconsistent source for " + example.id());
            if (row.status() == Status.COMPLETE) {
                var ids = row.suggestions().stream().map(Candidate::id).toList();
                int rank = ids.indexOf(source.id()) + 1;
                int falseMatches = (int) row.suggestions().stream().filter(c -> example.candidateKind().equals(c.kind())).count();
                require(row.actual() != null && ids.size() == new HashSet<>(ids).size()
                        && (rank == 0 ? row.actual() == Classification.NONE && row.rank() == null
                                      : Objects.equals(rank, row.rank()) && row.suggestions().get(rank - 1).equals(source))
                        && Objects.equals(row.falseMatches(), example.positive() ? null : Integer.valueOf(falseMatches)),
                        "Inconsistent complete result for " + example.id());
            }
            result.add(new Sample(row, RequirementIntakeService.inputHash(raw)));
        }
        return result;
    }

    static Run summarize(List<Sample> samples, Set<String> paired, Review review) {
        var first = samples.getFirst().row();
        require(first.model() != null && !first.model().isBlank() && first.provider() != null
                && samples.stream().allMatch(s -> first.model().equals(s.row().model())
                        && first.provider().equals(s.row().provider())), "Missing or mixed model/provider");
        var times = samples.stream().mapToLong(s -> s.row().elapsedMillis()).sorted().toArray();
        var rows = samples.stream().filter(s -> s.complete() && paired.contains(s.id())).map(Sample::row).toList();
        var scores = List.of("ALL", "REQUIREMENT", "ARCHITECTURE_ELEMENT", "ARCHITECTURE_RELATION").stream()
                .map(kind -> score(kind, rows)).toList();
        int complete = (int) samples.stream().filter(Sample::complete).count();
        return new Run(first.model(), first.provider(), complete, times[(times.length - 1) / 2],
                times[(95 * times.length - 1) / 100], review.rates(), usage(samples, review.rates()),
                acceptance(samples, review.decisions()), scores, samples.stream().map(Sample::summary).toList());
    }

    static Metrics score(String kind, List<Observation> rows) {
        int positive = 0, one = 0, three = 0, five = 0, evidence = 0, negative = 0, errors = 0, affected = 0;
        for (var row : rows) {
            if (!"ALL".equals(kind) && !kind.equals(row.example().candidateKind())) continue;
            if (row.example().positive()) {
                positive++;
                if (row.evidence()) evidence++;
                if (!row.classified() || row.rank() == null) continue;
                if (row.rank() <= 1) one++;
                if (row.rank() <= 3) three++;
                if (row.rank() <= 5) five++;
            } else {
                negative++;
                errors += row.falseMatches();
                if (row.falseMatches() > 0) affected++;
            }
        }
        return new Metrics(kind, positive, one, three, five, evidence, negative,
                negative == 0 ? null : errors, negative == 0 ? null : affected);
    }

    static Usage usage(List<Sample> samples, Rates rates) {
        int calls = 0, measured = 0;
        long input = 0, output = 0;
        for (var sample : samples) {
            for (var call : sample.row().attempts()) {
                calls++;
                var usage = call.usage();
                if (usage == null || usage.invalid() || usage.inputTokens() == null || usage.outputTokens() == null) continue;
                measured++;
                input = Math.addExact(input, usage.inputTokens());
                output = Math.addExact(output, usage.outputTokens());
            }
        }
        if (measured != calls || calls == 0) return new Usage(calls, measured, null, null, null);
        var cost = rates == null ? null : rates.inputEurPerMillion().multiply(BigDecimal.valueOf(input))
                .add(rates.outputEurPerMillion().multiply(BigDecimal.valueOf(output))).movePointLeft(6);
        return new Usage(calls, measured, input, output, cost);
    }

    static Acceptance acceptance(List<Sample> samples, List<Decision> decisions) {
        record Key(String sha256, String candidateId) {}
        var pending = new HashSet<Key>();
        for (var sample : samples) {
            if (!sample.complete()) continue;
            for (var suggestion : sample.row().suggestions()) pending.add(new Key(sample.sha256(), suggestion.id()));
        }
        int suggested = pending.size(), accepted = 0;
        for (var decision : decisions) {
            require(decision.reviewer() != null && !decision.reviewer().isBlank() && decision.reviewedAt() != null
                    && decision.reason() != null && !decision.reason().isBlank() && decision.accepted() != null
                    && pending.remove(new Key(decision.sha256(), decision.candidateId())),
                    "Unattributed, stale, unknown or duplicate review decision");
            if (decision.accepted()) accepted++;
        }
        return new Acceptance(suggested, decisions.size(), decisions.isEmpty() ? null : accepted, decisions);
    }

    private static void require(boolean valid, String message) {
        if (!valid) throw new IllegalArgumentException(message);
    }
}
