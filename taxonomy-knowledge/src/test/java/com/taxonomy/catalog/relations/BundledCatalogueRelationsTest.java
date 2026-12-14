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
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class BundledCatalogueRelationsTest {
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void resolvesAllPublishedPairsAgainstBothPackagedWorkbooks(boolean bilingual) throws IOException {
        var roots = capture(bilingual);
        var graph = BundledCatalogueRelations.read(roots).orElseThrow();
        var coverage = CatalogueReleaseCoverage.forCatalogue(roots).orElseThrow();
        assertThat(coverage.publishedRelations()).isEqualTo(graph.hypotheses().size());
        var plan = coverage.standardPlan();
        assertThat(plan).isNotNull();
        var workbook = roots.getFirst().catalogueProvenance().workbook().sha256();
        assertThat(plan.workbookSha256()).isEqualTo(workbook);
        assertThat(plan.resourcePath()).isEqualTo("data/candidate-review/" + workbook + ".tsv");
        assertThat(plan.perSource()).isEqualTo(6);
        try (var table = new BufferedReader(new InputStreamReader(new ClassPathResource(plan.resourcePath())
                .getInputStream(), StandardCharsets.UTF_8))) {
            var counts = table.lines().skip(1).map(row -> row.split("\\t", 5)[3])
                    .collect(Collectors.groupingBy(outcome -> outcome, Collectors.counting()));
            assertThat(counts).containsOnlyKeys("SUPPORTED", "INSUFFICIENT_EVIDENCE", "UNADJUDICATED");
            assertThat(counts.get("SUPPORTED")).isEqualTo((long) plan.supported());
            assertThat(counts.get("INSUFFICIENT_EVIDENCE")).isEqualTo((long) plan.insufficient());
            assertThat(counts.get("UNADJUDICATED")).isEqualTo((long) plan.open());
        }
        assertThat(plan.total()).isEqualTo(plan.supported() + plan.insufficient() + plan.open());
        assertThat(graph.catalogueRevision()).isEqualTo(roots.getFirst().catalogueProvenance().id());
        assertThat(BundledCatalogueRelations.owns(graph.preparationId())).isTrue();
        assertThat(graph.complete()).isFalse();
        assertThat(graph.hypotheses()).hasSize(edition().required("entries").size()).allSatisfy(hypothesis -> {
            assertThat(hypothesis.preparationId()).isEqualTo(graph.preparationId());
            assertThat(hypothesis.catalogueRevision()).isEqualTo(graph.catalogueRevision());
            assertThat(hypothesis.modelFingerprint()).isEqualTo(PreparedRelationGraph.BUNDLED_EDITORIAL_SOURCE);
            assertThat(hypothesis.english().rationale()).isNotBlank();
            assertThat(hypothesis.english().conditions()).hasSameSizeAs(hypothesis.conditions());
            assertThat(hypothesis.evidence()).extracting(PreparedRelationGraph.Evidence::code)
                    .contains(hypothesis.sourceCode(), hypothesis.targetCode());
        });
        assertThat(graph.hypotheses()).filteredOn(h -> h.sourceCode().equals("BP-1246") && h.targetCode().equals("IP-1884"))
                .singleElement().satisfies(h -> {
                    assertThat(h.publications()).anyMatch(p -> p.title().contains("FitSM") && !p.locator().isBlank());
                    var mapper = new ObjectMapper();
                    assertThat(mapper.readValue(mapper.writeValueAsBytes(h), PreparedRelationGraph.Hypothesis.class)).isEqualTo(h);
                });
        // The authentication entry calls out credentialing. Its examples distinguish certificates from passwords.
        assertThat(roots.stream().flatMap(root -> root.nodes().stream()).filter(n -> n.code().equals("CR-1017")))
                .singleElement().satisfies(n -> assertThat(n.descriptionEn()).contains("software certificates or passwords"));
        assertServiceDependency(roots, "CR-1006", "CR-1021", "digitale Zertifikate als Identitätsnachweis",
                "digital certificates as identity credentials");
        assertServiceDependency(roots, "CR-1038", "CR-1075", "gemeinsamen Datenspeicherdienst",
                "shared data storage service");
        assertServiceDependency(roots, "CR-1060", "CR-1080", "Domänennamen der Kommunikationsendpunkte über DNS",
                "messaging endpoint domain names through DNS");
        assertThat(BundledCatalogueRelations.read(roots).orElseThrow()).isSameAs(graph);
        var incident = java.util.Set.of("UA-1168", "CR-1012");
        var expected = graph.hypotheses().stream().filter(h -> incident.contains(h.sourceCode())
                || incident.contains(h.targetCode())).toList();
        assertThat(BundledCatalogueRelations.read(roots, incident, null).orElseThrow().hypotheses())
                .containsExactlyElementsOf(expected);
        var one = expected.getFirst();
        assertThat(BundledCatalogueRelations.read(roots, incident, one.id()).orElseThrow().hypotheses()).containsExactly(one);
        assertThat(BundledCatalogueRelations.read(roots, java.util.Set.of("non-incident"), one.id())).isEmpty();

        var pairOfRoots = roots.stream().filter(root -> List.of("UA", "CR").contains(root.rootCode())).toList();
        var filtered = BundledCatalogueRelations.read(pairOfRoots).orElseThrow();
        assertThat(filtered.preparationId()).isEqualTo(graph.preparationId());
        assertThat(filtered.hypotheses()).isSubsetOf(graph.hypotheses());
        assertThat(filtered.hypotheses()).anyMatch(h -> h.sourceCode().equals("UA-1168") && h.targetCode().equals("CR-1012"));
        assertThat(filtered.hypotheses()).noneMatch(h -> h.sourceCode().startsWith("BP-") || h.targetCode().startsWith("BP-"));
    }

    private static void assertServiceDependency(List<RootCatalogueSnapshot> roots, String source, String target,
                                                String german, String english) {
        // Discovery from either end must preserve the direction and the same applicability condition.
        var outgoing = BundledCatalogueRelations.read(roots, Set.of(source), null).orElseThrow().hypotheses();
        var incoming = BundledCatalogueRelations.read(roots, Set.of(target), null).orElseThrow().hypotheses();
        assertThat(outgoing).filteredOn(h -> h.sourceCode().equals(source) && h.targetCode().equals(target))
                .singleElement().satisfies(h -> {
                    assertThat(incoming).contains(h);
                    assertThat(h.relationType()).isEqualTo("DEPENDS_ON");
                    assertThat(h.conditions()).singleElement().satisfies(text -> assertThat(text).contains(german));
                    assertThat(h.english().conditions()).singleElement().satisfies(text -> assertThat(text).contains(english));
                    assertThat(h.evidence()).extracting(PreparedRelationGraph.Evidence::code)
                            .containsExactlyInAnyOrder(source, target);
                });
    }

    @Test
    void changedSourceOrFrozenEvidenceCannotReuseAWarmBinding() throws IOException {
        var roots = capture(true);
        var original = roots.getFirst().catalogueProvenance();
        var graph = BundledCatalogueRelations.read(roots).orElseThrow();
        var missingWorkbook = new Snapshot(original.id(), Instant.EPOCH, new InputReference(Use.NOT_RETAINED, null, 0),
                original.overlay(), original.relations());
        assertThat(CatalogueReleaseCoverage.forCatalogue(roots.stream()
                .map(r -> copy(r, r.nodes(), missingWorkbook, null)).toList())).isEmpty();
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

    private static ObjectNode edition() throws IOException {
        try (var input = new ClassPathResource("data/prepared-catalogue-relations-v1.json").getInputStream()) {
            return (ObjectNode) new ObjectMapper().readTree(input);
        }
    }

    @Test void validatesBothEditorialLanguagesAndSeparatesEditionSizeFromPreviewSize() throws IOException {
        var json = new ObjectMapper();
        var manifest = edition();
        var entries = (ArrayNode) manifest.required("entries");
        var original = (ObjectNode) entries.get(0);
        entries.removeAll();
        for (var language : List.of("de", "en")) {
            for (var field : List.of("rationale", "conditions")) {
                for (var invalid : List.of("  ", "x".repeat(field.equals("rationale") ? 4001 : 1025))) {
                    var entry = original.deepCopy();
                    var text = language.equals("de") ? entry : (ObjectNode) entry.required("english");
                    if (field.equals("rationale")) text.put(field, invalid);
                    else text.putArray(field).add(invalid);
                    entries.removeAll().add(entry);
                    assertThatThrownBy(() -> BundledCatalogueRelations.parse(new ByteArrayInputStream(json.writeValueAsBytes(manifest))))
                            .isInstanceOf(RuntimeException.class);
                }
            }
        }
        entries.removeAll();
        for (int i = 0; i < 257; i++) {
            var entry = original.deepCopy();
            entry.put("sourceCode", original.required("sourceCode").asString().split("-")[0] + "-" + (90000 + i));
            entries.add(entry);
        }
        assertThat(BundledCatalogueRelations.parse(new ByteArrayInputStream(json.writeValueAsBytes(manifest)))).isNotNull();
    }

    @Test void rejectsUnresolvedOrMalformedPublicationCitations() throws IOException {
        var mapper = new ObjectMapper();
        var manifest = edition();
        var entries = (ArrayNode) manifest.required("entries");
        var entry = ((ObjectNode) entries.get(0)).deepCopy();
        entries.removeAll().add(entry);
        var publications = manifest.putArray("publications");
        var source = publications.addObject().put("id", "example").put("title", "Handbook").put("edition", "2025")
                .put("url", "https://example.org/handbook").put("sha256", "a".repeat(64));
        var passage = entry.putArray("publicationEvidence").addObject().put("publicationId", "missing").put("locator", "§ 2");
        assertThatThrownBy(() -> BundledCatalogueRelations.parse(new ByteArrayInputStream(mapper.writeValueAsBytes(manifest))))
                .isInstanceOf(RuntimeException.class);
        passage.put("publicationId", "example");
        assertThat(BundledCatalogueRelations.parse(new ByteArrayInputStream(mapper.writeValueAsBytes(manifest)))).isNotNull();
        passage.put("locator", "");
        assertThatThrownBy(() -> BundledCatalogueRelations.parse(new ByteArrayInputStream(mapper.writeValueAsBytes(manifest))))
                .isInstanceOf(RuntimeException.class);
        passage.put("locator", "§ 2");
        source.put("url", "javascript:void(0)");
        assertThatThrownBy(() -> BundledCatalogueRelations.parse(new ByteArrayInputStream(mapper.writeValueAsBytes(manifest))))
                .isInstanceOf(RuntimeException.class);
        source.put("url", "https://example.org/handbook").put("sha256", "bad");
        assertThatThrownBy(() -> BundledCatalogueRelations.parse(new ByteArrayInputStream(mapper.writeValueAsBytes(manifest))))
                .isInstanceOf(RuntimeException.class);
        source.put("sha256", "a".repeat(64));
        publications.add(source.deepCopy());
        assertThatThrownBy(() -> BundledCatalogueRelations.parse(new ByteArrayInputStream(mapper.writeValueAsBytes(manifest))))
                .isInstanceOf(RuntimeException.class);
    }

    static List<RootCatalogueSnapshot> capture(boolean bilingual) throws IOException {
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
