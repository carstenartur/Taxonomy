package com.taxonomy.catalog.relations;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.IntUnaryOperator;

import static org.assertj.core.api.Assertions.assertThat;

/** Opt-in Maven probe: -Dtest=BundledCatalogueRelationsBenchmark. Excludes workbook I/O, SQL and ranking. */
class BundledCatalogueRelationsBenchmark {
    @Test
    void measuresFreshBindingAndWarmEndpointSelection() throws IOException {
        var captures = List.of(BundledCatalogueRelationsTest.capture(true), BundledCatalogueRelationsTest.capture(true));
        int count = BundledCatalogueRelations.read(captures.getFirst()).orElseThrow().hypotheses().size();
        // The one-entry cache misses on each alternating retained generation, including the first measured call.
        measure("bind", 8, 31, count, i -> BundledCatalogueRelations.read(captures.get(i % 2))
                .orElseThrow().hypotheses().size());
        var roots = captures.getFirst();
        var calendar = Set.of("UA-1168");
        int incident = BundledCatalogueRelations.read(roots, calendar, null).orElseThrow().hypotheses().size();
        measure("incident-UA-1168", 2_000, 10_001, incident,
                i -> BundledCatalogueRelations.read(roots, calendar, null).orElseThrow().hypotheses().size());
    }

    private static void measure(String name, int warmup, int samples, int expected, IntUnaryOperator select) {
        var elapsed = new long[samples];
        long total = 0;
        for (int i = 0; i < warmup + samples; i++) {
            long start = System.nanoTime();
            int selected = select.applyAsInt(i);
            long duration = System.nanoTime() - start;
            if (i >= warmup) {
                elapsed[i - warmup] = duration;
                total += selected;
            }
        }
        assertThat(total).isEqualTo((long) expected * samples);
        Arrays.sort(elapsed);
        System.out.printf(Locale.ROOT, "%s pairs=%d samples=%d median_us=%.3f p95_us=%.3f%n",
                name, expected, samples, elapsed[samples / 2] / 1000.0,
                elapsed[(int) Math.ceil(samples * .95) - 1] / 1000.0);
    }
}
