package com.taxonomy.portfolio.service;

import com.taxonomy.portfolio.dto.CopilotDtos.AiAutomationStatus;
import com.taxonomy.portfolio.dto.CopilotDtos.CopilotOperationView;
import com.taxonomy.portfolio.dto.CopilotDtos.CopilotRunRequest;
import com.taxonomy.portfolio.dto.PortfolioDtos.AnalysisJobItemView;
import com.taxonomy.portfolio.dto.PortfolioDtos.AnalysisJobView;
import com.taxonomy.portfolio.dto.PortfolioDtos.RequirementVersionView;
import com.taxonomy.portfolio.dto.PortfolioDtos.RequirementView;
import com.taxonomy.portfolio.dto.SnapshotSelection;
import com.taxonomy.portfolio.model.PortfolioTypes.AnalysisStatus;
import com.taxonomy.workspace.service.WorkspaceContext;
import com.taxonomy.workspace.service.WorkspaceActorAccess.AnalysisOwner;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;

/**
 * Server-side, persisted orchestration for one requirement Copilot operation.
 *
 * <p>Each verification pass is an ordinary tenant-bound analysis job. Operation
 * identity and pass metadata are encoded in that job's idempotency key, so a page
 * reload can reconstruct and resume the operation without browser-owned state.</p>
 */
@Service
public class CopilotAutomationService {

    private static final Logger LOGGER = LoggerFactory.getLogger(CopilotAutomationService.class);
    private static final Duration POLL_INTERVAL = Duration.ofSeconds(1);

    private final ProjectRequirementAnalysisService analysisService;
    private final ProjectPortfolioService projectService;
    private final PortfolioFingerprintService fingerprintService;
    private final AiAutomationPolicy policy;
    private final CopilotResultSelector resultSelector;
    private final CopilotResultPersistenceService resultPersistenceService;
    private final CopilotCompletionService completionService;
    private final CopilotJobControlService jobControlService;
    private final ExecutorService coordinator;
    private final ConcurrentMap<String, CompletableFuture<Void>> running = new ConcurrentHashMap<>();

    public CopilotAutomationService(
            ProjectRequirementAnalysisService analysisService,
            ProjectPortfolioService projectService,
            PortfolioFingerprintService fingerprintService,
            AiAutomationPolicy policy,
            CopilotResultSelector resultSelector,
            CopilotResultPersistenceService resultPersistenceService,
            CopilotCompletionService completionService,
            CopilotJobControlService jobControlService,
            @Qualifier("copilotAutomationExecutor") ExecutorService coordinator) {
        this.analysisService = analysisService;
        this.projectService = projectService;
        this.fingerprintService = fingerprintService;
        this.policy = policy;
        this.resultSelector = resultSelector;
        this.resultPersistenceService = resultPersistenceService;
        this.completionService = completionService;
        this.jobControlService = jobControlService;
        this.coordinator = coordinator;
    }

    public AiAutomationStatus status() {
        return policy.status();
    }

    public CopilotOperationView enqueueManual(
            Long projectId,
            Long requirementId,
            CopilotRunRequest request,
            String username,
            WorkspaceContext context) {
        return enqueue(
                projectId,
                requirementId,
                policy.manual(request),
                username,
                context,
                com.taxonomy.analysis.service.AnalysisLanguageContext.resolveCurrentRequest(request == null ? null : request.analysisLanguage()));
    }

    public Optional<CopilotOperationView> tryAutopilot(
            Long projectId,
            Long requirementId,
            String username,
            WorkspaceContext context) {
        return tryAutopilot(projectId, requirementId, username, context, null);
    }

    public Optional<CopilotOperationView> tryAutopilot(
            Long projectId,
            Long requirementId,
            String username,
            WorkspaceContext context,
            com.taxonomy.dto.AnalysisLanguage analysisLanguage) {
        if (!policy.autopilotReady()) return Optional.empty();
        return Optional.of(enqueue(
                projectId,
                requirementId,
                policy.autopilot(),
                username,
                context,
                com.taxonomy.analysis.service.AnalysisLanguageContext.resolveCurrentRequest(analysisLanguage)));
    }

    public Optional<CopilotOperationView> latestOperation(
            Long projectId,
            Long requirementId,
            String username,
            WorkspaceContext context) {
        return analysisService.listJobs(projectId, username, context).stream()
                .filter(job -> job.items() != null && job.items().stream()
                        .anyMatch(item -> Objects.equals(item.requirementId(), requirementId)))
                .map(job -> CopilotOperationKey.parse(job.idempotencyKey())
                        .map(key -> new JobWithKey(job, key)))
                .flatMap(Optional::stream)
                .filter(entry -> entry.key().pass() == 1)
                .max(Comparator.comparing(entry -> entry.job().createdAt()))
                .map(entry -> getOperation(
                        projectId,
                        entry.key().operationId(),
                        username,
                        context));
    }

    public CopilotOperationView getOperation(
            Long projectId,
            String operationId,
            String username,
            WorkspaceContext context) {
        List<JobWithKey> jobs = jobsForOperation(projectId, operationId, username, context);
        if (jobs.isEmpty()) {
            throw PortfolioException.notFound("Copilot operation not found: " + operationId);
        }
        return observedView(definition(jobs), jobs, username, context);
    }

    /** Explicitly recover orchestration and completion using the persisted run definition. */
    public CopilotOperationView resumeOperation(
            Long projectId,
            String operationId,
            String username,
            WorkspaceContext context) {
        List<JobWithKey> jobs = jobsForOperation(projectId, operationId, username, context);
        if (jobs.isEmpty()) {
            throw PortfolioException.notFound("Copilot operation not found: " + operationId);
        }
        OperationDefinition definition = definition(jobs);
        if (!operationTerminal(jobs, definition.totalPasses())) {
            schedule(definition, username, context, null, analysisService.admitOwner(username, context));
        }
        return finalizedView(definition, jobsForOperation(
                projectId, operationId, username, context), username, context);
    }

    public CopilotOperationView cancelOperation(
            Long projectId,
            String operationId,
            String username,
            WorkspaceContext context) {
        List<JobWithKey> jobs = jobsForOperation(projectId, operationId, username, context);
        if (jobs.isEmpty()) {
            throw PortfolioException.notFound("Copilot operation not found: " + operationId);
        }
        OperationDefinition definition = definition(jobs);
        Set<String> cancellationRequests = new HashSet<>();
        cancelActiveJobs(
                jobs, definition, username, context, cancellationRequests);
        List<JobWithKey> cancelled = establishCancellation(
                definition, username, context, cancellationRequests);
        return view(definition, cancelled, username, context);
    }

    private List<JobWithKey> establishCancellation(
            OperationDefinition definition,
            String username,
            WorkspaceContext context,
            Set<String> cancellationRequests) {
        int maximumAttempts = Math.max(4, definition.totalPasses() * 4);
        for (int attempt = 0; attempt < maximumAttempts; attempt++) {
            List<JobWithKey> jobs = jobsForOperation(
                    definition.projectId(), definition.operationId(), username, context);
            boolean cancellationRecorded = jobs.stream().anyMatch(entry ->
                    entry.job().status() == AnalysisStatus.CANCELLED);
            List<JobWithKey> active = jobs.stream()
                    .filter(entry -> !isTerminal(entry.job().status()))
                    .toList();

            if (cancellationRecorded) {
                if (active.isEmpty()) return jobs;
                cancelActiveJobs(
                        active, definition, username, context, cancellationRequests);
                continue;
            }

            boolean fullyTerminal = jobs.size() == definition.totalPasses()
                    && jobs.stream().allMatch(entry -> isTerminal(entry.job().status()));
            if (fullyTerminal) return jobs;

            if (!active.isEmpty()) {
                cancelActiveJobs(
                        active, definition, username, context, cancellationRequests);
                continue;
            }

            Set<Integer> persistedPasses = jobs.stream()
                    .map(entry -> entry.key().pass())
                    .collect(java.util.stream.Collectors.toSet());
            int missingPass = java.util.stream.IntStream
                    .rangeClosed(1, definition.totalPasses())
                    .filter(pass -> !persistedPasses.contains(pass))
                    .findFirst()
                    .orElse(-1);
            if (missingPass < 0) return jobs;

            try {
                AnalysisJobView marker = enqueuePass(
                        definition, missingPass, username, context);
                if (!isTerminal(marker.status())
                        && cancellationRequests.add(marker.id())) {
                    jobControlService.cancel(
                            marker.id(), definition.projectId(), username, context);
                }
            } catch (PortfolioException failure) {
                boolean markerWasPersisted = jobsForOperation(
                        definition.projectId(), definition.operationId(), username, context)
                        .stream().anyMatch(entry -> entry.key().pass() == missingPass);
                if (!markerWasPersisted) throw failure;
            }
        }
        throw PortfolioException.conflict(
                "Unable to establish an authoritative cancellation state for Copilot operation "
                        + definition.operationId());
    }

    private void cancelActiveJobs(
            List<JobWithKey> jobs,
            OperationDefinition definition,
            String username,
            WorkspaceContext context,
            Set<String> cancellationRequests) {
        jobs.stream()
                .filter(entry -> !isTerminal(entry.job().status()))
                .filter(entry -> cancellationRequests.add(entry.job().id()))
                .forEach(entry -> jobControlService.cancel(
                        entry.job().id(), definition.projectId(), username, context));
    }

    private CopilotOperationView enqueue(
            Long projectId,
            Long requirementId,
            AiAutomationPolicy.RunSettings settings,
            String username,
            WorkspaceContext context,
            com.taxonomy.dto.AnalysisLanguage language) {
        RequirementView requirement = projectService.getRequirement(
                projectId, requirementId, username, context);
        RequirementVersionView version = requirement.currentVersion();
        if (version == null || version.id() == null || version.contentHash() == null) {
            throw PortfolioException.conflict(
                    "Requirement has no immutable current version to analyze");
        }
        String operationId = operationId(
                projectId, requirement, settings, username, context, language);
        OperationDefinition definition = new OperationDefinition(
                settings.autopilot(),
                operationId,
                projectId,
                requirementId,
                settings.profile(),
                settings.provider(),
                settings.maxArchitectureNodes(),
                settings.verificationPasses(),
                settings.proposeSolutions(),
                settings.proposeProducts(), language);

        AnalysisOwner owner = analysisService.admitOwner(username, context);
        AnalysisJobView firstPass = enqueuePass(definition, 1, username, context, owner);
        schedule(definition, username, context, firstPass, owner);
        return finalizedView(definition, jobsForOperation(
                projectId, operationId, username, context), username, context);
    }

    private void schedule(
            OperationDefinition definition,
            String username,
            WorkspaceContext context,
            AnalysisJobView dispatchedFirstPass, AnalysisOwner owner) {
        String executionKey = executionKey(definition, username, context);
        while (true) {
            CompletableFuture<Void> future = new CompletableFuture<>();
            CompletableFuture<Void> existing;
            // Readers must see even an inline worker, while competing submissions wait for admission.
            synchronized (future) {
                existing = running.putIfAbsent(executionKey, future);
                if (existing == null) {
                    try {
                        coordinator.execute(() -> {
                            try {
                                execute(definition, username, context, dispatchedFirstPass, owner);
                                future.complete(null);
                            } catch (Throwable failure) {
                                LOGGER.error(
                                        "Copilot operation {} for project {} requirement {} stopped unexpectedly",
                                        definition.operationId(),
                                        definition.projectId(),
                                        definition.requirementId(),
                                        failure);
                                future.completeExceptionally(failure);
                            } finally {
                                running.remove(executionKey, future);
                            }
                        });
                    } catch (RejectedExecutionException rejected) {
                        running.remove(executionKey, future);
                        throw PortfolioException.unavailable(
                                "Copilot coordinator capacity is exhausted; the persisted operation can be resumed later",
                                rejected);
                    }
                    return;
                }
            }
            synchronized (existing) {
                if (existing.isDone() || running.get(executionKey) == existing) return;
            }
            // The previous submission rejected and removed its incomplete reservation; retry admission.
        }
    }

    private static String executionKey(
            OperationDefinition definition, String username, WorkspaceContext context) {
        return PortfolioScope.key(username, context) + "|" + definition.operationId();
    }

    private void execute(
            OperationDefinition definition,
            String username,
            WorkspaceContext context,
            AnalysisJobView dispatchedFirstPass, AnalysisOwner owner) {
        for (int pass = 1; pass <= definition.totalPasses(); pass++) {
            if (cancellationRecorded(definition, username, context)) return;

            // A new operation already dispatched its first job. Explicit recovery must
            // still dispatch a persisted PENDING job whose original worker was lost.
            AnalysisJobView job = pass == 1 && dispatchedFirstPass != null
                    ? dispatchedFirstPass
                    : enqueuePass(definition, pass, username, context, owner);
            if (cancellationRecorded(definition, username, context)) {
                if (!isTerminal(job.status())) {
                    jobControlService.cancel(
                            job.id(), definition.projectId(), username, context);
                }
                return;
            }

            AnalysisJobView terminal = awaitTerminal(
                    job.id(), definition.projectId(), username, context);
            if (terminal == null || terminal.status() == AnalysisStatus.CANCELLED) {
                return;
            }
        }
        List<JobWithKey> jobs = jobsForOperation(
                definition.projectId(), definition.operationId(), username, context);
        analysisService.checkCopilotOwner(owner, username, context);
        finalizeOperation(definition, jobs, username, context);
    }

    private boolean cancellationRecorded(
            OperationDefinition definition,
            String username,
            WorkspaceContext context) {
        return jobsForOperation(
                definition.projectId(), definition.operationId(), username, context)
                .stream().anyMatch(entry ->
                        entry.job().status() == AnalysisStatus.CANCELLED);
    }

    private AnalysisJobView enqueuePass(
            OperationDefinition definition,
            int pass,
            String username,
            WorkspaceContext context) {
        return enqueuePass(definition, pass, username, context, analysisService.admitOwner(username, context));
    }

    private AnalysisJobView enqueuePass(OperationDefinition definition, int pass, String username,
                                        WorkspaceContext context, AnalysisOwner owner) {
        CopilotOperationKey key = definition.key(pass);
        try (var language = com.taxonomy.analysis.service.AnalysisLanguageContext.open(definition.analysisLanguage())) {
            if (owner != null) {
                return analysisService.enqueueAdmittedPass(definition.projectId(), definition.requirementId(), key,
                        definition.provider(), definition.maxArchitectureNodes(), username, context, owner);
            }
            if (pass > 1) {
                return analysisService.enqueueVerificationPass(
                        definition.projectId(), definition.requirementId(), key, username, context);
            }
            return analysisService.enqueueRequirement(
                    definition.projectId(), definition.requirementId(), definition.provider(),
                    definition.maxArchitectureNodes(), key.value(), username, context);
        }
    }

    private AnalysisJobView awaitTerminal(
            String jobId,
            Long projectId,
            String username,
            WorkspaceContext context) {
        Instant deadline = Instant.now().plus(policy.maximumRuntime());
        while (Instant.now().isBefore(deadline)) {
            AnalysisJobView job = analysisService.getJob(
                    jobId, projectId, username, context);
            if (isTerminal(job.status())) return job;
            try {
                Thread.sleep(POLL_INTERVAL);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return null;
            }
        }
        LOGGER.warn("Copilot coordinator stopped waiting for job {} after {} seconds; "
                        + "the persisted job remains recoverable",
                jobId, policy.maximumRuntime().toSeconds());
        return null;
    }

    private void finalizeOperation(
            OperationDefinition definition,
            List<JobWithKey> jobs,
            String username,
            WorkspaceContext context) {
        OperationDefinition persistedDefinition = definition(jobs);
        if (!persistedDefinition.equals(definition)) {
            throw PortfolioException.conflict(
                    "Copilot operation identity changed while the operation was running");
        }
        if (!operationTerminal(jobs, definition.totalPasses())) return;
        if (jobs.stream().anyMatch(entry ->
                entry.job().status() == AnalysisStatus.CANCELLED)) {
            LOGGER.info(
                    "Copilot operation {} was cancelled; completed immutable snapshots remain archived without promotion",
                    definition.operationId());
            return;
        }
        List<SnapshotSelection> snapshots = new ArrayList<>();
        for (JobWithKey entry : jobs) {
            for (AnalysisJobItemView item : entry.job().items()) {
                if (item.snapshotId() != null
                        && (item.status() == AnalysisStatus.SUCCESS || item.status() == AnalysisStatus.PARTIAL)) {
                    snapshots.add(analysisService.getSnapshotSelection(
                            definition.projectId(), item.snapshotId(), username, context));
                }
            }
        }
        resultSelector.selectForOperation(snapshots).ifPresent(best -> {
            String selected = resultPersistenceService.selectCurrentSnapshot(
                    definition.projectId(),
                    definition.requirementId(),
                    best.id(),
                    jobs.stream().map(JobWithKey::job).toList(),
                    username,
                    context);
            if (selected == null) return;
            completionService.enrich(
                    definition.projectId(),
                    username,
                    context,
                    definition.proposeSolutions(),
                    definition.proposeProducts());
        });
    }

    /** Finalize the exact job snapshot returned by an explicit start or resume request. */
    private CopilotOperationView finalizedView(
            OperationDefinition definition,
            List<JobWithKey> jobs,
            String username,
            WorkspaceContext context) {
        finalizeOperation(definition, jobs, username, context);
        return view(definition, jobs, username, context);
    }

    private CopilotOperationView view(
            OperationDefinition definition,
            List<JobWithKey> entries,
            String username,
            WorkspaceContext context) {
        return view(definition, entries, username, context,
                aggregateStatus(entries, definition.totalPasses()));
    }

    /** Observe completion only after this process's coordinator has finished finalization. */
    private CopilotOperationView observedView(
            OperationDefinition definition,
            List<JobWithKey> entries,
            String username,
            WorkspaceContext context) {
        AnalysisStatus status = aggregateStatus(entries, definition.totalPasses());
        if (status != AnalysisStatus.CANCELLED && isTerminal(status)) {
            CompletableFuture<Void> execution = running.get(executionKey(definition, username, context));
            if (execution != null && !execution.isDone()) status = AnalysisStatus.RUNNING;
        }
        return view(definition, entries, username, context, status);
    }

    private CopilotOperationView view(
            OperationDefinition definition,
            List<JobWithKey> entries,
            String username,
            WorkspaceContext context,
            AnalysisStatus status) {
        OperationDefinition persistedDefinition = definition(entries);
        if (!persistedDefinition.equals(definition)) {
            throw PortfolioException.conflict(
                    "Copilot operation identity changed while rendering its status");
        }
        List<JobWithKey> ordered = entries.stream()
                .sorted(Comparator.comparingInt(entry -> entry.key().pass()))
                .toList();
        List<AnalysisJobView> jobs = ordered.stream().map(JobWithKey::job).toList();
        int completed = (int) jobs.stream().filter(CopilotAutomationService::hasAnalysisResult).count();
        Set<String> snapshots = new LinkedHashSet<>();
        for (AnalysisJobView job : jobs) {
            job.items().stream().map(AnalysisJobItemView::snapshotId)
                    .filter(Objects::nonNull).forEach(snapshots::add);
        }
        String current = projectService.getRequirement(
                definition.projectId(), definition.requirementId(), username, context)
                .currentAnalysisSnapshotId();
        String selected = snapshots.contains(current) ? current : null;
        return new CopilotOperationView(
                definition.operationId(),
                definition.projectId(),
                definition.requirementId(),
                definition.profile(),
                policy.costPolicy(),
                definition.autopilot(),
                definition.provider(),
                definition.maxArchitectureNodes(),
                definition.totalPasses(),
                completed,
                status,
                definition.proposeSolutions(),
                definition.proposeProducts(),
                selected,
                message(status, completed, definition.totalPasses()),
                jobs,
                automaticSteps(definition),
                AiAutomationPolicy.HUMAN_REVIEW_REQUIRED);
    }

    private List<JobWithKey> jobsForOperation(
            Long projectId,
            String operationId,
            String username,
            WorkspaceContext context) {
        return analysisService.listJobsForOperation(projectId, operationId, username, context).stream()
                .map(job -> CopilotOperationKey.parse(job.idempotencyKey())
                        .map(key -> new JobWithKey(job, key)))
                .flatMap(Optional::stream)
                .filter(entry -> entry.key().operationId().equals(operationId))
                .sorted(Comparator.comparingInt(entry -> entry.key().pass()))
                .toList();
    }

    private static OperationDefinition definition(List<JobWithKey> jobs) {
        if (jobs == null || jobs.isEmpty()) {
            throw PortfolioException.conflict(
                    "Copilot operation contains no persisted analysis job");
        }
        JobWithKey first = jobs.getFirst();
        AnalysisJobItemView firstItem = onlyItem(first.job());
        CopilotOperationKey key = first.key();
        OperationDefinition expected = new OperationDefinition(
                key.autopilot(),
                key.operationId(),
                first.job().projectId(),
                firstItem.requirementId(),
                key.profile(),
                first.job().provider(),
                first.job().maxArchitectureNodes(),
                key.totalPasses(),
                key.proposeSolutions(),
                key.proposeProducts(), first.job().analysisLanguage());
        Set<Integer> passes = new HashSet<>();

        for (JobWithKey entry : jobs) {
            AnalysisJobView job = entry.job();
            AnalysisJobItemView item = onlyItem(job);
            CopilotOperationKey candidate = entry.key();
            boolean consistent = candidate.operationId().equals(expected.operationId())
                    && candidate.totalPasses() == expected.totalPasses()
                    && candidate.profile() == expected.profile()
                    && candidate.autopilot() == expected.autopilot()
                    && candidate.proposeSolutions() == expected.proposeSolutions()
                    && candidate.proposeProducts() == expected.proposeProducts()
                    && Objects.equals(job.projectId(), expected.projectId())
                    && Objects.equals(item.requirementId(), expected.requirementId())
                    && Objects.equals(job.provider(), expected.provider())
                    && job.maxArchitectureNodes() == expected.maxArchitectureNodes()
                    && job.analysisLanguage() == expected.analysisLanguage();
            if (!consistent) {
                throw PortfolioException.conflict(
                        "Copilot operation metadata is inconsistent across analysis jobs");
            }
            if (!passes.add(candidate.pass())) {
                throw PortfolioException.conflict(
                        "Copilot operation contains duplicate pass " + candidate.pass());
            }
        }
        return expected;
    }

    private static AnalysisJobItemView onlyItem(AnalysisJobView job) {
        if (job.items() == null || job.items().size() != 1) {
            throw PortfolioException.conflict(
                    "Every Copilot analysis pass must contain exactly one requirement item");
        }
        AnalysisJobItemView item = job.items().getFirst();
        if (item == null || item.requirementId() == null) {
            throw PortfolioException.conflict(
                    "Copilot analysis job contains no requirement identity");
        }
        return item;
    }

    private String operationId(
            Long projectId,
            RequirementView requirement,
            AiAutomationPolicy.RunSettings settings,
            String username,
            WorkspaceContext context,
            com.taxonomy.dto.AnalysisLanguage language) {
        RequirementVersionView version = requirement.currentVersion();
        String material = String.join("\n",
                PortfolioScope.key(username, context),
                String.valueOf(projectId),
                String.valueOf(requirement.id()),
                String.valueOf(version.id()),
                version.contentHash(),
                fingerprintService.taxonomyFingerprint(),
                fingerprintService.promptFingerprint(),
                settings.provider(),
                String.valueOf(settings.maxArchitectureNodes()),
                settings.profile().name(),
                String.valueOf(settings.verificationPasses()),
                String.valueOf(settings.proposeSolutions()),
                String.valueOf(settings.proposeProducts()),
                settings.force() ? UUID.randomUUID().toString() : "stable");
        if (language != null) material += "\n" + com.taxonomy.analysis.service.AnalysisLanguageContext.POLICY + "\n" + language.value();
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256")
                            .digest(material.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }

    private static AnalysisStatus aggregateStatus(
            List<JobWithKey> jobs,
            int expectedPasses) {
        if (jobs.stream().anyMatch(entry -> entry.job().status() == AnalysisStatus.CANCELLED)) {
            return AnalysisStatus.CANCELLED;
        }
        if (jobs.stream().anyMatch(entry -> entry.job().status() == AnalysisStatus.RUNNING)) {
            return AnalysisStatus.RUNNING;
        }
        if (jobs.stream().anyMatch(entry -> entry.job().status() == AnalysisStatus.PENDING)) {
            return AnalysisStatus.PENDING;
        }
        if (jobs.size() < expectedPasses) return AnalysisStatus.PENDING;
        long success = jobs.stream()
                .filter(entry -> entry.job().status() == AnalysisStatus.SUCCESS).count();
        long partial = jobs.stream()
                .filter(entry -> entry.job().status() == AnalysisStatus.PARTIAL).count();
        long failed = jobs.stream()
                .filter(entry -> entry.job().status() == AnalysisStatus.FAILED).count();
        if (success == expectedPasses) return AnalysisStatus.SUCCESS;
        if (success > 0 || partial > 0) return AnalysisStatus.PARTIAL;
        if (failed == expectedPasses) return AnalysisStatus.FAILED;
        return AnalysisStatus.PENDING;
    }

    private static boolean operationTerminal(List<JobWithKey> jobs, int expectedPasses) {
        if (jobs.stream().anyMatch(entry -> entry.job().status() == AnalysisStatus.CANCELLED)) {
            return true;
        }
        return jobs.size() == expectedPasses
                && jobs.stream().allMatch(entry -> isTerminal(entry.job().status()));
    }

    private static boolean isTerminal(AnalysisStatus status) {
        return status == AnalysisStatus.SUCCESS
                || status == AnalysisStatus.PARTIAL
                || status == AnalysisStatus.FAILED
                || status == AnalysisStatus.CANCELLED;
    }

    /** A stopped attempt is not a completed verification pass without an analysis result. */
    private static boolean hasAnalysisResult(AnalysisJobView job) {
        if (job.status() == AnalysisStatus.SUCCESS || job.status() == AnalysisStatus.PARTIAL) return true;
        // Cancellation after an item was durably completed keeps that result archived.
        // In-flight continuations may carry an older snapshot, so require a terminal item too.
        return isTerminal(job.status()) && job.items().stream().anyMatch(item ->
                item.snapshotId() != null
                        && (item.status() == AnalysisStatus.SUCCESS || item.status() == AnalysisStatus.PARTIAL));
    }

    private static String message(AnalysisStatus status, int completed, int total) {
        return switch (status) {
            case PENDING -> "Copilot is queued (" + completed + "/" + total + " passes complete).";
            case RUNNING -> completed == total
                    ? "Copilot is finalizing the recorded analysis results."
                    : "Copilot is analyzing the requirement (" + completed + "/" + total
                            + " passes complete). If execution was interrupted, check the item's journal recovery; "
                            + "a live claim must expire and uncertain provider attempts need an explicit decision.";
            case SUCCESS -> "Full analysis is complete and ready for human review.";
            case PARTIAL -> "Analysis completed with partial results; review warnings and failed passes.";
            case FAILED -> "All Copilot passes failed. The persisted jobs can be retried safely.";
            case CANCELLED -> "Copilot was cancelled. Completed immutable snapshots remain available.";
        };
    }

    private static List<String> automaticSteps(OperationDefinition definition) {
        List<String> steps = new ArrayList<>(AiAutomationPolicy.AUTOMATIC_STEPS.subList(0, 6));
        if (definition.proposeSolutions()) {
            steps.add(AiAutomationPolicy.AUTOMATIC_STEPS.get(6));
        }
        if (definition.proposeProducts()) {
            steps.add(AiAutomationPolicy.AUTOMATIC_STEPS.get(7));
        }
        return List.copyOf(steps);
    }

    private record JobWithKey(AnalysisJobView job, CopilotOperationKey key) {
    }

    private record OperationDefinition(
            boolean autopilot,
            String operationId,
            Long projectId,
            Long requirementId,
            com.taxonomy.portfolio.model.AnalysisAutomationProfile profile,
            String provider,
            int maxArchitectureNodes,
            int totalPasses,
            boolean proposeSolutions,
            boolean proposeProducts,
            com.taxonomy.dto.AnalysisLanguage analysisLanguage) {

        CopilotOperationKey key(int pass) {
            return new CopilotOperationKey(
                    autopilot,
                    operationId,
                    pass,
                    totalPasses,
                    profile,
                    proposeSolutions,
                    proposeProducts);
        }
    }
}
