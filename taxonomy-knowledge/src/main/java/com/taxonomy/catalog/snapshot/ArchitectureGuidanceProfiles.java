package com.taxonomy.catalog.snapshot;

import com.taxonomy.catalog.definition.RetainedCatalogueDefinitions;
import com.taxonomy.catalog.provenance.CatalogueSourceJournal;
import com.taxonomy.catalog.relations.CatalogueDefinitionFingerprint;
import com.taxonomy.dsl.model.CatalogueDefinition;
import com.taxonomy.identity.StableIdentityHash;
import java.util.function.Function;
import org.springframework.stereotype.Service;

/** Binds a prepared guidance profile to the catalogue edition used to build the graph. */
@Service
public class ArchitectureGuidanceProfiles {
    public static final String DEFAULT_RESOURCE = "/data/architecture-guidance/naf41.json";

    private final CatalogueSourceJournal sources;
    private final RetainedCatalogueDefinitions definitions;

    public ArchitectureGuidanceProfiles(CatalogueSourceJournal sources, RetainedCatalogueDefinitions definitions) {
        this.sources = sources;
        this.definitions = definitions;
    }

    /**
     * Only the fingerprint leaves the catalogue boundary. A retained snapshot takes
     * precedence over a thread-bound catalogue. Neither may fall back to live data.
     * Discard a live evaluation if the generation changed while it was running.
     */
    public <T> T evaluate(String workbook, String expectedDefinition, RootCatalogueSnapshot retained,
                          Function<String, T> evaluator) {
        var frozen = FrozenCatalogueContext.current();
        var generation = retained != null ? retained.catalogueProvenance()
                : frozen == null ? sources.current() : frozen.catalogueProvenance();
        if (!CatalogueDefinitionFingerprint.supportsStandardEdition(
                workbook, generation, CatalogueDefinition.standard())) return null;
        CatalogueDefinition definition;
        if (retained != null) {
            definition = retained.catalogueDefinition() == null
                    ? CatalogueDefinition.standard() : retained.catalogueDefinition().definition();
        } else {
            definition = frozen == null ? definitions.forGeneration(generation) : frozen.definition();
        }
        String fingerprint = CatalogueDefinitionFingerprint.of(definition);
        if (!fingerprint.equals(expectedDefinition)
                || !CatalogueDefinitionFingerprint.supportsStandardEdition(workbook, generation, definition)) return null;
        String catalogue = StableIdentityHash.sha256(generation.id() + "|" + generation.workbook() + "|"
                + generation.overlay() + "|" + generation.relations() + "|" + fingerprint);
        T result = evaluator.apply(catalogue);
        return retained != null || frozen != null || sources.isCurrent(generation.id()) ? result : null;
    }
}
