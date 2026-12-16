package com.taxonomy.portfolio.service;

import com.taxonomy.analysis.usecase.CandidateAnalysisAdmission;
import com.taxonomy.portfolio.model.PortfolioTenantIdentity;
import com.taxonomy.dto.AnalysisResult;
import com.taxonomy.dto.AnalysisReasonLength;
import com.taxonomy.dto.ArchitectureRecommendation;
import com.taxonomy.dto.GapAnalysisView;
import com.taxonomy.dto.NodeOrigin;
import com.taxonomy.dto.PatternDetectionView;
import com.taxonomy.dto.RelationOrigin;
import com.taxonomy.dto.RequirementArchitectureView;
import com.taxonomy.dto.RequirementElementView;
import com.taxonomy.dto.ViewContext;
import com.taxonomy.portfolio.dto.PortfolioDtos.AnalysisJobItemView;
import com.taxonomy.portfolio.dto.PortfolioDtos.AnalysisJobView;
import com.taxonomy.portfolio.dto.PortfolioDtos.ElementMappingView;
import com.taxonomy.portfolio.dto.PortfolioDtos.RelationMappingView;
import com.taxonomy.portfolio.dto.PortfolioDtos.ReviewElementMappingRequest;
import com.taxonomy.portfolio.dto.PortfolioDtos.ReviewRelationMappingRequest;
import com.taxonomy.portfolio.dto.PortfolioDtos.ScoreChange;
import com.taxonomy.portfolio.dto.PortfolioDtos.SnapshotDetail;
import com.taxonomy.portfolio.dto.PortfolioDtos.SnapshotDiff;
import com.taxonomy.portfolio.dto.PortfolioDtos.SnapshotSummary;
import com.taxonomy.portfolio.dto.SnapshotSelection;
import com.taxonomy.portfolio.model.ArchitectureProject;
import com.taxonomy.portfolio.model.PortfolioTypes.AnalysisStatus;
import com.taxonomy.portfolio.model.PortfolioTypes.MappingOrigin;
import com.taxonomy.portfolio.model.ProjectRequirement;
import com.taxonomy.portfolio.model.ProjectRequirementVersion;
import com.taxonomy.portfolio.model.RequirementAnalysisJob;
import com.taxonomy.portfolio.model.RequirementAnalysisJobItem;
import com.taxonomy.portfolio.model.RequirementAnalysisSnapshot;
import com.taxonomy.portfolio.model.RequirementElementMapping;
import com.taxonomy.portfolio.model.RequirementRelationMapping;
import com.taxonomy.portfolio.payload.PortfolioAnalysisPayloads;
import com.taxonomy.portfolio.repository.ArchitectureProjectRepository;
import com.taxonomy.portfolio.repository.AnalysisJobReadRow;
import com.taxonomy.portfolio.repository.ProjectRequirementRepository;
import com.taxonomy.portfolio.repository.ProjectRequirementVersionRepository;
import com.taxonomy.portfolio.repository.RequirementAnalysisJobItemRepository;
import com.taxonomy.portfolio.repository.RequirementAnalysisJobRepository;
import com.taxonomy.portfolio.repository.RequirementAnalysisSnapshotRepository;
import com.taxonomy.portfolio.repository.RequirementElementMappingRepository;
import com.taxonomy.portfolio.repository.RequirementRelationMappingRepository;
import com.taxonomy.relations.service.AnalysisHypothesisLinkPort;
import com.taxonomy.workspace.service.WorkspaceContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Transactional exact-tenant persistence boundary for long-running project analysis. */
@Service
public class PortfolioAnalysisPersistenceService {

    private static final Logger log = LoggerFactory.getLogger(PortfolioAnalysisPersistenceService.class);
    private static final String AUTOMATIC_IDEMPOTENCY_PREFIX = "auto:";
    private static final int MAX_JOB_IDS_PER_READ = 256;
    private static final int RECENT_FINISHED_JOBS = 20;

    @Value("${taxonomy.portfolio.snapshot.packed-writes:false}")
    private boolean packedWrites;

    private com.taxonomy.analysis.service.LlmProviderConfig providerConfiguration;
    @org.springframework.beans.factory.annotation.Autowired
    void providerConfiguration(com.taxonomy.analysis.service.LlmProviderConfig configuration) { this.providerConfiguration=configuration; }

    private com.taxonomy.analysis.usecase.AnalysisAdmissionModelPort admissionModels;
    @org.springframework.beans.factory.annotation.Autowired
    void admissionModels(com.taxonomy.analysis.usecase.AnalysisAdmissionModelPort port) { admissionModels = port; }

    @org.springframework.beans.factory.annotation.Autowired
    private CandidateAnalysisAdmission candidateAdmission;

    private com.taxonomy.analysis.service.AnalysisRuntimeSettings analysisSettings;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void analysisSettings(com.taxonomy.analysis.service.AnalysisRuntimeSettings settings) { this.analysisSettings = settings; }

    private final ArchitectureProjectRepository projectRepository;
    private final ProjectRequirementRepository requirementRepository;
    private final ProjectRequirementVersionRepository versionRepository;
    private final RequirementAnalysisJobRepository jobRepository;
    private final RequirementAnalysisJobItemRepository itemRepository;
    private final RequirementAnalysisSnapshotRepository snapshotRepository;
    private final RequirementElementMappingRepository elementRepository;
    private final RequirementRelationMappingRepository relationRepository;
    private final AnalysisHypothesisLinkPort hypothesisLinks;
    private final PortfolioJsonCodec jsonCodec;
    private final PortfolioSnapshotSelectionReader snapshotSelectionReader;
    private final PortfolioSnapshotEvidenceReader snapshotEvidenceReader;
    private final ProjectProviderBinding providerBinding;

    public PortfolioAnalysisPersistenceService(ArchitectureProjectRepository projectRepository,
                                               ProjectRequirementRepository requirementRepository,
                                               ProjectRequirementVersionRepository versionRepository,
                                               RequirementAnalysisJobRepository jobRepository,
                                               RequirementAnalysisJobItemRepository itemRepository,
                                               RequirementAnalysisSnapshotRepository snapshotRepository,
                                               RequirementElementMappingRepository elementRepository,
                                               RequirementRelationMappingRepository relationRepository,
                                               AnalysisHypothesisLinkPort hypothesisLinks,
                                               PortfolioJsonCodec jsonCodec,
                                               PortfolioSnapshotSelectionReader snapshotSelectionReader,
                                               PortfolioSnapshotEvidenceReader snapshotEvidenceReader,
                                               org.springframework.beans.factory.ObjectProvider<ProjectProviderBinding> providerBindings) {
        this.projectRepository = projectRepository;
        this.requirementRepository = requirementRepository;
        this.versionRepository = versionRepository;
        this.jobRepository = jobRepository;
        this.itemRepository = itemRepository;
        this.snapshotRepository = snapshotRepository;
        this.elementRepository = elementRepository;
        this.relationRepository = relationRepository;
        this.hypothesisLinks = hypothesisLinks;
        this.jsonCodec = jsonCodec;
        this.snapshotSelectionReader = snapshotSelectionReader;
        this.snapshotEvidenceReader = snapshotEvidenceReader;
        this.providerBinding = providerBindings.getIfAvailable(() -> ProjectProviderBinding.NONE);
    }

    @Transactional
    public AnalysisJobView createOrReuseJob(Long projectId,
                                            List<Long> requirementIds,
                                            String provider,
                                            int maxArchitectureNodes,
                                            String idempotencyKey,
                                            String username,
                                            WorkspaceContext context) {
        return createOrReuseJob(projectId, requirementIds, provider, maxArchitectureNodes, idempotencyKey,
                username, context, com.taxonomy.analysis.service.AnalysisLanguageContext.resolveCurrentRequest(null));
    }

    @Transactional
    public AnalysisJobView createOrReuseJob(Long projectId, List<Long> requirementIds, String provider,
                                            int maxArchitectureNodes, String idempotencyKey, String username,
                                            WorkspaceContext context, com.taxonomy.dto.AnalysisLanguage requestedLanguage) {
        return createOrReuseJob(projectId, requirementIds, provider, maxArchitectureNodes, idempotencyKey,
                username, context, requestedLanguage, null);
    }

    @Transactional
    public AnalysisJobView createOrReuseJob(Long projectId, List<Long> requirementIds, String provider,
                                            int maxArchitectureNodes, String idempotencyKey, String username,
                                            WorkspaceContext context, com.taxonomy.dto.AnalysisLanguage requestedLanguage,
                                            Long requestedVersionId) {
        return createOrReuseJob(projectId, requirementIds, provider, maxArchitectureNodes, idempotencyKey,
                username, context, requestedLanguage, requestedVersionId, null);
    }

    @Transactional
    public AnalysisJobView createOrReuseJob(Long projectId, List<Long> requirementIds, String provider,
                                            int maxArchitectureNodes, String idempotencyKey, String username,
                                            WorkspaceContext context, com.taxonomy.dto.AnalysisLanguage requestedLanguage,
                                            Long requestedVersionId, com.taxonomy.portfolio.dto.PortfolioDtos.AnalysisModelSelection selection) {
        return createOrReuseJob(projectId, requirementIds, provider, maxArchitectureNodes, idempotencyKey,
                username, context, requestedLanguage, requestedVersionId, selection, false);
    }

    @Transactional
    public AnalysisJobView createOrReuseJob(Long projectId, List<Long> requirementIds, String provider,
                                            int maxArchitectureNodes, String idempotencyKey, String username,
                                            WorkspaceContext context, com.taxonomy.dto.AnalysisLanguage requestedLanguage,
                                            Long requestedVersionId, com.taxonomy.portfolio.dto.PortfolioDtos.AnalysisModelSelection selection,
                                            boolean candidateReview) {
        if (requestedVersionId != null && (requirementIds == null || requirementIds.size() != 1
                || requirementIds.getFirst() == null)) {
            throw PortfolioException.validation("A specific version requires exactly one requirement");
        }
        String scopeKey = PortfolioScope.key(username, context);
        // A key has no row to lock on its first use. Take the project lock before checking the job.
        var projectLookup = idempotencyKey == null || idempotencyKey.isBlank()
                ? projectRepository.findByIdAndScopeKey(projectId, scopeKey)
                : projectRepository.lockForAnalysisAdmission(projectId, scopeKey);
        ArchitectureProject project = projectLookup
                .orElseThrow(() -> PortfolioException.notFound("Project not found: " + projectId));

        boolean expectsModel = selection != null && (selection.expectedCommit() != null
                || selection.expectedSemanticRevision() != null || selection.scope() != null);
        String normalizedIdempotency = normalizeIdempotencyKey(idempotencyKey);
        if (normalizedIdempotency != null) {
            RequirementAnalysisJob existing = jobRepository
                    .findByProjectIdAndScopeKeyAndIdempotencyKey(
                            projectId, scopeKey, normalizedIdempotency)
                    .orElse(null);
            if (existing != null) {
                var admitted = toJobView(existing);
                if (admitted.candidateReview() != candidateReview)
                    throw PortfolioException.conflict("This idempotency key already identifies a different analysis strategy");
                if (candidateReview && (requirementIds == null || !admitted.items().stream()
                        .map(AnalysisJobItemView::requirementId).collect(Collectors.toSet())
                        .equals(requirementIds.stream().filter(Objects::nonNull).collect(Collectors.toSet()))))
                    throw PortfolioException.conflict("This idempotency key already identifies different requirements");
                if (requestedVersionId != null && (admitted.items().size() != 1
                        || !requestedVersionId.equals(admitted.items().getFirst().requirementVersionId())
                        || !requirementIds.getFirst().equals(admitted.items().getFirst().requirementId()))) {
                    throw PortfolioException.conflict("This idempotency key already identifies a different analysis source");
                }
                if (expectsModel) {
                    var saved = jsonCodec.read(existing.getAdmittedModelJson(), com.taxonomy.dto.AnalysisModelBinding.class);
                    if (saved == null || selection.expectedCommit() != null && !selection.expectedCommit().equals(saved.commit())
                            || selection.expectedSemanticRevision() != null && !selection.expectedSemanticRevision().equals(saved.semanticRevision())
                            || selection.scope() != null && !selection.scope().equals(saved.scope())) {
                        throw PortfolioException.conflict("This idempotency key already identifies a different analysis model");
                    }
                }
                return admitted;
            }
        }

        if (requirementIds == null || requirementIds.isEmpty()) {
            throw PortfolioException.validation("At least one requirement is required for analysis");
        }

        List<ProjectRequirement> requirements = requirementIds.stream()
                .filter(Objects::nonNull)
                .distinct()
                .map(id -> requirementRepository
                        .findByIdAndProjectIdAndScopeKey(id, projectId, scopeKey)
                        .orElseThrow(() -> PortfolioException.notFound(
                                "Requirement " + id + " was not found in project " + projectId)))
                .sorted(Comparator.comparing(ProjectRequirement::getRequirementKey))
                .toList();
        if (requirements.isEmpty()) {
            throw PortfolioException.validation("At least one valid requirement is required for analysis");
        }

        Instant now = Instant.now();
        RequirementAnalysisJob job = new RequirementAnalysisJob(
                UUID.randomUUID().toString(),
                project,
                normalizedIdempotency,
                provider != null && !provider.isBlank() ? provider.strip() : null,
                maxArchitectureNodes,
                PortfolioScope.username(username, context),
                PortfolioScope.workspaceId(context),
                requirements.size(),
                now);
        var language = com.taxonomy.analysis.service.AnalysisLanguageContext.resolveCurrentRequest(requestedLanguage);
        if (language != null) job.recordAnalysisLanguage(language);
        job.recordAnalysisReasonLength(currentReasonLength());
        var items = requirements.stream().map(requirement -> new RequirementAnalysisJobItem(
                job, requirement, resolveVersion(requirement, requestedVersionId))).toList();
        var targets = items.stream().map(item -> new ProjectProviderBinding.Target(
                item.getRequirementId(), item.getRequirementVersionId())).toList();
        var invocation = currentProvider(projectId, targets, provider, username, context);
        if (invocation != null) job.bindProvider(invocation.id(), invocation.binding());
        var model = com.taxonomy.analysis.usecase.AnalysisRequestModelAdmission.capture(admissionModels, context,
                selection == null ? null : selection.expectedCommit(), selection == null ? null : selection.expectedSemanticRevision(),
                com.taxonomy.dto.AnalysisScope.orDefault(selection == null ? null : selection.scope()));
        if (model != null) {
            job.recordAdmittedModel(jsonCodec.write(model));
        } else if (expectsModel || candidateReview) {
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT,
                    "The requested analysis scope requires a recorded model");
        }
        if (candidateReview) {
            long started = System.nanoTime();
            for (var item : items) {
                var cohort = candidateAdmission.capturePortfolio(item.getRequirementVersion().getText(), model, context,
                        model.scope(), job.getRequestedBy(), projectId, item.getRequirementId());
                item.recordCandidateCohort(jsonCodec.write(Objects.requireNonNull(cohort)));
            }
            log.debug("Admitted candidate cohorts for {} items in {} ms",
                    items.size(), java.time.Duration.ofNanos(System.nanoTime() - started).toMillis());
        }
        jobRepository.save(job);
        itemRepository.saveAll(items);
        return toJobView(job);
    }

    record Invocation(String id, com.taxonomy.extension.api.plugin.PluginInvocation binding) {}

    Invocation currentProvider(Long projectId, List<ProjectProviderBinding.Target> targets, String provider,
            String username, WorkspaceContext context) {
        var bound = providerBinding.admittedProvider(projectId, targets, provider, username, context);
        if (bound.isPresent()) return new Invocation(bound.get(), null);
        if (providerConfiguration == null) return null;
        if (providerConfiguration.isScenarioReplay(provider))
            throw new PortfolioException(PortfolioException.Kind.VALIDATION, "PROVIDER_REQUIRES_PROJECT_BINDING",
                    "Provider " + provider.strip() + " is available only to a project bound to it", null);
        String admitted = providerConfiguration.isMockMode() ? "MOCK" : provider == null || provider.isBlank()
                ? providerConfiguration.getActiveProviderId().value() : provider.strip().toUpperCase(java.util.Locale.ROOT);
        return new Invocation(admitted, providerConfiguration.captureProviderBinding(admitted));
    }

    AnalysisReasonLength currentReasonLength() {
        return analysisSettings == null ? AnalysisReasonLength.STANDARD
                : AnalysisReasonLength.fromValue(analysisSettings.getString("analysis.reason-length", "standard"));
    }

    /** Verification runs on a coordinator thread. Its authority is the persisted first pass. */
    @Transactional
    public AnalysisJobView createOrReuseVerificationPass(Long projectId, Long requirementId, CopilotOperationKey key,
                                                         String username, WorkspaceContext context) {
        if (key.pass() == 1) throw new IllegalArgumentException("A verification pass must follow the first pass");
        String scopeKey = PortfolioScope.key(username, context);
        var project = projectRepository.lockForAnalysisAdmission(projectId, scopeKey)
                .orElseThrow(() -> PortfolioException.notFound("Project not found: " + projectId));
        var first = jobRepository.findByProjectIdAndScopeKeyAndIdempotencyKey(projectId, scopeKey, key.forPass(1).value())
                .orElseThrow(() -> PortfolioException.notFound("First Copilot pass not found"));
        var source = itemRepository.findByJobIdAndProjectIdAndScopeKeyAndRequirementId(
                        first.getId(), projectId, scopeKey, requirementId)
                .orElseThrow(() -> PortfolioException.conflict("First Copilot pass does not admit this requirement"));
        var existing = jobRepository.findByProjectIdAndScopeKeyAndIdempotencyKey(projectId, scopeKey, key.value());
        if (existing.isPresent()) return toJobView(existing.get());

        requireRetainedProviderBinding(projectId, first.getId(), first.getProvider(),
                List.of(new ProjectProviderBinding.Target(requirementId, source.getRequirementVersionId())), username, context);
        var job = new RequirementAnalysisJob(UUID.randomUUID().toString(), project, key.value(), first.getProvider(),
                first.getMaxArchitectureNodes(), first.getRequestedBy(), first.getWorkspaceId(), 1, Instant.now());
        job.bindProvider(first.getProvider(), first.getProviderBinding());
        if (first.getAnalysisLanguage() != null) job.recordAnalysisLanguage(first.getAnalysisLanguage());
        if (first.getAnalysisReasonLength() != null) job.recordAnalysisReasonLength(first.getAnalysisReasonLength());
        if (first.getAdmittedModelJson() != null) job.recordAdmittedModel(first.getAdmittedModelJson());
        jobRepository.save(job);
        var verification = new RequirementAnalysisJobItem(job, source.getRequirement(), source.getRequirementVersion());
        if (source.getCandidateCohortJson() != null) verification.recordCandidateCohort(source.getCandidateCohortJson());
        itemRepository.save(verification);
        return toJobView(job);
    }

    @Transactional(readOnly = true)
    public com.taxonomy.dto.AnalysisModelBinding admittedModel(String jobId, Long projectId, String username,
                                                               WorkspaceContext context) {
        var job = requireJob(jobId, projectId, PortfolioScope.key(username, context));
        return jsonCodec.read(job.getAdmittedModelJson(), com.taxonomy.dto.AnalysisModelBinding.class);
    }

    @Transactional
    public void markJobRunning(String jobId, Long projectId, String scopeKey) {
        var job = requireJobForUpdate(jobId, projectId, scopeKey);
        if (job.getStatus() != AnalysisStatus.CANCELLED) {
            job.markRunning(Instant.now());
        }
    }

    @Transactional
    public RequirementAnalysisJobItem markItemRunning(Long itemId,
                                                      String jobId,
                                                      Long projectId,
                                                      String scopeKey) {
        RequirementAnalysisJobItem item = requireItem(itemId, jobId, projectId, scopeKey);
        item.markRunning(Instant.now());
        return item;
    }

    @Transactional
    public SnapshotSummary persistSnapshot(Long itemId,
                                           String jobId,
                                           Long projectId,
                                           String scopeKey,
                                           String snapshotId,
                                           String analysisSessionId,
                                           AnalysisResult analysis,
                                           GapAnalysisView gaps,
                                           PatternDetectionView patterns,
                                           ArchitectureRecommendation recommendation,
                                           String provider,
                                           String modelName,
                                           String promptFingerprint,
                                           String taxonomyFingerprint,
                                           String username,
                                           WorkspaceContext context,
                                           long durationMs) {
        String exactScope = requireRequestScope(scopeKey, username, context);
        RequirementAnalysisJobItem item = requireItem(
                itemId, jobId, projectId, exactScope);
        RequirementAnalysisJob job = item.getJob();
        ProjectRequirement requirement = requirementRepository.findByIdAndProjectIdAndScopeKeyForUpdate(
                        item.getRequirementId(), projectId, exactScope)
                .orElseThrow(() -> PortfolioException.notFound("Requirement not found: " + item.getRequirementId()));
        AnalysisStatus status = analysisStatus(analysis);
        if (status != AnalysisStatus.SUCCESS && status != AnalysisStatus.PARTIAL) {
            throw PortfolioException.validation("Only successful or partial analyses can create snapshots");
        }

        FragmentProposalScope.validate(analysis, () -> item.getRequirementVersion().getText());
        ViewContext viewContext = analysis.getViewContext();
        RequirementAnalysisSnapshot snapshot = new RequirementAnalysisSnapshot(
                snapshotId,
                job.getProject(),
                requirement,
                item.getRequirementVersion(),
                job,
                status,
                analysisSessionId,
                provider,
                modelName,
                promptFingerprint,
                taxonomyFingerprint,
                PortfolioScope.workspaceId(context),
                viewContext != null ? viewContext.basedOnBranch() : PortfolioScope.branch(context),
                viewContext != null ? viewContext.basedOnCommit() : null,
                PortfolioScope.username(username, context),
                Instant.now(),
                durationMs,
                analysis.getWarnings() != null ? analysis.getWarnings().size() : 0,
                diagnosticPreview(analysis.getErrorMessage()),
                PortfolioAnalysisPayloads.store(jsonCodec.write(analysis), packedWrites),
                jsonCodec.write(gaps),
                jsonCodec.write(patterns),
                jsonCodec.write(recommendation));
        // Assigned snapshot IDs make save merge the entity. Mapping inserts must reference
        // the managed return, avoiding a transient FK check that rereads all four CLOBs.
        snapshot = snapshotRepository.save(snapshot);
        persistElementMappings(snapshot, analysis);
        persistRelationMappings(snapshot, analysis);
        linkHypotheses(
                analysisSessionId,
                job.getProjectId(),
                requirement.getId(),
                snapshotId,
                context);

        // A historical result is archived even if another version became current during analysis.
        if (Objects.equals(item.getRequirementVersionId(), requirement.getCurrentVersionId())) {
            requirement.pointToAnalysis(snapshotId, Instant.now());
            requirementRepository.save(requirement);
        }
        item.complete(status, snapshotId, Instant.now(),
                status == AnalysisStatus.PARTIAL ? partialDiagnostic(analysis) : null);
        return toSnapshotSummary(snapshot);
    }

    @Transactional
    public void failItem(Long itemId,
                         String jobId,
                         Long projectId,
                         String scopeKey,
                         Throwable failure) {
        RequirementAnalysisJobItem item = requireItem(
                itemId, jobId, projectId, scopeKey);
        item.fail(safeFailureMessage(failure), Instant.now());
    }

    @Transactional
    public AnalysisJobView completeJob(String jobId,
                                       Long projectId,
                                       String scopeKey) {
        String exactScope = requireScope(scopeKey);
        RequirementAnalysisJob job = requireJobForUpdate(jobId, projectId, exactScope);
        if (job.getStatus() == AnalysisStatus.CANCELLED) {
            return toJobView(job);
        }
        List<RequirementAnalysisJobItem> items = itemRepository
                .findByJobIdAndProjectIdAndScopeKeyOrderByRequirementRequirementKeyAsc(
                        jobId, projectId, exactScope);
        int successful = (int) items.stream()
                .filter(item -> item.getStatus() == AnalysisStatus.SUCCESS)
                .count();
        int partial = (int) items.stream()
                .filter(item -> item.getStatus() == AnalysisStatus.PARTIAL)
                .count();
        int failed = (int) items.stream()
                .filter(item -> item.getStatus() == AnalysisStatus.FAILED)
                .count();
        String errors = items.stream()
                .filter(item -> item.getErrorMessage() != null && !item.getErrorMessage().isBlank())
                .map(item -> item.getRequirement().getRequirementKey() + ": " + item.getErrorMessage())
                .collect(Collectors.joining(" | "));
        job.complete(successful, partial, failed,
                errors.isBlank() ? null : diagnosticPreview(errors), Instant.now());
        return toJobView(job);
    }

    @Transactional
    public AnalysisJobView prepareFailedItemsForRetry(String jobId,
                                                      Long projectId,
                                                      String username,
                                                      WorkspaceContext context) {
        String scopeKey = PortfolioScope.key(username, context);
        RequirementAnalysisJob job = requireScopedJob(
                jobId, projectId, username, context);
        List<RequirementAnalysisJobItem> failedItems = itemRepository
                .findByJobIdAndProjectIdAndScopeKeyAndStatusOrderByRequirementRequirementKeyAsc(
                        jobId, projectId, scopeKey, AnalysisStatus.FAILED);
        if (failedItems.isEmpty()) {
            throw PortfolioException.conflict("Analysis job has no failed items to retry: " + jobId);
        }
        requireRetryProviderBinding(job, failedItems, username, context);
        for (RequirementAnalysisJobItem item : failedItems) {
            item.prepareRetry(item.getRequirementVersion());
        }
        job.markRunning(Instant.now());
        return toJobView(job);
    }

    /** A retry keeps its admitted inputs and must still be allowed by the project's current provider binding. */
    void requireRetryProviderBinding(RequirementAnalysisJob job, List<RequirementAnalysisJobItem> items,
                                     String username, WorkspaceContext context) {
        var admittedTargets = items.stream().map(item -> new ProjectProviderBinding.Target(
                item.getRequirementId(), item.getRequirementVersionId())).toList();
        requireRetainedProviderBinding(job.getProjectId(), job.getId(), job.getProvider(), admittedTargets, username, context);
        var currentTargets = items.stream().map(item -> new ProjectProviderBinding.Target(
                item.getRequirementId(), item.getRequirement().getCurrentVersionId())).toList();
        if (!currentTargets.equals(admittedTargets)) {
            requireRetainedProviderBinding(job.getProjectId(), job.getId(), job.getProvider(), currentTargets, username, context);
        }
    }

    /**
     * Re-admit exact requirement versions without selecting or changing the saved
     * provider. Binding implementations retain their admission lock until the
     * caller's write transaction ends.
     */
    @Transactional
    public void requireRetainedProviderBinding(Long projectId, String jobId, String recordedProvider,
            List<ProjectProviderBinding.Target> targets, String username, WorkspaceContext context) {
        var bound = providerBinding.admittedProvider(projectId, targets, null, username, context);
        if (bound.isEmpty() && providerConfiguration != null && providerConfiguration.isScenarioReplay(recordedProvider)) {
            throw new PortfolioException(PortfolioException.Kind.CONFLICT, "PROVIDER_REQUIRES_PROJECT_BINDING",
                    "Replay job " + jobId + " can continue only while its project binding is present", null);
        }
        if (bound.isPresent() && !bound.get().equalsIgnoreCase(recordedProvider)) {
            throw new PortfolioException(PortfolioException.Kind.CONFLICT, "PROVIDER_BINDING_CHANGED",
                    "Provider binding changed: job " + jobId + " records " + recordedProvider
                            + " but the project now admits " + bound.get()
                            + "; start a new analysis", null);
        }
    }

    /** A rejected read check must not mark its enclosing snapshot-read transaction rollback-only. */
    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.REQUIRES_NEW)
    public void checkRetainedProviderBindingForRead(Long projectId, String jobId, String recordedProvider,
            List<ProjectProviderBinding.Target> targets, String username, WorkspaceContext context) {
        requireRetainedProviderBinding(projectId, jobId, recordedProvider, targets, username, context);
    }

    @Transactional(readOnly = true)
    public AnalysisJobView getJob(String jobId,
                                  Long projectId,
                                  String username,
                                  WorkspaceContext context) {
        requireScopedProject(projectId, username, context);
        return requireJobView(jobId, projectId, PortfolioScope.key(username, context));
    }

    @Transactional(readOnly = true)
    public List<AnalysisJobView> listJobs(Long projectId,
                                         String username,
                                         WorkspaceContext context) {
        String scopeKey = PortfolioScope.key(username, context);
        requireScopedProject(projectId, username, context);
        return toJobViews(jobRepository.findReadRowsByProjectIdAndScopeKey(projectId, scopeKey), scopeKey);
    }

    @Transactional(readOnly = true)
    public List<AnalysisJobView> listRecentJobs(String username, WorkspaceContext context) {
        String scopeKey = PortfolioScope.key(username, context);
        String owner = PortfolioScope.username(username, context);
        // Read active jobs first: a job finishing between reads is still included exactly once.
        var active = jobRepository.findOwnedJobKeys(scopeKey, owner,
                List.of(AnalysisStatus.PENDING, AnalysisStatus.RUNNING), Pageable.unpaged());
        var finished = jobRepository.findOwnedJobKeys(scopeKey, owner,
                List.of(AnalysisStatus.SUCCESS, AnalysisStatus.FAILED, AnalysisStatus.PARTIAL, AnalysisStatus.CANCELLED),
                PageRequest.ofSize(RECENT_FINISHED_JOBS));
        var ids = Stream.concat(active.stream(), finished.stream())
                // A database collation may compare distinct owner or scope strings as equal.
                .filter(key -> owner.equals(key.requestedBy()) && scopeKey.equals(key.scopeKey()))
                .map(RequirementAnalysisJobRepository.OwnedJobKey::id)
                .distinct().toList();
        return readJobBatches(ids, scopeKey, batch -> jobRepository.findOwnedJobRows(batch, scopeKey, owner));
    }

    @Transactional(readOnly = true)
    public List<AnalysisJobView> listJobsForOperation(Long projectId, String operationId,
                                                      String username, WorkspaceContext context) {
        String scopeKey = PortfolioScope.key(username, context);
        requireScopedProject(projectId, username, context);
        List<String> keys = CopilotOperationKey.candidatesForOperation(operationId);
        if (keys.isEmpty()) return List.of();

        var canonical = jobRepository.findCanonicalOperationKeyCandidates(projectId, scopeKey, keys);
        // Directly imported keys may have leading or trailing whitespace recognized by Java's strip().
        var legacy = jobRepository.findLiteralOperationKeyCandidates(projectId, scopeKey, operationId);
        // Database collation can broaden either lookup. Verify the persisted key before reading any items.
        var ids = Stream.concat(canonical.stream(), legacy.stream())
                .filter(candidate -> CopilotOperationKey.parse(candidate.idempotencyKey())
                        .filter(key -> key.operationId().equals(operationId)).isPresent())
                .map(RequirementAnalysisJobRepository.OperationKeyCandidate::id)
                .distinct()
                .toList();
        return readJobBatches(ids, scopeKey,
                batch -> jobRepository.findReadRowsByIdsAndProjectIdAndScopeKey(batch, projectId, scopeKey));
    }

    private List<AnalysisJobView> readJobBatches(List<String> ids, String scopeKey,
                                                 Function<List<String>, List<AnalysisJobReadRow>> read) {
        if (ids.isEmpty()) return List.of();
        if (ids.size() <= MAX_JOB_IDS_PER_READ) return toJobViews(read.apply(ids), scopeKey);

        // Partition large sets of job IDs to stay under database statement bind limits.
        List<AnalysisJobReadRow> rows = new ArrayList<>();
        for (int start = 0; start < ids.size(); start += MAX_JOB_IDS_PER_READ) {
            int end = Math.min(start + MAX_JOB_IDS_PER_READ, ids.size());
            rows.addAll(read.apply(ids.subList(start, end)));
        }
        // The stable sort restores newest-job ordering and preserves SQL item ordering within each job.
        rows.sort(Comparator.comparing(AnalysisJobReadRow::createdAt).reversed());
        return toJobViews(rows, scopeKey);
    }

    private List<AnalysisJobView> toJobViews(List<AnalysisJobReadRow> rows, String scopeKey) {
        var tenant = PortfolioTenantIdentity.parse(scopeKey);
        return rows.stream()
                .collect(Collectors.groupingBy(AnalysisJobReadRow::id, LinkedHashMap::new, Collectors.toList()))
                .values().stream().map(jobRows -> toJobView(jobRows, tenant)).toList();
    }

    @Transactional(readOnly = true)
    public List<SnapshotSummary> listRequirementSnapshots(Long projectId,
                                                         Long requirementId,
                                                         String username,
                                                         WorkspaceContext context) {
        String scopeKey = PortfolioScope.key(username, context);
        requireScopedProject(projectId, username, context);
        if (!requirementRepository.existsByIdAndProjectIdAndScopeKey(requirementId, projectId, scopeKey)) {
            throw PortfolioException.notFound(
                    "Requirement " + requirementId + " was not found in project " + projectId);
        }
        return List.copyOf(snapshotRepository
                .findSummariesByRequirementIdAndProjectIdAndScopeKey(requirementId, projectId, scopeKey));
    }

    @Transactional(readOnly = true)
    public SnapshotDetail getSnapshot(Long projectId,
                                      String snapshotId,
                                      String username,
                                      WorkspaceContext context) {
        String scopeKey = PortfolioScope.key(username, context);
        requireScopedProject(projectId, username, context);
        SnapshotSummary snapshot = snapshotRepository
                .findSummaryByIdAndProjectIdAndScopeKey(snapshotId, projectId, scopeKey)
                .orElseThrow(() -> PortfolioException.notFound(
                        "Analysis snapshot not found: " + snapshotId));
        var evidence = snapshotEvidenceReader.read(projectId, snapshotId, scopeKey)
                .orElseThrow(() -> PortfolioException.notFound("Analysis snapshot not found: " + snapshotId));
        return new SnapshotDetail(snapshot, evidence.analysis(), evidence.gapAnalysis(), evidence.patternDetection(),
                evidence.recommendation(),
                List.copyOf(elementRepository.findViewsBySnapshotIdAndScopeKey(snapshot.id(), scopeKey)),
                List.copyOf(relationRepository.findViewsBySnapshotIdAndScopeKey(snapshot.id(), scopeKey)));
    }

    @Transactional(readOnly = true)
    public SnapshotSelection getSnapshotSelection(Long projectId, String snapshotId,
                                                   String username, WorkspaceContext context) {
        String scopeKey = PortfolioScope.key(username, context);
        requireScopedProject(projectId, username, context);
        return snapshotSelectionReader.read(projectId, snapshotId, scopeKey)
                .orElseThrow(() -> PortfolioException.notFound("Analysis snapshot not found: " + snapshotId));
    }

    @Transactional(readOnly = true)
    public SnapshotDiff diffSnapshots(Long projectId,
                                      String olderSnapshotId,
                                      String newerSnapshotId,
                                      String username,
                                      WorkspaceContext context) {
        String scopeKey = PortfolioScope.key(username, context);
        requireScopedProject(projectId, username, context);
        RequirementAnalysisSnapshot older = snapshotRepository
                .findByIdAndProjectIdAndScopeKey(olderSnapshotId, projectId, scopeKey)
                .orElseThrow(() -> PortfolioException.notFound(
                        "Analysis snapshot not found: " + olderSnapshotId));
        RequirementAnalysisSnapshot newer = snapshotRepository
                .findByIdAndProjectIdAndScopeKey(newerSnapshotId, projectId, scopeKey)
                .orElseThrow(() -> PortfolioException.notFound(
                        "Analysis snapshot not found: " + newerSnapshotId));
        if (!Objects.equals(older.getRequirementId(), newer.getRequirementId())) {
            throw PortfolioException.validation("Analysis snapshots must belong to the same requirement");
        }
        AnalysisResult olderAnalysis = jsonCodec.read(
                older.getAnalysisPayload(), AnalysisResult.class);
        AnalysisResult newerAnalysis = jsonCodec.read(
                newer.getAnalysisPayload(), AnalysisResult.class);

        Map<String, ScoreChange> scoreChanges =
                AnalysisScoreDiff.between(olderAnalysis, newerAnalysis);

        Set<String> oldElements = elementRepository
                .findBySnapshotIdAndScopeKeyOrderByTaxonomyRootAscNodeCodeAsc(
                        olderSnapshotId, scopeKey)
                .stream()
                .map(RequirementElementMapping::getNodeCode)
                .collect(Collectors.toCollection(TreeSet::new));
        Set<String> newElements = elementRepository
                .findBySnapshotIdAndScopeKeyOrderByTaxonomyRootAscNodeCodeAsc(
                        newerSnapshotId, scopeKey)
                .stream()
                .map(RequirementElementMapping::getNodeCode)
                .collect(Collectors.toCollection(TreeSet::new));
        Set<String> oldRelations = relationSignatures(olderSnapshotId, scopeKey);
        Set<String> newRelations = relationSignatures(newerSnapshotId, scopeKey);

        return new SnapshotDiff(
                olderSnapshotId,
                newerSnapshotId,
                scoreChanges,
                difference(newElements, oldElements),
                difference(oldElements, newElements),
                difference(newRelations, oldRelations),
                difference(oldRelations, newRelations),
                !Objects.equals(older.getTaxonomyFingerprint(), newer.getTaxonomyFingerprint()),
                !Objects.equals(older.getPromptFingerprint(), newer.getPromptFingerprint()),
                !Objects.equals(older.getProvider(), newer.getProvider()));
    }

    @Transactional
    public ElementMappingView reviewElementMapping(Long projectId,
                                                   Long mappingId,
                                                   ReviewElementMappingRequest request,
                                                   String username,
                                                   WorkspaceContext context) {
        String scopeKey = PortfolioScope.key(username, context);
        projectRepository.findByIdAndScopeKeyForUpdate(projectId, scopeKey)
                .orElseThrow(() -> PortfolioException.notFound("Project not found: " + projectId));
        if (request == null) {
            throw PortfolioException.validation("mapping review is required");
        }
        RequirementElementMapping mapping = elementRepository
                .findByIdAndScopeKeyAndSnapshotProjectId(mappingId, scopeKey, projectId)
                .orElseThrow(() -> PortfolioException.notFound(
                        "Element mapping not found: " + mappingId));
        mapping.review(
                request.reviewStatus(),
                request.actionStatus(),
                truncate(request.actionEvidence(), 2000),
                PortfolioScope.username(username, context),
                truncate(request.comment(), 2000),
                Instant.now());
        return toElementView(mapping);
    }

    @Transactional
    public RelationMappingView reviewRelationMapping(Long projectId,
                                                     Long mappingId,
                                                     ReviewRelationMappingRequest request,
                                                     String username,
                                                     WorkspaceContext context) {
        String scopeKey = PortfolioScope.key(username, context);
        projectRepository.findByIdAndScopeKeyForUpdate(projectId, scopeKey)
                .orElseThrow(() -> PortfolioException.notFound("Project not found: " + projectId));
        if (request == null) {
            throw PortfolioException.validation("mapping review is required");
        }
        RequirementRelationMapping mapping = relationRepository
                .findByIdAndScopeKeyAndSnapshotProjectId(mappingId, scopeKey, projectId)
                .orElseThrow(() -> PortfolioException.notFound(
                        "Relation mapping not found: " + mappingId));
        mapping.review(
                request.reviewStatus(),
                PortfolioScope.username(username, context),
                truncate(request.comment(), 2000),
                Instant.now());
        return toRelationView(mapping);
    }

    @Transactional(readOnly = true)
    public List<RequirementAnalysisJobItem> pendingItems(String jobId,
                                                         Long projectId,
                                                         String scopeKey) {
        String exactScope = requireScope(scopeKey);
        requireJob(jobId, projectId, exactScope);
        return itemRepository
                .findByJobIdAndProjectIdAndScopeKeyAndStatusOrderByRequirementRequirementKeyAsc(
                        jobId, projectId, exactScope, AnalysisStatus.PENDING);
    }

    private void persistElementMappings(RequirementAnalysisSnapshot snapshot,
                                        AnalysisResult analysis) {
        RequirementArchitectureView architecture = analysis.getArchitectureView();
        if (architecture == null || architecture.getIncludedElements() == null) {
            return;
        }
        List<RequirementElementMapping> mappings = architecture.getIncludedElements().stream()
                .map(element -> new RequirementElementMapping(
                        snapshot,
                        element.getNodeCode(),
                        element.getTitle(),
                        taxonomyRoot(element),
                        element.getOrigin() == NodeOrigin.FRAGMENT_PROPOSAL ? 0.0 : element.getDirectLlmScore(),
                        element.getOrigin() == NodeOrigin.FRAGMENT_PROPOSAL ? 0.0 : element.getRelevance(),
                        confidence(element),
                        mappingOrigin(element.getOrigin()),
                        element.getHierarchyPath(),
                        element.getPresenceReason() != null
                                ? element.getPresenceReason() : element.getIncludedBecause(),
                        element.isSelectedForImpact()))
                .toList();
        elementRepository.saveAll(mappings);
    }

    private void persistRelationMappings(RequirementAnalysisSnapshot snapshot,
                                         AnalysisResult analysis) {
        RequirementArchitectureView architecture = analysis.getArchitectureView();
        if (architecture == null || architecture.getIncludedRelationships() == null) {
            return;
        }
        List<RequirementRelationMapping> mappings = architecture.getIncludedRelationships().stream()
                .map(relation -> new RequirementRelationMapping(
                        snapshot,
                        relation.getSourceCode(),
                        relation.getTargetCode(),
                        relation.getRelationType(),
                        relation.getOrigin() != null
                                ? relation.getOrigin().name() : "UNKNOWN",
                        relation.getRelationCategory(),
                        relation.getOrigin() == RelationOrigin.FRAGMENT_PROPOSAL ? 0.0 : relation.getPropagatedRelevance(),
                        relation.getOrigin() == RelationOrigin.FRAGMENT_PROPOSAL ? 0.0 : relation.getConfidence(),
                        relation.getPresenceReason() != null
                                ? relation.getPresenceReason()
                                : relation.getDerivationReason()))
                .toList();
        relationRepository.saveAll(mappings);
    }

    private void linkHypotheses(String analysisSessionId,
                                Long projectId,
                                Long requirementId,
                                String snapshotId,
                                WorkspaceContext context) {
        hypothesisLinks.linkSnapshot(
                PortfolioScope.repositoryId(context), PortfolioScope.workspaceId(context),
                PortfolioScope.branch(context), analysisSessionId, projectId, requirementId, snapshotId);
    }

    private RequirementAnalysisJob requireJobForUpdate(String jobId, Long projectId, String scopeKey) {
        return jobRepository.findByIdAndProjectIdAndScopeKeyForUpdate(jobId, projectId, requireScope(scopeKey))
                .orElseThrow(() -> PortfolioException.notFound("Analysis job not found: " + jobId));
    }

    private RequirementAnalysisJob requireJob(String jobId,
                                              Long projectId,
                                              String scopeKey) {
        String exactScope = requireScope(scopeKey);
        return jobRepository.findByIdAndProjectIdAndScopeKey(
                        jobId, projectId, exactScope)
                .orElseThrow(() -> PortfolioException.notFound(
                        "Analysis job not found: " + jobId));
    }

    private RequirementAnalysisJobItem requireItem(Long itemId,
                                                   String jobId,
                                                   Long projectId,
                                                   String scopeKey) {
        String exactScope = requireScope(scopeKey);
        return itemRepository.findByIdAndJobIdAndProjectIdAndScopeKey(
                        itemId, jobId, projectId, exactScope)
                .orElseThrow(() -> PortfolioException.notFound(
                        "Analysis job item not found: " + itemId));
    }

    private RequirementAnalysisJob requireScopedJob(String jobId,
                                                    Long projectId,
                                                    String username,
                                                    WorkspaceContext context) {
        requireScopedProject(projectId, username, context);
        return requireJob(jobId, projectId, PortfolioScope.key(username, context));
    }

    private ArchitectureProject requireScopedProject(Long projectId,
                                                     String username,
                                                     WorkspaceContext context) {
        return projectRepository
                .findByIdAndScopeKey(projectId, PortfolioScope.key(username, context))
                .orElseThrow(() -> PortfolioException.notFound(
                        "Project not found: " + projectId));
    }

    private ProjectRequirement requireScopedRequirement(Long projectId,
                                                        Long requirementId,
                                                        String username,
                                                        WorkspaceContext context) {
        String scopeKey = PortfolioScope.key(username, context);
        requireScopedProject(projectId, username, context);
        return requirementRepository
                .findByIdAndProjectIdAndScopeKey(requirementId, projectId, scopeKey)
                .orElseThrow(() -> PortfolioException.notFound(
                        "Requirement " + requirementId
                                + " was not found in project " + projectId));
    }

    private ProjectRequirementVersion resolveVersion(ProjectRequirement requirement, Long requestedVersionId) {
        Long versionId = requestedVersionId == null ? requirement.getCurrentVersionId() : requestedVersionId;
        if (versionId == null) {
            throw PortfolioException.conflict(
                    "Requirement has no current text version: "
                            + requirement.getRequirementKey());
        }
        return versionRepository.findByIdAndRequirementIdAndScopeKey(
                        versionId,
                        requirement.getId(),
                        requirement.getScopeKey())
                .orElseThrow(() -> PortfolioException.notFound(
                        "Requirement version not found: " + versionId));
    }

    private AnalysisJobView toJobView(RequirementAnalysisJob job) {
        // The query also flushes pending job/item mutations in this transaction. Do not mix
        // a previously loaded job header with items read after a concurrent continuation.
        return requireJobView(job.getId(), job.getProjectId(), job.getScopeKey());
    }

    private AnalysisJobView requireJobView(String jobId, Long projectId, String scopeKey) {
        List<AnalysisJobReadRow> rows = jobRepository.findReadRowsByIdAndProjectIdAndScopeKey(
                jobId, projectId, requireScope(scopeKey));
        if (rows.isEmpty()) {
            throw PortfolioException.notFound("Analysis job not found: " + jobId);
        }
        return toJobView(rows, PortfolioTenantIdentity.parse(scopeKey));
    }

    private AnalysisJobView toJobView(List<AnalysisJobReadRow> rows, PortfolioTenantIdentity tenant) {
        AnalysisJobReadRow job = rows.getFirst();
        List<AnalysisJobItemView> items = rows.stream().filter(row -> row.itemId() != null)
                .map(row -> new AnalysisJobItemView(row.itemId(), row.requirementId(), row.requirementKey(),
                        row.requirementVersionId(), row.requirementVersionNumber(), row.itemStatus(),
                        row.snapshotId(), row.attempt(), row.itemStartedAt(), row.itemCompletedAt(), row.itemErrorMessage()))
                .toList();
        return new AnalysisJobView(
                job.id(), job.projectId(), job.status(), visibleIdempotencyKey(job.id(), job.idempotencyKey()),
                job.provider(), job.maxArchitectureNodes(), job.requestedBy(), workspaceId(tenant),
                job.createdAt(), job.startedAt(), job.completedAt(), job.totalItems(), job.successfulItems(),
                job.partialItems(), job.failedItems(), job.errorSummary(), items,
                providerBinding(job), job.analysisReasonLength(), job.analysisLanguage(), tenant.repositoryId(), tenant.branch(), job.candidateReview());
    }

    /** Derive routing from the same tenant key as the row lookup, including records with older display provenance. */
    private static String workspaceId(PortfolioTenantIdentity tenant) {
        return PortfolioTenantIdentity.CENTRAL_SCOPE.equals(tenant.workspaceScope()) ? null
                : tenant.workspaceScope().substring(PortfolioTenantIdentity.WORKSPACE_SCOPE_PREFIX.length());
    }

    private static com.taxonomy.extension.api.plugin.PluginInvocation providerBinding(AnalysisJobReadRow job) {
        if (job.providerPluginId() == null && job.providerPluginVersion() == null
                && job.providerPluginSha256() == null && job.providerConfigRevision() == null) return null;
        return new com.taxonomy.extension.api.plugin.PluginInvocation(
                new com.taxonomy.extension.api.plugin.PluginIdentity(job.providerPluginId(),
                        job.providerPluginVersion(), job.providerPluginSha256()), job.providerConfigRevision());
    }

    private SnapshotSummary toSnapshotSummary(RequirementAnalysisSnapshot snapshot) {
        return new SnapshotSummary(
                snapshot.getId(),
                snapshot.getProjectId(),
                snapshot.getRequirementId(),
                snapshot.getRequirement().getRequirementKey(),
                snapshot.getRequirementVersionId(),
                snapshot.getRequirementVersion().getVersionNumber(),
                snapshot.getJobId(),
                snapshot.getStatus(),
                snapshot.getProvider(),
                snapshot.getModelName(),
                snapshot.getTaxonomyFingerprint(),
                snapshot.getPromptFingerprint(),
                snapshot.getWorkspaceId(),
                snapshot.getBranchName(),
                snapshot.getCommitSha(),
                snapshot.getCreatedAt(),
                snapshot.getDurationMs(),
                snapshot.getWarningCount(),
                snapshot.getErrorMessage(), snapshot.getCreatedBy());
    }

    private ElementMappingView toElementView(RequirementElementMapping mapping) {
        return new ElementMappingView(
                mapping.getId(),
                mapping.getSnapshotId(),
                mapping.getNodeCode(),
                mapping.getNodeTitle(),
                mapping.getTaxonomyRoot(),
                mapping.getDirectScore(),
                mapping.getRelevance(),
                mapping.getConfidence(),
                mapping.getMappingOrigin(),
                mapping.getHierarchyPath(),
                mapping.getPresenceReason(),
                mapping.isSelectedForImpact(),
                mapping.getReviewStatus(),
                mapping.getActionStatus(),
                mapping.getActionEvidence(),
                mapping.getDecisionBy(),
                mapping.getDecisionAt(),
                mapping.getDecisionComment());
    }

    private RelationMappingView toRelationView(RequirementRelationMapping mapping) {
        return new RelationMappingView(
                mapping.getId(),
                mapping.getSnapshotId(),
                mapping.getSourceCode(),
                mapping.getTargetCode(),
                mapping.getRelationType(),
                mapping.getRelationOrigin(),
                mapping.getRelationCategory(),
                mapping.getRelevance(),
                mapping.getConfidence(),
                mapping.getPresenceReason(),
                mapping.getReviewStatus(),
                mapping.getDecisionBy(),
                mapping.getDecisionAt(),
                mapping.getDecisionComment());
    }

    private Set<String> relationSignatures(String snapshotId, String scopeKey) {
        return relationRepository
                .findBySnapshotIdAndScopeKeyOrderBySourceCodeAscTargetCodeAsc(
                        snapshotId, requireScope(scopeKey))
                .stream()
                .map(mapping -> mapping.getSourceCode() + "|" + mapping.getRelationType()
                        + "|" + mapping.getTargetCode() + "|"
                        + mapping.getRelationOrigin())
                .collect(Collectors.toCollection(TreeSet::new));
    }

    private static List<String> difference(Set<String> left, Set<String> right) {
        Set<String> result = new TreeSet<>(left);
        result.removeAll(right);
        return List.copyOf(result);
    }

    private static String partialDiagnostic(AnalysisResult analysis) {
        String error = analysis.getErrorMessage();
        if (error != null && !error.isBlank()) return diagnosticPreview(error);
        if (analysis.getWarnings() == null) return null;
        return analysis.getWarnings().stream()
                .filter(warning -> warning != null && !warning.isBlank())
                .findFirst().map(PortfolioAnalysisPersistenceService::diagnosticPreview)
                .orElse(null);
    }

    /** Both summary columns are VARCHAR(2000); never shorten the full analysis payload. */
    private static String diagnosticPreview(String message) {
        if (message == null || message.length() <= 2000) return message;
        String marker = "\n[truncated]";
        int end = 2000 - marker.length();
        if (Character.isHighSurrogate(message.charAt(end - 1))
                && Character.isLowSurrogate(message.charAt(end))) end--;
        return message.substring(0, end) + marker;
    }

    private static AnalysisStatus analysisStatus(AnalysisResult analysis) {
        if (analysis == null) return AnalysisStatus.FAILED;
        String status = analysis.getStatus();
        if ("SUCCESS".equalsIgnoreCase(status)) return AnalysisStatus.SUCCESS;
        if ("PARTIAL".equalsIgnoreCase(status)) return AnalysisStatus.PARTIAL;
        return AnalysisStatus.FAILED;
    }

    private static MappingOrigin mappingOrigin(NodeOrigin origin) {
        if (origin == null) return MappingOrigin.PROPAGATED;
        return switch (origin) {
            case DIRECT_SCORED -> MappingOrigin.DIRECT;
            case FRAGMENT_PROPOSAL -> MappingOrigin.FRAGMENT_PROPOSAL;
            case ENRICHED_LEAF -> MappingOrigin.ENRICHED;
            // The legacy query index has a coarse propagated category; exact
            // RELATION_EVIDENCE provenance remains in the immutable analysis JSON.
            case TRACE_INTERMEDIATE, PROPAGATED, SEED_CONTEXT, IMPACT_PROMOTED, RELATION_EVIDENCE, REQUIREMENT_EVIDENCE, CONDITIONAL_CONTRIBUTION ->
                    MappingOrigin.PROPAGATED;
        };
    }

    private static String taxonomyRoot(RequirementElementView element) {
        if (element.getTaxonomySheet() != null
                && !element.getTaxonomySheet().isBlank()) {
            return element.getTaxonomySheet();
        }
        String code = element.getNodeCode();
        int separator = code != null ? code.indexOf('-') : -1;
        return separator > 0 ? code.substring(0, separator) : code;
    }

    private static double confidence(RequirementElementView element) {
        if (element.getOrigin() == NodeOrigin.FRAGMENT_PROPOSAL || NodeOrigin.isRequirementEvidence(element.getOrigin())) return 0.0;
        if (element.getDirectLlmScore() > 0) {
            return Math.min(1.0,
                    Math.max(0.0, element.getDirectLlmScore() / 100.0));
        }
        return Math.min(1.0, Math.max(0.0, element.getRelevance()));
    }

    private static String normalizeIdempotencyKey(String value) {
        if (value == null || value.isBlank()) return null;
        String normalized = value.strip();
        if (normalized.length() > 160) {
            throw PortfolioException.validation(
                    "idempotencyKey exceeds 160 characters");
        }
        return normalized;
    }

    private static String visibleIdempotencyKey(String jobId, String value) {
        return value != null
                && value.equals(AUTOMATIC_IDEMPOTENCY_PREFIX + jobId)
                ? null : value;
    }

    private static String requireScope(String scopeKey) {
        if (scopeKey == null || scopeKey.isBlank()) {
            throw PortfolioException.validation(
                    "Exact analysis tenant scope is required");
        }
        return scopeKey.strip();
    }

    private static String requireRequestScope(String scopeKey,
                                              String username,
                                              WorkspaceContext context) {
        String supplied = requireScope(scopeKey);
        String requested = PortfolioScope.key(username, context);
        if (!requested.equals(supplied)) {
            throw PortfolioException.validation(
                    "Analysis tenant scope does not match the request context");
        }
        return requested;
    }

    private static String safeFailureMessage(Throwable failure) {
        if (failure == null) return "Unknown analysis failure";
        String type = failure.getClass().getSimpleName();
        String message = failure.getMessage();
        return truncate(type
                + (message != null && !message.isBlank() ? ": " + message : ""),
                2000);
    }

    private static String truncate(String value, int maximumLength) {
        if (value == null) return null;
        return value.length() <= maximumLength
                ? value : value.substring(0, maximumLength);
    }
}
