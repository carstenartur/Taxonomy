package com.taxonomy.catalog.snapshot;

import com.taxonomy.catalog.relations.CatalogueRelationPreparationStore;
import com.taxonomy.dto.CandidateCohort;
import com.taxonomy.dto.RelationNeighborhood;
import com.taxonomy.dto.CatalogueAnalysisPreview.Ranking;
import com.taxonomy.dto.PreparedRelationGraph;
import com.taxonomy.dto.PreparedRelationGraph.Hypothesis;
import com.taxonomy.catalog.provenance.CatalogueSourceJournal.Snapshot;
import com.taxonomy.dsl.model.CatalogueDefinition;
import com.taxonomy.dsl.model.CatalogueReference;
import com.taxonomy.dsl.validation.DslValidator;
import com.taxonomy.dto.AnalysisModelBinding;
import com.taxonomy.dto.CatalogueAnalysisPreview.Node;
import com.taxonomy.dto.CatalogueAnalysisPreview.Relationship;
import com.taxonomy.model.RelationType;
import com.taxonomy.model.WorkspaceOverlayScope;
import com.taxonomy.relations.service.AdmittedRelationRules;
import com.taxonomy.relations.service.RelationCompatibilityMatrix;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Sparse adjacency of retained catalogue assertions and exact TaxDSL assertions. */
@Service
public class CataloguePreviewRelationIndex {
    private static final int MAX_SHOWN = 24;
    private final CatalogueSnapshotService archives;
    private final CatalogueRelationPreparationStore prepared;
    private final LinkedHashMap<CatalogueKey, CatalogueEdges> catalogues = new LinkedHashMap<>(4, .75f, true);
    private final LinkedHashMap<ProjectKey, ProjectEdges> projects = new LinkedHashMap<>(8, .75f, true);

    private record CatalogueKey(Snapshot generation, int schema, CatalogueDefinition.Spec definition, Set<String> roots) { }
    private record ProjectKey(CatalogueKey catalogue, CatalogueSourceIdentity source, Long semanticRevision,
                              String modelSource, String modelDigest) { }
    private record EdgeKey(String sourceCode, String targetCode, String type) {
        EdgeKey(Relationship edge) { this(edge.sourceCode(), edge.targetCode(), edge.relationType()); }
    }
    private record Endpoint(String root, String uuid) { }
    private record CatalogueEdges(CatalogueDefinition definition, Map<String, Endpoint> endpoints,
                                  Adjacency adjacency, Set<EdgeKey> recorded,
                                  Map<String, RootCatalogueSnapshot.Node> nodes, CatalogueSearchContext context) { }
    private record ProjectEdges(Adjacency adjacency, Set<EdgeKey> overrides, Set<EdgeKey> rejections) {
        boolean accepted(Relationship edge) {
            return "accepted".equals(edge.status()) && !rejections.contains(new EdgeKey(edge))
                    && (!edge.bidirectional() || !rejections.contains(
                            new EdgeKey(edge.targetCode(), edge.sourceCode(), edge.relationType())));
        }
    }

    public record ProjectRelation(Relationship relationship, String sourceRoot, String targetRoot,
                                  String sourceUuid, String targetUuid) {
        public ProjectRelation(Relationship relationship, String sourceRoot, String targetRoot) {
            this(relationship, sourceRoot, targetRoot, null, null);
        }
    }

    public CataloguePreviewRelationIndex(CatalogueSnapshotService archives) {
        this(archives, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public CataloguePreviewRelationIndex(CatalogueSnapshotService archives, CatalogueRelationPreparationStore prepared) {
        this.archives = archives;
        this.prepared = prepared;
    }

    public Selection open(AnalysisModelBinding binding, List<RootCatalogueSnapshot> roots, List<ProjectRelation> recorded) {
        var first = roots.getFirst();
        var source = first.source();
        if (!source.repositoryId().equals(binding.repositoryId()) || !source.branch().equals(binding.branch())
                || !WorkspaceOverlayScope.keyFor(source.workspaceId()).equals(binding.workspaceScopeKey())
                || !Objects.equals(source.sourceCommit(), binding.commit())
                || source.semanticModelSha256() != null && !binding.modelSha256().equals(source.semanticModelSha256())
                || !first.catalogueProvenance().id().equals(binding.analysisCatalogueRevision())) {
            throw new IllegalArgumentException("Preview relationship authority differs from the admitted snapshot");
        }
        var spec = first.catalogueDefinition() == null ? CatalogueDefinition.standard().spec() : first.catalogueDefinition();
        var available = roots.stream().map(RootCatalogueSnapshot::rootCode).collect(Collectors.toUnmodifiableSet());
        if (available.size() != roots.size() || !available.containsAll(binding.rootCodes())
                || !spec.version().equals(binding.catalogueDefinitionVersion())
                || roots.stream().anyMatch(root -> !source.equals(root.source())
                || !first.catalogueProvenance().equals(root.catalogueProvenance())
                || !Objects.equals(first.catalogueDefinition(), root.catalogueDefinition()))) {
            throw new IllegalArgumentException("Preview relationship catalogue is inconsistent");
        }

        // Verify applied relation input bytes before consulting either cache.
        List<Relationship> official = archives.previewRelationships(roots);
        var key = new CatalogueKey(first.catalogueProvenance(), first.schemaVersion(), spec, available);
        var project = new ProjectKey(key, source, binding.semanticRevision(), binding.modelSource(), binding.modelSha256());
        return cachedSelection(binding, key, project, roots, official, recorded);
    }

    private synchronized Selection cachedSelection(AnalysisModelBinding binding, CatalogueKey key, ProjectKey project,
            List<RootCatalogueSnapshot> roots, List<Relationship> official, List<ProjectRelation> recorded) {
        var catalogue = catalogues.get(key);
        if (catalogue == null) {
            catalogue = buildCatalogue(roots, official, key.definition().definition());
            if (catalogues.size() == 2) catalogues.pollFirstEntry();
            catalogues.put(key, catalogue);
        }
        var edges = projects.get(project);
        if (edges == null) {
            edges = buildProject(catalogue.endpoints(), recorded, catalogue.definition());
            if (projects.size() == 4) projects.pollFirstEntry();
            projects.put(project, edges);
        }
        return new Selection(binding, catalogue, edges, roots);
    }

    private static CatalogueEdges buildCatalogue(List<RootCatalogueSnapshot> roots, List<Relationship> official,
                                                  CatalogueDefinition definition) {
        var nodes = roots.stream().flatMap(root -> root.nodes().stream())
                .collect(Collectors.toMap(RootCatalogueSnapshot.Node::code, node -> node));
        Set<String> navigation = CataloguePreviewIndex.navigationOnly(nodes);
        Map<String, Endpoint> endpoints = nodes.values().stream().filter(node -> !navigation.contains(node.code()))
                .collect(Collectors.toUnmodifiableMap(RootCatalogueSnapshot.Node::code,
                        node -> new Endpoint(node.taxonomyRoot(), catalogueUuid(node.uuid()))));
        var edges = official.stream().filter(edge -> valid(edge, endpoints, definition)).toList();
        return new CatalogueEdges(definition, endpoints, adjacency(edges), recordedKeys(edges), Map.copyOf(nodes),
                new CatalogueSearchContext(roots));
    }

    private static ProjectEdges buildProject(Map<String, Endpoint> endpoints, List<ProjectRelation> recorded,
                                              CatalogueDefinition definition) {
        var edges = recorded.stream().filter(row -> valid(row.relationship(), endpoints, definition))
                .filter(row -> matches(endpoints.get(row.relationship().sourceCode()), row.sourceRoot(), row.sourceUuid())
                        && matches(endpoints.get(row.relationship().targetCode()), row.targetRoot(), row.targetUuid()))
                .map(ProjectRelation::relationship).toList();
        var overrides = recordedKeys(edges);
        var rejections = recordedKeys(edges.stream().filter(edge -> "rejected".equals(edge.status())).toList());
        return new ProjectEdges(adjacency(edges), overrides, rejections);
    }

    private static Set<EdgeKey> recordedKeys(List<Relationship> edges) {
        var keys = new java.util.HashSet<EdgeKey>();
        for (var edge : edges) {
            keys.add(new EdgeKey(edge));
            if (edge.bidirectional()) keys.add(new EdgeKey(edge.targetCode(), edge.sourceCode(), edge.relationType()));
        }
        return Set.copyOf(keys);
    }

    private static boolean matches(Endpoint endpoint, String recordedRoot, String recordedUuid) {
        return endpoint.root().equals(recordedRoot) && (recordedUuid == null
                || endpoint.uuid() != null && endpoint.uuid().equals(catalogueUuid(recordedUuid)));
    }

    private static String catalogueUuid(String value) {
        var reference = CatalogueReference.from(value, null, null);
        return reference == null ? null : reference.uuid();
    }

    private static boolean valid(Relationship edge, Map<String, Endpoint> endpoints, CatalogueDefinition definition) {
        if (edge.sourceCode() == null || edge.targetCode() == null || edge.relationType() == null
                || edge.sourceCode().equals(edge.targetCode()) || !DslValidator.relationTypes().contains(edge.relationType())
                || edge.status() != null && !DslValidator.relationStatuses().contains(edge.status())) return false;
        var source = endpoints.get(edge.sourceCode());
        var target = endpoints.get(edge.targetCode());
        return source != null && target != null && definition.allows(source.root(), edge.relationType(), target.root())
                && (!edge.bidirectional() || definition.allows(target.root(), edge.relationType(), source.root()));
    }

    private record Adjacency(Map<String, List<Relationship>> outgoing, Map<String, List<Relationship>> incoming) {
        Stream<Relationship> at(String code, boolean bothDirections) {
            var forward = outgoing.getOrDefault(code, List.of()).stream();
            return bothDirections ? Stream.concat(forward, incoming.getOrDefault(code, List.of()).stream()) : forward;
        }
    }

    private static Adjacency adjacency(List<Relationship> edges) {
        Map<EdgeKey, List<Relationship>> assertions = edges.stream().distinct().collect(Collectors.groupingBy(EdgeKey::new));
        var unique = assertions.values().stream().filter(rows -> rows.size() == 1)
                .map(List::getFirst).filter(edge -> !"rejected".equals(edge.status()))
                .sorted(Comparator.comparing(Relationship::sourceCode).thenComparing(Relationship::relationType)
                        .thenComparing(Relationship::targetCode)).toList();
        return new Adjacency(
                unique.stream().collect(Collectors.groupingBy(Relationship::sourceCode, Collectors.toUnmodifiableList())),
                unique.stream().collect(Collectors.groupingBy(Relationship::targetCode, Collectors.toUnmodifiableList())));
    }

    public final class Selection {
        private final AnalysisModelBinding binding;
        private final RelationCompatibilityMatrix matrix;
        private final CatalogueEdges catalogue;
        private final ProjectEdges project;
        private final List<RootCatalogueSnapshot> snapshots;

        private Selection(AnalysisModelBinding binding, CatalogueEdges catalogue, ProjectEdges project, List<RootCatalogueSnapshot> snapshots) {
            this.binding = binding;
            this.matrix = new RelationCompatibilityMatrix(catalogue.definition());
            this.catalogue = catalogue;
            this.project = project;
            this.snapshots = List.copyOf(snapshots);
        }

        /** Project decisions, retained endpoint identities and profile direction are checked before either endpoint is added. */
        public Ranking expand(Ranking ranking, Set<String> selectedRoots, int limitPerRoot) {
            return expand(ranking, selectedRoots, limitPerRoot, null);
        }

        /** Recheck the complete requirement, including exclusions outside a sampled passage. */
        public Ranking expand(Ranking ranking, Set<String> selectedRoots, int limitPerRoot, String original) {
            return expand(ranking, selectedRoots, limitPerRoot, original, catalogue.context().match(original));
        }

        /** Only the live view shows accepted model neighbours beyond the admitted analysis cohort. */
        public Ranking expandLive(Ranking ranking, Set<String> selectedRoots, int limitPerRoot, String original) {
            var evidence = catalogue.context().match(original);
            var result = expand(ranking, selectedRoots, limitPerRoot, original, evidence);
            if (result.relationships().size() >= MAX_SHOWN) return result;
            try (var ignored = AdmittedRelationRules.open(binding)) {
                var accepted = result.nodes().stream()
                        .filter(node -> "DIRECT".equals(node.retrievalProvenance()) && eligible(node, selectedRoots))
                        .flatMap(node -> project.adjacency().at(node.code(), true))
                        .filter(project::accepted)
                        .filter(edge -> inScope(edge.sourceCode(), selectedRoots) && inScope(edge.targetCode(), selectedRoots))
                        .filter(edge -> !evidence.excluded().contains(edge.sourceCode())
                                && !evidence.excluded().contains(edge.targetCode()))
                        .filter(this::permits);
                return CatalogueCandidateExpansion.withRecordedNeighbors(result, accepted.iterator(),
                        catalogue.nodes(), limitPerRoot, MAX_SHOWN);
            }
        }

        private Ranking expand(Ranking ranking, Set<String> selectedRoots, int limitPerRoot, String original,
                               CatalogueSearchContext.Evidence evidence) {
            ranking = CatalogueCandidateExpansion.exclude(ranking, evidence.excluded(), catalogue.nodes());
            var direct = ranking.nodes().stream().filter(Node::architectureCandidate)
                    .filter(node -> inScope(node.code(), selectedRoots)).limit(CandidateCohort.MAX_CANDIDATES).toList();
            var seeds = direct.stream().map(Node::code).collect(Collectors.toUnmodifiableSet());
            var graph = prepared == null ? null : prepared.readCurrent(snapshots, seeds).orElse(null);
            if (graph == null) return ranking.withRelationships(select(ranking.nodes(), selectedRoots));
            if (!binding.analysisCatalogueRevision().equals(graph.catalogueRevision()))
                throw new IllegalStateException("Prepared catalogue revision differs from admission");
            List<Hypothesis> allowed;
            try (var ignored = AdmittedRelationRules.open(binding)) {
                allowed = graph.hypotheses().stream()
                        .filter(h -> seeds.contains(h.sourceCode()) || seeds.contains(h.targetCode()))
                        .filter(h -> inScope(h.sourceCode(), selectedRoots) && inScope(h.targetCode(), selectedRoots))
                        .filter(h -> !evidence.excluded().contains(h.sourceCode()) && !evidence.excluded().contains(h.targetCode()))
                        // Selecting a service does not justify introducing every consumer of that service.
                        .filter(h -> original == null || seeds.contains(h.sourceCode()) || evidence.supported().contains(h.sourceCode())
                                || !("USES".equals(h.relationType()) || "DEPENDS_ON".equals(h.relationType())))
                        .filter(this::permittedHypothesis).toList();
            }
            if (allowed.isEmpty() && PreparedRelationGraph.BUNDLED_EDITORIAL_SOURCE.equals(graph.modelFingerprint())) {
                return ranking.withRelationships(select(ranking.nodes(), selectedRoots));
            }
            var expanded = CatalogueCandidateExpansion.expand(ranking, direct, graph, allowed,
                    catalogue.nodes(), limitPerRoot, evidence.supported());
            return expanded.withRelationships(select(expanded.nodes(), selectedRoots));
        }

        private boolean inScope(String code, Set<String> selectedRoots) {
            var node = catalogue.endpoints().get(code);
            return node != null && binding.rootCodes().contains(node.root())
                    && (selectedRoots.isEmpty() || selectedRoots.contains(node.root()));
        }

        private boolean permittedHypothesis(Hypothesis h) {
            var key = new EdgeKey(h.sourceCode(), h.targetCode(), h.relationType());
            if (project.overrides().contains(key) || catalogue.recorded().contains(key)
                    || !DslValidator.relationTypes().contains(h.relationType())) return false;
            var source = catalogue.endpoints().get(h.sourceCode());
            var target = catalogue.endpoints().get(h.targetCode());
            return Objects.equals(catalogue.nodes().get(h.sourceCode()).uuid(), h.sourceUuid())
                    && Objects.equals(catalogue.nodes().get(h.targetCode()).uuid(), h.targetUuid())
                    && matrix.isCompatible(source.root(), target.root(), RelationType.valueOf(h.relationType()));
        }

        public Set<CandidateCohort.RejectedRelation> rejectedWithin(Set<String> candidates) {
            return project.rejections().stream().filter(edge -> candidates.contains(edge.sourceCode())
                    && candidates.contains(edge.targetCode())).map(edge -> new CandidateCohort.RejectedRelation(
                            edge.sourceCode(), edge.targetCode(), edge.type())).collect(Collectors.toUnmodifiableSet());
        }

        private Stream<Relationship> recorded(String endpoint, boolean bothDirections) {
            return Stream.concat(catalogue.adjacency().at(endpoint, bothDirections)
                    .filter(edge -> !project.overrides().contains(new EdgeKey(edge))),
                    project.adjacency().at(endpoint, bothDirections));
        }

        /** Search may add a neighbour, but may not turn it into a second seed or bypass a project rejection. */
        public RelationNeighborhood<Relationship> neighbors(Set<String> seeds) {
            try (var ignored = AdmittedRelationRules.open(binding)) {
                var rows = seeds.stream().filter(code -> inScope(code, Set.of()))
                        .flatMap(code -> recorded(code, true))
                        .filter(edge -> inScope(edge.sourceCode(), Set.of()) && inScope(edge.targetCode(), Set.of()))
                        .filter(this::permits).distinct().limit(RelationNeighborhood.READ_LIMIT).toList();
                return new RelationNeighborhood<>(rows, false);
            }
        }

        private boolean eligible(Node node, Set<String> selectedRoots) {
            return node.architectureCandidate() && inScope(node.code(), selectedRoots)
                    && catalogue.endpoints().get(node.code()).root().equals(node.taxonomyRoot())
                    && (node.score() != null && Double.isFinite(node.score()) && node.score() > 0
                        || "PREPARED_RELATION".equals(node.retrievalProvenance())
                        || "REVIEW_HINT".equals(node.retrievalProvenance()));
        }

        public List<Relationship> select(List<Node> rankedNodes, Set<String> selectedRoots) {
            Map<String, Node> candidates = new HashMap<>();
            for (var node : rankedNodes) {
                if (eligible(node, selectedRoots)) candidates.put(node.code(), node);
            }
            try (var ignored = AdmittedRelationRules.open(binding)) {
                return candidates.keySet().stream().flatMap(code -> recorded(code, false))
                        .filter(edge -> candidates.containsKey(edge.targetCode()) && permits(edge))
                        .sorted(Comparator.comparing((Relationship edge) ->
                                        jointScore(candidates.get(edge.sourceCode()), candidates.get(edge.targetCode())),
                                        Comparator.nullsLast(Comparator.reverseOrder()))
                                .thenComparing(Relationship::sourceCode).thenComparing(Relationship::targetCode)
                                .thenComparing(Relationship::relationType)).limit(MAX_SHOWN).toList();
            }
        }

        private static Double jointScore(Node from, Node to) {
            return from.score() == null || to.score() == null ? null : Math.min(from.score(), to.score());
        }

        private boolean permits(Relationship edge) {
            var source = catalogue.endpoints().get(edge.sourceCode()).root();
            var target = catalogue.endpoints().get(edge.targetCode()).root();
            var type = RelationType.valueOf(edge.relationType());
            return matrix.isCompatible(source, target, type)
                    && (!edge.bidirectional() || matrix.isCompatible(target, source, type));
        }
    }
}
