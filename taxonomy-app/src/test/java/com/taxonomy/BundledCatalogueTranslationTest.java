package com.taxonomy;

import com.taxonomy.catalog.definition.BundledCatalogue;
import com.taxonomy.catalog.model.TaxonomyNode;
import com.taxonomy.catalog.provenance.CatalogueSourceBytes;
import com.taxonomy.catalog.provenance.CatalogueSourceJournal;
import com.taxonomy.catalog.service.TaxonomyService;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class BundledCatalogueTranslationTest {
    @Test void upgradesTheProjectTranslationAndPreservesLocalEditsAndHistoricalWording() throws Exception {
        CatalogueSourceBytes old;
        try (var stream = getClass().getResourceAsStream(AltscherbitzArchitectureQa.WORKBOOK)) {
            old = CatalogueSourceBytes.read(stream);
        }
        assertThat(old.sha256()).isEqualTo(BundledCatalogue.FIRST_BILINGUAL_SHA256);
        assertThat(BundledCatalogue.lacksGermanDescriptions(old.sha256())).isFalse();
        var recorded = new CatalogueSourceJournal.InputReference(CatalogueSourceJournal.Use.APPLIED, old.sha256(), old.length());
        var unused = new CatalogueSourceJournal.InputReference(CatalogueSourceJournal.Use.NOT_USED, null, 0);
        var journal = mock(CatalogueSourceJournal.class);
        when(journal.current()).thenReturn(new CatalogueSourceJournal.Snapshot("original", Instant.EPOCH, recorded, unused, unused));
        when(journal.retainedWorkbook(recorded)).thenReturn(old);

        var service = new TaxonomyService(null, null, null);
        ReflectionTestUtils.setField(service, "catalogueSourceJournal", journal);
        ReflectionTestUtils.setField(service, "catalogueResource", BundledCatalogue.BILINGUAL_RESOURCE);
        ReflectionTestUtils.setField(service, "resourceLoader", new DefaultResourceLoader());
        Map<String, TaxonomyNode> persisted;
        try (var input = old.openStream(); var book = new XSSFWorkbook(input)) {
            persisted = TaxonomyService.readWorkbookNodes(book).nodes();
        }
        var award = persisted.get("BP-1101");
        String previous = award.getDescriptionDe();
        assertThat(previous).contains("Der Preis ist die formale Entscheidung");
        award.setDescriptionDe("Örtlich freigegebene Erläuterung");
        assertThat((CatalogueSourceBytes) ReflectionTestUtils.invokeMethod(service, "upgradeBundledTranslations", persisted)).isNull();
        assertThat(award.getDescriptionDe()).isEqualTo("Örtlich freigegebene Erläuterung");

        award.setDescriptionDe(previous);
        CatalogueSourceBytes upgraded = ReflectionTestUtils.invokeMethod(service, "upgradeBundledTranslations", persisted);
        assertThat(upgraded).isNotNull();
        assertThat(upgraded.sha256()).isNotEqualTo(old.sha256());
        assertThat(BundledCatalogue.needsTranslationUpgrade(upgraded.sha256())).isFalse();
        assertThat(award.getDescriptionDe()).contains("Mit dem Zuschlag trifft die zuständige Stelle die förmliche Entscheidung");
        assertThat(award.getDescriptionEn()).contains("Award is the formal decision");
    }
}
