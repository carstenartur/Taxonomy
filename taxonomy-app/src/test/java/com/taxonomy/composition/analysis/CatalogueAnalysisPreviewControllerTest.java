package com.taxonomy.composition.analysis;

import com.taxonomy.analysis.usecase.AnalysisAdmissionModelPort;
import com.taxonomy.analysis.usecase.PreviewRequirementUseCase;
import com.taxonomy.analysis.usecase.CandidateAnalysisAdmission;
import com.taxonomy.catalog.relations.CatalogueRelationPreparationStore;
import com.taxonomy.dto.PreparedRelationGraph;
import com.taxonomy.catalog.model.TaxonomyNode;
import com.taxonomy.catalog.snapshot.RetainedCataloguePreview;
import com.taxonomy.dto.CatalogueAnalysisPreview;
import com.taxonomy.catalog.provenance.CatalogueSourceJournal;
import com.taxonomy.catalog.service.CatalogueOverlayService;
import com.taxonomy.catalog.snapshot.CataloguePreviewIndex;
import com.taxonomy.catalog.snapshot.CataloguePreviewRelationIndex;
import com.taxonomy.catalog.snapshot.CatalogueSnapshotService;
import com.taxonomy.catalog.snapshot.CatalogueSourceIdentity;
import com.taxonomy.catalog.snapshot.RootCatalogueSnapshot;
import com.taxonomy.catalog.snapshot.SemanticCataloguePreview;
import com.taxonomy.dto.AnalysisMode;
import com.taxonomy.dto.AnalysisModelBinding;
import com.taxonomy.dto.OrganizationBlockMatch;
import com.taxonomy.reformulation.Statement.SourceSpan;
import com.taxonomy.dto.AnalysisScope;
import com.taxonomy.security.access.ApiAccessPolicy;
import com.taxonomy.security.access.ApiPermission;
import com.taxonomy.workspace.service.WorkspaceContext;
import com.taxonomy.workspace.service.WorkspaceResolver;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CatalogueAnalysisPreviewControllerTest {
    private static final String REVISION = "00000000-0000-0000-0000-000000000001";
    private static final String COMMIT = "a".repeat(40);
    private static final WorkspaceContext WORKSPACE = new WorkspaceContext("reader", "desk", "design", "civic");
    private static final CatalogueSourceIdentity SOURCE =
            new CatalogueSourceIdentity("civic", "desk", "design", COMMIT, "a".repeat(64));
    private final AnalysisAdmissionModelPort models = mock(AnalysisAdmissionModelPort.class, CALLS_REAL_METHODS);
    private final WorkspaceResolver workspaces = mock(WorkspaceResolver.class);
    private final CatalogueSnapshotService archives = mock(CatalogueSnapshotService.class);
    private final SemanticCataloguePreview semantic = mock(SemanticCataloguePreview.class);
    private final CatalogueAnalysisPreviewController controller =
            new CatalogueAnalysisPreviewController(new PreviewRequirementUseCase(models, workspaces,
                    (key, defaultValue) -> 240, new RetainedCataloguePreview(archives, semantic),
                    new CataloguePreviewRelationIndex(archives)), mock(com.taxonomy.analysis.usecase.JustifyPreviewNodeUseCase.class));

    @Test
    void editedTextUsesTheAuthorizedPinnedCatalogueAndContextAncestorsHaveNoScore() {
        admit();
        var roots = List.of(root());
        when(archives.captureRevision(SOURCE, REVISION, Set.of())).thenReturn(roots)
                .thenReturn(roots).thenThrow(new IllegalStateException("Missing archive"));
        var result = controller.preview(request("permits", Set.of("BP")));
        assertThat(result.getHeaders().getCacheControl()).isEqualTo("no-store");
        var first = result.getBody();
        assertThat(first.catalogueRevision()).isEqualTo(REVISION);
        assertThat(first.commit()).isEqualTo(COMMIT);
        assertThat(first.publishedCheckpoint()).isTrue();
        assertThat(first.method()).isEqualTo("CATALOGUE_LEXICAL");
        assertThat(first.nodes()).extracting(CatalogueAnalysisPreview.Node::code).containsExactly("BP", "BP-1");
        assertThat(first.nodes().getFirst().score()).isNull();
        assertThat(first.nodes().getLast().score()).isPositive();
        assertThat(controller.preview(request("zzzxq", Set.of())).getBody().nodes()).isEmpty();
        var unavailable = assertThrows(ResponseStatusException.class, () -> controller.preview(request("permit", Set.of())));
        assertThat(unavailable.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        verify(models, times(3)).capture(WORKSPACE, COMMIT, null, AnalysisScope.full());
    }

    @Test
    void warmupRequiresTheSelectedCatalogueAndReusesItsIndexWhenTextArrives() {
        admit();
        var roots = List.of(root());
        when(archives.captureRevision(SOURCE, REVISION, Set.of())).thenReturn(roots);
        assertThat(ApiAccessPolicy.resolve("POST", "/api/analysis/preview/prepare").permission()).isEqualTo(ApiPermission.ANALYSIS_RUN);
        var prepared = controller.prepare(request(null, Set.of()));
        assertThat(prepared.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
        var captured = org.mockito.ArgumentCaptor.forClass(CataloguePreviewIndex.class);
        verify(semantic).prepare(captured.capture(), eq(roots));
        controller.preview(request("permits", Set.of("BP")));
        verify(semantic).scores(same(captured.getValue()), eq(roots), eq("permits"));
        verify(archives, times(2)).captureRevision(SOURCE, REVISION, Set.of());
    }

    @Test
    void emptySemanticChannelRetainsLexicalMatches() {
        admit();
        var roots = List.of(root());
        when(archives.captureRevision(SOURCE, REVISION, Set.of())).thenReturn(roots);
        when(semantic.scores(any(), eq(roots), eq("permits"))).thenReturn(Optional.of(Map.of()));
        var result = controller.preview(request("permits", Set.of())).getBody();
        assertThat(result.method()).isEqualTo("CATALOGUE_HYBRID");
        assertThat(result.nodes()).extracting(CatalogueAnalysisPreview.Node::code).containsExactly("BP", "BP-1");
    }

    @Test
    void draftsSharingAParentCommitKeepDistinctSemanticQueryAuthorities() {
        String firstDigest = "b".repeat(64);
        String secondDigest = "c".repeat(64);
        when(workspaces.resolveUnambiguousContextForRead()).thenReturn(WORKSPACE);
        when(models.capture(WORKSPACE, COMMIT, 1L, AnalysisScope.full())).thenReturn(draft(1L, firstDigest));
        when(models.capture(WORKSPACE, COMMIT, 2L, AnalysisScope.full())).thenReturn(draft(2L, secondDigest));
        when(archives.captureRevision(any(CatalogueSourceIdentity.class), eq(REVISION), eq(Set.of())))
                .thenAnswer(call -> List.of(root(call.getArgument(0))));
        var first = controller.preview(new CatalogueAnalysisPreview.Request("permits", Set.of("BP"), COMMIT, 1L)).getBody();
        var second = controller.preview(new CatalogueAnalysisPreview.Request("permits", Set.of("BP"), COMMIT, 2L)).getBody();
        assertThat(List.of(first.semanticRevision(), second.semanticRevision())).containsExactly(1L, 2L);

        assertThat(first.publishedCheckpoint()).isFalse();
        assertThat(second.publishedCheckpoint()).isFalse();

        ArgumentCaptor<List<RootCatalogueSnapshot>> snapshots = ArgumentCaptor.captor();
        verify(semantic, times(2)).scores(any(), snapshots.capture(), eq("permits"));
        assertThat(snapshots.getAllValues()).extracting(roots -> roots.getFirst().source()).containsExactly(
                new CatalogueSourceIdentity("civic", "desk", "design", COMMIT, firstDigest),
                new CatalogueSourceIdentity("civic", "desk", "design", COMMIT, secondDigest));
    }

    @Test
    void hybridSearchBindsTheExactDraftAndRejectsMismatchedOrUnboundedRequests() {
        assertThat(ApiAccessPolicy.resolve("GET", "/api/relations/workspace-neighbors").permission())
                .isEqualTo(ApiPermission.ARCHITECTURE_READ);
        var digest = "c".repeat(64);
        when(workspaces.resolveUnambiguousContextForRead()).thenReturn(WORKSPACE);
        when(models.capture(WORKSPACE, null, 2L, AnalysisScope.full())).thenReturn(draft(2L, digest));
        when(archives.captureRevision(any(CatalogueSourceIdentity.class), eq(REVISION), eq(Set.of())))
                .thenAnswer(call -> List.of(root(call.getArgument(0))));
        var response = controller.neighbors(List.of("BP-1"), 2, null);
        assertThat(response.getHeaders().getCacheControl()).contains("no-store");
        var page = response.getBody();
        assertThat(page.semanticRevision()).isEqualTo(2);
        assertThat(page.workspaceId()).isEqualTo("desk");
        assertThat(page.repositoryId()).isEqualTo("civic");
        assertThat(page.branch()).isEqualTo("design");
        assertThat(page.commitId()).isEqualTo(COMMIT);
        assertThat(page.modelSha256()).isEqualTo(digest);
        assertThat(page.catalogueRevision()).isEqualTo(REVISION);
        assertThat(page.relations()).isEmpty();
        verifyNoInteractions(semantic);
        assertThat(assertThrows(ResponseStatusException.class, () -> controller.neighbors(List.of("BP-1"), 3, null))
                .getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(assertThrows(ResponseStatusException.class, () -> controller.neighbors(
                List.of("A", "B", "C", "D", "E", "F"), 2, null)).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    @Test
    void responseContainsKnownTypedProjectLinksOnlyWhenBothEndpointsAreSelected() {
        var binding = binding(Set.of("BP", "IP"));
        var edge = new CatalogueAnalysisPreview.Relationship("BP-1", "IP-1", "PRODUCES",
                "Reviewed design", "proposed", false);
        when(workspaces.resolveUnambiguousContextForRead()).thenReturn(WORKSPACE);
        doReturn(new AnalysisAdmissionModelPort.PreviewAdmission(binding,
                List.of(new CataloguePreviewRelationIndex.ProjectRelation(edge, "BP", "IP"))))
                .when(models).capturePreview(WORKSPACE, COMMIT, null, AnalysisScope.full());
        var bp = root();
        var ip = new RootCatalogueSnapshot(bp.schemaVersion(), SOURCE, "IP",
                List.of(node("IP", null, "Information products", "IP"),
                        node("IP-1", "IP", "Permit register", "IP")),
                bp.overlayMetadata(), bp.catalogueProvenance());
        when(archives.captureRevision(SOURCE, REVISION, Set.of())).thenReturn(List.of(bp, ip));

        assertThat(controller.preview(request("permits", Set.of("IP", "BP"))).getBody().relationships())
                .containsExactly(edge);
        assertThat(controller.preview(request("permits", Set.of("BP"))).getBody().relationships()).isEmpty();
    }

    @Test
    void livePreviewAddsOneAcceptedProjectNeighbourWithoutExpandingTheQueuedReview() {
        var binding = binding(Set.of("BP", "IP"));
        var edge = new CatalogueAnalysisPreview.Relationship("BP-1", "IP-1", "PRODUCES",
                "Reviewed design", "accepted", false, "The issuing office records each decision.");
        when(workspaces.resolveUnambiguousContextForRead()).thenReturn(WORKSPACE);
        doReturn(new AnalysisAdmissionModelPort.PreviewAdmission(binding,
                List.of(new CataloguePreviewRelationIndex.ProjectRelation(edge, "BP", "IP"))))
                .when(models).capturePreview(WORKSPACE, COMMIT, null, AnalysisScope.full());
        var bp = root();
        var ip = new RootCatalogueSnapshot(bp.schemaVersion(), SOURCE, "IP",
                List.of(node("IP", null, "Information products", "IP"), node("IP-1", "IP", "Ledger", "IP")),
                bp.overlayMetadata(), bp.catalogueProvenance());
        when(archives.captureRevision(SOURCE, REVISION, Set.of())).thenReturn(List.of(bp, ip));

        var preview = controller.preview(request("permits", Set.of())).getBody();
        assertThat(preview.relationships()).containsExactly(edge);
        assertThat(preview.nodes()).extracting(CatalogueAnalysisPreview.Node::code)
                .containsExactlyInAnyOrder("BP", "BP-1", "IP", "IP-1");
        assertThat(preview.nodes()).filteredOn(node -> node.code().equals("IP-1")).singleElement().satisfies(node -> {
            assertThat(node.retrievalProvenance()).isEqualTo("RECORDED_RELATION");
            assertThat(node.architectureCandidate()).isTrue();
            assertThat(node.score()).isNull();
            assertThat(node.nameEn()).isEqualTo("Ledger");
            assertThat(node.parentCode()).isEqualTo("IP");
        });
        assertThat(controller.preview(request("permits", Set.of("BP"))).getBody().relationships()).isEmpty();
        var admission = new CandidateAnalysisAdmission(new RetainedCataloguePreview(archives, semantic),
                new CataloguePreviewRelationIndex(archives), Optional.of(models));
        var cohort = admission.capture("permits", binding, WORKSPACE, AnalysisScope.full());
        assertThat(cohort.codes()).containsExactly("BP-1");
        assertThat(cohort.retrievalPlan().wholeSourceCodes()).containsExactly("BP-1");
        assertThat(cohort.preparedFocus()).isNull();
    }

    @Test
    void previewAndQueuedReviewKeepTheSameClosedOrganizationSuggestion() {
        var scope = new AnalysisScope(Set.of(), AnalysisMode.FULL, true);
        var binding = new AnalysisModelBinding(AnalysisModelBinding.State.RESOLVED, "civic", "desk", "design",
                COMMIT, null, "GIT_CHECKPOINT", "a".repeat(64), REVISION, "standard-v1", Set.of("BP"),
                scope, "1", Map.of("targetOrganizationId", "office"), List.of(), Set.of(), null);
        var text = "Issue permits";
        var match = new OrganizationBlockMatch("permits", "1", "Permit issuance", "f".repeat(64),
                "civic", binding.modelSha256(), "office", "city", "PREFER", new SourceSpan(0, text.length(), text),
                List.of(new OrganizationBlockMatch.Element("BP-1", "BusinessProcess", "Issue permits", false)), List.of());
        var access = new AnalysisAdmissionModelPort.PreviewAdmission(binding, List.of(), true, (source, codes, rejected) -> {
            assertThat(source).isEqualTo(text);
            assertThat(codes).containsExactly("BP-1");
            assertThat(rejected).isEmpty();
            return List.of(match);
        });
        doReturn(access).when(models).capturePreview(WORKSPACE, COMMIT, null, scope);
        when(workspaces.resolveUnambiguousContextForRead()).thenReturn(WORKSPACE);
        when(archives.captureRevision(SOURCE, REVISION, Set.of())).thenReturn(List.of(root()));
        var preview = controller.preview(new CatalogueAnalysisPreview.Request(text, Set.of("BP"), COMMIT, null, true)).getBody();
        assertThat(preview.organizationBlocks()).containsExactly(match);
        var admission = new CandidateAnalysisAdmission(new RetainedCataloguePreview(archives, semantic),
                new CataloguePreviewRelationIndex(archives), Optional.of(models));
        var cohort = admission.capture(text, binding, WORKSPACE, scope);
        assertThat(cohort.retrievalPlan().organizationBlocks()).isEqualTo(preview.organizationBlocks());
        assertThat(cohort.preparedFocus()).isNull();
        assertThat(preview.relationships()).isEmpty();
    }

    @Test
    void candidateAdmissionFreezesTheSameUnscoredCounterpartAsPreviewAndRefusesADifferentModel() {
        var binding = binding(Set.of("BP", "IP"));
        var bp = root();
        var ip = new RootCatalogueSnapshot(bp.schemaVersion(), SOURCE, "IP",
                List.of(node("IP", null, "Information products", "IP"),
                        node("IP-1", "IP", "Ledger", "IP")), bp.overlayMetadata(), bp.catalogueProvenance());
        var roots = List.of(bp, ip);
        when(archives.captureRevision(SOURCE, REVISION, Set.of())).thenReturn(roots);
        when(workspaces.resolveUnambiguousContextForRead()).thenReturn(WORKSPACE);
        var admitted = new AnalysisAdmissionModelPort.PreviewAdmission(binding, List.of());
        doReturn(admitted).when(models).capturePreview(WORKSPACE, COMMIT, null, AnalysisScope.full());
        var store = mock(CatalogueRelationPreparationStore.class);
        var hypothesis = new PreparedRelationGraph.Hypothesis("h", "BP-1", null, "IP-1", null, "PRODUCES",
                List.of(new PreparedRelationGraph.Evidence("BP-1", "nameEn", "permits"),
                        new PreparedRelationGraph.Evidence("IP-1", "nameEn", "Ledger")),
                List.of(), "Produces ledger", "prep", REVISION, "model", "policy");
        when(store.readCurrent(roots, Set.of("BP-1"))).thenReturn(Optional.of(new PreparedRelationGraph("prep",
                REVISION, "definition", "model", "policy", true, List.of(hypothesis))));
        var catalogue = new RetainedCataloguePreview(archives, semantic);
        var index = new CataloguePreviewRelationIndex(archives, store);
        var preview = new PreviewRequirementUseCase(models, workspaces, (key, fallback) -> 240, catalogue, index)
                .preview(request("permits", Set.of()));
        var admission = new CandidateAnalysisAdmission(catalogue, index, Optional.of(models));
        var cohort = admission.capture("permits", binding, WORKSPACE, AnalysisScope.full());
        assertThat(preview.nodes()).filteredOn(n -> n.code().equals("IP-1")).singleElement()
                .satisfies(n -> { assertThat(n.score()).isNull(); assertThat(n.architectureCandidate()).isTrue(); });
        assertThat(cohort.codes()).containsExactly("BP-1", "IP-1");
        assertThat(cohort.retrievalPlan()).isNotNull();
        cohort.requireSource("permits");
        assertThat(cohort.retrievalPlan().wholeSourceCodes()).containsExactly("BP-1");
        assertThat(cohort.retrievalPlan().queries()).singleElement()
                .satisfies(query -> assertThat(query.codes()).containsExactly("BP-1"));
        assertThat(cohort.preparedFocus()).isEqualTo(preview.preparedFocus());
        doReturn(new AnalysisAdmissionModelPort.PreviewAdmission(draft(7L, "c".repeat(64)), List.of()))
                .when(models).capturePreview(WORKSPACE, COMMIT, null, AnalysisScope.full());
        assertThat(assertThrows(ResponseStatusException.class,
                () -> admission.capture("permits", binding, WORKSPACE, AnalysisScope.full())).getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);
    }

    @Test
    void changedPortfolioVersionReusesExactLocalQueriesAndRebindsTheEntireCohort() {
        var binding = binding(Set.of("BP"));
        var snapshots = List.of(root());
        var scope = AnalysisScope.full();
        when(archives.captureRevision(SOURCE, REVISION, Set.of())).thenReturn(snapshots);
        doReturn(new AnalysisAdmissionModelPort.PreviewAdmission(binding, List.of())).when(models)
                .capturePreview(WORKSPACE, COMMIT, null, scope);
        var embedding = mock(com.taxonomy.catalog.service.LocalEmbeddingService.class);
        var scoring = spy(new SemanticCataloguePreview(embedding));
        var admission = new CandidateAnalysisAdmission(new RetainedCataloguePreview(archives, scoring),
                new CataloguePreviewRelationIndex(archives), Optional.of(models));
        String original = "Issue permits. Archive records. Keep a log.";
        String edited = "Notify the applicant. Archive records. Keep a log.";
        var first = admission.capturePortfolio(original, binding, WORKSPACE, scope, "reader", 1, 4);
        var second = admission.capturePortfolio(edited, binding, WORKSPACE, scope, "reader", 1, 4);

        verify(scoring).scores(any(), eq(snapshots), eq(" Archive records."));
        verify(scoring).scores(any(), eq(snapshots), eq(" Keep a log."));
        verify(scoring).scores(any(), eq(snapshots), eq(edited));
        verify(scoring).scores(any(), eq(snapshots), eq("Notify the applicant."));
        verify(archives, times(2)).captureRevision(SOURCE, REVISION, Set.of());
        verify(models, times(2)).capturePreview(WORKSPACE, COMMIT, null, scope);
        assertThrows(IllegalArgumentException.class, () -> first.requireSource(edited));
        second.requireSource(edited);
        assertThat(second.retrievalPlan().queries().get(1).span().start())
                .isGreaterThan(first.retrievalPlan().queries().get(1).span().start());
        assertThat(second).isEqualTo(admission.capture(edited, binding, WORKSPACE, scope));

        when(archives.captureRevision(SOURCE, REVISION, Set.of())).thenThrow(new IllegalStateException("Missing archive"));
        assertThrows(IllegalStateException.class, () -> admission.capturePortfolio(
                edited, binding, WORKSPACE, scope, "reader", 1, 4));
    }

    @Test
    void twoIndependentDirectHitsCarryTheirExactProjectRejectionIntoTheCohortWithoutAPreparation() {
        var binding = binding(Set.of("BP", "IP"));
        var bp = root();
        var ip = new RootCatalogueSnapshot(bp.schemaVersion(), SOURCE, "IP",
                List.of(node("IP", null, "Information products", "IP"),
                        node("IP-1", "IP", "Permit register", "IP")), bp.overlayMetadata(), bp.catalogueProvenance());
        when(archives.captureRevision(SOURCE, REVISION, Set.of())).thenReturn(List.of(bp, ip));
        var rejected = new CatalogueAnalysisPreview.Relationship("BP-1", "IP-1", "PRODUCES", "project", "rejected", false);
        var project = new CataloguePreviewRelationIndex.ProjectRelation(rejected, "BP", "IP");
        doReturn(new AnalysisAdmissionModelPort.PreviewAdmission(binding, List.of(project)))
                .when(models).capturePreview(WORKSPACE, COMMIT, null, AnalysisScope.full());
        var admission = new CandidateAnalysisAdmission(new RetainedCataloguePreview(archives, semantic),
                new CataloguePreviewRelationIndex(archives), Optional.of(models));
        var cohort = admission.capture("permits", binding, WORKSPACE, AnalysisScope.full());
        assertThat(cohort.codes()).containsExactlyInAnyOrder("BP-1", "IP-1");
        assertThat(cohort.preparedFocus()).isNull();
        assertThat(cohort.rejectedRelations()).containsExactly(
                new com.taxonomy.dto.CandidateCohort.RejectedRelation("BP-1", "IP-1", "PRODUCES"));
    }

    @Test
    void inputScopeAndAnalysisPermissionAreRequiredBeforeAnyScoring() {
        assertThat(ApiAccessPolicy.resolve("POST", "/api/analysis/preview").permission()).isEqualTo(ApiPermission.ANALYSIS_RUN);
        assertThat(ApiAccessPolicy.resolve("POST", "/api/analysis/preview/justify").permission()).isEqualTo(ApiPermission.ANALYSIS_RUN);
        for (String invalid : List.of("  ", "x".repeat(241))) {
            var error = assertThrows(ResponseStatusException.class, () -> controller.preview(request(invalid, Set.of())));
            assertThat(error.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        }
        verifyNoInteractions(workspaces, models);
        admit();
        var invalidRoot = assertThrows(ResponseStatusException.class, () -> controller.preview(request("permits", Set.of("foreign"))));
        assertThat(invalidRoot.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        verifyNoInteractions(archives, semantic);
    }

    private void admit() {
        when(workspaces.resolveUnambiguousContextForRead()).thenReturn(WORKSPACE);
        when(models.capture(WORKSPACE, COMMIT, null, AnalysisScope.full())).thenReturn(binding(Set.of("BP")));
    }

    private static AnalysisModelBinding binding(Set<String> roots) {
        return new AnalysisModelBinding(
                AnalysisModelBinding.State.BRIEF_UNASSIGNED, "civic", "desk", "design", COMMIT, null, "GIT_CHECKPOINT",
                "a".repeat(64), REVISION, "standard-v1", roots, AnalysisScope.full(), null,
                Map.of(), List.of(), Set.of(), null);
    }

    private static AnalysisModelBinding draft(long revision, String digest) {
        return new AnalysisModelBinding(AnalysisModelBinding.State.MODEL_UNCOMMITTED,
                "civic", "desk", "design", COMMIT, revision, "WORKSPACE_REVISION", digest,
                REVISION, "standard-v1", Set.of("BP"), AnalysisScope.full(), null,
                Map.of(), List.of(), Set.of(), null);
    }

    private static CatalogueAnalysisPreview.Request request(String text, Set<String> roots) {
        return new CatalogueAnalysisPreview.Request(text, roots, COMMIT, null);
    }

    private static RootCatalogueSnapshot root() {
        return root(SOURCE);
    }

    private static RootCatalogueSnapshot root(CatalogueSourceIdentity identity) {
        var unused = new CatalogueSourceJournal.InputReference(CatalogueSourceJournal.Use.NOT_USED, null, 0);
        var source = new CatalogueSourceJournal.Snapshot(REVISION, Instant.EPOCH, unused, unused, unused);
        var nodes = List.of(node("BP", null, "Operations"), node("BP-1", "BP", "Issue permits"));
        return new RootCatalogueSnapshot(2, identity, "BP", nodes,
                new CatalogueOverlayService.OverlayMetadata(false, "test", "test", "1", null, 0), source);
    }

    private static RootCatalogueSnapshot.Node node(String code, String parent, String name) {
        return node(code, parent, name, "BP");
    }

    private static RootCatalogueSnapshot.Node node(String code, String parent, String name, String root) {
        var node = new TaxonomyNode();
        node.setCode(code);
        node.setNameEn(name);
        node.setParentCode(parent);
        node.setTaxonomyRoot(root);
        node.setLevel(parent == null ? 0 : 1);
        return RootCatalogueSnapshot.Node.capture(node,
                new CatalogueOverlayService.NodeMetadata("CATEGORY", List.of(), 1, false, null), false);
    }
}
