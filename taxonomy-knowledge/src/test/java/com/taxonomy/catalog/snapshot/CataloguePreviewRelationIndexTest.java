package com.taxonomy.catalog.snapshot;

import com.taxonomy.catalog.service.CatalogueOverlayService.NodeMetadata;
import com.taxonomy.catalog.service.CatalogueOverlayService.OverlayMetadata;
import com.taxonomy.dsl.admbw.AdmbwFffmlvProfile;
import com.taxonomy.dto.AnalysisModelBinding;
import com.taxonomy.dto.AnalysisScope;
import com.taxonomy.dto.CatalogueAnalysisPreview.Node;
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
    private static final Relationship FULFILLS = new Relationship("CR-1", "CP-1", "FULFILLS", "retained-source", "accepted", false);
    private static final AnalysisModelBinding.Reference ADMBW = new AnalysisModelBinding.Reference(
            "contract", "federal", null, null, Map.of("rule", AdmbwFffmlvProfile.ID,
                    "role", "binding", "scope", "architecture", "edition", "2", "section", "C1-S1"));
    private final CatalogueSnapshotService archives = mock(CatalogueSnapshotService.class);
    private final CataloguePreviewRelationIndex index = new CataloguePreviewRelationIndex(archives);

    @Test
    void retainsTypedDirectionAndSourceStatusForBothScopedMatches() {
        var roots = roots(SOURCE);
        when(archives.previewRelationships(roots)).thenReturn(List.of(FULFILLS));
        var view = index.open(binding(SOURCE, "b", Set.of(), List.of()), roots, List.of(project(USES, "UA", "CR")));
        var matches = matches();
        assertThat(view.select(matches, Set.of())).containsExactly(FULFILLS, USES);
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
        assertThat(next.select(matches(), Set.of())).containsExactly(USES);
        var foreign = new CatalogueSourceIdentity("other-repo", "desk", "draft", COMMIT);
        assertThatThrownBy(() -> index.open(binding(foreign, "c", Set.of(), List.of()), roots, List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void appliesBriefExclusionsAndTheSpecificAdmbwDirections() {
        var roots = roots(SOURCE);
        when(archives.previewRelationships(roots)).thenReturn(List.of(FULFILLS));
        var recorded = List.of(project(USES, "UA", "CR"));
        var excluded = index.open(binding(SOURCE, "b", Set.of("FULFILLS"), List.of()), roots, recorded);
        assertThat(excluded.select(matches(), Set.of())).containsExactly(USES);
        var restricted = index.open(binding(SOURCE, "c", Set.of(), List.of(ADMBW)), roots, recorded);
        assertThat(restricted.select(matches(), Set.of())).containsExactly(FULFILLS);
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
