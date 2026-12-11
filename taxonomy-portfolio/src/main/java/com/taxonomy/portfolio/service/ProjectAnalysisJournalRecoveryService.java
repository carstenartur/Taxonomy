package com.taxonomy.portfolio.service;

import com.taxonomy.analysis.recovery.AnalysisContinuationService;
import com.taxonomy.analysis.recovery.AnalysisContinuationStore;
import com.taxonomy.dto.AnalysisModelBinding;
import com.taxonomy.dto.AnalysisRequest;
import com.taxonomy.dto.AnalysisScope;
import com.taxonomy.portfolio.dto.PortfolioDtos.*;
import com.taxonomy.portfolio.model.PortfolioAnalysisRecoveryReceipt;
import com.taxonomy.portfolio.model.PortfolioTypes.AnalysisStatus;
import com.taxonomy.portfolio.model.RequirementAnalysisJobItem;
import com.taxonomy.portfolio.repository.*;
import com.taxonomy.workspace.service.WorkspaceActorAccess.AnalysisOwner;
import com.taxonomy.workspace.service.WorkspaceContext;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.*;

/** Explicit portfolio handoff to accepted questions from an interrupted, exact-source journal. */
@Service
public class ProjectAnalysisJournalRecoveryService {
    public record Claimed(PortfolioAnalysisWorkQueue.WorkItem work, AnalysisContinuationService.Execution execution) { }

    private static final String SNAPSHOT_DECISION = "This item has a saved snapshot; use its snapshot continuation decision";
    private final ProjectPortfolioService projects;
    private final PortfolioAnalysisPersistenceService persistence;
    private final RequirementAnalysisJobRepository jobs;
    private final RequirementAnalysisJobItemRepository items;
    private final PortfolioAnalysisRecoveryReceiptRepository receipts;
    private final ProjectAnalysisContinuationService portfolio;
    private final AnalysisContinuationService continuations;
    private final AnalysisContinuationStore journals;
    private final PortfolioJsonCodec json;
    private final String transport;
    private final TransactionTemplate rollbackCleanup;
    private final TransactionTemplate journalObservation;

    public ProjectAnalysisJournalRecoveryService(ProjectPortfolioService projects, PortfolioAnalysisPersistenceService persistence,
            RequirementAnalysisJobRepository jobs, RequirementAnalysisJobItemRepository items,
            PortfolioAnalysisRecoveryReceiptRepository receipts, ProjectAnalysisContinuationService portfolio,
            AnalysisContinuationService continuations, AnalysisContinuationStore journals, PortfolioJsonCodec json,
            PlatformTransactionManager transactions,
            @Value("${taxonomy.analysis.transport.mode:local}") String transport) {
        this.projects = projects; this.persistence = persistence; this.jobs = jobs; this.items = items;
        this.receipts = receipts; this.portfolio = portfolio; this.continuations = continuations;
        this.journals = journals; this.json = json; this.transport = transport;
        rollbackCleanup = new TransactionTemplate(transactions);
        rollbackCleanup.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        journalObservation = new TransactionTemplate(transactions);
        journalObservation.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Transactional
    public AnalysisJournalRecoveryView read(String jobId, Long projectId, Long itemId,
            String username, WorkspaceContext context, AnalysisOwner owner) {
        projects.requireProject(projectId, username, context);
        var item = item(jobId, projectId, itemId, PortfolioScope.key(username, context), false);
        String limitation = ownerProblem(username, context, owner);
        if (limitation != null) return unavailable(item, limitation);
        var saved = snapshotInputs(item);
        if (item.getSnapshotId() != null && !recoverableSnapshot(item, saved))
            return unavailable(item, SNAPSHOT_DECISION);
        AnalysisContinuationStore.Snapshot source;
        // A worker may have been interrupted before creating its journal. The
        // store's expected 404 must not mark this enclosing observation rollback-only.
        // Keep admission/claim lookups in their existing joined transactions.
        try { source = journalObservation.execute(status -> source(item, context, saved)); }
        catch (ResponseStatusException absent) {
            if (absent.getStatusCode().value() != 404) throw absent;
            return unavailable(item, "This attempt has no retained local question journal; ordinary retry remains available");
        }
        String problem = problem(item, saved, source, username, context, owner);
        var next = receipt(item, Math.addExact(item.getAttempt(), 1));
        boolean queued = next != null && "QUEUED".equals(next.getState());
        var actions = problem == null ? actions(source) : List.<String>of();
        if (problem == null && actions.isEmpty()) problem = "This journal has no supported recovery decision";
        if (queued) problem = "A reviewed recovery decision is queued; no replacement worker has been admitted yet";
        String reason = problem == null
                ? "Recover the original requirement using retained answers; uncertain provider attempts require an explicit question decision"
                : problem;
        if (!queued && next != null && "REJECTED".equals(next.getState()))
            reason = "The last recovery admission was rejected: " + next.getErrorMessage() + ". " + reason;
        return new AnalysisJournalRecoveryView(item.getId(), item.getAttempt(), item.getRequirementVersionId(),
                source.recovery().id(), source.recovery().version(), source.recovery().state(), problem == null,
                queued, reason, queued ? List.of() : actions, source.recovery().openQuestions());
    }

    /** Only records intent. The worker atomically acquires both generations before any provider call. */
    @Transactional
    public void prepare(String jobId, Long projectId, Long itemId, RecoverAnalysisRequest request,
            String username, WorkspaceContext context, AnalysisOwner owner) {
        projects.requireProject(projectId, username, context);
        requireOwner(username, context, owner);
        String scope = PortfolioScope.key(username, context);
        lockJob(jobId, projectId, scope);
        var item = item(jobId, projectId, itemId, scope, true);
        var saved = snapshotInputs(item);
        var source = source(item, context, saved);
        requireIdentity(item, source, request);
        String problem = problem(item, saved, source, username, context, owner);
        if (problem != null) throw PortfolioException.conflict(problem);
        validateDecision(source, request);
        requireProvider(item, username, context);
        String decision = json.write(request);
        var receipt = receipt(item, Math.addExact(item.getAttempt(), 1));
        if (receipt == null) receipts.save(new PortfolioAnalysisRecoveryReceipt(item, source.recovery().id(), decision));
        else if ("QUEUED".equals(receipt.getState()) && decision.equals(receipt.getDecisionJson())) { /* lost-response replay */ }
        else if ("REJECTED".equals(receipt.getState())) receipt.queue(decision);
        else throw PortfolioException.conflict("A different recovery decision is already queued; observe its result before deciding again");
        item.getJob().markPending();
    }

    @Transactional(readOnly = true)
    public List<String> pending(String jobId, Long projectId, String scope) {
        return receipts.findByJobIdAndProjectIdAndScopeKeyAndStateOrderByCreatedAtAsc(jobId, projectId, scope, "QUEUED")
                .stream().map(PortfolioAnalysisRecoveryReceipt::getId).toList();
    }

    /** Runs on the worker thread: journal session, portfolio attempt and receipt commit as one handoff. */
    @Transactional
    public Claimed claim(String receiptId, AnalysisJobView job, String username, WorkspaceContext context,
            AnalysisModelBinding model, AnalysisOwner owner) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()
                || !TransactionSynchronizationManager.isSynchronizationActive())
            throw new IllegalStateException("A journal handoff requires an active synchronized transaction");
        requireOwner(username, context, owner);
        String scope = PortfolioScope.key(username, context);
        lockJob(job.id(), job.projectId(), scope);
        var receipt = receipts.findByIdAndJobIdAndProjectIdAndScopeKey(receiptId, job.id(), job.projectId(), scope)
                .orElseThrow(() -> PortfolioException.notFound("Recovery decision not found"));
        if (!"QUEUED".equals(receipt.getState())) return null;
        var item = item(job.id(), job.projectId(), receipt.getItemId(), scope, true);
        requireReceiptSource(receipt, item);
        var saved = snapshotInputs(item);
        var source = source(item, context, saved);
        var decision = json.read(receipt.getDecisionJson(), RecoverAnalysisRequest.class);
        requireIdentity(item, source, decision);
        String problem = problem(item, saved, source, username, context, owner);
        if (problem != null) throw PortfolioException.conflict(problem);
        validateDecision(source, decision);
        requireProvider(item, username, context);
        if (!Objects.equals(source.request().getModelBinding(), model))
            throw PortfolioException.conflict("The retained model differs from the admitted job model");

        // The same immutable version is deliberate, even if the requirement's current pointer advanced.
        // A failed beginPortfolio rolls this increment back together with the journal transaction.
        item.prepareRetry(item.getRequirementVersion());
        item.markRunning(Instant.now());
        if (item.getJob().getStatus() != AnalysisStatus.RUNNING) item.getJob().markRunning(Instant.now());
        var work = new PortfolioAnalysisWorkQueue.WorkItem(item.getId(), item.getJobId(), item.getProjectId(), scope,
                item.getRequirementId(), item.getRequirement().getRequirementKey(), item.getRequirementVersionId(),
                item.getRequirementVersion().getVersionNumber(), item.getRequirementVersion().getText(), item.getAttempt(),
                null, json.readCandidateCohort(item.getCandidateCohortJson()));
        var request = new AnalysisRequest();
        request.setBusinessText(work.requirementText());
        request.setIncludeArchitectureView(true); request.setMaxArchitectureNodes(job.maxArchitectureNodes());
        request.setProvider(job.provider()); request.setAnalysisLanguage(job.analysisLanguage());
        request.setAnalysisReasonLength(job.analysisReasonLength() == null
                ? com.taxonomy.dto.AnalysisReasonLength.STANDARD : job.analysisReasonLength());
        request.setAnalysisScope(model == null ? AnalysisScope.full() : model.scope());
        request.setResumable(true); request.setContinuationId(decision.continuationId());
        request.setContinuationVersion(decision.continuationVersion()); request.setContinuationAction(decision.action());
        request.setContinuationQuestions(decision.questions());
        var execution = continuations.beginPortfolio(request, username, context, job.maxArchitectureNodes(), model, owner,
                new AnalysisContinuationService.PortfolioAdmission(work.candidateCohort(), job.provider(), job.providerBinding()));
        // The caller receives Claimed only after the transaction proxy commits. A failure
        // during flush/commit would otherwise strand this thread-local journal without a
        // caller-owned guard. A completed JPA transaction remains bound during afterCompletion,
        // so settlement must use a fresh transaction. The rolled-back token cannot change the
        // retained journal; Execution.close also clears the local session before settlement.
        TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    @Override public void afterCompletion(int status) {
                        if (status == STATUS_COMMITTED) return;
                        boolean[] closed = {false};
                        try {
                            rollbackCleanup.executeWithoutResult(ignored -> {
                                closed[0] = true;
                                execution.close();
                            });
                        } finally {
                            // Even a failure to open the cleanup transaction must release the
                            // worker-local session; durable settlement still uses its own token fence.
                            if (!closed[0]) execution.close();
                        }
                    }
                });
        receipt.claimed();
        return new Claimed(work, execution);
    }

    @Transactional
    public void rejected(String receiptId, String jobId, Long projectId, String scope, String reason) {
        lockJob(jobId, projectId, scope);
        receipts.findByIdAndJobIdAndProjectIdAndScopeKey(receiptId, jobId, projectId, scope)
                .ifPresent(receipt -> receipt.reject(reason));
    }

    private ContinuationPolicyInputs snapshotInputs(RequirementAnalysisJobItem item) {
        return item.getSnapshotId() == null ? null : portfolio.requireContinuationInputs(item, item.getSnapshotId());
    }

    private AnalysisContinuationStore.Snapshot source(RequirementAnalysisJobItem item, WorkspaceContext context,
            ContinuationPolicyInputs saved) {
        // A budget continuation increments the portfolio attempt while retaining the original journal.
        if (item.getSnapshotId() != null) {
            if (!recoverableSnapshot(item, saved)) throw PortfolioException.conflict(SNAPSHOT_DECISION);
            return journals.read(saved.recovery().id(), context);
        }
        var previous = receipt(item, item.getAttempt());
        String id;
        if (previous != null && "CLAIMED".equals(previous.getState())) {
            if (!Objects.equals(previous.getRequirementId(), item.getRequirementId())
                    || !Objects.equals(previous.getRequirementVersionId(), item.getRequirementVersionId())
                    || previous.getTargetAttempt() != item.getAttempt())
                throw PortfolioException.conflict("The retained recovery source identity changed");
            id = previous.getContinuationId();
        } else id = ProjectAnalysisContinuationService.journalId(item.getScopeKey(), item.getJobId(), item.getId(),
                item.getRequirementVersionId(), item.getAttempt());
        // Ownership was admitted and rechecked above. This existing public store method also
        // validates exact repository/workspace/branch/username and expires only elapsed claims.
        return journals.read(id, context);
    }

    private String problem(RequirementAnalysisJobItem item, ContinuationPolicyInputs snapshot,
            AnalysisContinuationStore.Snapshot source, String username, WorkspaceContext context, AnalysisOwner owner) {
        if (snapshot != null) {
            if (interruptedBudgetCycle(item, snapshot)) {
                // The old snapshot is only the accepted instruction for this later attempt.
                // Read and decide the current journal revision, including normal uncertain-outcome bookkeeping.
                if (source.recovery().version() <= snapshot.recovery().version())
                    return "The retained journal has no newer interrupted budget cycle for this snapshot";
            } else if (item.getStatus() != AnalysisStatus.PARTIAL
                    || snapshot.recovery().version() != source.recovery().version()
                    || !ProjectAnalysisContinuationService.memoryStopped(ContinuationPolicyInputs.from(source.result())))
                return "The memory-stopped snapshot and the retained journal no longer share the same revision";
            if (!ProjectAnalysisContinuationService.canResumeVersion(snapshot, item.getRequirementVersionId(),
                    item.getRequirement().getCurrentVersionId()))
                return "The requirement version changed; start a new analysis for the current version";
            if (snapshot.relation() != null) {
                var funding = continuations.portfolioRelationFundingProblem(source.recovery().id(), username, context, owner,
                        snapshot.relation().budget());
                if (funding != null) return funding;
            }
        } else if (!Set.of(AnalysisStatus.RUNNING, AnalysisStatus.FAILED).contains(item.getStatus()))
            return "Only an interrupted running or failed item without a saved snapshot can recover its journal";
        if (item.getJob().getStatus() == AnalysisStatus.CANCELLED) return "The analysis job was cancelled";
        try { portfolio.rejectCancelledOperation(item); }
        catch (PortfolioException cancelled) { return cancelled.getMessage(); }
        if (source.clusterOperationId() != null) return "Distributed journal recovery is not supported on this portfolio path";
        if ("RUNNING".equals(source.recovery().state()))
            return "The retained worker claim has not expired; observe it and check recovery again after ordinary claim expiry";
        if ("CANCELLED".equals(source.recovery().state())) return "The original journal was cancelled";
        if (!Set.of("STOPPED", "PAUSED", "COMPLETED_WITH_GAPS").contains(source.recovery().state()))
            return "The journal is already complete or is not awaiting recovery; completed-result publication requires its own supported handoff";
        var saved = source.request();
        var job = item.getJob();
        var model = persistence.admittedModel(item.getJobId(), item.getProjectId(), username, context);
        if (saved == null || !Objects.equals(saved.getBusinessText(), item.getRequirementVersion().getText())
                || !Objects.equals(saved.getCandidateCohort(), json.readCandidateCohort(item.getCandidateCohortJson()))
                || !Objects.equals(saved.getModelBinding(), model)
                || !Objects.equals(saved.getAnalysisScope(), model == null ? AnalysisScope.full() : model.scope())
                || !saved.isIncludeArchitectureView() || !Objects.equals(saved.getMaxArchitectureNodes(), job.getMaxArchitectureNodes())
                || job.getProvider() != null && !Objects.equals(saved.getProvider(), job.getProvider())
                || job.getAnalysisLanguage() != null && saved.getAnalysisLanguage() != job.getAnalysisLanguage()
                || saved.getAnalysisReasonLength() != (job.getAnalysisReasonLength() == null
                    ? com.taxonomy.dto.AnalysisReasonLength.STANDARD : job.getAnalysisReasonLength()))
            return "The retained journal differs from the original requirement, model or analysis options";
        try {
            persistence.checkRetainedProviderBindingForRead(item.getProjectId(), item.getJobId(), job.getProvider(),
                    List.of(new ProjectProviderBinding.Target(item.getRequirementId(), item.getRequirementVersionId())), username, context);
        } catch (PortfolioException changed) { return changed.getMessage(); }
        return null;
    }

    private static boolean recoverableSnapshot(RequirementAnalysisJobItem item, ContinuationPolicyInputs saved) {
        return ProjectAnalysisContinuationService.memoryStopped(saved) || interruptedBudgetCycle(item, saved);
    }

    private static boolean interruptedBudgetCycle(RequirementAnalysisJobItem item, ContinuationPolicyInputs saved) {
        // Ordinary retries clear snapshotId. Only an admitted budget continuation retains its prior
        // exact-item snapshot while a later attempt runs; stopped snapshots keep their normal decision path.
        return item.getSnapshotId() != null && item.getAttempt() > 1
                && Set.of(AnalysisStatus.RUNNING, AnalysisStatus.FAILED).contains(item.getStatus())
                && ProjectAnalysisContinuationService.executionBudgetStopped(saved);
    }

    private static List<String> actions(AnalysisContinuationStore.Snapshot source) {
        var actions = new ArrayList<String>();
        if ("STOPPED".equals(source.recovery().state())
                && source.recovery().openQuestions().stream().noneMatch(q -> q.outcomeUncertain())) actions.add("CONTINUE");
        if (!source.recovery().openQuestions().isEmpty()) actions.add("RETRY");
        if (source.recovery().openQuestions().stream().anyMatch(q -> !q.skipped())) actions.add("SKIP");
        return List.copyOf(actions);
    }

    private static void validateDecision(AnalysisContinuationStore.Snapshot source, RecoverAnalysisRequest decision) {
        if (!actions(source).contains(decision.action()))
            throw PortfolioException.conflict("An explicit supported recovery decision is required for this journal state");
        var keys = decision.questions();
        if ("CONTINUE".equals(decision.action())) {
            if (!keys.isEmpty()) throw PortfolioException.validation("CONTINUE cannot replace an explicit question decision");
            return;
        }
        if (keys.isEmpty() || keys.size() > 4096 || new HashSet<>(keys).size() != keys.size()
                || keys.stream().anyMatch(key -> key == null || key.isBlank()))
            throw PortfolioException.validation("Select unique open question identities for this recovery decision");
        var open = source.recovery().openQuestions().stream().collect(java.util.stream.Collectors.toMap(q -> q.key(), q -> q));
        if (keys.stream().anyMatch(key -> !open.containsKey(key) || "SKIP".equals(decision.action()) && open.get(key).skipped()))
            throw PortfolioException.conflict("A selected question is not open for this decision");
    }

    private static void requireIdentity(RequirementAnalysisJobItem item, AnalysisContinuationStore.Snapshot source,
            RecoverAnalysisRequest decision) {
        if (decision == null || decision.attempt() != item.getAttempt()
                || !Objects.equals(decision.snapshotId(), item.getSnapshotId())
                || !Objects.equals(decision.requirementVersionId(), item.getRequirementVersionId())
                || !Objects.equals(decision.continuationId(), source.recovery().id()))
            throw PortfolioException.conflict("The recovery source identity changed; refresh the original item before deciding");
        if (!Objects.equals(decision.continuationVersion(), source.recovery().version()))
            throw PortfolioException.conflict("A newer journal revision exists; refresh before deciding");
    }

    private static void requireReceiptSource(PortfolioAnalysisRecoveryReceipt receipt, RequirementAnalysisJobItem item) {
        if (receipt.getSourceAttempt() != item.getAttempt() || receipt.getTargetAttempt() != Math.addExact(item.getAttempt(), 1)
                || !Objects.equals(receipt.getRequirementId(), item.getRequirementId())
                || !Objects.equals(receipt.getRequirementVersionId(), item.getRequirementVersionId()))
            throw PortfolioException.conflict("The queued recovery item or attempt was superseded");
    }

    private void requireProvider(RequirementAnalysisJobItem item, String username, WorkspaceContext context) {
        persistence.requireRetainedProviderBinding(item.getProjectId(), item.getJobId(), item.getJob().getProvider(),
                List.of(new ProjectProviderBinding.Target(item.getRequirementId(), item.getRequirementVersionId())), username, context);
    }
    private PortfolioAnalysisRecoveryReceipt receipt(RequirementAnalysisJobItem item, int attempt) {
        return receipts.findByIdAndJobIdAndProjectIdAndScopeKey(PortfolioAnalysisRecoveryReceipt.id(item.getId(), attempt),
                item.getJobId(), item.getProjectId(), item.getScopeKey()).orElse(null);
    }
    private void lockJob(String jobId, Long projectId, String scope) {
        jobs.findByIdAndProjectIdAndScopeKeyForUpdate(jobId, projectId, scope)
                .orElseThrow(() -> PortfolioException.notFound("Analysis job not found"));
    }
    private RequirementAnalysisJobItem item(String jobId, Long projectId, Long itemId, String scope, boolean lock) {
        return (lock ? items.findClaimForUpdate(itemId, jobId, projectId, scope)
                : items.findByIdAndJobIdAndProjectIdAndScopeKey(itemId, jobId, projectId, scope))
                .orElseThrow(() -> PortfolioException.notFound("Analysis item not found"));
    }
    private String ownerProblem(String username, WorkspaceContext context, AnalysisOwner owner) {
        if (!"local".equalsIgnoreCase(transport)) return "Journal recovery is available only for local portfolio execution";
        if (owner == null || context == null || !Objects.equals(username, context.username()))
            return "Journal recovery requires the original owned, active workspace";
        portfolio.checkOwner(owner, username, context);
        return null;
    }
    private void requireOwner(String username, WorkspaceContext context, AnalysisOwner owner) {
        String problem = ownerProblem(username, context, owner);
        if (problem != null) throw PortfolioException.conflict(problem);
    }
    private static AnalysisJournalRecoveryView unavailable(RequirementAnalysisJobItem item, String reason) {
        return new AnalysisJournalRecoveryView(item.getId(), item.getAttempt(), item.getRequirementVersionId(),
                null, null, null, false, false, reason, List.of(), List.of());
    }
}
