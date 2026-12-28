package com.taxonomy.catalog.relations;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.taxonomy.catalog.provenance.CatalogueSourceJournal.InputReference;
import com.taxonomy.catalog.provenance.CatalogueSourceJournal.Snapshot;
import com.taxonomy.catalog.provenance.CatalogueSourceJournal.Use;
import com.taxonomy.catalog.relations.CatalogueRelationCandidates.Pair;
import com.taxonomy.catalog.relations.CatalogueRelationPreparationStore.Decision;
import com.taxonomy.catalog.snapshot.RootCatalogueSnapshot;
import com.taxonomy.catalog.snapshot.RootCatalogueSnapshot.Node;
import com.taxonomy.dsl.model.CatalogueDefinition;
import com.taxonomy.dsl.validation.RelationMetamodel;
import com.taxonomy.dto.PreparedRelationGraph;
import com.taxonomy.dto.PreparedRelationGraph.English;
import com.taxonomy.dto.PreparedRelationGraph.Evidence;
import com.taxonomy.dto.PreparedRelationGraph.Hypothesis;
import com.taxonomy.dto.PreparedRelationGraph.Publication;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Binds the shipped, editorially selected C3 hypotheses to the caller's retained source revision. */
final class BundledCatalogueRelations {
    private static final Logger LOG = LoggerFactory.getLogger(BundledCatalogueRelations.class);
    private static final String RESOURCE = "/data/prepared-catalogue-relations-v1.json";
    private static final CatalogueDefinition STANDARD = CatalogueDefinition.standard();
    private static final String DEFINITION = CatalogueDefinitionFingerprint.of(STANDARD);
    private static final BundledCatalogueRelations PACK = load();

    private record Edition(int schemaVersion, String id, Set<String> workbookSha256, String overlaySha256,
                           String relationsSha256, String metamodelVersion, String definitionFingerprint, List<Entry> entries,
                           List<PublicationSource> publications) { }
    private record Entry(String sourceCode, String sourceUuid, String targetCode, String targetUuid,
                         String relationType, List<Evidence> evidence, List<String> conditions, String rationale, English english,
                         @JsonInclude(JsonInclude.Include.NON_EMPTY) List<Passage> publicationEvidence) { }
    private record PublicationSource(String id, String title, String edition, String url, String sha256) {
        private PublicationSource { Publication.validateSource(id, title, edition, url, sha256); }
    }
    private record Passage(String publicationId, String locator) { }

    private final Edition edition;
    private final String preparationId;
    private final String policy;
    private final Set<String> endpoints;
    private final Map<Passage, Publication> publications;
    private volatile Binding last;

    private BundledCatalogueRelations(Edition edition) {
        this.edition = edition;
        if (edition.schemaVersion() != 1 || !"c3-starter-v1".equals(edition.id())
                || !RelationMetamodel.VERSION.equals(edition.metamodelVersion()) || !DEFINITION.equals(edition.definitionFingerprint())
                || edition.workbookSha256().isEmpty() || edition.workbookSha256().stream().anyMatch(hash -> !digest(hash))
                || !digest(edition.overlaySha256()) || !digest(edition.relationsSha256())
                || edition.entries().isEmpty()) {
            throw new IllegalArgumentException("Unsupported bundled relationship edition or source manifest");
        }
        var sourceById = new HashMap<String, PublicationSource>();
        if (edition.publications() != null) {
            for (var source : edition.publications()) {
                if (sourceById.putIfAbsent(source.id(), source) != null) {
                    throw new IllegalArgumentException("Duplicate catalogue publication " + source.id());
                }
            }
        }
        var citations = new HashMap<Passage, Publication>();
        var directedPairs = new HashSet<List<String>>();
        var codes = new HashSet<String>();
        for (var entry : edition.entries()) {
            if (!directedPairs.add(List.of(entry.sourceCode(), entry.targetCode())) || entry.sourceCode().equals(entry.targetCode())
                    || "RELATED_TO".equals(entry.relationType()) || !STANDARD.allows(root(entry.sourceCode()), entry.relationType(), root(entry.targetCode()))
                    || !validText(entry.rationale(), entry.conditions()) || entry.english() == null
                    || !validText(entry.english().rationale(), entry.english().conditions())
                    || entry.english().conditions().size() != entry.conditions().size()
                    || !UUID.fromString(entry.sourceUuid()).toString().equals(entry.sourceUuid())
                    || !UUID.fromString(entry.targetUuid()).toString().equals(entry.targetUuid())) {
                throw new IllegalArgumentException("Invalid directed pair in bundled catalogue relationships");
            }
            if (entry.publicationEvidence() != null) {
                var passages = entry.publicationEvidence();
                if (new HashSet<>(passages).size() != passages.size()) {
                    throw new IllegalArgumentException("Invalid publication citations for " + entry.sourceCode());
                }
                for (var passage : passages) {
                    var publication = sourceById.get(passage.publicationId());
                    if (publication == null) {
                        throw new IllegalArgumentException("Missing catalogue publication " + passage.publicationId());
                    }
                    citations.computeIfAbsent(passage, p -> new Publication(publication.id(), publication.title(),
                            publication.edition(), publication.url(), publication.sha256(), p.locator()));
                }
            }
            codes.add(entry.sourceCode());
            codes.add(entry.targetCode());
        }
        endpoints = Set.copyOf(codes);
        publications = Map.copyOf(citations);
        // Semantic content, including the rationale and conditions, identifies the published preparation.
        policy = sourceById.isEmpty() ? RelationCatalogue.hash(edition.id(), edition.entries(), DEFINITION)
                : RelationCatalogue.hash(edition.id(), edition.entries(), DEFINITION, new TreeMap<>(sourceById));
        preparationId = UUID.nameUUIDFromBytes(policy.getBytes(StandardCharsets.UTF_8)).toString();
    }

    private static boolean validText(String rationale, List<String> conditions) {
        return validText(rationale, 4000) && conditions != null && conditions.size() <= 16
                && conditions.stream().allMatch(condition -> validText(condition, 1024));
    }

    private static boolean validText(String value, int limit) { return value != null && !value.isBlank() && value.length() <= limit; }

    private static boolean digest(String value) { return value != null && value.matches("[a-f0-9]{64}"); }

    private static String root(String code) {
        String root = STANDARD.rootFromId(code);
        if (root == null || root.equals(code) || !STANDARD.rootCodes().contains(root))
            throw new IllegalArgumentException("Invalid C3 endpoint " + code);
        return root;
    }

    private static BundledCatalogueRelations load() {
        try (var input = BundledCatalogueRelations.class.getResourceAsStream(RESOURCE)) {
            if (input == null) throw new IOException("Resource is missing");
            return parse(input);
        } catch (IOException | RuntimeException failure) {
            LOG.warn("Bundled catalogue relationships are unavailable ({})", RESOURCE, failure);
            return null;
        }
    }

    static BundledCatalogueRelations parse(InputStream input) {
        return new BundledCatalogueRelations(new ObjectMapper().readValue(input, Edition.class));
    }

    /** Workbook-only overlays have no dependency on the active relation graph. */
    static boolean standardWorkbook(InputReference workbook) {
        return PACK != null && workbook.use() == Use.APPLIED && workbook.sha256() != null
                && PACK.edition.workbookSha256().contains(workbook.sha256());
    }

    static boolean owns(String id) { return PACK != null && PACK.preparationId.equals(id); }

    static Optional<PreparedRelationGraph> read(List<RootCatalogueSnapshot> roots) {
        return read(roots, null, null);
    }

    static Optional<PreparedRelationGraph> read(List<RootCatalogueSnapshot> roots, Set<String> incident, String id) {
        if (PACK == null || roots.isEmpty() || incident != null && incident.isEmpty()) return Optional.empty();
        var generation = roots.getFirst().catalogueProvenance();
        if (!PACK.supports(generation)) return Optional.empty();
        var selectedRoots = new HashSet<String>();
        for (var root : roots) {
            if (!selectedRoots.add(root.rootCode()) || !generation.equals(root.catalogueProvenance())
                    || root.catalogueDefinition() != null && !STANDARD.spec().equals(root.catalogueDefinition())) return Optional.empty();
        }
        var previous = PACK.last;
        if (previous != null && previous.matches(generation, roots)) return previous.selection().flatMap(index -> index.select(incident, id));

        var selected = new HashMap<String, WeakReference<List<Node>>>();
        var nodes = new HashMap<String, Node>();
        for (var snapshot : roots) {
            selected.put(snapshot.rootCode(), new WeakReference<>(snapshot.nodes()));
            for (var node : snapshot.nodes()) {
                if (PACK.endpoints.contains(node.code())) nodes.put(node.code(), node);
            }
        }
        var selection = PACK.bind(generation.id(), selectedRoots, nodes).map(IndexedGraph::new);
        PACK.last = new Binding(generation, Map.copyOf(selected), selection);
        return selection.flatMap(index -> index.select(incident, id));
    }

    private boolean supports(Snapshot generation) {
        var overlay = generation.overlay();
        return generation.workbook().use() == Use.APPLIED && edition.workbookSha256().contains(generation.workbook().sha256())
                && overlay.use() == Use.APPLIED && edition.overlaySha256().equals(overlay.sha256())
                && generation.relations().use() == Use.APPLIED && edition.relationsSha256().equals(generation.relations().sha256());
    }

    private Optional<PreparedRelationGraph> bind(String revision, Set<String> roots, Map<String, Node> nodes) {
        var hypotheses = new ArrayList<Hypothesis>();
        for (var entry : edition.entries()) {
            var sourceRoot = root(entry.sourceCode());
            var targetRoot = root(entry.targetCode());
            if (!roots.contains(sourceRoot) || !roots.contains(targetRoot)) continue;
            var source = nodes.get(entry.sourceCode());
            var target = nodes.get(entry.targetCode());
            if (source == null || !sourceRoot.equals(source.taxonomyRoot()) || !entry.sourceUuid().equals(source.uuid())
                    || target == null || !targetRoot.equals(target.taxonomyRoot()) || !entry.targetUuid().equals(target.uuid())) {
                return Optional.empty();
            }
            var pair = new Pair(source.code(), target.code(), List.of(entry.relationType()), policy);
            try {
                CatalogueRelationValidator.validate(pair, nodes, new Decision(source.code(), target.code(), "SUPPORTED",
                        entry.relationType(), entry.evidence(), entry.conditions(), entry.rationale()));
            } catch (IllegalArgumentException | NullPointerException failure) {
                LOG.warn("Bundled relationship {} to {} has no valid retained evidence", source.code(), target.code(), failure);
                return Optional.empty();
            }
            String id = RelationCatalogue.hash(policy, source.code(), target.code(), entry.relationType());
            hypotheses.add(new Hypothesis(id, source.code(), source.uuid(), target.code(), target.uuid(), entry.relationType(),
                    entry.evidence(), entry.conditions(), entry.rationale(), preparationId, revision,
                    PreparedRelationGraph.BUNDLED_EDITORIAL_SOURCE, policy, entry.english(),
                    entry.publicationEvidence() == null ? List.of() : entry.publicationEvidence().stream().map(publications::get).toList()));
        }
        if (hypotheses.isEmpty()) return Optional.empty();
        return Optional.of(new PreparedRelationGraph(preparationId, revision, DEFINITION, PreparedRelationGraph.BUNDLED_EDITORIAL_SOURCE,
                policy, false, hypotheses));
    }

    /** Both lookup paths retain the published order. A warm preview only visits incident edges. */
    static final class IndexedGraph {
        private final PreparedRelationGraph graph;
        private final Map<String, List<Integer>> incidentEdges = new HashMap<>();
        private final Map<String, Hypothesis> byId = new HashMap<>();

        IndexedGraph(PreparedRelationGraph graph) {
            this.graph = graph;
            for (int i = 0; i < graph.hypotheses().size(); i++) {
                var edge = graph.hypotheses().get(i);
                incidentEdges.computeIfAbsent(edge.sourceCode(), unused -> new ArrayList<>()).add(i);
                incidentEdges.computeIfAbsent(edge.targetCode(), unused -> new ArrayList<>()).add(i);
                byId.put(edge.id(), edge);
            }
        }

        Optional<PreparedRelationGraph> select(Set<String> incident, String id) {
            if (incident == null && id == null) return Optional.of(graph);
            List<Hypothesis> edges;
            if (id != null) {
                var edge = byId.get(id);
                if (edge == null || incident != null && !(incident.contains(edge.sourceCode())
                        || incident.contains(edge.targetCode()))) return Optional.empty();
                edges = List.of(edge);
            } else {
                var positions = new TreeSet<Integer>();
                for (var code : incident) positions.addAll(incidentEdges.getOrDefault(code, List.of()));
                if (positions.isEmpty()) return Optional.empty();
                edges = positions.stream().map(graph.hypotheses()::get).toList();
            }
            return Optional.of(new PreparedRelationGraph(graph.preparationId(), graph.catalogueRevision(),
                    graph.definitionFingerprint(), graph.modelFingerprint(), graph.policyFingerprint(), graph.complete(), edges));
        }
    }

    /** Snapshot capture reuses immutable node lists. Cache one selection without retaining its catalogue or workspace. */
    private record Binding(Snapshot generation, Map<String, WeakReference<List<Node>>> nodes, Optional<IndexedGraph> selection) {
        boolean matches(Snapshot other, List<RootCatalogueSnapshot> roots) {
            if (!generation.equals(other) || roots.size() != nodes.size()) return false;
            for (var root : roots) {
                var reference = nodes.get(root.rootCode());
                if (reference == null || !reference.refersTo(root.nodes())) return false;
            }
            return true;
        }
    }
}
