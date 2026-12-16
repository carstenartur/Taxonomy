package com.taxonomy.relations.service;

import org.apache.lucene.index.VectorSimilarityFunction;
import org.junit.jupiter.api.Test;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Random;
import java.util.stream.IntStream;
import static org.assertj.core.api.Assertions.*;

class BranchGraphVectorIndexTest {
    @Test void reopensAStoredNativeGenerationAndSearchesEachDocumentTypeIndependently() throws IOException {
        BranchGraphVectorIndex.Archive bytes;
        try (var writer = new BranchGraphVectorIndex.Builder("a-main")) {
            writer.node("{\"code\":\"A\"}", "node text", vector(0));
            writer.node("{\"code\":\"B\"}", "node text", vector(1));
            writer.relation("CP", "IP", "CP", "SUPPORTS", "relation text", vector(1));
            bytes = writer.finish();
        }
        var hits = BranchGraphVectorIndex.search(bytes, vector(1), 1, 2);
        assertThat(hits.nodes()).containsExactly("{\"code\":\"B\"}");
        assertThat(hits.relations()).containsExactly(new BranchGraphVectorIndex.RelationHit("CP", "SUPPORTS"));
        assertThatThrownBy(() -> BranchGraphVectorIndex.search(
                new BranchGraphVectorIndex.Archive(bytes.bytes(), 3, 1, "a-main"), vector(1), 2, 2))
                .isInstanceOf(IOException.class);
    }

    @Test void limitingTheVisibleResultsKeepsTheNearestNodesAndRelationFacets() throws IOException {
        var random = new Random(42);
        var vectors = new ArrayList<float[]>();
        BranchGraphVectorIndex.Archive archive;
        try (var writer = new BranchGraphVectorIndex.Builder("rank-test")) {
            for (int i = 0; i < 256; i++) {
                var value = randomVector(random);
                vectors.add(value);
                writer.node("node-" + i, "text", value);
                writer.relation("source", "target", "root-" + i, "USES", "text", value);
            }
            archive = writer.finish();
        }
        var query = randomVector(random);
        var nearest = IntStream.range(0, vectors.size()).boxed()
                .sorted(Comparator.<Integer>comparingDouble(i ->
                        VectorSimilarityFunction.COSINE.compare(vectors.get(i), query)).reversed())
                .toList();
        for (int limit : new int[]{1, 2, 5, 20}) {
            var hits = BranchGraphVectorIndex.search(archive, query, limit, limit);
            assertThat(hits.nodes()).containsExactlyElementsOf(nearest.stream().limit(limit)
                    .map(i -> "node-" + i).toList());
            assertThat(hits.relations()).extracting(BranchGraphVectorIndex.RelationHit::root)
                    .containsExactlyElementsOf(nearest.stream().limit(limit).map(i -> "root-" + i).toList());
        }
    }

    private static float[] randomVector(Random random) {
        float[] value = new float[384];
        for (int i = 0; i < value.length; i++) value[i] = random.nextFloat() - 0.5f;
        return value;
    }

    @Test void brokenVectorsAndIncompleteArchivesCannotPublishReadiness() throws IOException {
        try (var writer = new BranchGraphVectorIndex.Builder("a-main")) {
            assertThatThrownBy(() -> writer.node("A", "node text", new float[384])).isInstanceOf(IllegalArgumentException.class);
            var invalid = vector(3);
            invalid[0] = Float.NaN;
            assertThatThrownBy(() -> writer.relation("CP", "IP", "CP", "SUPPORTS", "relation text", invalid)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(writer::finish).isInstanceOf(IllegalStateException.class);
        }
        assertThatThrownBy(() -> BranchGraphVectorIndex.search(
                new BranchGraphVectorIndex.Archive(new byte[]{1, 2}, 1, 1, "a-main"), vector(0), 1, 1))
                .isInstanceOf(IOException.class);
    }

    private static float[] vector(int index) {
        float[] result = new float[384];
        result[index] = 1f;
        return result;
    }
}
