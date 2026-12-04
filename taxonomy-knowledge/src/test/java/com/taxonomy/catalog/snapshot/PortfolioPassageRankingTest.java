package com.taxonomy.catalog.snapshot;

import com.taxonomy.catalog.service.LocalEmbeddingService;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static java.util.concurrent.TimeUnit.SECONDS;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PortfolioPassageRankingTest {
    private final CatalogueSourceIdentity source = new CatalogueSourceIdentity("repo", "work", "draft", "one");
    private final List<RootCatalogueSnapshot> snapshots = List.of(CatalogueSnapshotServiceTest.snapshot(source, "UA", "Office", false));
    private final String revision = snapshots.getFirst().catalogueProvenance().id();
    private final Set<String> roots = Set.of("UA");
    private final CatalogueSnapshotService archives = mock(CatalogueSnapshotService.class);
    private final LocalEmbeddingService model = mock(LocalEmbeddingService.class);
    private final SemanticCataloguePreview scoring = spy(new SemanticCataloguePreview(model));
    private final RetainedCataloguePreview catalogues = new RetainedCataloguePreview(archives, scoring);

    @AfterEach void close() { scoring.stop(); }

    private RetainedCataloguePreview.Selection open() {
        when(archives.captureRevision(source, revision, Set.of())).thenReturn(snapshots);
        return catalogues.open(source, revision);
    }

    @Test void separatesOwnersRequirementsRevisionsAndSearchOptions() {
        var index = open();
        var initial = index.passageCandidates("Office", roots, 2, "alice", 1, 7, 3L);
        assertThat(index.passageCandidates("Office", roots, 2, "alice", 1, 7, 3L)).isSameAs(initial);
        index.passageCandidates("Office", roots, 2, "bob", 1, 7, 3L);
        index.passageCandidates("Office", roots, 2, "alice", 2, 7, 3L);
        index.passageCandidates("Office", roots, 2, "alice", 1, 8, 3L);
        index.passageCandidates("Office", roots, 2, "alice", 1, 7, 4L);
        index.passageCandidates("Office", roots, 1, "alice", 1, 7, 3L);
        index.passageCandidates("Office", Set.of(), 2, "alice", 1, 7, 3L);
        verify(scoring, times(7)).scores(any(), eq(snapshots), eq("Office"));
    }

    @Test void aWarmedModelReplacesLexicalResultsAndTransientFallbacksAreNotRetained() throws Exception {
        var index = open();
        assertThat(index.passageCandidates("Office", roots, 2, "alice", 1, 7, 3L).method()).isEqualTo("CATALOGUE_LEXICAL");
        float[] vector = new float[384];
        vector[0] = 1;
        when(model.isAvailable()).thenReturn(true);
        when(model.embeddingIndexKey()).thenReturn("model-A");
        when(model.embedDocument(anyString())).thenReturn(vector);
        when(model.embedQuery("probe")).thenReturn(vector);
        index.prepare();
        await().atMost(5, SECONDS).until(() -> index.query("probe", roots).method().equals("CATALOGUE_HYBRID"));
        when(model.embedQuery("Office")).thenThrow(new IllegalStateException("temporary")).thenReturn(vector);
        assertThat(index.passageCandidates("Office", roots, 2, "alice", 1, 7, 3L).method()).isEqualTo("CATALOGUE_LEXICAL");
        var hybrid = index.passageCandidates("Office", roots, 2, "alice", 1, 7, 3L);
        assertThat(hybrid.method()).isEqualTo("CATALOGUE_HYBRID");
        assertThat(index.passageCandidates("Office", roots, 2, "alice", 1, 7, 3L)).isSameAs(hybrid);
        verify(scoring, times(3)).scores(any(), eq(snapshots), eq("Office"));
        when(model.embeddingIndexKey()).thenReturn("model-B");
        assertThat(index.passageCandidates("Office", roots, 2, "alice", 1, 7, 3L).method()).isEqualTo("CATALOGUE_LEXICAL");
    }
}
