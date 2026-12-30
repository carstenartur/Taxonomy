package com.taxonomy.catalog.service;

import com.taxonomy.catalog.definition.BundledCatalogue;
import com.taxonomy.catalog.definition.RetainedCatalogueDefinitions;
import com.taxonomy.catalog.model.TaxonomyNode;
import com.taxonomy.catalog.provenance.CatalogueSourceJournal;
import com.taxonomy.catalog.provenance.CatalogueSourceJournal.InputReference;
import com.taxonomy.catalog.provenance.CatalogueSourceJournal.Snapshot;
import com.taxonomy.catalog.provenance.CatalogueSourceJournal.Use;
import com.taxonomy.catalog.repository.TaxonomyNodeRepository;
import com.taxonomy.dsl.model.CatalogueDefinition;
import com.taxonomy.dto.TaxonomyNodeDto;
import com.taxonomy.relations.service.HybridSearchService;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ArchitectureHybridSearchTest {
    @Test
    void addsOnlyPinnedLexicalHintsAndDropsThemDuringConcurrentReplacement() {
        var sources = mock(CatalogueSourceJournal.class);
        var definitions = mock(RetainedCatalogueDefinitions.class);
        var nodes = mock(TaxonomyNodeRepository.class);
        var service = new SearchService();
        service.configureReferenceSearch(sources, definitions, nodes);
        assertThat(service.architectureReferences("ordinary search")).isEmpty();
        verifyNoInteractions(sources, definitions, nodes);

        var unused = new InputReference(Use.NOT_USED, null, 0);
        var input = new InputReference(Use.APPLIED, BundledCatalogue.ORIGINAL_SHA256, 1);
        var generation = new Snapshot("v1", Instant.EPOCH, input, unused, unused);
        when(sources.current()).thenReturn(generation);
        when(definitions.forGeneration(generation)).thenReturn(CatalogueDefinition.standard());
        var process = new TaxonomyNode();
        process.setCode("BP-1070");
        process.setTaxonomyRoot("BP");
        process.setUuid("1f7ba340-1c77-497c-831a-15660b9c7424");
        process.setNameEn("Architecture Description");
        process.setReference("NATO Architecture Framework");
        process.setSource("NAF v4, 5.9");
        when(nodes.findByCodeIn(Set.of("BP-1070"))).thenReturn(List.of(process));
        when(sources.isCurrent("v1")).thenReturn(true, false);
        var result = service.architectureReferences("requirements traceability");
        assertThat(result).hasSize(1);
        assertThat(result.getFirst().getCatalogueAliasesDe()).contains("Rückverfolgbarkeit der Anforderungen");
        assertThat(result.getFirst().getSource()).isEqualTo("NAF v4, 5.9");
        assertThat(service.architectureReferences("requirements traceability")).isEmpty();
    }

    @Test
    void fusesOneLexicalVotePerCodeAndKeepsTheEmbeddingFreePath() {
        var lexical = mock(SearchService.class);
        var vectors = mock(LocalEmbeddingService.class);
        var hybrid = new HybridSearchService(lexical, vectors);
        var match = new TaxonomyNodeDto();
        match.setCode("BP-1070");
        var other = new TaxonomyNodeDto();
        other.setCode("BP-1100");
        String query = "requirements traceability";
        when(lexical.search(query, 2)).thenReturn(List.of(other, match));
        when(lexical.architectureReferences(query)).thenReturn(List.of(match));
        when(vectors.isAvailable()).thenReturn(false, true);
        when(vectors.semanticSearch(query, 2)).thenReturn(List.of(match));
        assertThat(hybrid.hybridSearch(query, 2)).containsExactly(match, other);
        assertThat(hybrid.hybridSearch(query, 2)).containsExactly(match, other);
    }
}
