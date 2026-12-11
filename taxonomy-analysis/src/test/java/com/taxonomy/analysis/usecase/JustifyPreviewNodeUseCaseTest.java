package com.taxonomy.analysis.usecase;

import com.taxonomy.analysis.dag.RequirementReference;
import com.taxonomy.analysis.service.AnalysisFollowUpProviders;
import com.taxonomy.catalog.model.TaxonomyNode;
import com.taxonomy.catalog.provenance.CatalogueSourceJournal;
import com.taxonomy.catalog.service.CatalogueOverlayService;
import com.taxonomy.catalog.snapshot.CataloguePreviewRelationIndex;
import com.taxonomy.catalog.snapshot.CatalogueSnapshotService;
import com.taxonomy.catalog.snapshot.CatalogueSourceIdentity;
import com.taxonomy.catalog.snapshot.RetainedCataloguePreview;
import com.taxonomy.catalog.snapshot.RootCatalogueSnapshot;
import com.taxonomy.catalog.snapshot.SemanticCataloguePreview;
import com.taxonomy.dto.AnalysisLanguage;
import com.taxonomy.dto.AnalysisModelBinding;
import com.taxonomy.dto.AnalysisReasonLength;
import com.taxonomy.dto.AnalysisScope;
import com.taxonomy.dto.CatalogueAnalysisPreview;
import com.taxonomy.dto.TaxonomyResponsibilityLookup;
import com.taxonomy.workspace.service.WorkspaceContext;
import com.taxonomy.workspace.service.WorkspaceResolver;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class JustifyPreviewNodeUseCaseTest {
    private static final String COMMIT = "a".repeat(40), REVISION = "00000000-0000-0000-0000-000000000001";
    private static final String REQUIREMENT = "Issue permits and retain the record.";
    private static final WorkspaceContext WORKSPACE = new WorkspaceContext("reader", "desk", "design", "civic");
    private static final CatalogueSourceIdentity SOURCE = new CatalogueSourceIdentity("civic", "desk", "design", COMMIT, "a".repeat(64));
    private final CatalogueSnapshotService archives = mock(CatalogueSnapshotService.class);
    private final AnalysisAdmissionModelPort models = mock(AnalysisAdmissionModelPort.class, CALLS_REAL_METHODS);
    private final WorkspaceResolver workspaces = mock(WorkspaceResolver.class);
    private final PreviewRequirementUseCase previews = new PreviewRequirementUseCase(models, workspaces, (key, value) -> 2000,
            new RetainedCataloguePreview(archives, mock(SemanticCataloguePreview.class)), new CataloguePreviewRelationIndex(archives));
    private final JustifyLeafUseCase explanations = mock(JustifyLeafUseCase.class);
    private final AnalysisFollowUpProviders providers = mock(AnalysisFollowUpProviders.class);
    private final JustifyPreviewNodeUseCase useCase = new JustifyPreviewNodeUseCase(previews, explanations, providers, (key, value) -> value);
    private static final TaxonomyResponsibilityLookup.Assignment UNIT = new TaxonomyResponsibilityLookup.Assignment("permit-office", "Genehmigungsstelle", "BP");

    @BeforeEach void admit() {
        when(workspaces.resolveUnambiguousContextForRead()).thenReturn(WORKSPACE);
        when(models.capture(WORKSPACE, COMMIT, 4L, AnalysisScope.full())).thenReturn(binding("a".repeat(64)));
        var unused = new CatalogueSourceJournal.InputReference(CatalogueSourceJournal.Use.NOT_USED, null, 0);
        var provenance = new CatalogueSourceJournal.Snapshot(REVISION, Instant.EPOCH, unused, unused, unused);
        var root = new RootCatalogueSnapshot(2, SOURCE, "BP", List.of(node("BP", null), node("BP-1", "BP")),
                new CatalogueOverlayService.OverlayMetadata(false,"test","test","1",null,0),provenance);
        when(archives.captureRevision(SOURCE, REVISION, Set.of())).thenReturn(List.of(root));
    }

    @Test void previewIncludesTheInheritedUnitFromItsAdmittedModel() {
        var result = previews.preview(selection());
        assertThat(result.nodes()).filteredOn(node -> node.code().equals("BP-1")).singleElement()
                .satisfies(node -> assertThat(node.responsibility()).isEqualTo(UNIT));
        assertThat(result.nodes()).filteredOn(node -> node.code().equals("BP")).singleElement()
                .satisfies(node -> assertThat(node.responsibility()).isNull());
    }

    @Test void explanationUsesTheFrozenPathAndChosenLanguageWithoutInventedScores() {
        var pin = new AnalysisFollowUpProviders.Binding("CUSTOM_OPENAI", null, AnalysisReasonLength.STANDARD,
                AnalysisLanguage.GERMAN, RequirementReference.adHoc(REQUIREMENT));
        when(providers.bind(null, "CUSTOM_OPENAI", REQUIREMENT, "reader", WORKSPACE, AnalysisReasonLength.STANDARD, AnalysisLanguage.GERMAN))
                .thenReturn(pin);
        when(providers.execute(eq(pin), any())).thenAnswer(call -> call.<Supplier<?>>getArgument(1).get());
        when(explanations.require(any(), anyList())).thenReturn(new JustifyLeafResult("BP-1", "Begründung aus dem eingefrorenen Pfad"));
        var response = useCase.justify(request("BP-1", REVISION));
        assertThat(response.justification()).isEqualTo("Begründung aus dem eingefrorenen Pfad");
        var command = ArgumentCaptor.forClass(JustifyLeafCommand.class);
        ArgumentCaptor<List<TaxonomyNode>> path = ArgumentCaptor.captor();
        verify(explanations).require(command.capture(), path.capture());
        assertThat(command.getValue().scores()).isEmpty();
        assertThat(command.getValue().reasons()).isEmpty();
        assertThat(path.getValue()).extracting(TaxonomyNode::getCode).containsExactly("BP", "BP-1");
        assertThat(path.getValue().getLast().getNameEn()).isEqualTo("Issue permits");
        verify(models, times(2)).capture(WORKSPACE, COMMIT, 4L, AnalysisScope.full());
    }

    @Test void changedCatalogueAndForeignNodeAreRejectedBeforeAnyProviderCall() {
        assertThat(assertThrows(ResponseStatusException.class,
                () -> useCase.justify(request("BP-1", "another-catalogue"))).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(assertThrows(ResponseStatusException.class,
                () -> useCase.justify(request("CP-1", REVISION))).getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        verifyNoInteractions(providers, explanations);
    }

    @Test void changedModelDuringGenerationCannotPublishAnExplanationForTheOldSource() {
        var pin = new AnalysisFollowUpProviders.Binding("CUSTOM_OPENAI", null, AnalysisReasonLength.STANDARD,
                AnalysisLanguage.GERMAN, RequirementReference.adHoc(REQUIREMENT));
        when(providers.bind(any(), any(), any(), any(), any(), any(), any())).thenReturn(pin);
        when(providers.execute(eq(pin), any())).thenAnswer(call -> call.<Supplier<?>>getArgument(1).get());
        when(explanations.require(any(), anyList())).thenAnswer(call -> {
            when(models.capture(WORKSPACE, COMMIT, 4L, AnalysisScope.full())).thenReturn(binding("b".repeat(64)));
            return new JustifyLeafResult("BP-1", "Old source");
        });
        // Both archives can be read; the model identity itself still changed while the provider was working.
        when(archives.captureRevision(new CatalogueSourceIdentity("civic", "desk", "design", COMMIT, "b".repeat(64)), REVISION, Set.of()))
                .thenAnswer(call -> archives.captureRevision(SOURCE, REVISION, Set.of()).stream()
                        .map(root -> new RootCatalogueSnapshot(root.schemaVersion(), call.getArgument(0), root.rootCode(),
                                root.nodes(), root.overlayMetadata(), root.catalogueProvenance())).toList());
        assertThat(assertThrows(ResponseStatusException.class,
                () -> useCase.justify(request("BP-1", REVISION))).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    }

    private static JustifyPreviewNodeUseCase.Request request(String code, String revision) {
        return new JustifyPreviewNodeUseCase.Request(selection(), code, revision, "CUSTOM_OPENAI", AnalysisLanguage.GERMAN);
    }
    private static CatalogueAnalysisPreview.Request selection() {
        return new CatalogueAnalysisPreview.Request(REQUIREMENT, Set.of("BP"), COMMIT, 4L);
    }
    private static AnalysisModelBinding binding(String digest) {
        return new AnalysisModelBinding(AnalysisModelBinding.State.MODEL_UNCOMMITTED, "civic", "desk", "design", COMMIT, 4L,
                "WORKSPACE_REVISION", digest, REVISION, "standard-v1", Set.of("BP"), AnalysisScope.full(), null,
                Map.of(), List.of(), Set.of(), null, REVISION, Map.of("BP-1", UNIT));
    }
    private static RootCatalogueSnapshot.Node node(String code, String parent) {
        var row = new TaxonomyNode(); row.setCode(code); row.setParentCode(parent); row.setTaxonomyRoot("BP");
        row.setLevel(parent == null ? 0 : 1); row.setNameEn(parent == null ? "Business processes" : "Issue permits");
        row.setDescriptionEn("The retained catalogue definition");
        return RootCatalogueSnapshot.Node.capture(row, new CatalogueOverlayService.NodeMetadata("CATEGORY",List.of(),1,false,null),false);
    }
}
