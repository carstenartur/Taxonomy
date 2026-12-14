package com.taxonomy.analysis.usecase;

import com.taxonomy.analysis.relations.RequirementRelationSearchService;
import com.taxonomy.analysis.service.*;
import com.taxonomy.architecture.service.ArchitectureReportMetadataPort;
import com.taxonomy.architecture.service.RequirementArchitectureViewService;
import com.taxonomy.catalog.snapshot.CatalogueSnapshotService;
import com.taxonomy.catalog.snapshot.FrozenCatalogueContext;
import com.taxonomy.catalog.snapshot.RootCatalogueSnapshot;
import com.taxonomy.dto.*;
import com.taxonomy.export.DiagramSelectionConfig;
import com.taxonomy.export.DiagramViewMetadata;
import com.taxonomy.relations.service.HypothesisService;
import com.taxonomy.versioning.service.RepositoryStateService;
import com.taxonomy.workspace.service.WorkspaceContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Deterministic orchestration checks; the authored response is not a model-quality assessment. */
class FunctionalDesignProgressTest {
    private static final String SOURCE = "A clerk sends the map to an editor.";
    private static final String ANSWER = """
            {"steps":[{"id":"S1","passage":1,"actor":"A clerk","role":"sender","action":"Send the map",
             "object":"the map","inputState":"Map ready","outputState":"Map delivered","condition":"","kind":"FUNCTION"}],
             "transfers":[],"gaps":[]}
            """;

    @ParameterizedTest
    @CsvSource({"false,false,false,false", "true,false,false,false", "false,true,false,false", "true,true,false,false",
            "false,true,true,false", "true,true,true,false", "false,false,false,true", "true,false,false,true"})
    void traversalTimeoutRetainsTheDesignPreparedBeforeScoringForEveryLocalEntryPoint(
            boolean project, boolean candidates, boolean retained, boolean scoringStop) {
        var llm = mock(LlmService.class);
        var budget = mock(AiPromptBudgetPolicy.class);
        var views = mock(RepositoryStateService.class);
        var metadata = mock(ArchitectureReportMetadataPort.class);
        var relations = mock(RequirementRelationSearchService.class);
        var snapshots = mock(CatalogueSnapshotService.class);
        var useCase = new AnalyzeRequirementUseCase(llm, budget, mock(RequirementArchitectureViewService.class),
                mock(AnalysisRelationGenerator.class), mock(HypothesisService.class), views, metadata);
        ReflectionTestUtils.setField(useCase, "functionalDesign", new FunctionalDesignAnalysis(llm, budget));
        ReflectionTestUtils.setField(useCase, "requirementRelationSearch", relations);
        ReflectionTestUtils.setField(useCase, "catalogueSnapshots", snapshots);
        var workspace = new WorkspaceContext("editor", "review", "draft", "repository");
        var scope = new AnalysisScope(Set.of("CP"), AnalysisMode.FULL);
        var model = new AnalysisModelBinding(AnalysisModelBinding.State.BRIEF_UNASSIGNED, "repository",
                com.taxonomy.model.WorkspaceOverlayScope.keyFor("review"), "draft", "a".repeat(40), 1L,
                "GIT_CHECKPOINT", "a".repeat(64), "00000000-0000-0000-0000-000000000001", "1", Set.of("CP"),
                scope, null, Map.of(), List.of(), Set.of(), null);
        var command = new AnalyzeRequirementCommand(SOURCE, true, 20, "CUSTOM_OPENAI", "editor", workspace,
                project ? new AnalysisProvenance(1L, 2L, "snapshot", "session", 3L) : null, scope)
                .withAnalysisLanguage(AnalysisLanguage.ENGLISH).withModelBinding(model);
        if (candidates) command = command.withCandidateCohort(new CandidateCohort(model.analysisCatalogueRevision(),
                "CATALOGUE_LEXICAL", List.of()));
        var view = new ViewContext("a".repeat(40), "draft", null, false, false, false);
        when(views.getViewContext("editor", "draft", workspace)).thenReturn(view);
        when(metadata.resolve()).thenReturn(DiagramViewMetadata.fromConfig(DiagramSelectionConfig.trace(), "trace"));
        var root = mock(RootCatalogueSnapshot.class); when(root.rootCode()).thenReturn("CP");
        when(snapshots.captureRevision(any(), anyString(), anySet())).thenReturn(List.of(root));
        when(snapshots.bind(any(), anySet(), anyCollection())).thenReturn(mock(FrozenCatalogueContext.Scope.class));
        when(llm.getActiveProviderId()).thenReturn(LlmProvider.CUSTOM_OPENAI.id());
        var order = new ArrayList<String>();
        when(llm.callLlmRaw(contains("functional_design_v1"), any())).thenAnswer(call -> { order.add("design"); return ANSWER; });
        var node = new TaxonomyNodeDto(); node.setCode("CP"); node.setTaxonomyRoot("CP"); node.setNameEn("Capability");
        var scored = new AnalysisResult(candidates ? Map.of() : Map.of("CP", 80d), List.of(node));
        scored.setStatus("SUCCESS"); scored.setViewContext(view);
        if (retained) command = command.withRetainedAnalysis(scored);
        when(llm.analyzeWithBudget(SOURCE, scope)).thenAnswer(call -> {
            order.add("scoring");
            if (scoringStop) throw new AnalysisStoppedException(AnalysisStoppedException.Reason.TIME_LIMIT).withPartialResult(scored);
            return scored;
        });
        when(llm.unscoredCandidateBase(scope)).thenAnswer(call -> { order.add("unscored"); return scored; });
        when(relations.isEnabled()).thenReturn(true);
        when(relations.search(eq(SOURCE), anyMap())).thenAnswer(call -> stop(order));
        when(relations.searchCandidates(eq(SOURCE), any(), anySet(), eq(true))).thenAnswer(call -> stop(order));

        var result = useCase.analyze(command).analysisResult();
        useCase.completeProjectDesign(command, result);

        assertThat(order).containsExactlyElementsOf(scoringStop ? List.of("design", "scoring") : retained ? List.of("design", "relations")
                : List.of("design", candidates ? "unscored" : "scoring", "relations"));
        assertThat(result.getStatus()).isEqualTo("PARTIAL");
        assertThat(result.getErrorMessage()).startsWith("TIME_LIMIT:");
        assertThat(result.getFunctionalDesign().matches(SOURCE)).isTrue();
        assertThat(result.getFunctionalDesign().steps()).singleElement().satisfies(step -> {
            assertThat(step.actor()).isEqualTo("A clerk");
            assertThat(step.source().exactText()).isEqualTo(SOURCE);
        });
        verify(llm, times(1)).callLlmRaw(anyString(), any());
        if (candidates || retained) verify(llm, never()).analyzeWithBudget(anyString(), any());
        if (scoringStop) {
            assertThat(result.getRawScores()).containsEntry("CP", 80d);
            verifyNoInteractions(relations);
        }
    }

    private static Object stop(List<String> order) {
        order.add("relations");
        throw new AnalysisStoppedException(AnalysisStoppedException.Reason.TIME_LIMIT);
    }
}
