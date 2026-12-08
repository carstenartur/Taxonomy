package com.taxonomy.catalog.relations;

import com.taxonomy.catalog.provenance.CatalogueSourceBytes;
import com.taxonomy.catalog.provenance.CatalogueSourceJournal;
import com.taxonomy.catalog.provenance.CatalogueSourceJournal.InputReference;
import com.taxonomy.catalog.provenance.CatalogueSourceJournal.Snapshot;
import com.taxonomy.catalog.provenance.CatalogueSourceJournal.Use;
import com.taxonomy.catalog.service.CatalogueOverlayService;
import com.taxonomy.catalog.service.CatalogueOverlayService.OverlayMetadata;
import com.taxonomy.catalog.snapshot.CatalogueRuntimePolicy;
import com.taxonomy.catalog.snapshot.CatalogueSnapshotService;
import com.taxonomy.catalog.snapshot.RootCatalogueSnapshot;
import com.taxonomy.catalog.snapshot.RootCatalogueSnapshot.Node;
import com.taxonomy.dsl.model.CatalogueDefinition;
import com.taxonomy.dto.PreparedRelationGraph;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.DefaultResourceLoader;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class BundledCatalogueRelationsTest {
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void resolvesAllPublishedPairsAgainstBothPackagedWorkbooks(boolean bilingual) throws IOException {
        var roots = capture(bilingual);
        var graph = BundledCatalogueRelations.read(roots).orElseThrow();
        assertThat(graph.catalogueRevision()).isEqualTo(roots.getFirst().catalogueProvenance().id());
        assertThat(BundledCatalogueRelations.owns(graph.preparationId())).isTrue();
        assertThat(graph.complete()).isFalse();
        assertThat(graph.hypotheses()).hasSize(16).allSatisfy(hypothesis -> {
            assertThat(hypothesis.preparationId()).isEqualTo(graph.preparationId());
            assertThat(hypothesis.catalogueRevision()).isEqualTo(graph.catalogueRevision());
            assertThat(hypothesis.modelFingerprint()).isEqualTo(PreparedRelationGraph.BUNDLED_EDITORIAL_SOURCE);
            assertThat(hypothesis.english().rationale()).isNotBlank();
            assertThat(hypothesis.english().conditions()).hasSameSizeAs(hypothesis.conditions());
            assertThat(hypothesis.evidence()).extracting(PreparedRelationGraph.Evidence::code)
                    .contains(hypothesis.sourceCode(), hypothesis.targetCode());
        });
        assertThat(BundledCatalogueRelations.read(roots).orElseThrow()).isSameAs(graph);

        var pairOfRoots = roots.stream().filter(root -> List.of("UA", "CR").contains(root.rootCode())).toList();
        var filtered = BundledCatalogueRelations.read(pairOfRoots).orElseThrow();
        assertThat(filtered.preparationId()).isEqualTo(graph.preparationId());
        assertThat(filtered.hypotheses()).isSubsetOf(graph.hypotheses());
        assertThat(filtered.hypotheses()).anyMatch(h -> h.sourceCode().equals("UA-1168") && h.targetCode().equals("CR-1012"));
        assertThat(filtered.hypotheses()).noneMatch(h -> h.sourceCode().startsWith("BP-") || h.targetCode().startsWith("BP-"));
    }

    @Test
    void changedSourceOrFrozenEvidenceCannotReuseAWarmBinding() throws IOException {
        var roots = capture(true);
        var original = roots.getFirst().catalogueProvenance();
        var graph = BundledCatalogueRelations.read(roots).orElseThrow();
        var newRevision = new Snapshot(UUID.randomUUID().toString(), Instant.EPOCH, original.workbook(), original.overlay(), original.relations());
        var rebound = BundledCatalogueRelations.read(roots.stream().map(r -> copy(r, r.nodes(), newRevision, null)).toList()).orElseThrow();
        assertThat(rebound.preparationId()).isEqualTo(graph.preparationId());
        assertThat(rebound.hypotheses()).allMatch(h -> h.catalogueRevision().equals(newRevision.id()));

        var unknown = new InputReference(Use.APPLIED, "f".repeat(64), 10);
        var changedInputs = List.of(new Snapshot(original.id(), Instant.EPOCH, unknown, original.overlay(), original.relations()),
                new Snapshot(original.id(), Instant.EPOCH, original.workbook(), original.overlay(), unknown));
        for (var changed : changedInputs) {
            assertThat(BundledCatalogueRelations.read(roots.stream().map(r -> copy(r, r.nodes(), changed, null)).toList())).isEmpty();
        }
        var changedOverlay = new Snapshot(original.id(), Instant.EPOCH, original.workbook(), unknown, original.relations());
        var rebuilt = roots.stream().map(r -> new RootCatalogueSnapshot(r.schemaVersion(), r.source(), r.rootCode(), r.nodes(),
                new OverlayMetadata(true, null, null, null, unknown.sha256(), 0), changedOverlay)).toList();
        assertThat(BundledCatalogueRelations.read(rebuilt)).isEmpty();
        var custom = new CatalogueDefinition.Spec("another-edition", true, List.of(), List.of());
        assertThat(BundledCatalogueRelations.read(roots.stream().map(r -> copy(r, r.nodes(), original, custom)).toList())).isEmpty();

        for (boolean replaceId : List.of(true, false)) {
            var modified = roots.stream().map(root -> {
                if (!root.rootCode().equals("UA")) return root;
                var nodes = root.nodes().stream().map(node -> {
                    if (!node.code().equals("UA-1168")) return node;
                    var altered = node.detached();
                    if (replaceId) altered.setUuid(UUID.randomUUID().toString());
                    else altered.setDescriptionEn("New wording with different semantics");
                    return Node.capture(altered, node.metadata(), node.parentPatch());
                }).toList();
                return copy(root, nodes, original, null);
            }).toList();
            assertThat(BundledCatalogueRelations.read(modified)).isEmpty();
            assertThat(BundledCatalogueRelations.read(roots)).isPresent();
        }
    }

    private static RootCatalogueSnapshot copy(RootCatalogueSnapshot root, List<Node> nodes, Snapshot generation,
                                               CatalogueDefinition.Spec definition) {
        return new RootCatalogueSnapshot(definition == null ? RootCatalogueSnapshot.SCHEMA_VERSION : RootCatalogueSnapshot.CONFIGURED_SCHEMA_VERSION,
                root.source(), root.rootCode(), nodes, root.overlayMetadata(), generation, null, definition);
    }

    private static List<RootCatalogueSnapshot> capture(boolean bilingual) throws IOException {
        var journal = mock(CatalogueSourceJournal.class);
        var captures = new CatalogueSnapshotService(null,
                new CatalogueOverlayService(new ObjectMapper(), new DefaultResourceLoader(), true, "unused"),
                CatalogueRuntimePolicy.fullCatalogue(), journal);
        var workbook = CatalogueSourceBytes.capture(new ClassPathResource(
                "data/" + (bilingual ? "bilingual/" : "") + "C3_Taxonomy_Catalogue_25AUG2025.xlsx")::getInputStream);
        var relations = CatalogueSourceBytes.capture(new ClassPathResource("data/relations.csv")::getInputStream);
        var overlay = CatalogueSourceBytes.capture(new ClassPathResource("data/nato-taxonomy.json")::getInputStream);
        var overlayReference = reference(overlay);
        var generation = new Snapshot(UUID.randomUUID().toString(), Instant.EPOCH, reference(workbook), overlayReference, reference(relations));
        when(journal.current()).thenReturn(generation);
        when(journal.findRevision(generation.id())).thenReturn(Optional.of(generation));
        when(journal.retainedWorkbook(reference(workbook))).thenReturn(workbook);
        when(journal.retainedInput(reference(overlay))).thenReturn(overlay);
        return captures.captureCatalogueOnly();
    }

    private static InputReference reference(CatalogueSourceBytes bytes) {
        return new InputReference(Use.APPLIED, bytes.sha256(), bytes.length());
    }
}
