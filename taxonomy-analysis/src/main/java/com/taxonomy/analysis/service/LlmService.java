package com.taxonomy.analysis.service;

import com.taxonomy.analysis.recovery.RelationCallDispatch;

import com.taxonomy.dto.SiblingAssessmentReview;
import com.taxonomy.extension.api.llm.ProviderId;

import tools.jackson.databind.ObjectMapper;
import jakarta.annotation.PostConstruct;
import com.taxonomy.dto.AnalysisResult;
import com.taxonomy.dto.AnalysisLanguage;
import com.taxonomy.dto.AnalysisScope;
import com.taxonomy.dto.AnalysisReasonLength;
import com.taxonomy.dto.AnalysisCoverage;
import com.taxonomy.dto.AnalysisScoreSemantics;
import com.taxonomy.dto.RootAssessment;
import com.taxonomy.dto.RequirementNodeAssessment;
import com.taxonomy.dto.ProductCoverageGap;
import com.taxonomy.dto.TaxonomyDiscrepancy;
import com.taxonomy.dto.TaxonomyNodeDto;
import com.taxonomy.analysis.usecase.UnknownAnalysisProviderException;
import com.taxonomy.analysis.assessment.ChildAssessmentContract;
import com.taxonomy.analysis.recovery.AnalysisCheckpointSession;
import com.taxonomy.catalog.model.TaxonomyNode;
import com.taxonomy.catalog.service.CatalogueOverlayService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.taxonomy.dto.SavedAnalysis;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

import com.taxonomy.catalog.service.TaxonomyService;
import com.taxonomy.dto.AiAvailabilityLevel;
import com.taxonomy.dto.AiStatusResponse;
import com.taxonomy.dto.LlmCallDetail;
import com.taxonomy.catalog.service.LocalEmbeddingService;
import com.taxonomy.analysis.service.PromptTemplateService;
import com.taxonomy.analysis.dag.AnalysisOperationContext;
import com.taxonomy.analysis.dag.AnalysisSourceAuthority;
import com.taxonomy.analysis.dag.AnalysisTaskOutcome;
import com.taxonomy.analysis.dag.RequirementReference;
import com.taxonomy.analysis.dag.SubtaxonomyAnalysisCompleted;
import com.taxonomy.analysis.dag.SubtaxonomyAnalysisTask;
import com.taxonomy.analysis.dag.TaxonomyShardRoot;
import com.taxonomy.analysis.dag.inprocess.InProcessAnalysisOperation;

/**
 * Provider-agnostic LLM service for taxonomy analysis.
 * Supports Gemini, OpenAI, DeepSeek, Qwen, Llama, and Mistral.
 *
 * <p>Provider selection and configuration is delegated to {@link LlmProviderConfig}.
 * HTTP call logic and per-provider rate-limiting are delegated to {@link LlmGateway}
 * implementations, accessed via {@link LlmGatewayRegistry}.
 * This class focuses on analysis orchestration, prompt construction, and response parsing.
 */
@Service
public class LlmService {
    private static final Logger log = LoggerFactory.getLogger(LlmService.class);

    /**
     * Holds the parsed scores, optional reasons, and an optional discrepancy from an LLM response.
     * Backward-compatible: if the LLM returns the old number-only format, reasons will be empty.
     * A non-null {@code discrepancy} indicates the LLM's raw child scores exceeded the parent
     * budget — a taxonomy inconsistency signal.
     */
    record ScoreParseResult(Map<String, Double> scores, Map<String, String> reasons,
                            TaxonomyDiscrepancy discrepancy, Map<String, RootAssessment> rootAssessments,
                            Map<String, List<RequirementNodeAssessment>> nodeAssessments) {
        ScoreParseResult {
            nodeAssessments = RequirementNodeAssessment.immutableMap(nodeAssessments);
        }

        ScoreParseResult(Map<String, Double> scores, Map<String, String> reasons, TaxonomyDiscrepancy discrepancy) {
            this(scores, reasons, discrepancy, Map.of(), Map.of());
        }
        ScoreParseResult(Map<String, Double> scores, Map<String, String> reasons) {
            this(scores, reasons, null);
        }
        List<SiblingAssessmentReview> siblingReviews(List<TaxonomyNode> nodes) {
            if (nodeAssessments.isEmpty() || nodes.size() < 2) return List.of();
            var candidates = nodes.stream().map(node -> new SiblingAssessmentReviews.Candidate(
                    node.getCode(), node.getParentCode(), node.getDescriptionEn(), node.getDescriptionDe())).toList();
            return SiblingAssessmentReviews.fromCompletion(candidates, scores, reasons, nodeAssessments);
        }

        static ScoreParseResult empty(List<TaxonomyNode> nodes) {
            Map<String, Double> zeros = new HashMap<>();
            for (TaxonomyNode n : nodes) zeros.put(n.getCode(), 0d);
            return new ScoreParseResult(zeros, Map.of(), null);
        }
    }

    /** Minimum score (inclusive) for a node to appear as a cross-reference in leaf justification. */
    private static final int MIN_CROSS_REFERENCE_SCORE = 50;

    /** Maximum number of cross-reference nodes included in a leaf justification prompt. */
    private static final int MAX_CROSS_REFERENCES = 5;

    private final LlmProviderConfig providerConfig;
    private final LlmGatewayRegistry gatewayRegistry;
    private final ObjectMapper objectMapper;
    private final TaxonomyService taxonomyService;
    private final PromptTemplateService promptTemplateService;
    private final LocalEmbeddingService localEmbeddingService;
    private final SavedAnalysisService savedAnalysisService;
    private final LlmResponseParser responseParser;

    /** Optional — LLM record/replay service for test recordings. May be {@code null}. */
    @Autowired(required = false)
    private LlmRecordReplayService recordReplayService;

    @Autowired(required = false)
    private CatalogueOverlayService catalogueOverlayService;

    @Autowired(required = false)
    private AnalysisRuntimeSettings analysisRuntimeSettings;

    @Autowired(required = false)
    private CustomOpenAiConnectivity customOpenAiConnectivity;

    /** Resolve once before admitting an operation or a standalone follow-up. */
    public AnalysisReasonLength resolveAnalysisReasonLength(AnalysisReasonLength requested) {
        return AnalysisReasonContext.resolve(requested, analysisRuntimeSettings);
    }

    public AnalysisReasonContext.Scope withAnalysisReasonLength(AnalysisReasonLength requested) {
        return AnalysisReasonContext.open(resolveAnalysisReasonLength(requested));
    }

    @Value("${taxonomy.analysis.product.batch-size:10}")
    private int productBatchSize = 10;

    @Value("${taxonomy.analysis.product.min-score:50}")
    private int productMinimumScore = 50;

    @PostConstruct
    void validateProductScoringConfiguration() {
        if (productBatchSize < 1 || productBatchSize > 10) {
            throw new IllegalStateException(
                    "taxonomy.analysis.product.batch-size must be between 1 and 10");
        }
        if (productMinimumScore < 0 || productMinimumScore > 100) {
            throw new IllegalStateException(
                    "taxonomy.analysis.product.min-score must be between 0 and 100");
        }
    }

    /**
     * Returns {@code true} when an API key is not strictly required because replay mode
     * is active and may serve a recorded response (possibly with live fallback).
     */
    private boolean isReplayActive() {
        return recordReplayService != null && recordReplayService.isReplayMode();
    }

    // ── Cached mock data loaded from classpath ────────────────────────────────
    private volatile SavedAnalysis cachedMockAnalysis = null;

    // ── Mock-mode scores for "Provide an integrated communication platform for hospital staff,
    //    enabling real-time voice and data exchange between departments" ──
    // These are used as per-taxonomy independent scores (0–100 each), NOT a pie-chart that sums to 100.
    // Each value represents "how well does this taxonomy cover the requirement?" independently.
    private static final Map<String, Double> MOCK_ROOT_SCORES = Map.of(
            "CO", 90d,
            "CR", 70d,
            "CP", 55d,
            "IP", 30d,
            "BP", 25d,
            "CI", 15d,
            "UA", 10d,
            "BR",  0d
    );

    private static final Map<String, String> MOCK_ROOT_REASONS = Map.of(
            "CO", "Directly related to providing integrated communication channels and coordination services for hospital staff.",
            "CR", "Communications resources are needed to establish the integrated hospital communication platform.",
            "CP", "Capability packages enable the implementation of integrated communication services for clinical teams.",
            "IP", "Infrastructure products form the physical foundation for hospital communication services.",
            "BP", "Business processes govern the use of integrated communication and workflow management services.",
            "CI", "COI services may leverage integrated hospital communication channels.",
            "UA", "User applications provide interfaces for hospital staff communication.",
            "BR", "Business rules define policies for hospital communication service usage."
    );

    // ── Diagnostics tracking ──────────────────────────────────────────────────
    private final AtomicLong totalCalls       = new AtomicLong(0);
    private final AtomicLong successfulCalls  = new AtomicLong(0);
    private final AtomicLong failedCalls      = new AtomicLong(0);
    private volatile Instant lastCallTime     = null;
    private volatile boolean lastCallSuccess  = false;
    private volatile String  lastError        = null;

    public LlmService(LlmProviderConfig providerConfig,
                      LlmGatewayRegistry gatewayRegistry,
                      ObjectMapper objectMapper,
                      TaxonomyService taxonomyService,
                      PromptTemplateService promptTemplateService,
                      LocalEmbeddingService localEmbeddingService,
                      SavedAnalysisService savedAnalysisService) {
        this.providerConfig = providerConfig;
        this.gatewayRegistry = gatewayRegistry;
        this.objectMapper = objectMapper;
        this.taxonomyService = taxonomyService;
        this.promptTemplateService = promptTemplateService;
        this.localEmbeddingService = localEmbeddingService;
        this.savedAnalysisService = savedAnalysisService;
        this.responseParser = new LlmResponseParser(objectMapper);
    }

    // ── Provider delegation (public API) ─────────────────────────────────────

    /** Delegates to {@link LlmProviderConfig#setRequestProvider}. */
    public void setRequestProvider(LlmProvider provider) {
        providerConfig.setRequestProvider(provider);
    }

    /** Delegates to {@link LlmProviderConfig#clearRequestProvider}. */
    public void clearRequestProvider() {
        providerConfig.clearRequestProvider();
    }

    /** Compatibility accessor for built-in integrations, delegated to {@link LlmProviderConfig#getActiveProvider}. */
    public LlmProvider getActiveProvider() { return providerConfig.getActiveProvider(); }

    public void setRequestProviderId(ProviderId provider) { providerConfig.setRequestProviderId(provider); }

    /** A scenario replay is admitted only for a persisted analysis whose run explicitly binds it. */
    public void requireProviderAdmissible(String provider, boolean persistedRun) {
        if (persistedRun || provider == null || provider.isBlank()) return;
        if (providerConfig.isScenarioReplay(provider))
            throw new UnknownAnalysisProviderException(provider);
    }

    /** A durable job may execute only with its admitted artifact/configuration. */
    public LlmProviderConfig.RequestProviderScope withProviderBinding(String provider,
            com.taxonomy.extension.api.plugin.PluginInvocation binding) {
        String admitted = provider == null || provider.isBlank()
                ? providerConfig.isMockMode() ? "MOCK" : providerConfig.getActiveProviderId().value() : provider;
        return providerConfig.withRequestProvider(admitted, binding);
    }

    public ProviderId getActiveProviderId() {
        return providerConfig.getActiveProviderId();
    }

    /** Execution mode remains explicit when a MOCK request hides the worker's transport. */
    public boolean isMockMode() { return providerConfig != null && providerConfig.isMockMode(); }

    /** Mock mode supplies explicit synthetic JSON independently of the selected transport. */
    public boolean supportsGenerativeCompletion() {
        return (providerConfig != null && providerConfig.isMockMode())
                || !getActiveProviderId().equals(LlmProvider.LOCAL_ONNX.id());
    }

    /** Delegates to {@link LlmProviderConfig#getAvailabilityLevel}. */
    public com.taxonomy.dto.AiAvailabilityLevel getAvailabilityLevel() {
        return providerConfig.getAvailabilityLevel();
    }

    /** Delegates to {@link LlmProviderConfig#isAvailable}. */
    public boolean isAvailable() {
        return providerConfig.isAvailable();
    }

    /** Delegates to {@link LlmProviderConfig#getActiveProviderName}. */
    public String getActiveProviderName() {
        return providerConfig.getActiveProviderName();
    }

    /** Delegates to {@link LlmProviderConfig#getAvailableProviders}. */
    public List<String> getAvailableProviders() {
        return providerConfig.getAvailableProviders();
    }

    /** Status for the active provider; custom compatible servers are checked without generation. */
    public AiStatusResponse getAiStatus() {
        return getAiStatus(null);
    }

    /** An explicitly selected custom provider can differ from the server default. */
    public AiStatusResponse getAiStatus(String requestedProvider) {
        var level = getAvailabilityLevel();
        String provider = level != AiAvailabilityLevel.UNAVAILABLE ? getActiveProviderName() : null;
        List<String> availableProviders = getAvailableProviders();
        boolean customSelected = "CUSTOM_OPENAI".equals(requestedProvider) && !isMockMode();
        if (customSelected) {
            provider = "Custom OpenAI-compatible";
            level = availableProviders.contains("CUSTOM_OPENAI")
                    ? AiAvailabilityLevel.FULL : AiAvailabilityLevel.UNAVAILABLE;
        }
        String connectionStatus = "NOT_CHECKED";
        if (level == AiAvailabilityLevel.FULL && !isMockMode()
                && (customSelected || LlmProvider.CUSTOM_OPENAI.id().equals(getActiveProviderId()))) {
            String key = providerConfig.hasConfiguredApiKey(LlmProvider.CUSTOM_OPENAI)
                    ? providerConfig.getApiKey(LlmProvider.CUSTOM_OPENAI) : null;
            var result = customOpenAiConnectivity == null ? CustomOpenAiConnectivity.Result.UNKNOWN
                    : customOpenAiConnectivity.check(providerConfig.getOpenAiCompatibleUrl(LlmProvider.CUSTOM_OPENAI), key);
            connectionStatus = result.name();
            level = switch (result) {
                case REACHABLE -> AiAvailabilityLevel.FULL;
                case UNREACHABLE, AUTHENTICATION_FAILED -> AiAvailabilityLevel.UNAVAILABLE;
                case UNKNOWN -> AiAvailabilityLevel.UNKNOWN;
            };
        }
        return new AiStatusResponse(level, provider, availableProviders, connectionStatus);
    }

    // ── Mock-mode helpers ─────────────────────────────────────────────────────

    /**
     * Loads the mock {@link SavedAnalysis} from classpath, caching it after first load.
     * Falls back to the hardcoded score maps if the file cannot be read.
     */
    private SavedAnalysis loadMockAnalysis() {
        if (cachedMockAnalysis != null) { return cachedMockAnalysis; }
        try {
            cachedMockAnalysis = savedAnalysisService.loadFromClasspath(
                    "mock-scores/communication-demo.json");
            log.info("MOCK — loaded mock scores from classpath:mock-scores/communication-demo.json");
        } catch (Exception e) {
            AnalysisExecutionFailures.rethrow(e);
            log.warn("MOCK — failed to load mock scores from classpath, using hardcoded fallback: {}", e.getMessage());
        }
        return cachedMockAnalysis;
    }

    /**
     * Builds mock {@link ScoreParseResult} for the given nodes.
     *
     * <p>First tries to look up each node's score in the saved analysis JSON loaded from
     * {@code classpath:mock-scores/communication-demo.json}. This explicitly synthetic, bounded demo selects only the paths used by
     * {@link MockRelationReplies}; it is not a semantic evaluation of arbitrary input.
     *
     * <p>When <em>all</em> nodes are found in the JSON the pre-computed scores are returned
     * as-is, without any re-normalization.  Re-normalizing would distort the carefully computed
     * values: for example, a root node scored alone against {@code parentScore=100} would be
     * scaled up to 100, causing all roots to appear equally relevant and breaking the
     * parent&gt;=child constraint deeper in the tree.
     *
     * <p>If any node is missing from the JSON (rare, only for taxonomy nodes that were not
     * present when the JSON was generated), the fallback scores are capped at {@code parentScore}
     * and the whole batch is normalized so children sum to the parent budget.
     *
     * @param nodes       the nodes to score
     * @param parentScore the budget the child scores must sum to (used only in the fallback path)
     */
    private ScoreParseResult buildMockScores(List<TaxonomyNode> nodes, double parentScore) {
        return buildMockScores(nodes, parentScore, ScoreAssessmentKind.CHILD_BUDGET);
    }

    private ScoreParseResult buildMockScores(List<TaxonomyNode> nodes, double parentScore,
                                             ScoreAssessmentKind kind) {
        SavedAnalysis mockAnalysis = loadMockAnalysis();
        Map<String, Double> scores = new HashMap<>();
        Map<String, String> reasons = new HashMap<>();
        boolean allFromJson = true;
        for (TaxonomyNode node : nodes) {
            // Try to look up score from the saved analysis JSON
            if (mockAnalysis != null && mockAnalysis.getScores() != null
                    && mockAnalysis.getScores().containsKey(node.getCode())) {
                scores.put(node.getCode(), mockAnalysis.getScores().get(node.getCode()));
                String reason = (mockAnalysis.getReasons() != null)
                        ? mockAnalysis.getReasons().get(node.getCode()) : null;
                if (reason == null) {
                    String root = node.getTaxonomyRoot() != null ? node.getTaxonomyRoot() : node.getCode();
                    reason = MOCK_ROOT_REASONS.getOrDefault(root,
                            "Relevant to the integrated hospital communication services requirement.");
                }
                reasons.put(node.getCode(), reason);
            } else {
                allFromJson = false;
                // Fallback: use hardcoded root scores with deterministic variation,
                // capped at parentScore so individual scores never exceed the parent budget.
                String root = node.getTaxonomyRoot() != null ? node.getTaxonomyRoot() : node.getCode();
                double baseScore = MOCK_ROOT_SCORES.getOrDefault(root, 30d);
                // Add deterministic variation ±15 based on the node code
                int variation = Math.floorMod(node.getCode().hashCode(), 31) - 15;
                double score = Math.max(0, Math.min(parentScore, baseScore + variation));
                scores.put(node.getCode(), score);
                String reason = MOCK_ROOT_REASONS.getOrDefault(root,
                        "Relevant to the integrated hospital communication services requirement.");
                reasons.put(node.getCode(), reason);
            }
        }

        // When every score came from the pre-computed JSON the distribution is already correct:
        // The bounded demo supplies complete sibling sets, including explicit zeros.
        // Return the JSON values directly — re-normalizing would distort them.
        if (allFromJson || kind == ScoreAssessmentKind.ROOT_RELEVANCE) {
            recordSuccess();
            return new ScoreParseResult(scores, reasons, null);
        }

        // Fallback path (one or more nodes missing from JSON): normalize so the batch sums to
        // parentScore, and record a discrepancy if the raw sum already exceeds the budget.
        double rawSum = scores.values().stream().mapToDouble(Double::doubleValue).sum();

        TaxonomyDiscrepancy discrepancy = null;
        if (rawSum > parentScore) {
            String parentCode = responseParser.deriveParentCode(nodes);
            discrepancy = new TaxonomyDiscrepancy(parentCode, parentScore, rawSum);
            log.warn("Mock discrepancy detected: children of '{}' sum to {} but parent score is {}",
                    parentCode, rawSum, parentScore);
        }

        Map<String, Double> finalScores;
        if (rawSum == parentScore || rawSum == 0) {
            finalScores = scores;
        } else {
            finalScores = normalizeToParent(scores, parentScore);
        }

        recordSuccess();
        return new ScoreParseResult(finalScores, reasons, discrepancy);
    }

    /**
     * Analyses business text sequentially in the displayed catalogue order.
     * Each root is scored independently (0–100), then children distribute the root's score.
     * Handles rate-limit errors gracefully by returning partial results.
     *
     * @param businessText the business requirement text
     * @return an {@link AnalysisResult} with status SUCCESS, PARTIAL, or ERROR
     */
    public AnalysisResult analyzeWithBudget(String businessText) {
        return analyzeWithBudget(businessText, AnalysisScope.full());
    }

    public AnalysisResult analyzeWithBudget(String businessText, AnalysisScope requestedScope) {
        try (var reasons = withAnalysisReasonLength(null);
             var language = AnalysisLanguageContext.open(AnalysisLanguageContext.resolveCurrentRequest(null))) {
            return scoringInput(businessText)
                    .call(() -> analyzeWithFrozenReasonLength(businessText, requestedScope));
        }
    }

    private static ScopedValue.Carrier scoringInput(String source) {
        return com.taxonomy.analysis.assessment.AssessmentSourceSpans.bind(source, LocalEmbeddingService.analysisQuery(source));
    }

    private AnalysisResult analyzeWithFrozenReasonLength(String businessText, AnalysisScope requestedScope) {
        AnalysisScope scope = AnalysisScope.orDefault(requestedScope);
        List<TaxonomyNode> roots = selectedRoots(scope);
        List<TaxonomyNodeDto> plannedTree = AnalysisRunControl.active() || !scope.legacyFull()
                ? taxonomyService.getFullTree() : null;
        if (plannedTree != null) AnalysisRunControl.planNodes(scope.selectedTree(plannedTree));
        RootScoringRun run = new RootScoringRun();

        // Each root is one SubtaxonomyAnalysisTask of the operation's task graph. The
        // in-process transport executes them on this thread in catalogue order, so
        // provider selection, run control and call semantics remain those of one run.
        Map<String, TaxonomyNode> rootsByCode = new LinkedHashMap<>();
        roots.forEach(root -> rootsByCode.put(root.getCode(), root));
        List<TaxonomyShardRoot> shardRoots = roots.stream().map(root -> TaxonomyShardRoot.of(root.getCode())).toList();
        InProcessAnalysisOperation joined = InProcessAnalysisOperation.current()
                .filter(InProcessAnalysisOperation::canPlan)
                .filter(operation -> operation.context().requirement().matches(businessText))
                .orElse(null);
        try (InProcessAnalysisOperation ephemeral = joined != null ? null
                : InProcessAnalysisOperation.open(ephemeralOperation(businessText), null)) {
            InProcessAnalysisOperation operation = joined != null ? joined : ephemeral;
            operation.plan(shardRoots, scope.includesRelations());
            operation.runSubtaxonomyTasks(task -> {
                if (!task.envelope().requirement().matches(businessText)) {
                    throw new IllegalStateException("Task requirement reference does not match the analysed requirement");
                }
                TaxonomyNode root = rootsByCode.get(task.root().code());
                if (root == null) {
                    throw new IllegalStateException("Task root is not part of the selected catalogue roots");
                }
                return scoreRootTask(operation, task, businessText, root, run);
            });
        }

        List<TaxonomyNodeDto> rawTree;
        if (run.stop != null && scope.legacyFull()) {
            // Under pressure, reuse only admitted branches with evidence; never load another catalogue.
            rawTree = plannedTree == null ? List.of() : plannedTree.stream()
                    .filter(root -> run.allScores.containsKey(root.getCode())).toList();
        } else {
            rawTree = plannedTree == null ? taxonomyService.getFullTree() : plannedTree;
        }
        List<TaxonomyNodeDto> annotatedTree = new ArrayList<>();
        for (TaxonomyNodeDto rootDto : rawTree) {
            annotatedTree.add(taxonomyService.applyScores(rootDto, run.allScores));
        }

        AnalysisResult result = new AnalysisResult(run.allScores, annotatedTree);
        if (run.stop != null) {
            run.scoreContexts.keySet().retainAll(run.allScores.keySet());
            result.setScoreSemanticsContext(run.scoreContexts);
        }
        result.setAnalysisScope(scope);
        result.setAnalysisReasonLength(AnalysisReasonContext.current());
        result.setAnalysisLanguage(AnalysisLanguageContext.current());
        result.setReasons(run.allReasons);
        result.setNodeAssessments(run.nodeAssessments);
        result.setProvider(getActiveProviderName());
        result.setDiscrepancies(run.allDiscrepancies);
        result.setProductCoverageGaps(run.productCoverageGaps);
        result.setSiblingAssessmentReviews(run.siblingReviews);
        result.setWarnings(run.warnings);

        if (run.stop != null) {
            result.setStatus("PARTIAL");
            result.setErrorMessage(run.stop.getMessage());
        } else if (run.rateLimitHit) {
            String msg = "Rate limit reached after processing: " +
                    String.join(", ", run.completedRoots) + ". Skipped: " +
                    String.join(", ", run.skippedRoots) + ".";
            result.setStatus("PARTIAL");
            result.setErrorMessage(msg);
            result.getWarnings().add(0, msg);
        } else if (!run.warnings.isEmpty()) {
            result.setStatus("PARTIAL");
        } else {
            result.setStatus("SUCCESS");
        }

        List<TaxonomyNodeDto> coverageTree = plannedTree == null ? rawTree : plannedTree;
        if (!coverageTree.isEmpty() || !scope.legacyFull() || !run.failedAssessments.isEmpty()) {
            result.setAnalysisCoverage(AnalysisCoverage.deriveWithDiagnostics(scope.selectedTree(coverageTree), run.allScores,
                    result.getScores(), run.failedAssessments, run.stop == null ? null : "INTERRUPTED:" + run.stop.reason().name()));
        }
        return result;
    }

    /** Retains frozen context for candidate review without evaluating numeric scores. */
    public AnalysisResult unscoredCandidateBase(AnalysisScope scope) {
        if (com.taxonomy.catalog.snapshot.FrozenCatalogueContext.current() == null)
            throw new IllegalStateException("Candidate review requires a frozen catalogue");
        var tree = scope.selectedTree(taxonomyService.getFullTree());
        var result = new AnalysisResult(Map.of(), tree);
        result.setProvider(getActiveProviderName());
        result.setAnalysisScope(scope);
        result.setAnalysisCoverage(AnalysisCoverage.derive(tree, Map.of(), Map.of(), Map.of()));
        result.setStatus("SUCCESS");
        return result;
    }

    /** Mutable, thread-confined accumulation of one operation's root task results. */
    private static final class RootScoringRun {
        final Map<String, Double> allScores = new HashMap<>();
        final Map<String, AnalysisScoreSemantics.NodeContext> scoreContexts = new LinkedHashMap<>();
        final Map<String, List<RequirementNodeAssessment>> nodeAssessments = new LinkedHashMap<>();
        final Map<String, String> allReasons = new LinkedHashMap<>();
        final Map<String, AnalysisCoverage.Diagnostic> failedAssessments = new LinkedHashMap<>();
        final List<SiblingAssessmentReview> siblingReviews = new ArrayList<>();
        final List<TaxonomyDiscrepancy> allDiscrepancies = new ArrayList<>();
        final List<ProductCoverageGap> productCoverageGaps = new ArrayList<>();
        final List<String> warnings = new ArrayList<>();
        final List<String> completedRoots = new ArrayList<>();
        final List<String> skippedRoots = new ArrayList<>();
        boolean rateLimitHit;
        AnalysisStoppedException stop;
    }

    /**
     * Process-local operation identity for callers that score without a coordinating
     * use case. It reads the shared compatibility scope and is never persisted.
     */
    private static AnalysisOperationContext ephemeralOperation(String businessText) {
        String runId = AnalysisRunControl.currentOperationId();
        String operationId = runId != null ? runId : UUID.randomUUID().toString();
        var shared = com.taxonomy.workspace.service.WorkspaceContext.SHARED;
        return new AnalysisOperationContext(operationId,
                new AnalysisSourceAuthority(shared.repositoryId(), shared.workspaceId(), shared.currentBranch(), null),
                RequirementReference.adHoc(businessText), operationId);
    }

    /** Executes one {@link SubtaxonomyAnalysisTask}: root relevance followed by hierarchical descent. */
    private SubtaxonomyAnalysisCompleted scoreRootTask(InProcessAnalysisOperation operation,
                                                       SubtaxonomyAnalysisTask task, String businessText,
                                                       TaxonomyNode root, RootScoringRun run) {
        var messages = operation.messages();
        if (run.rateLimitHit) {
            run.skippedRoots.add(root.getName());
            return messages.completed(task, AnalysisTaskOutcome.SKIPPED, null, 0, null);
        }
        int scoresBefore = run.allScores.size();
        try {
            // Capture scalar context before the provider can return a cooperative stop.
            captureScoreContexts(List.of(root), run.scoreContexts);
            // Score root independently (0-100) to gauge branch relevance
            LlmCallDetail rootDetail = callLlmPropagatingDetailed(
                    businessText, List.of(root), 100, ScoreAssessmentKind.ROOT_RELEVANCE);
            Map<String, Double> rootScore = rootDetail.getScores();
            run.allScores.putAll(rootScore);
            run.nodeAssessments.putAll(rootDetail.getNodeAssessments());
            if (rootDetail.getReasons() != null) {
                run.allReasons.putAll(rootDetail.getReasons());
            }
            if (rootDetail.getDiscrepancy() != null) {
                run.allDiscrepancies.add(rootDetail.getDiscrepancy());
            }
            int warningsBefore = run.warnings.size();
            addAnalysisWarning(run.warnings, root.getCode(), rootDetail);
            recordUnassessed(List.of(root), rootDetail, run.failedAssessments);
            double score = rootScore.getOrDefault(root.getCode(), 0d);

            if (score > 0) {
                // Score Level-1 children distributing the root's score
                List<TaxonomyNode> level1Children = taxonomyService.getChildrenOf(root.getCode());
                if (!level1Children.isEmpty()) {
                    analyzeNodesPropagating(
                            businessText, level1Children, run.allScores, run.allReasons, run.nodeAssessments,
                            run.allDiscrepancies, run.productCoverageGaps, run.siblingReviews, run.warnings, score,
                            run.scoreContexts, run.failedAssessments, null);
                }
            }

            run.completedRoots.add(root.getName());
            return messages.completed(task,
                    run.warnings.size() > warningsBefore ? AnalysisTaskOutcome.PARTIAL : AnalysisTaskOutcome.COMPLETED,
                    boundedScore(rootScore.get(root.getCode())), Math.max(0, run.allScores.size() - scoresBefore), null);

        } catch (AnalysisStoppedException stopped) {
            run.allScores.putAll(stopped.partialScores());
            run.allReasons.putAll(stopped.partialReasons());
            run.nodeAssessments.putAll(stopped.partialNodeAssessments());
            run.siblingReviews.addAll(stopped.partialSiblingReviews());
            run.allDiscrepancies.addAll(stopped.partialDiscrepancies());
            retainRootClarification(stopped.completedCallEvidence(), run.failedAssessments);
            run.warnings.add(stopped.getMessage());
            run.stop = stopped;
            return messages.completed(task, AnalysisTaskOutcome.STOPPED, null,
                    Math.max(0, run.allScores.size() - scoresBefore), stopped.reason().name());
        } catch (LlmRateLimitException e) {
            run.rateLimitHit = true;
            run.skippedRoots.add(root.getName());
            log.warn("Rate limit hit while processing '{}': {}", root.getName(), e.getMessage());
            return messages.completed(task, AnalysisTaskOutcome.SKIPPED, null,
                    Math.max(0, run.allScores.size() - scoresBefore), null);
        } catch (Exception e) {
            AnalysisExecutionFailures.rethrow(e);
            log.error("Error processing root '{}': {}", root.getName(), e.getMessage(), e);
            run.warnings.add("Error processing " + root.getName() + ": " + e.getMessage());
            run.completedRoots.add(root.getName());
            return messages.completed(task, AnalysisTaskOutcome.FAILED, null,
                    Math.max(0, run.allScores.size() - scoresBefore), null);
        }
    }

    private void recordUnassessed(List<TaxonomyNode> nodes, LlmCallDetail detail,
                                         Map<String, AnalysisCoverage.Diagnostic> failures) {
        if (failures == null || !hasError(detail)) return;
        if (retainRootClarification(detail, failures)) return;
        String reason = "FAILED:" + detail.getError();
        if (reason.length() > 4096) reason = reason.substring(0, 4096);
        for (TaxonomyNode node : nodes) {
            if (!detail.getScores().containsKey(node.getCode()))
                failures.put(node.getCode(), new AnalysisCoverage.Diagnostic(reason));
        }
    }

    private static boolean retainRootClarification(LlmCallDetail detail, Map<String, AnalysisCoverage.Diagnostic> open) {
        if (detail == null || open == null || !RootAssessmentEvidence.isClarification(detail)) return false;
        detail.getRootAssessments().forEach((code, assessment) -> open.put(code, assessment.coverageDiagnostic()));
        return true;
    }

    private static Double boundedScore(Double score) {
        return score == null ? null : Math.max(0, Math.min(100, score));
    }

    private List<TaxonomyNode> selectedRoots(AnalysisScope scope) {
        List<TaxonomyNode> roots = taxonomyService.getRootNodes();
        scope.validateRoots(roots.stream().map(TaxonomyNode::getCode).collect(java.util.stream.Collectors.toSet()));
        return roots.stream().filter(root -> scope.selects(root.getCode())).toList();
    }

    private void analyzeNodesPropagating(String businessText,
                                          List<TaxonomyNode> nodes,
                                          Map<String, Double> allScores,
                                          Map<String, String> allReasons,
                                          Map<String, List<RequirementNodeAssessment>> nodeAssessments,
                                          List<TaxonomyDiscrepancy> allDiscrepancies,
                                          List<ProductCoverageGap> productCoverageGaps,
                                          List<SiblingAssessmentReview> siblingReviews, List<String> warnings,
                                          double parentScore,
                                          Map<String, AnalysisScoreSemantics.NodeContext> scoreContexts,
                                          Map<String, AnalysisCoverage.Diagnostic> failedAssessments,
                                          AnalysisEventCallback callback) {
        if (nodes == null || nodes.isEmpty()) return;
        if (scoreContexts != null) captureScoreContexts(nodes, scoreContexts);

        SiblingBatchResult batch;
        ProductBatchFailure pendingFailure = null;
        try {
            batch = scoreSiblingBatch(businessText, nodes, parentScore);
        } catch (ProductBatchFailure failure) {
            pendingFailure = failure;
            batch = new SiblingBatchResult(failure.detail, false);
        }
        LlmCallDetail detail = batch.detail();
        Map<String, Double> scores = detail.getScores();
        allScores.putAll(scores);
        nodeAssessments.putAll(detail.getNodeAssessments());
        siblingReviews.addAll(detail.getSiblingAssessmentReviews());
        for (var review : detail.getSiblingAssessmentReviews())
            warnings.add(review.message(AnalysisLanguageContext.current() == AnalysisLanguage.GERMAN));
        if (detail.getReasons() != null) {
            allReasons.putAll(detail.getReasons());
        }
        if (detail.getDiscrepancy() != null) {
            allDiscrepancies.add(detail.getDiscrepancy());
        }
        addAnalysisWarning(warnings, siblingScope(nodes), detail);
        recordUnassessed(nodes, detail, failedAssessments);
        if (callback != null) callback.onScores(scores, detail.getReasons(),
                "Evaluated " + nodes.size() + " node(s)", detail);
        if (pendingFailure != null) throw pendingFailure.failure;

        List<TaxonomyNode> productNodes = nodes.stream().filter(this::isProduct).toList();
        if (!productNodes.isEmpty() && minimumProductScore() > 0 && batch.productEvaluationComplete()
                && productNodes.stream().noneMatch(
                        node -> scores.getOrDefault(node.getCode(), 0d) > 0)) {
            addProductCoverageGap(productCoverageGaps, productNodes, parentScore, detail.getAssessedProductScores());
        }

        for (Map.Entry<String, Double> entry : scores.entrySet()) {
            if (entry.getValue() > 0 && !isProductCode(entry.getKey())) {
                List<TaxonomyNode> children = taxonomyService.getChildrenOf(entry.getKey());
                if (!children.isEmpty()) {
                    if (callback != null) callback.onExpanding(entry.getKey(),
                            children.stream().map(TaxonomyNode::getCode).toList());
                    analyzeNodesPropagating(
                            businessText, children, allScores, allReasons, nodeAssessments,
                            allDiscrepancies, productCoverageGaps, siblingReviews, warnings, entry.getValue(), scoreContexts, failedAssessments, callback);
                }
            }
        }
    }

    /**
     * Processes root nodes one at a time, firing {@link AnalysisEventCallback} events so callers
     * can forward results incrementally (e.g. via Server-Sent Events).
     *
     * <p>Each root is scored independently (0–100) to determine how relevant that taxonomy
     * branch is to the business requirement. Children then distribute the root's score.
     *
     * @param businessText the text to analyse
     * @param callback     receives phase, scores, expanding, complete and error events
     */
    public void analyzeStreaming(String businessText, AnalysisEventCallback callback) {
        analyzeStreaming(businessText, AnalysisScope.full(), callback);
    }

    public void analyzeStreaming(String businessText, AnalysisScope requestedScope, AnalysisEventCallback callback) {
        try (var reasons = withAnalysisReasonLength(null);
             var language = AnalysisLanguageContext.open(AnalysisLanguageContext.resolveCurrentRequest(null))) {
            scoringInput(businessText)
                    .run(() -> analyzeStreamingWithFrozenReasonLength(businessText, requestedScope, callback));
        }
    }

    private void analyzeStreamingWithFrozenReasonLength(String businessText, AnalysisScope requestedScope, AnalysisEventCallback callback) {
        AnalysisScope scope = AnalysisScope.orDefault(requestedScope);
        List<TaxonomyNode> roots = selectedRoots(scope);
        List<TaxonomyNodeDto> plannedTree = scope.selectedTree(taxonomyService.getFullTree());
        if (AnalysisRunControl.active()) AnalysisRunControl.planNodes(plannedTree);
        Map<String, Double> allScores = new HashMap<>();
        Map<String, String> allReasons = new LinkedHashMap<>();
        Map<String, List<RequirementNodeAssessment>> nodeAssessments = new LinkedHashMap<>();
        List<TaxonomyDiscrepancy> allDiscrepancies = new ArrayList<>();
        List<ProductCoverageGap> productCoverageGaps = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        List<SiblingAssessmentReview> siblingReviews = new ArrayList<>();
        Map<String, AnalysisCoverage.Diagnostic> openAssessments = new LinkedHashMap<>();
        try {
            for (int i = 0; i < roots.size(); i++) {
                TaxonomyNode root = roots.get(i);
                int progress = (i * 100) / roots.size();
                callback.onPhase(
                        "Evaluating " + root.getName() + " (" + (i + 1) + "/" + roots.size() + ")…",
                        progress);

                // Score root independently (0-100) to gauge branch relevance
                LlmCallDetail rootDetail = callLlmPropagatingDetailed(businessText, List.of(root), 100,
                        ScoreAssessmentKind.ROOT_RELEVANCE);
                double rootScore = rootDetail.getScores().getOrDefault(root.getCode(), 0d);
                allScores.putAll(rootDetail.getScores());
                nodeAssessments.putAll(rootDetail.getNodeAssessments());
                if (rootDetail.getReasons() != null) allReasons.putAll(rootDetail.getReasons());
                if (rootDetail.getDiscrepancy() != null) {
                    allDiscrepancies.add(rootDetail.getDiscrepancy());
                }
                addAnalysisWarning(warnings, root.getCode(), rootDetail);
                recordUnassessed(List.of(root), rootDetail, openAssessments);
                callback.onScores(rootDetail.getScores(), rootDetail.getReasons(),
                        hasError(rootDetail) ? "Incomplete assessment for " + root.getName()
                                : root.getName() + " scored " + rootScore + "/100", rootDetail);

                if (rootScore > 0) {
                    // Score Level-1 children distributing the root's score
                    List<TaxonomyNode> level1Children = taxonomyService.getChildrenOf(root.getCode());
                    if (!level1Children.isEmpty()) {
                        callback.onExpanding(root.getCode(),
                                level1Children.stream().map(TaxonomyNode::getCode).toList());
                        analyzeNodesPropagating(businessText, level1Children, allScores, allReasons, nodeAssessments,
                                allDiscrepancies, productCoverageGaps, siblingReviews, warnings, rootScore, null, openAssessments, callback);
                    }
                }
            }

            callback.onSiblingAssessmentReviews(siblingReviews.stream().distinct().toList());
            callback.onComplete(warnings.isEmpty() ? "SUCCESS" : "PARTIAL", allScores, allReasons,
                    warnings, allDiscrepancies, productCoverageGaps,
                    streamingCoverage(scope, plannedTree, allScores, openAssessments, null), nodeAssessments);
        } catch (AnalysisStoppedException stopped) {
            allScores.putAll(stopped.partialScores());
            allReasons.putAll(stopped.partialReasons());
            nodeAssessments.putAll(stopped.partialNodeAssessments());
            allDiscrepancies.addAll(stopped.partialDiscrepancies());
            siblingReviews.addAll(stopped.partialSiblingReviews());
            retainRootClarification(stopped.completedCallEvidence(), openAssessments);
            warnings.add(stopped.getMessage());
            callback.onSiblingAssessmentReviews(siblingReviews.stream().distinct().toList());
            callback.onError("PARTIAL", stopped.getMessage(),
                    allScores, allReasons, warnings, allDiscrepancies, productCoverageGaps,
                    streamingCoverage(scope, plannedTree, allScores, openAssessments, "INTERRUPTED:" + stopped.reason().name()),
                    nodeAssessments);
        } catch (Exception e) {
            AnalysisExecutionFailures.rethrow(e);
            log.error("Streaming analysis failed", e);
            callback.onSiblingAssessmentReviews(siblingReviews.stream().distinct().toList());
            callback.onError("PARTIAL", "Analysis failed: " + e.getMessage(),
                    allScores, allReasons, warnings, allDiscrepancies, productCoverageGaps,
                    streamingCoverage(scope, plannedTree, allScores, openAssessments, "INTERRUPTED:FAILURE"), nodeAssessments);
        }
    }

    private AnalysisCoverage streamingCoverage(AnalysisScope scope, List<TaxonomyNodeDto> tree, Map<String, Double> scores,
                                               Map<String, AnalysisCoverage.Diagnostic> open, String interruption) {
        if (tree.isEmpty() && scope.legacyFull() && open.isEmpty() && interruption == null) return null;
        var evidence = new AnalysisResult(scores, tree);
        return AnalysisCoverage.deriveWithDiagnostics(tree, evidence.getRawScores(), evidence.getScores(), open, interruption);
    }

    /**
     * Evaluates a single batch of nodes against the business text.
     * Category batches make one provider call; concrete-product batches may make multiple
     * bounded calls. The method does not recurse into children.
     * Used by interactive mode. Delegates to {@link #analyzeSingleBatchDetailed}.
     */
    public Map<String, Double> analyzeSingleBatch(String businessText, List<TaxonomyNode> nodes, double parentScore) {
        return analyzeSingleBatchDetailed(businessText, nodes, parentScore).getScores();
    }

    /**
     * Like {@link #analyzeSingleBatch} but also returns the prompt, raw LLM response,
     * provider name, and call duration. Used by the interactive-mode API endpoint so
     * the frontend can display the LLM communication log.
     */
    public LlmCallDetail analyzeSingleBatchDetailed(
            String businessText, List<TaxonomyNode> nodes, double parentScore) {
        try (var reasons = withAnalysisReasonLength(null);
             var language = AnalysisLanguageContext.open(AnalysisLanguageContext.resolveCurrentRequest(null))) {
            return scoringInput(businessText).call(() -> scoreSiblingBatchDetailed(businessText, nodes, parentScore));
        } catch (ProductBatchFailure failure) {
            return failure.detail;
        } catch (LlmTimeoutException e) {
            log.warn("LLM API call timed out: {}", e.getMessage());
            LlmCallDetail detail = new LlmCallDetail();
            detail.setScores(Map.of());
            detail.setProvider(getActiveProviderName());
            detail.setPrompt("");
            detail.setRawResponse("");
            detail.setDurationMs(0);
            String errorMsg = e.getMessage();
            detail.setError(errorMsg);
            recordFailure(errorMsg);
            return detail;
        } catch (AnalysisStoppedException stopped) {
            throw stopped;
        } catch (Exception e) {
            AnalysisExecutionFailures.rethrow(e);
            log.error("Error in detailed LLM call", e);
            LlmCallDetail detail = new LlmCallDetail();
            detail.setScores(Map.of());
            detail.setProvider(getActiveProviderName());
            detail.setPrompt("");
            detail.setRawResponse("");
            detail.setDurationMs(0);
            String errorMsg = "LLM call failed: " + e.getMessage();
            detail.setError(errorMsg);
            recordFailure(errorMsg);
            return detail;
        }
    }

    /**
     * Scores a sibling set while keeping hierarchical categories and concrete products
     * semantically separate. Categories consume the parent budget; concrete products are scored
     * independently in deterministic bounded batches.
     */
    private record SiblingBatchResult(
            LlmCallDetail detail,
            boolean productEvaluationComplete) {
    }

    private LlmCallDetail scoreSiblingBatchDetailed(
            String businessText, List<TaxonomyNode> nodes, double parentScore) {
        return scoreSiblingBatch(businessText, nodes, parentScore).detail();
    }

    private SiblingBatchResult scoreSiblingBatch(
            String businessText, List<TaxonomyNode> nodes, double parentScore) {
        if (nodes == null || nodes.isEmpty()) {
            LlmCallDetail empty = new LlmCallDetail();
            empty.setProvider(getActiveProviderName());
            empty.setScores(Map.of());
            empty.setReasons(Map.of());
            empty.setPrompt("");
            empty.setRawResponse("");
            return new SiblingBatchResult(empty, true);
        }

        // Validate the offered set before splitting/sorting or spending a provider call.
        ChildAssessmentContract.validateCandidates(nodes.stream().map(TaxonomyNode::getCode).toList());

        List<TaxonomyNode> categories = nodes.stream()
                .filter(node -> !isProduct(node))
                .sorted(Comparator.comparing(TaxonomyNode::getCode))
                .toList();
        List<TaxonomyNode> products = nodes.stream()
                .filter(this::isProduct)
                .sorted(Comparator.comparing(TaxonomyNode::getCode))
                .toList();

        if (products.isEmpty()) {
            return new SiblingBatchResult(
                    callLlmPropagatingDetailed(businessText, categories, parentScore),
                    true);
        }
        if (categories.isEmpty()) {
            LlmCallDetail productDetail = callProductBatchesDetailed(businessText, products);
            return new SiblingBatchResult(productDetail, !hasError(productDetail));
        }

        LlmCallDetail categoryDetail =
                callLlmPropagatingDetailed(businessText, categories, parentScore);
        LlmCallDetail productDetail;
        try {
            productDetail = callProductBatchesDetailed(businessText, products);
        } catch (AnalysisStoppedException stopped) {
            throw stopped.withPartial(categoryDetail);
        } catch (ProductBatchFailure failure) {
            throw new ProductBatchFailure(failure.failure, mergeDetails(List.of(categoryDetail, failure.detail)));
        }
        return new SiblingBatchResult(
                mergeDetails(List.of(categoryDetail, productDetail)),
                !hasError(productDetail));
    }

    private LlmCallDetail callProductBatchesDetailed(String businessText,
                                                      List<TaxonomyNode> products) {
        List<TaxonomyNode> ordered = products.stream()
                .sorted(Comparator.comparing(TaxonomyNode::getCode,
                        Comparator.nullsLast(String::compareTo)))
                .toList();
        int batchSize = Math.max(1, Math.min(10, productBatchSize));
        LlmDetailAccumulator accumulator = new LlmDetailAccumulator();
        for (int from = 0; from < ordered.size(); from += batchSize) {
            List<TaxonomyNode> batch = ordered.subList(from, Math.min(from + batchSize, ordered.size()));
            try {
                accumulator.add(callProductBatchDetailed(businessText, batch));
            } catch (AnalysisStoppedException stopped) {
                throw stopped.withPartial(accumulator.result());
            } catch (RuntimeException failure) {
                AnalysisExecutionFailures.rethrow(failure);
                LlmCallDetail diagnostic = new LlmCallDetail();
                diagnostic.setProvider(getActiveProviderName());
                diagnostic.setScores(Map.of());
                diagnostic.setReasons(Map.of());
                diagnostic.setError("Product evaluation failed: " + failure.getMessage());
                accumulator.add(diagnostic);
                recordFailure(diagnostic.getError());
                throw new ProductBatchFailure(failure, accumulator.result());
            }
        }
        LlmCallDetail result = accumulator.result();
        if (result.getProvider() == null) result.setProvider(getActiveProviderName());
        return result;
    }

    /** Retains accepted evidence while preserving the original stop policy at the traversal boundary. */
    private static final class ProductBatchFailure extends RuntimeException {
        final RuntimeException failure;
        final LlmCallDetail detail;
        ProductBatchFailure(RuntimeException failure, LlmCallDetail detail) {
            super(failure.getMessage(), failure);
            this.failure = failure;
            this.detail = detail;
        }
    }

    /** Semantic input identity deliberately excludes credentials and transport-only retry settings. */
    public String recoveryPolicyFingerprint(String requestedProvider) {
        try (var reasons = withAnalysisReasonLength(null)) {
            String fingerprint = com.taxonomy.analysis.recovery.AnalysisCheckpointSession.digest(
                    recoveryProviderPolicyFingerprint(requestedProvider), PromptTemplateService.childAllocationContract(100),
                    PromptTemplateService.functionalScopeContract(),
                    PromptTemplateService.rootRelevanceContract(),
                    PromptTemplateService.nodeAssessmentContract(),
                    RootPassageReview.INSTRUCTIONS,
                    TaxonomyService.ROOT_ASSESSMENT_CONTEXT_POLICY,
                    AnalysisReasonContext.POLICY,
                    AnalysisReasonContext.current().value());
            return AnalysisLanguageContext.current() == null ? fingerprint
                    : com.taxonomy.analysis.recovery.AnalysisCheckpointSession.digest(fingerprint,
                            AnalysisLanguageContext.POLICY, AnalysisLanguageContext.current().value());
        }
    }

    private String recoveryProviderPolicyFingerprint(String requestedProvider) {
        ProviderId provider;
        if (requestedProvider == null || requestedProvider.isBlank() || "MOCK".equalsIgnoreCase(requestedProvider)) {
            provider = getActiveProviderId();
        } else {
            try {
                provider = providerConfig.requireRegisteredProvider(requestedProvider);
            } catch (IllegalArgumentException invalidProvider) {
                throw new com.taxonomy.analysis.usecase.UnknownAnalysisProviderException(requestedProvider);
            }
        }
        if (providerConfig.isScenarioReplay(provider)) {
            // Replay identity is the exact authored reply content, never a live provider configuration.
            var replay = providerConfig.requireScenarioReplay(provider);
            return com.taxonomy.analysis.recovery.AnalysisCheckpointSession.digest(com.taxonomy.dto.AnalysisPercentages.POLICY, provider.value(), "SCENARIO_REPLAY",
                    replay.contentIdentity(), replay.model(), Integer.toString(productBatchSize),
                    Integer.toString(minimumProductScore()), scoringTemplates());
        }
        String endpoint = provider.equals(LlmProvider.GEMINI.id()) ? providerConfig.getGeminiUrl()
                : provider.equals(LlmProvider.LOCAL_ONNX.id()) ? "LOCAL_ONNX" : providerConfig.getOpenAiCompatibleUrl(provider);
        String model = provider.equals(LlmProvider.GEMINI.id()) || provider.equals(LlmProvider.LOCAL_ONNX.id()) ? endpoint
                : providerConfig.getOpenAiCompatibleModel(provider);
        String fingerprint = com.taxonomy.analysis.recovery.AnalysisCheckpointSession.digest(com.taxonomy.dto.AnalysisPercentages.POLICY, provider.value(), endpoint, model,
                Boolean.toString(providerConfig.isMockMode()), Integer.toString(productBatchSize),
                Integer.toString(minimumProductScore()), scoringTemplates());
        String tokenContract = providerConfig.isMockMode() ? null : providerConfig.tokenContractRevision(provider);
        if (tokenContract != null) fingerprint = com.taxonomy.analysis.recovery.AnalysisCheckpointSession.digest(fingerprint, tokenContract);
        String completionConfiguration = providerConfig.isMockMode() ? null : providerConfig.completionConfigurationRevision(provider);
        if (completionConfiguration != null) fingerprint = com.taxonomy.analysis.recovery.AnalysisCheckpointSession.digest(fingerprint, completionConfiguration);
        // Numeric-policy changes invalidate old answer reuse; external transports
        // must never reuse checkpoints produced by another artifact or configuration.
        if (LlmProvider.builtin(provider).isEmpty()) {
            var binding = providerConfig.captureProviderBinding(provider.value());
            var plugin = binding.plugin();
            return com.taxonomy.analysis.recovery.AnalysisCheckpointSession.digest(fingerprint,
                    plugin.id(), plugin.version(), plugin.artifactSha256(), binding.configurationRevision());
        }
        return fingerprint;
    }

    private String scoringTemplates() {
        return promptTemplateService.analysisFingerprintTemplates(false).entrySet().stream()
                .map(entry -> entry.getKey() + ":" + entry.getValue())
                .collect(java.util.stream.Collectors.joining("\n"));
    }

    private String productQuestionPrompt(String text, List<TaxonomyNode> nodes) {
        return promptTemplateService.renderProductPrompt(text, buildNodeListWithContext(nodes),
                String.join(", ", nodes.stream().map(TaxonomyNode::getCode).toList()), minimumProductScore());
    }
    private String categoryQuestionPrompt(String text, List<TaxonomyNode> nodes, double parentScore) {
        return promptTemplateService.renderPrompt(nodes.isEmpty() ? "default" : nodes.get(0).getTaxonomyRoot(),
                text, buildNodeListWithContext(nodes), parentScore,
                String.join(", ", nodes.stream().map(TaxonomyNode::getCode).toList()));
    }

    private String assessmentPrompt(String text, List<TaxonomyNode> nodes, double parentScore,
                                    ScoreAssessmentKind kind) {
        return kind == ScoreAssessmentKind.ROOT_RELEVANCE
                ? promptTemplateService.renderRootPrompt(nodes.getFirst().getCode(), text, buildNodeListWithContext(nodes))
                : categoryQuestionPrompt(text, nodes, parentScore);
    }

    private LlmCallDetail callProductBatchDetailed(String businessText, List<TaxonomyNode> products) {
        if (!com.taxonomy.analysis.recovery.AnalysisCheckpointSession.active())
            return AnalysisRunControl.call(getActiveProviderName(), siblingScope(products),
                    () -> performProductBatchDetailed(businessText, products, null));
        String prompt = productQuestionPrompt(businessText, products);
        return AnalysisRunControl.assessment(com.taxonomy.analysis.recovery.AnalysisCheckpointSession.evaluate(
                "PRODUCT", getActiveProviderName(), products.stream().map(TaxonomyNode::getCode).toList(), prompt,
                () -> AnalysisRunControl.call(getActiveProviderName(), siblingScope(products),
                        () -> performProductBatchDetailed(businessText, products, prompt))));
    }

    private LlmCallDetail callLlmPropagatingDetailed(String businessText, List<TaxonomyNode> nodes, double parentScore) {
        return callLlmPropagatingDetailed(businessText, nodes, parentScore, ScoreAssessmentKind.CHILD_BUDGET);
    }

    private LlmCallDetail callLlmPropagatingDetailed(String businessText, List<TaxonomyNode> nodes,
                                                      double parentScore, ScoreAssessmentKind kind) {
        if (kind == ScoreAssessmentKind.ROOT_RELEVANCE && !providerConfig.isMockMode()
                && !providerConfig.isScenarioReplay(getActiveProviderId()) && !getActiveProviderId().equals(LlmProvider.LOCAL_ONNX.id())) {
            return assessLiveRoot(businessText, nodes);
        }
        if (!com.taxonomy.analysis.recovery.AnalysisCheckpointSession.active())
            return AnalysisRunControl.call(getActiveProviderName(), siblingScope(nodes),
                    () -> performLlmPropagatingDetailed(businessText, nodes, parentScore, null, kind));
        String prompt = assessmentPrompt(businessText, nodes, parentScore, kind);
        return AnalysisRunControl.assessment(com.taxonomy.analysis.recovery.AnalysisCheckpointSession.evaluate(
                kind == ScoreAssessmentKind.ROOT_RELEVANCE ? "ROOT_RELEVANCE" : "CATEGORY",
                getActiveProviderName(), nodes.stream().map(TaxonomyNode::getCode).toList(), prompt,
                () -> AnalysisRunControl.call(getActiveProviderName(), siblingScope(nodes),
                        () -> performLlmPropagatingDetailed(businessText, nodes, parentScore, prompt, kind))));
    }

    private record InitialRootAssessment(LlmCallDetail detail, RootPassageReview review) { }

    private LlmCallDetail assessLiveRoot(String source, List<TaxonomyNode> nodes) {
        var root = nodes.getFirst();
        String providerName = getActiveProviderName();
        String catalogue = buildNodeListWithContext(nodes);
        String prompt = promptTemplateService.renderRootPrompt(root.getCode(), source, catalogue);
        boolean recordedRoot = isReplayActive() && recordReplayService.hasRecording(prompt);
        var result = AnalysisCheckpointSession.evaluateRoot(providerName, List.of(root.getCode()), prompt, checkpoint -> {
            var saved = checkpoint.initialResponse();
            var initial = saved != null ? initialRoot(root.getCode(), source, saved, catalogue, recordedRoot)
                    : AnalysisRunControl.call(providerName, root.getCode(), () -> {
                        var detail = performLlmPropagatingDetailed(source, nodes, 100, prompt, ScoreAssessmentKind.ROOT_RELEVANCE);
                        var reading = initialRoot(root.getCode(), source, detail, catalogue, recordedRoot);
                        if (reading.review() != null) checkpoint.retainInitial(detail);
                        return reading;
                    }, reading -> reading.review() == null ? reading.detail() : pendingRootReview(reading.detail()));
            if (initial.review() == null) return initial.detail();
            return AnalysisRunControl.call(providerName, root.getCode(),
                    () -> reviewRootPassages(initial, catalogue, root.getNameEn(), getActiveProviderId()));
        });
        return AnalysisRunControl.assessment(result);
    }

    private InitialRootAssessment initialRoot(String code, String source, LlmCallDetail detail, String catalogue, boolean recordedRoot) {
        var review = hasError(detail) ? null : RootPassageReview.forExclusion(code, source,
                detail.getRootAssessments().get(code), detail.getNodeAssessments().get(code));
        // Preserve historical single-call recordings. A recorded paired assessment replays both wire responses.
        if (review != null && recordedRoot && !recordReplayService.hasRecording(review.prompt(catalogue, objectMapper)))
            review = null;
        return new InitialRootAssessment(detail, review);
    }

    /** A provisional exclusion may be audited, but cannot count as a scored root on interruption. */
    private static LlmCallDetail pendingRootReview(LlmCallDetail primary) {
        var detail = AnalysisCheckpointSession.copy(primary);
        detail.setScores(Map.of());
        detail.setReasons(Map.of());
        detail.setRootAssessments(Map.of());
        return detail;
    }

    private LlmCallDetail reviewRootPassages(InitialRootAssessment initial, String catalogue, String domainName, ProviderId provider) {
        var review = initial.review();
        var primary = initial.detail();
        var result = pendingRootReview(primary);
        var prompt = review.prompt(catalogue, objectMapper);
        result.setPrompt(joinReviewEvidence(primary.getPrompt(), prompt));
        var gateway = gatewayRegistry.getGatewayById(provider);
        long start = System.currentTimeMillis();
        try {
            String key = getApiKey(provider);
            String body = provider.equals(LlmProvider.CUSTOM_OPENAI.id()) && providerConfig.isCustomLlmStructuredOutputEnabled()
                    ? gateway.sendHttpRequest(prompt, key, review.options(providerConfig.getCustomLlmMaxOutputTokens()))
                    : gateway.sendHttpRequest(prompt, key);
            String raw = body == null ? null : gateway.extractResponseText(body);
            result.setRawResponse(joinReviewEvidence(primary.getRawResponse(), raw));
            if (raw == null || raw.isBlank()) throw new IllegalArgumentException("Missing root passage review response");
            review.apply(review.read(raw, catalogue, domainName, responseParser), primary, result, domainName);
            recordSuccess();
        } catch (LlmRateLimitException | AnalysisStoppedException stopped) {
            throw stopped;
        } catch (RuntimeException failure) {
            AnalysisExecutionFailures.rethrow(failure);
            if (failure instanceof LlmIncompleteResponseException incomplete)
                result.setRawResponse(joinReviewEvidence(primary.getRawResponse(), incomplete.rawText()));
            result.setError("ROOT_REVIEW_INCOMPLETE: " + failure.getMessage());
            recordFailure(result.getError());
        }
        result.setDurationMs(primary.getDurationMs() + System.currentTimeMillis() - start);
        return result;
    }

    private static String joinReviewEvidence(String first, String review) {
        var combined = new StringBuilder();
        LlmDetailAccumulator.append(combined, first == null ? "" : first);
        LlmDetailAccumulator.append(combined, "\n\n--- Root passage review ---\n");
        LlmDetailAccumulator.append(combined, review == null ? "" : review);
        return combined.toString();
    }

    private LlmCallDetail performProductBatchDetailed(
            String businessText, List<TaxonomyNode> products, String preparedPrompt) {
        LlmCallDetail detail = new LlmCallDetail();
        detail.setProvider(getActiveProviderName());
        int minimumScore = minimumProductScore();

        if (providerConfig.isMockMode()) {
            ScoreParseResult mock = buildMockProductScores(products);
            recordProductScores(detail, mock.scores(), products, minimumScore);
            detail.setReasons(mock.reasons());
            detail.setPrompt("(mock mode – independent product scores)");
            detail.setRawResponse("(mock product suitability scores)");
            detail.setDurationMs(0);
            return detail;
        }

        ProviderId provider = getActiveProviderId();
        if (provider.equals(LlmProvider.LOCAL_ONNX.id())) {
            if (!localEmbeddingService.isAvailable()) {
                String error = "LOCAL_ONNX embedding model is not available. Product scoring is disabled.";
                detail.setScores(Map.of());
                detail.setReasons(Map.of());
                detail.setPrompt("(local embedding – no prompt sent)");
                detail.setRawResponse("");
                detail.setError(error);
                recordFailure(error);
                return detail;
            }
            long start = System.currentTimeMillis();
            detail.setReasons(Map.of());
            detail.setPrompt("(local embedding – independent product suitability)");
            try {
                Map<String, Double> rawScores = scoreLocalNodes(businessText, products);
                recordProductScores(detail, rawScores, products, minimumScore);
                detail.setRawResponse("(cosine similarity scores computed via local ONNX embeddings)");
                detail.setError(missingLocalScores(rawScores, products));
                if (hasError(detail)) recordFailure(detail.getError()); else recordSuccess();
            } catch (RuntimeException failure) {
                AnalysisExecutionFailures.rethrow(failure);
                detail.setScores(Map.of());
                detail.setRawResponse("");
                detail.setError("LOCAL_ONNX assessment failed: " + failure.getMessage());
                recordFailure(detail.getError());
            }
            detail.setDurationMs(System.currentTimeMillis() - start);
            return detail;
        }

        String apiKey = getApiKey(provider);
        if (missingCredential(provider, apiKey) && !isReplayActive()) {
            String error = "No API key configured for provider " + provider
                    + ". Set environment variable " + provider.value() + "_API_KEY.";
            detail.setScores(Map.of());
            detail.setReasons(Map.of());
            detail.setPrompt("");
            detail.setRawResponse("");
            detail.setError(error);
            recordFailure(error);
            return detail;
        }

        String nodeList = buildNodeListWithContext(products);
        String expectedKeys = String.join(", ",
                products.stream().map(TaxonomyNode::getCode).toList());
        String prompt = preparedPrompt != null ? preparedPrompt : productQuestionPrompt(businessText, products);
        detail.setPrompt(prompt);

        log.info("LLM Request [{}] — independently scoring {} concrete products", provider,
                products.size());
        log.debug("Full product suitability prompt:\n{}", prompt);

        long start = System.currentTimeMillis();
        LlmGateway gateway = gatewayRegistry.getGatewayById(provider);
        String responseBody;
        try {
            responseBody = gateway.sendHttpRequest(prompt, apiKey);
        } catch (LlmTimeoutException exception) {
            detail.setDurationMs(System.currentTimeMillis() - start);
            detail.setScores(Map.of());
            detail.setReasons(Map.of());
            detail.setRawResponse("");
            detail.setError(exception.getMessage());
            recordFailure(exception.getMessage());
            return detail;
        }
        detail.setDurationMs(System.currentTimeMillis() - start);

        if (responseBody == null) {
            String error = "LLM API call returned no response while scoring products.";
            detail.setScores(Map.of());
            detail.setReasons(Map.of());
            detail.setRawResponse("");
            detail.setError(error);
            recordFailure(error);
            return detail;
        }

        String rawText = gateway.extractResponseText(responseBody);
        detail.setRawResponse(rawText != null ? rawText : "");
        if (rawText == null) {
            String error = "LLM response contained no usable product-scoring text.";
            detail.setScores(Map.of());
            detail.setReasons(Map.of());
            detail.setError(error);
            recordFailure(error);
            return detail;
        }

        try {
            ScoreParseResult parsed = SourceEvidenceCorrection.decode(detail, rawText,
                    new SourceEvidenceCorrection.Context(prompt, businessText,
                            products.stream().map(TaxonomyNode::getCode).toList()),
                    correction -> {
                        String body = gateway.sendHttpRequest(correction, apiKey);
                        return body == null ? null : gateway.extractResponseText(body);
                    }, reply -> responseParser.parseIndependentScoreParseResult(reply, products, 0, businessText));
            recordProductScores(detail, parsed.scores(), products, minimumScore);
            detail.setReasons(parsed.reasons());
            detail.setNodeAssessments(parsed.nodeAssessments());
            detail.setSiblingAssessmentReviews(parsed.siblingReviews(products));
            recordSuccess();
        } catch (AnalysisStoppedException | LlmRateLimitException stopped) {
            throw stopped;
        } catch (Exception exception) {
            AnalysisExecutionFailures.rethrow(exception);
            String error = "Failed to parse independent product response: " + exception.getMessage();
            log.error(error, exception);
            detail.setScores(Map.of());
            detail.setReasons(Map.of());
            detail.setError(error);
            recordFailure(error);
        }
        return detail;
    }

    private ScoreParseResult buildMockProductScores(List<TaxonomyNode> products) {
        SavedAnalysis mockAnalysis = loadMockAnalysis();
        Map<String, Double> scores = new LinkedHashMap<>();
        Map<String, String> reasons = new LinkedHashMap<>();
        for (TaxonomyNode product : products) {
            Double raw = mockAnalysis != null && mockAnalysis.getScores() != null
                    ? mockAnalysis.getScores().get(product.getCode()) : null;
            if (raw == null) {
                raw = (double) Math.floorMod(product.getCode().hashCode(), 101);
            }
            double score = Math.max(0, Math.min(100, raw));
            scores.put(product.getCode(), score);
            String reason = mockAnalysis != null && mockAnalysis.getReasons() != null
                    ? mockAnalysis.getReasons().get(product.getCode()) : null;
            reasons.put(product.getCode(), reason != null ? reason
                    : "Deterministic mock suitability for concrete information product "
                            + product.getCode() + ".");
        }
        recordSuccess();
        return new ScoreParseResult(scores, reasons, null);
    }

    private void recordProductScores(LlmCallDetail detail,
            Map<String, Double> rawScores,
            List<TaxonomyNode> products,
            int minimumScore) {
        Map<String, Double> scores = new LinkedHashMap<>();
        for (TaxonomyNode product : products) {
            Double raw = rawScores.get(product.getCode());
            if (raw == null) continue;
            double clamped = com.taxonomy.dto.AnalysisPercentages.require(raw);
            scores.put(product.getCode(), clamped >= minimumScore ? clamped : 0);
        }
        detail.setAssessedProductScores(rawScores);
        detail.setScores(scores);
    }

    private static String missingLocalScores(Map<String, Double> scores, List<TaxonomyNode> nodes) {
        String missing = nodes.stream().map(TaxonomyNode::getCode).filter(code -> scores.get(code) == null)
                .collect(java.util.stream.Collectors.joining(", "));
        if (missing.isEmpty()) return null;
        String reason = "LOCAL_ONNX did not assess indexed nodes: " + missing;
        return reason.length() <= 4096 ? reason : reason.substring(0, 4096);
    }

    private LlmCallDetail mergeDetails(List<LlmCallDetail> details) {
        LlmDetailAccumulator accumulator = new LlmDetailAccumulator();
        details.forEach(accumulator::add);
        LlmCallDetail result = accumulator.result();
        if (result.getProvider() == null) result.setProvider(getActiveProviderName());
        return result;
    }

    private void addAnalysisWarning(List<String> warnings,
                                    String scopeCode,
                                    LlmCallDetail detail) {
        if (!hasError(detail)) {
            return;
        }
        String scope = scopeCode == null || scopeCode.isBlank()
                ? "unknown taxonomy scope" : scopeCode;
        String warning = "Incomplete analysis for " + scope + ": "
                + detail.getError().strip();
        if (!warnings.contains(warning)) {
            warnings.add(warning);
        }
    }

    private String siblingScope(List<TaxonomyNode> nodes) {
        if (nodes == null || nodes.isEmpty()) {
            return "unknown taxonomy scope";
        }
        String parentCode = nodes.get(0).getParentCode();
        return parentCode == null || parentCode.isBlank()
                ? nodes.get(0).getCode() : parentCode;
    }


    private boolean hasError(LlmCallDetail detail) {
        return detail != null && detail.getError() != null && !detail.getError().isBlank();
    }

    private void addProductCoverageGap(List<ProductCoverageGap> gaps,
                                       List<TaxonomyNode> products,
                                       double familyScore, Map<String, Double> assessedScores) {
        String parentCode = products.get(0).getParentCode();
        if (gaps.stream().anyMatch(gap -> Objects.equals(gap.productFamilyCode(), parentCode))) {
            return;
        }
        TaxonomyNode parent = taxonomyService.getNodeByCode(parentCode);
        String parentName = parent != null ? parent.getName() : parentCode;
        List<String> candidateCodes = products.stream()
                .map(TaxonomyNode::getCode)
                .sorted()
                .toList();
        Map<String, Double> retained = new LinkedHashMap<>(assessedScores);
        retained.keySet().retainAll(candidateCodes);
        gaps.add(new ProductCoverageGap(
                parentCode,
                parentName,
                familyScore,
                candidateCodes,
                "The product family is relevant, but none of its " + candidateCodes.size()
                        + " catalogued products reached the suitability threshold of "
                        + minimumProductScore() + ".", minimumProductScore(), retained));
    }

    private void captureScoreContexts(List<TaxonomyNode> nodes,
            Map<String, AnalysisScoreSemantics.NodeContext> contexts) {
        for (TaxonomyNode node : nodes) {
            contexts.putIfAbsent(node.getCode(), new AnalysisScoreSemantics.NodeContext(
                    node.getParentCode(), isProduct(node) ? "PRODUCT" : "CATEGORY"));
        }
    }

    private boolean isProduct(TaxonomyNode node) {
        return node != null && isProductCode(node.getCode());
    }

    private boolean isProductCode(String code) {
        return catalogueOverlayService != null && catalogueOverlayService.isProduct(code);
    }

    private int minimumProductScore() {
        return Math.max(0, Math.min(100, productMinimumScore));
    }

    private Map<String, Double> callLlm(String businessText, List<TaxonomyNode> nodes, double parentScore) {
        try {
            return callLlmPropagating(businessText, nodes, parentScore);
        } catch (AnalysisStoppedException stopped) {
            throw stopped;
        } catch (Exception e) {
            AnalysisExecutionFailures.rethrow(e);
            log.error("Error calling LLM API", e);
            return responseParser.zeroScores(nodes);
        }
    }

    /**
     * Like {@link #callLlm} but returns both scores and reasons (backward-compatible).
     * Reasons will be empty when using LOCAL_ONNX or when the LLM returns the old number-only format.
     */
    private ScoreParseResult callLlmResult(String businessText, List<TaxonomyNode> nodes, double parentScore) {
        try {
            if (providerConfig.isMockMode()) {
                log.info("MOCK — returning hardcoded scores for {} nodes", nodes.size());
                return buildMockScores(nodes, parentScore);
            }

            ProviderId provider = getActiveProviderId();

            if (provider.equals(LlmProvider.LOCAL_ONNX.id())) {
                if (!localEmbeddingService.isAvailable()) {
                    log.warn("⚠️ LOCAL_ONNX embedding model is not available; returning empty scores");
                    recordFailure("LOCAL_ONNX embedding model is not available");
                    return ScoreParseResult.empty(nodes);
                }
                log.info("LOCAL_ONNX — computing cosine-similarity scores for {} nodes", nodes.size());
                Map<String, Double> scores = normalizeToParent(
                        scoreLocalNodes(businessText, nodes), parentScore);
                recordSuccess();
                return new ScoreParseResult(scores, Map.of());
            }

            String apiKey = getApiKey(provider);
            if (missingCredential(provider, apiKey) && !isReplayActive()) {
                log.warn("⚠️ LLM analysis skipped: No API key configured for provider {}. "
                        + "Set environment variable {}_API_KEY to enable AI analysis.",
                        provider, provider.value());
                return ScoreParseResult.empty(nodes);
            }

            String nodeList = buildNodeListWithContext(nodes);
            String taxonomyCode = nodes.isEmpty() ? "default" : nodes.get(0).getTaxonomyRoot();
            String expectedKeys = String.join(", ", nodes.stream().map(TaxonomyNode::getCode).toList());
            String prompt = promptTemplateService.renderPrompt(taxonomyCode, businessText, nodeList, parentScore, expectedKeys);

            log.info("LLM Request [{}] — sending prompt for {} nodes: {}",
                    provider, nodes.size(), nodeList.substring(0, Math.min(nodeList.length(), 200)));
            log.debug("Full LLM prompt:\n{}", prompt);

            String rawText;
            LlmGateway gateway = gatewayRegistry.getGatewayById(provider);
            String body = gateway.sendHttpRequest(prompt, apiKey);
            rawText = body != null ? gateway.extractResponseText(body) : null;

            if (rawText == null) {
                return ScoreParseResult.empty(nodes);
            }
            try {
                ScoreParseResult result = responseParser.parseScoreParseResult(rawText, nodes, parentScore, ScoreAssessmentKind.CHILD_BUDGET, businessText);
                recordSuccess();
                return result;
            } catch (AnalysisStoppedException stopped) {
            throw stopped;
        } catch (Exception e) {
            AnalysisExecutionFailures.rethrow(e);
                log.error("Failed to parse LLM response in callLlmResult", e);
                recordFailure(e.getMessage());
                return ScoreParseResult.empty(nodes);
            }
        } catch (AnalysisStoppedException stopped) {
            throw stopped;
        } catch (Exception e) {
            AnalysisExecutionFailures.rethrow(e);
            log.error("Error calling LLM API", e);
            return ScoreParseResult.empty(nodes);
        }
    }

    /** Frozen workers do not enter the legacy global-index transaction. */
    private Map<String, Double> scoreLocalNodes(String businessText, List<TaxonomyNode> nodes) {
        return com.taxonomy.catalog.snapshot.FrozenCatalogueContext.current() == null
                ? localEmbeddingService.scoreNodesForAnalysis(businessText, nodes)
                : localEmbeddingService.scoreFrozenNodes(businessText, nodes);
    }

    /** Like {@link #callLlm}, but propagates {@link LlmRateLimitException}. */
    private Map<String, Double> callLlmPropagating(String businessText, List<TaxonomyNode> nodes, double parentScore) {
        if (providerConfig.isMockMode()) {
            log.info("MOCK — returning hardcoded scores for {} nodes", nodes.size());
            return buildMockScores(nodes, parentScore).scores();
        }

        ProviderId provider = getActiveProviderId();

        if (provider.equals(LlmProvider.LOCAL_ONNX.id())) {
            if (!localEmbeddingService.isAvailable()) {
                log.warn("⚠️ LOCAL_ONNX embedding model is not available; returning zero scores");
                recordFailure("LOCAL_ONNX embedding model is not available");
                return responseParser.zeroScores(nodes);
            }
            log.info("LOCAL_ONNX — computing cosine-similarity scores for {} nodes", nodes.size());
            Map<String, Double> scores = normalizeToParent(
                    scoreLocalNodes(businessText, nodes), parentScore);
            recordSuccess();
            return scores;
        }

        String apiKey = getApiKey(provider);

        if (missingCredential(provider, apiKey) && !isReplayActive()) {
            log.warn("⚠️ LLM analysis skipped: No API key configured for provider {}. "
                    + "Set environment variable {}_API_KEY to enable AI analysis.",
                    provider, provider.value());
            return responseParser.zeroScores(nodes);
        }

        String nodeList = buildNodeListWithContext(nodes);
        String taxonomyCode = nodes.isEmpty() ? "default" : nodes.get(0).getTaxonomyRoot();
        String expectedKeys = String.join(", ", nodes.stream().map(TaxonomyNode::getCode).toList());
        String prompt = promptTemplateService.renderPrompt(taxonomyCode, businessText, nodeList, parentScore, expectedKeys);

        log.info("LLM Request [{}] — sending prompt for {} nodes: {}",
                provider, nodes.size(), nodeList.substring(0, Math.min(nodeList.length(), 200)));
        log.debug("Full LLM prompt:\n{}", prompt);

        LlmGateway gateway = gatewayRegistry.getGatewayById(provider);
        String apiResponseBody = gateway.sendHttpRequest(prompt, apiKey);
        if (apiResponseBody == null) return responseParser.zeroScores(nodes);
        String rawText = gateway.extractResponseText(apiResponseBody);
        if (rawText == null) return responseParser.zeroScores(nodes);
        try {
            return responseParser.parseScoreParseResult(rawText, nodes, parentScore, ScoreAssessmentKind.CHILD_BUDGET, businessText).scores();
        } catch (AnalysisStoppedException stopped) {
            throw stopped;
        } catch (Exception e) {
            AnalysisExecutionFailures.rethrow(e);
            log.error("Failed to parse LLM response in callLlmPropagating", e);
            return responseParser.zeroScores(nodes);
        }
    }

    /**
     * Like {@link #callLlmPropagating} but also captures timing, the prompt, and the
     * raw LLM text response, returning them in a {@link com.taxonomy.dto.LlmCallDetail}.
     */
    private LlmCallDetail performLlmPropagatingDetailed(
            String businessText, List<TaxonomyNode> nodes, double parentScore, String preparedPrompt,
            ScoreAssessmentKind kind) {
        LlmCallDetail detail = new LlmCallDetail();
        detail.setReasons(Map.of());
        detail.setProvider(getActiveProviderName());

        // ── Mock path ─────────────────────────────────────────────────────────
        if (providerConfig.isMockMode()) {
            log.info("MOCK — returning hardcoded scores for {} nodes", nodes.size());
            ScoreParseResult mock = buildMockScores(nodes, parentScore, kind);
            detail.setScores(mock.scores());
            detail.setReasons(mock.reasons());
            detail.setDiscrepancy(mock.discrepancy());
            detail.setPrompt("(mock mode – no prompt sent)");
            detail.setRawResponse("(hardcoded mock scores)");
            detail.setDurationMs(0);
            return detail;
        }

        ProviderId provider = getActiveProviderId();

        // ── Local embedding path ──────────────────────────────────────────────
        if (provider.equals(LlmProvider.LOCAL_ONNX.id())) {
            if (!localEmbeddingService.isAvailable()) {
                String errorMsg = "LOCAL_ONNX embedding model is not available. "
                        + "Semantic scoring is disabled.";
                detail.setError(errorMsg);
                detail.setScores(Map.of());
                detail.setPrompt("(local embedding – no prompt sent)");
                detail.setRawResponse("");
                detail.setDurationMs(0);
                recordFailure(errorMsg);
                return detail;
            }
            long start = System.currentTimeMillis();
            detail.setPrompt("(local embedding – no prompt sent)");
            detail.setReasons(Map.of());
            try {
                Map<String, Double> similarityScores = scoreLocalNodes(businessText, nodes);
                String missing = missingLocalScores(similarityScores, nodes);
                if (missing != null) {
                    // A category budget cannot be redistributed while sibling evidence is missing.
                    detail.setScores(Map.of());
                    detail.setError(missing);
                    detail.setRawResponse("");
                    recordFailure(missing);
                } else {
                    detail.setScores(kind == ScoreAssessmentKind.ROOT_RELEVANCE
                            ? similarityScores : normalizeToParent(similarityScores, parentScore));
                    detail.setRawResponse("(cosine similarity scores computed via local ONNX embeddings)");
                    recordSuccess();
                }
            } catch (RuntimeException failure) {
                AnalysisExecutionFailures.rethrow(failure);
                detail.setScores(Map.of());
                detail.setError("LOCAL_ONNX assessment failed: " + failure.getMessage());
                detail.setRawResponse("");
                recordFailure(detail.getError());
            }
            detail.setDurationMs(System.currentTimeMillis() - start);
            return detail;
        }

        // ── API-based path ────────────────────────────────────────────────────
        String apiKey = getApiKey(provider);

        if (missingCredential(provider, apiKey) && !isReplayActive()) {
            String errorMsg = "No API key configured for provider " + provider
                    + ". Set environment variable " + provider.value() + "_API_KEY.";
            log.warn("⚠️ LLM analysis skipped: {}", errorMsg);
            detail.setScores(Map.of());
            detail.setPrompt("");
            detail.setRawResponse("");
            detail.setDurationMs(0);
            detail.setError(errorMsg);
            recordFailure(errorMsg);
            return detail;
        }

        String prompt = preparedPrompt != null ? preparedPrompt : assessmentPrompt(businessText, nodes, parentScore, kind);
        detail.setPrompt(prompt);

        log.info("LLM Request [{}] — sending prompt for {} nodes: {}",
                provider, nodes.size(), nodes.stream().map(TaxonomyNode::getCode).toList());
        log.debug("Full LLM prompt:\n{}", prompt);

        long start = System.currentTimeMillis();
        LlmGateway gateway = gatewayRegistry.getGatewayById(provider);
        String apiResponseBody;
        try {
            apiResponseBody = sendAssessment(gateway, provider, prompt, apiKey, nodes, kind, businessText);
        } catch (LlmTimeoutException e) {
            detail.setDurationMs(System.currentTimeMillis() - start);
            String errorMsg = e.getMessage();
            detail.setScores(Map.of());
            detail.setRawResponse("");
            detail.setError(errorMsg);
            recordFailure(errorMsg);
            return detail;
        }
        detail.setDurationMs(System.currentTimeMillis() - start);

        if (apiResponseBody == null) {
            String errorMsg = "LLM API call returned no response (possible network error or invalid key).";
            detail.setScores(Map.of());
            detail.setRawResponse("");
            detail.setError(errorMsg);
            recordFailure(errorMsg);
            return detail;
        }

        String rawText;
        boolean singleCompletion = true;
        try {
            rawText = gateway.extractResponseText(apiResponseBody);
            detail.setRawResponse(rawText != null ? rawText : "");
        } catch (LlmIncompleteResponseException incomplete) {
            if (!"length".equals(incomplete.finishReason()) || kind != ScoreAssessmentKind.CHILD_BUDGET
                    || nodes.size() < 2) throw incomplete;
            singleCompletion = false;
            rawText = recoverTruncatedChildren(detail, incomplete, gateway, provider, apiKey, businessText, nodes, prompt);
            detail.setDurationMs(System.currentTimeMillis() - start);
            if (rawText == null) {
                detail.setScores(Map.of());
                recordFailure(detail.getError());
                return detail;
            }
        }

        if (rawText != null) {
            try {
                ScoreParseResult parsed = SourceEvidenceCorrection.decode(detail, rawText,
                        new SourceEvidenceCorrection.Context(prompt, businessText,
                                nodes.stream().map(TaxonomyNode::getCode).toList()),
                        correction -> {
                            String body = sendAssessment(gateway, provider, correction, apiKey, nodes, kind, businessText);
                            return body == null ? null : gateway.extractResponseText(body);
                        }, reply -> responseParser.parseScoreParseResult(reply, nodes, parentScore, kind, businessText));
                detail.setScores(parsed.scores());
                detail.setReasons(parsed.reasons());
                detail.setNodeAssessments(parsed.nodeAssessments());
                if (singleCompletion && kind == ScoreAssessmentKind.CHILD_BUDGET)
                    detail.setSiblingAssessmentReviews(parsed.siblingReviews(nodes));
                detail.setDiscrepancy(parsed.discrepancy());
                detail.setRootAssessments(parsed.rootAssessments());
                parsed.rootAssessments().values().stream().filter(RootAssessment::unresolved).findFirst()
                        .ifPresent(assessment -> detail.setError("ROOT_UNRESOLVED: "
                                + assessment.reason() + " " + assessment.question()));
                recordSuccess();
            } catch (AnalysisStoppedException | LlmRateLimitException stopped) {
            throw stopped;
        } catch (Exception e) {
            AnalysisExecutionFailures.rethrow(e);
                log.error("Failed to parse scores in detailed LLM call", e);
                detail.setScores(Map.of());
                String errorMsg = "Failed to parse LLM response: " + e.getMessage();
                detail.setError(errorMsg);
                recordFailure(errorMsg);
            }
        } else {
            detail.setScores(Map.of());
            String errorMsg = "LLM response contained no usable text.";
            detail.setError(errorMsg);
            recordFailure(errorMsg);
        }
        return detail;
    }

    /** Reassemble a single allocation before checking evidence and normalizing the shared parent budget. */
    private String recoverTruncatedChildren(LlmCallDetail detail, LlmIncompleteResponseException initial,
            LlmGateway gateway, ProviderId provider, String apiKey, String source, List<TaxonomyNode> siblings,
            String originalPrompt) {
        int midpoint = (siblings.size() + 1) / 2;
        var entries = new LinkedHashMap<String, Object>();
        var prompts = new StringBuilder();
        var replies = new StringBuilder("Initial response (output limit):\n");
        LlmDetailAccumulator.append(prompts, originalPrompt);
        LlmDetailAccumulator.append(replies, initial.rawText());
        for (var group : List.of(siblings.subList(0, midpoint), siblings.subList(midpoint, siblings.size()))) {
            var ids = group.stream().map(TaxonomyNode::getCode).toList();
            String subset = String.join(", ", ids);
            String partitionInstruction = "\n\nResponse partition: allocate the one parent budget across ALL "
                    + "siblings above as originally requested. Return entries ONLY for these IDs: " + subset
                    + ". Their subtotal may be less than the parent budget. Preserve the original evidence requirements.";
            String prompt = originalPrompt + partitionInstruction;
            com.taxonomy.analysis.recovery.AnalysisCheckpointSession.checkpoint();
            var part = AnalysisRunControl.call(provider.value(), siblingScope(group),
                    () -> readChildPartition(gateway, provider, apiKey, source, group, prompt));
            LlmDetailAccumulator.append(prompts, partitionInstruction);
            LlmDetailAccumulator.append(replies, "\n\n--- Response partition " + subset + " ---\n");
            LlmDetailAccumulator.append(replies, part.getRawResponse());
            detail.setPrompt(prompts.toString());
            detail.setRawResponse(replies.toString());
            if (hasError(part)) {
                detail.setError("Incomplete sibling allocation (" + subset + "): " + part.getError());
                return null;
            }
            try {
                entries.putAll(responseParser.parseChildAssessment(part.getRawResponse(), ids, (id, value) -> value));
            } catch (IllegalArgumentException invalid) {
                detail.setError("Incomplete sibling allocation (" + subset + "): " + invalid.getMessage());
                return null;
            }
        }
        return objectMapper.writeValueAsString(entries);
    }

    private LlmCallDetail readChildPartition(LlmGateway gateway, ProviderId provider, String apiKey, String source,
            List<TaxonomyNode> group, String prompt) {
        var part = new LlmCallDetail();
        part.setProvider(provider.value());
        part.setPrompt(prompt);
        part.setScores(Map.of());
        part.setReasons(Map.of());
        try {
            String body = sendAssessment(gateway, provider, prompt, apiKey, group, ScoreAssessmentKind.CHILD_BUDGET, source);
            String text = body == null ? null : gateway.extractResponseText(body);
            part.setRawResponse(text == null ? "" : text);
            if (text == null || text.isBlank()) part.setError("The provider returned no assessment text.");
        } catch (LlmIncompleteResponseException incomplete) {
            part.setRawResponse(incomplete.rawText());
            part.setError(incomplete.getMessage());
        }
        return part;
    }

    private String sendAssessment(LlmGateway gateway, ProviderId provider, String prompt, String apiKey,
                                  List<TaxonomyNode> nodes, ScoreAssessmentKind kind, String businessText) {
        if (!provider.equals(LlmProvider.CUSTOM_OPENAI.id()) || !providerConfig.isCustomLlmStructuredOutputEnabled()) {
            return gateway.sendHttpRequest(prompt, apiKey);
        }
        int outputTokens = providerConfig.getCustomLlmMaxOutputTokens();
        var options = kind == ScoreAssessmentKind.ROOT_RELEVANCE
                ? AssessmentCompletion.forRoot(nodes.getFirst().getCode(), businessText, outputTokens)
                : AssessmentCompletion.forChildren(nodes.stream().map(TaxonomyNode::getCode).toList(), businessText, outputTokens);
        return gateway.sendHttpRequest(prompt, apiKey, options);
    }

    // ── Score normalization (public API) ─────────────────────────────────────

    /**
     * Normalizes a set of scores proportionally so that their sum equals {@code target}.
     * Preserves the ratio between scores. If all scores are zero, they are returned unchanged.
     * Rounding is adjusted using the largest-remainder method to ensure the exact sum equals {@code target}.
     *
     * @param scores raw scores to normalize
     * @param target the target sum (e.g. parent node's score, or 100 for root-level nodes)
     */
    public Map<String, Double> normalizeToParent(Map<String, ? extends Number> scores, double target) {
        return responseParser.normalizeToParent(scores, target);
    }

    /**
     * Normalizes a set of scores proportionally so that their sum equals 100.
     * Delegates to {@link #normalizeToParent(Map, int)} with target = 100.
     * Preserved for backward compatibility.
     */
    public Map<String, Double> normalizeToHundred(Map<String, ? extends Number> scores) {
        return responseParser.normalizeToHundred(scores);
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    public com.taxonomy.extension.api.plugin.PluginInvocation captureInteractiveProvider(String provider) {
        return providerConfig.captureProviderBinding(provider);
    }

    /** Interactive operations reserve durable work only when the selected provider can perform inference. */
    public boolean interactiveDispatchAvailable(boolean scoring) {
        if (providerConfig.isMockMode() || isReplayActive()) return false;
        var provider = getActiveProviderId();
        if (providerConfig.isScenarioReplay(provider)) return false;
        if (provider.equals(LlmProvider.LOCAL_ONNX.id())) return scoring && localEmbeddingService.isAvailable();
        return !missingCredential(provider, getApiKey(provider));
    }

    /** Captures the exact catalogue evidence used by interactive assessment, including root context and product roles. */
    public String interactiveSource(List<TaxonomyNode> nodes, boolean scoring) {
        var evidence = new java.util.ArrayList<String>();
        var contexts = scoring ? taxonomyService.getAssessmentContexts(nodes) : Map.<String,String>of();
        for (var node : nodes) {
            evidence.add(com.taxonomy.analysis.operation.AnalysisAdapterStore.digest(node.getCode(), node.getParentCode(),
                    node.getNameEn(), node.getNameDe(), node.getDescriptionEn(), node.getDescriptionDe(),
                    contexts.get(node.getCode()), scoring ? Boolean.toString(isProduct(node)) : null));
        }
        return com.taxonomy.analysis.operation.AnalysisAdapterStore.digest(evidence.toArray(String[]::new));
    }

    private boolean missingCredential(ProviderId provider, String key) {
        if (key != null && !key.isBlank()) return false;
        // Existing built-ins retain their credential/no-auth-marker behavior.
        return LlmProvider.builtin(provider).isPresent() || providerConfig.requiresApiKey(provider);
    }

    private String getApiKey(ProviderId provider) {
        return providerConfig.getApiKey(provider);
    }

    private String buildNodeList(List<TaxonomyNode> nodes) {
        StringBuilder sb = new StringBuilder();
        for (TaxonomyNode n : nodes) {
            sb.append(n.getCode()).append(": ").append(n.getName());
            if (n.getDescription() != null && !n.getDescription().isBlank()) {
                sb.append(" - ").append(n.getDescription());
            }
            sb.append("\n");
        }
        return sb.toString();
    }

    /** Shared source context is sent once per sibling group, never inferred from the first node. */
    private String buildNodeListWithContext(List<TaxonomyNode> nodes) {
        if (nodes.isEmpty()) return buildNodeList(nodes);
        var frozen = com.taxonomy.catalog.snapshot.FrozenCatalogueContext.current();
        if (frozen != null) nodes = frozen.canonicalNodes(nodes);
        Map<String, String> contexts = taxonomyService.getAssessmentContexts(nodes);
        Map<String, List<TaxonomyNode>> groups = new LinkedHashMap<>();
        for (TaxonomyNode node : nodes) {
            groups.computeIfAbsent(contexts.getOrDefault(node.getCode(), ""), unused -> new ArrayList<>())
                    .add(node);
        }
        StringBuilder text = new StringBuilder();
        for (Map.Entry<String, List<TaxonomyNode>> group : groups.entrySet()) {
            if (!group.getKey().isBlank()) text.append(group.getKey())
                    .append("\nNodes to evaluate (only the following candidates):\n");
            text.append(buildNodeList(group.getValue()));
        }
        return text.toString();
    }

    private String buildPrompt(String businessText, String nodeList) {
        return "You are an expert in C3 taxonomy classification. " +
                "Given the following taxonomy categories and a business requirement, " +
                "estimate the percentage match (0-100) for each category.\n\n" +
                "Business Requirement: " + businessText + "\n\n" +
                "Categories:\n" + nodeList + "\n" +
                "Respond ONLY with a valid JSON object where keys are the category codes " +
                "and values are numeric percentages (0-100; decimals such as 0.5 and 0.125 are allowed). " +
                "Example: {\"C1\": 0, \"C2\": 15, \"C3\": 80}";
    }

    // ── Diagnostics helpers ───────────────────────────────────────────────────

    private synchronized void recordSuccess() {
        totalCalls.incrementAndGet();
        successfulCalls.incrementAndGet();
        lastCallTime = Instant.now();
        lastCallSuccess = true;
        lastError = null;
    }

    private synchronized void recordFailure(String error) {
        totalCalls.incrementAndGet();
        failedCalls.incrementAndGet();
        lastCallTime = Instant.now();
        lastCallSuccess = false;
        lastError = error;
    }

    /**
     * Returns a snapshot of diagnostics information for the {@code /api/diagnostics} endpoint.
     */
    public Map<String, Object> getDiagnostics() {
        ProviderId provider = getActiveProviderId();
        String apiKey = getApiKey(provider);
        boolean hasRealKey = !provider.equals(LlmProvider.LOCAL_ONNX.id())
                && apiKey != null && !apiKey.isBlank();
        boolean apiKeyConfigured = providerConfig.isMockMode() || hasRealKey;
        String apiKeyPrefix = hasRealKey
                ? (apiKey.length() > 4 ? apiKey.substring(0, 4) + "****" : "****")
                : null;

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("provider",        providerConfig.isMockMode() ? "Mock" : getActiveProviderName());
        result.put("apiKeyConfigured", apiKeyConfigured);
        result.put("apiKeyPrefix",     apiKeyPrefix);
        result.put("localModel",       provider.equals(LlmProvider.LOCAL_ONNX.id())
                ? LocalEmbeddingService.DEFAULT_MODEL_URL : null);
        result.put("lastCallTime",     lastCallTime != null ? lastCallTime.toString() : null);
        result.put("lastCallSuccess",  lastCallSuccess);
        result.put("lastError",        lastError);
        result.put("totalCalls",       totalCalls.get());
        result.put("successfulCalls",  successfulCalls.get());
        result.put("failedCalls",      failedCalls.get());
        result.put("serverTime",       Instant.now().toString());
        return result;
    }

    /**
     * Generates a leaf-node justification by sending a dedicated prompt to the LLM.
     * Describes why the given leaf node was chosen, referencing the full path and cross-references
     * to other high-scoring nodes.
     *
     * @param businessText  the original business requirement text
     * @param leafCode      the code of the leaf taxonomy node
     * @param pathNodes     the nodes from root to leaf (in order)
     * @param allScores     all accumulated scores from the analysis session
     * @param allReasons    all accumulated inline reasons from the analysis session
     * @return a multi-sentence justification string, or an error message
     */
    public String generateLeafJustification(String businessText,
                                             String leafCode,
                                             List<TaxonomyNode> pathNodes,
                                             Map<String, Double> allScores,
                                             Map<String, String> allReasons) {
        try {
            return requireLeafJustification(businessText, leafCode, pathNodes, allScores, allReasons);
        } catch (LeafJustificationUnavailable unavailable) {
            return unavailable.getMessage();
        }
    }

    private static final class LeafJustificationUnavailable extends RuntimeException {
        private LeafJustificationUnavailable(String publicMessage) { super(publicMessage); }
    }

    /** A durable caller settles an unavailable result as failed instead of saving an error as an explanation. */
    public String requireLeafJustification(String businessText, String leafCode, List<TaxonomyNode> pathNodes,
                                           Map<String, Double> allScores, Map<String, String> allReasons) {
        try (var reasons = withAnalysisReasonLength(null);
             var language = AnalysisLanguageContext.open(AnalysisLanguageContext.resolveCurrentRequest(null))) {
            return generateLeafJustificationWithFrozenReasonLength(businessText, leafCode, pathNodes, allScores, allReasons);
        }
    }

    private String generateLeafJustificationWithFrozenReasonLength(String businessText, String leafCode,
            List<TaxonomyNode> pathNodes, Map<String, Double> allScores, Map<String, String> allReasons) {
        if (providerConfig.isMockMode()) {
            recordSuccess();
            return "Node " + leafCode + " is relevant because it supports the requirement to "
                    + businessText.toLowerCase()
                    + ". The node's position within the taxonomy hierarchy indicates a direct "
                    + "contribution to the required capability.";
        }

        ProviderId provider = getActiveProviderId();

        if (provider.equals(LlmProvider.LOCAL_ONNX.id())) {
            throw new LeafJustificationUnavailable("Leaf justification is not available for the LOCAL_ONNX provider "
                    + "(cosine-similarity scores do not produce textual reasons).");
        }

        String apiKey = getApiKey(provider);
        if (missingCredential(provider, apiKey)) {
            throw new LeafJustificationUnavailable("Leaf justification unavailable: no API key configured for provider " + provider + ".");
        }

        // Build the path description
        StringBuilder pathDesc = new StringBuilder();
        for (TaxonomyNode n : pathNodes) {
            pathDesc.append("  ").append(n.getCode()).append(": ").append(n.getName());
            Double score = allScores.get(n.getCode());
            if (score == null) pathDesc.append(" [not assessed]");
            else pathDesc.append(" [").append(score).append("%]");
            String reason = allReasons.get(n.getCode());
            if (reason != null && !reason.isBlank()) {
                pathDesc.append(" — ").append(reason);
            }
            pathDesc.append("\n");
            if (n.getDescription() != null && !n.getDescription().isBlank())
                pathDesc.append("    Catalogue description: ").append(n.getDescription()).append('\n');
        }

        // Collect cross-references: other nodes with high scores (>= 50) not on the current path
        Set<String> pathCodes = new HashSet<>();
        for (TaxonomyNode n : pathNodes) pathCodes.add(n.getCode());

        StringBuilder crossRefs = new StringBuilder();
        allScores.entrySet().stream()
                .filter(e -> e.getValue() >= MIN_CROSS_REFERENCE_SCORE && !pathCodes.contains(e.getKey()))
                .sorted(Map.Entry.<String, Double>comparingByValue().reversed())
                .limit(MAX_CROSS_REFERENCES)
                .forEach(e -> {
                    crossRefs.append("  ").append(e.getKey()).append(": ").append(e.getValue()).append("%");
                    String reason = allReasons.get(e.getKey());
                    if (reason != null && !reason.isBlank()) {
                        crossRefs.append(" — ").append(reason);
                    }
                    crossRefs.append("\n");
                });

        String prompt = promptTemplateService.renderLeafJustificationPrompt(
                businessText, leafCode, pathDesc.toString(),
                crossRefs.length() > 0 ? crossRefs.toString() : "  (none)");

        log.info("Generating leaf justification for node {} via {}", leafCode, provider);
        log.debug("Leaf justification prompt:\n{}", prompt);

        String rawText;
        try {
            LlmGateway gateway = gatewayRegistry.getGatewayById(provider);
            String body = gateway.sendHttpRequest(prompt, apiKey);
            rawText = body != null ? gateway.extractResponseText(body) : null;
        } catch (AnalysisStoppedException stopped) {
            throw stopped;
        } catch (Exception e) {
            AnalysisExecutionFailures.rethrow(e);
            log.error("Failed to generate leaf justification for {}", leafCode, e);
            recordFailure(e.getMessage());
            if (providerConfig.isScenarioReplay(provider))
                throw new LeafJustificationUnavailable("DEMO_REPLAY: No authored justification is available.");
            throw new LeafJustificationUnavailable("Error generating justification. Please try again.");
        }
        if (rawText == null || rawText.isBlank())
            throw new LeafJustificationUnavailable("The LLM did not return a justification. Please try again.");
        recordSuccess();
        return rawText.trim();
    }

    // ── Raw LLM call (free-form prompt → raw text) ────────────────────────────

    /**
     * Sends a free-form prompt to the active LLM provider and returns the raw text response.
     * This method is provider-agnostic and handles Gemini / OpenAI-compatible endpoints.
     *
     * @param prompt the prompt text to send
     * @return the raw text response, or {@code null} if the LLM is unavailable or the call failed
     */
    public String callLlmRaw(String prompt) {
        return callLlmRaw(prompt, null);
    }

    /** Sends an opted completion while retaining the same provider and execution boundary. */
    public String callLlmRaw(String prompt, LlmCompletionOptions options) {
        if (providerConfig.isMockMode()) {
            RelationCallDispatch.start();
            recordSuccess();
            return MockRelationReplies.reply(prompt, options);
        }

        ProviderId provider = getActiveProviderId();
        if (provider.equals(LlmProvider.LOCAL_ONNX.id())) {
            log.warn("callLlmRaw is not supported for LOCAL_ONNX provider");
            return null;
        }

        String apiKey = getApiKey(provider);
        if (missingCredential(provider, apiKey) && !isReplayActive()) {
            log.warn("No API key for provider {} — cannot call LLM", provider);
            return null;
        }

        try {
            LlmGateway gateway = gatewayRegistry.getGatewayById(provider);
            String body = options == null ? gateway.sendHttpRequest(prompt, apiKey)
                    : gateway.sendHttpRequest(prompt, apiKey, options);
            return body != null ? gateway.extractResponseText(body) : null;
        } catch (LlmIncompleteResponseException incomplete) {
            recordFailure(incomplete.getMessage());
            throw incomplete;
        } catch (LlmRateLimitException e) {
            recordFailure(e.getMessage());
            throw e;
        } catch (LlmTimeoutException e) {
            log.warn("LLM API call timed out: {}", e.getMessage());
            recordFailure(e.getMessage());
            throw e;
        } catch (AnalysisStoppedException stopped) {
            throw stopped;
        } catch (Exception e) {
            AnalysisExecutionFailures.rethrow(e);
            log.error("Failed to call LLM raw", e);
            recordFailure(e.getMessage());
            return null;
        }
    }

}
