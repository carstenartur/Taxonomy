package com.taxonomy.catalog.service;

import com.taxonomy.dto.TaxonomyNodeDto;
import com.taxonomy.dsl.model.CatalogueDefinition;
import com.taxonomy.catalog.model.TaxonomyNode;
import com.taxonomy.catalog.definition.RetainedCatalogueDefinitions;
import com.taxonomy.catalog.provenance.CatalogueSourceJournal;
import com.taxonomy.catalog.repository.TaxonomyNodeRepository;
import com.taxonomy.catalog.snapshot.ArchitectureSearchTerms;
import com.taxonomy.catalog.snapshot.CatalogueRuntimePolicy;
import com.taxonomy.error.SearchUnavailableException;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.hibernate.search.mapper.orm.Search;
import org.hibernate.search.mapper.orm.session.SearchSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Full-text taxonomy search backed by Hibernate Search (Lucene backend).
 *
 * <p>Replaces the previous raw-Lucene {@code ByteBuffersDirectory} + {@code IndexWriter}
 * approach. Hibernate Search auto-indexes {@link TaxonomyNode} entities on JPA persist
 * and commit, so no manual {@code buildIndex()} call is required.
 *
 * <h2>Query strategy</h2>
 * <ul>
 *   <li>Full-text match across {@code nameEn}, {@code descriptionEn}, {@code nameDe},
 *       {@code descriptionDe} using the configured English/German analyzers.</li>
 *   <li>Keyword prefix match on {@code code}, {@code uuid}, {@code externalId} for
 *       case-insensitive exact/prefix lookups (e.g. "BP", "BP.001").</li>
 * </ul>
 */
@Service
public class SearchService {

    private static final Logger log = LoggerFactory.getLogger(SearchService.class);

    // code, uuid and externalId are stored in columns of at most 255 characters.
    private static final int MAX_IDENTIFIER_LENGTH = 255;

    @PersistenceContext
    private EntityManager entityManager;

    @Autowired
    private CatalogueRuntimePolicy catalogueRuntimePolicy = CatalogueRuntimePolicy.fullCatalogue();

    private CatalogueSourceJournal sources;
    private RetainedCatalogueDefinitions definitions;
    private TaxonomyNodeRepository nodes;

    @Autowired(required = false)
    void configureReferenceSearch(CatalogueSourceJournal sources, RetainedCatalogueDefinitions definitions,
                                  TaxonomyNodeRepository nodes) {
        this.sources = sources;
        this.definitions = definitions;
        this.nodes = nodes;
    }

    /** Additional lexical candidates for hybrid search. No database access for unrelated text. */
    @Transactional(readOnly = true)
    public List<TaxonomyNodeDto> architectureReferences(String query) {
        catalogueRuntimePolicy.requireGlobalIndexAllowed();
        if (sources == null) return List.of();
        var profile = ArchitectureSearchTerms.bundled();
        var matches = profile.matches(query);
        if (matches.isEmpty()) return List.of();

        var generation = sources.current();
        if (!profile.supports(generation, CatalogueDefinition.standard())
                || !profile.supports(generation, definitions.forGeneration(generation))) return List.of();
        var resolved = nodes.findByCodeIn(matches.keySet()).stream()
                .map(this::toFlatDto)
                .filter(profile::bindAliases)
                .sorted(java.util.Comparator.comparingDouble((TaxonomyNodeDto node) -> matches.get(node.getCode()))
                        .reversed().thenComparing(TaxonomyNodeDto::getCode))
                .toList();
        return sources.isCurrent(generation.id()) ? resolved : List.of();
    }

    /**
     * Search the taxonomy index and return up to {@code maxResults} flat (no children) DTOs.
     */
    @Transactional(readOnly = true)
    public List<TaxonomyNodeDto> search(String queryString, int maxResults) {
        catalogueRuntimePolicy.requireGlobalIndexAllowed();
        if (maxResults <= 0 || queryString == null || queryString.isBlank()) {
            return Collections.emptyList();
        }
        try {
            SearchSession session = Search.session(entityManager);
            String query = queryString.strip();

            List<TaxonomyNode> hits = session.search(TaxonomyNode.class)
                    .where(f -> f.bool(clauses -> {
                        clauses.should(f.match()
                                .fields("nameEn", "descriptionEn", "nameDe", "descriptionDe")
                                .matching(query));
                        for (String key : identifierCandidates(query)) {
                            clauses.should(f.wildcard().fields("code", "uuid", "externalId").matching(key + "*"));
                            clauses.should(f.match().fields("uuid", "externalId").matching(key));
                            // Prefer the node itself to mentions in the four full-text fields.
                            clauses.should(f.match().field("code").matching(key).boost(4f));
                        }
                    }))
                    .sort(f -> f.score())
                    .fetchHits(maxResults);

            return hits.stream().map(this::toFlatDto).collect(Collectors.toList());
        } catch (Exception e) {
            log.error("Full-text search failed (code=SEARCH_BACKEND_FAILED)");
            throw new SearchUnavailableException();
        }
    }

    private static List<String> identifierCandidates(String query) {
        // A longer requirement cannot be an identifier prefix and can exceed Lucene's automaton limit.
        if (query.length() > MAX_IDENTIFIER_LENGTH) {
            return List.of();
        }
        // Keyword fields preserve case. Include canonical codes, UUIDs and literal mixed-case IDs.
        return Stream.of(query, query.toUpperCase(Locale.ROOT), query.toLowerCase(Locale.ROOT))
                .distinct().toList();
    }

    /** Convert a {@link TaxonomyNode} to a flat DTO (no children, no relations). */
    private TaxonomyNodeDto toFlatDto(TaxonomyNode node) {
        TaxonomyNodeDto dto = new TaxonomyNodeDto();
        dto.setId(node.getId());
        dto.setCode(node.getCode());
        dto.setUuid(node.getUuid());
        dto.setNameEn(node.getNameEn());
        dto.setNameDe(node.getNameDe());
        dto.setDescriptionEn(node.getDescriptionEn());
        dto.setDescriptionDe(node.getDescriptionDe());
        dto.setParentCode(node.getParentCode());
        dto.setTaxonomyRoot(node.getTaxonomyRoot());
        dto.setLevel(node.getLevel());
        dto.setDataset(node.getDataset());
        dto.setExternalId(node.getExternalId());
        dto.setSource(node.getSource());
        dto.setReference(node.getReference());
        dto.setSortOrder(node.getSortOrder());
        dto.setState(node.getState());
        return dto;
    }
}
