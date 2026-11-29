package com.taxonomy.dto;

import java.util.List;
import java.util.Set;

/** Read-only interactive catalogue suggestions with their admitted architecture revision. */
public record CatalogueAnalysisPreview(String method, String catalogueRevision, String commit, Long semanticRevision,
                                      List<Node> nodes, List<Association> associations, List<Relationship> relationships) {
    public CatalogueAnalysisPreview(String method, String catalogueRevision, String commit, Long semanticRevision,
                                    List<Node> nodes, List<Association> associations) {
        this(method, catalogueRevision, commit, semanticRevision, nodes, associations, List.of());
    }

    public CatalogueAnalysisPreview {
        relationships = relationships == null ? List.of() : List.copyOf(relationships);
    }

    public record Request(String businessText, Set<String> taxonomyRoots, String expectedCommit,
                          Long expectedSemanticRevision) { }

    /** A null score identifies an ancestor included solely to display the tree. */
    public record Node(String code, String parentCode, String taxonomyRoot, String nameEn, String nameDe,
                       Double score, String analysisRole, boolean architectureCandidate, Integer sourceOrder) { }

    public record Association(String sourceCode, String targetCode, List<String> sharedTerms) { }

    /** One directed assertion from a retained catalogue or selected architecture model. */
    public record Relationship(String sourceCode, String targetCode, String relationType, String provenance,
                               String status, boolean bidirectional) { }

    public record Ranking(String method, List<Node> nodes, List<Association> associations,
                          List<Relationship> relationships) {
        public Ranking(String method, List<Node> nodes, List<Association> associations) {
            this(method, nodes, associations, List.of());
        }

        public Ranking withRelationships(List<Relationship> value) {
            return new Ranking(method, nodes, associations, List.copyOf(value));
        }

        public CatalogueAnalysisPreview at(String catalogueRevision, String commit, Long semanticRevision) {
            return new CatalogueAnalysisPreview(method, catalogueRevision, commit, semanticRevision, nodes, associations,
                    relationships);
        }
    }
}
