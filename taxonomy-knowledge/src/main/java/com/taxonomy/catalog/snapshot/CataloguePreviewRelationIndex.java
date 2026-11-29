package com.taxonomy.catalog.snapshot;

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

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/** Sparse adjacency of retained catalogue assertions and exact TaxDSL assertions. */
@Service
public class CataloguePreviewRelationIndex {
    private static final int MAX_SHOWN = 24;
    private final CatalogueSnapshotService archives;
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
                                  Map<String, List<Relationship>> adjacency) { }
    private record ProjectEdges(Map<String, List<Relationship>> adjacency, Set<EdgeKey> overrides) { }

    public record ProjectRelation(Relationship relationship, String sourceRoot, String targetRoot,
                                  String sourceUuid, String targetUuid) {
        public ProjectRelation(Relationship relationship, String sourceRoot, String targetRoot) {
            this(relationship, sourceRoot, targetRoot, null, null);
        }
    }

    public CataloguePreviewRelationIndex(CatalogueSnapshotService archives) {
        this.archives = archives;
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
        return new Selection(binding, catalogue, edges);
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
        return new CatalogueEdges(definition, endpoints, adjacency(edges));
    }

    private static ProjectEdges buildProject(Map<String, Endpoint> endpoints, List<ProjectRelation> recorded,
                                              CatalogueDefinition definition) {
        var edges = recorded.stream().filter(row -> valid(row.relationship(), endpoints, definition))
                .filter(row -> matches(endpoints.get(row.relationship().sourceCode()), row.sourceRoot(), row.sourceUuid())
                        && matches(endpoints.get(row.relationship().targetCode()), row.targetRoot(), row.targetUuid()))
                .map(ProjectRelation::relationship).toList();
        var overrides = edges.stream().map(EdgeKey::new).collect(Collectors.toUnmodifiableSet());
        return new ProjectEdges(adjacency(edges), overrides);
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

    private static Map<String, List<Relationship>> adjacency(List<Relationship> edges) {
        Map<EdgeKey, List<Relationship>> assertions = edges.stream().distinct().collect(Collectors.groupingBy(EdgeKey::new));
        return Map.copyOf(assertions.values().stream().filter(rows -> rows.size() == 1)
                .map(List::getFirst).filter(edge -> !"rejected".equals(edge.status()))
                .collect(Collectors.groupingBy(Relationship::sourceCode, Collectors.toUnmodifiableList())));
    }

    public final class Selection {
        private final AnalysisModelBinding binding;
        private final RelationCompatibilityMatrix matrix;
        private final CatalogueEdges catalogue;
        private final ProjectEdges project;

        private Selection(AnalysisModelBinding binding, CatalogueEdges catalogue, ProjectEdges project) {
            this.binding = binding;
            this.matrix = new RelationCompatibilityMatrix(catalogue.definition());
            this.catalogue = catalogue;
            this.project = project;
        }

        public List<Relationship> select(List<Node> rankedNodes, Set<String> selectedRoots) {
            Map<String, Double> scores = new HashMap<>();
            for (var node : rankedNodes) {
                var endpoint = catalogue.endpoints().get(node.code());
                if (endpoint != null && endpoint.root().equals(node.taxonomyRoot()) && node.architectureCandidate()
                        && node.score() != null && Double.isFinite(node.score()) && node.score() > 0
                        && binding.rootCodes().contains(endpoint.root())
                        && (selectedRoots.isEmpty() || selectedRoots.contains(endpoint.root()))) {
                    scores.put(node.code(), node.score());
                }
            }
            var available = new ArrayList<Relationship>();
            for (String source : scores.keySet()) {
                catalogue.adjacency().getOrDefault(source, List.of()).stream()
                        .filter(edge -> !project.overrides().contains(new EdgeKey(edge))).forEach(available::add);
                available.addAll(project.adjacency().getOrDefault(source, List.of()));
            }
            try (var ignored = AdmittedRelationRules.open(binding)) {
                return available.stream().filter(edge -> scores.containsKey(edge.targetCode()) && permits(edge))
                        .sorted(Comparator.<Relationship>comparingDouble(edge ->
                                        Math.min(scores.get(edge.sourceCode()), scores.get(edge.targetCode()))).reversed()
                                .thenComparing(Relationship::sourceCode).thenComparing(Relationship::targetCode)
                                .thenComparing(Relationship::relationType)).limit(MAX_SHOWN).toList();
            }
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
