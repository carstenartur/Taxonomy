package com.taxonomy.catalog.snapshot;

import com.taxonomy.catalog.definition.BundledCatalogue;
import com.taxonomy.catalog.model.TaxonomyNode;
import com.taxonomy.catalog.provenance.CatalogueSourceJournal.InputReference;
import com.taxonomy.catalog.provenance.CatalogueSourceJournal.Snapshot;
import com.taxonomy.catalog.provenance.CatalogueSourceJournal.Use;
import com.taxonomy.catalog.service.CatalogueOverlayService.NodeMetadata;
import com.taxonomy.catalog.service.CatalogueOverlayService.OverlayMetadata;
import com.taxonomy.catalog.service.TaxonomyService;
import com.taxonomy.dsl.model.CatalogueDefinition;
import com.taxonomy.dto.TaxonomyNodeDto;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class ArchitectureSearchTermsTest {
    private static final String CODE = "BP-1070";
    private static final String UUID = "1f7ba340-1c77-497c-831a-15660b9c7424";
    private static final String GUIDE = "NATO Architecture Framework";
    private static final String QUERY = "Rückverfolgbarkeit der Anforderungen";

    @Test
    void retrievesBothLanguagesWithoutPromotingSearchHintsToEvidenceOrChangingTheBaseline() {
        var roots = List.of(snapshot(BundledCatalogue.ORIGINAL_SHA256, UUID, GUIDE));
        var index = new CataloguePreviewIndex(roots);
        assertThat(new CataloguePreviewIndex(roots, false).query(QUERY, Set.of()).matches()).isEmpty();
        assertThat(index.liveQuery(QUERY).whole(Set.of(), 1, Optional.empty()).matches())
                .extracting(CataloguePreviewIndex.Match::code).containsExactly(CODE);
        assertThat(index.query("requirements traceability", Set.of("BP")).matches())
                .extracting(CataloguePreviewIndex.Match::score).containsExactly(74d);
        assertThat(index.hybrid(QUERY, Set.of("BP"), Map.of(CODE, 33d), 1, true).matches())
                .extracting(CataloguePreviewIndex.Match::score).containsExactly(100d);
        assertThat(index.scopeNotes(Set.of(CODE)).get(CODE)).contains("2026.03", "2.10.1", "retrieval only");
        assertThat(index.sourceReviewCandidates(QUERY, List.of(CODE))).isEmpty();
        assertThat(index.term(CODE).aliases(true)).doesNotContain(QUERY);
        assertThat(index.query("Keine " + QUERY, Set.of()).matches()).isEmpty();
    }

    @Test
    void refusesOtherWorkbooksCustomDefinitionsChangedRowsAndAmbiguousPhrases() {
        String digest = BundledCatalogue.ORIGINAL_SHA256;
        for (var root : List.of(snapshot("a".repeat(64), UUID, GUIDE), snapshot(digest, "other", GUIDE),
                snapshot(digest, UUID, "Unrelated publication"))) {
            assertThat(new CataloguePreviewIndex(List.of(root)).query(QUERY, Set.of()).matches()).isEmpty();
        }
        var profile = ArchitectureSearchTerms.bundled();
        var other = new CatalogueDefinition("other-v1", true, List.of(), List.of());
        assertThat(profile.supports(snapshot(digest, UUID, GUIDE).catalogueProvenance(), other)).isFalse();
        for (String phrase : List.of("Geschäftsmodellierung", "business model maintenance",
                "architecture alternatives", "requirements. Traceability", "No requirements traceability",
                "Architekturmanagement?", "Architekturentwicklung könnte nötig sein", "Prozesslandschaften")) {
            assertThat(profile.matches(phrase)).as(phrase).isEmpty();
        }
    }

    @Test
    void bilingualWorkbookRetainsAllEightOriginalProcessReferences() throws Exception {
        byte[] bytes;
        try (var resource = getClass().getResourceAsStream("/" + BundledCatalogue.BILINGUAL_PATH)) {
            bytes = resource.readAllBytes();
        }
        String digest = HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
        try (var book = new XSSFWorkbook(new java.io.ByteArrayInputStream(bytes))) {
            var workbook = TaxonomyService.readWorkbookNodes(book);
            var prior = snapshot(digest, UUID, GUIDE);
            var profile = ArchitectureSearchTerms.bundled();
            assertThat(profile.supports(prior.catalogueProvenance(), workbook.definition())).isTrue();
            var references = new java.util.TreeSet<String>();
            for (var node : workbook.nodes().values()) {
                var dto = new TaxonomyNodeDto();
                dto.setCode(node.getCode());
                dto.setUuid(node.getUuid());
                dto.setTaxonomyRoot(node.getTaxonomyRoot());
                dto.setReference(node.getReference());
                dto.setSource(node.getSource());
                if (profile.bindAliases(dto)) references.add(dto.getCode());
            }
            assertThat(references).containsExactlyInAnyOrder("BP-1000", "BP-1067", CODE, "BP-1071",
                    "BP-1072", "BP-1073", "BP-1074", "BP-1545");
        }
    }

    private static RootCatalogueSnapshot snapshot(String digest, String uuid, String reference) {
        var container = new TaxonomyNode();
        container.setCode("BP");
        container.setTaxonomyRoot("BP");
        container.setNameEn("Processes");
        var node = new TaxonomyNode();
        node.setCode(CODE);
        node.setUuid(uuid);
        node.setNameEn("Architecture Description");
        node.setDescriptionEn("Specify the design.");
        node.setLevel(1);
        node.setTaxonomyRoot("BP");
        node.setParentCode("BP");
        node.setSource("NAF v4, 5.9");
        node.setReference(reference);
        var unused = new InputReference(Use.NOT_USED, null, 0);
        var source = new CatalogueSourceIdentity("repo", "desk", "main", "v1");
        var generation = new Snapshot("00000000-0000-0000-0000-000000000001", Instant.EPOCH,
                new InputReference(Use.APPLIED, digest, 1), unused, unused);
        return new RootCatalogueSnapshot(2, source, "BP", List.of(capture(container), capture(node)),
                new OverlayMetadata(false, "test", "fixture", "v1", null, 0), generation);
    }

    private static RootCatalogueSnapshot.Node capture(TaxonomyNode node) {
        return RootCatalogueSnapshot.Node.capture(node, new NodeMetadata("PRODUCT", List.of(), 1, false, null), false);
    }
}
