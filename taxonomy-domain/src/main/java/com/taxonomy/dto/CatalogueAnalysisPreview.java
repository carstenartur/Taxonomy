package com.taxonomy.dto;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.TreeMap;
import java.util.Set;

/** Read-only interactive catalogue suggestions with their admitted architecture revision. */
public record CatalogueAnalysisPreview(String method, String catalogueRevision, String commit, Long semanticRevision,
                                      List<Node> nodes, List<Association> associations, List<Relationship> relationships, PreparedRelationGraph.Focus preparedFocus,
                                      boolean publishedCheckpoint,
                                      @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_EMPTY)
                                      List<ArchitectureFragmentMatch> architectureFragments,
                                      @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
                                      String publicAdministrationRevision,
                                      @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_EMPTY)
                                      List<AdministrativeSourceMatch> administrativeSources,
                                      @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_EMPTY)
                                      List<OrganizationBlockMatch> organizationBlocks,
                                      @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
                                      FunctionalDesign functionalPreview) {
    public CatalogueAnalysisPreview(String method, String catalogueRevision, String commit, Long semanticRevision,
                                    List<Node> nodes, List<Association> associations, List<Relationship> relationships,
                                    PreparedRelationGraph.Focus preparedFocus, boolean publishedCheckpoint,
                                    List<ArchitectureFragmentMatch> architectureFragments, String publicAdministrationRevision,
                                    List<AdministrativeSourceMatch> administrativeSources) {
        this(method, catalogueRevision, commit, semanticRevision, nodes, associations, relationships, preparedFocus,
                publishedCheckpoint, architectureFragments, publicAdministrationRevision, administrativeSources, List.of(), null);
    }

    public CatalogueAnalysisPreview withOrganizationBlocks(List<OrganizationBlockMatch> matches) {
        return new CatalogueAnalysisPreview(method, catalogueRevision, commit, semanticRevision, nodes, associations,
                relationships, preparedFocus, publishedCheckpoint, architectureFragments, publicAdministrationRevision,
                administrativeSources, matches, functionalPreview);
    }

    public CatalogueAnalysisPreview withFunctionalPreview(FunctionalDesign preview) {
        return new CatalogueAnalysisPreview(method, catalogueRevision, commit, semanticRevision, nodes, associations,
                relationships, preparedFocus, publishedCheckpoint, architectureFragments, publicAdministrationRevision,
                administrativeSources, organizationBlocks, preview);
    }

    public CatalogueAnalysisPreview withCatalogueOrigins(java.util.function.Function<Node, CatalogueElementOrigin> lookup) {
        return withCatalogueTerms(lookup, Node::catalogueTerm);
    }

    /** Responsibility belongs to the same admitted model as the preview, including inherited assignments. */
    public CatalogueAnalysisPreview withResponsibilities(java.util.Map<String, TaxonomyResponsibilityLookup.Assignment> assignments) {
        var enriched = nodes.stream().map(node -> node.withResponsibility(assignments.get(node.code()))).toList();
        return new CatalogueAnalysisPreview(method, catalogueRevision, commit, semanticRevision, enriched, associations,
                relationships, preparedFocus, publishedCheckpoint, architectureFragments, publicAdministrationRevision, administrativeSources,
                organizationBlocks, functionalPreview);
    }

    public CatalogueAnalysisPreview withCatalogueTerms(java.util.function.Function<Node, CatalogueElementOrigin> lookup,
            java.util.function.Function<Node, CatalogueTerm> terms) {
        var enriched = nodes.stream().map(node -> node.withCatalogueMetadata(lookup.apply(node), terms.apply(node))).toList();
        return new CatalogueAnalysisPreview(method, catalogueRevision, commit, semanticRevision, enriched, associations,
                relationships, preparedFocus, publishedCheckpoint, architectureFragments, publicAdministrationRevision, administrativeSources,
                organizationBlocks, functionalPreview);
    }

    public CatalogueAnalysisPreview withAdministrativeSources(String revision, List<AdministrativeSourceMatch> matches) {
        return new CatalogueAnalysisPreview(method, catalogueRevision, commit, semanticRevision, nodes, associations,
                relationships, preparedFocus, publishedCheckpoint, architectureFragments, revision, matches, organizationBlocks, functionalPreview);
    }
    public CatalogueAnalysisPreview(String method, String catalogueRevision, String commit, Long semanticRevision,
                                    List<Node> nodes, List<Association> associations, List<Relationship> relationships,
                                    PreparedRelationGraph.Focus preparedFocus, boolean publishedCheckpoint) {
        this(method, catalogueRevision, commit, semanticRevision, nodes, associations, relationships,
                preparedFocus, publishedCheckpoint, List.of(), null, List.of());
    }

    public CatalogueAnalysisPreview withArchitectureFragments(List<ArchitectureFragmentMatch> matches) {
        return new CatalogueAnalysisPreview(method, catalogueRevision, commit, semanticRevision, nodes, associations,
                relationships, preparedFocus, publishedCheckpoint, matches, publicAdministrationRevision, administrativeSources,
                organizationBlocks, functionalPreview);
    }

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
        organizationBlocks = OrganizationBlockMatch.checked(organizationBlocks);
        AdministrativeSourceMatch.checkRevision(publicAdministrationRevision);
        administrativeSources = administrativeSources == null ? List.of() : List.copyOf(administrativeSources);
        architectureFragments = architectureFragments == null ? List.of() : List.copyOf(architectureFragments);
        relationships = relationships == null ? List.of() : List.copyOf(relationships);
    }

    public record Request(String businessText, Set<String> taxonomyRoots, String expectedCommit,
                          Long expectedSemanticRevision,
                          @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_DEFAULT)
                          Boolean architectureFragments,
                          @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
                          String publicAdministrationRevision) {
        public Request {
            architectureFragments = Boolean.TRUE.equals(architectureFragments);
            AdministrativeSourceMatch.checkRevision(publicAdministrationRevision);
        }
        public Request(String businessText, Set<String> taxonomyRoots, String expectedCommit, Long expectedSemanticRevision,
                       boolean architectureFragments) {
            this(businessText, taxonomyRoots, expectedCommit, expectedSemanticRevision, architectureFragments, null);
        }
        public Request(String businessText, Set<String> taxonomyRoots, String expectedCommit, Long expectedSemanticRevision) {
            this(businessText, taxonomyRoots, expectedCommit, expectedSemanticRevision, false);
        }
    }

    /** Only direct retrieval has a local score. Prepared neighbors can be substantive candidates. */
    public record Node(String code, String parentCode, String taxonomyRoot, String nameEn, String nameDe,
                       Double score, String analysisRole, boolean architectureCandidate, Integer sourceOrder,
                       String retrievalProvenance,
                       @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
                       CatalogueElementOrigin catalogueOrigin,
                       @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
                       CatalogueTerm catalogueTerm,
                       @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
                       TaxonomyResponsibilityLookup.Assignment responsibility) {
        public Node(String code, String parentCode, String taxonomyRoot, String nameEn, String nameDe, Double score,
                    String analysisRole, boolean architectureCandidate, Integer sourceOrder, String retrievalProvenance,
                    CatalogueElementOrigin origin, CatalogueTerm term) {
            this(code, parentCode, taxonomyRoot, nameEn, nameDe, score, analysisRole, architectureCandidate, sourceOrder,
                    retrievalProvenance, origin, term, null);
        }
        public Node(String code, String parentCode, String taxonomyRoot, String nameEn, String nameDe, Double score,
                    String analysisRole, boolean architectureCandidate, Integer sourceOrder, String retrievalProvenance,
                    CatalogueElementOrigin origin) {
            this(code, parentCode, taxonomyRoot, nameEn, nameDe, score, analysisRole, architectureCandidate, sourceOrder,
                    retrievalProvenance, origin, null);
        }
        public Node(String code, String parentCode, String taxonomyRoot, String nameEn, String nameDe, Double score,
                    String analysisRole, boolean architectureCandidate, Integer sourceOrder, String retrievalProvenance) {
            this(code, parentCode, taxonomyRoot, nameEn, nameDe, score, analysisRole, architectureCandidate,
                    sourceOrder, retrievalProvenance, null);
        }
        Node withCatalogueMetadata(CatalogueElementOrigin origin, CatalogueTerm term) {
            return origin == catalogueOrigin && term == catalogueTerm ? this :
                    new Node(code, parentCode, taxonomyRoot, nameEn, nameDe, score, analysisRole,
                            architectureCandidate, sourceOrder, retrievalProvenance, origin, term, responsibility);
        }
        Node withResponsibility(TaxonomyResponsibilityLookup.Assignment value) {
            return java.util.Objects.equals(responsibility, value) ? this :
                    new Node(code, parentCode, taxonomyRoot, nameEn, nameDe, score, analysisRole,
                            architectureCandidate, sourceOrder, retrievalProvenance, catalogueOrigin, catalogueTerm, value);
        }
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
                               String status, boolean bidirectional, String rationale) {
        public Relationship(String sourceCode, String targetCode, String relationType, String provenance,
                            String status, boolean bidirectional) {
            this(sourceCode, targetCode, relationType, provenance, status, bidirectional, null);
        }
    }

    public record Neighborhood(String repositoryId, String workspaceId, String branch, long semanticRevision,
                               String commitId, String modelSha256, String catalogueRevision,
                               List<Relationship> relations, boolean truncated) {
        public Neighborhood { relations = List.copyOf(relations); }
    }

    public record Ranking(String method, List<Node> nodes, List<Association> associations,
                          List<Relationship> relationships, PreparedRelationGraph.Focus preparedFocus) {
        public Ranking(String method, List<Node> nodes, List<Association> associations) {
            this(method, nodes, associations, List.of(), null);
        }

        public Ranking(String method, List<Node> nodes, List<Association> associations, List<Relationship> relationships) {
            this(method, nodes, associations, relationships, null);
        }

        /** Keep each root's priority order while sharing early source batches and the global cap. */
        public static List<Node> fairCandidates(List<Node> nodes) {
            return fairCandidates(nodes, Comparator.naturalOrder());
        }

        /** Rank root turns by their best whole-requirement match, retaining passage order inside each root. */
        public static List<Node> fairCandidates(List<Node> nodes, Ranking wholeRequirement) {
            var best = new HashMap<String, Double>();
            for (Node node : wholeRequirement.nodes()) {
                if (node.architectureCandidate() && node.score() != null)
                    best.merge(node.taxonomyRoot(), node.score(), Math::max);
            }
            Comparator<String> priority = Comparator.<String>comparingDouble(
                    root -> best.getOrDefault(root, Double.NEGATIVE_INFINITY)).reversed();
            return fairCandidates(nodes, priority.thenComparing(Comparator.naturalOrder()));
        }

        private static List<Node> fairCandidates(List<Node> nodes, Comparator<String> rootOrder) {
            var roots = new TreeMap<String, List<Node>>(rootOrder);
            for (Node node : nodes) if (node.architectureCandidate())
                roots.computeIfAbsent(node.taxonomyRoot(), unused -> new ArrayList<>()).add(node);
            var ordered = new LinkedHashMap<String, Node>();
            int rounds = roots.values().stream().mapToInt(List::size).max().orElse(0);
            for (int round = 0; round < rounds; round++) for (var candidates : roots.values()) {
                if (round < candidates.size()) {
                    Node node = candidates.get(round);
                    ordered.putIfAbsent(node.code(), node);
                    if (ordered.size() == CandidateCohort.MAX_CANDIDATES) return List.copyOf(ordered.values());
                }
            }
            return List.copyOf(ordered.values());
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
