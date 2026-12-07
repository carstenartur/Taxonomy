package com.taxonomy.catalog.snapshot;

import com.taxonomy.catalog.model.TaxonomyNode;
import com.taxonomy.catalog.service.CatalogueOverlayService.NodeMetadata;
import com.taxonomy.catalog.service.CatalogueOverlayService.OverlayMetadata;
import com.taxonomy.catalog.service.LocalEmbeddingService;
import com.taxonomy.dto.ArchitectureFragmentMatch;
import com.taxonomy.dto.CatalogueAnalysisPreview;
import com.taxonomy.dto.OrganizationFragmentUse;
import com.taxonomy.reformulation.Statement.SourceSpan;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class RetainedCatalogueHybridTest {
    private final LocalEmbeddingService model = mock(LocalEmbeddingService.class);
    private final SemanticCataloguePreview semantic = new SemanticCataloguePreview(model);
    private final CatalogueSnapshotService catalogues = mock(CatalogueSnapshotService.class);
    private final RetainedCataloguePreview preview = new RetainedCataloguePreview(catalogues, semantic);
    private final CatalogueSourceIdentity source = new CatalogueSourceIdentity("repo", "desk", "main", "v1");

    @AfterEach void close() { semantic.stop(); }

    @Test void keepsExactDeepLexicalMatchesWhenSemanticRetrievalFindsDifferentNodes() throws Exception {
        when(model.isAvailable()).thenReturn(true);
        when(model.embeddingIndexKey()).thenReturn("fixture-model");
        when(model.embedDocument(anyString())).thenAnswer(call ->
                axis(((String) call.getArgument(0)).startsWith("Identity") ? 0 : 1));
        when(model.embedQuery(anyString())).thenReturn(axis(0));
        var selection = selection();
        selection.prepare();
        await().atMost(5, TimeUnit.SECONDS).until(() ->
                !selection.query("backup", Set.of("UA")).method().equals("CATALOGUE_LEXICAL"));

        var result = selection.query("backup", Set.of("UA"));
        assertThat(result.method()).isEqualTo("CATALOGUE_HYBRID");
        assertThat(result.nodes().stream().filter(node -> node.score() != null))
                .extracting(CatalogueAnalysisPreview.Node::code).containsExactlyInAnyOrder("UA.backup", "UA.identity");
        assertThat(result.nodes().stream().filter(node -> node.score() == null))
                .extracting(CatalogueAnalysisPreview.Node::code).containsExactly("UA", "UA.systems");
        assertThat(result.nodes()).extracting(CatalogueAnalysisPreview.Node::taxonomyRoot).containsOnly("UA");
    }

    @Test void fallsBackToLocalLexicalSearchWithoutWaitingForModelPreparation() {
        var result = selection().query("backup", Set.of("UA"));
        assertThat(result.method()).isEqualTo("CATALOGUE_LEXICAL");
        assertThat(result.nodes().stream().filter(node -> node.score() != null))
                .extracting(CatalogueAnalysisPreview.Node::code).containsExactly("UA.backup");
    }

    @Test void matchingNavigationLabelsDoNotDisplaceVisibleComponentsOrReceiveAssessments() {
        var result = selection().query("Applications Systems Backup", Set.of("UA"));
        assertThat(result.nodes().stream().filter(node -> node.score() != null))
                .extracting(CatalogueAnalysisPreview.Node::code).containsExactly("UA.backup");
        assertThat(result.nodes().stream().filter(node -> node.score() == null))
                .extracting(CatalogueAnalysisPreview.Node::code).containsExactly("UA", "UA.systems");
    }

    @Test void localPreferenceGetsTheLastSlotUnlessAnExplicitWorkflowStepNeedsIt() {
        var selection = selection();
        var roots = Set.of("UA");
        var lexical = selection.query("backup", roots);
        var identityEvidence = new SourceSpan(0, 8, "Identity");
        var backupEvidence = new SourceSpan(9, 15, "backup");
        var preferred = new OrganizationFragmentUse("it", "IT", "it", "IT", "local-identity", "Identity service",
                "UserApplication", "repo", "b".repeat(64));
        var local = new ArchitectureFragmentMatch("ATTRIBUTE_ACCESS_DECISION", ArchitectureFragmentMatch.VERSION,
                ArchitectureFragmentMatch.Status.SUGGESTED,
                List.of(new ArchitectureFragmentMatch.Role("identity", true, ArchitectureFragmentMatch.Finding.PRESENT, identityEvidence)),
                List.of(new ArchitectureFragmentMatch.Binding("UA.identity", "00000000-0000-0000-0000-000000000001", "identity")),
                List.of(), List.of(), List.of(), List.of(), preferred);
        var workflow = new ArchitectureFragmentMatch("BACKGROUND_JOB", ArchitectureFragmentMatch.VERSION,
                ArchitectureFragmentMatch.Status.SUGGESTED,
                List.of(new ArchitectureFragmentMatch.Role("backup", true, ArchitectureFragmentMatch.Finding.PRESENT, backupEvidence, "backup")),
                List.of(new ArchitectureFragmentMatch.Binding("UA.backup", "00000000-0000-0000-0000-000000000002", "backup")),
                List.of());

        assertThat(ArchitectureFragmentLibrary.augment(List.of(local), selection, lexical, roots, 1).nodes())
                .filteredOn(CatalogueAnalysisPreview.Node::architectureCandidate)
                .extracting(CatalogueAnalysisPreview.Node::code).containsExactly("UA.identity");
        assertThat(ArchitectureFragmentLibrary.augment(List.of(local, workflow), selection, lexical, roots, 1).nodes())
                .filteredOn(CatalogueAnalysisPreview.Node::architectureCandidate)
                .extracting(CatalogueAnalysisPreview.Node::code).containsExactly("UA.backup");
    }

    private RetainedCataloguePreview.Selection selection() {
        var provenance = CatalogueSnapshotServiceTest.provenance(null);
        var root = new RootCatalogueSnapshot(RootCatalogueSnapshot.SCHEMA_VERSION, source, "UA",
                List.of(node("UA", null, 0, "Applications"), node("UA.systems", "UA", 1, "Systems"),
                        node("UA.backup", "UA.systems", 2, "Backup"), node("UA.identity", "UA.systems", 2, "Identity")),
                new OverlayMetadata(false, "fixture", "test", "v1", null, 0), provenance);
        when(catalogues.captureRevision(source, provenance.id(), Set.of())).thenReturn(List.of(root));
        return preview.open(source, provenance.id());
    }

    private static RootCatalogueSnapshot.Node node(String code, String parent, int level, String name) {
        var node = new TaxonomyNode();
        node.setCode(code); node.setParentCode(parent); node.setTaxonomyRoot("UA"); node.setLevel(level); node.setNameEn(name);
        return RootCatalogueSnapshot.Node.capture(node, new NodeMetadata("CATEGORY", List.of(), 1, false, null), false);
    }

    private static float[] axis(int i) { var vector = new float[384]; vector[i] = 1; return vector; }
}
