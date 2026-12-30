package com.taxonomy.catalog.relations;

import com.taxonomy.catalog.definition.BundledCatalogue;
import com.taxonomy.catalog.provenance.CatalogueSourceJournal;
import com.taxonomy.dsl.model.CatalogueDefinition;
import com.taxonomy.dsl.validation.RelationMetamodel;

/** Shared identity for editorial resources built against a catalogue and its directed domains. */
public final class CatalogueDefinitionFingerprint {
    private CatalogueDefinitionFingerprint() {}

    public static String of(CatalogueDefinition definition) {
        return RelationCatalogue.hash(RelationMetamodel.VERSION, definition.spec(), definition.relationDomains());
    }

    /** The translated workbook has the same English source cells. A custom catalogue must opt in separately. */
    public static boolean supportsStandardEdition(String originalSha256, CatalogueSourceJournal.Snapshot generation,
                                                  CatalogueDefinition definition) {
        return BundledCatalogue.ORIGINAL_SHA256.equals(originalSha256)
                && definition != null && CatalogueDefinition.standard().spec().equals(definition.spec())
                && generation != null && generation.workbook() != null
                && BundledCatalogueRelations.standardWorkbook(generation.workbook());
    }
}
