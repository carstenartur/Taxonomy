package com.taxonomy.portfolio.service;

import com.taxonomy.catalog.service.LocalEmbeddingService;
import com.taxonomy.dto.*;
import com.taxonomy.portfolio.controller.RequirementDutyReviewController;
import com.taxonomy.workspace.service.WorkspaceContext;
import com.taxonomy.workspace.service.WorkspaceResolver;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class PortfolioPassageDutyReviewTest {
    private static final String SOURCE = "The office must release the repaired device. The status must be visible.";
    private static final String QUALIFIER = " Release requires prior approval from the owner.";
    private static final String ACTOR = "reviewer";
    private final WorkspaceContext workspace = new WorkspaceContext(ACTOR, "desk", "main", "repo");
    private final JsonMapper mapper = JsonMapper.builder().build();
    private final PortfolioVersionComparisonService versions = mock(PortfolioVersionComparisonService.class);
    private final LocalEmbeddingService embedding = mock(LocalEmbeddingService.class);
    private final AnalysisModelBinding model = new AnalysisModelBinding(AnalysisModelBinding.State.RESOLVED,
            "repo", "desk", "main", "a".repeat(40), 2L, "DSL", "b".repeat(64), "catalogue", "1", Set.of("BP"),
            AnalysisScope.full(), "brief", Map.of(), List.of(), Set.of(), null);
    private final PortfolioVersionComparisonService.Request request = new PortfolioVersionComparisonService.Request(1L, null, 2L, null, false, 3L);
    private final AtomicReference<String> target = new AtomicReference<>(SOURCE);
    private final PortfolioPassageDutyReview service = new PortfolioPassageDutyReview(versions, embedding, new PortfolioJsonCodec(mapper));

    private PortfolioVersionComparisonService.DutyInput input() {
        return new PortfolioVersionComparisonService.DutyInput("scope", 3L, SOURCE, target.get(), model,
                RequirementEvidenceRegister.freeze(SOURCE, Map.of(), null, null));
    }
    private void authorize() {
        when(versions.dutyInput(anyLong(), anyLong(), eq(request), eq(ACTOR), eq(workspace))).thenAnswer(call -> input());
    }
    private static float[] unit(int index) { var vector = new float[384]; vector[index] = 1; return vector; }
    private void enable() throws Exception {
        when(embedding.isAvailable()).thenReturn(true);
        when(embedding.embeddingIndexKey()).thenReturn("1".repeat(64));
        when(embedding.embedDocument(anyString())).thenAnswer(call -> {
            String example = call.getArgument(0);
            var kind = Arrays.stream(PortfolioPassageDutyReview.Reading.values()).filter(k -> k.examples.contains(example)).findFirst().orElseThrow();
            return unit(kind.ordinal());
        });
        when(embedding.embedQuery(anyString())).thenAnswer(call -> unit(QUALIFIER.equals(call.getArgument(0)) ? 3 : 0));
    }

    @Test void changedScopeTriggersFreshContextAndRelinksAffectedClaimsEvenWithReusedPhraseInterpretations() throws Exception {
        authorize();
        enable();
        var first = service.review(7, 9, request, ACTOR, workspace);
        assertThat(first.evaluatedPassages()).isEqualTo(2);
        assertThat(first.reusedPassages()).isZero();
        target.set(SOURCE + QUALIFIER);
        var result = service.review(7, 9, request, ACTOR, workspace);
        assertThat(result.wholeSourceChanged()).isTrue();
        assertThat(result.evaluatedPassages()).isOne();
        assertThat(result.reusedPassages()).isEqualTo(2);
        assertThat(result.rows().getFirst().first()).isEqualTo(PortfolioPassageDutyReview.Reading.CONSTRAINT);
        assertThat(result.rows().getFirst().change()).isEqualTo("CHANGED");
        assertThat(result.rows().getLast().relatedChanges()).containsExactly(2);
        assertThat(result.priorDuties()).isNotEmpty().allMatch(impact -> impact.review().equals("RECHECK_WHOLE_SOURCE"));
        verify(embedding, times(3)).embedQuery(anyString());
        verify(embedding, times(10)).embedDocument(anyString());
        var cold = service.review(7, 10, request, ACTOR, workspace);
        assertThat(cold.evaluatedPassages()).isEqualTo(3);
        assertThat(cold.reusedPassages()).isZero();
        assertThat(cold.rows()).usingRecursiveComparison().ignoringFields("reused").isEqualTo(result.rows());
        when(embedding.embeddingIndexKey()).thenReturn("2".repeat(64));
        assertThat(service.review(7, 9, request, ACTOR, workspace).reusedPassages()).isZero();

        target.set("Only the owner may release a device. The status must be visible.");
        var modified = service.review(7, 9, request, ACTOR, workspace);
        assertThat(modified.priorDuties()).extracting(PortfolioPassageDutyReview.Impact::review)
                .contains("SOURCE_DEPENDENCY_CHANGED", "RECHECK_WHOLE_SOURCE");
    }

    @Test void ambiguousPassagesAreReevaluatedAndCapabilityFailureKeepsTheFullReviewAvailable() throws Exception {
        authorize(); enable();
        target.set(SOURCE + " The status must be visible.");
        service.review(7, 9, request, ACTOR, workspace);
        var again = service.review(7, 9, request, ACTOR, workspace);
        assertThat(again.reusedPassages()).isOne();
        assertThat(again.rows()).filteredOn(row -> row.change().equals("AMBIGUOUS")).hasSize(2).allMatch(row -> !row.reused());
        when(embedding.isAvailable()).thenReturn(false);
        var unavailable = service.review(7, 9, request, ACTOR, workspace);
        assertThat(unavailable.status()).isEqualTo("MODEL_UNAVAILABLE");
        assertThat(unavailable.rows()).isEmpty();
        assertThat(unavailable.priorDuties()).isNotEmpty();
    }

    @Test void anExplicitlyUnassignedBriefHasItsOwnScopeWhileAnUnpinnedCatalogueBlocksInference() throws Exception {
        enable();
        var binding = new AtomicReference<>(new AnalysisModelBinding(AnalysisModelBinding.State.BRIEF_UNASSIGNED,
                "repo", "desk", "main", "a".repeat(40), 2L, "DSL", "b".repeat(64), "catalogue", "1",
                Set.of("BP"), AnalysisScope.full(), null, Map.of(), List.of(), Set.of(), null));
        when(versions.dutyInput(7L, 9L, request, ACTOR, workspace)).thenAnswer(call ->
                new PortfolioVersionComparisonService.DutyInput("scope", 3L, SOURCE, target.get(), binding.get(),
                        input().originalEvidence()));
        assertThat(service.review(7, 9, request, ACTOR, workspace).evaluatedPassages()).isEqualTo(2);
        target.set(SOURCE + QUALIFIER);
        assertThat(service.review(7, 9, request, ACTOR, workspace).reusedPassages()).isEqualTo(2);
        binding.set(model);
        assertThat(service.review(7, 9, request, ACTOR, workspace).reusedPassages()).isZero();
        binding.set(new AnalysisModelBinding(AnalysisModelBinding.State.BRIEF_UNASSIGNED, "repo", "desk", "main",
                "a".repeat(40), 2L, "DSL", "b".repeat(64), null, null, Set.of(), AnalysisScope.full(), null,
                Map.of(), List.of(), Set.of(), null));
        var unpinned = service.review(7, 9, request, ACTOR, workspace);
        assertThat(unpinned.status()).isEqualTo("MODEL_BINDING_UNRESOLVED");
        assertThat(unpinned.evaluatedPassages()).isZero();
    }

    @Test void changedAuthorityAfterInferenceRejectsTheWholeReview() throws Exception {
        enable();
        when(versions.dutyInput(7L, 9L, request, ACTOR, workspace)).thenReturn(input())
                .thenThrow(PortfolioException.notFound("Workspace changed"));
        assertThatThrownBy(() -> service.review(7, 9, request, ACTOR, workspace)).isInstanceOf(PortfolioException.class);
        verify(embedding, times(2)).embedQuery(anyString());
    }

    @Test void httpReviewUsesTheCurrentWorkspaceAndReturnsHistoricalDutiesWhenTheModelIsUnavailable() throws Exception {
        when(versions.dutyInput(7L, 9L, request, ACTOR, workspace)).thenReturn(input());
        var resolver = mock(WorkspaceResolver.class);
        when(resolver.resolveCurrentUsername()).thenReturn(ACTOR);
        when(resolver.resolveUnambiguousContextForRead()).thenReturn(workspace);
        var mvc = MockMvcBuilders.standaloneSetup(new RequirementDutyReviewController(resolver, service)).build();

        mvc.perform(post("/api/projects/7/requirements/9/version-comparison/duties")
                        .contentType("application/json").content(mapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sourceVersionId").value(1))
                .andExpect(jsonPath("$.targetVersionId").value(2))
                .andExpect(jsonPath("$.status").value("MODEL_UNAVAILABLE"))
                .andExpect(jsonPath("$.evaluatedPassages").value(0))
                .andExpect(jsonPath("$.priorDuties").isNotEmpty());
        verify(versions, atLeastOnce()).dutyInput(7L, 9L, request, ACTOR, workspace);
        verify(embedding, never()).embedQuery(anyString());
    }

    @Test @EnabledIfEnvironmentVariable(named="TAXONOMY_DUTY_REFERENCE_MODEL_DIR", matches=".+")
    void realPinnedModelReviewsTheEditedTargetWithOneNewSemanticQueryOverHttp() throws Exception {
        authorize();
        var nativeModel = new LocalEmbeddingService();
        ReflectionTestUtils.setField(nativeModel, "embeddingEnabled", true);
        ReflectionTestUtils.setField(nativeModel, "modelDir", System.getenv("TAXONOMY_DUTY_REFERENCE_MODEL_DIR"));
        try {
            assertThat(nativeModel.embeddingIdentity().modelSha256()).isEqualTo("98a01d88b7de996cdea58c32ca71208c09968d143798814b2ea09d3439dc334f");
            var real = new PortfolioPassageDutyReview(versions, nativeModel, new PortfolioJsonCodec(mapper));
            var resolver = mock(WorkspaceResolver.class);
            when(resolver.resolveCurrentUsername()).thenReturn(ACTOR);
            when(resolver.resolveUnambiguousContextForRead()).thenReturn(workspace);
            var mvc = MockMvcBuilders.standaloneSetup(new RequirementDutyReviewController(resolver, real)).build();
            String route = "/api/projects/7/requirements/9/version-comparison/duties";
            String body = mapper.writeValueAsString(request);
            mvc.perform(post(route).contentType("application/json").content(body)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.evaluatedPassages").value(2)).andExpect(jsonPath("$.reusedPassages").value(0));
            target.set(SOURCE + QUALIFIER);
            String response = mvc.perform(post(route).contentType("application/json").content(body)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.evaluatedPassages").value(1)).andExpect(jsonPath("$.reusedPassages").value(2))
                    .andExpect(jsonPath("$.wholeSourceChanged").value(true)).andExpect(jsonPath("$.priorDuties[0].review").value("RECHECK_WHOLE_SOURCE"))
                    .andReturn().getResponse().getContentAsString();
            System.out.println("Real local passage review: " + response);
        } finally {
            ReflectionTestUtils.invokeMethod(nativeModel, "closeModel");
        }
    }
}
