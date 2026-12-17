package com.taxonomy.catalog.snapshot;

import com.taxonomy.catalog.service.CatalogueOverlayService.NodeMetadata;
import com.taxonomy.catalog.service.CatalogueOverlayService.OverlayMetadata;
import com.taxonomy.dsl.admbw.AdmbwFffmlvProfile;
import com.taxonomy.dto.AnalysisModelBinding;
import com.taxonomy.dto.AnalysisScope;
import com.taxonomy.dto.PreparedRelationGraph;
import com.taxonomy.catalog.relations.CatalogueRelationPreparationStore;
import java.util.Optional;
import com.taxonomy.dto.CatalogueAnalysisPreview.Node;
import com.taxonomy.dto.CatalogueAnalysisPreview.Ranking;
import com.taxonomy.dto.CatalogueAnalysisPreview.Relationship;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class CataloguePreviewRelationIndexTest {
    private static final String COMMIT = "a".repeat(40);
    private static final String REVISION = CatalogueSnapshotServiceTest.provenance(null).id();
    private static final CatalogueSourceIdentity SOURCE = new CatalogueSourceIdentity("repo", "desk", "draft", COMMIT);
    private static final Relationship USES = new Relationship("UA-1", "CR-1", "USES", "project-source", "proposed", false);
    private static final Relationship ACCEPTED = new Relationship("UA-1", "CR-1", "USES", "review", "accepted",
            false, "The client delegates authentication to the shared service.");
    private static final Relationship FULFILLS = new Relationship("CR-1", "CP-1", "FULFILLS", "retained-source", "accepted", false);
    private static final AnalysisModelBinding.Reference ADMBW = new AnalysisModelBinding.Reference(
            "contract", "federal", null, null, Map.of("rule", AdmbwFffmlvProfile.ID,
                    "role", "binding", "scope", "architecture", "edition", "2", "section", "C1-S1"));
    private final CatalogueSnapshotService archives = mock(CatalogueSnapshotService.class);
    private final CataloguePreviewRelationIndex index = new CataloguePreviewRelationIndex(archives);

    @Test
    void livePreviewKeepsReviewedDirectionAndEvidenceOneHopFromDirectHitsOnly() {
        var view = index.open(binding(SOURCE, "a", Set.of(), List.of()), roots(SOURCE),
                List.of(project(ACCEPTED, "UA", "CR"), project(FULFILLS, "CR", "CP")));
        var app = match("UA-1", "UA");
        var direct = new Ranking("CATALOGUE_LEXICAL", List.of(app), List.of());
        var live = view.expandLive(direct, Set.of(), 12, "Client");
        assertThat(live.relationships()).containsExactly(ACCEPTED);
        assertThat(live.nodes()).extracting(Node::code).containsExactlyInAnyOrder("UA", "UA-1", "CR", "CR-area", "CR-1");
        assertThat(live.nodes()).filteredOn(Node::architectureCandidate).extracting(Node::retrievalProvenance)
                .containsExactly("DIRECT", "RECORDED_RELATION");
        assertThat(view.expand(direct, Set.of(), 12, "Client")).isEqualTo(direct);
        assertThat(view.expandLive(direct, Set.of("UA"), 12, "Client")).isEqualTo(direct);

        var service = match("CR-1", "CR");
        var reverse = new Ranking(direct.method(), List.of(service), List.of());
        assertThat(view.expandLive(reverse, Set.of(), 12, "Service").relationships())
                .containsExactlyInAnyOrder(ACCEPTED, FULFILLS);
        var both = new Ranking(direct.method(), List.of(app, service), List.of());
        var scoped = view.expandLive(both, Set.of("UA", "CR"), 12, "Client and service");
        assertThat(scoped.nodes()).containsExactly(app, service);
        assertThat(scoped.relationships()).containsExactly(ACCEPTED);

        for (var origin : List.of("PREPARED_RELATION", "RECORDED_RELATION", "ARCHITECTURE_FRAGMENT")) {
            var indirect = new Node("CR-1", "CR-area", "CR", "Service", null, null, "CATEGORY", true, null, origin);
            var other = new Ranking(direct.method(), List.of(indirect), List.of());
            assertThat(view.expandLive(other, Set.of(), 12, "Client")).isEqualTo(other);
        }
        for (var score : List.of(0d, -1d, Double.NaN, Double.POSITIVE_INFINITY)) {
            var invalid = new Node("UA-1", "UA", "UA", "Client", null, score, "CATEGORY", true, null);
            var other = new Ranking(direct.method(), List.of(invalid), List.of());
            assertThat(view.expandLive(other, Set.of(), 12, "Client")).isEqualTo(other);
        }
    }

    @Test
    void anAcceptedServiceCannotReenterTheLiveViewAgainstAnExplicitScopeExclusion() throws Exception {
        var binding = binding(SOURCE, "a", Set.of(), List.of());
        var roots = CatalogueVocabularyBenchmark.snapshots().stream()
                .filter(root -> binding.rootCodes().contains(root.rootCode()))
                .map(root -> new RootCatalogueSnapshot(root.schemaVersion(), SOURCE, root.rootCode(), root.nodes(),
                        root.overlayMetadata(), root.catalogueProvenance())).toList();
        var service = new Relationship("CR-1006", "CP-1123", "FULFILLS", "review", "accepted", false);
        var view = index.open(binding, roots, List.of(project(service, "CR", "CP")));
        var capability = new Ranking("CATALOGUE_LEXICAL", List.of(match("CP-1123", "CP")), List.of());
        assertThat(view.expandLive(capability, Set.of(), 12, "Access").relationships()).containsExactly(service);
        assertThat(view.expandLive(capability, Set.of(), 12, "By post. No IT systems are required."))
                .isEqualTo(capability);
    }

    @Test
    void liveNeighboursRequireAnUnambiguousProjectAcceptanceAndCurrentBriefPermission() {
        var roots = roots(SOURCE);
        when(archives.previewRelationships(roots)).thenReturn(List.of(ACCEPTED));
        var direct = new Ranking("CATALOGUE_LEXICAL", List.of(match("UA-1", "UA")), List.of());
        var accepted = project(ACCEPTED, "UA", "CR");
        var rejected = project(new Relationship("UA-1", "CR-1", "USES", "review", "rejected", false), "UA", "CR");
        var foreign = new CataloguePreviewRelationIndex.ProjectRelation(ACCEPTED, "UA", "CR",
                "01010101-0101-4101-a101-010101010101", null);
        var reversed = project(new Relationship("CR-1", "UA-1", "USES", "review", "accepted", false), "CR", "UA");
        var unreviewed = project(new Relationship("UA-1", "CR-1", "USES", "draft", null, false), "UA", "CR");
        var both = project(new Relationship("UA-1", "CR-1", "RELATED_TO", "review", "accepted", true), "UA", "CR");
        var veto = project(new Relationship("CR-1", "UA-1", "RELATED_TO", "review", "rejected", false), "CR", "UA");
        for (var rows : List.of(List.<CataloguePreviewRelationIndex.ProjectRelation>of(), List.of(unreviewed),
                List.of(rejected), List.of(accepted, rejected), List.of(both, veto), List.of(project(USES, "UA", "CR")),
                List.of(project(ACCEPTED, "CP", "CR")), List.of(foreign), List.of(reversed))) {
            var view = new CataloguePreviewRelationIndex(archives)
                    .open(binding(SOURCE, "b", Set.of(), List.of()), roots, rows);
            assertThat(view.expandLive(direct, Set.of(), 12, "Client")).as("rows %s", rows).isEqualTo(direct);
        }
        for (var restricted : List.of(binding(SOURCE, "a", Set.of("USES"), List.of()),
                binding(SOURCE, "a", Set.of(), List.of(ADMBW)))) {
            var view = index.open(restricted, roots, List.of(accepted));
            assertThat(view.expandLive(direct, Set.of(), 12, "Client")).isEqualTo(direct);
        }
    }

    @Test
    void liveNeighboursRespectBothCapsWithoutHidingDirectRanksOrLeavingDanglingEdges() {
        var services = new java.util.ArrayList<RootCatalogueSnapshot.Node>();
        services.add(node("CR", "CR", null, 0));
        var edges = new java.util.ArrayList<CataloguePreviewRelationIndex.ProjectRelation>();
        for (int i = 1; i <= 26; i++) {
            services.add(node("CR-" + i, "CR", "CR", 1));
            edges.add(project(new Relationship("UA-1", "CR-" + i, "USES", "review", "accepted", false), "UA", "CR"));
        }
        var roots = List.of(root(SOURCE, "CR", services.toArray(RootCatalogueSnapshot.Node[]::new)),
                roots(SOURCE).get(1), roots(SOURCE).get(2));
        var view = index.open(binding(SOURCE, "b", Set.of(), List.of()), roots, edges);
        var direct = new Ranking("CATALOGUE_LEXICAL", List.of(match("UA-1", "UA"), match("CR-26", "CR")), List.of());
        for (int limit : List.of(1, 2, 26)) {
            var live = view.expandLive(direct, Set.of(), limit, "Client");
            assertThat(live.nodes()).containsAll(direct.nodes());
            assertThat(live.relationships()).hasSize(Math.min(limit, 24));
            assertThat(live.nodes()).filteredOn(node -> node.architectureCandidate() && "CR".equals(node.taxonomyRoot()))
                    .extracting(Node::code).containsExactlyElementsOf(
                            live.relationships().stream().map(Relationship::targetCode).toList());
        }
    }

    @Test
    void retainsTypedDirectionAndSourceStatusForBothScopedMatches() {
        var roots = roots(SOURCE);
        when(archives.previewRelationships(roots)).thenReturn(List.of(FULFILLS));
        var view = index.open(binding(SOURCE, "b", Set.of(), List.of()), roots, List.of(project(USES, "UA", "CR")));
        var matches = matches();
        assertThat(view.select(matches, Set.of())).containsExactly(FULFILLS, USES);
        assertThat(view.neighbors(Set.of("UA-1")).relations()).containsExactly(USES);
        assertThat(view.neighbors(Set.of("CR-1")).relations()).containsExactlyInAnyOrder(USES, FULFILLS);
        assertThat(view.neighbors(Set.of("CR-1", "CP-1")).relations()).containsExactlyInAnyOrder(USES, FULFILLS);
        assertThat(view.neighbors(Set.of("outside", "CR")).relations()).isEmpty();
        assertThat(view.select(matches, Set.of("UA", "CR"))).containsExactly(USES);
        assertThat(view.select(matches, Set.of("UA"))).isEmpty();
        assertThat(view.select(matches.stream().filter(n -> !n.code().equals("CR-1")).toList(), Set.of())).isEmpty();
    }

    @Test
    void filtersIllegalDirectionsNavigationWrappersAndUnverifiedProjectEndpointTypes() {
        var roots = roots(SOURCE);
        when(archives.previewRelationships(roots)).thenReturn(List.of(
                new Relationship("CR", "CP-1", "FULFILLS", "root seed", "accepted", false),
                new Relationship("CR-area", "CP-1", "FULFILLS", "wrapper", "accepted", false),
                new Relationship("CR-1", "UA-1", "USES", "wrong direction", "accepted", false)));
        var view = index.open(binding(SOURCE, "b", Set.of(), List.of()), roots, List.of(project(USES, "CP", "CR")));
        assertThat(view.select(matches(), Set.of())).isEmpty();
    }

    @Test
    void isolatesModelDigestsAndDoesNotRestoreAProjectRejectionFromCatalogueEvidence() {
        var roots = roots(SOURCE);
        when(archives.previewRelationships(roots)).thenReturn(List.of(USES));
        var rejected = new Relationship("UA-1", "CR-1", "USES", "recorded decision", "rejected", false);
        var first = index.open(binding(SOURCE, "b", Set.of(), List.of()), roots, List.of(project(rejected, "UA", "CR")));
        var next = index.open(binding(SOURCE, "c", Set.of(), List.of()), roots, List.of());
        assertThat(first.select(matches(), Set.of())).isEmpty();
        assertThat(first.neighbors(Set.of("CR-1")).relations()).isEmpty();
        assertThat(next.neighbors(Set.of("CR-1")).relations()).containsExactly(USES);
        assertThat(next.select(matches(), Set.of())).containsExactly(USES);
        var foreign = new CatalogueSourceIdentity("other-repo", "desk", "draft", COMMIT);
        assertThatThrownBy(() -> index.open(binding(foreign, "c", Set.of(), List.of()), roots, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void freezesOnlyCandidateLocalRejectionsIncludingTheCanonicalReverseOfBidirectionalDecisions() {
        var roots = roots(SOURCE);
        var both = new Relationship("UA-1", "CR-1", "RELATED_TO", "review decision", "rejected", true);
        var view = index.open(binding(SOURCE, "b", Set.of(), List.of()), roots, List.of(project(both, "UA", "CR")));
        assertThat(view.rejectedWithin(Set.of("UA-1", "CR-1", "CP-1"))).containsExactlyInAnyOrder(
                new com.taxonomy.dto.CandidateCohort.RejectedRelation("UA-1", "CR-1", "RELATED_TO"),
                new com.taxonomy.dto.CandidateCohort.RejectedRelation("CR-1", "UA-1", "RELATED_TO"));
        assertThat(view.rejectedWithin(Set.of("UA-1", "CP-1"))).isEmpty();
    }

    @Test
    void appliesBriefExclusionsAndTheSpecificAdmbwDirections() {
        var roots = roots(SOURCE);
        when(archives.previewRelationships(roots)).thenReturn(List.of(FULFILLS));
        var recorded = List.of(project(USES, "UA", "CR"));
        var excluded = index.open(binding(SOURCE, "b", Set.of("FULFILLS"), List.of()), roots, recorded);
        assertThat(excluded.select(matches(), Set.of())).containsExactly(USES);
        assertThat(excluded.neighbors(Set.of("CR-1")).relations()).containsExactly(USES);
        var restricted = index.open(binding(SOURCE, "c", Set.of(), List.of(ADMBW)), roots, recorded);
        assertThat(restricted.select(matches(), Set.of())).containsExactly(FULFILLS);
        assertThat(restricted.neighbors(Set.of("CR-1")).relations()).containsExactly(FULFILLS);
    }

    @Test
    void dropsARecordedUuidThatDoesNotIdentifyTheRetainedEndpoint() {
        var roots = roots(SOURCE);
        var recorded = List.of(new CataloguePreviewRelationIndex.ProjectRelation(USES, "UA", "CR",
                "01010101-0101-4101-a101-010101010101", null));
        var view = index.open(binding(SOURCE, "b", Set.of(), List.of()), roots, recorded);
        assertThat(view.select(matches(), Set.of())).isEmpty();
    }

    @Test
    void rejectsAModelDigestMismatchEvenWhenTheParentCommitAgrees() {
        var captured = new CatalogueSourceIdentity("repo", "desk", "draft", COMMIT, "b".repeat(64));
        var admitted = binding(SOURCE, "c", Set.of(), List.of());
        assertThatThrownBy(() -> index.open(admitted, roots(captured), List.of()))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("authority");
    }

    @Test
    void expandsAMissingEndpointRestoresItsPathAndHonorsTheExactProjectDecision() {
        var roots = List.of(root(SOURCE, "CR", node("CR", "CR", null, 0), node("CR-area", "CR", "CR", 1),
                        node("CR-1", "CR", "CR-area", 2), node("CR-2", "CR", "CR-area", 2)),
                roots(SOURCE).get(1), roots(SOURCE).get(2));
        var store = mock(CatalogueRelationPreparationStore.class);
        var edge = prepared("h1", "UA-1", "CR-1", "USES");
        var overflow = prepared("h2", "UA-1", "CR-2", "USES");
        var secondHop = prepared("h3", "CR-1", "CP-1", "FULFILLS");
        var graph = new PreparedRelationGraph("prep", REVISION, "definition", "model", "policy", false,
                List.of(overflow, secondHop, edge));
        when(store.readCurrent(roots, Set.of("UA-1"))).thenReturn(Optional.of(graph));
        var index = new CataloguePreviewRelationIndex(archives, store);
        var binding = binding(SOURCE, "b", Set.of(), List.of());
        when(archives.captureRevision(SOURCE, REVISION, Set.of())).thenReturn(roots);
        var lexical = new RetainedCataloguePreview(archives, mock(SemanticCataloguePreview.class));
        var direct = lexical.open(SOURCE, REVISION).candidates("UA", Set.of(), 1);
        assertThat(direct.nodes()).filteredOn(Node::architectureCandidate).extracting(Node::code).containsExactly("UA-1");
        var view = index.open(binding, roots, List.of());
        var result = view.expand(direct, Set.of(), 1);
        assertThat(result.nodes()).extracting(Node::code).contains("UA-1", "CR", "CR-area", "CR-1");
        assertThat(result.nodes()).filteredOn(n -> n.code().equals("CR-1")).singleElement().satisfies(n -> {
            assertThat(n.score()).isNull();
            assertThat(n.architectureCandidate()).isTrue();
            assertThat(n.retrievalProvenance()).isEqualTo("PREPARED_RELATION");
        });
        assertThat(result.preparedFocus().hypotheses()).containsExactly(edge);
        assertThat(result.nodes()).extracting(Node::code).doesNotContain("CR-2", "CP-1");
        assertThat(view.expand(direct, Set.of("UA"), 1).preparedFocus().hypotheses()).isEmpty();
        var restricted = index.open(binding(SOURCE, "e", Set.of(), List.of(ADMBW)), roots, List.of());
        assertThat(restricted.expand(direct, Set.of(), 1).preparedFocus().hypotheses()).isEmpty();
        var rejected = new Relationship("UA-1", "CR-1", "USES", "decision", "rejected", false);
        var changed = index.open(binding(SOURCE, "c", Set.of(), List.of()), roots, List.of(project(rejected, "UA", "CR")));
        assertThat(changed.expand(direct, Set.of(), 1).nodes()).extracting(Node::code).doesNotContain("CR-1");
        var excluded = index.open(binding(SOURCE, "d", Set.of("USES"), List.of()), roots, List.of());
        assertThat(excluded.expand(direct, Set.of(), 1).preparedFocus().hypotheses()).isEmpty();
        var accepted = index.open(binding(SOURCE, "f", Set.of(), List.of()), roots, List.of(project(USES, "UA", "CR")));
        assertThat(accepted.expand(direct, Set.of(), 1).preparedFocus().hypotheses()).doesNotContain(edge);
        var bundled = new PreparedRelationGraph("package", REVISION, "definition", PreparedRelationGraph.BUNDLED_EDITORIAL_SOURCE,
                "package-policy", false, List.of(edge));
        when(store.readCurrent(roots, Set.of("UA-1"))).thenReturn(Optional.of(bundled));
        assertThat(restricted.expand(direct, Set.of(), 1)).isEqualTo(direct.withRelationships(List.of()));
        assertThat(changed.expand(direct, Set.of(), 1)).isEqualTo(direct.withRelationships(List.of()));
        assertThat(view.expand(direct, Set.of("UA"), 1)).isEqualTo(direct.withRelationships(List.of()));
        // An operation retains its original payload after a later read has withdrawn every hypothesis.
        var json = tools.jackson.databind.json.JsonMapper.builder().build();
        var captured = new com.taxonomy.dto.CandidateCohort(REVISION, result.method(), result.nodes().stream()
                .filter(Node::architectureCandidate).map(Node::code).toList(), Set.of(), result.preparedFocus());
        String saved = json.writeValueAsString(captured);
        when(store.readCurrent(roots, Set.of("UA-1"))).thenReturn(Optional.empty());
        assertThat(view.expand(direct, Set.of(), 1).preparedFocus()).isNull();
        assertThat(json.readValue(saved, com.taxonomy.dto.CandidateCohort.class)).isEqualTo(captured);
    }

    @Test
    void serviceAloneDoesNotSuggestEveryApplicationThatCouldUseIt() {
        var roots = roots(SOURCE);
        var store = mock(CatalogueRelationPreparationStore.class);
        var uses = prepared("use", "UA-1", "CR-1", "USES");
        var graph = new PreparedRelationGraph("prep", REVISION, "definition", "model", "policy", true, List.of(uses));
        when(store.readCurrent(roots, Set.of("CR-1"))).thenReturn(Optional.of(graph));
        when(store.readCurrent(roots, Set.of("CR-1", "UA-1"))).thenReturn(Optional.of(graph));
        var selection = new CataloguePreviewRelationIndex(archives, store)
                .open(binding(SOURCE, "c", Set.of(), List.of()), roots, List.of());
        var service = match("CR-1", "CR");
        var app = match("UA-1", "UA");
        var serviceOnly = new com.taxonomy.dto.CatalogueAnalysisPreview.Ranking(
                "CATALOGUE_LEXICAL", List.of(service), List.of());
        var result = selection.expand(serviceOnly, Set.of("CR", "UA"), 12, "A shared authentication service");
        assertThat(result.preparedFocus().hypotheses()).isEmpty();
        assertThat(result.nodes()).extracting(Node::code).doesNotContain("UA-1");
        var both = new com.taxonomy.dto.CatalogueAnalysisPreview.Ranking(
                "CATALOGUE_LEXICAL", List.of(service, app), List.of());
        var relevant = selection.expand(both, Set.of("CR", "UA"), 12, "The application authenticates users");
        assertThat(relevant.preparedFocus().hypotheses()).containsExactly(uses);
    }

    @Test
    void aNamedFunctionCanUseTheReservedSlotBeforeIncidentalSemanticNeighbors() {
        var ranked = List.of(match("UA-1", "UA"), match("UA-2", "UA"),
                match("CR-1", "CR"), match("CR-2", "CR"), match("CR-3", "CR"), match("CR-4", "CR"));
        var ranking = new Ranking("CATALOGUE_HYBRID", ranked, List.of());
        var incidental = prepared("incidental", "UA-1", "CR-5", "USES");
        var named = prepared("named", "UA-2", "CR-6", "USES");
        var graph = new PreparedRelationGraph("prep", REVISION, "definition", "model", "policy",
                true, List.of(incidental, named));
        var catalogue = new java.util.HashMap<String, RootCatalogueSnapshot.Node>();
        for (var hit : ranked) catalogue.put(hit.code(), node(hit.code(), hit.taxonomyRoot(), null, 0));
        catalogue.put("CR-5", node("CR-5", "CR", null, 0));
        catalogue.put("CR-6", node("CR-6", "CR", null, 0));
        var before = CatalogueCandidateExpansion.expand(ranking, ranked, graph, graph.hypotheses(), catalogue, 4, Set.of());
        var result = CatalogueCandidateExpansion.expand(ranking, ranked, graph, graph.hypotheses(), catalogue, 4, Set.of("UA-2"));
        assertThat(before.preparedFocus().hypotheses()).containsExactly(incidental);
        assertThat(result.preparedFocus().hypotheses()).containsExactly(named);
        assertThat(result.nodes()).extracting(Node::code).containsExactly("UA-1", "UA-2", "CR-1", "CR-2", "CR-3", "CR-6");
        assertThat(result.nodes().getLast().score()).isNull();
    }

    private static PreparedRelationGraph.Hypothesis prepared(String id, String source, String target, String type) {
        return new PreparedRelationGraph.Hypothesis(id, source, null, target, null, type,
                List.of(new PreparedRelationGraph.Evidence(source, "nameEn", source),
                        new PreparedRelationGraph.Evidence(target, "nameEn", target)),
                List.of("under contract"), "catalogue premise", "prep", REVISION, "model", "policy");
    }

    private static CataloguePreviewRelationIndex.ProjectRelation project(Relationship row, String from, String to) {
        return new CataloguePreviewRelationIndex.ProjectRelation(row, from, to);
    }

    private static AnalysisModelBinding binding(CatalogueSourceIdentity source, String hash, Set<String> excluded,
                                                List<AnalysisModelBinding.Reference> references) {
        return new AnalysisModelBinding(AnalysisModelBinding.State.BRIEF_UNASSIGNED, source.repositoryId(),
                source.workspaceId(), source.branch(), source.sourceCommit(), 1L, "WORKSPACE_REVISION",
                hash.repeat(64), REVISION, "standard-v1", Set.of("UA", "CR", "CP"), AnalysisScope.full(),
                null, Map.of(), references, excluded, null);
    }

    private static List<Node> matches() {
        return List.of(match("UA-1", "UA"), match("CR-1", "CR"), match("CP-1", "CP"),
                match("CR", "CR"), match("CR-area", "CR"));
    }

    private static Node match(String code, String root) {
        return new Node(code, null, root, code, null, 100d, "CATEGORY", true, null);
    }

    private static List<RootCatalogueSnapshot> roots(CatalogueSourceIdentity source) {
        return List.of(root(source, "CR", node("CR", "CR", null, 0), node("CR-area", "CR", "CR", 1),
                        node("CR-1", "CR", "CR-area", 2)),
                root(source, "CP", node("CP", "CP", null, 0), node("CP-1", "CP", "CP", 1)),
                root(source, "UA", node("UA", "UA", null, 0), node("UA-1", "UA", "UA", 1)));
    }

    private static RootCatalogueSnapshot root(CatalogueSourceIdentity source, String root,
                                              RootCatalogueSnapshot.Node... nodes) {
        return new RootCatalogueSnapshot(RootCatalogueSnapshot.SCHEMA_VERSION, source, root, List.of(nodes),
                new OverlayMetadata(false, "fixture", "fixture", "1", null, 0),
                CatalogueSnapshotServiceTest.provenance(null));
    }

    private static RootCatalogueSnapshot.Node node(String code, String root, String parent, int level) {
        var node = CatalogueSnapshotServiceTest.node(code, root, parent, code);
        node.setLevel(level);
        return RootCatalogueSnapshot.Node.capture(node, new NodeMetadata("CATEGORY", List.of(), 1, false, null), false);
    }
}
