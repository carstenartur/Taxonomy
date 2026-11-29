package com.taxonomy.dto;

import java.util.List;
import java.util.Set;

/** Read-only interactive catalogue suggestions with their admitted architecture revision. */
public record CatalogueAnalysisPreview(String method, String catalogueRevision, String commit, Long semanticRevision,
                                      List<Node> nodes, List<Association> associations, List<Relationship> relationships, PreparedRelationGraph.Focus preparedFocus,
                                      boolean publishedCheckpoint) {
    public CatalogueAnalysisPreview(String method, String catalogueRevision, String commit, Long semanticRevision,
                                    List<Node> nodes, List<Association> associations, List<Relationship> relationships,
                                    PreparedRelationGraph.Focus preparedFocus) {
        this(method, catalogueRevision, commit, semanticRevision, nodes, associations, relationships, preparedFocus, false);
    }

    public CatalogueAnalysisPreview(String method, String catalogueRevision, String commit, Long semanticRevision,
                                    List<Node> nodes, List<Association> associations) {
        this(method, catalogueRevision, commit, semanticRevision, nodes, associations, List.of());
    }

    public CatalogueAnalysisPreview(String method, String catalogueRevision, String commit, Long semanticRevision,
                                    List<Node> nodes, List<Association> associations, List<Relationship> relationships) {
        this(method, catalogueRevision, commit, semanticRevision, nodes, associations, relationships, null);
    }

    public CatalogueAnalysisPreview {
        relationships = relationships == null ? List.of() : List.copyOf(relationships);
    }

    public record Request(String businessText, Set<String> taxonomyRoots, String expectedCommit,
                          Long expectedSemanticRevision) { }

    /** Only direct retrieval has a local score. Prepared neighbors can be substantive candidates. */
    public record Node(String code, String parentCode, String taxonomyRoot, String nameEn, String nameDe,
                       Double score, String analysisRole, boolean architectureCandidate, Integer sourceOrder,
                       String retrievalProvenance) {
        public Node {
            if (retrievalProvenance == null) retrievalProvenance = score == null ? "ANCESTOR" : "DIRECT";
        }
        public Node(String code, String parentCode, String taxonomyRoot, String nameEn, String nameDe, Double score,
                    String analysisRole, boolean architectureCandidate, Integer sourceOrder) {
            this(code, parentCode, taxonomyRoot, nameEn, nameDe, score, analysisRole, architectureCandidate, sourceOrder,
                    score == null ? "ANCESTOR" : "DIRECT");
        }
    }

    public record Association(String sourceCode, String targetCode, List<String> sharedTerms) { }

    /** One directed assertion from a retained catalogue or selected architecture model. */
    public record Relationship(String sourceCode, String targetCode, String relationType, String provenance,
                               String status, boolean bidirectional) { }

    public record Ranking(String method, List<Node> nodes, List<Association> associations,
                          List<Relationship> relationships, PreparedRelationGraph.Focus preparedFocus) {
        public Ranking(String method, List<Node> nodes, List<Association> associations) {
            this(method, nodes, associations, List.of(), null);
        }

        public Ranking(String method, List<Node> nodes, List<Association> associations, List<Relationship> relationships) {
            this(method, nodes, associations, relationships, null);
        }

        public Ranking withRelationships(List<Relationship> value) {
            return new Ranking(method, nodes, associations, List.copyOf(value), preparedFocus);
        }

        public CatalogueAnalysisPreview at(String catalogueRevision, String commit, Long semanticRevision) {
            return at(catalogueRevision, commit, semanticRevision, false);
        }

        public CatalogueAnalysisPreview at(String catalogueRevision, String commit, Long semanticRevision, boolean publishedCheckpoint) {
            return new CatalogueAnalysisPreview(method, catalogueRevision, commit, semanticRevision, nodes, associations,
                    relationships, preparedFocus, publishedCheckpoint);
        }
    }
}
