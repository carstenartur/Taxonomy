package com.taxonomy.analysis.cluster;

import com.taxonomy.analysis.dag.*;
import com.taxonomy.analysis.dag.json.AnalysisMessageCodec;
import com.taxonomy.analysis.dispatch.AnalysisDispatchService;
import com.taxonomy.analysis.relations.RelationSearchDistribution;
import com.taxonomy.analysis.service.AnalysisStoppedException;
import com.taxonomy.analysis.usecase.AnalyzeRequirementCommand;
import com.taxonomy.analysis.usecase.PartialArchitectureProjection;
import com.taxonomy.architecture.service.AnalysisCopilotService;
import com.taxonomy.catalog.snapshot.RootCatalogueSnapshot;
import com.taxonomy.dto.*;
import com.taxonomy.workspace.service.WorkspaceContext;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import org.hibernate.jpa.HibernateHints;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.util.*;
import java.util.function.Consumer;

/**
 * Short, per-operation transactions for clustered execution. Provider and broker
 * I/O never run under these locks. Result callbacks join the completion ledger's
 * transaction, preserving cancellation and one committed effect on redelivery.
 */
public final class ClusterAnalysisStore implements ClusterRelationService.Store {
    private static final int MAX_JSON_CHARACTERS = 32_000_000;
    private final EntityManager em;
    private final TransactionTemplate tx;
    private final ObjectMapper mapper;
    private final AnalysisDispatchService dispatch;
    private final ClusterAnalysisDiagnostics diagnostics;
    private final ClusterAnalysisRetention retention;
    private final ProgressCatalogueCache progressCatalogues;
    private final com.taxonomy.analysis.recovery.AnalysisContinuationStore continuations;
    private final AnalysisMessageCodec codec = new AnalysisMessageCodec();
    private volatile Consumer<AnalysisProgressEvent> events = event -> { };

    public record TaskView(String taskId, String type, String root, String state, int attempts,
                           Long startedAt, Long finishedAt) { }
    public record Snapshot(String operationId, ClusterAnalysisState state, long revision,
                           int completedRoots, int totalRoots, int runningTasks, int queuedTasks,
                           long createdAt, long updatedAt, List<TaskView> tasks, AnalysisResult result, ClusterAnalysisProgress.View progress) {
        public Map<String, List<RequirementNodeAssessment>> nodeAssessments() {
            return result == null ? progress.nodeAssessments() : result.getNodeAssessments();
        }

        public Snapshot(String operationId, ClusterAnalysisState state, long revision, int completedRoots, int totalRoots,
                        int runningTasks, int queuedTasks, long createdAt, long updatedAt, List<TaskView> tasks, AnalysisResult result) {
            this(operationId, state, revision, completedRoots, totalRoots, runningTasks, queuedTasks, createdAt, updatedAt,
                    tasks, result, ClusterAnalysisProgress.View.EMPTY);
        }
    }
    /** The same bounded score preview for individual and recovery-list views. */
    public record ScorePreview(int evaluatedNodes, Map<String, Double> rawScores) {
        private static final int MAX_PREVIEW_SCORES = 8192;
        public ScorePreview { rawScores = Map.copyOf(rawScores); }
        public boolean scoresTruncated() { return evaluatedNodes > rawScores.size(); }
        static ScorePreview from(AnalysisResult result) {
            var raw = result == null ? Map.<String, Double>of() : result.getRawScores();
            var scores = new LinkedHashMap<String, Double>();
            raw.entrySet().stream().limit(MAX_PREVIEW_SCORES).forEach(entry -> scores.put(entry.getKey(), entry.getValue()));
            return new ScorePreview(raw.size(), scores);
        }
    }
    /** Recovery metadata and bounded scores; snapshot.result is deliberately absent. */
    public record RecentSnapshot(AnalysisOperationContext context, Snapshot snapshot, ScorePreview scorePreview) { }
    private record RecentRun(AnalysisOperationContext context, ClusterAnalysisState state, long revision,
                             int completedRoots, int totalRoots, long createdAt, long updatedAt,
                             ScorePreview scores) { }
    public record Input(AnalysisOperationContext context, AnalyzeRequirementCommand command,
                        boolean executable, String taskInput, int deliveryAttempt) {
        public Input(AnalysisOperationContext context, AnalyzeRequirementCommand command, boolean executable, String taskInput) {
            this(context, command, executable, taskInput, 0);
        }
    }

    public ClusterAnalysisStore(EntityManager em, PlatformTransactionManager transactions,
                                ObjectMapper mapper, AnalysisDispatchService dispatch) {
        this(em, transactions, mapper, dispatch, null);
    }
    public ClusterAnalysisStore(EntityManager em, PlatformTransactionManager transactions,
                                ObjectMapper mapper, AnalysisDispatchService dispatch,
                                com.taxonomy.analysis.recovery.AnalysisContinuationStore continuations) {
        this.em = Objects.requireNonNull(em); this.tx = new TransactionTemplate(transactions);
        this.mapper = Objects.requireNonNull(mapper); this.dispatch = Objects.requireNonNull(dispatch);
        this.diagnostics = new ClusterAnalysisDiagnostics(em, transactions, mapper, this);
        this.progressCatalogues = new ProgressCatalogueCache(mapper);
        this.continuations = continuations;
        this.retention = new ClusterAnalysisRetention(em, tx);
    }

    public ClusterAnalysisRetention retention() { return retention; }

    public ClusterAnalysisDiagnostics callDiagnostics() { return diagnostics; }
    public com.taxonomy.analysis.recovery.AnalysisCheckpointSession checkpointSession(Input input, AnalysisTaskMessage task,
            String scoringPolicyHash, String relationPolicyHash) {
        var binding = Objects.requireNonNull(input.command().continuationBinding(), "Continuation binding");
        if (continuations == null) throw new IllegalStateException("Distributed continuation is unavailable");
        if (!binding.scoringPolicyHash().equals(scoringPolicyHash)
                || task.taskType() == AnalysisTaskType.RELATION_ANALYSIS && !binding.relationPolicyHash().equals(relationPolicyHash))
            throw new IllegalStateException("Frozen continuation provider or policy changed");
        var claim = new com.taxonomy.analysis.recovery.AnalysisContinuationStore.Claim(binding.id(), binding.token(), null);
        AnalysisScope requestedWork = tx.execute(status -> {
            diagnosticAuthority(task, input.deliveryAttempt());
            if (!binding.equals(command(input.context()).continuationBinding()))
                throw new IllegalStateException("Unexpected continuation command authority");
            return continuations.taxonomyRequestedScope(claim);
        });
        boolean allowNodeAttempt = requestedWork == null || task.taskType() == AnalysisTaskType.RELATION_ANALYSIS
                || task.routingRoot() != null && requestedWork.selects(task.routingRoot().code());
        var questionOwner = new com.taxonomy.analysis.recovery.AnalysisContinuationStore.QuestionOwner(task.envelope().operationId(),
                task.taskId().value(), input.deliveryAttempt(), java.util.UUID.randomUUID().toString(),
                task.taskType().name() + ":" + (task.routingRoot() == null ? "all" : task.routingRoot().code()));
        return new com.taxonomy.analysis.recovery.AnalysisCheckpointSession(new com.taxonomy.analysis.recovery.AnalysisCheckpointSession.Store() {
            public com.taxonomy.analysis.recovery.AnalysisCheckpointSession.Checkpoint prepare(com.taxonomy.analysis.recovery.AnalysisCheckpointSession.Question question) {
                return tx.execute(status -> { diagnosticAuthority(task, input.deliveryAttempt());
                    return requestedWork == null ? continuations.prepareDistributed(claim, question, questionOwner)
                            : continuations.prepareDistributed(claim, question, questionOwner, allowNodeAttempt); });
            }
            public void finish(com.taxonomy.analysis.recovery.AnalysisCheckpointSession.Question question, String state, LlmCallDetail detail) {
                tx.executeWithoutResult(status -> { diagnosticAuthority(task, input.deliveryAttempt()); continuations.finishDistributed(claim, question, state, detail, questionOwner); });
                if ("PAUSED".equals(continuations.state(claim))) throw new com.taxonomy.analysis.service.AnalysisStoppedException(
                        com.taxonomy.analysis.service.AnalysisStoppedException.Reason.AWAITING_DECISION);
            }
            public void releaseUnsent(com.taxonomy.analysis.recovery.AnalysisCheckpointSession.Question question,
                    LlmCallDetail detail, boolean debited) {
                tx.executeWithoutResult(status -> {
                    diagnosticAuthority(task, input.deliveryAttempt());
                    continuations.releaseUnsent(claim, question, detail, debited, questionOwner);
                });
            }
            public void supersedeEvidence(String kind, String provider,
                    java.util.function.Predicate<com.taxonomy.analysis.recovery.AnalysisCheckpointSession.Question> covered) {
                tx.executeWithoutResult(status -> {
                    diagnosticAuthority(task, input.deliveryAttempt());
                    continuations.supersedeEvidence(claim, kind, provider, covered, questionOwner);
                });
            }
            public void supersedeEvidence(String kind, String provider, Set<String> singletonCodes,
                    java.util.function.Predicate<com.taxonomy.analysis.recovery.AnalysisCheckpointSession.Question> covered) {
                tx.executeWithoutResult(status -> {
                    diagnosticAuthority(task, input.deliveryAttempt());
                    continuations.supersedeEvidence(claim, kind, provider, singletonCodes, covered, questionOwner);
                });
            }
            public void checkActive() {
                boolean current = Boolean.TRUE.equals(tx.execute(status -> {
                    var rows = em.createQuery("select r.state,r.contextJson,w.attempts,w.state from ClusterAnalysisRun r,ClusterAnalysisWork w where r.id=:run and w.id=:work and w.operationId=r.id", Object[].class)
                            .setParameter("run", task.envelope().operationId()).setParameter("work", key(task.taskId().value())).getResultList();
                    return rows.size() == 1 && input.context().equals(read((String) rows.getFirst()[1], AnalysisOperationContext.class))
                            && !((ClusterAnalysisState) rows.getFirst()[0]).terminal() && ((Number) rows.getFirst()[2]).intValue() == input.deliveryAttempt()
                            && "RUNNING".equals(rows.getFirst()[3]);
                }));
                String state = current ? continuations.distributedState(claim, task.envelope().operationId()) : "CANCELLED";
                if (!"RUNNING".equals(state)) throw new com.taxonomy.analysis.service.AnalysisStoppedException(
                        "PAUSED".equals(state) ? com.taxonomy.analysis.service.AnalysisStoppedException.Reason.AWAITING_DECISION
                                : com.taxonomy.analysis.service.AnalysisStoppedException.Reason.CANCELLED);
            }
            public com.taxonomy.dto.RelationSearchReport previousRelations() { return continuations.previousRelations(claim); }
            public com.taxonomy.dto.FunctionalDesign previousFunctionalDesign() { return continuations.previousFunctionalDesign(claim); }
            public boolean skipRetainedFunctionalClarifications() { return false; }
            public int sourceCohortSize() { return binding.sourceCohortSize(); }
            public com.taxonomy.analysis.relations.RequirementRelationSearch.BudgetPolicy relationBudget() { return binding.relationBudget(); }
            public int relationCallsSpent() {
                return tx.execute(status -> {
                    diagnosticAuthority(task, input.deliveryAttempt());
                    return continuations.relationCallsSpent(claim);
                });
            }
            public void beforeRelationCall(int maximum) {
                tx.executeWithoutResult(status -> {
                    diagnosticAuthority(task, input.deliveryAttempt());
                    continuations.beforeRelationCall(claim, maximum);
                });
            }
            public boolean supportsDerivedRelationEvidence() { return true; }
            public boolean hasRelationEvidence(com.taxonomy.analysis.recovery.AnalysisCheckpointSession.Question question) {
                return Boolean.TRUE.equals(tx.execute(status -> {
                    diagnosticAuthority(task, input.deliveryAttempt());
                    return continuations.hasRelationEvidence(claim, question, questionOwner);
                }));
            }
            public boolean adoptRelationEvidence(com.taxonomy.analysis.recovery.AnalysisCheckpointSession.Question parent,
                    com.taxonomy.analysis.recovery.AnalysisCheckpointSession.Question child, String parentDigest, LlmCallDetail detail) {
                return Boolean.TRUE.equals(tx.execute(status -> {
                    diagnosticAuthority(task, input.deliveryAttempt());
                    return continuations.adoptRelationEvidence(claim, parent, child, parentDigest, detail, questionOwner);
                }));
            }
        });
    }
    public ClusterAnalysisDiagnostics.Session diagnostics(AnalysisTaskMessage task) { return diagnostics.session(task); }
    @Override public ClusterAnalysisDiagnostics.Session diagnostics(AnalysisTaskMessage task, int deliveryAttempt) {
        return diagnostics.session(task, deliveryAttempt);
    }
    // Called only inside the diagnostics service's short independent transaction.
    ClusterAnalysisRun diagnosticAuthority(AnalysisTaskMessage task, Integer deliveryAttempt) {
        var run = requireRun(task.envelope().operationId(), true);
        requireAuthority(run, context(task.envelope()));
        var work = requireWork(task);
        if (deliveryAttempt != null && (run.state.terminal() || !"RUNNING".equals(work.state)
                || work.resultJson != null || work.failureReason != null || work.attempts != deliveryAttempt))
            throw new IllegalStateException("Diagnostic admission is no longer owned by this delivery");
        return run;
    }
    ClusterAnalysisWork diagnosticWork(AnalysisTaskMessage task) { return requireWork(task); }
    RootCatalogueSnapshot progressRoot(AnalysisTaskMessage task) {
        return task.taskType() == AnalysisTaskType.SUBTAXONOMY_ANALYSIS
                ? ClusterAnalysisProgress.Catalogue.frozen(shard(context(task.envelope()), task.routingRoot()), mapper,
                        context(task.envelope()), task.routingRoot().code()) : null;
    }
    int diagnosticDelivery(AnalysisTaskMessage task) { return requireWork(task).attempts; }
    boolean diagnosticTask(AnalysisOperationContext context, String taskId) {
        var work = em.find(ClusterAnalysisWork.class, key(taskId));
        return work != null && work.taskId.equals(taskId) && work.operationId.equals(context.operationId());
    }
    void diagnosticChanged(ClusterAnalysisRun run) {
        long finished = run.updatedAt;
        appendEvent(run, AnalysisProgressPhase.DIAGNOSTICS_UPDATED);
        if (run.state.terminal()) run.updatedAt = finished;
    }

    public void eventPublisher(Consumer<AnalysisProgressEvent> publisher) { events = Objects.requireNonNull(publisher); }

    /** Admit frozen inputs and the first root dispatch intent atomically. */
    public void admit(AnalysisOperationContext context, AnalyzeRequirementCommand command, ViewContext view,
                       Map<TaxonomyShardRoot, String> shards) {
        admit(context, command, view, shards, Map.of());
    }

    public void admit(AnalysisOperationContext context, AnalyzeRequirementCommand command, ViewContext view,
                       Map<TaxonomyShardRoot, String> shards, Map<TaxonomyShardRoot, String> relationTargets) {
        admit(context, command, view, shards, relationTargets, com.taxonomy.dsl.model.CatalogueDefinition.standard());
    }

    public void admit(AnalysisOperationContext context, AnalyzeRequirementCommand command, ViewContext view,
            Map<TaxonomyShardRoot,String> shards, Map<TaxonomyShardRoot,String> relationTargets,
            com.taxonomy.dsl.model.CatalogueDefinition definition) {
        var available = definition.rootCodes().stream().map(TaxonomyShardRoot::of).collect(java.util.stream.Collectors.toSet());
        validateInput(context, command, shards, available);
        boolean needsTargets = command.requiresSourcePreparation() || command.includeArchitectureView();
        var allowedTargets = command.candidateCohort() == null ? available : shards.keySet();
        if (needsTargets && !relationTargets.keySet().equals(allowedTargets))
            throw new IllegalArgumentException("Relation work requires every admitted target shard");
        if (!needsTargets && !relationTargets.isEmpty())
            throw new IllegalArgumentException("Unrequested relation input");
        Map<TaxonomyShardRoot, String> inputs = new LinkedHashMap<>(shards);
        relationTargets.forEach((root, value) -> {
            if (value == null || value.isBlank() || !available.contains(root)) throw new IllegalArgumentException("Missing frozen target");
            String previous = inputs.putIfAbsent(root, value);
            if (previous != null && !previous.equals(value)) throw new IllegalArgumentException("Conflicting frozen catalogue shard");
        });
        if (inputs.values().stream().mapToLong(String::length).sum() > MAX_JSON_CHARACTERS)
            throw new IllegalArgumentException("Frozen catalogue input exceeds operation bound");
        tx.executeWithoutResult(status -> {
            var existing = em.find(ClusterAnalysisRun.class, context.operationId(), LockModeType.PESSIMISTIC_WRITE);
            if (existing != null) {
                if (!Objects.equals(existing.username, command.username()) || !existing.scopeKey.equals(scopeKey(command.workspaceContext())))
                    throw new SecurityException("Analysis operation is unavailable in this scope");
                requireAuthority(existing, context);
                if (!json(read(existing.commandJson, AnalyzeRequirementCommand.class)).equals(json(command))) throw new IllegalStateException("Operation input changed");
                return;
            }
            if (command.continuationBinding() != null) {
                if (continuations == null) throw new IllegalStateException("Distributed continuation is unavailable");
                String oldId = continuations.boundOperation(command.continuationBinding().id());
                if (oldId != null && !oldId.equals(context.operationId())) {
                    var old = requireRun(oldId, true);
                    if (!old.state.terminal()) {
                        var oldCommand = read(old.commandJson, AnalyzeRequirementCommand.class);
                        var oldBinding = oldCommand.continuationBinding();
                        var nextBinding = command.continuationBinding();
                        if (oldBinding == null || !oldBinding.id().equals(nextBinding.id()))
                            throw new IllegalStateException("Superseded operation belongs to another continuation");
                        // A retry can revoke the old token before its coordinator settles.
                        // The new claim still owns that journal's prior evidence before attach.
                        var handoff = Objects.equals(oldBinding.token(), nextBinding.token()) ? null
                                : new RelationHandoff(retainedRelations(command), nextBinding.relationBudget() == null
                                        ? null : nextBinding.relationBudget().callsBeforeExecution());
                        old.state = ClusterAnalysisState.PARTIAL;
                        var partial = aggregate(old, handoff); partial.setStatus("PARTIAL"); partial.setErrorMessage("SUPERSEDED: explicit continuation decision");
                        partial.freezeRequirementEvidence(oldCommand.businessText(), oldCommand.candidateCohort());
                        old.resultJson = json(partial); for (var work : works(old.id)) if (!work.settled) work.state = "STOPPED";
                        appendEvent(old, AnalysisProgressPhase.OPERATION_STOPPED);
                    }
                }
                var frozen = inputs.entrySet().stream().sorted(Map.Entry.comparingByKey())
                        .map(entry -> read(entry.getValue(), com.taxonomy.catalog.snapshot.RootCatalogueSnapshot.class)).toList();
                if (frozen.stream().anyMatch(root -> !DurableClusterAnalysisExecution.source(context).equals(root.source())))
                    throw new IllegalStateException("Frozen continuation shard belongs to another source");
                String frozenHash = com.taxonomy.analysis.recovery.AnalysisCheckpointSession.digest(
                        frozen.stream().map(this::json).toArray(String[]::new));
                continuations.attach(command.continuationBinding(), command, context.operationId(), oldId,
                        json(frozen.getFirst().source()), frozenHash, frozen);
            }
            var run = new ClusterAnalysisRun();
            run.id = context.operationId(); run.username = command.username(); run.contextJson = json(context);
            run.scopeKey = scopeKey(command.workspaceContext());
            run.projectId = context.requirement().projectId(); run.requirementId = context.requirement().requirementId();
            run.commandJson = json(command); run.viewJson = view == null ? null : json(view);
            run.state = ClusterAnalysisState.QUEUED; run.totalRoots = shards.size();
            run.createdAt = run.updatedAt = System.currentTimeMillis();
            em.persist(run);
            List<TaxonomyShardRoot> roots = shards.keySet().stream().sorted().toList();
            var graph = AnalysisTaskGraph.plan(run.id, roots, false);
            var messages = factory(context);
            List<AnalysisTaskMessage> tasks = new ArrayList<>();
            var retainedDesign = command.retainedAnalysis() == null ? null : command.retainedAnalysis().getFunctionalDesign();
            boolean reviewRetainedSource = command.retainedAnalysis() != null && command.includeArchitectureView()
                    && (retainedDesign == null || !retainedDesign.fullyAssessed(command.businessText()));
            for (int i = 0; i < graph.tasks().size(); i++) {
                var task = messages.task(graph.tasks().get(i));
                var work = addWork(task, i, null);
                if (command.retainedAnalysis() == null || reviewRetainedSource && i == 0) {
                    // Persist the policy: older QUEUED rows retain their admitted parallel execution.
                    if (i > 0) work.state = "WAITING_PREDECESSOR";
                    tasks.add(task);
                } else {
                    var retained = retainedRoot(command.retainedAnalysis(), task.routingRoot().code());
                    work.resultJson = json(retained); work.settled = true;
                    work.state = "SUCCESS".equals(retained.getStatus()) ? "COMPLETED" : "PARTIAL";
                    work.finishedAt = run.createdAt; run.completedRoots++;
                }
            }
            inputs.forEach((root, value) -> {
                var input = new ClusterAnalysisInput(); input.id = key(run.id + ":input:" + root);
                input.operationId = run.id; input.root = root.code(); input.inputJson = value; em.persist(input);
            });
            appendEvent(run, AnalysisProgressPhase.PLANNED);
            if (command.retainedAnalysis() != null && !reviewRetainedSource) {
                advanceRelations(run);
                appendEvent(run, AnalysisProgressPhase.TASK_COMPLETED);
            } else dispatch.dispatch(tasks.stream().limit(1).toList());
        });
    }

    /** A worker obtains only durable command metadata. Shard payloads are read separately. */
    public Input start(AnalysisTaskMessage task) {
        return tx.execute(status -> {
            var run = requireRun(task.envelope().operationId(), true);
            var context = context(task.envelope());
            requireSource(run, context);
            if (run.expired()) return new Input(context, null, false, null, 0);
            var work = requireWork(task);
            boolean executable = !run.state.terminal() && work.resultJson == null && work.failureReason == null;
            if (executable) {
                if ("WAITING_PREDECESSOR".equals(work.state)) throw new AnalysisTaskDeferredException();
                work.attempts = Math.max(work.attempts + 1, task.envelope().attempt());
                if (work.startedAt == null) work.startedAt = System.currentTimeMillis();
                work.state = "RUNNING";
                if (run.state == ClusterAnalysisState.QUEUED) run.state = ClusterAnalysisState.RUNNING;
                appendEvent(run, AnalysisProgressPhase.TASK_DISPATCHED);
            }
            return new Input(read(run.contextJson, AnalysisOperationContext.class),
                    read(run.commandJson, AnalyzeRequirementCommand.class), executable, work.inputJson, work.attempts);
        });
    }

    public List<TaxonomyShardRoot> inputRoots(AnalysisOperationContext context) {
        return tx.execute(status -> {
            requireAuthority(requireRun(context.operationId(), false), context);
            return storedRoots(context.operationId());
        });
    }

    private List<TaxonomyShardRoot> storedRoots(String operation) {
        return em.createQuery("select i.root from ClusterAnalysisInput i where i.operationId=:id order by i.root", String.class)
                .setParameter("id", operation).getResultList().stream().map(TaxonomyShardRoot::of).toList();
    }

    public String shard(AnalysisOperationContext context, TaxonomyShardRoot root) {
        return tx.execute(status -> {
            requireAuthority(requireRun(context.operationId(), false), context);
            var input = em.find(ClusterAnalysisInput.class, key(context.operationId() + ":input:" + root));
            if (input == null || !root.code().equals(input.root) || !context.operationId().equals(input.operationId))
                throw new IllegalStateException("Required frozen catalogue shard is absent");
            return input.inputJson;
        });
    }

    public AnalysisResult rootResults(AnalysisOperationContext context) {
        return tx.execute(status -> {
            var run = requireRun(context.operationId(), false); requireAuthority(run, context);
            if (run.completedRoots != run.totalRoots) throw new IllegalStateException("Source cohort is not committed");
            return aggregate(run);
        });
    }

    public AnalyzeRequirementCommand command(AnalysisOperationContext context) {
        return tx.execute(status -> {
            var run = requireRun(context.operationId(), false); requireAuthority(run, context);
            return read(run.commandJson, AnalyzeRequirementCommand.class);
        });
    }

    /** Lightweight reconciliation for already executing workers after a live-event gap. */
    public boolean terminal(AnalysisOperationContext context) {
        return tx.execute(status -> {
            var rows = em.createQuery("select r.state,r.contextJson from ClusterAnalysisRun r where r.id=:id", Object[].class)
                    .setParameter("id", context.operationId()).getResultList();
            if (rows.size() != 1 || !context.equals(read((String) rows.getFirst()[1], AnalysisOperationContext.class)))
                throw new IllegalStateException("Analysis operation is unavailable in this scope");
            return ((ClusterAnalysisState) rows.getFirst()[0]).terminal();
        });
    }

    public RelationSearchDistribution.Plan relationPlan(AnalysisOperationContext context) {
        return tx.execute(status -> {
            var run = requireRun(context.operationId(), false); requireAuthority(run, context);
            if (run.relationPlanJson == null) throw new IllegalStateException("Relation preparation is absent");
            return read(run.relationPlanJson, RelationSearchDistribution.Plan.class);
        });
    }

    public void persistRelationPlan(RelationAnalysisTask task, RelationSearchDistribution.Plan plan) {
        var run = resultRun(task);
        if (run.state.terminal()) return;
        var work = requireWork(task);
        if (task.taskId().relationWorkOrdinal().isPresent() || run.relationPlanJson != null
                || !plan.preparationId().equals(run.id + ":relations")
                || !plan.originalSha256().equals(task.envelope().requirement().textSha256())
                || !plan.sourceResultIds().equals(task.prerequisiteTasks().stream().map(AnalysisTaskId::value).toList())
                || plan.options().limits().maxWorkItems() > 100_000)
            throw new IllegalArgumentException("Relation preparation does not match admitted source cohort");
        var command = read(run.commandJson, AnalyzeRequirementCommand.class);
        RelationSearchDistribution.validateCandidatePlan(plan, command.candidateCohort(), command.analysisScope());
        run.relationPlanJson = json(plan); work.resultJson = run.relationPlanJson;
        work.state = "COMPLETED"; work.finishedAt = System.currentTimeMillis();
    }

    /** Disabled hierarchical search retains provisional evidence without a target-work plan. */
    public void persistScoreOnlyRelations(RelationAnalysisTask task, List<RelationHypothesisDto> hypotheses) {
        var run = resultRun(task);
        if (run.state.terminal()) return;
        var work = requireWork(task);
        if (task.taskId().relationWorkOrdinal().isPresent() || run.relationPlanJson != null
                || work.inputJson != null || work.resultJson != null || work.failureReason != null
                || run.completedRoots != run.totalRoots)
            throw new IllegalArgumentException("Score-only relations require an unsettled source preparation");
        work.resultJson = json(new ClusterRelationComputation.ScoreOnly(hypotheses));
        work.state = "COMPLETED"; work.finishedAt = System.currentTimeMillis();
    }

    public void persistRelationResult(RelationAnalysisTask task, RelationSearchDistribution.WorkResult result) {
        var run = resultRun(task);
        if (run.state.terminal()) return;
        var work = requireWork(task);
        if (work.resultJson != null || work.failureReason != null || run.relationPlanJson == null
                || !read(work.inputJson, RelationSearchDistribution.Work.class).equals(result.work())
                || task.taskId().relationWorkOrdinal().orElse(-1) != result.work().ordinal())
            throw new IllegalArgumentException("Relation result does not match admitted grant");
        var results = new ArrayList<>(relationResults(run.id)); results.add(result);
        RelationSearchDistribution.validateResults(read(run.relationPlanJson, RelationSearchDistribution.Plan.class), results);
        work.resultJson = json(result);
        work.state = result.stopReason().isEmpty() && result.result().searchExhausted() ? "COMPLETED" : "PARTIAL";
        work.finishedAt = System.currentTimeMillis();
    }

    public void persistRelationFailure(RelationAnalysisTask task, String reason) { persistFailure(task, reason); }

    /** Terminal execution failure, including broker expiry/dead-letter. No negative finding is invented. */
    public void persistFailure(AnalysisTaskMessage task, String reason) {
        if (reason == null || !reason.matches("[A-Z_]{1,64}")) throw new IllegalArgumentException("Invalid failure code");
        var run = resultRun(task);
        if (run.state.terminal()) return;
        var work = requireWork(task);
        if ("WAITING_PREDECESSOR".equals(work.state)) throw new AnalysisTaskDeferredException();
        if (work.resultJson != null || work.failureReason != null) throw new IllegalStateException("Task already has a durable effect");
        // Only an already admitted target grant can be represented as failed work.
        // Never fabricate a missing preparation or release an unknown provider allowance.
        if (task.taskType() == AnalysisTaskType.RELATION_ANALYSIS && work.inputJson != null && run.relationPlanJson != null) {
            var plan = read(run.relationPlanJson, RelationSearchDistribution.Plan.class);
            var grant = read(work.inputJson, RelationSearchDistribution.Work.class);
            var failed = RelationSearchDistribution.failed(plan, grant, reason);
            var results = new ArrayList<>(relationResults(run.id)); results.add(failed);
            RelationSearchDistribution.validateResults(plan, results);
            work.resultJson = json(failed);
        }
        work.failureReason = reason; work.state = "FAILED"; work.finishedAt = System.currentTimeMillis();
    }

    private ClusterAnalysisRun resultRun(AnalysisTaskMessage task) {
        if (!TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("A result must join its completion transaction");
        var run = requireRun(task.envelope().operationId(), true);
        requireAuthority(run, context(task.envelope())); requireWork(task); return run;
    }

    /** Fences the prepared effect inside the same ledger transaction as its settlement. */
    @Override public void verifyDelivery(AnalysisTaskMessage task, int capturedDelivery) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) throw new IllegalStateException("Delivery fencing must join completion transaction");
        var run = requireRun(task.envelope().operationId(), true); requireAuthority(run, context(task.envelope()));
        if (run.state.terminal()) return;
        var work = requireWork(task);
        if (work.attempts != capturedDelivery || !"RUNNING".equals(work.state)) throw new IllegalStateException("Delivery was superseded");
    }

    private AnalysisResult completeContinuation(ClusterAnalysisRun run, AnalysisResult result, boolean cancelled) {
        var command = read(run.commandJson, AnalyzeRequirementCommand.class);
        result.freezeRequirementEvidence(command.businessText(), command.candidateCohort());
        // Cooperative stops bypass FINALIZING, including requests without a continuation.
        // Project only retained, already-authorized evidence before publishing that result.
        if (command.includeArchitectureView() && result.getArchitectureView() == null) {
            // A budget stop may expose local proposals from committed rows only. Never fetch
            // an unfinished shard or dispatch another worker from this settlement transaction.
            boolean exhausted = !cancelled && (AnalysisStoppedException.Reason.TIME_LIMIT.matches(result.getErrorMessage())
                    || AnalysisStoppedException.Reason.CALL_BUDGET.matches(result.getErrorMessage()));
            result.setArchitectureView(exhausted ? PartialArchitectureProjection.project(result, command, ignored -> null)
                    : PartialArchitectureProjection.complete(result, null, command.maxArchitectureNodes()));
        }
        if (result.getArchitectureView() != null && command.businessText() != null)
            result.getArchitectureView().setOriginalRequirementText(command.businessText());
        if (command.includeArchitectureView() && result.getCopilot() == null)
            result.setCopilot(new AnalysisCopilotService().analyze(result, command.businessText()));
        var binding = command.continuationBinding();
        if (binding == null) return result;
        var claim = new com.taxonomy.analysis.recovery.AnalysisContinuationStore.Claim(binding.id(), binding.token(), null);
        if (!continuations.owns(claim, run.id)) return result;
        return cancelled ? continuations.cancel(binding.id(), command.workspaceContext(), result).result()
                : continuations.complete(claim, result, result.getTree());
    }

    /** Joins the caller's ledger transaction; never starts an independent result transaction. */
    public void persistResult(AnalysisTaskMessage task, AnalysisResult result) {
        if (!TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("A result must join its completion transaction");
        var run = requireRun(task.envelope().operationId(), true);
        requireAuthority(run, context(task.envelope()));
        var work = requireWork(task);
        if (run.state.terminal()) return; // Cancellation won. A late computation cannot publish an effect.
        if ("WAITING_PREDECESSOR".equals(work.state)) throw new AnalysisTaskDeferredException();
        if (work.resultJson != null) throw new IllegalStateException("Task already has a committed result");
        work.resultJson = json(Objects.requireNonNull(result));
        work.state = "SUCCESS".equals(result.getStatus()) ? "COMPLETED" : "PARTIAL";
        work.finishedAt = System.currentTimeMillis();
    }

    /** Idempotent coordinator effect, called before acknowledging the completion queue. */
    public boolean accept(AnalysisCompletionMessage completion) {
        return Boolean.TRUE.equals(tx.execute(status -> {
            var run = requireRun(completion.envelope().operationId(), true);
            requireSource(run, context(completion.envelope()));
            if (run.expired()) return false;
            var work = em.find(ClusterAnalysisWork.class, key(completion.taskId().value()));
            if (work == null) throw new IllegalStateException("Completion has no expected task");
            var task = (AnalysisTaskMessage) decode(work.messageJson);
            AnalysisTaskIdentity.requireSameSource(task.envelope(), completion.envelope());
            if (run.state.terminal() || work.settled) return false;
            if (work.resultJson == null && work.failureReason == null) throw new IllegalStateException("Completion has no durable result");
            work.settled = true;
            if (task.taskType() == AnalysisTaskType.SUBTAXONOMY_ANALYSIS) run.completedRoots++;
            if (completion.stopsOperation()) {
                run.state = ClusterAnalysisState.PARTIAL;
                var result = aggregate(run);
                String reason = completion instanceof SubtaxonomyAnalysisCompleted root ? root.stopReason()
                        : ((RelationAnalysisCompleted) completion).stopReason();
                result.setStatus("PARTIAL"); result.setErrorMessage(reason + ": remaining analysis work was stopped");
                result.getWarnings().add(result.getErrorMessage()); run.resultJson = json(completeContinuation(run, result, false));
                for (var pending : works(run.id)) if (!pending.settled) pending.state = "STOPPED";
                appendEvent(run, AnalysisProgressPhase.OPERATION_STOPPED); return true;
            }
            var command = read(run.commandJson, AnalyzeRequirementCommand.class);
            if (run.completedRoots == run.totalRoots) {
                if (command.requiresSourcePreparation()) advanceRelations(run);
                else finish(run);
            } else if (task.taskType() == AnalysisTaskType.SUBTAXONOMY_ANALYSIS) {
                // The next root is released by its predecessor's committed settlement.
                // Stable dispatch identities keep duplicate completions and recovery idempotent.
                works(run.id).stream().filter(next -> next.taskType.equals(AnalysisTaskType.SUBTAXONOMY_ANALYSIS.name())
                        && !next.settled).findFirst().filter(next -> "WAITING_PREDECESSOR".equals(next.state))
                        .ifPresent(next -> {
                            next.state = "QUEUED";
                            dispatch.dispatch(List.of((AnalysisTaskMessage) decode(next.messageJson)));
                        });
            }
            appendEvent(run, run.state.terminal() ? AnalysisProgressPhase.OPERATION_COMPLETED : AnalysisProgressPhase.TASK_COMPLETED);
            return true;
        }));
    }

    public boolean cancel(AnalysisOperationContext context) {
        return Boolean.TRUE.equals(tx.execute(status -> {
            var run = requireRun(context.operationId(), true); requireAuthority(run, context);
            if (run.state.terminal()) return false;
            run.state = ClusterAnalysisState.CANCELLED;
            var result = aggregate(run);
            result.setStatus("PARTIAL"); result.setErrorMessage("CANCELLED: Analysis stopped cooperatively");
            result.getWarnings().add(result.getErrorMessage()); run.resultJson = json(completeContinuation(run, result, true));
            for (var work : works(run.id)) if (!work.settled) work.state = "STOPPED";
            appendEvent(run, AnalysisProgressPhase.OPERATION_STOPPED);
            return true;
        }));
    }

    public Snapshot snapshot(AnalysisOperationContext context) {
        return tx.execute(status -> {
            // Keep the revision and all per-task observations coherent with worker updates.
            var run = requireRun(context.operationId(), true); requireAuthority(run, context);
            var work = works(run.id);
            var roots = new HashMap<String, ClusterAnalysisProgress.Catalogue>();
            boolean restored = run.state.terminal() && work.stream().allMatch(task -> task.attempts == 0 && task.startedAt == null);
            com.taxonomy.catalog.snapshot.CatalogueSourceIdentity frozenSource = null;
            for (var input : em.createQuery("select i from ClusterAnalysisInput i where i.operationId=:id", ClusterAnalysisInput.class)
                    .setParameter("id", run.id).getResultList()) {
                var root = progressCatalogues.read(input.inputJson, context, input.root, restored);
                if (root != null) {
                    if (frozenSource != null && !frozenSource.equals(root.source())) throw new IllegalStateException("Conflicting frozen progress sources");
                    frozenSource = root.source(); roots.put(input.root, root);
                }
            }
            var command = read(run.commandJson, AnalyzeRequirementCommand.class);
            var result = run.resultJson == null ? null : read(run.resultJson, AnalysisResult.class);
            // A later continuation rotates its claim. Historical snapshots remain
            // bound to this operation's committed evidence and cumulative count.
            var committed = run.state.terminal() && result != null ? result.getRelationSearchReport() : null;
            var retained = committed == null ? retainedRelations(command) : committed;
            var progress = ClusterAnalysisProgress.combine(context, run.state, work, roots,
                    command.requiresSourcePreparation() && (committed == null || committed.progress() == null)
                            ? run.relationPlanJson : null, retained, mapper);
            if (progress.relations() != null) progress = new ClusterAnalysisProgress.View(progress.nodes(),
                    progress.relations().withBudget(committed == null ? relationBudget(command, progress.relations().budget())
                            : committed.budget()), progress.phase(), progress.node(), progress.nodeAssessments());
            var tasks = work.stream().map(w -> new TaskView(w.taskId, w.taskType, w.root, w.state,
                    w.attempts, w.startedAt, w.finishedAt)).toList();
            return new Snapshot(run.id, run.state, run.revision, run.completedRoots, run.totalRoots,
                    (int) tasks.stream().filter(t -> t.state().equals("RUNNING")).count(),
                    (int) tasks.stream().filter(t -> t.state().equals("QUEUED") || t.state().equals("WAITING_PREDECESSOR")).count(), run.createdAt, run.updatedAt,
                    tasks, result, progress);
        });
    }

    public AnalysisOperationContext authorize(String id, String owner, WorkspaceContext workspace) {
        return findAuthorized(id, owner, workspace).orElseThrow(() -> new IllegalStateException("Analysis operation is unavailable in this scope"));
    }

    public Optional<AnalysisOperationContext> findAuthorized(String id, String owner, WorkspaceContext workspace) {
        return tx.execute(status -> {
            // A new interactive request has no parent. A nullable parameter is safe for
            // this indexed lookup and yields no row without bypassing the owner check.
            var run = em.createQuery("select r from ClusterAnalysisRun r where r.id = :id", ClusterAnalysisRun.class)
                    .setParameter("id", id).getSingleResultOrNull();
            if (run == null) return Optional.empty();
            if (!Objects.equals(run.username, owner) || !Objects.equals(run.scopeKey, scopeKey(workspace)))
                throw new SecurityException("Analysis operation is unavailable in this scope");
            if (run.expired()) throw ClusterAnalysisRetention.expired();
            var command = read(run.commandJson, AnalyzeRequirementCommand.class);
            if (!Objects.equals(run.username, owner) || !Objects.equals(command.workspaceContext(), workspace))
                throw new SecurityException("Analysis operation is unavailable in this scope");
            return Optional.of(read(run.contextJson, AnalysisOperationContext.class));
        });
    }

    public List<AnalysisOperationContext> recent(String owner, WorkspaceContext workspace, Long projectId, Long requirementId) {
        return tx.execute(status -> {
            var query = em.createQuery("select r.contextJson from ClusterAnalysisRun r where r.username=:owner and r.scopeKey=:scope and r.totalRoots>0"
                    + (projectId == null ? "" : " and r.projectId=:project")
                    + (requirementId == null ? "" : " and r.requirementId=:requirement")
                    + " order by r.createdAt desc,r.id", String.class)
                    .setParameter("owner", owner).setParameter("scope", scopeKey(workspace)).setMaxResults(50);
            if (projectId != null) query.setParameter("project", projectId);
            if (requirementId != null) query.setParameter("requirement", requirementId);
            return query.getResultList().stream().map(value -> read(value, AnalysisOperationContext.class)).toList();
        });
    }

    /**
     * Recovery-list read model: one bounded run projection and one task-status projection.
     * Keep the committed result's score evidence for the existing preview, without loading
     * command, frozen inputs, task messages/results or the result's presentation object graph.
     */
    public List<RecentSnapshot> recentSnapshots(String owner, WorkspaceContext workspace,
                                                Long projectId, Long requirementId) {
        return tx.execute(status -> {
            var query = em.createQuery("select r.id,r.contextJson,r.state,r.revision,r.completedRoots,r.totalRoots,"
                    + "r.createdAt,r.updatedAt,r.resultJson,r.projectId,r.requirementId from ClusterAnalysisRun r where r.username=:owner and r.scopeKey=:scope and r.totalRoots>0"
                    + (projectId == null ? "" : " and r.projectId=:project")
                    + (requirementId == null ? "" : " and r.requirementId=:requirement")
                    + " order by r.createdAt desc,r.id", Object[].class)
                    .setParameter("owner", owner).setParameter("scope", scopeKey(workspace)).setMaxResults(50);
            if (projectId != null) query.setParameter("project", projectId);
            if (requirementId != null) query.setParameter("requirement", requirementId);
            // Compact each row while consuming the cursor: do not retain a page of
            // full result JSON strings alongside the bounded score previews.
            query.setHint(HibernateHints.HINT_FETCH_SIZE, 1);
            List<RecentRun> runs;
            try (var rows = query.getResultStream()) {
                runs = rows.map(row -> recentRun(row, workspace)).toList();
            }
            if (runs.isEmpty()) return List.of();
            var operationIds = runs.stream().map(run -> run.context().operationId()).toList();
            var taskRows = em.createQuery("select w.operationId,w.taskId,w.taskType,w.root,w.state,w.attempts,w.startedAt,w.finishedAt"
                    + " from ClusterAnalysisWork w where w.operationId in :ids order by w.operationId,w.ordinal", Object[].class)
                    .setParameter("ids", operationIds).getResultList();
            var tasksByOperation = new HashMap<String, List<TaskView>>();
            for (var row : taskRows) {
                tasksByOperation.computeIfAbsent((String) row[0], ignored -> new ArrayList<>())
                        .add(new TaskView((String) row[1], (String) row[2], (String) row[3], (String) row[4],
                                (Integer) row[5], (Long) row[6], (Long) row[7]));
            }
            return runs.stream().map(run -> {
                String id = run.context().operationId();
                var tasks = List.copyOf(tasksByOperation.getOrDefault(id, List.of()));
                var snapshot = new Snapshot(id, run.state(), run.revision(), run.completedRoots(), run.totalRoots(),
                        (int) tasks.stream().filter(task -> task.state().equals("RUNNING")).count(),
                        (int) tasks.stream().filter(task -> task.state().equals("QUEUED") || task.state().equals("WAITING_PREDECESSOR")).count(),
                        run.createdAt(), run.updatedAt(), tasks, null);
                return new RecentSnapshot(run.context(), snapshot, run.scores());
            }).toList();
        });
    }

    private RecentRun recentRun(Object[] row, WorkspaceContext workspace) {
        var context = read((String) row[1], AnalysisOperationContext.class);
        var authority = context.authority();
        // The projection must not turn a mismatched context into another run's
        // identity, nor bypass the immutable scope bound at admission/restore.
        if (!context.operationId().equals(row[0])
                || !Objects.equals(authority.repositoryId(), workspace.repositoryId())
                || !Objects.equals(authority.workspaceId(), workspace.workspaceId())
                || !Objects.equals(authority.branch(), workspace.currentBranch())
                || !Objects.equals(context.requirement().projectId(), row[9])
                || !Objects.equals(context.requirement().requirementId(), row[10]))
            throw new IllegalStateException("Analysis operation source identity mismatch");
        return new RecentRun(context, (ClusterAnalysisState) row[2], (Long) row[3], (Integer) row[4], (Integer) row[5],
                (Long) row[6], (Long) row[7], scoreEvidence((String) row[8]));
    }

    private ScorePreview scoreEvidence(String resultJson) {
        if (resultJson == null) return ScorePreview.from(null);
        try (var parser = mapper.createParser(resultJson)) {
            var token = parser.nextToken();
            if (token == JsonToken.VALUE_NULL) {
                requireResultEnd(parser);
                return ScorePreview.from(null);
            }
            if (token != JsonToken.START_OBJECT) throw new IllegalArgumentException("Invalid committed analysis result");
            var result = new AnalysisResult();
            // This reader binds a nested field; the enclosing result legitimately has
            // more tokens. Validate document completion with the outer parser instead.
            var scoresReader = mapper.readerForMapOf(Integer.class)
                    .without(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
            while (parser.nextToken() == JsonToken.PROPERTY_NAME) {
                String field = parser.currentName();
                parser.nextToken();
                if (field.equals("rawScores")) result.setRawScores(scoresReader.readValue(parser));
                else if (field.equals("scores")) result.setScores(scoresReader.readValue(parser));
                else parser.skipChildren();
            }
            if (parser.currentToken() != JsonToken.END_OBJECT)
                throw new IllegalArgumentException("Invalid committed analysis result");
            requireResultEnd(parser);
            return ScorePreview.from(result);
        }
    }

    private void requireResultEnd(JsonParser parser) {
        if (mapper.isEnabled(DeserializationFeature.FAIL_ON_TRAILING_TOKENS) && parser.nextToken() != null)
            throw new IllegalArgumentException("Invalid committed analysis result");
    }

    /** Add presentation-only enrichment without replacing the committed assessment. */
    public void enrich(AnalysisOperationContext context, AnalysisResult enriched) {
        finalizeResult(context, enriched);
    }

    /** Complete presentation preparation before exposing a terminal, retrievable result. */
    public void finalizeResult(AnalysisOperationContext context, AnalysisResult enriched) {
        tx.executeWithoutResult(status -> {
            var run = requireRun(context.operationId(), true); requireAuthority(run, context);
            if (run.state != ClusterAnalysisState.FINALIZING) return;
            var result = read(run.resultJson, AnalysisResult.class);
            if (!result.getRawScores().equals(enriched.getRawScores())
                    || !result.getNodeAssessments().equals(enriched.getNodeAssessments())
                    || !result.getSiblingAssessmentReviews().equals(enriched.getSiblingAssessmentReviews())
                    || !Objects.equals(result.getRelationSearchReport(), enriched.getRelationSearchReport()))
                throw new IllegalArgumentException("Enrichment cannot replace committed assessment evidence");
            result.setArchitectureView(enriched.getArchitectureView());
            result.setCopilot(enriched.getCopilot());
            var design = enriched.getFunctionalDesign();
            if (design != null) {
                if (!design.matches(read(run.commandJson, AnalyzeRequirementCommand.class).businessText())
                        || !design.retains(result.getFunctionalDesign()))
                    throw new IllegalArgumentException("Enrichment cannot replace source-bound functional evidence");
                result.setFunctionalDesign(design);
            }
            result.setWarnings(enriched.getWarnings()); result.setErrorMessage(enriched.getErrorMessage());
            result.setStatus(enriched.getStatus()); run.resultJson = json(result);
            result.setAnalysisDurationMillis(Math.max(0, System.currentTimeMillis() - run.createdAt));
            run.resultJson = json(result);
            run.state = "SUCCESS".equals(result.getStatus()) ? ClusterAnalysisState.COMPLETED : ClusterAnalysisState.PARTIAL;
            run.resultJson = json(completeContinuation(run, result, false));
            appendEvent(run, AnalysisProgressPhase.OPERATION_COMPLETED);
        });
    }

    public List<AnalysisProgressEvent> events(AnalysisOperationContext context, long after, int limit) {
        if (after < 0 || limit < 1 || limit > ClusterAnalysisEvent.RETAINED_COUNT) throw new IllegalArgumentException("Invalid event replay window");
        return tx.execute(status -> {
            requireAuthority(requireRun(context.operationId(), false), context);
            return em.createQuery("select e from ClusterAnalysisEvent e where e.operationId=:id and e.revision>:after order by e.revision", ClusterAnalysisEvent.class)
                    .setParameter("id", context.operationId()).setParameter("after", after).setMaxResults(limit).getResultList().stream()
                    .map(e -> (AnalysisProgressEvent) decode(e.eventJson)).toList();
        });
    }

    /** Read the current committed notification without advancing the operation's revision. */
    public AnalysisProgressEvent latestEvent(AnalysisOperationContext context) {
        return tx.execute(status -> {
            var run = requireRun(context.operationId(), false);
            requireAuthority(run, context);
            var record = em.find(ClusterAnalysisEvent.class, key(run.id + ":event:" + run.revision));
            if (record == null || !run.id.equals(record.operationId) || record.revision != run.revision
                    || !(decode(record.eventJson) instanceof AnalysisProgressEvent event)
                    || event.sequence() != run.revision || !context.equals(context(event.envelope()))) {
                throw new IllegalStateException("Analysis operation has no matching committed progress event");
            }
            return event;
        });
    }

    private void finish(ClusterAnalysisRun run) {
        var result = aggregate(run);
        run.state = "SUCCESS".equals(result.getStatus()) ? ClusterAnalysisState.COMPLETED : ClusterAnalysisState.PARTIAL;
        var command = read(run.commandJson, AnalyzeRequirementCommand.class);
        if (command.includeArchitectureView()) {
            run.state = ClusterAnalysisState.FINALIZING;
            result.freezeRequirementEvidence(command.businessText(), command.candidateCohort());
        }
        run.resultJson = json(run.state.terminal() ? completeContinuation(run, result, false) : result);
    }

    private void advanceRelations(ClusterAnalysisRun run) {
        run.state = ClusterAnalysisState.RELATIONS;
        var context = read(run.contextJson, AnalysisOperationContext.class);
        var tasks = works(run.id);
        var prerequisites = tasks.stream().filter(w -> w.taskType.equals(AnalysisTaskType.SUBTAXONOMY_ANALYSIS.name()))
                .map(w -> new AnalysisTaskId(w.taskId)).toList();
        var relationTasks = tasks.stream().filter(w -> w.taskType.equals(AnalysisTaskType.RELATION_ANALYSIS.name())).toList();
        if (relationTasks.isEmpty()) {
            var roots = storedRoots(run.id);
            var node = new AnalysisTaskGraph.Node(AnalysisTaskId.relation(run.id, roots), AnalysisTaskType.RELATION_ANALYSIS, roots, prerequisites);
            var preparation = factory(context).task(node);
            addWork(preparation, run.totalRoots, null); dispatch.dispatch(List.of(preparation)); return;
        }
        if (run.relationPlanJson == null) {
            if (relationTasks.stream().allMatch(w -> w.settled)) finish(run);
            return;
        }
        var plan = read(run.relationPlanJson, RelationSearchDistribution.Plan.class);
        var results = relationTasks.stream().filter(w -> w.settled && w.inputJson != null && w.resultJson != null)
                .map(w -> read(w.resultJson, RelationSearchDistribution.WorkResult.class)).toList();
        List<AnalysisTaskMessage> admitted = new ArrayList<>();
        for (var grant : RelationSearchDistribution.ready(plan, results)) {
            var id = AnalysisTaskId.relationWork(run.id, grant.targetRoot(), grant.ordinal());
            if (tasks.stream().anyMatch(w -> w.taskId.equals(id.value()))) continue;
            var header = new AnalysisEnvelope(AnalysisEnvelope.versionFor(context, 2), AnalysisMessageType.RELATION_ANALYSIS_TASK, run.id, id,
                    AnalysisTaskType.RELATION_ANALYSIS, context.authority(), context.requirement(), List.of(grant.targetRoot()),
                    1, relationTasks.getFirst().taskId, context.correlationId(),
                    java.time.Instant.now(), null);
            var task = new RelationAnalysisTask(header, List.of(grant.targetRoot()), prerequisites);
            addWork(task, run.totalRoots + 1 + grant.ordinal(), json(grant)); admitted.add(task);
        }
        if (!admitted.isEmpty()) dispatch.dispatch(admitted);
        else if (relationTasks.stream().allMatch(w -> w.settled)) finish(run);
    }

    private List<RelationSearchDistribution.WorkResult> relationResults(String id) {
        return works(id).stream().filter(w -> w.taskType.equals(AnalysisTaskType.RELATION_ANALYSIS.name())
                        && w.inputJson != null && w.resultJson != null)
                .map(w -> read(w.resultJson, RelationSearchDistribution.WorkResult.class)).toList();
    }

    /** Retained prerequisites are durable evidence, never broker-dispatched scoring work. */
    static AnalysisResult retainedRoot(AnalysisResult retained, String root) {
        var tree = retained.getTree().stream().filter(node -> root.equals(node.getCode())).toList();
        if (tree.isEmpty()) throw new IllegalArgumentException("Retained source catalogue root is absent");
        var codes = new HashSet<String>();
        java.util.function.Consumer<TaxonomyNodeDto> collect = new java.util.function.Consumer<>() {
            public void accept(TaxonomyNodeDto node) { codes.add(node.getCode()); if (node.getChildren() != null) node.getChildren().forEach(this); }
        };
        tree.forEach(collect);
        var raw = new LinkedHashMap<String, Double>(); var reasons = new LinkedHashMap<String, String>();
        retained.getRawScores().forEach((code, score) -> { if (codes.contains(code)) raw.put(code, score); });
        retained.getReasons().forEach((code, reason) -> { if (codes.contains(code)) reasons.put(code, reason); });
        var assessments = new LinkedHashMap<String, List<RequirementNodeAssessment>>();
        retained.getNodeAssessments().forEach((code, value) -> { if (codes.contains(code)) assessments.put(code, value); });
        var result = new AnalysisResult(raw, tree); result.setReasons(reasons); result.setProvider(retained.getProvider());
        result.setAnalysisProviderId(retained.getAnalysisProviderId());
        result.setAnalysisModelName(retained.getAnalysisModelName());
        result.setNodeAssessments(assessments);
        result.setSiblingAssessmentReviews(retained.getSiblingAssessmentReviews().stream()
                .filter(review -> codes.contains(review.parentCode()) && codes.containsAll(review.nodeCodes())).toList());
        result.setAnalysisScope(new AnalysisScope(Set.of(root), AnalysisMode.TAXONOMIES_ONLY));
        var missing = new LinkedHashMap<String, AnalysisCoverage.Diagnostic>();
        if (retained.getAnalysisCoverage() != null) retained.getAnalysisCoverage().nodes().forEach((code, assessment) -> {
            if (codes.contains(code) && assessment.state() == AnalysisCoverage.State.UNKNOWN)
                missing.put(code, new AnalysisCoverage.Diagnostic(assessment.reason(), assessment.questionOwner()));
        });
        result.setAnalysisCoverage(AnalysisCoverage.deriveWithDiagnostics(tree, raw, result.getScores(), missing, null));
        result.setStatus(result.getAnalysisCoverage().hasOpenEvaluations() ? "PARTIAL" : "SUCCESS");
        return result;
    }

    private record RelationHandoff(RelationSearchReport previous, Integer finalCalls) { }

    private AnalysisResult aggregate(ClusterAnalysisRun run) { return aggregate(run, null); }

    private AnalysisResult aggregate(ClusterAnalysisRun run, RelationHandoff handoff) {
        var scores = new LinkedHashMap<String, Double>(); var reasons = new LinkedHashMap<String, String>();
        var contexts = new LinkedHashMap<String, AnalysisScoreSemantics.NodeContext>();
        var assessments = new LinkedHashMap<String, List<RequirementNodeAssessment>>();
        var siblingReviews = new ArrayList<SiblingAssessmentReview>();
        List<TaxonomyNodeDto> tree = new ArrayList<>(); List<String> warnings = new ArrayList<>();
        List<TaxonomyDiscrepancy> discrepancies = new ArrayList<>(); List<ProductCoverageGap> gaps = new ArrayList<>();
        var coverage = new ClusterAnalysisCoverage();
        var command = read(run.commandJson, AnalyzeRequirementCommand.class);
        var retained = command.retainedAnalysis();
        var functional = retainedFunctionalDesign(command);
        var previousRelations = handoff == null || handoff.previous() == null ? retainedRelations(command) : handoff.previous();
        String provider = retained == null ? null : retained.getProvider();
        var recordedModels = new HashSet<String>();
        boolean allModelsRecorded = true;
        if (retained != null) warnings.addAll(retained.getWarnings());
        for (var work : works(run.id)) {
            if (!work.taskType.equals(AnalysisTaskType.SUBTAXONOMY_ANALYSIS.name())) continue;
            var progress = ClusterAnalysisProgress.read(work.progressJson, mapper);
            if (progress != null) functional = retainFunctionalDesign(functional, progress.functionalDesign(), command.businessText());
            var rootResult = work.resultJson == null ? null : read(work.resultJson, AnalysisResult.class);
            if (rootResult != null) functional = retainFunctionalDesign(functional, rootResult.getFunctionalDesign(), command.businessText());
            if (retained != null) continue;
            if (work.resultJson == null) {
                allModelsRecorded = false;
                coverage.add(work.root, null);
                warnings.add(work.root + ": " + Objects.toString(work.failureReason, "unexecuted root") + "; no negative finding");
                continue;
            }
            var result = rootResult;
            String recordedModel = result.getAnalysisModelName();
            if (recordedModel == null || recordedModel.isBlank()) allModelsRecorded = false;
            else recordedModels.add(recordedModel);
            coverage.add(work.root, result);
            siblingReviews.addAll(result.getSiblingAssessmentReviews());
            for (var score : result.getRawScores().entrySet()) {
                if (scores.putIfAbsent(score.getKey(), score.getValue()) != null)
                    throw new IllegalStateException("Conflicting catalogue identities across root results");
            }
            reasons.putAll(result.getReasons()); contexts.putAll(result.getScoreSemanticsContext());
            result.getNodeAssessments().forEach((code, values) -> {
                if (assessments.putIfAbsent(code, values) != null)
                    throw new IllegalStateException("Conflicting requirement evidence across root results");
            });
            if (result.getTree() != null) tree.addAll(result.getTree());
            warnings.addAll(result.getWarnings()); discrepancies.addAll(result.getDiscrepancies());
            gaps.addAll(result.getProductCoverageGaps()); provider = result.getProvider();
            if (!"SUCCESS".equals(result.getStatus())) warnings.add(work.root + ": "
                    + Objects.toString(result.getErrorMessage(), "partial assessment"));
        }
        var result = retained == null ? new AnalysisResult(scores, tree) : read(json(retained), AnalysisResult.class);
        result.setFunctionalDesign(functional);
        // Aggregate new work before computing reports; never reuse an earlier completion claim.
        result.setCopilot(null);
        if (retained == null) {
            result.setReasons(reasons); result.setScoreSemanticsContext(contexts);
            result.setNodeAssessments(assessments);
            result.setSiblingAssessmentReviews(siblingReviews);
        }
        var context = read(run.contextJson, AnalysisOperationContext.class);
        if (retained == null) result.setAnalysisCoverage(coverage.combine(context.authority(),
                root -> read(shard(context, TaxonomyShardRoot.of(root)), RootCatalogueSnapshot.class)));
        for (var work : works(run.id)) if (work.taskType.equals(AnalysisTaskType.RELATION_ANALYSIS.name()) && work.failureReason != null)
            warnings.add(work.failureReason + ": relation work incomplete; no negative finding");
        if (run.relationPlanJson != null) {
            var report = RelationSearchDistribution.combine(read(run.relationPlanJson, RelationSearchDistribution.Plan.class),
                    relationResults(run.id), previousRelations);
            report = report.withBudget(relationBudget(command, report.budget()));
            result.setRelationSearchReport(report); result.setProvisionalRelations(List.of());
            if (!report.isSearchExhausted()) {
                String summary = "RELATION_SEARCH_PARTIAL: " + report.totalCalls() + "/" + report.maxCalls()
                        + " evaluation attempts; " + report.result().unfinished().size() + " unfinished search batches."
                        + (report.stopReason().isEmpty() ? "" : " " + report.stopReason());
                result.setErrorMessage(com.taxonomy.analysis.service.AnalysisStoppedException
                        .primaryRelationDiagnostic(report.stopReason(), summary));
                warnings.add(summary); warnings.addAll(report.warnings());
            }
        }
        if (run.relationPlanJson == null) {
            if (previousRelations != null) result.setRelationSearchReport(
                    previousRelations.withBudget(relationBudget(command, null)));
            result.setProvisionalRelations(works(run.id).stream()
                    .filter(work -> work.taskType.equals(AnalysisTaskType.RELATION_ANALYSIS.name())
                            && work.inputJson == null && work.resultJson != null)
                    .flatMap(work -> read(work.resultJson, ClusterRelationComputation.ScoreOnly.class).hypotheses().stream())
                    .toList());
        }
        var report = result.getRelationSearchReport();
        if (handoff != null && handoff.finalCalls() != null && report != null && report.budget() != null) {
            var usage = report.budget();
            var oldPolicy = command.continuationBinding().relationBudget();
            int before = oldPolicy == null ? usage.spentCalls() - usage.newCalls() : oldPolicy.callsBeforeExecution();
            result.setRelationSearchReport(report.withBudget(usage.withSpentCalls(handoff.finalCalls(), before)));
        }
        result.setWarnings(warnings);
        if (retained == null) { result.setDiscrepancies(discrepancies); result.setProductCoverageGaps(gaps); }
        result.setProvider(provider); result.setStatus(warnings.isEmpty() && (retained == null || "SUCCESS".equals(retained.getStatus())) ? "SUCCESS" : "PARTIAL");
        result.setAnalysisOperationId(run.id);
        if (retained == null) {
            result.setAnalysisProviderId(command.provider());
            if (allModelsRecorded && recordedModels.size() == 1)
                result.setAnalysisModelName(recordedModels.iterator().next());
        }
        result.setAnalysisScope(command.analysisScope());
        result.setAdministrativeSources(command.administrativeSources());
        result.setCandidateCohortSize(command.candidateCohort() == null ? null : command.candidateCohort().codes().size());
        result.setModelBinding(command.modelBinding());
        result.setAnalysisReasonLength(command.analysisReasonLength());
        result.setAnalysisLanguage(command.analysisLanguage());
        result.setViewContext(run.viewJson == null ? null : read(run.viewJson, ViewContext.class));
        result.setAnalysisDurationMillis(Math.max(0, System.currentTimeMillis() - run.createdAt));
        return result;
    }

    private FunctionalDesign retainedFunctionalDesign(AnalyzeRequirementCommand command) {
        var design = command.retainedAnalysis() == null ? null : command.retainedAnalysis().getFunctionalDesign();
        if (design != null && !design.matches(command.businessText())) design = null;
        var binding = command.continuationBinding();
        if (continuations != null && binding != null) design = retainFunctionalDesign(design,
                continuations.previousFunctionalDesign(new com.taxonomy.analysis.recovery.AnalysisContinuationStore.Claim(
                        binding.id(), binding.token(), null)), command.businessText());
        return design;
    }

    static FunctionalDesign retainFunctionalDesign(FunctionalDesign current, FunctionalDesign next, String original) {
        if (next == null) return current;
        if (!next.matches(original)) throw new IllegalArgumentException("Functional evidence differs from the admitted requirement");
        if (next.retains(current)) return next;
        if (current != null && current.retains(next)) return current;
        throw new IllegalArgumentException("Conflicting functional progress across source deliveries");
    }

    private RelationSearchReport retainedRelations(AnalyzeRequirementCommand command) {
        if (!command.requiresSourcePreparation()) return null;
        var binding = command.continuationBinding();
        if (continuations != null && binding != null) {
            var previous = continuations.previousRelations(new com.taxonomy.analysis.recovery.AnalysisContinuationStore.Claim(
                    binding.id(), binding.token(), null));
            if (previous != null) return previous;
        }
        return command.retainedAnalysis() == null ? null : command.retainedAnalysis().getRelationSearchReport();
    }

    /** Read committed new-call counts without reopening or mutating a paused/terminal claim. */
    private RelationSearchBudget relationBudget(AnalyzeRequirementCommand command, RelationSearchBudget usage) {
        var binding = command.continuationBinding();
        if (continuations == null || binding == null) return usage;
        var policy = binding.relationBudget();
        if (policy != null) {
            boolean currentAdmission = usage != null && usage.spentCalls() - usage.newCalls() == policy.callsBeforeExecution()
                    && usage.callsPerSlice() == policy.callsPerSlice() && usage.maxTotalCalls() == policy.maxTotalCalls()
                    && usage.automatic() == policy.automatic() && usage.sourcesPerSlice() == policy.sourcesPerSlice()
                    && usage.workItemsPerSlice() == policy.workItemsPerSlice() && usage.sourceCohortSize() == policy.sourceCohortSize();
            usage = new RelationSearchBudget(policy.callsPerSlice(), policy.maxTotalCalls(), currentAdmission ? usage.newCalls() : 0,
                    currentAdmission ? usage.spentCalls() : policy.callsBeforeExecution(), policy.automatic(),
                    currentAdmission ? usage.slices() : 0, policy.sourcesPerSlice(), policy.workItemsPerSlice(), policy.sourceCohortSize());
        }
        if (usage == null) return null;
        var counts = em.createQuery("select r.relationCallsSpent from AnalysisContinuationRun r where r.id=:id and r.claimToken=:token", Integer.class)
                .setParameter("id", binding.id()).setParameter("token", binding.token()).getResultList();
        if (counts.isEmpty() || counts.getFirst() == null) return usage;
        int before = policy == null ? usage.spentCalls() - usage.newCalls() : policy.callsBeforeExecution();
        return usage.withSpentCalls(counts.getFirst(), before);
    }

    private void appendEvent(ClusterAnalysisRun run, AnalysisProgressPhase phase) {
        run.revision++; run.updatedAt = System.currentTimeMillis();
        var context = read(run.contextJson, AnalysisOperationContext.class);
        var event = factory(context).progress(run.revision, phase, null, run.completedRoots, run.totalRoots);
        var record = new ClusterAnalysisEvent(); record.id = key(run.id + ":event:" + run.revision);
        record.operationId = run.id; record.revision = run.revision; record.eventJson = encode(event); em.persist(record);
        if (run.revision > ClusterAnalysisEvent.RETAINED_COUNT) {
            em.createQuery("delete from ClusterAnalysisEvent e where e.operationId=:id and e.revision<:first")
                    .setParameter("id", run.id)
                    .setParameter("first", ClusterAnalysisEvent.firstRetainedRevision(run.revision)).executeUpdate();
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override public void afterCommit() {
                try { events.accept(event); }
                catch (RuntimeException ignored) { /* Durable replay remains authoritative after a live delivery gap. */ }
            }
        });
    }

    private ClusterAnalysisWork addWork(AnalysisTaskMessage task, int ordinal, String input) {
        var work = new ClusterAnalysisWork(); work.id = key(task.taskId().value());
        work.operationId = task.envelope().operationId(); work.taskId = task.taskId().value();
        work.taskType = task.taskType().name(); work.root = task.routingRoot() == null ? null : task.routingRoot().code();
        work.ordinal = ordinal; work.messageJson = encode(task); work.inputJson = input; work.state = "QUEUED";
        em.persist(work);
        return work;
    }
    private ClusterAnalysisRun requireRun(String id, boolean lock) {
        if (lock) {
            // A real row write serializes the short coordinator mutation on every
            // supported MVCC database. Some SELECT FOR UPDATE implementations can
            // return a pre-lock snapshot: that would allocate the same event revision
            // twice. Refresh after the write; never hold this lock during computation.
            int changed = em.createQuery("update ClusterAnalysisRun r set r.version=r.version+1 where r.id=:id")
                    .setParameter("id", id).executeUpdate();
            if (changed != 1) throw new IllegalStateException("Analysis operation is unavailable in this scope");
        }
        var run = em.find(ClusterAnalysisRun.class, id);
        if (run == null) throw new IllegalStateException("Analysis operation is unavailable in this scope");
        if (lock) em.refresh(run);
        return run;
    }
    private ClusterAnalysisWork requireWork(AnalysisTaskMessage task) {
        var work = em.find(ClusterAnalysisWork.class, key(task.taskId().value()));
        if (work == null || !work.taskId.equals(task.taskId().value())) throw new IllegalStateException("Unexpected analysis task");
        var expected = (AnalysisTaskMessage) decode(work.messageJson);
        AnalysisTaskIdentity.requireSameSource(expected.envelope(), task.envelope());
        if (expected instanceof RelationAnalysisTask relation && task instanceof RelationAnalysisTask delivered
                && (!relation.prerequisiteTasks().equals(delivered.prerequisiteTasks()) || !relation.targetRoots().equals(delivered.targetRoots())))
            throw new IllegalStateException("Relation input references changed");
        return work;
    }
    private List<ClusterAnalysisWork> works(String operation) {
        return em.createQuery("select w from ClusterAnalysisWork w where w.operationId=:id order by w.ordinal", ClusterAnalysisWork.class)
                .setParameter("id", operation).getResultList();
    }
    private void requireAuthority(ClusterAnalysisRun run, AnalysisOperationContext context) {
        requireSource(run, context);
        if (run.expired()) throw ClusterAnalysisRetention.expired();
    }
    private void requireSource(ClusterAnalysisRun run, AnalysisOperationContext context) {
        if (!read(run.contextJson, AnalysisOperationContext.class).equals(context))
            throw new IllegalStateException("Analysis operation source identity mismatch");
    }
    private static void validateInput(AnalysisOperationContext context, AnalyzeRequirementCommand command,
                                      Map<TaxonomyShardRoot, String> shards, Set<TaxonomyShardRoot> available) {
        Objects.requireNonNull(context); Objects.requireNonNull(command); Objects.requireNonNull(shards);
        if (command.retainedAnalysis() != null && (command.continuationBinding() == null || !command.analysisScope().includesRelations()))
            throw new IllegalArgumentException("Retained relation input requires explicit continuation authority");
        var workspace = Objects.requireNonNull(command.workspaceContext());
        // Bind the immutable source identity before evaluating caller-supplied input.
        var authority = context.authority();
        if (!context.requirement().matches(command.businessText()) || command.username() == null || command.username().isBlank()
                || !command.username().equals(workspace.username())
                || !authority.repositoryId().equals(workspace.repositoryId())
                || !Objects.equals(authority.workspaceId(), workspace.workspaceId())
                || !Objects.equals(authority.branch(), workspace.currentBranch()))
            throw new IllegalStateException("Operation input does not match its immutable authority");
        if (shards.isEmpty() || shards.size() > available.size() || shards.keySet().stream().anyMatch(r -> !available.contains(r)
                || !command.analysisScope().selects(r.code()))) throw new IllegalArgumentException("Invalid selected catalogue shards");
        if (!command.analysisScope().taxonomyRoots().isEmpty()
                && !shards.keySet().stream().map(TaxonomyShardRoot::code).collect(java.util.stream.Collectors.toSet())
                .equals(command.analysisScope().taxonomyRoots())) throw new IllegalArgumentException("Incomplete selected catalogue shards");
        long characters = 0;
        for (String value : shards.values()) { if (value == null || value.isBlank()) throw new IllegalArgumentException("Missing shard input"); characters += value.length(); }
        if (characters > MAX_JSON_CHARACTERS) throw new IllegalArgumentException("Frozen catalogue input exceeds operation bound");
    }
    public static AnalysisOperationContext context(AnalysisEnvelope envelope) {
        return new AnalysisOperationContext(envelope.operationId(), envelope.authority(), envelope.requirement(), envelope.correlationId());
    }
    private static AnalysisMessageFactory factory(AnalysisOperationContext context) { return new AnalysisMessageFactory(context, Clock.systemUTC()); }
    private String json(Object value) {
        String result = mapper.writeValueAsString(value);
        if (result.length() > MAX_JSON_CHARACTERS) throw new IllegalArgumentException("Analysis payload exceeds operation bound");
        return result;
    }
    private <T> T read(String json, Class<T> type) { return mapper.readValue(json, type); }
    private String encode(AnalysisMessage message) { return new String(codec.encode(message), StandardCharsets.UTF_8); }
    private AnalysisMessage decode(String json) { return codec.decode(json.getBytes(StandardCharsets.UTF_8)); }
    private static String key(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
    public static String scopeKey(WorkspaceContext scope) {
        Objects.requireNonNull(scope, "workspace scope");
        var parts = java.util.Arrays.asList(scope.username(), scope.repositoryId(), scope.workspaceId(), scope.currentBranch());
        return key(parts.stream().map(value -> value == null ? "-1:" : value.length() + ":" + value)
                .collect(java.util.stream.Collectors.joining()));
    }
}
