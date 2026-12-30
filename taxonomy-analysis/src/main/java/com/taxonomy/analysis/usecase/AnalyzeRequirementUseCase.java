package com.taxonomy.analysis.usecase;

import com.taxonomy.extension.api.llm.ProviderId;

import com.taxonomy.analysis.dto.AiTargetDtos.AiTargetDescriptor;
import com.taxonomy.analysis.service.AiPromptBudgetPolicy;
import com.taxonomy.analysis.service.AnalysisRelationGenerator;
import com.taxonomy.analysis.service.LlmProvider;
import com.taxonomy.analysis.service.LlmService;
import com.taxonomy.architecture.service.ArchitectureGuidanceService;
import com.taxonomy.architecture.service.RequirementArchitectureViewService;
import com.taxonomy.architecture.service.AnalysisCopilotService;
import com.taxonomy.dto.AnalysisClarification;
import com.taxonomy.dto.AnalysisLanguage;
import com.taxonomy.dto.AnalysisResult;
import com.taxonomy.dto.RelationSearchReport;
import com.taxonomy.dto.RequirementArchitectureView;
import com.taxonomy.export.DiagramViewMetadata;
import com.taxonomy.architecture.service.ArchitectureReportMetadataPort;
import com.taxonomy.relations.service.HypothesisService;
import com.taxonomy.workspace.service.WorkspaceViewContextReadPort;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import com.taxonomy.analysis.service.AnalysisProgressRegistry;
import com.taxonomy.analysis.service.AnalysisRunControl;
import com.taxonomy.analysis.service.AnalysisStoppedException;
import com.taxonomy.analysis.cluster.ClusterAnalysisExecution;

import com.taxonomy.analysis.dag.AnalysisOperationContext;
import com.taxonomy.analysis.dag.AnalysisTaskId;
import com.taxonomy.analysis.dag.AnalysisTaskOutcome;
import com.taxonomy.analysis.dag.RelationAnalysisTask;
import com.taxonomy.analysis.dag.TaxonomyShardRoot;
import com.taxonomy.analysis.dag.inprocess.InProcessAnalysisOperation;
import com.taxonomy.dto.ViewContext;
import com.taxonomy.workspace.service.WorkspaceContext;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;

@Service
public class AnalyzeRequirementUseCase {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(AnalyzeRequirementUseCase.class);
    @org.springframework.beans.factory.annotation.Autowired
    private com.taxonomy.dto.AdministrativeSourceLookup administrativeCatalogue;


    @Autowired(required = false)
    private ClusterAnalysisExecution clusterExecution;

    @Autowired
    private AnalysisProgressRegistry analysisProgressRegistry;

    @Autowired
    private com.taxonomy.catalog.snapshot.CatalogueSnapshotService catalogueSnapshots;


    @Autowired
    private com.taxonomy.analysis.relations.RequirementRelationSearchService requirementRelationSearch;

    @Autowired
    private FunctionalDesignAnalysis functionalDesign;

    @Autowired
    private ArchitectureGuidanceService guidance;

    private final LlmService llmService;
    private final AiPromptBudgetPolicy promptBudgetPolicy;
    private final RequirementArchitectureViewService architectureViewService;
    private final AnalysisRelationGenerator analysisRelationGenerator;
    private final HypothesisService hypothesisService;
    private final WorkspaceViewContextReadPort repositoryStateService;
    private final ArchitectureReportMetadataPort metadataPort;
    private final AnalysisCopilotService copilot = new AnalysisCopilotService();

    public AnalyzeRequirementUseCase(
            LlmService llmService,
            AiPromptBudgetPolicy promptBudgetPolicy,
            RequirementArchitectureViewService architectureViewService,
            AnalysisRelationGenerator analysisRelationGenerator,
            HypothesisService hypothesisService,
            WorkspaceViewContextReadPort repositoryStateService,
            ArchitectureReportMetadataPort metadataPort) {
        this.llmService = llmService;
        this.promptBudgetPolicy = promptBudgetPolicy;
        this.architectureViewService = architectureViewService;
        this.analysisRelationGenerator = analysisRelationGenerator;
        this.hypothesisService = hypothesisService;
        this.repositoryStateService = repositoryStateService;
        this.metadataPort = metadataPort;
    }

    /**
     * Analyze a request. Ad-hoc requests persist generated hypotheses immediately.
     * Project analyses carry immutable snapshot provenance; their caller owns a
     * durable claim boundary and therefore persists hypotheses only after that
     * claim has been revalidated and locked.
     */
    public AnalyzeRequirementResult analyze(AnalyzeRequirementCommand command) {
        return execute(command, command.provenance() == null ? Submission.AD_HOC : Submission.QUEUED, null);
    }

    /** Finish a locally scored project snapshot from retained evidence after the worker rechecks ownership. */
    public void completeProjectDesign(AnalyzeRequirementCommand command, AnalysisResult result) {
        if (functionalDesign != null && command.provenance() != null && !"ERROR".equals(result.getStatus())) {
            var previous = result.getFunctionalDesign();
            functionalDesign.retain(command, result);
            if (guidance != null && result.getArchitectureView() != null && result.getArchitectureView().getGuidance() != null)
                guidance.finishGuidance(result, previous);
        }
    }

    /** Resume the accepted delivery's durable analysis, or capture its input for first admission. */
    public AnalyzeRequirementResult analyzeUnpublished(String operationId, WorkspaceContext scope, String requirementText,
                                                        Supplier<AnalyzeRequirementCommand> admission) {
        AnalysisTaskId.requireOperationId(operationId);
        if (clustered()) {
            var resumeScope = new ClusterAnalysisExecution.ResumeScope(
                    scope.username(), scope.repositoryId(), scope.workspaceId(), scope.currentBranch());
            var retained = clusterExecution.resumeUnpublished(operationId, resumeScope, requirementText);
            if (retained.isPresent()) return new AnalyzeRequirementResult(retained.get());
        }
        var command = admission.get();
        if (!scope.equals(command.workspaceContext()) || !Objects.equals(scope.username(), command.username())
                || !Objects.equals(requirementText, command.businessText()) || command.provenance() != null
                || command.continuationBinding() != null) {
            throw new IllegalArgumentException("Analysis input does not match the accepted delivery");
        }
        return execute(command, Submission.QUEUED, operationId);
    }

    private enum Submission { AD_HOC, QUEUED }

    private boolean clustered() {
        return clusterExecution != null && !com.taxonomy.analysis.recovery.AnalysisCheckpointSession.active();
    }

    private AnalyzeRequirementResult execute(AnalyzeRequirementCommand command, Submission submission, String operationId) {
        command = freezeGenerationContract(command);
        if (clustered()) {
            ViewContext view = resolveViewContext(command);
            var context = operationId == null ? operationContext(command, view)
                    : AnalysisOperationContexts.create(operationId, command, view);
            return analyze(command, context, view);
        }
        boolean publishHypotheses = submission == Submission.AD_HOC
                && !com.taxonomy.analysis.recovery.AnalysisCheckpointSession.active();
        if (analysisProgressRegistry == null || AnalysisRunControl.active()) {
            return analyze(command, publishHypotheses);
        }
        try (var run = submission == Submission.QUEUED
                ? analysisProgressRegistry.openDurable(null, command.username(), command.workspaceContext(), command.provenance())
                : analysisProgressRegistry.open(null, command.username(), command.workspaceContext(), null)) {
            AnalyzeRequirementResult result = analyze(command, publishHypotheses);
            run.finish(result.analysisResult());
            return result;
        }
    }

    /** The HTTP adapter supplies the operation ID before durable admission. */
    public AnalyzeRequirementResult analyze(AnalyzeRequirementCommand command, AnalysisOperationContext context,
                                             ViewContext view) {
        if (clusterExecution == null) throw new IllegalStateException("Cluster execution is not configured");
        command = freezeGenerationContract(command);
        llmService.requireProviderAdmissible(command.provider(), command.provenance() != null);
        var target = promptBudgetPolicy.requireWithinBudget(command.businessText(), command.provider());
        // Root scoring, relation work and rendering have already been persisted when this returns.
        return analysisResult(command, target, clusterExecution.execute(context, command, view, ignored -> { }));
    }

    private AnalyzeRequirementResult analyze(AnalyzeRequirementCommand command,
                                             boolean persistHypotheses) {
        long startedNanos = System.nanoTime();
        InProcessAnalysisOperation operation = null;
        com.taxonomy.catalog.snapshot.FrozenCatalogueContext.Scope catalogueScope = null;
        try (var profile = com.taxonomy.relations.service.AdmittedRelationRules.open(command.modelBinding());
             var reasonScope = com.taxonomy.analysis.service.AnalysisReasonContext.open(command.analysisReasonLength());
             var languageScope = com.taxonomy.analysis.service.AnalysisLanguageContext.open(command.analysisLanguage());
             var mockScope = command.retainedAnalysis() != null || command.providerBinding() != null || "MOCK".equalsIgnoreCase(command.provider())
                ? llmService.withProviderBinding(command.provider(), command.providerBinding()) : null) {
            llmService.requireProviderAdmissible(command.provider(), command.provenance() != null);
            applyProviderOverride(command.provider());
            // An unbound provider choice does not disable global mock execution.
            String executionProvider = llmService.isMockMode() ? "MOCK" : command.provider();
            var target = promptBudgetPolicy.requireWithinBudget(
                    command.businessText(), executionProvider);
            // Exact read authority is captured once before any task and reported on the result.
            ViewContext viewContext = resolveViewContext(command);
            operation = InProcessAnalysisOperation.open(operationContext(command, viewContext), null);

            catalogueScope = command.candidateCohort() != null
                    ? AdmittedCatalogue.openForCandidates(catalogueSnapshots, command.modelBinding(), command.workspaceContext())
                    : command.retainedAnalysis() != null ? AdmittedCatalogue.open(catalogueSnapshots, command.modelBinding(), command.workspaceContext())
                    : AdmittedCatalogue.openForScoring(catalogueSnapshots, command.modelBinding(), command.workspaceContext(),
                            llmService);
            if (command.retainedAnalysis() != null) {
                var original = command.retainedAnalysis().getViewContext();
                if (original == null || viewContext == null || !java.util.Objects.equals(original.basedOnCommit(), viewContext.basedOnCommit())
                        || !java.util.Objects.equals(original.basedOnBranch(), viewContext.basedOnBranch()))
                    throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT,
                            "The original source changed before relation execution");
                if (catalogueScope == null) catalogueScope = bindRetainedCatalogue(command, viewContext);
            }
            // Source behaviour gets the first use of the same provider/claim/runtime budget.
            // A new execution does not inherit the previous slice's TIME_LIMIT diagnostic.
            var functional = new AnalysisResult();
            if (command.retainedAnalysis() != null) functional.setFunctionalDesign(command.retainedAnalysis().getFunctionalDesign());
            AnalysisStoppedException executionStop = null;
            if (functionalDesign != null) {
                try { functionalDesign.complete(command, functional); }
                catch (AnalysisStoppedException stopped) { executionStop = stopped; }
            }
            AnalysisResult result;
            try {
                result = command.retainedAnalysis() != null
                        ? new tools.jackson.databind.ObjectMapper().readValue(new tools.jackson.databind.ObjectMapper().writeValueAsString(command.retainedAnalysis()), AnalysisResult.class)
                        : executionStop != null ? afterDesignStop(command, executionStop)
                        : command.candidateCohort() != null ? llmService.unscoredCandidateBase(command.analysisScope())
                        : command.analysisScope().legacyFull() ? llmService.analyzeWithBudget(command.businessText())
                        : llmService.analyzeWithBudget(command.businessText(), command.analysisScope());
            } catch (AnalysisStoppedException stopped) {
                executionStop = stopped;
                result = stopped.partialResult() == null ? new AnalysisResult(java.util.Map.of(), java.util.List.of()) : stopped.partialResult();
            }
            if (functional.getFunctionalDesign() != null) result.setFunctionalDesign(functional.getFunctionalDesign());
            if (executionStop != null) {
                result.setStatus("PARTIAL"); result.setErrorMessage(executionStop.getMessage());
                var warnings = new java.util.ArrayList<>(result.getWarnings() == null ? java.util.List.<String>of() : result.getWarnings());
                warnings.add(executionStop.getMessage()); result.setWarnings(warnings);
            }
            // Reports from an earlier retained result do not describe this new execution.
            result.setCopilot(null);
            result.setAnalysisScope(command.analysisScope());
            result.setAdministrativeSources(command.administrativeSources());
            result.setCandidateCohortSize(command.candidateCohort() == null ? null : command.candidateCohort().codes().size());
            result.setModelBinding(command.modelBinding());
            result.setAnalysisReasonLength(command.analysisReasonLength());
            result.setAnalysisLanguage(command.analysisLanguage());
            if (result.getAnalysisCoverage() != null && (result.getErrorMessage() == null
                    || result.getErrorMessage().startsWith("RELATION_SEARCH_PARTIAL:"))) {
                var cause = result.getAnalysisCoverage().assessmentProblem(result.getRecovery(), command.analysisLanguage());
                if (cause != null) {
                    result.setErrorMessage(cause);
                    if ("SUCCESS".equals(result.getStatus())) result.setStatus("PARTIAL");
                }
            }
            if (command.retainedAnalysis() != null) {
                AnalysisRunControl.planNodes(command.analysisScope().selectedTree(result.getTree()));
                var retainedEvidence = new com.taxonomy.dto.LlmCallDetail();
                retainedEvidence.setScores(result.getRawScores()); retainedEvidence.setProvider(result.getProvider());
                retainedEvidence.setNodeAssessments(result.getNodeAssessments());
                // Publish accepted source coverage without fabricating a new provider attempt.
                AnalysisRunControl.assessment(retainedEvidence);
            }
            if (executionStop == null && command.requiresSourcePreparation()
                    && (command.retainedAnalysis() != null || result.getErrorMessage() == null || !isCooperativeStop(result.getErrorMessage()))) {
                try {
                    AnalysisRunControl.phase("RELATIONS", null);
                    runRelationTask(operation, command, result, persistHypotheses);
                } catch (AnalysisStoppedException stopped) {
                    result.setStatus("PARTIAL");
                    result.setErrorMessage(stopped.getMessage());
                    var warnings = new java.util.ArrayList<>(result.getWarnings() == null
                            ? java.util.List.<String>of() : result.getWarnings());
                    warnings.add(stopped.getMessage());
                    result.setWarnings(warnings);
                } catch (RuntimeException relationFailure) {
                    com.taxonomy.analysis.service.AnalysisExecutionFailures.rethrow(relationFailure);
                    if (!"ERROR".equals(result.getStatus())) result.setStatus("PARTIAL");
                    String warning = "RELATION_EVALUATION_FAILED: retained node assessments remain usable; "
                            + relationFailure.getClass().getSimpleName();
                    var warnings = new java.util.ArrayList<>(result.getWarnings() == null ? java.util.List.<String>of() : result.getWarnings());
                    warnings.add(warning); result.setWarnings(warnings);
                    if (result.getErrorMessage() == null) result.setErrorMessage(warning);
                }
            }
            // Projection consumes retained evidence only. A failed/paused relation request
            // must not prevent the user from seeing already accepted node assessments.
            enrichWithArchitectureView(command, result);
            result.setViewContext(viewContext);
            if (command.includeArchitectureView())
                result.setCopilot(copilot.analyze(result, command.businessText()));
            result.setAnalysisDurationMillis(Math.max(0L, (System.nanoTime() - startedNanos) / 1_000_000L));
            result.freezeRequirementEvidence(command.businessText(), command.candidateCohort());
            if (functionalDesign != null && command.includeArchitectureView()
                    && !"ERROR".equals(result.getStatus())) {
                functionalDesign.retain(command, result);
            }
            if (guidance != null && command.includeArchitectureView()) guidance.captureGuidance(result, null);
            return analysisResult(command, target, result);
        } finally {
            if (operation != null) operation.close();
            if (catalogueScope != null) catalogueScope.close();
            llmService.clearRequestProvider();
        }
    }

    /** A provider budget can expire before traversal. Only read the already bound catalogue locally. */
    private AnalysisResult afterDesignStop(AnalyzeRequirementCommand command, AnalysisStoppedException stop) {
        var cohort = command.candidateCohort();
        if ((stop.reason() == AnalysisStoppedException.Reason.TIME_LIMIT
                || stop.reason() == AnalysisStoppedException.Reason.CALL_BUDGET)
                && command.includeArchitectureView() && command.analysisScope().includesRelations()
                && cohort != null && cohort.retrievalPlan() != null
                && CandidateAnalysisAdmission.usesFragments(command.analysisScope(), command.modelBinding())
                && !cohort.retrievalPlan().architectureFragments().isEmpty()) {
            return llmService.unscoredCandidateBase(command.analysisScope());
        }
        return new AnalysisResult(java.util.Map.of(), java.util.List.of());
    }

    private static AnalyzeRequirementResult analysisResult(AnalyzeRequirementCommand command,
                                                            AiTargetDescriptor target, AnalysisResult result) {
        // Fresh in-process work uses the target resolved before scoring. Durable and retained
        // results carry their own recorded identity; missing historical data stays unknown.
        if (target != null && result != null && command.retainedAnalysis() == null
                && (result.getAnalysisOperationId() == null || result.getAnalysisOperationId().isBlank())) {
            boolean modelMissing = result.getAnalysisModelName() == null || result.getAnalysisModelName().isBlank();
            if (modelMissing && (result.getAnalysisProviderId() == null || result.getAnalysisProviderId().isBlank()))
                result.setAnalysisProviderId(target.provider());
            if (modelMissing && target.provider().equals(result.getAnalysisProviderId()))
                result.setAnalysisModelName(target.publicModelId());
        }
        return new AnalyzeRequirementResult(result);
    }

    private AnalyzeRequirementCommand freezeGenerationContract(AnalyzeRequirementCommand command) {
        var revision = command.analysisScope().publicAdministrationRevision();
        if (revision != null && command.administrativeSources() == null) {
            var plan = command.candidateCohort() == null ? null : command.candidateCohort().retrievalPlan();
            var sources = plan != null && revision.equals(plan.publicAdministrationRevision()) ? plan.administrativeSources()
                    : administrativeCatalogue.search(revision, command.businessText(), command.workspaceContext());
            command = command.withAdministrativeSources(sources);
        }
        if (command.analysisReasonLength() == null) command = command.withAnalysisReasonLength(
                com.taxonomy.analysis.service.AnalysisReasonContext.effective(llmService.resolveAnalysisReasonLength(null)));
        if (command.analysisLanguage() == null && command.continuationBinding() == null && command.provenance() == null
                && !com.taxonomy.analysis.recovery.AnalysisCheckpointSession.active()) {
            command = command.withAnalysisLanguage(com.taxonomy.analysis.service.AnalysisLanguageContext.resolveCurrentRequest(null));
        }
        return command;
    }

    private com.taxonomy.catalog.snapshot.FrozenCatalogueContext.Scope bindRetainedCatalogue(
            AnalyzeRequirementCommand command, ViewContext view) {
        if (catalogueSnapshots == null) throw new IllegalStateException("Frozen relation catalogue is unavailable");
        var workspace = command.workspaceContext();
        var source = new com.taxonomy.catalog.snapshot.CatalogueSourceIdentity(workspace.repositoryId(),
                workspace.workspaceId(), workspace.currentBranch(), view.basedOnCommit());
        var roots = command.retainedAnalysis().getTree().stream().map(node -> node.getTaxonomyRoot() == null
                ? node.getCode() : node.getTaxonomyRoot()).collect(java.util.stream.Collectors.toSet());
        var frozen = catalogueSnapshots.captureRoots(source, roots);
        if (!com.taxonomy.analysis.recovery.AnalysisContinuationCatalogue.matches(command.retainedAnalysis().getTree(), frozen))
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT,
                    "The retained catalogue changed before relation execution");
        return catalogueSnapshots.bind(source, roots, frozen);
    }

    /**
     * Operation identity shared by every task: the durable run identity when a
     * progress run is active, the exact workspace authority and a requirement
     * reference instead of the requirement text.
     */
    private static AnalysisOperationContext operationContext(AnalyzeRequirementCommand command,
                                                             ViewContext viewContext) {
        String runId = AnalysisRunControl.currentOperationId();
        String operationId = runId != null ? runId : UUID.randomUUID().toString();
        return AnalysisOperationContexts.create(operationId, command, viewContext);
    }

    /** Executes relation work as the operation's {@link RelationAnalysisTask}. */
    private void runRelationTask(InProcessAnalysisOperation operation, AnalyzeRequirementCommand command,
                                 AnalysisResult result, boolean persistHypotheses) {
        List<TaxonomyShardRoot> targets = command.analysisScope().taxonomyRoots().stream()
                .map(TaxonomyShardRoot::of).toList();
        AnalysisStoppedException[] stopped = new AnalysisStoppedException[1];
        operation.runRelationTasks(targets, task -> {
            if (!task.envelope().requirement().matches(command.businessText())) {
                throw new IllegalStateException("Task requirement reference does not match the analysed requirement");
            }
            try {
                enrichWithRelationHypotheses(command, result, persistHypotheses && command.retainedAnalysis() == null);
            } catch (AnalysisStoppedException stop) {
                stopped[0] = stop;
                return operation.messages().completed(task, AnalysisTaskOutcome.STOPPED, 0, stop.reason().name());
            }
            var report = result.getRelationSearchReport();
            if (report != null) {
                int edges = report.result() == null ? 0 : report.result().edges().size();
                return operation.messages().completed(task, report.isSearchExhausted()
                        ? AnalysisTaskOutcome.COMPLETED : AnalysisTaskOutcome.PARTIAL, edges, null);
            }
            int relations = result.getProvisionalRelations() == null ? 0 : result.getProvisionalRelations().size();
            return operation.messages().completed(task, AnalysisTaskOutcome.COMPLETED, relations, null);
        });
        if (stopped[0] != null) throw stopped[0];
    }

    private static boolean isCooperativeStop(String message) {
        return message.startsWith("AWAITING_DECISION:") || message.startsWith("MEMORY_PRESSURE:") || message.startsWith("CANCELLED:")
                || message.startsWith("TIME_LIMIT:") || message.startsWith("CALL_BUDGET:");
    }

    private void applyProviderOverride(String provider) {
        if (provider == null || provider.isBlank()
                || "MOCK".equalsIgnoreCase(provider)) {
            return;
        }
        try {
            llmService.setRequestProviderId(new ProviderId(provider));
        } catch (IllegalArgumentException e) {
            throw new UnknownAnalysisProviderException(provider);
        }
    }

    private void enrichWithRelationHypotheses(AnalyzeRequirementCommand command,
                                               AnalysisResult result,
                                               boolean persistHypotheses) {
        if (result.getScores() == null) {
            return;
        }
        var cohort = command.candidateCohort();
        if (cohort != null || requirementRelationSearch != null && requirementRelationSearch.isEnabled()) {
            if (requirementRelationSearch == null) throw new IllegalStateException("Candidate assessment is unavailable");
            var report = cohort == null ? requirementRelationSearch.search(command.businessText(), result.getScores())
                    : requirementRelationSearch.searchCandidates(command.businessText(), cohort,
                            command.modelBinding().rootCodes().stream().filter(command.analysisScope()::selects)
                                    .collect(java.util.stream.Collectors.toUnmodifiableSet()),
                            command.analysisScope().includesRelations());
            result.setRelationSearchReport(report);
            // Scope, conditions and choices must not leak into globally accepted catalogue edges.
            // The existing analysis snapshot persists the typed report; adoption is a separate action.
            result.setProvisionalRelations(java.util.List.of());
            if (!report.isSearchExhausted()) {
                if (!"ERROR".equals(result.getStatus())) result.setStatus("PARTIAL");
                String summary = relationDiagnostic(report, command.analysisLanguage());
                if (result.getErrorMessage() == null) {
                    String primary = AnalysisStoppedException.primaryRelationDiagnostic(report.stopReason(), summary);
                    if (noRelationWork(report) && report.warnings().stream().allMatch(w -> w.startsWith("ROOT_SOURCE_UNRESOLVED"))) {
                        var question = AnalysisClarification.from(result).stream()
                                .filter(q -> "ROOT".equals(q.kind()) || "REQUIREMENT_CONTRIBUTION".equals(q.kind())).findFirst();
                        if (question.isPresent()) {
                            var open = question.get();
                            primary = command.analysisLanguage() == AnalysisLanguage.GERMAN
                                    ? "Für " + open.nodes().getFirst() + " ist eine fachliche Rückfrage offen: " + open.wording()
                                    : "The assessment of " + open.nodes().getFirst() + " needs clarification: " + open.wording();
                        }
                    }
                    result.setErrorMessage(primary);
                }
                var warnings = new java.util.ArrayList<>(result.getWarnings());
                warnings.add(summary);
                report.warnings().stream().limit(8).forEach(warnings::add);
                report.result().unfinished().stream().filter(u -> !u.question().isBlank()).limit(8)
                        .map(u -> u.sourceId() + ": " + u.question()).forEach(warnings::add);
                result.setWarnings(warnings);
            }
            return;
        }
        result.setProvisionalRelations(analysisRelationGenerator.generate(result.getScores()));
        if (persistHypotheses && !result.getProvisionalRelations().isEmpty()) {
            hypothesisService.persistFromAnalysis(
                    result.getProvisionalRelations(),
                    null,
                    command.workspaceContext());
        }
    }

    private static boolean noRelationWork(RelationSearchReport report) {
        var progress = report.progress();
        return report.totalCalls() == 0 && report.result().unfinished().isEmpty() && report.stopReason().isBlank()
                && (progress == null || progress.totalSearches() == 0 && progress.totalSources() == progress.assessedSources());
    }

    private static String relationDiagnostic(RelationSearchReport report, AnalysisLanguage language) {
        if (noRelationWork(report)) {
            boolean needsSource = report.warnings().stream().anyMatch(w -> w.startsWith("ROOT_SOURCE_UNRESOLVED"));
            if (language == AnalysisLanguage.GERMAN) {
                return needsSource ? "RELATION_SEARCH_PARTIAL: Für die Beziehungsprüfung fehlt ein konkreter Beitrag unterhalb der Katalogwurzel."
                        : "RELATION_SEARCH_PARTIAL: Die Suche ist unvollständig. Es wurde keine Beziehung geprüft.";
            }
            return needsSource ? "RELATION_SEARCH_PARTIAL: Relationship checks need a concrete contribution below the catalogue root."
                    : "RELATION_SEARCH_PARTIAL: The search is incomplete. No relationship was evaluated.";
        }
        return "RELATION_SEARCH_PARTIAL: " + report.totalCalls() + "/" + report.maxCalls()
                + " evaluation attempts; " + report.result().unfinished().size() + " unfinished search batches."
                + (report.progress() == null ? "" : " "
                        + (report.progress().totalSources() - report.progress().assessedSources()) + " unassessed sources; "
                        + report.progress().pendingSearches() + " pending and "
                        + report.progress().unresolvedSearches() + " unresolved source/target searches.")
                + (report.stopReason().isEmpty() ? "" : " " + report.stopReason());
    }

    private void enrichWithArchitectureView(AnalyzeRequirementCommand command, AnalysisResult result) {
        if (!command.includeArchitectureView() || result.getScores() == null) {
            return;
        }
        int maxNodes = command.maxArchitectureNodes();
        RequirementArchitectureView archView = null;
        try {
            if (result.getRelationSearchReport() != null) {
                archView = PartialArchitectureProjection.project(result, command,
                        navigationContext -> architectureViewService.buildFromEvidence(result.getScores(),
                                result.getScoreDetails(), maxNodes, result.getRelationSearchReport(), navigationContext,
                                command.businessText()));
            } else {
                if ("SUCCESS".equals(result.getStatus()) && command.analysisScope().includesRelations()
                        && (requirementRelationSearch == null || !requirementRelationSearch.isEnabled())) {
                    // Preserve only the explicitly configured legacy path, never an error fallback.
                    archView = architectureViewService.build(PartialArchitectureProjection.directArchitectureScores(result), command.businessText(),
                            maxNodes, result.getProvisionalRelations());
                }
                var existing = archView;
                archView = PartialArchitectureProjection.project(result, command, ignored -> existing);
            }
            DiagramViewMetadata meta = metadataPort.resolve();
            archView.setViewTitle(meta.viewTitle()); archView.setViewDescription(meta.viewDescription());
            archView.setContainmentEnabled(meta.containmentEnabled()); archView.setActiveRules(meta.activeRules());
        } catch (RuntimeException renderingFailure) {
            com.taxonomy.analysis.service.AnalysisExecutionFailures.rethrow(renderingFailure);
            log.warn("Architecture view projection could not complete for analysis {}", result.getAnalysisOperationId(), renderingFailure);
            if (!"ERROR".equals(result.getStatus()) && !"CANCELLED".equals(result.getStatus())) result.setStatus("PARTIAL");
            var warnings = new java.util.ArrayList<>(result.getWarnings() == null ? java.util.List.<String>of() : result.getWarnings());
            String warning = "ARCHITECTURE_VIEW_INCOMPLETE: using retained assessments; " + renderingFailure.getClass().getSimpleName();
            warnings.add(warning); result.setWarnings(warnings);
            if (result.getErrorMessage() == null) result.setErrorMessage(warning);
            // Keep a successfully projected evidence view if only presentation metadata failed.
            archView = PartialArchitectureProjection.complete(result, archView, maxNodes);
        }
        if (command.businessText() != null) archView.setOriginalRequirementText(command.businessText());
        archView.setAnalysisStatus(result.getStatus());
        result.setArchitectureView(archView);
    }

    private ViewContext resolveViewContext(AnalyzeRequirementCommand command) {
        String effectiveUsername = command.workspaceContext().username();
        String branch = command.workspaceContext().currentBranch();
        var view = repositoryStateService.getViewContext(effectiveUsername, branch, command.workspaceContext());
        return AnalysisOperationContexts.selectedView(command, view);
    }
}
