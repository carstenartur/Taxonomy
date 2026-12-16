package com.taxonomy.analysis.controller;

import com.taxonomy.analysis.service.AiPromptBudgetPolicy;
import com.taxonomy.analysis.service.AnalysisRuntimeSettings;
import com.taxonomy.analysis.cluster.ClusterAnalysisExecution;
import com.taxonomy.analysis.cluster.ClusterAnalysisObservationDetachedException;
import com.taxonomy.analysis.cluster.ClusterAnalysisStore;
import com.taxonomy.analysis.usecase.AnalysisOperationContexts;
import com.taxonomy.analysis.usecase.AnalysisAdmissionModelPort;
import com.taxonomy.analysis.usecase.AnalysisRequestModelAdmission;
import com.taxonomy.analysis.usecase.AnalysisStreamEvent;
import com.taxonomy.dto.AnalysisModelBinding;
import com.taxonomy.analysis.usecase.AnalyzeNodeChildrenCommand;
import com.taxonomy.analysis.usecase.AnalyzeNodeChildrenResult;
import com.taxonomy.analysis.usecase.AnalyzeNodeChildrenUseCase;
import com.taxonomy.analysis.usecase.AnalyzeRequirementCommand;
import com.taxonomy.analysis.usecase.AnalyzeRequirementResult;
import com.taxonomy.analysis.usecase.AnalyzeRequirementUseCase;
import com.taxonomy.analysis.usecase.JustifyLeafCommand;
import com.taxonomy.analysis.usecase.JustifyLeafResult;
import com.taxonomy.analysis.usecase.JustifyLeafUseCase;
import com.taxonomy.analysis.usecase.StreamRequirementAnalysisCommand;
import com.taxonomy.analysis.usecase.StreamRequirementAnalysisUseCase;
import com.taxonomy.analysis.usecase.UnknownAnalysisProviderException;
import com.taxonomy.catalog.service.TaxonomyService;
import com.taxonomy.dto.AnalysisRequest;
import com.taxonomy.dto.AnalysisReasonLength;
import com.taxonomy.dto.AnalysisLanguage;
import com.taxonomy.dto.AnalysisScope;
import com.taxonomy.dto.AnalysisMode;
import com.taxonomy.dto.AnalysisResult;
import com.taxonomy.versioning.service.RepositoryStateService;
import com.taxonomy.workspace.service.WorkspaceContext;
import com.taxonomy.workspace.service.WorkspaceResolver;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import tools.jackson.databind.ObjectMapper;

import java.io.IOException;
import com.taxonomy.analysis.service.AnalysisProgressRegistry;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import java.net.URI;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.RejectedExecutionException;
import com.taxonomy.analysis.service.AnalysisRunControl;
import com.taxonomy.analysis.service.AnalysisStoppedException;
import org.springframework.web.server.ResponseStatusException;

/**
 * HTTP/SSE transport adapter for requirement analysis. Business orchestration is
 * delegated to typed application use cases.
 */
@RestController
@RequestMapping("/api")
@Tag(name = "Analysis")
public class AnalysisApiController {

    static final String ANALYSIS_OPERATION_ID_HEADER = "X-Analysis-Operation-Id";

    private static final Logger log = LoggerFactory.getLogger(AnalysisApiController.class);

    @Autowired
    private AnalysisProgressRegistry analysisProgressRegistry;

    @Autowired(required = false)
    private com.taxonomy.analysis.usecase.AnalysisChildAssessment childAssessments;

    @Autowired(required = false)
    private ClusterAnalysisExecution clusterExecution;

    @Autowired(required = false)
    private com.taxonomy.analysis.service.AnalysisFollowUpProviders followUpProviders;

    @Autowired(required = false)
    private com.taxonomy.analysis.recovery.AnalysisContinuationService continuationService;

    /**
     * Optional live application settings port. The analysis module remains usable
     * standalone, while the assembled application supplies PreferencesService.
     */
    @Autowired(required = false)
    private AnalysisRuntimeSettings analysisRuntimeSettings;

    @Autowired(required = false)
    private AnalysisAdmissionModelPort admissionModels;
    private final TaxonomyService taxonomyService;
    private final ExecutorService analysisExecutor;
    private final ObjectMapper objectMapper;
    private final AnalyzeRequirementUseCase analyzeRequirementUseCase;
    private final StreamRequirementAnalysisUseCase streamRequirementAnalysisUseCase;
    private final AnalyzeNodeChildrenUseCase analyzeNodeChildrenUseCase;
    private final JustifyLeafUseCase justifyLeafUseCase;
    private final AnalysisSseEventMapper analysisSseEventMapper;
    private final RepositoryStateService repositoryStateService;
    private final WorkspaceResolver workspaceResolver;
    private final MessageSource messageSource;

    public AnalysisApiController(TaxonomyService taxonomyService,
                                 ExecutorService analysisExecutor,
                                 ObjectMapper objectMapper,
                                 AnalyzeRequirementUseCase analyzeRequirementUseCase,
                                 StreamRequirementAnalysisUseCase streamRequirementAnalysisUseCase,
                                 AnalyzeNodeChildrenUseCase analyzeNodeChildrenUseCase,
                                 JustifyLeafUseCase justifyLeafUseCase,
                                 AnalysisSseEventMapper analysisSseEventMapper,
                                 RepositoryStateService repositoryStateService,
                                 WorkspaceResolver workspaceResolver,
                                 MessageSource messageSource) {
        this.taxonomyService = taxonomyService;
        this.analysisExecutor = analysisExecutor;
        this.objectMapper = objectMapper;
        this.analyzeRequirementUseCase = analyzeRequirementUseCase;
        this.streamRequirementAnalysisUseCase = streamRequirementAnalysisUseCase;
        this.analyzeNodeChildrenUseCase = analyzeNodeChildrenUseCase;
        this.justifyLeafUseCase = justifyLeafUseCase;
        this.analysisSseEventMapper = analysisSseEventMapper;
        this.repositoryStateService = repositoryStateService;
        this.workspaceResolver = workspaceResolver;
        this.messageSource = messageSource;
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.taxonomy.analysis.usecase.CandidateAnalysisAdmission candidateAdmission;

    public ResponseEntity<AnalysisResult> analyze(AnalysisRequest request) {
        return analyze(request, false);
    }

    @Operation(summary = "Analyze business requirement",
            description = "Analyzes a business requirement against the taxonomy using the configured LLM provider. Optionally includes an architecture view. "
                    + "To add selected missing taxonomy work, send resumable=true, a new continuationId, taxonomySourceContinuationId, "
                    + "taxonomySourceVersion and the desired analysisScope. Accepted source answers are retained; only selected unfinished questions can call the provider. "
                    + "The result scope is the union; taxonomyRequestedScope is server-maintained work metadata and must be used as analysisScope when restoring this target. "
                    + "To add only relationship search to a completed durable node-only assessment, send resumable=true, a new continuationId, "
                    + "relationSourceContinuationId and relationSourceVersion. The owned saved requirement, catalogue, scores, explanations, provider and policies "
                    + "remain authoritative; supplied preferences cannot replace them. Reusing the target continuationId observes/replays its accepted result. "
                    + "To refine catalogue preview candidates, send candidateReview=true and the preview's expectedCatalogueRevision. "
                    + "continuationAuthority and candidateCohort are server-maintained metadata.",
            tags = {"Analysis"})
    @ApiResponse(responseCode = "200", description = "Analysis completed")
    @ApiResponse(responseCode = "400", description = "Business text is blank, the provider is unknown, a source revision is missing, or incompatible source types were supplied")
    @ApiResponse(responseCode = "404", description = "The continuation or source is unavailable in the current owner/workspace scope")
    @ApiResponse(responseCode = "409", description = "Source revision, catalogue, source commit or provider policy changed; the source is running or unsupported; or equivalent retained work already exists")
    @PostMapping("/analyze")
    public ResponseEntity<AnalysisResult> analyze(@RequestBody AnalysisRequest request,
            @Parameter(description = "Remember this resumable analysis in the interactive workspace for later sign-in")
            @RequestHeader(name = "X-Analysis-Interactive", defaultValue = "false") boolean interactive) {
        ResponseEntity<AnalysisResult> guard = checkInitialized();
        if (guard != null) return guard;
        if (request == null) return ResponseEntity.badRequest().build();
        request.setModelBinding(null);
        request.setCandidateCohort(null);
        request.setTaxonomyRequestedScope(null);
        if (request.getTaxonomySourceContinuationId() != null && request.getRelationSourceContinuationId() != null)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Choose either a taxonomy source or a relations source");
        if (request.getTaxonomySourceContinuationId() == null && request.getTaxonomySourceVersion() != null)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A taxonomy source identity is required");
        String resolvedUsername = null;
        WorkspaceContext resolvedContext = null;
        if (request.getTaxonomySourceContinuationId() != null) {
            if (continuationService == null) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Durable continuation is unavailable");
            resolvedUsername = workspaceResolver.resolveCurrentUsername();
            resolvedContext = resolveWorkspaceContext(resolvedUsername);
            request = continuationService.resolveTaxonomiesRequest(request, resolvedUsername, resolvedContext);
        } else if (request.getRelationSourceContinuationId() != null) {
            if (continuationService == null) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Durable continuation is unavailable");
            resolvedUsername = workspaceResolver.resolveCurrentUsername();
            resolvedContext = resolveWorkspaceContext(resolvedUsername);
            request = continuationService.resolveRelationsRequest(request, resolvedUsername, resolvedContext);
        }
        if (request.getBusinessText() == null || request.getBusinessText().isBlank()) {
            return ResponseEntity.badRequest().build();
        }
        enforceBusinessTextLimit(request.getBusinessText());
        AnalysisScope analysisScope = admissionScope(request.getAnalysisScope());
        int maxArchitectureNodes = resolveMaxArchitectureNodes(request);
        String username = resolvedUsername == null ? workspaceResolver.resolveCurrentUsername() : resolvedUsername;
        WorkspaceContext context = resolvedContext == null ? resolveWorkspaceContext(username) : resolvedContext;

        AnalysisModelBinding admittedModel = request.isResumable() ? null : AnalysisRequestModelAdmission.capture(
                admissionModels, context, request.getExpectedCommit(), request.getExpectedSemanticRevision(), analysisScope);
        if (!request.isResumable()) AnalysisRequestModelAdmission.requireCatalogue(admittedModel, request.getExpectedCatalogueRevision());
        var cohort = !request.isResumable() && (request.isCandidateReview()
                || com.taxonomy.analysis.usecase.CandidateAnalysisAdmission.usesFragments(analysisScope, admittedModel))
                ? captureCandidates(request, admittedModel, context, analysisScope) : null;
        String operationId = newOperationId();
        String interactiveOperationId = interactive ? operationId : null;
        try {
            if (clusterExecution != null) {
                if (request.isResumable() && continuationService == null)
                    throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Durable continuation is unavailable");
                try (var continuation = request.isResumable() ? continuationService.beginDistributed(request, username, context, maxArchitectureNodes, interactiveOperationId) : null) {
                    if (continuation != null && continuation.replay() != null) return ResponseEntity.ok()
                            .cacheControl(org.springframework.http.CacheControl.noStore())
                            .header(ANALYSIS_OPERATION_ID_HEADER, continuation.replay().getAnalysisOperationId()).body(continuation.replay());
                    var command = new AnalyzeRequirementCommand(request.getBusinessText(), request.isIncludeArchitectureView(),
                            maxArchitectureNodes, request.getProvider(), username, context, null, analysisScope);
                    if (continuation != null) command = continuation.bind(command);
                    else command = command.withModelBinding(admittedModel).withCandidateCohort(cohort).withAnalysisReasonLength(resolveReasonLength(request.getAnalysisReasonLength()))
                            .withAnalysisLanguage(resolveLanguage(request.getAnalysisLanguage()));
                    String branch = context.currentBranch();
                    var view = AnalysisOperationContexts.selectedView(command, repositoryStateService.getViewContext(context.username(), branch, context));
                    var operation = AnalysisOperationContexts.create(operationId, command, view);
                    var result = analyzeRequirementUseCase.analyze(command, operation, view);
                    return ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore())
                            .header(ANALYSIS_OPERATION_ID_HEADER, operationId).body(result.analysisResult());
                }
            }
            if (request.isResumable() && continuationService == null) {
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Durable continuation is unavailable");
            }
            try (var continuation = request.isResumable()
                    ? continuationService.begin(request, username, context, maxArchitectureNodes, interactiveOperationId) : null) {
            if (continuation != null && continuation.replay() != null) {
                return ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore())
                        .header(ANALYSIS_OPERATION_ID_HEADER, continuation.replay().getAnalysisOperationId()).body(continuation.replay());
            }
            var reasonLength = continuation == null ? resolveReasonLength(request.getAnalysisReasonLength())
                    : continuation.analysisReasonLength();
            var language = continuation == null ? resolveLanguage(request.getAnalysisLanguage()) : continuation.analysisLanguage();
            String pinnedProvider = followUpProviders == null ? request.getProvider()
                    : followUpProviders.remember(operationId, request.getProvider(), request.getBusinessText(), username, context, reasonLength, language);
            try (var run = analysisProgressRegistry == null ? null
                    : analysisProgressRegistry.open(operationId, username, context, null)) {
            var command = new AnalyzeRequirementCommand(request.getBusinessText(), request.isIncludeArchitectureView(),
                    maxArchitectureNodes, request.getProvider(), username, context, null, analysisScope)
                    .withAnalysisReasonLength(reasonLength).withAnalysisLanguage(language);
            final var boundCommand = continuation == null ? command.withModelBinding(admittedModel).withCandidateCohort(cohort) : continuation.bind(command);
            AnalyzeRequirementResult result = followUpProviders == null ? analyzeRequirementUseCase.analyze(boundCommand)
                    : followUpProviders.execute(operationId, null, request.getBusinessText(), username, context,
                            () -> analyzeRequirementUseCase.analyze(boundCommand));
            result.analysisResult().setAnalysisOperationId(operationId);
            if (result.analysisResult().getAnalysisProviderId() == null || result.analysisResult().getAnalysisProviderId().isBlank())
                result.analysisResult().setAnalysisProviderId(continuation != null && boundCommand.provider() != null
                        ? boundCommand.provider() : pinnedProvider);
            result.analysisResult().setAnalysisReasonLength(reasonLength);
            result.analysisResult().setAnalysisLanguage(language);
            AnalysisResult response = continuation == null ? result.analysisResult() : continuation.complete(result.analysisResult());
            if (run != null) {
                // The continuation is the durable authority. Publishing live completion must
                // follow its commit and must not mutate that already persisted response.
                if (continuation == null) run.finish(response);
                else run.finish(response.getStatus());
            }
            return ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore())
                    .header(ANALYSIS_OPERATION_ID_HEADER, operationId)
                    .body(response);
            }
            }
        } catch (UnknownAnalysisProviderException e) {
            @SuppressWarnings("unchecked")
            ResponseEntity<AnalysisResult> badProvider = (ResponseEntity<AnalysisResult>)
                    (ResponseEntity<?>) ResponseEntity.badRequest()
                    .header(ANALYSIS_OPERATION_ID_HEADER, operationId)
                    .body(Map.of(
                            "error", "Unknown provider: " + e.getProvider(),
                            "validProviders", e.getValidProviders()));
            return badProvider;
        }
    }

    private com.taxonomy.dto.CandidateCohort captureCandidates(AnalysisRequest request,
            com.taxonomy.dto.AnalysisModelBinding model, WorkspaceContext context, AnalysisScope scope) {
        if (request.isCandidateReview() && request.getExpectedCatalogueRevision() == null)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Candidate review requires the preview catalogue revision");
        if (candidateAdmission == null) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "Catalogue candidate review is unavailable");
        return candidateAdmission.capture(request.getBusinessText(), model, context, scope);
    }

    @Operation(summary = "Streaming analysis (SSE)",
            description = "Emits phase, scores, expanding, complete, and error events as the taxonomy is processed. Every event carries one operation ID and a monotonic sequence.",
            tags = {"Analysis"})
    @GetMapping(value = "/analyze-stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter analyzeStream(
            @Parameter(description = "Business requirement text to analyze")
            @RequestParam String businessText,
            @Parameter(description = "LLM provider override")
            @RequestParam(required = false) String provider,
            @RequestParam(required = false) java.util.Set<String> taxonomyRoots,
            @RequestParam(defaultValue = "FULL") AnalysisMode analysisMode,
            @RequestParam(required = false) String analysisLanguage,
            @RequestParam(required = false) String expectedCommit,
            @RequestParam(required = false) Long expectedSemanticRevision) {
        AnalysisScope analysisScope;
        try {
            analysisScope = admissionScope(new AnalysisScope(taxonomyRoots, analysisMode));
        } catch (IllegalArgumentException invalid) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, invalid.getMessage(), invalid);
        }
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes
                && attributes.getRequest().getHeader("Last-Event-ID") != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "A disconnected stream is not restarted. Observe the existing analysis operation instead.");
        }
        AnalysisLanguage language;
        try { language = resolveLanguage(AnalysisLanguage.fromValue(analysisLanguage)); }
        catch (IllegalArgumentException invalid) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, invalid.getMessage(), invalid);
        }
        if (clusterExecution != null) return clusteredStream(businessText, provider, analysisScope, language, expectedCommit, expectedSemanticRevision);
        // The reserved operation owns the configured deadline, including executor-queue time.
        // A second servlet deadline can expire first and discard the terminal partial result.
        // Keep transport open until the worker's terminal event or client disconnect; provider
        // request timeouts and the bounded admission/operation guards remain in force.
        SseEmitter emitter = new SseEmitter(0L);
        AtomicBoolean completed = new AtomicBoolean();
        AtomicBoolean disconnected = new AtomicBoolean();
        AtomicReference<Thread> worker = new AtomicReference<>();
        AtomicReference<AnalysisProgressRegistry.Reservation> admission = new AtomicReference<>();
        Runnable cancelWorker = () -> {
            synchronized (worker) {
                if (completed.get()) return;
                disconnected.set(true);
                var reserved = admission.get();
                if (reserved != null) reserved.cancel();
                Thread thread = worker.get();
                if (thread != null) thread.interrupt();
            }
        };
        emitter.onTimeout(cancelWorker);
        emitter.onError(error -> cancelWorker.run());
        emitter.onCompletion(cancelWorker);
        String operationId = newOperationId();
        AtomicLong eventSequence = new AtomicLong();

        if (!taxonomyService.isInitialized()) {
            sendEvent(emitter, operationId, eventSequence.incrementAndGet(), "error", Map.of(
                    "status", "ERROR",
                    "errorMessage", messageSource.getMessage(
                            "error.loading", null,
                            "Taxonomy data is still loading. Please wait.",
                            LocaleContextHolder.getLocale()),
                    "initStatus", taxonomyService.getInitStatus()));
            emitter.complete();
            return emitter;
        }
        if (businessText == null || businessText.isBlank()) {
            sendEvent(emitter, operationId, eventSequence.incrementAndGet(), "error", Map.of(
                    "status", "ERROR",
                    "errorMessage", "businessText must not be blank"));
            emitter.complete();
            return emitter;
        }
        int businessTextLimit = businessTextLimit();
        if (businessText.length() > businessTextLimit) {
            sendEvent(emitter, operationId, eventSequence.incrementAndGet(), "error", Map.of(
                    "status", "ERROR",
                    "errorMessage", businessTextTooLongMessage(businessTextLimit)));
            emitter.complete();
            return emitter;
        }

        // Resolve and validate the exact tab-pinned workspace while the request
        // context is still available. Native EventSource cannot send the custom
        // header, so WorkspaceContextResolver accepts its equivalent query value.
        String username = workspaceResolver.resolveCurrentUsername();
        WorkspaceContext streamContext = resolveWorkspaceContext(username);
        // Unlike POST, legacy SSE is not routed through the DSL interceptor.
        // Full analysis still requires the same isolated-workspace admission.
        if (streamContext.workspaceId() == null || streamContext.workspaceId().isBlank()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Full analysis requires an isolated workspace");
        }

        var admittedModel = AnalysisRequestModelAdmission.capture(
                admissionModels, streamContext, expectedCommit, expectedSemanticRevision, analysisScope);
        var reasonLength = resolveReasonLength(null);
        String followUpProvider = followUpProviders == null ? provider
                : followUpProviders.remember(operationId, provider, businessText, username, streamContext, reasonLength, language);
        StreamRequirementAnalysisCommand command = new StreamRequirementAnalysisCommand(
                businessText, provider, LocaleContextHolder.getLocale(), analysisScope, reasonLength, language, admittedModel, streamContext);
        // Conflicts and capacity failures must retain their HTTP status, before async response commitment.
        // Reservation does not install thread-local control; the executor's worker claims that ownership.
        var reservation = analysisProgressRegistry == null ? null
                : analysisProgressRegistry.reserve(operationId, username, streamContext, null);
        admission.set(reservation);
        boolean scheduled = false;
        try {
        analysisExecutor.execute(() -> {
            worker.set(Thread.currentThread());
            long startedNanos = System.nanoTime(); // Worker time, excluding the executor queue.
            try (var run = reservation == null ? null : reservation.open()) {
                com.taxonomy.analysis.usecase.AnalysisStreamEventHandler emit = event -> {
                    if (completed.get()) return;
                    event = withMeasuredDuration(event, startedNanos);
                    boolean terminal = event instanceof AnalysisStreamEvent.Complete
                            || event instanceof AnalysisStreamEvent.Error;
                    if (disconnected.get()) {
                        if (terminal) { finishTerminal(event, run); completed.set(true); }
                        else AnalysisRunControl.checkpoint();
                        return;
                    }
                    AnalysisStreamEvent outbound = event;
                    AnalysisSseEventMapper.MappedEvent mapped;
                    try {
                        // Preparing an envelope may load catalogue metadata and fail. Do not
                        // publish a successful terminal decision until this step has succeeded.
                        mapped = analysisSseEventMapper.map(outbound);
                    } catch (RuntimeException mappingFailure) {
                        if (!terminal) throw mappingFailure;
                        log.error("Could not render terminal analysis evidence", mappingFailure);
                        outbound = terminalMappingFailure(event);
                        mapped = minimalTerminalError((AnalysisStreamEvent.Error) outbound);
                    }
                    AnalysisProgressRegistry.Terminal outcome = null;
                    if (terminal) {
                        // Freeze exactly once before sending bytes, then adjust only outcome
                        // metadata. Neither reconciliation nor the fallback reloads the catalogue.
                        outcome = finishTerminal(outbound, run);
                        outbound = reconcileTerminal(outbound, outcome);
                        mapped = withTerminalOutcome(mapped, outbound);
                        completed.set(true);
                    }
                    Map<String, Object> scopedPayload = new LinkedHashMap<>();
                    ((Map<?, ?>) mapped.payload()).forEach((key, value) -> scopedPayload.put(String.valueOf(key), value));
                    scopedPayload.put("analysisScope", analysisScope);
                    scopedPayload.put("analysisReasonLength", reasonLength);
                    scopedPayload.put("analysisLanguage", language);
                    if (outbound instanceof AnalysisStreamEvent.Complete complete)
                        scopedPayload.put("requirementEvidence", com.taxonomy.dto.RequirementEvidenceRegister.freeze(
                                businessText, complete.nodeAssessments(), null, outcome == null ? null : outcome.message(null)));
                    else if (outbound instanceof AnalysisStreamEvent.Error error)
                        scopedPayload.put("requirementEvidence", com.taxonomy.dto.RequirementEvidenceRegister.freeze(
                                businessText, error.nodeAssessments(), null, error.errorMessage()));
                    if (terminal && admittedModel != null) scopedPayload.put("modelBinding", admittedModel);
                    if (followUpProvider != null) scopedPayload.put("analysisProviderId", followUpProvider);
                    mapped = new AnalysisSseEventMapper.MappedEvent(mapped.name(), scopedPayload);
                    if (!sendEvent(emitter, operationId, eventSequence.incrementAndGet(), mapped.name(), mapped.payload())) {
                        cancelWorker.run();
                    }
                    if (terminal) emitter.complete();
                };
                try {
                    if (disconnected.get()) {
                        if (reservation != null) reservation.cancel();
                        Thread.currentThread().interrupt();
                    }
                    AnalysisRunControl.checkpoint();
                    if (followUpProviders == null) streamRequirementAnalysisUseCase.stream(command, emit);
                    else followUpProviders.execute(operationId, null, businessText, username, streamContext, () -> {
                        streamRequirementAnalysisUseCase.stream(command, emit);
                        return null;
                    });
                    if (!completed.get()) emit.handle(new AnalysisStreamEvent.Error("ERROR",
                            "Analysis ended without a terminal result", Map.of(), List.of(), List.of(), List.of()));
                } catch (AnalysisStoppedException stopped) {
                    emit.handle(new AnalysisStreamEvent.Error("PARTIAL", stopped.getMessage(),
                            stopped.partialScores(), List.of(stopped.getMessage()),
                            stopped.partialDiscrepancies(), List.of(), stopped.partialReasons(), null, null, stopped.partialNodeAssessments()));
                } catch (UnknownAnalysisProviderException failure) {
                    emit.handle(new AnalysisStreamEvent.Error("ERROR", "Unknown provider: " + failure.getProvider(),
                            Map.of(), List.of(), List.of(), List.of()));
                } catch (Exception failure) {
                    log.error("Streaming analysis failed", failure);
                    emit.handle(new AnalysisStreamEvent.Error("ERROR",
                            "Analysis failed. Retry the operation or inspect administrator diagnostics.",
                            Map.of(), List.of(), List.of(), List.of()));
                }
            } finally {
                synchronized (worker) {
                    completed.set(true);
                    worker.set(null);
                    if (disconnected.get()) Thread.interrupted();
                }
            }
        });
        scheduled = true;
        } catch (RejectedExecutionException full) {
            completed.set(true);
            emitter.complete();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Analysis queue is full; retry after an active run finishes.");
        } finally {
            if (!scheduled && reservation != null) reservation.close();
        }
        return emitter;
    }

    public SseEmitter analyzeStream(String businessText, String provider, java.util.Set<String> taxonomyRoots,
                                    AnalysisMode analysisMode, String analysisLanguage) {
        return analyzeStream(businessText, provider, taxonomyRoots, analysisMode, analysisLanguage, null, null);
    }

    public SseEmitter analyzeStream(String businessText, String provider, java.util.Set<String> taxonomyRoots,
                                    AnalysisMode analysisMode) {
        return analyzeStream(businessText, provider, taxonomyRoots, analysisMode, null);
    }

    public SseEmitter analyzeStream(String businessText, String provider) {
        return analyzeStream(businessText, provider, null, AnalysisMode.FULL);
    }

    private SseEmitter clusteredStream(String businessText, String provider, AnalysisScope scope, AnalysisLanguage language,
            String expectedCommit, Long expectedSemanticRevision) {
        if (!taxonomyService.isInitialized()) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                "Taxonomy data is still loading. Please wait.");
        if (businessText == null || businessText.isBlank()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "businessText must not be blank");
        enforceBusinessTextLimit(businessText);
        String username = workspaceResolver.resolveCurrentUsername();
        WorkspaceContext workspace = resolveWorkspaceContext(username);
        if (workspace.workspaceId() == null || workspace.workspaceId().isBlank()) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Full analysis requires an isolated workspace");
        }
        String operationId = newOperationId();
        var reasonLength = resolveReasonLength(null);
        var admittedModel = AnalysisRequestModelAdmission.capture(admissionModels, workspace, expectedCommit, expectedSemanticRevision, scope);
        var command = new AnalyzeRequirementCommand(businessText, scope.includesRelations(),
                resolveMaxArchitectureNodes(new AnalysisRequest(businessText)), provider, username, workspace, null, scope)
                .withAnalysisReasonLength(reasonLength).withAnalysisLanguage(language).withModelBinding(admittedModel);
        String branch = workspace.currentBranch();
        var view = AnalysisOperationContexts.selectedView(command, repositoryStateService.getViewContext(workspace.username(), branch, workspace));
        var operation = AnalysisOperationContexts.create(operationId, command, view);
        var stream = new StreamRequirementAnalysisCommand(businessText, provider, LocaleContextHolder.getLocale(), scope, reasonLength, language, admittedModel, workspace);
        var emitter = new SseEmitter(0L);
        var completed = new AtomicBoolean();
        var disconnected = new AtomicBoolean();
        var admitted = new AtomicBoolean();
        var worker = new AtomicReference<Thread>();
        var sequence = new AtomicLong(-1);
        Runnable detach = () -> {
            synchronized (worker) {
                if (completed.get()) return;
                disconnected.set(true);
                // Never interrupt capture/admission: the browser does not own the durable work.
                if (admitted.get() && worker.get() != null) worker.get().interrupt();
            }
        };
        emitter.onTimeout(detach); emitter.onError(error -> detach.run()); emitter.onCompletion(detach);
        try {
            analysisExecutor.execute(() -> {
                worker.set(Thread.currentThread());
                try {
                    streamRequirementAnalysisUseCase.stream(stream, operation, command, view, event -> {
                        if (!(event instanceof AnalysisStreamEvent.DurableSnapshot durable)) {
                            throw new IllegalStateException("Cluster observation requires durable snapshots");
                        }
                        synchronized (worker) {
                            admitted.set(true);
                            if (disconnected.get()) throw new ClusterAnalysisObservationDetachedException();
                        }
                        var snapshot = durable.snapshot();
                        if (!operationId.equals(snapshot.operationId())) throw new IllegalArgumentException("Foreign operation snapshot");
                        if (snapshot.revision() <= sequence.get()) return;
                        sequence.set(snapshot.revision());
                        var payload = durablePayload(snapshot, scope);
                        payload.put("analysisReasonLength", reasonLength);
                        payload.put("analysisLanguage", language);
                        boolean terminal = snapshot.state().terminal();
                        if (terminal) completed.set(true);
                        String name = terminal ? ("SUCCESS".equals(snapshot.result().getStatus()) ? "complete" : "error") : "phase";
                        if (!sendEvent(emitter, operationId, snapshot.revision(), name, payload)) {
                            detach.run();
                            throw new ClusterAnalysisObservationDetachedException();
                        }
                        if (terminal) emitter.complete();
                    });
                } catch (ClusterAnalysisObservationDetachedException detached) {
                    // The durable operation remains observable and explicitly cancellable elsewhere.
                } catch (Exception failure) {
                    log.error("Cluster analysis observation failed for {}", operationId, failure);
                    if (!disconnected.get() && !completed.get()) {
                        String message = failure instanceof UnknownAnalysisProviderException unknown
                                ? "Unknown provider: " + unknown.getProvider()
                                : "Analysis observation ended. Inspect the stored operation before starting another analysis.";
                        sendEvent(emitter, operationId, Math.max(1, sequence.incrementAndGet()), "error",
                                Map.of("status", "ERROR", "errorMessage", message, "observationOnly", admitted.get()));
                    }
                } finally {
                    synchronized (worker) {
                        completed.set(true); worker.set(null);
                        if (disconnected.get()) Thread.interrupted();
                    }
                    emitter.complete();
                }
            });
        } catch (RejectedExecutionException full) {
            completed.set(true); emitter.complete();
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Analysis queue is full; retry after an active run finishes.");
        }
        return emitter;
    }

    private Map<String, Object> durablePayload(ClusterAnalysisStore.Snapshot snapshot, AnalysisScope scope) {
        var payload = new LinkedHashMap<String, Object>();
        if (snapshot.result() != null) {
            Map<?, ?> frozen = objectMapper.convertValue(snapshot.result(), Map.class);
            frozen.forEach((key, value) -> payload.put(String.valueOf(key), value));
            payload.put("totalScores", snapshot.result().getScores());
            payload.put("partialScores", snapshot.result().getScores());
            payload.put("totalMatched", snapshot.result().getScores().values().stream().filter(score -> score > 0).count());
        }
        payload.put("nodeAssessments", snapshot.nodeAssessments());
        payload.put("analysisScope", scope); payload.put("revision", snapshot.revision());
        payload.put("operationState", snapshot.state().name()); payload.put("completedRoots", snapshot.completedRoots());
        payload.put("totalRoots", snapshot.totalRoots()); payload.put("runningTasks", snapshot.runningTasks());
        payload.put("queuedTasks", snapshot.queuedTasks()); payload.put("tasks", snapshot.tasks());
        payload.put("message", snapshot.state().name());
        payload.put("progress", snapshot.state().terminal() ? 100 : Math.min(99,
                snapshot.totalRoots() == 0 ? 0 : snapshot.completedRoots() * 100 / snapshot.totalRoots()));
        return payload;
    }

    private AnalysisScope admissionScope(AnalysisScope requested) {
        AnalysisScope scope = AnalysisScope.orDefault(requested);
        if (admissionModels == null && !scope.taxonomyRoots().isEmpty()) {
            try {
                scope.validateRoots(taxonomyService.getRootCodes());
            } catch (IllegalArgumentException invalid) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, invalid.getMessage(), invalid);
            }
        }
        return scope;
    }

    private AnalysisLanguage resolveLanguage(AnalysisLanguage requested) {
        return com.taxonomy.analysis.service.AnalysisLanguageContext.resolveCurrentRequest(requested);
    }

    private AnalysisReasonLength resolveReasonLength(AnalysisReasonLength requested) {
        return com.taxonomy.analysis.service.AnalysisReasonContext.resolve(requested, analysisRuntimeSettings);
    }

    @Operation(summary = "Analyze single node children",
            description = "Analyzes the children of a taxonomy node against a requirement",
            tags = {"Analysis"})
    @GetMapping("/analyze-node")
    public ResponseEntity<AnalyzeNodeChildrenResult> analyzeNode(
            @RequestParam String parentCode,
            @RequestParam String businessText,
            @RequestParam(defaultValue = "100") double parentScore,
            @RequestParam(required = false) String provider,
            @RequestParam(required = false) String operationId,
            @RequestParam(required = false) String analysisLanguage) {
        ResponseEntity<AnalyzeNodeChildrenResult> guard = checkInitialized();
        if (guard != null) return guard;
        try {
            var requestedLanguage = AnalysisLanguage.fromValue(analysisLanguage);
            if (childAssessments != null && childAssessments.available()) {
                String owner = workspaceResolver.resolveCurrentUsername();
                return ResponseEntity.ok(childAssessments.node(new AnalyzeNodeChildrenCommand(parentCode, businessText, parentScore),
                        operationId, provider, owner, resolveWorkspaceContext(owner), resolveReasonLength(null), resolveLanguage(requestedLanguage)));
            }
            if (followUpProviders != null && (operationId == null || operationId.isBlank())) {
                String owner = workspaceResolver.resolveCurrentUsername();
                WorkspaceContext workspace = resolveWorkspaceContext(owner);
                String id = UUID.randomUUID().toString();
                String pin = followUpProviders.remember(id, provider, businessText, owner, workspace, resolveReasonLength(null), resolveLanguage(requestedLanguage));
                var result = followUpProviders.execute(id, null, businessText, owner, workspace,
                        () -> analyzeNodeChildrenUseCase.analyze(new AnalyzeNodeChildrenCommand(parentCode, businessText, parentScore)));
                return ResponseEntity.ok(result.withFollowUpContext(id, pin));
            }
            return ResponseEntity.ok(withFollowUpProvider(operationId, provider, businessText, requestedLanguage,
                    () -> analyzeNodeChildrenUseCase.analyze(
                            new AnalyzeNodeChildrenCommand(parentCode, businessText, parentScore))));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().build();
        }
    }

    public ResponseEntity<AnalyzeNodeChildrenResult> analyzeNode(String parentCode, String businessText, double parentScore,
                                                               String provider, String operationId) {
        return analyzeNode(parentCode, businessText, parentScore, provider, operationId, null);
    }

    public ResponseEntity<AnalyzeNodeChildrenResult> analyzeNode(String parentCode, String businessText, double parentScore) {
        return analyzeNode(parentCode, businessText, parentScore, null, null);
    }

    public record JustifyLeafRequest(
            String nodeCode,
            String businessText,
            Map<String, Double> scores,
            Map<String, String> reasons,
            String provider,
            String operationId,
            AnalysisLanguage analysisLanguage) {
        public JustifyLeafRequest(String nodeCode, String businessText, Map<String, Double> scores, Map<String, String> reasons,
                                 String provider, String operationId) {
            this(nodeCode, businessText, scores, reasons, provider, operationId, null);
        }
        public JustifyLeafRequest(String nodeCode, String businessText, Map<String, Double> scores, Map<String, String> reasons) {
            this(nodeCode, businessText, scores, reasons, null, null);
        }
    }

    private <T> T withFollowUpProvider(String operationId, String provider, String text,
                                     AnalysisLanguage requestedLanguage, java.util.function.Supplier<T> work) {
        try (var admissionLanguage = operationId == null || operationId.isBlank()
                ? com.taxonomy.analysis.service.AnalysisLanguageContext.open(resolveLanguage(requestedLanguage)) : null) {
        if (followUpProviders == null) {
            if ((operationId != null && !operationId.isBlank()) || (provider != null && !provider.isBlank()))
                throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Analysis provider binding is unavailable");
            try (var reasons = com.taxonomy.analysis.service.AnalysisReasonContext.open(resolveReasonLength(null));
                 var language = com.taxonomy.analysis.service.AnalysisLanguageContext.open(resolveLanguage(null))) {
                return work.get();
            }
        }
        String owner = workspaceResolver.resolveCurrentUsername();
        return followUpProviders.execute(operationId, provider, text, owner, resolveWorkspaceContext(owner), work);
        }
    }

    @Operation(summary = "Generate leaf justification",
            description = "Generates a traceable explanation for a leaf-node match",
            tags = {"Analysis"})
    @ApiResponse(responseCode = "200", description = "Justification generated")
    @ApiResponse(responseCode = "400", description = "Request is invalid")
    @ApiResponse(responseCode = "500", description = "Justification generation failed")
    @PostMapping("/justify-leaf")
    public ResponseEntity<?> justifyLeaf(@RequestBody JustifyLeafRequest request) {
        ResponseEntity<JustifyLeafResult> guard = checkInitialized();
        if (guard != null) return guard;
        try {
            if (childAssessments != null && childAssessments.available()) {
                String owner = workspaceResolver.resolveCurrentUsername();
                return ResponseEntity.ok(childAssessments.leaf(new JustifyLeafCommand(request.nodeCode(), request.businessText(),
                        request.scores(), request.reasons()), request.operationId(), request.provider(), owner,
                        resolveWorkspaceContext(owner), resolveReasonLength(null), resolveLanguage(request.analysisLanguage())));
            }
            JustifyLeafResult result = withFollowUpProvider(request.operationId(), request.provider(), request.businessText(), request.analysisLanguage(),
                    () -> justifyLeafUseCase.justify(new JustifyLeafCommand(
                            request.nodeCode(), request.businessText(), request.scores(), request.reasons())));
            return ResponseEntity.ok(result);
        } catch (IllegalArgumentException e) {
            ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                    HttpStatus.BAD_REQUEST, e.getMessage());
            problem.setTitle("Invalid leaf justification request");
            problem.setType(URI.create("urn:taxonomy:problem:invalid-justification-request"));
            return ResponseEntity.badRequest().body(problem);
        } catch (ResponseStatusException unavailable) {
            throw unavailable;
        } catch (Exception e) {
            log.error("Leaf justification failed for node {}",
                    request != null ? request.nodeCode() : null, e);
            ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                    HttpStatus.INTERNAL_SERVER_ERROR,
                    "The leaf justification could not be generated. Retry the operation or inspect the administrator diagnostics.");
            problem.setTitle("Leaf justification failed");
            problem.setType(URI.create("urn:taxonomy:problem:justification-failed"));
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(problem);
        }
    }

    private boolean sendEvent(SseEmitter emitter,
                           String operationId,
                           long sequence,
                           String eventName,
                           Object data) {
        try {
            Map<String, Object> envelope = new LinkedHashMap<>();
            envelope.put("operationId", operationId);
            envelope.put("sequence", sequence);
            envelope.put("emittedAt", Instant.now().toString());
            if (data instanceof Map<?, ?> dataMap) {
                dataMap.forEach((key, value) -> envelope.put(String.valueOf(key), value));
            } else {
                envelope.put("data", data);
            }
            emitter.send(SseEmitter.event()
                    .id(operationId + ":" + sequence)
                    .name(eventName)
                    .data(objectMapper.writeValueAsString(envelope)));
            return true;
        } catch (IOException e) {
            emitter.complete();
        } catch (Exception e) {
            emitter.completeWithError(e);
        }
        return false;
    }

    /** Keep authoritative use-case timing; measure controller-generated terminal fallbacks once. */
    private static AnalysisStreamEvent withMeasuredDuration(AnalysisStreamEvent event, long startedNanos) {
        if (event instanceof AnalysisStreamEvent.Complete complete && complete.analysisDurationMillis() == null) {
            return new AnalysisStreamEvent.Complete(complete.status(), complete.allScores(), complete.warnings(),
                    complete.discrepancies(), complete.productCoverageGaps(), complete.allReasons(),
                    Math.max(0L, (System.nanoTime() - startedNanos) / 1_000_000L), complete.analysisCoverage(), complete.nodeAssessments(),
                    complete.siblingAssessmentReviews());
        }
        if (event instanceof AnalysisStreamEvent.Error error && error.analysisDurationMillis() == null) {
            return new AnalysisStreamEvent.Error(error.status(), error.errorMessage(), error.partialScores(),
                    error.warnings(), error.discrepancies(), error.productCoverageGaps(), error.partialReasons(),
                    Math.max(0L, (System.nanoTime() - startedNanos) / 1_000_000L), error.analysisCoverage(), error.nodeAssessments(),
                    error.siblingAssessmentReviews());
        }
        return event;
    }

    private static AnalysisStreamEvent.Error terminalMappingFailure(AnalysisStreamEvent event) {
        String message = "The terminal result could not be fully rendered; collected raw evidence is retained.";
        if (event instanceof AnalysisStreamEvent.Complete complete) {
            return new AnalysisStreamEvent.Error("ERROR", message, complete.allScores(), complete.warnings(),
                    complete.discrepancies(), complete.productCoverageGaps(), complete.allReasons(), complete.analysisDurationMillis(),
                    complete.analysisCoverage(), complete.nodeAssessments(),
                    complete.siblingAssessmentReviews());
        }
        var error = (AnalysisStreamEvent.Error) event;
        String prior = error.errorMessage();
        return new AnalysisStreamEvent.Error("ERROR", prior == null || prior.isBlank() ? message : prior + " " + message,
                error.partialScores(), error.warnings(), error.discrepancies(), error.productCoverageGaps(),
                error.partialReasons(), error.analysisDurationMillis(), error.analysisCoverage(), error.nodeAssessments(),
                error.siblingAssessmentReviews());
    }

    /** No catalogue lookup, derived-score fabrication, or retry of the failed mapper. */
    private static AnalysisSseEventMapper.MappedEvent minimalTerminalError(AnalysisStreamEvent.Error error) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("rawScores", error.partialScores());
        payload.put("reasons", error.partialReasons() == null ? Map.of() : error.partialReasons());
        payload.put("nodeAssessments", error.nodeAssessments());
        payload.put("siblingAssessmentReviews", error.siblingAssessmentReviews());
        payload.put("discrepancies", error.discrepancies());
        payload.put("productCoverageGaps", error.productCoverageGaps());
        payload.put("scoreSemanticsUnavailable", true);
        payload.put("analysisDurationMillis", error.analysisDurationMillis());
        if (error.analysisCoverage() != null) payload.put("analysisCoverage", error.analysisCoverage());
        return new AnalysisSseEventMapper.MappedEvent("error", payload);
    }

    private static AnalysisSseEventMapper.MappedEvent withTerminalOutcome(
            AnalysisSseEventMapper.MappedEvent mapped, AnalysisStreamEvent event) {
        Map<String, Object> payload = new LinkedHashMap<>();
        ((Map<?, ?>) mapped.payload()).forEach((key, value) -> payload.put(String.valueOf(key), value));
        if (event instanceof AnalysisStreamEvent.Complete complete) {
            payload.put("status", complete.status());
            payload.put("warnings", complete.warnings());
            payload.put("analysisDurationMillis", complete.analysisDurationMillis());
        } else if (event instanceof AnalysisStreamEvent.Error error) {
            payload.put("status", error.status());
            payload.put("errorMessage", error.errorMessage());
            payload.put("warnings", error.warnings());
            payload.put("analysisDurationMillis", error.analysisDurationMillis());
        }
        return new AnalysisSseEventMapper.MappedEvent(mapped.name(), payload);
    }

    private static AnalysisProgressRegistry.Terminal finishTerminal(AnalysisStreamEvent event, AnalysisProgressRegistry.Handle run) {
        if (run == null) return null;
        return run.finishAndGet(event instanceof AnalysisStreamEvent.Complete complete
                ? complete.status() : ((AnalysisStreamEvent.Error) event).status());
    }

    private static AnalysisStreamEvent reconcileTerminal(AnalysisStreamEvent event, AnalysisProgressRegistry.Terminal terminal) {
        if (terminal == null) return event;
        if (event instanceof AnalysisStreamEvent.Complete complete) {
            return new AnalysisStreamEvent.Complete(terminal.resultStatus(), complete.allScores(),
                    terminal.warnings(complete.warnings()), complete.discrepancies(), complete.productCoverageGaps(),
                    complete.allReasons(), complete.analysisDurationMillis(), complete.analysisCoverage(), complete.nodeAssessments(),
                    complete.siblingAssessmentReviews());
        }
        if (event instanceof AnalysisStreamEvent.Error error) {
            return new AnalysisStreamEvent.Error(terminal.resultStatus(), terminal.message(error.errorMessage()),
                    error.partialScores(), terminal.warnings(error.warnings()), error.discrepancies(),
                    error.productCoverageGaps(), error.partialReasons(), error.analysisDurationMillis(), error.analysisCoverage(), error.nodeAssessments(),
                error.siblingAssessmentReviews());
        }
        return event;
    }

    private int businessTextLimit() {
        return AiPromptBudgetPolicy.businessTextLimit(analysisRuntimeSettings);
    }

    private void enforceBusinessTextLimit(String businessText) {
        int limit = businessTextLimit();
        if (businessText.length() > limit) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    businessTextTooLongMessage(limit));
        }
    }

    private String businessTextTooLongMessage(int limit) {
        String fallback = "Business requirement exceeds the configured limit of "
                + limit + " characters.";
        String resolved = messageSource.getMessage(
                "analysis.error.businessTextTooLong",
                new Object[]{limit},
                fallback,
                LocaleContextHolder.getLocale());
        return resolved == null || resolved.isBlank() ? fallback : resolved;
    }

    private int resolveMaxArchitectureNodes(AnalysisRequest request) {
        Integer requested = request.getMaxArchitectureNodes();
        if (requested != null) {
            if (requested < 1 || requested > 1_000) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                        "maxArchitectureNodes must be between 1 and 1000.");
            }
            return requested;
        }
        int configured = analysisRuntimeSettings != null
                ? analysisRuntimeSettings.getInt("limits.max-architecture-nodes", 50)
                : 50;
        return Math.max(1, Math.min(1_000, configured));
    }

    private String newOperationId() {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            String requested = attributes.getRequest().getHeader(ANALYSIS_OPERATION_ID_HEADER);
            if (requested != null && !requested.isBlank()) {
                return AnalysisProgressRegistry.canonicalId(requested);
            }
        }
        return UUID.randomUUID().toString();
    }

    private WorkspaceContext resolveWorkspaceContext(String username) {
        try {
            repositoryStateService.ensureWorkspaceState(username);
            return workspaceResolver.resolveCurrentContext();
        } catch (AccessDeniedException exception) {
            // An explicit tab pin is an authorization boundary. Never turn a
            // denied or foreign workspace into an implicit shared analysis.
            throw exception;
        } catch (ResponseStatusException exception) {
            throw exception;
        } catch (Exception e) {
            log.warn("Rejecting analysis because workspace context is unavailable for user '{}': {}",
                    username, e.toString(), e);
            // A fallback identity cannot be observed or cancelled through the scoped APIs.
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Workspace context is unavailable; analysis was not started", e);
        }
    }

    @SuppressWarnings("unchecked")
    private <T> ResponseEntity<T> checkInitialized() {
        if (!taxonomyService.isInitialized()) {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("error", messageSource.getMessage(
                    "error.loading", null,
                    "Taxonomy data is still loading. Please wait.",
                    LocaleContextHolder.getLocale()));
            body.put("status", taxonomyService.getInitStatus());
            return (ResponseEntity<T>) ResponseEntity.status(503).body(body);
        }
        return null;
    }
}
