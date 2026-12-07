package com.taxonomy.analysis.relations;

import com.taxonomy.catalog.snapshot.CatalogueSourceIdentity;
import com.taxonomy.catalog.snapshot.RetainedCataloguePreview;
import com.taxonomy.catalog.snapshot.SemanticCataloguePreview;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/** Measures the deep admission's note lookup separately from scoring, inference and HTTP. */
class CatalogueScopeNotesMeasurementTest {
    @Test
    @EnabledIfSystemProperty(named = "scopeNotesMeasurementFile", matches = ".+")
    void measurePublishedCatalogueLookup() throws Exception {
        var source = new CatalogueSourceIdentity("civic", "desk", "design", "a".repeat(40), "a".repeat(64));
        String revision = "00000000-0000-0000-0000-000000000001";
        var archive = AdministrativeFragmentFactorialTest.archive();
        var catalogue = new RetainedCataloguePreview(archive, mock(SemanticCataloguePreview.class));
        long start = System.nanoTime();
        var selection = catalogue.open(source, revision);
        long firstOpen = System.nanoTime() - start;
        var codes = new LinkedHashSet<>(Set.of("CR-1004", "CI-1013", "UA-1066", "IP-2015"));
        selection.snapshots().stream().flatMap(root -> root.nodes().stream()).map(node -> node.code())
                .sorted().filter(code -> !codes.contains(code)).limit(44).forEach(codes::add);
        var admitted = Set.copyOf(codes);
        assertThat(admitted).hasSize(48);
        var expected = selection.scopeNotes(admitted);
        assertThat(expected).containsKeys("CR-1004", "CI-1013", "UA-1066", "IP-2015");
        int batch = 100;
        long[] samples = new long[50];
        int observed = 0;
        for (int i = -10; i < samples.length; i++) {
            start = System.nanoTime();
            for (int j = 0; j < batch; j++) observed += selection.scopeNotes(admitted).size();
            if (i >= 0) samples[i] = (System.nanoTime() - start) / batch;
        }
        assertThat(observed).isEqualTo(60 * batch * expected.size());
        Arrays.sort(samples);
        var metrics = Map.of("unit", "nanoseconds", "firstOpen", firstOpen, "p50BatchMean", samples[24],
                "p95BatchMean", samples[47], "batchSize", batch, "measuredBatches", samples.length,
                "warmupBatches", 10, "admitted", admitted.stream().sorted().toList(), "notes", expected);
        Files.writeString(Path.of(System.getProperty("scopeNotesMeasurementFile")),
                JsonMapper.builder().build().writerWithDefaultPrettyPrinter().writeValueAsString(metrics));
    }
}
