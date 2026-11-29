package com.taxonomy.catalog.relations;

import com.taxonomy.catalog.snapshot.RootCatalogueSnapshot;
import com.taxonomy.catalog.snapshot.RootCatalogueSnapshot.Node;
import com.taxonomy.dsl.model.CatalogueDefinition;
import com.taxonomy.dsl.validation.RelationMetamodel;
import com.taxonomy.identity.StableIdentityHash;
import tools.jackson.databind.ObjectMapper;

import java.util.*;

/** Identifies only retained catalogue input. Deliberately excludes the caller's architecture-operation identity. */
record RelationCatalogue(String revision, String sourceFingerprint, String definitionFingerprint, CatalogueDefinition definition) {
    private static final ObjectMapper JSON = new ObjectMapper();

    static RelationCatalogue of(List<RootCatalogueSnapshot> roots) {
        if (roots.isEmpty()) throw new IllegalArgumentException("A retained catalogue snapshot is required");
        var first = roots.getFirst();
        var generation = first.catalogueProvenance();
        var definition = first.catalogueDefinition() == null ? CatalogueDefinition.standard() : first.catalogueDefinition().definition();
        var selected = new HashSet<String>();
        for (var root : roots) {
            if (!selected.add(root.rootCode()) || !generation.equals(root.catalogueProvenance())
                    || !Objects.equals(root.catalogueDefinition(), first.catalogueDefinition()))
                throw new IllegalArgumentException("Mixed catalogue source or definition");
        }
        return new RelationCatalogue(generation.id(), hash(generation),
                hash(RelationMetamodel.VERSION, definition.spec(), definition.relationDomains()), definition);
    }

    static Map<String,Node> nodes(List<RootCatalogueSnapshot> roots) {
        var nodes = new TreeMap<String,Node>();
        for (var root : roots) for (var node : root.nodes()) {
            if (nodes.put(node.code(), node) != null) throw new IllegalArgumentException("Duplicate catalogue code");
        }
        return nodes;
    }

    static String hash(Object... fields) {
        return StableIdentityHash.sha256(JSON.writeValueAsString(fields));
    }
}
