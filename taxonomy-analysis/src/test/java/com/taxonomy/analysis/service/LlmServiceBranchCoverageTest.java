package com.taxonomy.analysis.service;

import com.taxonomy.catalog.model.TaxonomyNode;
import com.taxonomy.catalog.service.CatalogueOverlayService;
import com.taxonomy.catalog.service.TaxonomyService;
import com.taxonomy.dto.AiAvailabilityLevel;
import com.taxonomy.dto.AnalysisCoverage;
import com.taxonomy.dto.AnalysisResult;
import com.taxonomy.dto.LlmCallDetail;
import com.taxonomy.dto.ProductCoverageGap;
import com.taxonomy.dto.TaxonomyDiscrepancy;
import com.taxonomy.dto.TaxonomyNodeDto;
import com.taxonomy.catalog.service.LocalEmbeddingService;
import com.taxonomy.analysis.service.PromptTemplateService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class LlmServiceBranchCoverageTest {

    @Mock private LlmProviderConfig providerConfig;
    @Mock private LlmGatewayRegistry gatewayRegistry;
    @Mock private TaxonomyService taxonomyService;
    @Mock private PromptTemplateService promptTemplateService;
    @Mock private LocalEmbeddingService localEmbeddingService;
    @Mock private SavedAnalysisService savedAnalysisService;
    @Mock private CatalogueOverlayService catalogueOverlayService;
    @Mock private LlmGateway gateway;
    @Mock private AnalysisEventCallback callback;

    private LlmService service;

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
    void budgetAnalysisEvaluatesSelectedRootsInCatalogueOrder(boolean selectedOnly) {
        var catalogue = List.of(node("BP", null, "BP"), node("BR", null, "BR"),
                node("CI", null, "CI"), node("CP", null, "CP"), node("IP", null, "IP"));
        when(taxonomyService.getRootNodes()).thenReturn(catalogue);
        var evaluated = new ArrayList<String>();
        when(promptTemplateService.renderRootPrompt(anyString(), anyString(), anyString())).thenAnswer(invocation -> {
            String root = invocation.getArgument(0);
            evaluated.add(root);
            return root;
        });
        when(gateway.sendHttpRequest(anyString(), eq("test-key"))).thenAnswer(invocation -> invocation.getArgument(0));
        when(gateway.extractResponseText(anyString())).thenAnswer(invocation ->
                "{\"" + invocation.getArgument(0) + "\":0}");
        var scope = selectedOnly ? new com.taxonomy.dto.AnalysisScope(java.util.Set.of("BR", "CI", "CP", "IP"),
                com.taxonomy.dto.AnalysisMode.TAXONOMIES_ONLY) : com.taxonomy.dto.AnalysisScope.full();

        AnalysisResult result = service.analyzeWithBudget("requirement", scope);

        assertThat(result.getStatus()).isEqualTo("SUCCESS");
        assertThat(evaluated).containsExactlyElementsOf(selectedOnly
                ? List.of("BR", "CI", "CP", "IP") : List.of("BP", "BR", "CI", "CP", "IP"));
    }

    @Test
    void selectedStreamingAnalysisEvaluatesRootsInCatalogueOrder() {
        when(taxonomyService.getRootNodes()).thenReturn(List.of(node("BR", null, "BR"),
                node("CI", null, "CI"), node("CP", null, "CP"), node("IP", null, "IP")));
        var evaluated = new ArrayList<String>();
        when(promptTemplateService.renderRootPrompt(anyString(), anyString(), anyString())).thenAnswer(invocation -> {
            String root = invocation.getArgument(0);
            evaluated.add(root);
            return root;
        });
        when(gateway.sendHttpRequest(anyString(), eq("test-key"))).thenAnswer(invocation -> invocation.getArgument(0));
        when(gateway.extractResponseText(anyString())).thenAnswer(invocation ->
                "{\"" + invocation.getArgument(0) + "\":0}");
        var scope = new com.taxonomy.dto.AnalysisScope(java.util.Set.of("BR", "CI", "CP", "IP"),
                com.taxonomy.dto.AnalysisMode.TAXONOMIES_ONLY);

        service.analyzeStreaming("requirement", scope, callback);

        assertThat(evaluated).containsExactly("BR", "CI", "CP", "IP");
    }

    @Test
    void completeProductValuesSurviveMissingOuterBraceWithoutRepeatingTheProviderRequest() {
        var products = List.of(node("IP-1365", "IP-F", "IP"), node("IP-1676", "IP-F", "IP"),
                node("IP-1775", "IP-F", "IP"));
        products.forEach(product -> when(catalogueOverlayService.isProduct(product.getCode())).thenReturn(true));
        String raw = """
                ```json
                {
                  "IP-1365": {"score": 70, "reason": "Readiness reports for prophylaxis."},
                  "IP-1676": {"score": 60, "reason": "Collection of prophylaxis data."},
                  "IP-1775": {"score": 70, "reason": "Queries identify vaccination status."}
                ```
                """;
        when(gateway.sendHttpRequest("product prompt", "test-key")).thenReturn("product-body");
        when(gateway.extractResponseText("product-body")).thenReturn(raw);

        var result = service.analyzeSingleBatchDetailed("Vaccination records", products, 100);

        assertThat(result.getError()).isNull();
        assertThat(result.getScores()).containsExactlyInAnyOrderEntriesOf(
                Map.of("IP-1365", 70d, "IP-1676", 60d, "IP-1775", 70d));
        assertThat(result.getReasons()).containsEntry("IP-1775", "Queries identify vaccination status.");
        assertThat(result.getRawResponse()).contains(raw);
        verify(gateway, org.mockito.Mockito.times(1)).sendHttpRequest(anyString(), anyString());
    }

    @Test
    void cancellationBetweenRootsRetainsCompletedScoresWithoutAllocatingAnotherTree() {
        var registry = new AnalysisProgressRegistry(new org.springframework.core.env.StandardEnvironment());
        var scope = new com.taxonomy.workspace.service.WorkspaceContext("alice", "work-a", "draft", "repo-a");
        when(taxonomyService.getRootNodes()).thenReturn(new ArrayList<>(List.of(
                node("BP", null, "BP"), node("CP", null, "CP"))));
        var business = new TaxonomyNodeDto();
        business.setCode("BP");
        var capability = new TaxonomyNodeDto();
        capability.setCode("CP");
        when(taxonomyService.getFullTree()).thenReturn(List.of(business, capability));
        when(taxonomyService.applyScores(any(), anyMap())).thenCallRealMethod();
        when(taxonomyService.getChildrenOf("BP")).thenReturn(List.of());
        when(gateway.extractResponseText("first-body"))
                .thenReturn("{\"BP\":{\"score\":80,\"reason\":\"completed evidence\"}}");
        try (var run = registry.open(null, "alice", scope, null)) {
            when(gateway.sendHttpRequest("rendered prompt", "test-key")).thenAnswer(invocation -> {
                registry.cancel(run.id(), "alice", scope);
                return "first-body";
            });
            AnalysisResult result = service.analyzeWithBudget("requirement");
            assertThat(result.getStatus()).isEqualTo("PARTIAL");
            assertThat(result.getErrorMessage()).startsWith("CANCELLED:");
            // The independent root retains its own relevance on a cooperative stop.
            assertThat(result.getScores()).containsEntry("BP", 80d).doesNotContainKey("CP");
            assertThat(result.getReasons()).containsEntry("BP", "completed evidence");
            assertThat(result.getTree()).containsExactly(business);
            assertThat(business.getMatchPercentage()).isEqualTo(80d);
            var coverage = result.getAnalysisCoverage().nodes();
            assertThat(coverage.get("BP").state()).isEqualTo(AnalysisCoverage.State.RELEVANT);
            assertThat(coverage.get("CP").state()).isEqualTo(AnalysisCoverage.State.UNKNOWN);
            assertThat(coverage.get("CP").reason()).isEqualTo("INTERRUPTED:CANCELLED");
            // The initial decision plan is known before evaluation; cancellation must not allocate another tree.
            verify(taxonomyService, org.mockito.Mockito.times(1)).getFullTree();
            verify(gateway, org.mockito.Mockito.times(1)).sendHttpRequest(anyString(), anyString());
            run.finish(result.getStatus());
            assertThat(registry.snapshot(run.id(), "alice", scope).status()).isEqualTo("CANCELLED");
        }
        assertThat(AnalysisRunControl.active()).isFalse();
    }

    @Test
    void cancellationBetweenProductBatchesKeepsEarlierCategoryAndProductEvidence() {
        var registry = new AnalysisProgressRegistry(new org.springframework.core.env.StandardEnvironment());
        var scope = new com.taxonomy.workspace.service.WorkspaceContext("alice", "work-a", "draft", "repo-a");
        TaxonomyNode category = node("IP-C", "IP-F", "IP");
        TaxonomyNode first = node("IP-P1", "IP-F", "IP");
        TaxonomyNode second = node("IP-P2", "IP-F", "IP");
        when(catalogueOverlayService.isProduct("IP-P1")).thenReturn(true);
        when(catalogueOverlayService.isProduct("IP-P2")).thenReturn(true);
        ReflectionTestUtils.setField(service, "productBatchSize", 1);
        when(gateway.sendHttpRequest("rendered prompt", "test-key")).thenReturn("category-body");
        when(gateway.extractResponseText("category-body")).thenReturn("{\"IP-C\":80}");
        when(gateway.extractResponseText("product-body"))
                .thenReturn("{\"IP-P1\":{\"score\":75,\"reason\":\"completed product\"}}");
        try (var run = registry.open(null, "alice", scope, null)) {
            when(gateway.sendHttpRequest("product prompt", "test-key")).thenAnswer(invocation -> {
                registry.cancel(run.id(), "alice", scope);
                return "product-body";
            });
            var stopped = org.assertj.core.api.Assertions.catchThrowableOfType(
                    () -> service.analyzeSingleBatchDetailed("requirement", List.of(category, first, second), 100),
                    AnalysisStoppedException.class);
            assertThat(stopped).isNotNull();
            assertThat(stopped.partialScores()).containsKeys("IP-C", "IP-P1").doesNotContainKey("IP-P2");
            assertThat(stopped.partialScores()).containsEntry("IP-P1", 75.0);
            assertThat(stopped.partialReasons()).containsEntry("IP-P1", "completed product");
            verify(gateway, org.mockito.Mockito.times(1)).sendHttpRequest("product prompt", "test-key");
        }
    }


    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(AnalysisStoppedException.Reason.class)
    void stoppedProductResultKeepsFamilyWeightedSemanticsWithoutLoadingAResponseTree(
            AnalysisStoppedException.Reason reason) throws Exception {
        // Real catalogue identities and role: nato-taxonomy.json classifies IP-1011 under IP-1065.
        TaxonomyNode root = node("IP", null, "IP");
        TaxonomyNode family = node("IP-1065", "IP", "IP");
        TaxonomyNode otherFamily = node("IP-1069", "IP", "IP");
        TaxonomyNode product = node("IP-1011", "IP-1065", "IP");
        when(taxonomyService.getRootNodes()).thenReturn(new ArrayList<>(List.of(root)));
        when(taxonomyService.getChildrenOf("IP")).thenReturn(List.of(family, otherFamily));
        when(taxonomyService.getChildrenOf("IP-1065")).thenReturn(List.of(product));
        when(catalogueOverlayService.isProduct("IP-1011")).thenReturn(true);
        when(gateway.sendHttpRequest("rendered prompt", "test-key")).thenReturn("root", "families");
        when(gateway.extractResponseText("root")).thenReturn("{\"IP\":100}");
        when(gateway.extractResponseText("families")).thenReturn("{\"IP-1065\":40,\"IP-1069\":60}");
        var retained = new LlmCallDetail();
        retained.setScores(Map.of("IP-1011", 75d));
        retained.setReasons(Map.of("IP-1011", "completed product rationale"));
        when(gateway.sendHttpRequest("product prompt", "test-key"))
                .thenThrow(new AnalysisStoppedException(reason).withPartial(retained));

        AnalysisResult result = service.analyzeWithBudget("target information products");
        assertThat(result.getStatus()).isEqualTo("PARTIAL");
        assertThat(result.getErrorMessage()).startsWith(reason.name() + ":");
        assertThat(result.getTree()).isEmpty();
        verify(taxonomyService, never()).getFullTree();
        verify(taxonomyService, never()).getFingerprintTree();
        verify(taxonomyService, never()).getNodeByCode(anyString());
        assertProductSemantics(result);
        result.refreshScoreSemantics();
        assertProductSemantics(result);
        var json = new ObjectMapper();
        String serialized = json.writeValueAsString(result);
        assertProductSemantics(json.readValue(serialized, AnalysisResult.class));
        assertThat(serialized).doesNotContain("nameEn", "descriptionEn", "semanticEmbedding");
        result.getRawScores().put("IP-1065", 20d);
        assertThat(result.getScores()).containsEntry("IP-1011", 15d);
    }

    private static void assertProductSemantics(AnalysisResult result) {
        assertThat(result.getRawScores()).containsEntry("IP-1011", 75d);
        assertThat(result.getProductSuitabilityScores()).containsEntry("IP-1011", 75d);
        assertThat(result.getScores()).containsEntry("IP-1011", 30d);
        var detail = result.getScoreDetails().get("IP-1011");
        assertThat(detail.isProductSuitability()).isTrue();
        assertThat(detail.parentCode()).isEqualTo("IP-1065");
        assertThat(detail.parentScore()).isEqualTo(40);
        assertThat(result.getReasons()).containsEntry("IP-1011", "completed product rationale");
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
    void streamPreservesSiblingReviewInTerminalHttpPayload(boolean interruptedBeforeScoreEvent) {
        var siblings = List.of(node("IP-A", "IP", "IP"), node("IP-B", "IP", "IP"));
        when(taxonomyService.getRootNodes()).thenReturn(List.of(node("IP", null, "IP")));
        when(taxonomyService.getChildrenOf("IP")).thenReturn(siblings);
        String evaluation = """
                {"score":50,"reason":"Common reason","assessments":[{"requirementQuote":"requirement",
                 "subjectKinds":["SERVICE"],"requirementKinds":["FUNCTIONAL"],"contributionType":"SUPPORTS",
                 "evidenceStatus":"SUPPORTED","evidenceBasis":"INFERRED","necessity":"REQUIRED",
                 "scope":"EXISTING_ENVIRONMENT","condition":"","rationale":"Common evidence","question":""}]}
                """;
        String response = "{\"IP-A\":" + evaluation + ",\"IP-B\":" + evaluation + "}";
        when(gateway.extractResponseText("root")).thenReturn("{\"IP\":100}");
        when(gateway.extractResponseText("siblings")).thenReturn(response);
        when(gateway.sendHttpRequest("rendered prompt", "test-key")).thenReturn("siblings");
        var completed = service.analyzeSingleBatchDetailed("requirement", siblings, 100);
        var reviews = List.of(new com.taxonomy.dto.SiblingAssessmentReview("IP", List.of("IP-A", "IP-B")));
        assertThat(completed.getSiblingAssessmentReviews()).isEqualTo(reviews);
        var responses = when(gateway.sendHttpRequest("rendered prompt", "test-key")).thenReturn("root");
        if (interruptedBeforeScoreEvent) {
            responses.thenThrow(new AnalysisStoppedException(AnalysisStoppedException.Reason.CANCELLED).withPartial(completed));
        } else {
            responses.thenReturn("siblings");
        }
        var useCase = new com.taxonomy.analysis.usecase.StreamRequirementAnalysisUseCase(service,
                org.mockito.Mockito.mock(AiPromptBudgetPolicy.class));
        var command = new com.taxonomy.analysis.usecase.StreamRequirementAnalysisCommand(
                "requirement", null, java.util.Locale.ENGLISH);
        var mapper = new com.taxonomy.analysis.controller.AnalysisSseEventMapper();
        var events = new ArrayList<com.taxonomy.analysis.controller.AnalysisSseEventMapper.MappedEvent>();

        useCase.stream(command, event -> events.add(mapper.map(event)));

        var terminal = events.getLast();
        assertThat(terminal.name()).isEqualTo(interruptedBeforeScoreEvent ? "error" : "complete");
        assertThat(((Map<?, ?>) terminal.payload()).get("siblingAssessmentReviews")).isEqualTo(reviews);
        if (!interruptedBeforeScoreEvent) {
            assertThat(events).anyMatch(event -> "scores".equals(event.name())
                    && reviews.equals(((Map<?, ?>) event.payload()).get("siblingAssessmentReviews")));
        }
    }

    @Test
    void ordinaryStreamingFailureRetainsReasonsFromCompletedRoots() {
        when(taxonomyService.getRootNodes()).thenReturn(new ArrayList<>(List.of(
                node("BP", null, "BP"), node("CP", null, "CP"))));
        when(taxonomyService.getChildrenOf("BP")).thenReturn(List.of());
        when(gateway.sendHttpRequest("rendered prompt", "test-key"))
                .thenReturn("completed-root").thenThrow(new IllegalStateException("provider unavailable"));
        when(gateway.extractResponseText("completed-root"))
                .thenReturn("{\"BP\":{\"score\":80,\"reason\":\"retained evidence\"}}");
        service.analyzeStreaming("requirement", callback);
        verify(callback).onError(eq("PARTIAL"), anyString(),
                argThat(scores -> scores.containsKey("BP")),
                argThat(reasons -> "retained evidence".equals(reasons.get("BP"))),
                anyList(), anyList(), anyList(), any(com.taxonomy.dto.AnalysisCoverage.class), eq(Map.of()));
    }

    @Test
    void legacyStreamingListenerReceivesOnePartialFailureWithCompletedRootScores() {
        when(taxonomyService.getRootNodes()).thenReturn(new ArrayList<>(List.of(
                node("BP", null, "BP"), node("CP", null, "CP"))));
        when(taxonomyService.getChildrenOf("BP")).thenReturn(List.of());
        when(gateway.sendHttpRequest("rendered prompt", "test-key"))
                .thenReturn("completed-root").thenThrow(new IllegalStateException("provider unavailable"));
        when(gateway.extractResponseText("completed-root"))
                .thenReturn("{\"BP\":{\"score\":80,\"reason\":\"retained evidence\"}}");
        var terminalStatuses = new ArrayList<String>();
        AnalysisEventCallback legacy = new AnalysisEventCallback() {
            @Override public void onPhase(String message, int progressPercent) { }
            @Override public void onScores(Map<String, Double> scores, Map<String, String> reasons,
                                           String description, LlmCallDetail detail) { }
            @Override public void onExpanding(String parentCode, List<String> childCodes) { }
            @Override public void onComplete(String status, Map<String, Double> scores, List<String> warnings,
                                             List<TaxonomyDiscrepancy> discrepancies,
                                             List<ProductCoverageGap> gaps) {
                throw new AssertionError("A failed stream must not complete successfully");
            }
            @Override public void onError(String status, String message, Map<String, Double> scores,
                                          List<String> warnings, List<TaxonomyDiscrepancy> discrepancies,
                                          List<ProductCoverageGap> gaps) {
                terminalStatuses.add(status);
                assertThat(scores).containsEntry("BP", 80d).doesNotContainKey("CP");
            }
        };

        service.analyzeStreaming("requirement", legacy);

        assertThat(terminalStatuses).containsExactly("PARTIAL");
    }

    @Test
    void incompleteCategoryBatchIsDiagnosedWithoutInventingScores() {
        var nodes = List.of(node("IP-1065", "IP", "IP"), node("IP-1069", "IP", "IP"));
        when(gateway.sendHttpRequest("rendered prompt", "test-key")).thenReturn("incomplete-body");
        when(gateway.extractResponseText("incomplete-body")).thenReturn("{\"IP-1065\":60}");
        LlmCallDetail detail = service.analyzeSingleBatchDetailed("requirement", nodes, 100);
        assertThat(detail.getScores()).isEmpty();
        assertThat(detail.getError()).contains("IP-1069");
        assertThat(detail.getRawResponse()).isEqualTo("{\"IP-1065\":60}");
        assertThat(detail.getPrompt()).isEqualTo("rendered prompt");
    }

    @Test
    void failedRootStaysAbsentFromStreamingAndItsTerminalSnapshot() {
        when(taxonomyService.getRootNodes()).thenReturn(new ArrayList<>(List.of(
                node("BP", null, "BP"), node("CP", null, "CP"))));
        when(gateway.sendHttpRequest("rendered prompt", "test-key")).thenReturn("valid", "incomplete");
        when(gateway.extractResponseText("valid")).thenReturn("{\"BP\":100}");
        when(gateway.extractResponseText("incomplete")).thenReturn("{}");
        service.analyzeStreaming("requirement", callback);
        verify(callback).onScores(eq(Map.of()), anyMap(), argThat(text -> !text.contains("0/100")),
                argThat(detail -> detail.getError() != null && detail.getRawResponse().equals("{}")));
        verify(callback).onComplete(eq("PARTIAL"), eq(Map.of("BP", 100d)), anyMap(),
                argThat(warnings -> warnings.stream().anyMatch(w -> w.contains("CP"))), anyList(), anyList(),
                any(com.taxonomy.dto.AnalysisCoverage.class), eq(Map.of()));
    }

    @Test
    void incompleteDescendantsStayUnknownInSavedAnalysisJson() throws Exception {
        when(taxonomyService.getRootNodes()).thenReturn(new ArrayList<>(List.of(node("IP", null, "IP"))));
        when(taxonomyService.getChildrenOf("IP")).thenReturn(List.of(
                node("IP-1065", "IP", "IP"), node("IP-1069", "IP", "IP")));
        when(gateway.sendHttpRequest("rendered prompt", "test-key")).thenReturn("valid", "incomplete");
        when(gateway.extractResponseText("valid")).thenReturn("{\"IP\":100}");
        when(gateway.extractResponseText("incomplete")).thenReturn("{\"IP-1065\":60}");
        AnalysisResult result = service.analyzeWithBudget("requirement");
        assertThat(result.getStatus()).isEqualTo("PARTIAL");
        assertThat(result.getRawScores()).containsOnlyKeys("IP");
        assertThat(result.getWarnings()).anyMatch(w -> w.contains("IP-1069"));
        var json = new ObjectMapper();
        AnalysisResult saved = json.readValue(json.writeValueAsString(result), AnalysisResult.class);
        assertThat(saved.getStatus()).isEqualTo("PARTIAL");
        assertThat(saved.getRawScores()).isEqualTo(Map.of("IP", 100d));
        assertThat(saved.getScores()).doesNotContainKeys("IP-1065", "IP-1069");
        verify(taxonomyService, never()).getChildrenOf("IP-1065");
    }

    @Test
    void duplicateCategoryRequestDoesNotSpendAProviderCall() {
        var root = node("BP", null, "BP");
        LlmCallDetail detail = service.analyzeSingleBatchDetailed("requirement", List.of(root, root), 100);
        assertThat(detail.getError()).containsIgnoringCase("duplicate");
        assertThat(detail.getScores()).isEmpty();
        verify(gateway, never()).sendHttpRequest(anyString(), anyString());
    }

    @Test
    void truncatedStructuredSiblingScoresUseTwoDisjointResponsesAndOneParentBudget() {
        var custom = LlmProvider.CUSTOM_OPENAI.id();
        when(providerConfig.getActiveProviderId()).thenReturn(custom);
        when(providerConfig.getApiKey(custom)).thenReturn("pinned-key");
        when(providerConfig.isCustomLlmStructuredOutputEnabled()).thenReturn(true);
        when(providerConfig.getCustomLlmMaxOutputTokens()).thenReturn(1024);
        when(gatewayRegistry.getGatewayById(custom)).thenReturn(gateway);
        when(promptTemplateService.renderPrompt(anyString(), anyString(), anyString(), anyDouble(), anyString()))
                .thenAnswer(call -> call.getArgument(1) + " | " + call.getArgument(2) + " | " + call.getArgument(4));
        var groups = new ArrayList<Object>();
        var prompts = new ArrayList<String>();
        when(gateway.sendHttpRequest(anyString(), eq("pinned-key"), any(LlmCompletionOptions.class))).thenAnswer(call -> {
            prompts.add(call.getArgument(0));
            LlmCompletionOptions options = call.getArgument(2);
            assertThat(options.maxOutputTokens()).isEqualTo(1024);
            groups.add(options.schema().get("required"));
            return "body-" + groups.size();
        });
        when(gateway.extractResponseText("body-1")).thenThrow(new LlmIncompleteResponseException("{truncated", "length"));
        when(gateway.extractResponseText("body-2")).thenReturn("{\"IP-1\":{\"score\":1,\"reason\":\"A\"},\"IP-2\":2}");
        when(gateway.extractResponseText("body-3")).thenReturn("{\"IP-3\":7,\"IP-4\":0}");
        var nodes = List.of(node("IP-1","IP","IP"),node("IP-2","IP","IP"),node("IP-3","IP","IP"),node("IP-4","IP","IP"));

        var detail = service.analyzeSingleBatchDetailed("Source evidence",nodes,100);
        assertThat(detail.getError()).isNull();
        assertThat(groups).containsExactly(List.of("IP-1","IP-2","IP-3","IP-4"), List.of("IP-1","IP-2"), List.of("IP-3","IP-4"));
        assertThat(prompts).allSatisfy(prompt -> assertThat(prompt).contains("Source evidence","IP-1","IP-2","IP-3","IP-4"));
        assertThat(prompts.subList(1,3)).allMatch(prompt -> prompt.startsWith(prompts.getFirst()));
        assertThat(detail.getScores()).containsExactlyInAnyOrderEntriesOf(Map.of("IP-1",10d,"IP-2",20d,"IP-3",70d,"IP-4",0d));
        assertThat(detail.getReasons()).containsEntry("IP-1","A");
        assertThat(detail.getRawResponse()).contains("truncated","Response partition IP-1, IP-2","Response partition IP-3, IP-4");
    }

    @Test
    void aSecondTruncationAndInvalidSourceEvidenceLeaveTheWholeAllocationOpen() {
        var nodes = List.of(node("IP-1","IP","IP"),node("IP-2","IP","IP"));
        when(gateway.sendHttpRequest(anyString(),eq("test-key"))).thenReturn("short","again","short","first","fabricated");
        when(gateway.extractResponseText("short")).thenThrow(new LlmIncompleteResponseException("{}", "length"));
        when(gateway.extractResponseText("again")).thenThrow(new LlmIncompleteResponseException("unfinished", "length"));
        when(gateway.extractResponseText("first")).thenReturn("{\"IP-1\":10}");
        when(gateway.extractResponseText("fabricated")).thenReturn("""
                {"IP-2":{"score":90,"reason":"Unconfirmed","assessments":[{"requirementQuote":"invented wording",
                "subjectKinds":["SERVICE"],"requirementKinds":["FUNCTIONAL"],"contributionType":"PROVIDES",
                "evidenceStatus":"SUPPORTED","evidenceBasis":"EXPLICIT","necessity":"REQUIRED","scope":"DELIVERY",
                "condition":"","rationale":"Unsupported","question":""}]}}
                """);
        var failed = service.analyzeSingleBatchDetailed("Actual source",nodes,100);
        assertThat(failed.getScores()).isEmpty();
        assertThat(failed.getError()).contains("IP-1","length");
        verify(gateway, org.mockito.Mockito.times(2)).sendHttpRequest(anyString(), eq("test-key"));

        var invalid = service.analyzeSingleBatchDetailed("Actual source",nodes,100);
        assertThat(invalid.getScores()).isEmpty();
        assertThat(invalid.getNodeAssessments()).isEmpty();
        assertThat(invalid.getError()).isNotBlank();
        var prompts = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(gateway, org.mockito.Mockito.times(6)).sendHttpRequest(prompts.capture(), eq("test-key"));
        assertThat(prompts.getAllValues()).filteredOn(prompt -> prompt.contains("Source evidence correction"))
                .singleElement().asString().startsWith("rendered prompt")
                .doesNotContain("Response partition:").contains("previousResponse", "invented wording");
    }

    @Test
    void cancellationBetweenResponsePartitionsDoesNotPublishAnIncompleteParentAllocation() {
        var registry = new AnalysisProgressRegistry(new org.springframework.core.env.StandardEnvironment());
        var scope = new com.taxonomy.workspace.service.WorkspaceContext("user","ws","main","repo");
        var a = node("IP-1","IP","IP");
        var b = node("IP-2","IP","IP");
        when(gateway.extractResponseText("original")).thenThrow(new LlmIncompleteResponseException("", "length"));
        when(gateway.extractResponseText("part")).thenReturn("{\"IP-1\":10}");
        try (var run = registry.open(null, "user", scope, null)) {
            when(gateway.sendHttpRequest(anyString(),eq("test-key"))).thenAnswer(call -> {
                String prompt = call.getArgument(0);
                if (!prompt.contains("Response partition:")) return "original";
                registry.cancel(run.id(), "user", scope);
                return "part";
            });
            var stopped = org.assertj.core.api.Assertions.catchThrowableOfType(
                    () -> service.analyzeSingleBatchDetailed("source",List.of(a,b),100),AnalysisStoppedException.class);
            assertThat(stopped.reason()).isEqualTo(AnalysisStoppedException.Reason.CANCELLED);
            assertThat(stopped.partialScores()).isEmpty();
            verify(gateway, org.mockito.Mockito.times(2)).sendHttpRequest(anyString(), eq("test-key"));
        }
    }

    @Test
    void filteredAndSingletonResponsesDoNotTriggerSubdivision() {
        when(gateway.sendHttpRequest(anyString(),eq("test-key"))).thenReturn("filtered", "single");
        when(gateway.extractResponseText("filtered")).thenThrow(new LlmIncompleteResponseException("", "content_filter"));
        when(gateway.extractResponseText("single")).thenThrow(new LlmIncompleteResponseException("", "length"));
        var a=node("IP-1","IP","IP");
        var b=node("IP-2","IP","IP");
        assertThat(service.analyzeSingleBatchDetailed("source",List.of(a,b),100).getScores()).isEmpty();
        assertThat(service.analyzeSingleBatchDetailed("source",List.of(a),100).getScores()).isEmpty();
        verify(gateway, org.mockito.Mockito.times(2)).sendHttpRequest(anyString(), eq("test-key"));
    }

    @BeforeEach
    void setUp() {
        service = new LlmService(providerConfig, gatewayRegistry, new ObjectMapper(), taxonomyService,
                promptTemplateService, localEmbeddingService, savedAnalysisService);
        ReflectionTestUtils.setField(service, "catalogueOverlayService", catalogueOverlayService);
        lenient().when(providerConfig.getActiveProviderId()).thenReturn(LlmProvider.OPENAI.id());
        lenient().when(providerConfig.getActiveProviderName()).thenReturn("OpenAI");
        lenient().when(providerConfig.getApiKey(LlmProvider.OPENAI.id())).thenReturn("test-key");
        lenient().when(providerConfig.getAvailabilityLevel()).thenReturn(AiAvailabilityLevel.FULL);
        lenient().when(providerConfig.isAvailable()).thenReturn(true);
        lenient().when(providerConfig.getAvailableProviders()).thenReturn(List.of("OPENAI", "LOCAL_ONNX"));
        lenient().when(gatewayRegistry.getGatewayById(LlmProvider.OPENAI.id())).thenReturn(gateway);
        lenient().when(promptTemplateService.renderPrompt(any(), anyString(), anyString(), anyDouble(), anyString()))
                .thenReturn("rendered prompt");
        lenient().when(promptTemplateService.renderRootPrompt(anyString(), anyString(), anyString()))
                .thenReturn("rendered prompt");
        lenient().when(promptTemplateService.renderLeafJustificationPrompt(anyString(), anyString(), anyString(), anyString()))
                .thenReturn("leaf prompt");
        lenient().when(promptTemplateService.renderProductPrompt(anyString(), anyString(), anyString(), anyInt()))
                .thenReturn("product prompt");
        lenient().when(taxonomyService.getPathToRoot(anyString())).thenReturn(List.of());
    }

    @Test
    void delegatesProviderSelectionAndExposesDiagnostics() {
        when(providerConfig.getActiveProvider()).thenReturn(LlmProvider.OPENAI);
        service.setRequestProvider(LlmProvider.OPENAI);
        service.clearRequestProvider();

        assertThat(service.getActiveProvider()).isEqualTo(LlmProvider.OPENAI);
        assertThat(service.getAvailabilityLevel()).isEqualTo(AiAvailabilityLevel.FULL);
        assertThat(service.isAvailable()).isTrue();
        assertThat(service.getActiveProviderName()).isEqualTo("OpenAI");
        assertThat(service.getAvailableProviders()).containsExactly("OPENAI", "LOCAL_ONNX");

        Map<String, Object> diagnostics = service.getDiagnostics();
        assertThat(diagnostics)
                .containsEntry("provider", "OpenAI")
                .containsEntry("apiKeyConfigured", true)
                .containsEntry("apiKeyPrefix", "test****")
                .containsEntry("totalCalls", 0L);
        verify(providerConfig).setRequestProvider(LlmProvider.OPENAI);
        verify(providerConfig).clearRequestProvider();
    }

    @Test
    void detailedCallCoversNoKeyAndLocalEmbeddingAvailability() {
        TaxonomyNode node = node("A", null, "A");
        when(providerConfig.getApiKey(LlmProvider.OPENAI.id())).thenReturn(" ");

        LlmCallDetail noKey = service.analyzeSingleBatchDetailed("requirement", List.of(node), 100);
        assertThat(noKey.getScores()).isEmpty();
        assertThat(noKey.getError()).contains("No API key configured");

        when(providerConfig.getActiveProviderId()).thenReturn(LlmProvider.LOCAL_ONNX.id());
        when(providerConfig.getActiveProviderName()).thenReturn("Local (bge-small-en-v1.5)");
        when(localEmbeddingService.isAvailable()).thenReturn(false);
        LlmCallDetail unavailable = service.analyzeSingleBatchDetailed("requirement", List.of(node), 100);
        assertThat(unavailable.getError()).contains("not available");
        assertThat(unavailable.getScores()).isEmpty();

        when(localEmbeddingService.isAvailable()).thenReturn(true);
        when(localEmbeddingService.scoreNodesForAnalysis("requirement", List.of(node))).thenReturn(Map.of("A", 17d));
        LlmCallDetail available = service.analyzeSingleBatchDetailed("requirement", List.of(node), 100);
        assertThat(available.getError()).isNull();
        assertThat(available.getScores()).containsEntry("A", 100d);
        assertThat(available.getRawResponse()).contains("cosine similarity");
    }

    @Test
    void detailedApiCallCoversSuccessEmptyResponseInvalidResponseAndTimeout() {
        List<TaxonomyNode> nodes = List.of(node("A", "P", "R"), node("B", "P", "R"));
        when(gateway.sendHttpRequest("rendered prompt", "test-key")).thenReturn("body");
        when(gateway.extractResponseText("body"))
                .thenReturn("{\"A\":{\"score\":70,\"reason\":\"primary\"},\"B\":30}");

        LlmCallDetail success = service.analyzeSingleBatchDetailed("requirement", nodes, 100);
        assertThat(success.getScores()).containsEntry("A", 70d).containsEntry("B", 30d);
        assertThat(success.getReasons()).containsEntry("A", "primary");
        assertThat(success.getPrompt()).isEqualTo("rendered prompt");
        assertThat(success.getRawResponse()).contains("primary");

        when(gateway.sendHttpRequest("rendered prompt", "test-key")).thenReturn(null);
        LlmCallDetail emptyBody = service.analyzeSingleBatchDetailed("requirement", nodes, 100);
        assertThat(emptyBody.getError()).contains("returned no response");

        when(gateway.sendHttpRequest("rendered prompt", "test-key")).thenReturn("body");
        when(gateway.extractResponseText("body")).thenReturn(null);
        LlmCallDetail emptyText = service.analyzeSingleBatchDetailed("requirement", nodes, 100);
        assertThat(emptyText.getError()).contains("no usable text");

        when(gateway.extractResponseText("body")).thenReturn("not-json");
        LlmCallDetail invalid = service.analyzeSingleBatchDetailed("requirement", nodes, 100);
        assertThat(invalid.getError()).contains("Failed to parse LLM response");

        when(gateway.sendHttpRequest("rendered prompt", "test-key"))
                .thenThrow(new LlmTimeoutException("provider timed out"));
        LlmCallDetail timeout = service.analyzeSingleBatchDetailed("requirement", nodes, 100);
        assertThat(timeout.getError()).isEqualTo("provider timed out");
    }

    @Test
    void simpleBatchCoversApiLocalAndFailureFallbacks() {
        TaxonomyNode node = node("A", null, "A");
        when(gateway.sendHttpRequest("rendered prompt", "test-key")).thenReturn("body");
        when(gateway.extractResponseText("body")).thenReturn("{\"A\":100}");
        assertThat(service.analyzeSingleBatch("requirement", List.of(node), 100)).containsEntry("A", 100d);

        when(gateway.extractResponseText("body")).thenReturn("bad-json");
        assertThat(service.analyzeSingleBatch("requirement", List.of(node), 100)).isEmpty();

        when(gateway.sendHttpRequest("rendered prompt", "test-key")).thenReturn(null);
        assertThat(service.analyzeSingleBatch("requirement", List.of(node), 100)).isEmpty();

        when(providerConfig.getActiveProviderId()).thenReturn(LlmProvider.LOCAL_ONNX.id());
        when(localEmbeddingService.isAvailable()).thenReturn(false);
        assertThat(service.analyzeSingleBatch("requirement", List.of(node), 100)).isEmpty();

        when(localEmbeddingService.isAvailable()).thenReturn(true);
        when(localEmbeddingService.scoreNodesForAnalysis("requirement", List.of(node))).thenReturn(Map.of("A", 9d));
        assertThat(service.analyzeSingleBatch("requirement", List.of(node), 100)).containsEntry("A", 100d);
    }

    @Test
    void mockDetailedCallUsesDeterministicFallbackWhenRecordingIsUnavailable() throws Exception {
        when(providerConfig.isMockMode()).thenReturn(true);
        when(savedAnalysisService.loadFromClasspath(anyString())).thenThrow(new IllegalStateException("missing fixture"));
        List<TaxonomyNode> nodes = List.of(node("BP-X", "BP", "BP"), node("BP-Y", "BP", "BP"));

        LlmCallDetail detail = service.analyzeSingleBatchDetailed("A BUSINESS REQUIREMENT", nodes, 40);

        assertThat(detail.getError()).isNull();
        assertThat(detail.getPrompt()).contains("mock mode");
        assertThat(detail.getRawResponse()).contains("hardcoded mock scores");
        assertThat(detail.getScores().values().stream().mapToDouble(Double::doubleValue).sum()).isEqualTo(40);
        assertThat(detail.getReasons()).containsKeys("BP-X", "BP-Y");
    }

    @Test
    void analyzeWithBudgetCoversSuccessRateLimitAndOrdinaryFailure() {
        TaxonomyNode root = node("BP", null, "BP");
        root.setNameEn("Business Processes");
        TaxonomyNode child = node("BP-1", "BP", "BP");
        child.setNameEn("Child");
        when(taxonomyService.getRootNodes()).thenReturn(new ArrayList<>(List.of(root)));
        when(taxonomyService.getChildrenOf("BP")).thenReturn(List.of(child));
        when(taxonomyService.getChildrenOf("BP-1")).thenReturn(List.of());
        when(taxonomyService.getFullTree()).thenReturn(List.of());
        when(gateway.sendHttpRequest("rendered prompt", "test-key")).thenReturn("root", "child");
        when(gateway.extractResponseText("root")).thenReturn("{\"BP\":100}");
        when(gateway.extractResponseText("child")).thenReturn("{\"BP-1\":100}");

        AnalysisResult success = service.analyzeWithBudget("requirement");
        assertThat(success.getStatus()).isEqualTo("SUCCESS");
        assertThat(success.getScores()).containsEntry("BP", 100d).containsEntry("BP-1", 100d);

        TaxonomyNode other = node("CP", null, "CP");
        other.setNameEn("Capabilities");
        when(taxonomyService.getRootNodes()).thenReturn(new ArrayList<>(List.of(root, other)));
        when(gateway.sendHttpRequest(anyString(), anyString())).thenThrow(new LlmRateLimitException("quota"));
        AnalysisResult rateLimited = service.analyzeWithBudget("requirement");
        assertThat(rateLimited.getStatus()).isEqualTo("PARTIAL");
        assertThat(rateLimited.getErrorMessage()).contains("Rate limit reached");

        org.mockito.Mockito.reset(gateway);
        when(taxonomyService.getRootNodes()).thenReturn(new ArrayList<>(List.of(root)));
        when(gateway.sendHttpRequest(anyString(), anyString())).thenThrow(new IllegalStateException("network"));
        AnalysisResult failed = service.analyzeWithBudget("requirement");
        assertThat(failed.getStatus()).isEqualTo("PARTIAL");
        assertThat(failed.getWarnings()).anyMatch(w -> w.contains("network"));
    }

    @Test
    void streamingAnalysisCoversRecursiveSuccessAndErrorNotification() {
        TaxonomyNode root = node("R", null, "R");
        root.setNameEn("Root");
        TaxonomyNode child = node("C", "R", "R");
        child.setNameEn("Child");
        when(taxonomyService.getRootNodes()).thenReturn(new ArrayList<>(List.of(root)));
        when(taxonomyService.getChildrenOf("R")).thenReturn(List.of(child));
        when(taxonomyService.getChildrenOf("C")).thenReturn(List.of());
        when(gateway.sendHttpRequest("rendered prompt", "test-key")).thenReturn("root", "child");
        when(gateway.extractResponseText("root")).thenReturn("{\"R\":100}");
        when(gateway.extractResponseText("child")).thenReturn("{\"C\":100}");

        service.analyzeStreaming("requirement", callback);
        verify(callback).onPhase(anyString(), anyInt());
        verify(callback).onExpanding("R", List.of("C"));
        verify(callback).onComplete(anyString(), any(), anyMap(), anyList(), anyList(), anyList(),
                org.mockito.ArgumentMatchers.isNull(), eq(Map.of()));
        verify(callback, never()).onError(
                anyString(), anyString(), any(), anyMap(), anyList(), anyList(), anyList(), any(), anyMap());

        when(gateway.sendHttpRequest(anyString(), anyString())).thenThrow(new IllegalStateException("stream failed"));
        service.analyzeStreaming("requirement", callback);
        verify(callback).onError(
                anyString(), anyString(), any(), anyMap(), anyList(), anyList(), anyList(),
                any(com.taxonomy.dto.AnalysisCoverage.class), eq(Map.of()));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"timeout", "missing", "malformed"})
    void failedProductResponsesStayUnassessedInInteractiveResults(String failure) {
        TaxonomyNode product = node("IP-P1", "IP", "IP");
        when(catalogueOverlayService.isProduct("IP-P1")).thenReturn(true);
        if (failure.equals("timeout")) {
            when(gateway.sendHttpRequest("product prompt", "test-key"))
                    .thenThrow(new LlmTimeoutException("product timeout"));
        } else if (failure.equals("malformed")) {
            when(gateway.sendHttpRequest("product prompt", "test-key")).thenReturn("bad");
            when(gateway.extractResponseText("bad")).thenReturn("{}");
        }
        var result = service.analyzeSingleBatchDetailed("requirement", List.of(product), 100);
        assertThat(result.getScores()).doesNotContainKey("IP-P1");
        assertThat(result.getReasons()).isEmpty();
        assertThat(result.getError()).isNotBlank();
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {true, false})
    void laterProductFailureRetainsAcceptedProductsAndCategories(boolean rateLimited) {
        TaxonomyNode category = node("IP-C", "IP-F", "IP");
        TaxonomyNode first = node("IP-P1", "IP-F", "IP");
        TaxonomyNode second = node("IP-P2", "IP-F", "IP");
        when(catalogueOverlayService.isProduct("IP-P1")).thenReturn(true);
        when(catalogueOverlayService.isProduct("IP-P2")).thenReturn(true);
        ReflectionTestUtils.setField(service, "productBatchSize", 1);
        when(gateway.sendHttpRequest("rendered prompt", "test-key")).thenReturn("category");
        when(gateway.extractResponseText("category")).thenReturn("{\"IP-C\":100}");
        when(gateway.sendHttpRequest("product prompt", "test-key"))
                .thenReturn("accepted").thenThrow(rateLimited
                        ? new LlmRateLimitException("later rate limit") : new IllegalStateException("later provider failure"));
        when(gateway.extractResponseText("accepted"))
                .thenReturn("{\"IP-P1\":{\"score\":80,\"reason\":\"accepted evidence\"}}");
        var result = service.analyzeSingleBatchDetailed("requirement", List.of(category, first, second), 100);
        assertThat(result.getScores()).containsEntry("IP-C", 100d).containsEntry("IP-P1", 80d)
                .doesNotContainKey("IP-P2");
        assertThat(result.getReasons()).containsEntry("IP-P1", "accepted evidence");
        assertThat(result.getError()).contains(rateLimited ? "later rate limit" : "later provider failure");

        when(taxonomyService.getRootNodes()).thenReturn(new ArrayList<>(List.of(node("IP", null, "IP"))));
        when(taxonomyService.getChildrenOf("IP")).thenReturn(List.of(category, first, second));
        when(gateway.sendHttpRequest("rendered prompt", "test-key")).thenReturn("root", "category");
        when(gateway.extractResponseText("root")).thenReturn("{\"IP\":100}");
        org.mockito.Mockito.doReturn("accepted").doThrow(rateLimited
                        ? new LlmRateLimitException("later rate limit") : new IllegalStateException("later provider failure"))
                .when(gateway).sendHttpRequest("product prompt", "test-key");
        var full = service.analyzeWithBudget("requirement");
        assertThat(full.getRawScores()).containsEntry("IP-C", 100d).containsEntry("IP-P1", 80d)
                .doesNotContainKey("IP-P2");
        assertThat(full.getReasons()).containsEntry("IP-P1", "accepted evidence");
        assertThat(full.getStatus()).isEqualTo("PARTIAL");
    }

    @Test
    void productBatchFailureRemainsPartialAndDoesNotCreateCoverageGap() {
        TaxonomyNode root = node("IP", null, "IP");
        root.setNameEn("Information Products");
        TaxonomyNode product = node("IP-P1", "IP", "IP");
        product.setNameEn("Concrete product");
        when(catalogueOverlayService.isProduct("IP-P1")).thenReturn(true);
        when(taxonomyService.getRootNodes()).thenReturn(new ArrayList<>(List.of(root)));
        when(taxonomyService.getChildrenOf("IP")).thenReturn(List.of(product));
        var rootDto = new com.taxonomy.dto.TaxonomyNodeDto(); rootDto.setCode("IP");
        var productDto = new com.taxonomy.dto.TaxonomyNodeDto(); productDto.setCode("IP-P1");
        productDto.setParentCode("IP"); productDto.setAnalysisRole("PRODUCT");
        rootDto.setChildren(List.of(productDto));
        when(taxonomyService.getFullTree()).thenReturn(List.of(rootDto));
        when(taxonomyService.applyScores(any(), anyMap())).thenAnswer(invocation -> invocation.getArgument(0));
        when(gateway.sendHttpRequest("rendered prompt", "test-key"))
                .thenReturn("root-body");
        when(gateway.extractResponseText("root-body")).thenReturn("{\"IP\":100}");
        when(gateway.sendHttpRequest("product prompt", "test-key"))
                .thenThrow(new LlmTimeoutException("product provider timed out"));
        ReflectionTestUtils.setField(service, "productMinimumScore", 50);

        AnalysisResult result = service.analyzeWithBudget("requirement");

        assertThat(result.getStatus()).isEqualTo("PARTIAL");
        assertThat(result.getWarnings())
                .anyMatch(warning -> warning.contains("IP")
                        && warning.contains("product provider timed out"));
        assertThat(result.getProductCoverageGaps()).isEmpty();
        assertThat(result.getRawScores()).doesNotContainKey("IP-P1");
        assertThat(result.getAnalysisCoverage().nodes().get("IP-P1").state())
                .isEqualTo(com.taxonomy.dto.AnalysisCoverage.State.UNKNOWN);
        assertThat(result.getAnalysisCoverage().nodes().get("IP-P1").reason()).startsWith("FAILED:");
        assertThat(result.getAnalysisCoverage().nodes().get("IP").descendants())
                .isEqualTo(com.taxonomy.dto.AnalysisCoverage.Descendants.UNASSESSED);

        service.analyzeStreaming("requirement", callback);

        verify(callback).onComplete(
                eq("PARTIAL"),
                any(),
                anyMap(),
                argThat((List<String> warningList) -> warningList.stream()
                        .anyMatch(warning -> warning.contains("product provider timed out"))),
                anyList(),
                anyList(), argThat(coverage -> coverage != null
                        && coverage.nodes().get("IP-P1").state() == com.taxonomy.dto.AnalysisCoverage.State.UNKNOWN),
                eq(Map.of()));
        verify(callback, never()).onError(
                anyString(), anyString(), any(), anyMap(), anyList(), anyList(), anyList(), any(), anyMap());
    }


    @Test
    void leafJustificationCoversMockLocalNoKeySuccessEmptyAndFailure() {
        TaxonomyNode leaf = node("A", "P", "R");
        leaf.setNameEn("Leaf");
        Map<String, Double> scores = Map.of("A", 90d, "X", 80d);
        Map<String, String> reasons = Map.of("A", "path reason", "X", "cross reason");

        when(providerConfig.isMockMode()).thenReturn(true);
        assertThat(service.generateLeafJustification("Secure VOICE", "A", List.of(leaf), scores, reasons))
                .contains("secure voice");

        when(providerConfig.isMockMode()).thenReturn(false);
        when(providerConfig.getActiveProviderId()).thenReturn(LlmProvider.LOCAL_ONNX.id());
        assertThat(service.generateLeafJustification("x", "A", List.of(leaf), scores, reasons))
                .contains("not available");

        when(providerConfig.getActiveProviderId()).thenReturn(LlmProvider.OPENAI.id());
        when(providerConfig.getApiKey(LlmProvider.OPENAI.id())).thenReturn(" ");
        assertThat(service.generateLeafJustification("x", "A", List.of(leaf), scores, reasons))
                .contains("no API key");

        when(providerConfig.getApiKey(LlmProvider.OPENAI.id())).thenReturn("test-key");
        when(gateway.sendHttpRequest("leaf prompt", "test-key")).thenReturn("body");
        when(gateway.extractResponseText("body")).thenReturn("  useful justification  ");
        assertThat(service.generateLeafJustification("x", "A", List.of(leaf), scores, reasons))
                .isEqualTo("useful justification");

        when(gateway.extractResponseText("body")).thenReturn(" ");
        assertThat(service.generateLeafJustification("x", "A", List.of(leaf), scores, reasons))
                .contains("did not return");

        when(gateway.sendHttpRequest("leaf prompt", "test-key")).thenThrow(new IllegalStateException("leaf failure"));
        assertThat(service.generateLeafJustification("x", "A", List.of(leaf), scores, reasons))
                .isEqualTo("Error generating justification. Please try again.");
        assertThatThrownBy(() -> service.requireLeafJustification("x", "A", List.of(leaf), scores, reasons))
                .hasMessage("Error generating justification. Please try again.");
    }

    @Test
    void liveJustificationKeepsUnassessedPathNodesDistinctFromAnExplicitZero() {
        var root = node("CP", null, "CP");
        var leaf = node("CP-1", "CP", "CP");
        when(gateway.sendHttpRequest("leaf prompt", "test-key")).thenReturn("body");
        when(gateway.extractResponseText("body")).thenReturn("A critical, source-bound explanation.");

        assertThat(service.requireLeafJustification("Original requirement", "CP-1", List.of(root, leaf),
                Map.of("CP", 0d), Map.of())).isEqualTo("A critical, source-bound explanation.");

        verify(promptTemplateService).renderLeafJustificationPrompt(eq("Original requirement"), eq("CP-1"),
                argThat(path -> path.contains("CP: CP [0.0%]")
                        && path.contains("CP-1: CP-1 [not assessed]") && !path.contains("CP-1 [0.0%]")
                        && path.contains("Catalogue description: Description for CP-1")), anyString());
    }

    @Test
    void malformedDutyEvidenceReceivesOneBoundedSourceCorrection() {
        String source = "Das Amt muss die Akte speichern.";
        String valid = dutyAssessment("CP-1", source, "Das Amt");
        String invalid = dutyAssessment("CP-1", source, "The authority");
        when(gateway.sendHttpRequest(anyString(), eq("test-key"))).thenReturn("first", "corrected");
        when(gateway.extractResponseText("first")).thenReturn(invalid);
        when(gateway.extractResponseText("corrected")).thenReturn(valid);

        var result = service.analyzeSingleBatchDetailed(source, List.of(node("CP-1", "CP", "CP")), 100);

        assertThat(result.getError()).isNull();
        assertThat(result.getScores()).containsEntry("CP-1", 100d);
        assertThat(result.getNodeAssessments().get("CP-1").getFirst().duty().actor()).isEqualTo("Das Amt");
        assertThat(result.getRawResponse()).contains(invalid, valid);
        assertThat(result.getPrompt()).contains("Source evidence correction", "never invent");
        verify(gateway, org.mockito.Mockito.times(2)).sendHttpRequest(anyString(), eq("test-key"));
    }

    @Test
    void invalidDutyCorrectionStaysUnknownAndDoesNotRetryAgain() {
        String source = "Das Amt muss die Akte speichern.";
        String invalid = dutyAssessment("CP-1", source, "The authority");
        when(gateway.sendHttpRequest(anyString(), eq("test-key"))).thenReturn("body");
        when(gateway.extractResponseText("body")).thenReturn(invalid);

        var result = service.analyzeSingleBatchDetailed(source, List.of(node("CP-1", "CP", "CP")), 100);

        assertThat(result.getError()).contains("Duty fields must identify the original requirement");
        assertThat(result.getScores()).isEmpty();
        assertThat(result.getNodeAssessments()).isEmpty();
        verify(gateway, org.mockito.Mockito.times(2)).sendHttpRequest(anyString(), eq("test-key"));
    }

    @Test
    void sourceCorrectionUsesTheSameConfiguredStructuredOutputBudget() {
        String source = "Das Amt muss die Akte speichern.";
        when(providerConfig.getActiveProviderId()).thenReturn(LlmProvider.CUSTOM_OPENAI.id());
        when(providerConfig.getApiKey(LlmProvider.CUSTOM_OPENAI.id())).thenReturn("custom-key");
        when(providerConfig.isCustomLlmStructuredOutputEnabled()).thenReturn(true);
        when(providerConfig.getCustomLlmMaxOutputTokens()).thenReturn(512);
        when(gatewayRegistry.getGatewayById(LlmProvider.CUSTOM_OPENAI.id())).thenReturn(gateway);
        when(gateway.sendHttpRequest(anyString(), eq("custom-key"), any(LlmCompletionOptions.class)))
                .thenReturn("first", "corrected");
        when(gateway.extractResponseText("first")).thenReturn(dutyAssessment("CP-1", source, "The authority"));
        when(gateway.extractResponseText("corrected")).thenReturn(dutyAssessment("CP-1", source, "Das Amt"));

        var result = service.analyzeSingleBatchDetailed(source, List.of(node("CP-1", "CP", "CP")), 100);

        assertThat(result.getError()).isNull();
        var options = org.mockito.ArgumentCaptor.forClass(LlmCompletionOptions.class);
        verify(gateway, org.mockito.Mockito.times(2)).sendHttpRequest(anyString(), eq("custom-key"), options.capture());
        assertThat(options.getAllValues()).allSatisfy(value -> {
            assertThat(value.maxOutputTokens()).isEqualTo(512);
            assertThat(value.schemaName()).isEqualTo(AssessmentCompletion.CHILD_SCHEMA);
        });
        assertThat(options.getAllValues().getFirst()).isEqualTo(options.getAllValues().getLast());
    }

    @Test
    void cancellationAfterInvalidReplyPreventsTheCorrectionRequest() {
        String source = "Das Amt muss die Akte speichern.";
        var registry = new AnalysisProgressRegistry(new org.springframework.core.env.StandardEnvironment());
        var scope = new com.taxonomy.workspace.service.WorkspaceContext("alice", "work-a", "draft", "repo-a");
        when(gateway.sendHttpRequest("rendered prompt", "test-key")).thenReturn("first");
        try (var run = registry.open(null, "alice", scope, null)) {
            when(gateway.extractResponseText("first")).thenAnswer(invocation -> {
                registry.cancel(run.id(), "alice", scope);
                return dutyAssessment("CP-1", source, "The authority");
            });
            assertThatThrownBy(() -> service.analyzeSingleBatchDetailed(source,
                    List.of(node("CP-1", "CP", "CP")), 100)).isInstanceOf(AnalysisStoppedException.class);
            verify(gateway, org.mockito.Mockito.times(1)).sendHttpRequest(anyString(), eq("test-key"));
        }
    }

    @Test
    void correctionCannotEraseFailedEvidenceOrItsRequiredDuty() {
        String source = "Das Amt muss die Akte speichern.";
        var json = new ObjectMapper();
        for (String repair : List.of("{\"CP-1\":100}",
                "{\"CP-1\":{\"score\":100,\"assessments\":[]}}",
                dutyAssessment("CP-1", source, "Das Amt"))) {
            var response = (tools.jackson.databind.node.ObjectNode) json.readTree(repair);
            var node = response.get("CP-1");
            if (node.isObject() && node.has("assessments") && !node.get("assessments").isEmpty())
                ((tools.jackson.databind.node.ObjectNode) node.get("assessments").get(0)).putNull("duty");
            when(gateway.sendHttpRequest(anyString(), eq("test-key"))).thenReturn("first", "corrected");
            when(gateway.extractResponseText("first")).thenReturn(dutyAssessment("CP-1", source, "The authority"));
            when(gateway.extractResponseText("corrected")).thenReturn(json.writeValueAsString(response));

            var result = service.analyzeSingleBatchDetailed(source, List.of(node("CP-1", "CP", "CP")), 100);

            assertThat(result.getScores()).isEmpty();
            assertThat(result.getNodeAssessments()).isEmpty();
            assertThat(result.getError()).contains("Source-evidence correction");
        }
        verify(gateway, org.mockito.Mockito.times(6)).sendHttpRequest(anyString(), eq("test-key"));
    }

    @Test
    void correctionKeepsValidSourceClaimsAndExplicitlyRepairsTheRejectedClaim() {
        String source = "Das Amt muss die Akte speichern.";
        var json = new ObjectMapper();
        var initial = (tools.jackson.databind.node.ObjectNode) json.readTree(dutyAssessment("CP-1", source, "Das Amt"));
        var claims = (tools.jackson.databind.node.ArrayNode) initial.get("CP-1").get("assessments");
        var invalid = json.readTree(dutyAssessment("CP-1", source, "The authority")
                .replace("Verify durable record storage.", "Verify independent record retrieval."));
        claims.add(invalid.get("CP-1").get("assessments").get(0));
        when(gateway.sendHttpRequest(anyString(), eq("test-key"))).thenReturn("first", "corrected");
        when(gateway.extractResponseText("first")).thenReturn(json.writeValueAsString(initial));
        when(gateway.extractResponseText("corrected")).thenReturn(dutyAssessment("CP-1", source, "Das Amt")
                .replace("Verify durable record storage.", "Verify independent record retrieval."));

        var missing = service.analyzeSingleBatchDetailed(source, List.of(node("CP-1", "CP", "CP")), 100);
        assertThat(missing.getScores()).isEmpty();
        assertThat(missing.getError()).contains("removed or changed a validated assessment");

        when(gateway.sendHttpRequest(anyString(), eq("test-key"))).thenReturn("first", "corrected");
        when(gateway.extractResponseText("corrected")).thenReturn(json.writeValueAsString(initial).replace("The authority", "Das Amt"));
        var retained = service.analyzeSingleBatchDetailed(source, List.of(node("CP-1", "CP", "CP")), 100);
        assertThat(retained.getError()).isNull();
        assertThat(retained.getNodeAssessments().get("CP-1")).hasSize(2);
    }

    @Test
    void correctionMayRetainAnExplicitUnresolvedQuestionInsteadOfAHallucinatedDuty() {
        String source = "Das Amt muss die Akte speichern.";
        var json = new ObjectMapper();
        var correction = (tools.jackson.databind.node.ObjectNode) json.readTree(dutyAssessment("CP-1", source, "Das Amt"));
        var claim = (tools.jackson.databind.node.ObjectNode) correction.get("CP-1").get("assessments").get(0);
        claim.putNull("duty");
        claim.put("evidenceStatus", "UNRESOLVED");
        claim.put("question", "Which component owns durable storage?");
        claim.put("questionOwner", "ARCHITECTURE");
        claim.put("rationale", "The source requires storage; the technical responsibility remains open.");
        when(gateway.sendHttpRequest(anyString(), eq("test-key"))).thenReturn("first", "corrected");
        when(gateway.extractResponseText("first")).thenReturn(dutyAssessment("CP-1", source, "The authority"));
        when(gateway.extractResponseText("corrected")).thenReturn(json.writeValueAsString(correction));

        var result = service.analyzeSingleBatchDetailed(source, List.of(node("CP-1", "CP", "CP")), 100);

        assertThat(result.getError()).isNull();
        var retained = result.getNodeAssessments().get("CP-1").getFirst();
        assertThat(retained.evidenceStatus()).isEqualTo(com.taxonomy.dto.RequirementNodeAssessment.EvidenceStatus.UNRESOLVED);
        assertThat(retained.question()).isEqualTo("Which component owns durable storage?");
        assertThat(retained.duty()).isNull();
    }

    private static String dutyAssessment(String code, String source, String actor) {
        return """
                {"%s":{"score":100,"reason":"Supported function","assessments":[{
                "requirementQuote":"%s","subjectKinds":["PROCESS"],"requirementKinds":["FUNCTIONAL"],
                "contributionType":"DIRECT_SUBJECT","evidenceStatus":"SUPPORTED","evidenceBasis":"EXPLICIT",
                "necessity":"REQUIRED","scope":"DELIVERY","condition":"","rationale":"The source requires storage.","question":"",
                "duty":{"quote":"%s","kind":"FUNCTION","actor":"%s","object":"die Akte","condition":"",
                "requiredEvidence":"Verify durable record storage."}}]}}
                """.formatted(code, source, source, actor);
    }

    @Test
    void rawCallCoversEveryProviderAndExceptionOutcome() {
        when(providerConfig.isMockMode()).thenReturn(true);
        assertThat(service.callLlmRaw("prompt")).isEqualTo("[]");

        when(providerConfig.isMockMode()).thenReturn(false);
        when(providerConfig.getActiveProviderId()).thenReturn(LlmProvider.LOCAL_ONNX.id());
        assertThat(service.callLlmRaw("prompt")).isNull();

        when(providerConfig.getActiveProviderId()).thenReturn(LlmProvider.OPENAI.id());
        when(providerConfig.getApiKey(LlmProvider.OPENAI.id())).thenReturn(" ");
        assertThat(service.callLlmRaw("prompt")).isNull();

        when(providerConfig.getApiKey(LlmProvider.OPENAI.id())).thenReturn("test-key");
        when(gateway.sendHttpRequest("prompt", "test-key")).thenReturn("body");
        when(gateway.extractResponseText("body")).thenReturn("answer");
        assertThat(service.callLlmRaw("prompt")).isEqualTo("answer");

        when(gateway.sendHttpRequest("prompt", "test-key")).thenReturn(null);
        assertThat(service.callLlmRaw("prompt")).isNull();

        when(gateway.sendHttpRequest("prompt", "test-key")).thenThrow(new LlmRateLimitException("quota"));
        assertThatThrownBy(() -> service.callLlmRaw("prompt")).isInstanceOf(LlmRateLimitException.class);

        org.mockito.Mockito.reset(gateway);
        when(gateway.sendHttpRequest("prompt", "test-key")).thenThrow(new LlmTimeoutException("timeout"));
        assertThatThrownBy(() -> service.callLlmRaw("prompt")).isInstanceOf(LlmTimeoutException.class);

        org.mockito.Mockito.reset(gateway);
        when(gateway.sendHttpRequest("prompt", "test-key")).thenThrow(new IllegalStateException("broken"));
        assertThat(service.callLlmRaw("prompt")).isNull();
        assertThat(service.getDiagnostics()).containsEntry("lastError", "broken");
    }

    @Test
    void concreteProductsAreScoredIndependentlyInBoundedBatches() throws Exception {
        when(providerConfig.isMockMode()).thenReturn(true);
        TaxonomyNode first = node("IP-P1", "IP-F", "IP");
        TaxonomyNode second = node("IP-P2", "IP-F", "IP");
        when(catalogueOverlayService.isProduct("IP-P1")).thenReturn(true);
        when(catalogueOverlayService.isProduct("IP-P2")).thenReturn(true);
        com.taxonomy.dto.SavedAnalysis saved = new com.taxonomy.dto.SavedAnalysis();
        saved.setScores(Map.of("IP-P1", 80d, "IP-P2", 70d));
        saved.setReasons(Map.of("IP-P1", "first", "IP-P2", "second"));
        when(savedAnalysisService.loadFromClasspath(anyString())).thenReturn(saved);
        ReflectionTestUtils.setField(service, "productBatchSize", 1);
        ReflectionTestUtils.setField(service, "productMinimumScore", 50);

        LlmCallDetail detail = service.analyzeSingleBatchDetailed(
                "requirement", List.of(first, second), 40);

        assertThat(detail.getScores()).containsEntry("IP-P1", 80d).containsEntry("IP-P2", 70d);
        assertThat(detail.getScores().values().stream().mapToDouble(Double::doubleValue).sum())
                .isEqualTo(150);
        assertThat(detail.getPrompt()).contains("call 1", "call 2");
    }

    @Test
    void relevantProductFamilyWithoutSuitableProductCreatesStructuredGap() throws Exception {
        when(providerConfig.isMockMode()).thenReturn(true);
        TaxonomyNode root = node("IP", null, "IP");
        root.setNameEn("Information Products");
        TaxonomyNode family = node("IP-F", "IP", "IP");
        family.setNameEn("Product family");
        TaxonomyNode first = node("IP-P1", "IP-F", "IP");
        TaxonomyNode second = node("IP-P2", "IP-F", "IP");
        when(catalogueOverlayService.isProduct("IP-P1")).thenReturn(true);
        when(catalogueOverlayService.isProduct("IP-P2")).thenReturn(true);
        when(taxonomyService.getRootNodes()).thenReturn(new ArrayList<>(List.of(root)));
        when(taxonomyService.getChildrenOf("IP")).thenReturn(List.of(family));
        when(taxonomyService.getChildrenOf("IP-F")).thenReturn(List.of(first, second));
        when(taxonomyService.getFullTree()).thenReturn(List.of());
        when(taxonomyService.getNodeByCode("IP-F")).thenReturn(family);
        com.taxonomy.dto.SavedAnalysis saved = new com.taxonomy.dto.SavedAnalysis();
        saved.setScores(Map.of("IP", 100d, "IP-F", 80d, "IP-P1", 30d, "IP-P2", 20d));
        saved.setReasons(Map.of());
        when(savedAnalysisService.loadFromClasspath(anyString())).thenReturn(saved);
        ReflectionTestUtils.setField(service, "productMinimumScore", 50);

        AnalysisResult result = service.analyzeWithBudget("requirement");

        assertThat(result.getProductCoverageGaps()).hasSize(1);
        assertThat(result.getProductCoverageGaps().get(0).productFamilyCode()).isEqualTo("IP-F");
        assertThat(result.getProductCoverageGaps().get(0).candidateCodes())
                .containsExactly("IP-P1", "IP-P2");
        var evidence = new tools.jackson.databind.ObjectMapper().valueToTree(result.getProductCoverageGaps().getFirst());
        assertThat(evidence.path("minimumSuitabilityScore").intValue(-1)).isEqualTo(50);
        assertThat(evidence.at("/assessedProductScores/IP-P1").doubleValue(-1)).isEqualTo(30d);
        assertThat(evidence.at("/assessedProductScores/IP-P2").doubleValue(-1)).isEqualTo(20d);

    }

    @Test
    void mixedCategoryAndProductChildrenStillCreateCoverageGap() throws Exception {
        when(providerConfig.isMockMode()).thenReturn(true);
        TaxonomyNode root = node("IP", null, "IP");
        root.setNameEn("Information Products");
        TaxonomyNode family = node("IP-F", "IP", "IP");
        family.setNameEn("Product family");
        TaxonomyNode category = node("IP-C", "IP-F", "IP");
        TaxonomyNode first = node("IP-P1", "IP-F", "IP");
        TaxonomyNode second = node("IP-P2", "IP-F", "IP");
        when(catalogueOverlayService.isProduct("IP-P1")).thenReturn(true);
        when(catalogueOverlayService.isProduct("IP-P2")).thenReturn(true);
        when(taxonomyService.getRootNodes()).thenReturn(new ArrayList<>(List.of(root)));
        when(taxonomyService.getChildrenOf("IP")).thenReturn(List.of(family));
        when(taxonomyService.getChildrenOf("IP-F"))
                .thenReturn(List.of(category, first, second));
        when(taxonomyService.getChildrenOf("IP-C")).thenReturn(List.of());
        when(taxonomyService.getFullTree()).thenReturn(List.of());
        when(taxonomyService.getNodeByCode("IP-F")).thenReturn(family);
        com.taxonomy.dto.SavedAnalysis saved = new com.taxonomy.dto.SavedAnalysis();
        saved.setScores(Map.of(
                "IP", 100d,
                "IP-F", 80d,
                "IP-C", 20d,
                "IP-P1", 30d,
                "IP-P2", 20d));
        saved.setReasons(Map.of());
        when(savedAnalysisService.loadFromClasspath(anyString())).thenReturn(saved);
        ReflectionTestUtils.setField(service, "productMinimumScore", 50);

        AnalysisResult result = service.analyzeWithBudget("requirement");

        assertThat(result.getProductCoverageGaps()).hasSize(1);
        assertThat(result.getProductCoverageGaps().get(0).productFamilyCode())
                .isEqualTo("IP-F");
        assertThat(result.getProductCoverageGaps().get(0).candidateCodes())
                .containsExactly("IP-P1", "IP-P2");
    }

    @Test
    void mixedCategoryFailureDoesNotSuppressCompletedProductCoverageGap() {
        TaxonomyNode root = node("IP", null, "IP");
        root.setNameEn("Information Products");
        TaxonomyNode family = node("IP-F", "IP", "IP");
        family.setNameEn("Product family");
        TaxonomyNode category = node("IP-C", "IP-F", "IP");
        TaxonomyNode product = node("IP-P1", "IP-F", "IP");
        product.setNameEn("Concrete product");
        when(catalogueOverlayService.isProduct("IP-P1")).thenReturn(true);
        when(taxonomyService.getRootNodes()).thenReturn(new ArrayList<>(List.of(root)));
        when(taxonomyService.getChildrenOf("IP")).thenReturn(List.of(family));
        when(taxonomyService.getChildrenOf("IP-F")).thenReturn(List.of(category, product));
        when(taxonomyService.getFullTree()).thenReturn(List.of());
        when(taxonomyService.getNodeByCode("IP-F")).thenReturn(family);
        when(gateway.sendHttpRequest("rendered prompt", "test-key"))
                .thenReturn("root-body", "family-body")
                .thenReturn((String) null);
        when(gateway.extractResponseText("root-body")).thenReturn("{\"IP\":100}");
        when(gateway.extractResponseText("family-body"))
                .thenReturn("{\"IP-F\":100}");
        when(gateway.sendHttpRequest("product prompt", "test-key"))
                .thenReturn("product-body");
        when(gateway.extractResponseText("product-body")).thenReturn(
                "{\"IP-P1\":{\"score\":20,\"reason\":\"below threshold\"}}");
        ReflectionTestUtils.setField(service, "productMinimumScore", 50);

        AnalysisResult result = service.analyzeWithBudget("requirement");

        assertThat(result.getStatus()).isEqualTo("PARTIAL");
        assertThat(result.getWarnings())
                .anyMatch(warning -> warning.contains("IP-F")
                        && warning.contains("returned no response"));
        assertThat(result.getProductCoverageGaps()).hasSize(1);
        assertThat(result.getProductCoverageGaps().get(0).productFamilyCode())
                .isEqualTo("IP-F");
        assertThat(result.getProductCoverageGaps().get(0).candidateCodes())
                .containsExactly("IP-P1");
    }

    @Test
    void concreteProductBatchSizeCannotExceedTen() {
        ReflectionTestUtils.setField(service, "productBatchSize", 10);
        ReflectionTestUtils.setField(service, "productMinimumScore", 50);
        service.validateProductScoringConfiguration();

        ReflectionTestUtils.setField(service, "productBatchSize", 11);
        assertThatThrownBy(service::validateProductScoringConfiguration)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("between 1 and 10");
    }

    private static TaxonomyNode node(String code, String parentCode, String root) {
        TaxonomyNode node = new TaxonomyNode();
        node.setCode(code);
        node.setNameEn(code);
        node.setDescriptionEn("Description for " + code);
        node.setParentCode(parentCode);
        node.setTaxonomyRoot(root);
        return node;
    }
}
