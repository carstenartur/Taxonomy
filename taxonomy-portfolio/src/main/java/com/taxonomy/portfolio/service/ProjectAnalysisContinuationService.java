package com.taxonomy.portfolio.service;

import com.taxonomy.analysis.recovery.AnalysisContinuationService;
import com.taxonomy.analysis.service.AnalysisStoppedException.Reason;
import com.taxonomy.dto.AnalysisRequest;
import com.taxonomy.dto.AnalysisResult;
import com.taxonomy.portfolio.dto.PortfolioDtos.AnalysisContinuationView;
import com.taxonomy.portfolio.dto.PortfolioDtos.AnalysisJobView;
import com.taxonomy.portfolio.dto.PortfolioDtos.ContinueAnalysisRequest;
import com.taxonomy.portfolio.model.PortfolioTypes.AnalysisStatus;
import com.taxonomy.portfolio.model.RequirementAnalysisJobItem;
import com.taxonomy.portfolio.model.SnapshotReference;
import com.taxonomy.portfolio.repository.AnalysisContinuationReadRow;
import com.taxonomy.portfolio.repository.ProjectRequirementRepository;
import com.taxonomy.portfolio.repository.RequirementAnalysisJobItemRepository;
import com.taxonomy.portfolio.repository.RequirementAnalysisJobRepository;
import com.taxonomy.portfolio.repository.RequirementAnalysisSnapshotRepository;
import com.taxonomy.workspace.service.WorkspaceActorAccess.AnalysisOwner;
import com.taxonomy.workspace.service.WorkspaceContext;
import com.taxonomy.workspace.service.WorkspaceManager;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Bridges existing project claims to the durable question journal. A new budget
 * requires a separate, revision-bound user action; verification jobs never share
 * a journal. Provider work is performed after these short transactions return.
 */
@Service
public class ProjectAnalysisContinuationService {
    private com.taxonomy.workspace.service.WorkspaceActorAccess workspaceActors =
            com.taxonomy.workspace.service.WorkspaceActorAccess.unavailable();

    @org.springframework.beans.factory.annotation.Autowired
    void configureWorkspaceActors(com.taxonomy.workspace.service.WorkspaceActorAccess actors) {
        this.workspaceActors = java.util.Objects.requireNonNull(actors);
    }

    private static final Set<String> BUDGETS = Set.of("CALL_BUDGET", "TOTAL_CALL_BUDGET", "SOURCE_LIMIT", "WORK_LIMIT");
    private static final java.util.regex.Pattern PREPARED_SUBSET = java.util.regex.Pattern.compile(
            "PREPARED_ROUTE_SUBSET ([^\\s\\[\\]]+) (?:OUTGOING|INCOMING) [A-Z_]+ [A-Z_]+: unassessed candidates "
                    + "\\[[^\\s\\[\\],]+(?:, [^\\s\\[\\],]+)*\\]");

    private final AnalysisContinuationService continuations;
    private final WorkspaceManager workspaces;
    private final ProjectPortfolioService projects;
    private final PortfolioAnalysisPersistenceService persistence;
    private final RequirementAnalysisJobRepository jobs;
    private final RequirementAnalysisJobItemRepository items;
    private final ProjectRequirementRepository requirements;
    private final RequirementAnalysisSnapshotRepository snapshots;
    private final PortfolioSnapshotEvidenceReader evidence;
    private final String transport;
    @org.springframework.beans.factory.annotation.Autowired
    private PortfolioDecisionBasis reuseBasis;

    public ProjectAnalysisContinuationService(AnalysisContinuationService continuations,
            WorkspaceManager workspaces, ProjectPortfolioService projects, PortfolioAnalysisPersistenceService persistence,
            RequirementAnalysisJobRepository jobs, RequirementAnalysisJobItemRepository items,
            ProjectRequirementRepository requirements, RequirementAnalysisSnapshotRepository snapshots,
            PortfolioSnapshotEvidenceReader evidence, @Value("${taxonomy.analysis.transport.mode:local}") String transport) {
        this.continuations = continuations;
        this.workspaces = workspaces;
        this.projects = projects;
        this.persistence = persistence;
        this.jobs = jobs;
        this.items = items;
        this.requirements = requirements;
        this.snapshots = snapshots;
        this.evidence = evidence;
        this.transport = transport;
    }

    @Transactional
    public AnalysisContinuationView read(String jobId, Long projectId, Long itemId,
            String username, WorkspaceContext context) {
        projects.requireProject(projectId, username, context);
        var item = items.findContinuationReadRow(itemId, jobId, projectId, PortfolioScope.key(username, context))
                .orElseThrow(() -> PortfolioException.notFound("Analysis item not found: " + itemId));
        return view(item, username, context);
    }

    /** Locks the existing item; its prior snapshot is the durable continuation instruction. */
    @Transactional
    public void prepare(String jobId, Long projectId, Long itemId, ContinueAnalysisRequest request,
            String username, WorkspaceContext context) {
        if (request == null || request.snapshotId() == null || request.snapshotId().isBlank()
                || request.continuationVersion() == null || request.continuationVersion() < 0) {
            throw PortfolioException.validation("snapshotId and continuationVersion are required");
        }
        projects.requireProject(projectId, username, context);
        String scope = PortfolioScope.key(username, context);
        var item = requireItem(jobId, projectId, itemId, scope, true);
        // Lock the current immutable-version pointer as well as the item generation.
        requirements.findByIdAndProjectIdAndScopeKeyForUpdate(item.getRequirementId(), projectId, scope)
                .orElseThrow(() -> PortfolioException.notFound("Requirement not found"));
        var eligibility = view(item, username, context, false);
        if (!eligibility.available()) throw PortfolioException.conflict(eligibility.reason());
        if (!Objects.equals(request.snapshotId(), eligibility.snapshotId())
                || !Objects.equals(request.continuationVersion(), eligibility.continuationVersion())) {
            throw PortfolioException.conflict("A newer analysis revision exists; refresh before continuing");
        }
        requireProviderBinding(item, username, context);
        item.prepareBudgetContinuation();
        item.getJob().markPending();
    }

    /** Capture before the request returns; background execution has no interactive login. */
    AnalysisOwner admitOwner(String username, WorkspaceContext context) {
        if (context == null || context.workspaceId() == null || !Objects.equals(username, context.username()))
            return null;
        var workspace = workspaces.getWorkspaceById(context.workspaceId());
        if (workspace == null || workspace.isShared() || workspace.isArchived() || !Objects.equals(username, workspace.getUsername()))
            return null;
        return workspaceActors.admitAnalysisOwner(username, workspace);
    }

    void checkOwner(AnalysisOwner owner, String username, WorkspaceContext context) {
        if (owner == null) return;
        var workspace = workspaces.getWorkspaceById(context.workspaceId());
        if (workspace == null || workspace.isArchived() || workspace.isShared() || !owner.owns(username, workspace)) {
            throw PortfolioException.notFound("Analysis workspace not found");
        }
    }

    /**
     * Local only: opening a local session would otherwise bypass the configured
     * cluster executor. Existing Artemis analyses remain on their original path.
     */
    @Transactional
    public AnalysisContinuationService.Execution begin(PortfolioAnalysisWorkQueue.WorkItem work,
            AnalysisJobView job, String username, WorkspaceContext context, com.taxonomy.dto.AnalysisModelBinding admittedModel,
            AnalysisOwner owner) {
        checkOwner(owner, username, context);
        String limitation = scopeLimitation(context, owner != null);
        if (work.continuationSnapshotId() == null && limitation != null) return null;
        if (limitation != null) throw PortfolioException.conflict(limitation);

        String scope = PortfolioScope.key(username, context);
        if (!Objects.equals(scope, work.scopeKey())) throw PortfolioException.notFound("Analysis item not found");
        var item = requireItem(work.jobId(), work.projectId(), work.itemId(), scope, false);
        if (item.getStatus() != AnalysisStatus.RUNNING || item.getJob().getStatus() == AnalysisStatus.CANCELLED
                || item.getAttempt() != work.attempt()
                || !Objects.equals(item.getRequirementVersionId(), work.requirementVersionId())) {
            throw PortfolioException.conflict("Analysis work item claim is no longer active");
        }
        AnalysisRequest request = new AnalysisRequest();
        request.setBusinessText(work.requirementText());
        if (admittedModel != null) request.setAnalysisScope(admittedModel.scope());
        request.setIncludeArchitectureView(true);
        request.setMaxArchitectureNodes(job.maxArchitectureNodes());
        request.setProvider(job.provider());
        request.setAnalysisLanguage(job.analysisLanguage());
        request.setAnalysisReasonLength(job.analysisReasonLength() == null
                ? com.taxonomy.dto.AnalysisReasonLength.STANDARD : job.analysisReasonLength());
        request.setResumable(true);
        if (work.continuationSnapshotId() == null) {
            // Stable for the claimed attempt, distinct across retries and independent passes.
            request.setContinuationId(journalId(scope, work.jobId(), work.itemId(), work.requirementVersionId(), work.attempt()));
            request.setContinuationAction("START");
        } else {
            var snapshot = requireSnapshot(item, work.continuationSnapshotId());
            if (!Objects.equals(item.getSnapshotId(), snapshot.getId())) {
                throw PortfolioException.conflict("The requirement version or continuation snapshot changed");
            }
            var saved = requireContinuationInputs(item, snapshot.getId());
            if (!canResumeVersion(saved, work.requirementVersionId(), item.getRequirement().getCurrentVersionId())) {
                throw PortfolioException.conflict("The requirement version or continuation snapshot changed");
            }
            String problem = evidenceProblem(saved);
            if (problem == null) problem = journalProblem(saved, username, context, owner);
            if (problem != null) throw PortfolioException.conflict(problem);
            requireProviderBinding(item, username, context);
            rejectCancelledOperation(item);
            request.setContinuationId(saved.recovery().id());
            request.setContinuationVersion(saved.recovery().version());
            request.setContinuationAction("CONTINUE");
        }
        String decisions = null;
        if (reuseBasis != null && work.continuationSnapshotId() == null) {
            try {
                if (reuseBasis.hasStableModel(job.provider()))
                    decisions = reuseBasis.record(item.getRequirementVersion(), job.provider(), context);
            } catch (RuntimeException unavailable) {
                org.slf4j.LoggerFactory.getLogger(getClass()).warn("Snapshot reuse evidence unavailable for item {}", item.getId(), unavailable);
            }
        }
        return continuations.beginPortfolio(request, username, context, job.maxArchitectureNodes(), admittedModel, owner,
                new AnalysisContinuationService.PortfolioAdmission(work.candidateCohort(), job.provider(), job.providerBinding(), decisions));
    }

    private AnalysisContinuationView view(AnalysisContinuationReadRow item, String username, WorkspaceContext context) {
        String problem = scopeLimitation(username, context);
        ContinuationPolicyInputs.Recovery recovery = null;
        if (item.snapshotId() == null) {
            problem = problem == null ? "This item has no saved partial snapshot" : problem;
        } else {
            var saved = requireContinuationInputs(item);
            recovery = saved == null ? null : saved.recovery();
            if (problem == null) problem = evidenceProblem(saved);
            if (problem == null && !canResumeVersion(saved, item.requirementVersionId(), item.currentRequirementVersionId()))
                problem = "The requirement version changed; start a new analysis for the current version";
            if (problem == null) {
                var durable = continuations.read(recovery.id(), username, context);
                if (durable.recovery().version() != recovery.version())
                    problem = "A newer continuation revision exists; this snapshot cannot authorize another cycle";
                else problem = evidenceProblem(ContinuationPolicyInputs.from(durable.result()));
                if (problem == null) problem = journalProblem(saved, username, context, workspaceActors::owns);
            }
        }
        if (problem == null && (item.itemStatus() != AnalysisStatus.PARTIAL
                || item.jobStatus() == AnalysisStatus.CANCELLED))
            problem = "Only a stopped PARTIAL item can be continued";
        if (problem == null && cancelledOperation(item.idempotencyKey(), item.projectId(), item.scopeKey()))
            problem = "The Copilot operation was cancelled";
        if (problem == null) {
            try {
                persistence.checkRetainedProviderBindingForRead(item.projectId(), item.jobId(), item.provider(),
                        java.util.List.of(new ProjectProviderBinding.Target(item.requirementId(), item.requirementVersionId())),
                        username, context);
            } catch (PortfolioException rejected) {
                problem = rejected.getMessage();
            }
        }
        return new AnalysisContinuationView(item.snapshotId(), item.requirementVersionId(),
                recovery == null ? null : recovery.id(), recovery == null ? null : recovery.version(),
                recovery == null ? null : recovery.state(), problem == null,
                problem == null ? "The saved analysis stopped at a budget limit. Continue one further bounded cycle; accepted open questions remain open." : problem);
    }

    private AnalysisContinuationView view(RequirementAnalysisJobItem item, String username, WorkspaceContext context,
            boolean checkProviderForRead) {
        String problem = scopeLimitation(username, context);
        ContinuationPolicyInputs.Recovery recovery = null;
        if (item.getSnapshotId() == null) {
            problem = problem == null ? "This item has no saved partial snapshot" : problem;
        } else {
            var snapshot = requireSnapshot(item, item.getSnapshotId());
            var saved = requireContinuationInputs(item, snapshot.getId());
            recovery = saved == null ? null : saved.recovery();
            if (problem == null) problem = evidenceProblem(saved);
            if (problem == null && !canResumeVersion(saved, item.getRequirementVersionId(), item.getRequirement().getCurrentVersionId()))
                problem = "The requirement version changed; start a new analysis for the current version";
            if (problem == null) {
                var durable = continuations.read(recovery.id(), username, context);
                if (durable.recovery().version() != recovery.version())
                    problem = "A newer continuation revision exists; this snapshot cannot authorize another cycle";
                else problem = evidenceProblem(ContinuationPolicyInputs.from(durable.result()));
                if (problem == null) problem = journalProblem(saved, username, context, workspaceActors::owns);
            }
        }
        if (problem == null && (item.getStatus() != AnalysisStatus.PARTIAL
                || item.getJob().getStatus() == AnalysisStatus.CANCELLED))
            problem = "Only a stopped PARTIAL item can be continued";
        if (problem == null && cancelledOperation(item)) problem = "The Copilot operation was cancelled";
        if (problem == null && checkProviderForRead) {
            try {
                persistence.checkRetainedProviderBindingForRead(item.getProjectId(), item.getJobId(),
                        item.getJob().getProvider(), providerTargets(item), username, context);
            } catch (PortfolioException rejected) {
                problem = rejected.getMessage();
            }
        }
        return new AnalysisContinuationView(item.getSnapshotId(), item.getRequirementVersionId(),
                recovery == null ? null : recovery.id(), recovery == null ? null : recovery.version(),
                recovery == null ? null : recovery.state(), problem == null,
                problem == null ? "The saved analysis stopped at a budget limit. Continue one further bounded cycle; accepted open questions remain open." : problem);
    }

    /** The scoped snapshot read has already matched its immutable version to this job item. */
    static boolean canResumeVersion(ContinuationPolicyInputs saved, Long itemVersion, Long currentVersion) {
        return Objects.equals(itemVersion, currentVersion)
                || (itemVersion != null && saved != null && saved.modelBound());
    }

    private void requireProviderBinding(RequirementAnalysisJobItem item, String username, WorkspaceContext context) {
        persistence.requireRetainedProviderBinding(item.getProjectId(), item.getJobId(), item.getJob().getProvider(),
                providerTargets(item), username, context);
    }

    private static java.util.List<ProjectProviderBinding.Target> providerTargets(RequirementAnalysisJobItem item) {
        return java.util.List.of(new ProjectProviderBinding.Target(item.getRequirementId(), item.getRequirementVersionId()));
    }

    private String journalProblem(ContinuationPolicyInputs analysis, String username, WorkspaceContext context, AnalysisOwner owner) {
        String id = analysis.recovery().id();
        String funding = continuations.portfolioRelationFundingProblem(id, username, context, owner, analysis.relation().budget());
        if (funding != null) return funding;
        var functional = analysis.functional();
        return continuations.hasBlockingBudgetQuestions(id, username, context, owner,
                functional == null ? null : functional.sourceSha256(),
                functional == null ? java.util.List.of() : functional.clarifications())
                ? "Failed, unassessed or uncertain provider questions require their own decision" : null;
    }

    private String scopeLimitation(String username, WorkspaceContext context) {
        var workspace = context == null || context.workspaceId() == null ? null : workspaces.getWorkspaceById(context.workspaceId());
        boolean owned = workspace != null && !workspace.isShared() && !workspace.isArchived()
                && Objects.equals(username, context.username()) && workspaceActors.owns(username, workspace);
        return scopeLimitation(context, owned);
    }

    private String scopeLimitation(WorkspaceContext context, boolean owned) {
        if (!"local".equalsIgnoreCase(transport))
            return "Budget continuation is available only for local execution; Artemis continuation is not supported on this project path";
        if (context == null || context.workspaceId() == null)
            return "Budget continuation requires an owned workspace";
        return owned ? null : "Budget continuation requires the original owned, active workspace";
    }

    /** Execution limits can advance while accepted clarifications remain open and unchanged. */
    static String budgetProblem(AnalysisResult analysis) {
        return budgetProblemForInputs(ContinuationPolicyInputs.from(analysis));
    }

    static String budgetProblemForInputs(ContinuationPolicyInputs analysis) {
        String problem = evidenceProblem(analysis);
        if (problem != null) return problem;
        var budget = analysis.relation().budget();
        return budget == null ? null : AnalysisContinuationService.relationFundingProblem(
                budget.spentCalls(), budget.callsPerSlice(), budget.maxTotalCalls());
    }

    /** Identifies an immutable budget instruction; the live journal still owns claims, decisions and funding. */
    static boolean executionBudgetStopped(ContinuationPolicyInputs analysis) {
        return evidenceProblem(analysis) == null;
    }

    private static String evidenceProblem(ContinuationPolicyInputs analysis) {
        if (analysis == null || !"PARTIAL".equals(analysis.status()) || analysis.recovery() == null)
            return "This snapshot has no resumable partial analysis";
        if (memoryStopped(analysis))
            return "de".equals(LocaleContextHolder.getLocale().getLanguage())
                    ? "MEMORY_PRESSURE: Der Speicherschutz hat die Analyse angehalten. Prüfen Sie nach der Entlastung des Servers das Fragenjournal dieses Teilstands."
                    : "MEMORY_PRESSURE: The memory guard stopped the analysis. Once server memory is available, review the question journal for this snapshot.";
        var recovery = analysis.recovery();
        if (!"STOPPED".equals(recovery.state()) || recovery.openQuestions().stream().anyMatch(question ->
                !recordedClarification(question) && !recordedFunctionalClarification(analysis, question)))
            return "Failed, unassessed or cancelled assessments require their own decision; budget continuation is unavailable";
        var report = analysis.relation();
        // The local deadline stops before further work. Its typed report cause must accompany
        // deferred batches; a provider timeout or an isolated display message cannot grant calls.
        boolean timeBudgetStop = report != null && Reason.TIME_LIMIT.matches(report.stopReason())
                && report.unfinished().stream().anyMatch(ProjectAnalysisContinuationService::interruptedWorkWithoutQuestion);
        boolean callBudgetStop = report != null && Reason.CALL_BUDGET.matches(report.stopReason())
                && report.unfinished().stream().anyMatch(work -> budgetReason(work.reason()) || interruptedWorkWithoutQuestion(work));
        boolean relationClarifications = recovery.openQuestions().stream()
                .anyMatch(ProjectAnalysisContinuationService::recordedClarification);
        if (analysis.errorMessage() != null && !analysis.errorMessage().isBlank()
                && !analysis.errorMessage().startsWith("RELATION_SEARCH_PARTIAL:")
                && !(timeBudgetStop && Reason.TIME_LIMIT.matches(analysis.errorMessage()))
                && !(callBudgetStop && Reason.CALL_BUDGET.matches(analysis.errorMessage())))
            return "The analysis has another partial-result cause; budget continuation cannot replace that recovery decision";
        if (analysis.warnings() != null && analysis.warnings().stream().anyMatch(warning ->
                warning.startsWith("ARCHITECTURE_VIEW_INCOMPLETE:") || warning.startsWith("RELATION_EVALUATION_FAILED:")
                        || java.util.Arrays.stream(Reason.values())
                                .filter(reason -> !timeBudgetStop || reason != Reason.TIME_LIMIT)
                                .filter(reason -> reason != Reason.CALL_BUDGET)
                                .anyMatch(reason -> warning.startsWith(reason.name() + ":"))))
            return "The analysis contains an interruption or projection failure in addition to its budget stop";
        if (report == null || !report.stopReason().isBlank() && !budgetReason(report.stopReason()) && !timeBudgetStop
                || !relationClarifications && report.sources().stream().anyMatch(source -> hasText(source.question()))
                || report.unfinished().stream().anyMatch(work -> !budgetReason(work.reason())
                        && !((timeBudgetStop || callBudgetStop) && interruptedWorkWithoutQuestion(work))
                        && !(relationClarifications && "UNRESOLVED".equals(work.reason()) && hasText(work.question())))
                || report.warnings().stream().anyMatch(warning -> !budgetWarning(warning)
                        && !preparedSubsetWarning(report, warning)
                        && !(relationClarifications && sourceClarificationWarning(report, warning))))
            return "This partial result contains an interruption or unaccepted evidence that needs a separate recovery decision";
        boolean stopped = timeBudgetStop || budgetReason(report.stopReason())
                || report.unfinished().stream().anyMatch(work -> budgetReason(work.reason()))
                || report.warnings().stream().anyMatch(ProjectAnalysisContinuationService::budgetWarning);
        return stopped ? null : "No resumable execution budget stop is recorded";
    }

    private static boolean interruptedWorkWithoutQuestion(ContinuationPolicyInputs.Unfinished work) {
        return "INTERRUPTED".equals(work.reason()) && !hasText(work.question());
    }

    private static boolean recordedClarification(ContinuationPolicyInputs.OpenQuestion question) {
        String prefix = "RELATION_UNRESOLVED:";
        return com.taxonomy.analysis.recovery.AnalysisCheckpointSession.isRelationQuestion(question.key())
                && !question.skipped() && !question.outcomeUncertain() && question.error() != null
                && question.error().startsWith(prefix) && !question.error().substring(prefix.length()).isBlank();
    }

    /** Candidate only: journalProblem additionally validates every real F checkpoint against this exact snapshot evidence. */
    private static boolean recordedFunctionalClarification(ContinuationPolicyInputs analysis, ContinuationPolicyInputs.OpenQuestion question) {
        var functional = analysis.functional();
        return functional != null && !functional.clarifications().isEmpty() && analysis.relation() != null
                && functional.sourceSha256().equals(analysis.relation().originalSha256())
                && com.taxonomy.analysis.recovery.AnalysisCheckpointSession.isFunctionalQuestion(question.key())
                && !question.skipped() && !question.outcomeUncertain() && question.error() != null
                && question.error().startsWith("FUNCTIONAL_DESIGN_UNRESOLVED:");
    }

    private static boolean sourceClarificationWarning(ContinuationPolicyInputs.RelationEvidence report, String warning) {
        return report.sources().stream().anyMatch(source -> hasText(source.question())
                && warning.equals("SOURCE_UNRESOLVED " + Objects.requireNonNull(source.nodeId()) + ": " + source.question()));
    }

    /** A recorded historical scope gap stays open while independent, budget-deferred work advances. */
    private static boolean preparedSubsetWarning(ContinuationPolicyInputs.RelationEvidence report, String warning) {
        if (warning == null) return false;
        var match = PREPARED_SUBSET.matcher(warning);
        return match.matches() && report.sources().stream()
                .anyMatch(source -> Objects.equals(source.nodeId(), match.group(1)));
    }

    private static boolean hasText(String value) { return value != null && !value.isBlank(); }

    private static boolean budgetReason(String reason) {
        return reason != null && BUDGETS.stream().anyMatch(code -> reason.equals(code) || reason.startsWith(code + ":"));
    }

    private static boolean budgetWarning(String warning) {
        if (budgetReason(warning)) return true;
        // A source batch can retain a deferred, never-sent corrective question.
        int separator = warning == null ? -1 : warning.indexOf("]: ");
        return warning != null && warning.startsWith("INVALID_SOURCE_RESPONSE [") && separator >= 0
                && budgetReason(warning.substring(separator + 3));
    }

    private RequirementAnalysisJobItem requireItem(String jobId, Long projectId, Long itemId,
            String scope, boolean lock) {
        return (lock ? items.findClaimForUpdate(itemId, jobId, projectId, scope)
                : items.findByIdAndJobIdAndProjectIdAndScopeKey(itemId, jobId, projectId, scope))
                .orElseThrow(() -> PortfolioException.notFound("Analysis item not found: " + itemId));
    }

    /** Stable per original claimed attempt; explicit recovery is the only cross-attempt handoff. */
    static String journalId(String scope, String jobId, Long itemId, Long versionId, int attempt) {
        String identity = String.join("\n", scope, jobId, itemId.toString(), versionId.toString(), Integer.toString(attempt));
        return UUID.nameUUIDFromBytes(identity.getBytes(StandardCharsets.UTF_8)).toString();
    }

    private SnapshotReference requireSnapshot(RequirementAnalysisJobItem item, String snapshotId) {
        var snapshot = snapshots.findReferenceByIdAndProjectIdAndScopeKey(snapshotId, item.getProjectId(), item.getScopeKey())
                .orElseThrow(() -> PortfolioException.notFound("Analysis snapshot not found"));
        if (!Objects.equals(snapshot.getJobId(), item.getJobId())
                || !Objects.equals(snapshot.getRequirementId(), item.getRequirementId())
                || !Objects.equals(snapshot.getRequirementVersionId(), item.getRequirementVersionId()))
            throw PortfolioException.conflict("The snapshot belongs to another analysis item or requirement version");
        return snapshot;
    }

    private boolean cancelledOperation(RequirementAnalysisJobItem item) {
        return cancelledOperation(item.getJob().getIdempotencyKey(), item.getProjectId(), item.getScopeKey());
    }

    private boolean cancelledOperation(String idempotencyKey, Long projectId, String scopeKey) {
        var operation = CopilotOperationKey.parse(idempotencyKey);
        return operation.isPresent() && jobs.findByProjectIdAndScopeKeyOrderByCreatedAtDesc(projectId, scopeKey)
                .stream().filter(job -> job.getStatus() == AnalysisStatus.CANCELLED)
                .anyMatch(job -> CopilotOperationKey.parse(job.getIdempotencyKey())
                        .map(key -> key.operationId().equals(operation.get().operationId())).orElse(false));
    }

    private ContinuationPolicyInputs requireContinuationInputs(AnalysisContinuationReadRow item) {
        if (item.matchedSnapshotId() == null) throw PortfolioException.notFound("Analysis snapshot not found");
        if (!Objects.equals(item.snapshotJobId(), item.jobId())
                || !Objects.equals(item.snapshotRequirementId(), item.requirementId())
                || !Objects.equals(item.snapshotRequirementVersionId(), item.requirementVersionId()))
            throw PortfolioException.conflict("The snapshot belongs to another analysis item or requirement version");
        return evidence.readContinuation(item.projectId(), item.snapshotId(), item.scopeKey(), item.jobId(),
                        item.requirementId(), item.requirementVersionId())
                .orElseThrow(() -> PortfolioException.notFound("Analysis snapshot not found")).inputs();
    }

    static boolean memoryStopped(ContinuationPolicyInputs saved) {
        return saved != null && "PARTIAL".equals(saved.status()) && saved.recovery() != null
                && (Reason.MEMORY_PRESSURE.matches(saved.errorMessage())
                    || saved.relation() != null && Reason.MEMORY_PRESSURE.matches(saved.relation().stopReason()));
    }

    ContinuationPolicyInputs requireContinuationInputs(RequirementAnalysisJobItem item, String snapshotId) {
        return evidence.readContinuation(item.getProjectId(), snapshotId, item.getScopeKey(), item.getJobId(),
                        item.getRequirementId(), item.getRequirementVersionId())
                .orElseThrow(() -> PortfolioException.notFound("Analysis snapshot not found")).inputs();
    }

    void rejectCancelledOperation(RequirementAnalysisJobItem item) {
        if (cancelledOperation(item)) throw PortfolioException.conflict("The Copilot operation was cancelled");
    }
}
