package com.taxonomy.analysis.controller;

import com.taxonomy.analysis.service.AnalysisRuntimeSettings;
import com.taxonomy.analysis.usecase.AnalysisStreamEvent;
import com.taxonomy.analysis.usecase.AnalysisStreamEventHandler;
import com.taxonomy.analysis.usecase.AnalyzeNodeChildrenResult;
import com.taxonomy.analysis.usecase.AnalyzeNodeChildrenUseCase;
import com.taxonomy.analysis.usecase.AnalyzeRequirementResult;
import com.taxonomy.analysis.usecase.AnalyzeRequirementUseCase;
import com.taxonomy.analysis.usecase.JustifyLeafResult;
import com.taxonomy.analysis.usecase.JustifyLeafUseCase;
import com.taxonomy.analysis.usecase.StreamRequirementAnalysisCommand;
import com.taxonomy.analysis.usecase.StreamRequirementAnalysisUseCase;
import com.taxonomy.analysis.usecase.UnknownAnalysisProviderException;
import com.taxonomy.catalog.service.TaxonomyService;
import com.taxonomy.dto.AnalysisRequest;
import com.taxonomy.dto.AnalysisResult;
import com.taxonomy.dto.LlmCallDetail;
import com.taxonomy.versioning.service.RepositoryStateService;
import com.taxonomy.workspace.service.WorkspaceContext;
import com.taxonomy.workspace.service.WorkspaceResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.MessageSource;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.ExecutorService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith(MockitoExtension.class)
class AnalysisApiControllerTest {

    @Mock private TaxonomyService taxonomyService;
    @Mock private AnalyzeRequirementUseCase analyzeRequirementUseCase;
    @Mock private StreamRequirementAnalysisUseCase streamRequirementAnalysisUseCase;
    @Mock private AnalyzeNodeChildrenUseCase analyzeNodeChildrenUseCase;
    @Mock private JustifyLeafUseCase justifyLeafUseCase;
    @Mock private MessageSource messageSource;
    @Mock private RepositoryStateService repositoryStateService;
    @Mock private WorkspaceResolver workspaceResolver;
    @Mock private AnalysisRuntimeSettings analysisRuntimeSettings;

    private ExecutorService analysisExecutor;
    private AnalysisApiController controller;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        analysisExecutor = new AbstractExecutorService() {
            @Override public void shutdown() { }
            @Override public List<Runnable> shutdownNow() { return List.of(); }
            @Override public boolean isShutdown() { return false; }
            @Override public boolean isTerminated() { return false; }
            @Override public boolean awaitTermination(long timeout, java.util.concurrent.TimeUnit unit) { return true; }
            @Override public void execute(Runnable command) { command.run(); }
        };
        controller = new AnalysisApiController(
                taxonomyService,
                analysisExecutor,
                new ObjectMapper(),
                analyzeRequirementUseCase,
                streamRequirementAnalysisUseCase,
                analyzeNodeChildrenUseCase,
                justifyLeafUseCase,
                new AnalysisSseEventMapper(),
                repositoryStateService,
                workspaceResolver,
                messageSource);
        org.springframework.test.util.ReflectionTestUtils.setField(
                controller, "analysisRuntimeSettings", analysisRuntimeSettings);
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
        lenient().when(taxonomyService.isInitialized()).thenReturn(true);
        lenient().when(workspaceResolver.resolveCurrentUsername()).thenReturn("alice");
        lenient().when(workspaceResolver.resolveCurrentContext())
                .thenReturn(new WorkspaceContext("alice", "alice-ws", "draft"));
        lenient().when(analysisRuntimeSettings.getInt(
                "limits.max-architecture-nodes", 50)).thenReturn(50);
    }

    @Test
    void ordinaryResponseKeepsTheExecutionModelWhenTheRequestUsesTheServerDefault() throws Exception {
        var result = new AnalysisResult();
        result.setStatus("PARTIAL");
        result.setAnalysisProviderId("CUSTOM_OPENAI");
        result.setAnalysisModelName("Qwen/recorded-model");
        when(analyzeRequirementUseCase.analyze(any())).thenReturn(new AnalyzeRequirementResult(result));

        mockMvc.perform(post("/api/analyze").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"businessText\":\"A source requirement\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.analysisProviderId").value("CUSTOM_OPENAI"))
                .andExpect(jsonPath("$.analysisModelName").value("Qwen/recorded-model"));
    }

    @Test
    void ordinaryAndStreamedAdmissionsCaptureOnlyTheAuthorizedExpectedVersion() throws Exception {
        var models = org.mockito.Mockito.mock(com.taxonomy.analysis.usecase.AnalysisAdmissionModelPort.class);
        org.springframework.test.util.ReflectionTestUtils.setField(controller, "admissionModels", models);
        var workspace = new WorkspaceContext("alice", "alice-ws", "draft", "library");
        when(workspaceResolver.resolveCurrentContext()).thenReturn(workspace);
        var scope = com.taxonomy.dto.AnalysisScope.full();
        var model = new com.taxonomy.dto.AnalysisModelBinding(
                com.taxonomy.dto.AnalysisModelBinding.State.CATALOGUE_UNRESOLVED, "library", "alice-ws", "draft",
                "a".repeat(40), 6L, "GIT_CHECKPOINT", "c".repeat(64), null, "standard", java.util.Set.of("CP"),
                scope, null, java.util.Map.of(), java.util.List.of(), java.util.Set.of(), null, "workbook-at-start");
        when(models.capture(workspace, model.commit(), 6L, scope)).thenReturn(model);
        when(analyzeRequirementUseCase.analyze(any())).thenReturn(new AnalyzeRequirementResult(new AnalysisResult()));
        var mapper = new ObjectMapper();
        var request = new com.taxonomy.dto.AnalysisRequest("Public library");
        request.setExpectedCommit(model.commit());
        request.setExpectedSemanticRevision(6L);
        request.setExpectedCatalogueRevision("previous-catalogue");
        mockMvc.perform(post("/api/analyze").contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(request))).andExpect(status().isConflict());
        request.setExpectedCatalogueRevision(model.analysisCatalogueRevision());
        var altered = mapper.readValue(mapper.writeValueAsString(model).replace("c".repeat(64), "f".repeat(64)),
                com.taxonomy.dto.AnalysisModelBinding.class);
        request.setModelBinding(altered);
        mockMvc.perform(post("/api/analyze").contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsString(request))).andExpect(status().isOk());
        var command = org.mockito.ArgumentCaptor.forClass(com.taxonomy.analysis.usecase.AnalyzeRequirementCommand.class);
        verify(analyzeRequirementUseCase).analyze(command.capture());
        assertThat(command.getValue().modelBinding()).isEqualTo(model);
        assertThat(command.getValue().candidateCohort()).isNull();

        controller.analyzeStream("Public library", null, null, com.taxonomy.dto.AnalysisMode.FULL,
                "en", model.commit(), 6L);
        var stream = org.mockito.ArgumentCaptor.forClass(com.taxonomy.analysis.usecase.StreamRequirementAnalysisCommand.class);
        verify(streamRequirementAnalysisUseCase).stream(stream.capture(), any());
        assertThat(stream.getValue().modelBinding()).isEqualTo(model);
        assertThat(stream.getValue().workspace()).isEqualTo(workspace);
    }

    @Test
    void explicitCandidateReviewUsesOnlyTheServerAdmittedCohort() throws Exception {
        var models = org.mockito.Mockito.mock(com.taxonomy.analysis.usecase.AnalysisAdmissionModelPort.class);
        var candidates = org.mockito.Mockito.mock(com.taxonomy.analysis.usecase.CandidateAnalysisAdmission.class);
        org.springframework.test.util.ReflectionTestUtils.setField(controller, "admissionModels", models);
        org.springframework.test.util.ReflectionTestUtils.setField(controller, "candidateAdmission", candidates);
        var workspace = new WorkspaceContext("alice", "alice-ws", "draft");
        var scope = com.taxonomy.dto.AnalysisScope.full();
        var model = new com.taxonomy.dto.AnalysisModelBinding(
                com.taxonomy.dto.AnalysisModelBinding.State.BRIEF_UNASSIGNED, workspace.repositoryId(), "alice-ws",
                "draft", "a".repeat(40), 6L, "GIT_CHECKPOINT", "b".repeat(64), "current", "standard",
                java.util.Set.of("CP"), scope, null, Map.of(), List.of(), java.util.Set.of(), null);
        var serverCohort = new com.taxonomy.dto.CandidateCohort("current", "CATALOGUE_LEXICAL", List.of("CP-reviewed"));
        when(models.capture(workspace, null, null, scope)).thenReturn(model);
        when(candidates.capture("Requirement", model, workspace, scope)).thenReturn(serverCohort);
        when(analyzeRequirementUseCase.analyze(any())).thenReturn(new AnalyzeRequirementResult(new AnalysisResult()));

        mockMvc.perform(post("/api/analyze").contentType(MediaType.APPLICATION_JSON).content("""
                {"businessText":"Requirement","candidateReview":true,"expectedCatalogueRevision":"current",
                 "candidateCohort":{"catalogueRevision":"current","method":"CATALOGUE_LEXICAL","codes":["foreign"]}}
                """)).andExpect(status().isOk());

        var command = ArgumentCaptor.forClass(com.taxonomy.analysis.usecase.AnalyzeRequirementCommand.class);
        verify(analyzeRequirementUseCase).analyze(command.capture());
        assertThat(command.getValue().candidateCohort()).isEqualTo(serverCohort);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void continuationReplayReturnsItsOriginalOperationWhenTheRequestHeaderIsOmittedOrDifferent(boolean conflictingHeader) throws Exception {
        var continuations = org.mockito.Mockito.mock(com.taxonomy.analysis.recovery.AnalysisContinuationService.class);
        var execution = org.mockito.Mockito.mock(com.taxonomy.analysis.recovery.AnalysisContinuationService.Execution.class);
        var scope = new WorkspaceContext("alice", "alice-ws", "draft");
        String originalOperation = "1cd8d504-e494-4d50-bc4b-583e56e5f66c";
        var retained = new AnalysisResult(Map.of("CP", 42), List.of());
        retained.setAnalysisOperationId(originalOperation);
        retained.setViewContext(new com.taxonomy.dto.ViewContext("original-commit", "draft", null, false, false, false));
        when(execution.replay()).thenReturn(retained);
        when(continuations.begin(any(), org.mockito.ArgumentMatchers.eq("alice"), org.mockito.ArgumentMatchers.eq(scope), org.mockito.ArgumentMatchers.anyInt(), org.mockito.ArgumentMatchers.isNull()))
                .thenReturn(execution);
        org.springframework.test.util.ReflectionTestUtils.setField(controller, "continuationService", continuations);
        var request = post("/api/analyze").contentType(MediaType.APPLICATION_JSON).content(
                "{\"businessText\":\"Original requirement\",\"resumable\":true,\"continuationId\":\"same-continuation\"}");
        if (conflictingHeader) request.header(AnalysisApiController.ANALYSIS_OPERATION_ID_HEADER, "6b1873fb-79b2-46ea-9ac4-f7f08f873704");

        mockMvc.perform(request)
                .andExpect(status().isOk())
                .andExpect(header().string(AnalysisApiController.ANALYSIS_OPERATION_ID_HEADER, originalOperation))
                .andExpect(jsonPath("$.analysisOperationId").value(originalOperation))
                .andExpect(jsonPath("$.viewContext.basedOnCommit").value("original-commit"))
                .andExpect(jsonPath("$.rawScores.CP").value(42));

        assertThat(retained.getAnalysisOperationId()).isEqualTo(originalOperation);
        verify(continuations).begin(any(), org.mockito.ArgumentMatchers.eq("alice"), org.mockito.ArgumentMatchers.eq(scope), org.mockito.ArgumentMatchers.anyInt(), org.mockito.ArgumentMatchers.isNull());
        verify(execution).close();
        verifyNoInteractions(analyzeRequirementUseCase);
        verify(repositoryStateService, org.mockito.Mockito.never()).getViewContext(any(), any(), any());
    }

    @Test
    void relationSourceIdentityIsResolvedBeforeBusinessTextValidationAndBoundToTrustedEvidence() throws Exception {
        var continuations = org.mockito.Mockito.mock(com.taxonomy.analysis.recovery.AnalysisContinuationService.class);
        var execution = org.mockito.Mockito.mock(com.taxonomy.analysis.recovery.AnalysisContinuationService.Execution.class);
        org.springframework.test.util.ReflectionTestUtils.setField(controller, "continuationService", continuations);
        var frozen = new AnalysisRequest("Original server requirement"); frozen.setProvider("MOCK"); frozen.setMaxArchitectureNodes(23);
        frozen.setResumable(true); frozen.setContinuationId(UUID.randomUUID().toString());
        frozen.setRelationSourceContinuationId(UUID.randomUUID().toString()); frozen.setRelationSourceVersion(7L);
        frozen.setAnalysisScope(new com.taxonomy.dto.AnalysisScope(java.util.Set.of("CP"), com.taxonomy.dto.AnalysisMode.FULL));
        var retained = new AnalysisResult(Map.of("CP", 71.125), List.of()); retained.setReasons(Map.of("CP", "Original reason"));
        when(continuations.resolveRelationsRequest(any(), any(), any())).thenReturn(frozen);
        when(continuations.begin(any(), any(), any(), org.mockito.ArgumentMatchers.anyInt(), org.mockito.ArgumentMatchers.isNull())).thenReturn(execution);
        when(execution.bind(any())).thenAnswer(call -> call.<com.taxonomy.analysis.usecase.AnalyzeRequirementCommand>getArgument(0).withRetainedAnalysis(retained));
        when(taxonomyService.getRootCodes()).thenReturn(java.util.Set.of("CP"));
        var response = new AnalysisResult(Map.of("CP", 71.125), List.of()); response.setStatus("SUCCESS");
        when(analyzeRequirementUseCase.analyze(any())).thenReturn(new AnalyzeRequirementResult(response));
        when(execution.complete(response)).thenReturn(response);
        mockMvc.perform(post("/api/analyze").contentType(MediaType.APPLICATION_JSON).content(new ObjectMapper().writeValueAsString(Map.of(
                "resumable", true, "continuationId", frozen.getContinuationId(), "relationSourceContinuationId", frozen.getRelationSourceContinuationId(), "relationSourceVersion", 7))))
                .andExpect(status().isOk()).andExpect(jsonPath("rawScores.CP").value(71.125));
        var command = ArgumentCaptor.forClass(com.taxonomy.analysis.usecase.AnalyzeRequirementCommand.class);
        verify(analyzeRequirementUseCase).analyze(command.capture());
        assertThat(command.getValue().businessText()).isEqualTo("Original server requirement");
        assertThat(command.getValue().provider()).isEqualTo("MOCK");
        assertThat(command.getValue().maxArchitectureNodes()).isEqualTo(23);
        assertThat(command.getValue().retainedAnalysis()).isSameAs(retained);
    }

    @Test
    void analyzeCarriesSelectedScopeInTypedCommand() throws Exception {
        when(taxonomyService.getRootCodes()).thenReturn(java.util.Set.of("BP"));
        when(analyzeRequirementUseCase.analyze(any())).thenReturn(new AnalyzeRequirementResult(new AnalysisResult()));
        mockMvc.perform(post("/api/analyze").contentType(MediaType.APPLICATION_JSON).content(
                "{\"businessText\":\"requirement\",\"analysisScope\":{\"taxonomyRoots\":[\"BP\"],\"mode\":\"TAXONOMIES_ONLY\"}}"))
                .andExpect(status().isOk());
        var captor = ArgumentCaptor.forClass(com.taxonomy.analysis.usecase.AnalyzeRequirementCommand.class);
        verify(analyzeRequirementUseCase).analyze(captor.capture());
        var json = new ObjectMapper().valueToTree(captor.getValue());
        assertThat(json.path("analysisScope").path("mode").asString()).isEqualTo("TAXONOMIES_ONLY");
        assertThat(json.path("analysisScope").path("taxonomyRoots").get(0).asString()).isEqualTo("BP");
    }

    @Test
    void analyzeRejectsUnknownTaxonomyBeforeAdmission() throws Exception {
        mockMvc.perform(post("/api/analyze").contentType(MediaType.APPLICATION_JSON).content(
                "{\"businessText\":\"requirement\",\"analysisScope\":{\"taxonomyRoots\":[\"UNKNOWN\"]}}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(analyzeRequirementUseCase, repositoryStateService);
    }

    @Test
    void analyzeRejectsMalformedScopeBeforeAdmission() throws Exception {
        for (String scope : List.of("{\"taxonomyRoots\":[\" \"]}", "{\"taxonomyRoots\":[null]}", "{\"mode\":\"UNKNOWN\"}")) {
            mockMvc.perform(post("/api/analyze").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"businessText\":\"requirement\",\"analysisScope\":" + scope + "}"))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(analyzeRequirementUseCase, repositoryStateService);
    }

    @Test
    void streamingScopeIsValidatedAndCarriedInTypedCommand() throws Exception {
        mockMvc.perform(get("/api/analyze-stream").param("businessText", "requirement").param("taxonomyRoots", "UNKNOWN"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(streamRequirementAnalysisUseCase, repositoryStateService);
        when(taxonomyService.getRootCodes()).thenReturn(java.util.Set.of("BP"));
        mockMvc.perform(get("/api/analyze-stream").param("businessText", "requirement")
                .param("taxonomyRoots", "BP").param("analysisMode", "TAXONOMIES_ONLY")).andExpect(status().isOk());
        var captor = ArgumentCaptor.forClass(StreamRequirementAnalysisCommand.class);
        verify(streamRequirementAnalysisUseCase).stream(captor.capture(), any());
        assertThat(captor.getValue().analysisScope()).isEqualTo(new com.taxonomy.dto.AnalysisScope(
                java.util.Set.of("BP"), com.taxonomy.dto.AnalysisMode.TAXONOMIES_ONLY));
    }

    @Test
    void analyzeRejectsBlankBusinessTextBeforeDelegation() {
        AnalysisRequest request = new AnalysisRequest();
        request.setBusinessText("  ");
        ResponseEntity<AnalysisResult> response = controller.analyze(request);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        verifyNoInteractions(analyzeRequirementUseCase);
    }

    @Test
    void analyzeDelegatesToUseCaseAndReturnsBody() {
        AnalysisRequest request = new AnalysisRequest();
        request.setBusinessText("Need secure voice comms");
        request.setIncludeArchitectureView(true);
        request.setMaxArchitectureNodes(9);
        request.setProvider("gemini");
        AnalysisResult analysisResult = new AnalysisResult();
        analysisResult.setStatus("SUCCESS");
        when(analyzeRequirementUseCase.analyze(any()))
                .thenReturn(new AnalyzeRequirementResult(analysisResult));

        ResponseEntity<AnalysisResult> response = controller.analyze(request);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isSameAs(analysisResult);
        assertValidOperationId(response);

        ArgumentCaptor<com.taxonomy.analysis.usecase.AnalyzeRequirementCommand> captor =
                ArgumentCaptor.forClass(com.taxonomy.analysis.usecase.AnalyzeRequirementCommand.class);
        verify(analyzeRequirementUseCase).analyze(captor.capture());
        assertThat(captor.getValue().maxArchitectureNodes()).isEqualTo(9);
        assertThat(captor.getValue().username()).isEqualTo("alice");
        assertThat(captor.getValue().workspaceContext())
                .isEqualTo(new WorkspaceContext("alice", "alice-ws", "draft"));
    }

    @Test
    void analyzeRejectsBusinessTextAboveLivePreferenceLimitBeforeDelegation() {
        when(analysisRuntimeSettings.getInt("limits.max-business-text", 5_000))
                .thenReturn(100);
        AnalysisRequest request = new AnalysisRequest();
        request.setBusinessText("x".repeat(101));

        assertThatThrownBy(() -> controller.analyze(request))
                .isInstanceOfSatisfying(
                        org.springframework.web.server.ResponseStatusException.class,
                        failure -> assertThat(failure.getStatusCode())
                                .isEqualTo(HttpStatus.BAD_REQUEST));
        verifyNoInteractions(analyzeRequirementUseCase);
    }

    @Test
    void analyzeStreamRejectsBusinessTextAboveLivePreferenceLimitBeforeDelegation() throws Exception {
        when(analysisRuntimeSettings.getInt("limits.max-business-text", 5_000))
                .thenReturn(100);

        mockMvc.perform(get("/api/analyze-stream")
                        .param("businessText", "x".repeat(101))
                        .accept(MediaType.TEXT_EVENT_STREAM_VALUE))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("event:error")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "configured limit of 100 characters")));
        verifyNoInteractions(streamRequirementAnalysisUseCase);
    }

    @Test
    void analyzeRejectsArchitectureNodeLimitOutsideSupportedRange() {
        AnalysisRequest request = new AnalysisRequest();
        request.setBusinessText("Need secure voice comms");
        request.setIncludeArchitectureView(true);
        request.setMaxArchitectureNodes(1001);

        assertThatThrownBy(() -> controller.analyze(request))
                .isInstanceOfSatisfying(
                        org.springframework.web.server.ResponseStatusException.class,
                        failure -> {
                            assertThat(failure.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                            assertThat(failure.getReason()).contains("between 1 and 1000");
                        });
        verifyNoInteractions(analyzeRequirementUseCase);
    }

    @Test
    void analyzeUsesLiveArchitectureNodePreferenceWhenRequestOmitsLimit() {
        AnalysisRequest request = new AnalysisRequest();
        request.setBusinessText("Need secure voice comms");
        request.setIncludeArchitectureView(true);
        when(analysisRuntimeSettings.getInt("limits.max-business-text", 5000))
                .thenReturn(5000);
        when(analysisRuntimeSettings.getInt("limits.max-architecture-nodes", 50))
                .thenReturn(150);
        AnalysisResult analysisResult = new AnalysisResult();
        analysisResult.setStatus("SUCCESS");
        when(analyzeRequirementUseCase.analyze(any()))
                .thenReturn(new AnalyzeRequirementResult(analysisResult));

        controller.analyze(request);

        ArgumentCaptor<com.taxonomy.analysis.usecase.AnalyzeRequirementCommand> captor =
                ArgumentCaptor.forClass(com.taxonomy.analysis.usecase.AnalyzeRequirementCommand.class);
        verify(analyzeRequirementUseCase).analyze(captor.capture());
        assertThat(captor.getValue().maxArchitectureNodes()).isEqualTo(150);
    }

    @Test
    void analyzeMapsUnknownProviderToBackwardCompatibleBadRequestBody() {
        AnalysisRequest request = new AnalysisRequest();
        request.setBusinessText("Need secure voice comms");
        request.setProvider("nope");
        when(analyzeRequirementUseCase.analyze(any()))
                .thenThrow(new UnknownAnalysisProviderException("nope"));

        ResponseEntity<AnalysisResult> response = controller.analyze(request);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertValidOperationId(response);
        Map<?, ?> body = (Map<?, ?>) (Object) response.getBody();
        assertThat(body.get("error")).isEqualTo("Unknown provider: nope");
    }

    @Test
    void analyzeNodeDelegatesToTypedUseCase() throws Exception {
        when(analyzeNodeChildrenUseCase.analyze(any())).thenReturn(
                new AnalyzeNodeChildrenResult(
                        Map.of("CP-1023", 82d),
                        Map.of("CP-1023", "reason"),
                        "prompt", "raw", "GEMINI", 42L, null));

        mockMvc.perform(get("/api/analyze-node")
                        .param("parentCode", "CP")
                        .param("businessText", "secure communications")
                        .param("parentScore", "90"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.scores.CP-1023").value(82))
                .andExpect(jsonPath("$.provider").value("GEMINI"));

        ArgumentCaptor<com.taxonomy.analysis.usecase.AnalyzeNodeChildrenCommand> captor =
                ArgumentCaptor.forClass(com.taxonomy.analysis.usecase.AnalyzeNodeChildrenCommand.class);
        verify(analyzeNodeChildrenUseCase).analyze(captor.capture());
        assertThat(captor.getValue().parentScore()).isEqualTo(90);
    }

    @Test
    void analyzeNodeRejectsInvalidScoreBeforeUseCase() throws Exception {
        mockMvc.perform(get("/api/analyze-node")
                        .param("parentCode", "CP")
                        .param("businessText", "secure communications")
                        .param("parentScore", "101"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(analyzeNodeChildrenUseCase);
    }

    @Test
    void justifyLeafReturnsTypedResult() throws Exception {
        when(justifyLeafUseCase.justify(any()))
                .thenReturn(new JustifyLeafResult("CP-1023", "Traceable explanation"));

        mockMvc.perform(post("/api/justify-leaf")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"nodeCode":"CP-1023","businessText":"secure communications",
                                 "scores":{"CP-1023":82},"reasons":{"CP-1023":"reason"}}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.nodeCode").value("CP-1023"))
                .andExpect(jsonPath("$.justification").value("Traceable explanation"));
    }

    @Test
    void justifyLeafMapsInvalidRequestAndInternalFailureToProblemDetails() throws Exception {
        mockMvc.perform(post("/api/justify-leaf")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nodeCode\":\"\",\"businessText\":\"x\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.title").value("Invalid leaf justification request"));

        when(justifyLeafUseCase.justify(any()))
                .thenThrow(new IllegalStateException("provider unavailable"));
        mockMvc.perform(post("/api/justify-leaf")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nodeCode\":\"CP-1023\",\"businessText\":\"x\"}"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.title").value("Leaf justification failed"))
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("provider unavailable"))));
    }

    @Test
    void analyzeStreamRejectsBlankBusinessTextBeforeDelegation() throws Exception {
        mockMvc.perform(get("/api/analyze-stream")
                        .param("businessText", " ")
                        .accept(MediaType.TEXT_EVENT_STREAM_VALUE))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_EVENT_STREAM_VALUE))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("event:error")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("id:")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"operationId\"")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"sequence\":1")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "businessText must not be blank")));
        verifyNoInteractions(streamRequirementAnalysisUseCase);
    }

    @Test
    void analyzeStreamDelegatesAndMapsEvents() {
        LlmCallDetail detail = new LlmCallDetail();
        detail.setPrompt("prompt");
        detail.setRawResponse("raw");
        detail.setProvider("GEMINI");
        detail.setDurationMs(42L);

        doAnswer(invocation -> {
            AnalysisStreamEventHandler handler = invocation.getArgument(1);
            handler.handle(new AnalysisStreamEvent.Phase("Working", 12));
            handler.handle(new AnalysisStreamEvent.Scores(
                    Map.of("CP", 80d), Map.of("CP", "reason"),
                    "Capabilities scored 80/100", detail));
            handler.handle(new AnalysisStreamEvent.Complete(
                    "SUCCESS", Map.of("CP", 80d), List.of(), List.of(), List.of()));
            return null;
        }).when(streamRequirementAnalysisUseCase).stream(any(), any());

        Locale previous = org.springframework.context.i18n.LocaleContextHolder.getLocale();
        org.springframework.context.i18n.LocaleContextHolder.setLocale(Locale.GERMAN);
        SseEmitter emitter;
        try {
            emitter = controller.analyzeStream("Need secure voice comms", "gemini");
        } finally {
            org.springframework.context.i18n.LocaleContextHolder.setLocale(previous);
        }
        assertThat(emitter.getTimeout()).isZero();

        ArgumentCaptor<StreamRequirementAnalysisCommand> captor =
                ArgumentCaptor.forClass(StreamRequirementAnalysisCommand.class);
        verify(streamRequirementAnalysisUseCase).stream(captor.capture(), any());
        assertThat(captor.getValue().requestLocale()).isEqualTo(Locale.GERMAN);
    }

    @Test
    void analyzeStreamEmitsOneOperationAndMonotonicSequences() throws Exception {
        doAnswer(invocation -> {
            AnalysisStreamEventHandler handler = invocation.getArgument(1);
            handler.handle(new AnalysisStreamEvent.Phase("Working", 12));
            handler.handle(new AnalysisStreamEvent.Complete(
                    "SUCCESS", Map.of("CP", 80d), List.of(), List.of(), List.of()));
            return null;
        }).when(streamRequirementAnalysisUseCase).stream(any(), any());

        String response = mockMvc.perform(get("/api/analyze-stream")
                        .param("businessText", "Need secure voice comms")
                        .accept(MediaType.TEXT_EVENT_STREAM_VALUE))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"sequence\":1")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"sequence\":2")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"emittedAt\"")))
                .andReturn().getResponse().getContentAsString();

        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("\\\"operationId\\\":\\\"([0-9a-f-]{36})\\\"")
                .matcher(response);
        assertThat(matcher.find()).isTrue();
        String operationId = matcher.group(1);
        assertThatCode(() -> UUID.fromString(operationId)).doesNotThrowAnyException();
        assertThat(response).contains("id:" + operationId + ":1");
        assertThat(response).contains("id:" + operationId + ":2");
        assertThat(matcher.find()).isTrue();
        assertThat(matcher.group(1)).isEqualTo(operationId);
    }

    @Test
    void analyzeStreamMapsUnknownProviderToErrorEvent() throws Exception {
        doAnswer(invocation -> {
            throw new UnknownAnalysisProviderException("nope");
        }).when(streamRequirementAnalysisUseCase).stream(any(), any());

        mockMvc.perform(get("/api/analyze-stream")
                        .param("businessText", "Need secure voice comms")
                        .param("provider", "nope")
                        .accept(MediaType.TEXT_EVENT_STREAM_VALUE))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("event:error")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"operationId\"")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"sequence\":1")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Unknown provider: nope")));
    }

    @Test
    void analyzeStreamMapsUnexpectedFailureToBoundedErrorEvent() throws Exception {
        doAnswer(invocation -> {
            throw new IllegalStateException("sensitive provider diagnostics");
        }).when(streamRequirementAnalysisUseCase).stream(any(), any());

        mockMvc.perform(get("/api/analyze-stream")
                        .param("businessText", "Need secure voice comms")
                        .accept(MediaType.TEXT_EVENT_STREAM_VALUE))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("event:error")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"operationId\"")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("\"sequence\":1")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString(
                        "Analysis failed. Retry the operation or inspect administrator diagnostics.")))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("sensitive provider diagnostics"))));
    }


    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(longs = {60, 7200})
    void queuedStreamKeepsTransportOpenUntilItsConfiguredOperationDeadline(long seconds) throws Exception {
        var queued = new java.util.concurrent.atomic.AtomicReference<Runnable>();
        var executor = org.mockito.Mockito.mock(ExecutorService.class);
        doAnswer(invocation -> {
            queued.set(invocation.getArgument(0));
            return null;
        }).when(executor).execute(any());
        var registry = new com.taxonomy.analysis.service.AnalysisProgressRegistry(
                new org.springframework.mock.env.MockEnvironment().withProperty(
                        "taxonomy.analysis.runtime.maximum-duration-seconds", Long.toString(seconds)));
        var candidate = new AnalysisApiController(taxonomyService, executor, new ObjectMapper(),
                analyzeRequirementUseCase, streamRequirementAnalysisUseCase,
                analyzeNodeChildrenUseCase, justifyLeafUseCase, new AnalysisSseEventMapper(),
                repositoryStateService, workspaceResolver, messageSource);
        org.springframework.test.util.ReflectionTestUtils.setField(candidate, "analysisProgressRegistry", registry);
        var mvc = MockMvcBuilders.standaloneSetup(candidate).build();
        String id = UUID.randomUUID().toString();
        var pending = mvc.perform(get("/api/analyze-stream")
                        .param("businessText", "Need resilient communications")
                        .header(AnalysisApiController.ANALYSIS_OPERATION_ID_HEADER, id))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.request().asyncStarted())
                .andReturn();
        assertThat(pending.getRequest().getAsyncContext().getTimeout()).isZero();
        // The operation deadline starts at reservation, including time in the executor queue.
        var runs = (Map<?, ?>) org.springframework.test.util.ReflectionTestUtils.getField(registry, "runs");
        Object run = runs.get(id);
        Object guard = org.springframework.test.util.ReflectionTestUtils.getField(run, "guard");
        long started = (Long) org.springframework.test.util.ReflectionTestUtils.getField(guard, "started");
        org.springframework.test.util.ReflectionTestUtils.setField(guard, "clock",
                (java.util.function.LongSupplier) () -> started + seconds * 1000);
        queued.get().run();
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch(pending))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("TIME_LIMIT")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("PARTIAL")));
        assertThat(registry.snapshot(id, "alice", new WorkspaceContext("alice", "alice-ws", "draft"))
                .stopReason()).isEqualTo("TIME_LIMIT");
        verifyNoInteractions(streamRequirementAnalysisUseCase);
    }

    private void assertValidOperationId(ResponseEntity<?> response) {
        String operationId = response.getHeaders()
                .getFirst(AnalysisApiController.ANALYSIS_OPERATION_ID_HEADER);
        assertThat(operationId).isNotBlank();
        assertThatCode(() -> UUID.fromString(operationId)).doesNotThrowAnyException();
    }
}
