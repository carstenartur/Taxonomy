package com.taxonomy.analysis.relations;

import com.taxonomy.dto.CandidateRetrievalPlan;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.taxonomy.dsl.model.CatalogueDefinition;
import com.taxonomy.dto.PreparedRelationGraph.Focus;
import com.taxonomy.dto.CandidateCohort.RejectedRelation;
import com.taxonomy.dto.RelationSearchReport;
import com.taxonomy.analysis.assessment.ChildAssessmentContract;
import com.taxonomy.analysis.recovery.AnalysisCheckpointSession;
import com.taxonomy.analysis.recovery.RelationCallDispatch;
import com.taxonomy.analysis.service.AnalysisStoppedException;
import com.taxonomy.dto.RelationSearchProgress.Step;
import com.taxonomy.model.RelationType;
import com.taxonomy.relations.service.RelationCompatibilityMatrix;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.function.Function;
import static com.taxonomy.dto.RelationSearchModel.*;

/** One bounded analysis session; no writes, catalogue entities or cross-user caches. */
public final class RequirementRelationSearch {
    public static final String CANDIDATE_REVIEW_POLICY = com.taxonomy.dto.CandidateCohort.REVIEW_POLICY;
    public static final String PASSAGE_SCHEDULE = "unique-source-passages-v1";
    public interface InputCatalogue extends Catalogue {
        Node find(String id);
        List<Node> roots();
        /** Parents observed while loading this search's nodes, from the same catalogue authority. */
        default Set<String> knownParents() { return Set.of(); }
    }
    public enum BatchSchedule { FAIR_COHORTS_ORDERED_DESCENT, FAIR_INTENTS_ORDERED_DESCENT_V1 }

    /** Frozen execution envelope; later preference commits cannot change admitted work. */
    public record BudgetPolicy(int callsPerSlice, int maxTotalCalls, int callsBeforeExecution,
            boolean automatic, int sourcesPerSlice, int workItemsPerSlice, int sourceCohortSize,
            @JsonInclude(JsonInclude.Include.NON_NULL) BatchSchedule batchSchedule) {
        public BudgetPolicy(int callsPerSlice, int maxTotalCalls, int callsBeforeExecution, boolean automatic,
                            int sourcesPerSlice, int workItemsPerSlice, int sourceCohortSize) {
            this(callsPerSlice, maxTotalCalls, callsBeforeExecution, automatic, sourcesPerSlice, workItemsPerSlice,
                    sourceCohortSize, BatchSchedule.FAIR_COHORTS_ORDERED_DESCENT);
        }
        public BudgetPolicy {
            new com.taxonomy.dto.RelationSearchBudget(callsPerSlice, maxTotalCalls, 0, callsBeforeExecution,
                    automatic, 0, sourcesPerSlice, workItemsPerSlice, sourceCohortSize);
        }
        com.taxonomy.dto.RelationSearchBudget usage(int calls, int sources, int work) {
            int sections = calls == 0 ? 0 : Math.max(1, (calls + Math.max(1, callsPerSlice) - 1) / Math.max(1, callsPerSlice));
            sections = Math.max(sections, (sources + sourcesPerSlice - 1) / sourcesPerSlice);
            sections = Math.max(sections, (work + workItemsPerSlice - 1) / workItemsPerSlice);
            return new com.taxonomy.dto.RelationSearchBudget(callsPerSlice, maxTotalCalls, calls,
                    callsBeforeExecution + calls, automatic, sections, sourcesPerSlice, workItemsPerSlice, sourceCohortSize);
        }
    }
    public record Options(Limits limits, int maxSources, int maxPromptCharacters, BudgetPolicy budget,
            @JsonInclude(JsonInclude.Include.NON_NULL) BatchSchedule standaloneBatchSchedule,
            @JsonInclude(JsonInclude.Include.NON_NULL) RelationSearchProtocol.Templates templates,
            @JsonInclude(JsonInclude.Include.NON_NULL) Boolean candidateReview,
            @JsonInclude(JsonInclude.Include.NON_NULL) Focus preparedFocus,
            @JsonInclude(JsonInclude.Include.NON_EMPTY) Set<RejectedRelation> rejectedRelations,
            @JsonInclude(JsonInclude.Include.NON_NULL) Set<CatalogueDefinition.Direction> admittedDirections,
            @JsonInclude(JsonInclude.Include.NON_NULL) String passageSchedule,
            @JsonInclude(JsonInclude.Include.NON_NULL) CandidateRetrievalPlan dutyReview) {
        public Options(Limits limits, int maxSources, int maxPromptCharacters, BudgetPolicy budget,
                       BatchSchedule standaloneBatchSchedule, RelationSearchProtocol.Templates templates, Boolean candidateReview,
                       Focus preparedFocus, Set<RejectedRelation> rejectedRelations, Set<CatalogueDefinition.Direction> admittedDirections,
                       String passageSchedule) {
            this(limits, maxSources, maxPromptCharacters, budget, standaloneBatchSchedule, templates,
                    candidateReview, preparedFocus, rejectedRelations, admittedDirections, passageSchedule, null);
        }
        public Options(Limits limits, int maxSources, int maxPromptCharacters, BudgetPolicy budget,
                       BatchSchedule standaloneBatchSchedule, RelationSearchProtocol.Templates templates, Boolean candidateReview,
                       Focus preparedFocus, Set<RejectedRelation> rejectedRelations, Set<CatalogueDefinition.Direction> admittedDirections) {
            this(limits, maxSources, maxPromptCharacters, budget, standaloneBatchSchedule, templates,
                    candidateReview, preparedFocus, rejectedRelations, admittedDirections, null);
        }
        public Options(Limits limits, int maxSources, int maxPromptCharacters, BudgetPolicy budget,
                       BatchSchedule standaloneBatchSchedule, RelationSearchProtocol.Templates templates, Boolean candidateReview) {
            this(limits, maxSources, maxPromptCharacters, budget, standaloneBatchSchedule, templates, candidateReview, null, Set.of(), null);
        }
        public Options withFocus(Focus focus) {
            return withCandidateRelations(focus, rejectedRelations);
        }
        public Options withCandidateRelations(Focus focus, Set<RejectedRelation> rejected) {
            return new Options(limits, maxSources, maxPromptCharacters, budget, standaloneBatchSchedule, templates, true, focus, rejected, admittedDirections, passageSchedule, dutyReview);
        }
        public Options withSourcePassages() {
            return new Options(limits, maxSources, maxPromptCharacters, budget, standaloneBatchSchedule, templates,
                    true, preparedFocus, rejectedRelations, admittedDirections, PASSAGE_SCHEDULE);
        }
        public Options withSourceRetrieval(CandidateRetrievalPlan plan) {
            if (plan == null) return this;
            return new Options(limits, maxSources, maxPromptCharacters, budget, standaloneBatchSchedule, templates,
                    true, preparedFocus, rejectedRelations, admittedDirections, PASSAGE_SCHEDULE,
                    plan.reviewsDuties() ? plan : null);
        }
        boolean reviewsBranches() { return templates != null && templates.usesBranchReview(); }
        boolean protectsBranchReview() { return templates != null && templates.protectsBranchReview(); }
        boolean completesPreparedRoutes() { return dutyReview != null && dutyReview.completesPreparedRoutes(); }
        Options withAdmittedDirections(Set<CatalogueDefinition.Direction> directions) {
            return new Options(limits, maxSources, maxPromptCharacters, budget, standaloneBatchSchedule, templates,
                    candidateReview, preparedFocus, rejectedRelations, directions, passageSchedule, dutyReview);
        }
        public Options(Limits limits, int maxSources, int maxPromptCharacters, BudgetPolicy budget,
                       BatchSchedule standaloneBatchSchedule, RelationSearchProtocol.Templates templates) {
            this(limits, maxSources, maxPromptCharacters, budget, standaloneBatchSchedule, templates, null);
        }
        public Options(Limits limits, int maxSources, int maxPromptCharacters, BudgetPolicy budget,
                       BatchSchedule standaloneBatchSchedule) {
            this(limits, maxSources, maxPromptCharacters, budget, standaloneBatchSchedule, null);
        }
        public Options(Limits limits, int maxSources, int maxPromptCharacters, BudgetPolicy budget) {
            this(limits, maxSources, maxPromptCharacters, budget, budget == null ? BatchSchedule.FAIR_COHORTS_ORDERED_DESCENT : null);
        }
        public Options(Limits limits, int maxSources) { this(limits, maxSources, 16_000); }
        public Options(Limits limits, int maxSources, int maxPromptCharacters) { this(limits, maxSources, maxPromptCharacters, null); }
        public Options {
            Objects.requireNonNull(limits);
            rejectedRelations = RejectedRelation.ordered(rejectedRelations);
            if (admittedDirections != null) admittedDirections = Collections.unmodifiableSet(new LinkedHashSet<>(admittedDirections));
            if ((preparedFocus != null || !rejectedRelations.isEmpty() || admittedDirections != null) && !Boolean.TRUE.equals(candidateReview)) throw new IllegalArgumentException("Prepared hints require candidate review");
            if (passageSchedule != null && (!PASSAGE_SCHEDULE.equals(passageSchedule) || !Boolean.TRUE.equals(candidateReview)))
                throw new IllegalArgumentException("Invalid frozen source passage schedule");
            if (dutyReview != null && (passageSchedule == null || !dutyReview.reviewsDuties()))
                throw new IllegalArgumentException("Invalid frozen duty review");
            if (budget != null && standaloneBatchSchedule != null) throw new IllegalArgumentException("Duplicate frozen batch schedule");
            if (maxSources < 1 || maxSources > 256) throw new IllegalArgumentException("maxSources must be 1..256");
            if (maxPromptCharacters == 0) maxPromptCharacters = 16_000; // Historical frozen plans.
            if (maxPromptCharacters < 1 || maxPromptCharacters > 120_000) throw new IllegalArgumentException("Invalid relation prompt budget");
        }
        // Missing markers deserialize to the order used when historical grants were issued.
        private BatchSchedule batchSchedule() {
            return budget == null ? standaloneBatchSchedule : budget.batchSchedule();
        }
        private boolean hasOrderedBatches() { return batchSchedule() != null; }
        private boolean hasFairIntents() { return passageSchedule != null || batchSchedule() == BatchSchedule.FAIR_INTENTS_ORDERED_DESCENT_V1; }
    }
    private record CandidateSelection(List<String> codes, Set<String> roots, boolean searchTargets, Set<String> retainedSourceCodes) {
        private CandidateSelection {
            codes = ChildAssessmentContract.validateCandidates(codes);
            roots = Set.copyOf(roots);
            retainedSourceCodes = Set.copyOf(retainedSourceCodes);
            if (!codes.containsAll(retainedSourceCodes)) throw new IllegalArgumentException("Foreign retained source decision");
        }
    }

    static boolean reviewsCandidates(Options options) { return Boolean.TRUE.equals(options.candidateReview()); }

    private static Options candidateOptions(Options options) {
        return options.withFocus(options.preparedFocus());
    }

    private final InputCatalogue catalogue;
    private final RelationCompatibilityMatrix rules;
    private final Function<String, String> completion;
    private final String provider;
    private final Runnable checkpoint;

    public RequirementRelationSearch(InputCatalogue catalogue, RelationCompatibilityMatrix rules,
                                     Function<String, String> complete, Runnable checkpoint) {
        this(catalogue, rules, complete, checkpoint, "unspecified");
    }
    public RequirementRelationSearch(InputCatalogue catalogue, RelationCompatibilityMatrix rules,
                                     Function<String, String> complete, Runnable checkpoint, String provider) {
        this(catalogue, rules, complete, checkpoint, provider, false);
    }
    RequirementRelationSearch(InputCatalogue catalogue, RelationCompatibilityMatrix rules,
            Function<String, String> complete, Runnable checkpoint, String provider, boolean tracksTransport) {
        this.catalogue = Objects.requireNonNull(catalogue);
        this.rules = new RelationCompatibilityMatrix(Objects.requireNonNull(rules).definition());
        Objects.requireNonNull(complete);
        this.completion = prompt -> {
            if (tracksTransport) RelationCallDispatch.trackingGateway();
            else RelationCallDispatch.start();
            return complete.apply(prompt);
        };
        this.provider = Objects.requireNonNull(provider);
        this.checkpoint = Objects.requireNonNull(checkpoint);
    }

    /** No remote assessment is possible with an embedding-only provider. */
    public static RelationSearchReport unassessed(String original, int maxCalls, String reason) {
        if (original == null || original.isBlank()) throw new IllegalArgumentException("Missing original requirement");
        return new RelationSearchReport(1, sha256(original),
                "relation-downwalk-v1/root-compatibility-profile/contribution-round-robin",
                List.of(), new Result(List.of(), List.of(), List.of(), 0, 0, 0),
                0, maxCalls, 0, List.of(reason), reason);
    }

    public RelationSearchReport search(String original, Map<String, ? extends Number> inputScores, Options options) {
        return search(original, inputScores, options, new Budget(options), null);
    }

    /**
     * Advance source sections inside the same execution and journal. Accepted
     * answers, open questions, cancellation and cumulative admission remain owned
     * by the original durable session when one is active.
     */
    public RelationSearchReport searchWithSourceContinuation(String original,
            Map<String, ? extends Number> inputScores, Options options) {
        return searchWithSourceContinuation(original, inputScores, options, 0, null);
    }

    public RelationSearchReport searchCandidates(String original, List<String> codes, Set<String> roots,
            Options options, boolean searchTargets, Set<String> retainedSourceCodes) {
        var selected = new CandidateSelection(codes, roots, searchTargets, retainedSourceCodes);
        var admitted = candidateOptions(options);
        return admitted.budget() != null && admitted.budget().automatic()
                ? searchWithSourceContinuation(original, Map.of(), admitted, 0, selected)
                : search(original, Map.of(), admitted, new Budget(admitted), selected);
    }

    private RelationSearchReport searchWithSourceContinuation(String original,
            Map<String, ? extends Number> inputScores, Options options, int callsAlreadySpent, CandidateSelection selected) {
        Objects.requireNonNull(inputScores); Objects.requireNonNull(options);
        long started = System.nanoTime();
        var budget = new Budget(options);
        budget.calls = callsAlreadySpent;
        var journal = AnalysisCheckpointSession.active() ? null : new LocalRelationJournal();
        var previous = new RelationSearchReport[] { AnalysisCheckpointSession.previousRelations() };
        RelationSearchReport report;
        int assessed = 0;
        // A source-call boundary can precede the node-count boundary. Progress,
        // the shared total budget and this finite source count bound continuation.
        int maxCohorts = Math.max(1, selected == null ? inputScores.size() : selected.codes().size());
        try (var session = journal == null ? null : new AnalysisCheckpointSession(journal);
             var section = AnalysisCheckpointSession.withPreviousRelations(() -> previous[0])) {
            report = search(original, inputScores, options, budget, selected);
            for (int cohort = 1; cohort < maxCohorts; cohort++) {
                int nowAssessed = report.progress() == null ? 0 : report.progress().assessedSources();
                if (!budget.sourceLimitReached || !report.stopReason().isEmpty()
                        || budget.calls >= options.limits().maxCalls() || nowAssessed <= assessed) break;
                // Replaying accepted/clarification/failed answers preserves their
                // meaning. Only the newly admitted sources consume this cohort.
                previous[0] = report;
                assessed = nowAssessed;
                budget.nextSourceCohort();
                report = search(original, inputScores, options, budget, selected);
            }
        }
        return new RelationSearchReport(report.schemaVersion(), report.originalSha256(), report.policy(),
                report.sources(), report.result(), report.totalCalls(), report.maxCalls(),
                (System.nanoTime() - started) / 1_000_000, report.warnings(), report.stopReason(),
                report.progress(), report.tasks(), report.budget());
    }

    private RelationSearchReport search(String original, Map<String, ? extends Number> inputScores,
                                         Options options, Budget budget, CandidateSelection selected) {
        if (original == null || original.isBlank()) throw new IllegalArgumentException("Missing original requirement");
        Objects.requireNonNull(inputScores); Objects.requireNonNull(options);
        Map<String, Double> scores = com.taxonomy.dto.AnalysisPercentages.copy(inputScores);
        long start = System.nanoTime();
        var previous = AnalysisCheckpointSession.previousRelations();
        if (previous != null && !previous.originalSha256().equals(sha256(original)))
            throw new IllegalArgumentException("Saved relation evidence belongs to another requirement");
        RelationWorkPlan plan = null;
        List<Node> nodes = List.of();
        List<SourceAssessment> sources = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        Result result = new Result(List.of(), List.of(), List.of(), 0, 0, 0);
        String stop = "";
        try {
            checkpoint.run();
            // Catalogue validity is a precondition for extraction, not a late
            // engine concern after the caller has already paid for model calls.
            List<Node> roots = targetRoots(selected);
            nodes = selected == null ? sourceNodes(scores, warnings) : candidateNodes(selected, warnings);
            var routes = new RelationTargetRoutes(nodes, roots, rules, selected != null, options.preparedFocus(), options.rejectedRelations(), options.admittedDirections(), options.completesPreparedRoutes());
            budget.targetRoutes(routes.available());
            budget.reviewedCandidates = selected == null ? List.of() : sources;
            plan = new RelationWorkPlan(nodes, routes, options.limits().maxCalls(), true,
                    selected == null ? null : reportPolicy(options));
            plan.restore(previous);
            if (options.budget() != null) plan.budget(() -> options.budget().usage(budget.calls, budget.totalSources.size(), budget.newWork));
            budget.plan = plan;
            plan.calls(budget.calls);
            var protocol = new RelationSearchProtocol(budget::complete, provider, (step, ids) -> {},
                    options.maxPromptCharacters(), options.templates(), options.preparedFocus());
            protocol.useDutyReview(options.dutyReview());
            protocol.useCandidateReview(selected != null);
            protocol.offerFlowPeers(nodes, routes, catalogue.knownParents());
            assessSources(original, nodes, options, protocol, plan, sources, warnings, selected);
            var gaps = new FunctionalGapSearch(original, sources, protocol, budget::reserveGapSearch);
            if (options.templates() != null && options.templates().searchesGaps()
                    && previous != null && previous.policy().equals(reportPolicy(options)) && (selected == null || selected.searchTargets())) {
                FunctionalGapSearch.retain(original, sources, previous, protocol);
                for (var edge : previous.result().edges()) {
                    if (!FunctionalHandoffPlanner.eligiblePredecessor(edge, true) || protocol.gapPeer(edge.contribution()) == null) continue;
                    int reserve = options.protectsBranchReview() ? gaps.initialReviewAllowance(edge.contribution(), previous) : 0;
                    if (!tryGap(gaps, edge.contribution(), Step.NAVIGATE, reserve, warnings).isEmpty()) break;
                }
            }
            List<Intent> intents = selected != null && !selected.searchTargets() ? List.of()
                    : intents(sources, nodes, routes, warnings, selected != null, options, original);
            intents = unfinishedIntents(intents, previous, sources, plan, options, budget.sourceCalls, selected != null);
            Limits l = options.limits();
            plan.expect(intents);
            var engine = new RelationSearchEngine(node -> {
                List<Node> children = selected == null ? catalogue.children(node) : List.of();
                if (children.stream().anyMatch(child -> !child.root().equals(node.root()))) {
                    throw new IllegalStateException("CATALOGUE_ROOT_MISMATCH: child belongs to another taxonomy");
                }
                return children;
            }, protocol::evaluateRecovering, checkpoint, plan, true, options.maxPromptCharacters(), protocol::decisionRequestCharacters,
                    selected == null ? protocol.wrapperEvaluator(budget::canStartTarget) : null, options.dutyReview(), options.preparedFocus());
            var workPlan = plan;
            result = engine.search(original, intents, l, options.hasOrderedBatches(), options.hasFairIntents(), options.reviewsBranches(), options.protectsBranchReview(), (edge, reserve) -> {
                if (options.templates() == null || !options.templates().searchesGaps()) return List.of();
                var proposals = tryGap(gaps, edge.contribution(), Step.NAVIGATE, reserve, warnings);
                workPlan.expect(proposals);
                return proposals;
            });
        } catch (RelationSearchEngine.InterruptedSearchException interrupted) {
            result = interrupted.partialResult();
            stop = failureReason(interrupted.getCause());
            result = new Result(result.edges(), normalizeInterrupted(result.unfinished(), stop), result.trace(),
                    result.calls(), result.visitedBatches(), result.durationMillis());
        } catch (RuntimeException failure) {
            stop = failureReason(failure);
        }
        if (previous != null) {
            var retainedSources = new LinkedHashMap<String, SourceAssessment>();
            previous.sources().forEach(source -> retainedSources.put(source.node().id(), source));
            sources.forEach(source -> retainedSources.put(source.node().id(), source));
            sources = new ArrayList<>(retainedSources.values());
            var edges = new LinkedHashSet<>(previous.result().edges()); edges.addAll(result.edges());
            var trace = new LinkedHashSet<>(previous.result().trace()); trace.addAll(result.trace());
            var currentTasks = plan == null ? List.<com.taxonomy.dto.RelationSearchProgress.Task>of() : plan.tasks();
            Set<List<String>> completedTasks = new HashSet<>();
            Set<String> completedSources = new HashSet<>(), retainedLegacySources = new HashSet<>();
            currentTasks.forEach(t -> completedSources.add(t.sourceId()));
            currentTasks.forEach(t -> {
                if (t.state() == com.taxonomy.dto.RelationSearchProgress.State.COMPLETED)
                    completedTasks.add(List.of(t.sourceId(), t.targetRoot()));
                else completedSources.remove(t.sourceId());
            });
            result = new Result(List.copyOf(edges), retainedUnfinished(previous, result, completedTasks,
                    completedSources, retainedLegacySources), List.copyOf(trace), result.calls(), result.visitedBatches(), result.durationMillis());
            if (plan != null) plan.retainUnresolved(previous.tasks(), retainedLegacySources);
        }
        sortSourcesByRank(sources, nodes);
        if (plan != null) plan.finish(warnings.isEmpty() && stop.isEmpty() && result.searchExhausted());
        var progress = plan == null ? null : plan.snapshot();
        var tasks = plan == null ? List.<com.taxonomy.dto.RelationSearchProgress.Task>of() : plan.tasks();
        if (progress == null && previous != null && previous.progress() != null) {
            var p = previous.progress(); tasks = previous.tasks();
            progress = new com.taxonomy.dto.RelationSearchProgress(p.totalSources(), p.assessedSources(), p.totalSearches(),
                    p.completedSearches(), p.unresolvedSearches(), p.pendingSearches(), budget.calls,
                    options.limits().maxCalls(), p.verifiedRelations(), Step.PAUSED, null, p.taxonomies(), p.sourceTaxonomies());
        }
        var report = new RelationSearchReport(2, sha256(original), reportPolicy(options),
                sources, result, budget.calls, options.limits().maxCalls(),
                (System.nanoTime() - start) / 1_000_000, warnings, stop,
                progress, tasks);
        return options.budget() == null ? report : report.withBudget(options.budget().usage(budget.calls, budget.totalSources.size(), budget.newWork));
    }

    static List<Unfinished> retainedUnfinished(RelationSearchReport previous, Result current, Set<List<String>> completedTasks,
            Set<String> completedSources, Set<String> retainedLegacySources) {
        Set<List<String>> unassessedTargets = new HashSet<>(), revisited = new HashSet<>();
        current.unfinished().stream().filter(q -> q.contributionKey() != null
                && (q.question().startsWith("TECHNICAL_ASSESSMENT_FAILURE:") || q.question().equals("RELATION_LEFT_OPEN")))
                .forEach(q -> q.targets().forEach(target -> unassessedTargets.add(List.of(q.contributionKey(), target))));
        current.trace().stream().filter(t -> t.contributionKey() != null && t.outcome() != Outcome.MATCH
                && !(t.outcome() == Outcome.UNRESOLVED && unassessedTargets.contains(List.of(t.contributionKey(), t.targetId()))))
                .forEach(t -> revisited.add(List.of(t.contributionKey(), t.targetId())));
        var retained = new LinkedHashSet<Unfinished>();
        for (Unfinished question : previous.result().unfinished()) {
            if (completedSources.contains(question.sourceId()) || question.targetRoot() != null
                    && completedTasks.contains(List.of(question.sourceId(), question.targetRoot()))) continue;
            List<String> targets = question.targets().stream().filter(target -> question.contributionKey() == null
                    || !revisited.contains(List.of(question.contributionKey(), target))).toList();
            if (!targets.isEmpty()) {
                retained.add(new Unfinished(question.sourceId(), question.type(), question.direction(), targets,
                        question.reason(), question.question(), question.contributionKey(), question.targetRoot(), question.questionOwner()));
                if (question.targetRoot() == null) retainedLegacySources.add(question.sourceId());
            }
        }
        for (var pending : current.unfinished()) {
            // At the final limit an identical batch carries a stronger stop reason.
            // Replace only the exact empty per-slice marker, never a clarification or failure.
            if ("TOTAL_CALL_BUDGET".equals(pending.reason()) && "".equals(pending.question())
                    && pending.questionOwner() == null && pending.contributionKey() != null && pending.targetRoot() != null) {
                retained.remove(new Unfinished(pending.sourceId(), pending.type(), pending.direction(), pending.targets(),
                        "CALL_BUDGET", "", pending.contributionKey(), pending.targetRoot()));
            }
            retained.add(pending);
        }
        return List.copyOf(retained);
    }

    static List<Unfinished> normalizeInterrupted(List<Unfinished> unfinished, String stopReason) {
        if (!AnalysisStoppedException.Reason.CALL_BUDGET.matches(stopReason)) return unfinished;
        return unfinished.stream().map(question -> "INTERRUPTED".equals(question.reason())
                && question.question().isEmpty() && question.questionOwner() == null
                && question.contributionKey() != null && question.targetRoot() != null
                ? new Unfinished(question.sourceId(), question.type(), question.direction(), question.targets(),
                        "CALL_BUDGET", "", question.contributionKey(), question.targetRoot())
                : question).toList();
    }

    /**
     * Extract source contributions once, from an immutable, complete source cohort.
     * The caller persists this scalar plan before dispatching target work. The
     * supplied catalogue must be bound to that cohort's exact frozen authority.
     * A missing root result must remain a prerequisite, not a synthetic zero score.
     */
    public RelationSearchDistribution.Plan prepare(String preparationId, String original,
            Map<String, ? extends Number> inputScores, List<String> sourceResultIds, Options options, boolean includeRelations) {
        Objects.requireNonNull(options);
        // The uncommon source-overflow path continues in this preparation worker.
        // It must reuse source answers even when the caller has no durable journal.
        var journal = AnalysisCheckpointSession.active() || options.budget() == null ? null : new LocalRelationJournal();
        try (var scope = journal == null ? null : new AnalysisCheckpointSession(journal)) {
            return prepareInternal(preparationId, original, inputScores, sourceResultIds, options, includeRelations, null);
        }
    }

    public RelationSearchDistribution.Plan prepareCandidates(String preparationId, String original,
            List<String> codes, Set<String> roots, List<String> sourceResultIds, Options options, boolean searchTargets,
            Set<String> retainedSourceCodes) {
        var selected = new CandidateSelection(codes, roots, searchTargets, retainedSourceCodes);
        var journal = AnalysisCheckpointSession.active() || options.budget() == null ? null : new LocalRelationJournal();
        try (var scope = journal == null ? null : new AnalysisCheckpointSession(journal)) {
            return prepareInternal(preparationId, original, Map.of(), sourceResultIds, candidateOptions(options), true, selected);
        }
    }

    private RelationSearchDistribution.Plan prepareInternal(String preparationId, String original,
            Map<String, ? extends Number> inputScores, List<String> sourceResultIds, Options options, boolean includeRelations,
            CandidateSelection selected) {
        if (original == null || original.isBlank()) throw new IllegalArgumentException("Missing original requirement");
        Objects.requireNonNull(inputScores); Objects.requireNonNull(options);
        Map<String, Double> scores = com.taxonomy.dto.AnalysisPercentages.copy(inputScores); Objects.requireNonNull(sourceResultIds);
        long started = System.nanoTime();
        List<Node> nodes = List.of(), roots = List.of();
        List<SourceAssessment> sources = new ArrayList<>();
        List<RelationSearchDistribution.Item> items = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        String stop = "";
        int[] charged = {0, 0}; // Immutable operation charges: calls, source nodes, including durable replay.
        Options frozenOptions = options;
        if (includeRelations) try {
            checkpoint.run();
            roots = targetRoots(selected);
            nodes = selected == null ? sourceNodes(scores, warnings) : candidateNodes(selected, warnings);
            var routes = new RelationTargetRoutes(nodes, roots, rules, selected != null, options.preparedFocus(), options.rejectedRelations(), options.admittedDirections(), options.completesPreparedRoutes());
            if (selected != null && com.taxonomy.relations.service.AdmittedRelationRules.restrictsArchitecture())
                frozenOptions = options.withAdmittedDirections(routes.canonicalDirections(nodes));
            int[] sourceAllowance = { routes.available()
                    ? sourceCallAllowance(options.limits().maxCalls()) : options.limits().maxCalls() };
            var progress = new RelationWorkPlan(nodes, routes, options.limits().maxCalls(), true,
                    selected == null ? null : reportPolicy(options));
            if (options.budget() != null) progress.budget(() -> options.budget().usage(charged[0], charged[1], 0));
            Set<String> admittedSources = new HashSet<>();
            var protocol = new RelationSearchProtocol((step, ids, prompt) -> {
                beforeNewCall(options);
                return completion.apply(prompt);
            }, provider, (step, ids) -> {
                if (charged[0] >= options.limits().maxCalls())
                    throw new AnalysisCheckpointSession.DeferredException(callBudgetReason(options));
                if (charged[0] >= sourceAllowance[0] && options.budget() != null && options.budget().automatic()
                        && sources.stream().allMatch(source -> source.contributions().isEmpty()))
                    sourceAllowance[0] += sourceCallAllowance(options.limits().maxCalls() - charged[0]);
                if (charged[0] >= sourceAllowance[0] && selected != null && step == Step.SOURCES
                        && allOfferedCandidatesRejected(sources, admittedSources))
                    sourceAllowance[0]++;
                if (charged[0] >= sourceAllowance[0])
                    throw new AnalysisCheckpointSession.DeferredException("SOURCE_LIMIT");
                long additional = ids.stream().filter(id -> !admittedSources.contains(id)).count();
                boolean nextCohort = admittedSources.size() + additional > options.maxSources();
                if (nextCohort && (options.budget() == null || !options.budget().automatic()
                        || ids.size() > options.budget().sourceCohortSize()))
                    throw new AnalysisCheckpointSession.DeferredException("SOURCE_LIMIT");
                RelationCallDispatch.grant(() -> {
                    if (nextCohort) admittedSources.clear();
                    charged[0]++; admittedSources.addAll(ids);
                    charged[1] = Math.toIntExact(charged[1] + additional); progress.calls(charged[0]);
                });
            }, options.maxPromptCharacters(), options.templates(), options.preparedFocus());
            protocol.useDutyReview(options.dutyReview());
            protocol.offerFlowPeers(nodes, routes, catalogue.knownParents());
            assessSources(original, nodes, options, protocol, progress, sources, warnings, selected);
            // A distributed work list is immutable after admission. Prepare at most one reverse lead
            // within its source allowance, then dispatch it through the ordinary catalogue grants.
            if (options.templates() != null && options.templates().searchesGaps() && (selected == null || selected.searchTargets())) {
                var gaps = new FunctionalGapSearch(original, sources, protocol, reserve -> charged[0] < sourceAllowance[0]
                        && options.limits().maxCalls() - charged[0] >= 5 + reserve && options.limits().maxWorkItems() >= 4 + reserve);
                var earlier = AnalysisCheckpointSession.previousRelations();
                if (earlier != null && (!earlier.originalSha256().equals(sha256(original)) || !earlier.policy().equals(reportPolicy(options)))) earlier = null;
                var leads = new LinkedHashSet<Contribution>();
                if (earlier != null) {
                    FunctionalGapSearch.retain(original, sources, earlier, protocol);
                    for (var edge : earlier.result().edges()) if (FunctionalHandoffPlanner.eligiblePredecessor(edge, true))
                        leads.add(edge.contribution());
                }
                for (var source : sources) for (var part : source.contributions())
                    if (part.handoff() != null && part.handoff().position() == Handoff.Position.START) leads.add(part);
                for (var source : sources) for (var part : source.contributions())
                    if (part.handoff() != null && part.handoff().position() == Handoff.Position.END) leads.add(part);
                for (var lead : leads) {
                    if (protocol.gapPeer(lead) == null) continue;
                    int reserve = options.protectsBranchReview() ? gaps.initialReviewAllowance(lead, earlier) : 0;
                    if (!tryGap(gaps, lead, Step.SOURCES, reserve, warnings).isEmpty()) break;
                }
            }
            List<Intent> intents = selected != null && !selected.searchTargets() ? List.of()
                    : intents(sources, nodes, routes, warnings, selected != null, options, original);
            Map<String, Integer> bounds = new HashMap<>();
            int cap = Math.min(options.limits().maxCalls(), options.limits().maxWorkItems()) + 1;
            for (Intent intent : intents) {
                Node root = intent.roots().getFirst();
                String peer = FunctionalHandoffPlanner.directPeer(intent);
                int bound = peer != null ? 4 : selected == null
                        ? bounds.computeIfAbsent(root.root(), unused ->
                                queryBound(List.of(root), 0, Set.of(), options.limits(), cap, new HashMap<>()))
                        : Math.min(cap, 4 * intent.roots().size());
                Contribution contribution = intent.contribution();
                int sourceIndex = -1, contributionIndex = -1;
                for (int n = 0; n < sources.size(); n++) {
                    int at = sources.get(n).contributions().indexOf(contribution);
                    if (at >= 0) { sourceIndex = n; contributionIndex = at; break; }
                }
                items.add(new RelationSearchDistribution.Item(items.size(), sourceIndex, contributionIndex,
                        intent.type(), intent.direction(), com.taxonomy.analysis.dag.TaxonomyShardRoot.of(root.root()), bound, peer));
            }
        } catch (RuntimeException failure) { stop = failureReason(failure); }
        sortSourcesByRank(sources, nodes);
        boolean sourceOverflow = sources.size() < nodes.size() && warnings.stream().anyMatch(w -> w.startsWith("SOURCE_LIMIT"));
        var spec = rules.definition().spec();
        if (spec.equals(com.taxonomy.dsl.model.CatalogueDefinition.standard().spec())) spec = null;
        int planVersion = spec == null ? 1 : 2;
        if (includeRelations && options.budget() != null && stop.isEmpty()
                && (options.budget().automatic() && sourceOverflow || charged[0] == options.limits().maxCalls())) {
            // Reservation for target workers must not strand funded source work.
            // Continue under the same journal and full frozen catalogue, retaining
            // charges already admitted above. At zero remaining calls this only
            // reconstructs committed answers; every new request remains deferred.
            var report = searchWithSourceContinuation(original, scores, options, charged[0], selected);
            return new RelationSearchDistribution.Plan(planVersion, preparationId, sha256(original), sourceResultIds, frozenOptions,
                    nodes, roots, report.sources(), List.of(), charged[0], (System.nanoTime() - started) / 1_000_000,
                    report.warnings(), report.stopReason(), true, report, spec);
        }
        return new RelationSearchDistribution.Plan(planVersion, preparationId, sha256(original), sourceResultIds, frozenOptions,
                nodes, roots, sources, items, charged[0], (System.nanoTime() - started) / 1_000_000,
                warnings, stop, includeRelations, null, spec);
    }

    /**
     * Evaluate a persisted grant using only its frozen target shard. Source
     * catalogue reads and contribution extraction are deliberately absent here.
     * Admission through RelationSearchDistribution.ready is the coordinator's
     * durable responsibility; the worker enforces the admitted local allowance.
     */
    public RelationSearchDistribution.WorkResult evaluate(String original, RelationSearchDistribution.Plan plan,
                                                          RelationSearchDistribution.Work work) {
        Objects.requireNonNull(plan); Objects.requireNonNull(work);
        if (original == null || !sha256(original).equals(plan.originalSha256())
                || !work.preparationId().equals(plan.preparationId()) || work.ordinal() >= plan.items().size())
            throw new IllegalArgumentException("Foreign relation work or original requirement");
        var item = plan.items().get(work.ordinal());
        if (!work.targetRoot().equals(item.targetRoot()) || work.maxCalls() > item.maxQueries()
                || work.maxWorkItems() > item.maxQueries()
                || work.maxCalls() > plan.options().limits().maxCalls() - plan.sourceCalls()
                || work.maxWorkItems() > plan.options().limits().maxWorkItems())
            throw new IllegalArgumentException("Invalid relation work grant");
        Intent intent = RelationSearchDistribution.intent(plan, item);
        if (intent.contribution().handoff() != null && !intent.contribution().handoff().groundedIn(original))
            throw new IllegalArgumentException("Prepared functional handoff belongs to another source");
        Node target = plan.targetRoots().stream().filter(root -> root.root().equals(work.targetRoot().code()))
                .findFirst().orElseThrow(() -> new IllegalArgumentException("Missing prepared target root"));
        List<Node> offered = List.copyOf(catalogue.roots());
        ChildAssessmentContract.validateCandidates(offered.stream().map(Node::id).toList());
        if (offered.stream().noneMatch(target::equals))
            throw new IllegalArgumentException("Missing or different frozen relation target shard");
        if ((reviewsCandidates(plan.options()) || item.directPeer() != null) && intent.roots().stream()
                .anyMatch(candidate -> !candidate.equals(catalogue.find(candidate.id()))))
            throw new IllegalArgumentException("Missing or different frozen target candidate");
        int[] calls = {0};
        var progress = new RelationWorkPlan(List.of(intent.contribution().source()), List.of(target), plan.definition(), work.maxCalls());
        progress.assessed(plan.sources().get(item.sourceIndex()));
        progress.expect(List.of(intent));
        var protocol = new RelationSearchProtocol((step, ids, prompt) -> {
            if (step == Step.SOURCES) throw new IllegalStateException("Prepared source extraction cannot repeat");
            beforeNewCall(plan.options());
            return completion.apply(prompt);
        }, provider, (step, ids) -> {
            if (calls[0] >= work.maxCalls()) throw new AnalysisCheckpointSession.DeferredException("CALL_BUDGET");
            if (calls[0] >= work.maxWorkItems()) throw new AnalysisCheckpointSession.DeferredException("WORK_LIMIT");
            RelationCallDispatch.grant(() -> { calls[0]++; progress.calls(calls[0]); });
        }, plan.options().maxPromptCharacters(), plan.options().templates(), plan.options().preparedFocus());
        protocol.useDutyReview(plan.options().dutyReview());
        protocol.useCandidateReview(reviewsCandidates(plan.options()));
        Limits limits = plan.options().limits();
        var engine = new RelationSearchEngine(node -> {
            if (!node.root().equals(work.targetRoot().code())) throw new IllegalArgumentException("Foreign target node");
            List<Node> children = reviewsCandidates(plan.options()) ? List.of() : List.copyOf(catalogue.children(node));
            if (children.stream().anyMatch(child -> !child.root().equals(work.targetRoot().code())))
                throw new IllegalStateException("CATALOGUE_ROOT_MISMATCH: child belongs to another taxonomy");
            return children;
        }, protocol::evaluateRecovering, checkpoint, progress, true, plan.options().maxPromptCharacters(), protocol::decisionRequestCharacters,
                reviewsCandidates(plan.options()) ? null : protocol.wrapperEvaluator(
                        () -> calls[0] < work.maxCalls() && calls[0] < work.maxWorkItems()), plan.options().dutyReview(), plan.options().preparedFocus());
        Result result = new Result(List.of(), List.of(), List.of(), 0, 0, 0);
        String stop = "";
        try {
            result = engine.search(original, List.of(intent), limits, plan.options().hasOrderedBatches(), plan.options().hasFairIntents(), plan.options().reviewsBranches());
        } catch (RelationSearchEngine.InterruptedSearchException interrupted) {
            result = interrupted.partialResult(); stop = failureReason(interrupted.getCause());
        } catch (RuntimeException failure) { stop = failureReason(failure); }
        progress.finish(stop.isEmpty() && result.searchExhausted());
        return new RelationSearchDistribution.WorkResult(work, result, calls[0], stop);
    }

    /** A conservative branch bound, capped above any spendable operation budget. */
    private int queryBound(List<Node> candidates, int depth, Set<String> path, Limits limits,
                           int cap, Map<String, List<Node>> childrenCache) {
        ChildAssessmentContract.validateCandidates(candidates.stream().map(Node::id).toList());
        // Whole-description packing can need one navigation request per node,
        // plus its single corrective request. Grants must cover both even when
        // the usual count-based batch would have fit in one request.
        int total = (int) Math.min(cap, 2L * candidates.size());
        for (Node node : candidates) {
            if (total >= cap) return cap;
            checkpoint.run();
            int branch = node.container() ? 0 : 2; // Verification and at most one correction.
            if (depth < limits.maxDepth()) {
                List<Node> children = childrenCache.computeIfAbsent(node.id(), unused -> List.copyOf(catalogue.children(node)));
                ChildAssessmentContract.validateCandidates(children.stream().map(Node::id).toList());
                if (children.stream().anyMatch(child -> !child.root().equals(node.root())))
                    throw new IllegalStateException("CATALOGUE_ROOT_MISMATCH: child belongs to another taxonomy");
                Set<String> next = new HashSet<>(path); next.add(node.id());
                List<Node> safe = children.stream().filter(child -> !next.contains(child.id())).toList();
                if (!safe.isEmpty()) branch = Math.max(branch,
                        queryBound(safe, depth + 1, Set.copyOf(next), limits, cap, childrenCache));
            }
            total = Math.min(cap, total + branch);
        }
        return total;
    }

    private void assessSources(String original, List<Node> nodes, Options options, RelationSearchProtocol protocol,
                               RelationWorkPlan plan, List<SourceAssessment> sources, List<String> warnings, CandidateSelection selected) {
        int processed = 0;
        boolean designReviewed = false;
        List<List<Node>> batches = new ArrayList<>();
        // Stable source cohorts preserve the partial last group at a source-limit
        // boundary, including across replay. A group of three must not strand two
        // available source slots or force already accepted requests to change keys.
        int cohortSize = options.budget() == null ? options.maxSources() : options.budget().sourceCohortSize();
        for (int offset = 0; offset < nodes.size(); offset += cohortSize) {
            var cohort = nodes.subList(offset, Math.min(offset + cohortSize, nodes.size()));
            Map<String, List<Node>> taxonomies = new LinkedHashMap<>();
            for (Node node : cohort) taxonomies.computeIfAbsent(node.root(), unused -> new ArrayList<>()).add(node);
            var batchesByTaxonomy = new ArrayList<List<List<Node>>>();
            for (List<Node> taxonomy : taxonomies.values()) {
                batchesByTaxonomy.add(RelationCandidateBatches.split(taxonomy, options.limits().batchSize(), options.maxPromptCharacters(),
                        offered -> protocol.minimumSourceRequestSize(original, offered)));
            }
            if (!options.hasOrderedBatches()) {
                // A legacy distributed grant must recount its original prefix on redelivery.
                batchesByTaxonomy.forEach(batches::addAll);
            } else {
                batches.addAll(roundRobin(batchesByTaxonomy));
            }
        }
        var retained = retainedCandidateSources(options, original, nodes);
        var inherited = selected == null ? Set.<String>of() : selected.retainedSourceCodes();
        if (!retained.keySet().stream().map(Node::id).collect(java.util.stream.Collectors.toSet()).containsAll(inherited))
            throw new IllegalArgumentException("Previously accepted candidate decisions are unavailable");
        // A new relations continuation inherits a stable subset of accepted answers.
        // A retry otherwise retains its original offered batch and checkpoint identity.
        for (var batch : batches) {
            checkpoint.run();
            var offered = batch.stream().allMatch(retained::containsKey) ? List.<Node>of()
                    : batch.stream().filter(node -> !inherited.contains(node.id())).toList();
            for (Node node : batch) if (!offered.contains(node)) {
                var source = retained.get(node);
                sources.add(source);
                plan.assessed(source);
            }
            if (!offered.isEmpty()) {
                protocol.notePriorSources(sources);
                plan.sourceBatch(offered.stream().map(Node::id).toList());
                try {
                    var result = protocol.contributionsRecovering(original, offered, answer -> {
                        var assessment = retained.getOrDefault(answer.node(), answer);
                        sources.add(assessment);
                        plan.assessed(assessment);
                        if (!assessment.question().isBlank()) warnings.add("SOURCE_UNRESOLVED "
                                + assessment.node().id() + ": " + assessment.question());
                    });
                    result.failures().forEach((id, error) -> warnings.add(
                            ("RELATION_LEFT_OPEN".equals(error) ? "SOURCE_LEFT_OPEN" : "INVALID_SOURCE_RESPONSE")
                                    + " [" + id + "]: " + error));
                    result.failures().values().stream().filter(error -> error.startsWith("CALL_BUDGET:") || error.startsWith("TOTAL_CALL_BUDGET:") || error.startsWith("SOURCE_LIMIT:")
                            || error.startsWith("WORK_LIMIT:")).findFirst().ifPresent(warnings::add);
                } catch (AnalysisCheckpointSession.DeferredException deferred) {
                    warnings.add(deferred.getMessage() + ": " + (nodes.size() - processed) + " sources remain unassessed.");
                    break;
                } catch (RelationSearchEngine.InvalidResponseException invalid) {
                    warnings.add("INVALID_SOURCE_RESPONSE " + batch.stream().map(Node::id).toList() + ": " + invalid.getMessage());
                }
            }
            if (!designReviewed && options.dutyReview() != null && options.dutyReview().reviewsOperationalDesign()
                    && selected != null && selected.searchTargets()) {
                try { designReviewed = protocol.reviewOperationalDesign(original, sources); }
                catch (RelationSearchEngine.InvalidResponseException | AnalysisCheckpointSession.DeferredException open) {
                    warnings.add("OPERATIONAL_DESIGN_OPEN: " + open.getMessage());
                    designReviewed = true;
                }
            }
            processed += batch.size();
        }
        // Packing combines interleaved taxonomies within the already ranked cohort.
        // Search intents and returned evidence must still follow the original priority.
        sortSourcesByRank(sources, nodes);
    }

    private static Map<Node, SourceAssessment> retainedCandidateSources(Options options, String original, List<Node> nodes) {
        if (!reviewsCandidates(options)) return Map.of();
        var previous = AnalysisCheckpointSession.previousRelations();
        if (previous == null || !reportPolicy(options).equals(previous.policy())) return Map.of();
        if (!previous.originalSha256().equals(sha256(original)))
            throw new IllegalArgumentException("Saved candidate evidence belongs to another requirement");
        var offered = Set.copyOf(nodes);
        var retained = new HashMap<Node, SourceAssessment>();
        previous.sources().stream().filter(source -> offered.contains(source.node()) && source.question().isBlank())
                .forEach(source -> retained.put(source.node(), source));
        return retained;
    }

    private static void sortSourcesByRank(List<SourceAssessment> sources, List<Node> nodes) {
        Map<String, Integer> rank = new HashMap<>();
        for (int i = 0; i < nodes.size(); i++) rank.put(nodes.get(i).id(), i);
        sources.sort(Comparator.comparingInt(source -> rank.getOrDefault(source.node().id(), Integer.MAX_VALUE)));
    }

    private static List<Intent> unfinishedIntents(List<Intent> intents, RelationSearchReport previous,
            List<SourceAssessment> sources, RelationWorkPlan plan, Options options, int sourceCalls, boolean directCandidates) {
        // The enclosing continuation binds the frozen catalogue and instructions. Replay
        // source questions under that provider before trusting a retained completed task.
        // Candidate reviews can admit different counterparts without replaying sources.
        if (previous == null || directCandidates || reviewsCandidates(options) || sourceCalls != 0
                || !reportPolicy(options).equals(previous.policy())
                || !new HashSet<>(sources).equals(new HashSet<>(previous.sources()))) return intents;
        var priorScope = new HashSet<List<String>>();
        previous.tasks().forEach(task -> priorScope.add(List.of(task.sourceId(), task.targetRoot())));
        var currentScope = new HashSet<List<String>>();
        plan.tasks().forEach(task -> currentScope.add(List.of(task.sourceId(), task.targetRoot())));
        if (!priorScope.equals(currentScope)) return intents;
        var remaining = new ArrayList<Intent>();
        for (Intent intent : intents) {
            var roots = intent.roots().stream().filter(root -> !plan.previouslyCompleted(intent, root.root())).toList();
            if (!roots.isEmpty()) remaining.add(roots.equals(intent.roots()) ? intent
                    : new Intent(intent.contribution(), intent.type(), intent.direction(), roots));
        }
        // Register only the remaining intents. A newly discovered gap can reopen a
        // completed task; its completion must not wait for the omitted old intents.
        return List.copyOf(remaining);
    }

    private static List<Intent> tryGap(FunctionalGapSearch gaps, Contribution predecessor, Step budgetPhase, int reviewAllowance, List<String> warnings) {
        try {
            return gaps.discover(predecessor, budgetPhase, reviewAllowance);
        } catch (RelationSearchEngine.InvalidResponseException invalid) {
            warnings.add("INVALID_GAP_PROPOSAL: " + invalid.getMessage());
        } catch (AnalysisCheckpointSession.DeferredException deferred) {
            warnings.add(deferred.getMessage());
        }
        return List.of();
    }

    private List<Intent> intents(List<SourceAssessment> sources, List<Node> scoredNodes, RelationTargetRoutes choices,
                                List<String> warnings, boolean directCandidates, Options options, String original) {
        boolean fairIntents = options.hasFairIntents();
        String originalPassages = options.passageSchedule() == null ? null : original;
        record GroundedScope(String root, String quote) { }
        Map<GroundedScope, Set<String>> quoted = new HashMap<>();
        for (SourceAssessment source : sources) for (Contribution contribution : source.contributions()) {
            var key = new GroundedScope(source.node().root(), contribution.quote());
            quoted.computeIfAbsent(key, unused -> new HashSet<>()).add(source.node().id());
        }
        Map<String, Set<String>> scored = new HashMap<>();
        for (Node node : scoredNodes) scored.computeIfAbsent(node.root(), unused -> new HashSet<>()).add(node.id());
        List<List<Intent>> routesBySource = new ArrayList<>();
        Set<Intent> focused = new HashSet<>();
        Set<String> scopeWarnings = new HashSet<>();
        for (SourceAssessment assessment : sources) {
            List<List<Intent>> routesByContribution = new ArrayList<>();
            for (Contribution contribution : assessment.contributions()) {
                List<Intent> routes = new ArrayList<>();
                for (var route : choices.from(assessment.node().id())) {
                    var intent = new Intent(contribution, route.type(), route.direction(), route.targets());
                    routes.add(intent);
                    if (route.focused()) focused.add(intent);
                    if (!route.omitted().isEmpty()) {
                        var message = "PREPARED_ROUTE_SUBSET " + assessment.node().id() + " " + route.direction()
                                + " " + route.type() + " " + route.root() + ": unassessed candidates " + route.omitted();
                        if (scopeWarnings.add(message)) warnings.add(message);
                    }
                }
                if (routes.isEmpty() && !directCandidates) warnings.add("NO_STRUCTURAL_ROUTE " + contribution.source().id()
                        + ": the current root profile cannot route this contribution; not evidence of absence.");
                // A concrete counterpart on the same exact requirement quote is a useful lead.
                // Other scored counterparts come next. Neither signal proves a relation or excludes an unknown route.
                routes.sort(Comparator.comparingInt(intent -> {
                    String root = intent.roots().getFirst().root(), sourceId = contribution.source().id();
                    var sameScope = quoted.getOrDefault(new GroundedScope(root, contribution.quote()), Set.of());
                    if (otherCounterpart(sameScope, sourceId)) return 0;
                    return otherCounterpart(scored.getOrDefault(root, Set.of()), sourceId) ? 1 : 2;
                }));
                routesByContribution.add(routes);
            }
            routesBySource.add(roundRobin(routesByContribution));
        }
        var ordered = roundRobin(routesBySource);
        List<Intent> baseline;
        if (fairIntents && focused.isEmpty()) baseline = RelationIntentOrder.fair(ordered, originalPassages);
        else if (fairIntents) {
            var prioritized = new ArrayList<>(RelationIntentOrder.fair(ordered.stream().filter(focused::contains).toList(), originalPassages));
            prioritized.addAll(RelationIntentOrder.fair(ordered.stream().filter(intent -> !focused.contains(intent)).toList(), originalPassages));
            baseline = prioritized;
        } else baseline = focused.isEmpty() ? ordered : ordered.stream().sorted(Comparator.comparing(intent -> !focused.contains(intent))).toList();
        if (directCandidates)
            baseline = GroundedRelationOrder.prioritize(original, baseline, focused, sources, options.dutyReview());
        if (directCandidates && options.dutyReview() != null && options.dutyReview().prioritizesCoverage())
            baseline = RelationCoverageOrder.prioritize(original, baseline, sources, options.dutyReview().scopeNotes().keySet());
        if (options.templates() == null || !Boolean.TRUE.equals(options.templates().functionalHandoffs())) return baseline;
        return FunctionalHandoffPlanner.prioritize(original, baseline, scoredNodes, directCandidates,
                AnalysisCheckpointSession.previousRelations(), options.reviewsBranches(), options.protectsBranchReview()).stream()
                .filter(intent -> intent.contribution().gapPredecessorKey() == null || FunctionalHandoffPlanner.directPeer(intent) != null)
                .toList();
    }

    static String reportPolicy(Options options) {
        if (options.dutyReview() != null) return com.taxonomy.dto.CandidateCohort.reviewPolicy(options.dutyReview());
        if (reviewsCandidates(options)) return options.passageSchedule() == null ? CANDIDATE_REVIEW_POLICY
                : com.taxonomy.dto.CandidateCohort.PASSAGE_REVIEW_POLICY;
        return options.hasFairIntents() ? "relation-downwalk-v3/fair-intents-v1/complete-plan/resumable-exchanges"
                : "relation-downwalk-v2/complete-plan/resumable-exchanges";
    }

    private static boolean otherCounterpart(Set<String> candidates, String sourceId) {
        return candidates.size() > (candidates.contains(sourceId) ? 1 : 0);
    }

    private static <T> List<T> roundRobin(List<List<T>> groups) {
        List<T> ordered = new ArrayList<>();
        int rounds = groups.stream().mapToInt(List::size).max().orElse(0);
        for (int round = 0; round < rounds; round++) {
            for (List<T> group : groups) if (round < group.size()) ordered.add(group.get(round));
        }
        return List.copyOf(ordered);
    }

    private final class Budget {
        private final Options options;
        private int calls, newWork, sourceCalls;
        private int sourceAllowance;
        private List<SourceAssessment> reviewedCandidates = List.of();
        private boolean sourceLimitReached;
        private final Set<String> newSources = new HashSet<>();
        private final Set<String> totalSources = new HashSet<>();
        private RelationWorkPlan plan;
        Budget(Options options) {
            this.options = options;
            sourceAllowance = sourceCallAllowance(options.limits().maxCalls());
        }
        void targetRoutes(boolean available) {
            sourceAllowance = available ? sourceCallAllowance(options.limits().maxCalls() - calls)
                    : options.limits().maxCalls() - calls;
        }
        void nextSourceCohort() {
            newSources.clear(); sourceLimitReached = false; sourceCalls = 0;
            sourceAllowance = sourceCallAllowance(options.limits().maxCalls() - calls);
        }
        private boolean gapReserved;
        boolean reserveGapSearch(int reviewAllowance) {
            // Leave room for ordinary independent navigation and verification after the proposal.
            if (gapReserved || options.limits().maxCalls() - calls < 3 + reviewAllowance
                    || options.limits().maxWorkItems() - newWork < 3 + reviewAllowance) return false;
            gapReserved = true;
            return true;
        }
        boolean canStartTarget() {
            return calls < options.limits().maxCalls() && newWork < options.limits().maxWorkItems();
        }
        String complete(Step step, List<String> nodes, String prompt) {
            if (calls >= options.limits().maxCalls()) throw new AnalysisCheckpointSession.DeferredException(callBudgetReason(options));
            if (step == Step.SOURCES && sourceCalls >= sourceAllowance
                    && allOfferedCandidatesRejected(reviewedCandidates, totalSources))
                sourceAllowance++;
            if (step == Step.SOURCES && sourceCalls >= sourceAllowance) {
                sourceLimitReached = true;
                throw new AnalysisCheckpointSession.DeferredException("SOURCE_LIMIT");
            }
            if (step == Step.SOURCES && newSources.size() + nodes.stream().filter(id -> !newSources.contains(id)).count() > options.maxSources()
                    && !(options.budget() != null && options.budget().automatic() && newSources.isEmpty()
                         && nodes.size() <= options.budget().sourceCohortSize())) {
                sourceLimitReached = true;
                throw new AnalysisCheckpointSession.DeferredException("SOURCE_LIMIT");
            }
            if (step != Step.SOURCES && newWork >= options.limits().maxWorkItems())
                throw new AnalysisCheckpointSession.DeferredException("WORK_LIMIT");
            beforeNewCall(options);
            RelationCallDispatch.grant(() -> {
                if (step == Step.SOURCES) { newSources.addAll(nodes); totalSources.addAll(nodes); sourceCalls++; }
                else newWork++;
                calls++; plan.calls(calls);
            });
            return completion.apply(prompt);
        }
    }

    static String callBudgetReason(Options options) {
        return options.budget() != null && options.budget().callsBeforeExecution() + options.limits().maxCalls()
                >= options.budget().maxTotalCalls() ? "TOTAL_CALL_BUDGET" : "CALL_BUDGET";
    }

    private static void beforeNewCall(Options options) {
        if (options.budget() != null) AnalysisCheckpointSession.beforeRelationCall(options.budget().maxTotalCalls());
    }

    /** Lend one otherwise unusable target call only after all offered candidate answers are valid rejections. */
    private static boolean allOfferedCandidatesRejected(List<SourceAssessment> reviewed, Set<String> offered) {
        if (reviewed.isEmpty() || offered.isEmpty() || reviewed.size() < offered.size()) return false;
        Set<String> rejected = new HashSet<>();
        for (var source : reviewed) {
            if (!source.contributions().isEmpty() || !source.question().isBlank()) return false;
            rejected.add(source.node().id());
        }
        return rejected.containsAll(offered);
    }

    /** Leave at least half of the remaining calls for target navigation and verification. */
    private static int sourceCallAllowance(int remainingCalls) {
        return Math.min(remainingCalls, Math.max(1, remainingCalls / 2));
    }

    /** Request-owned replay only; the enclosing run still checks cancellation and resources. */
    private static final class LocalRelationJournal implements AnalysisCheckpointSession.Store {
        private final Map<String, AnalysisCheckpointSession.Checkpoint> answers = new HashMap<>();
        private RelationSearchReport previous;
        public AnalysisCheckpointSession.Checkpoint prepare(AnalysisCheckpointSession.Question question) {
            var saved = answers.get(question.key());
            return saved == null ? new AnalysisCheckpointSession.Checkpoint(question, "ATTEMPT", null) : saved;
        }
        public void finish(AnalysisCheckpointSession.Question question, String state, com.taxonomy.dto.LlmCallDetail detail) {
            // Deferred questions have no answer to retain; their identical input
            // can be admitted by the next bounded cohort without a remote replay.
            if ("READY".equals(state)) answers.remove(question.key());
            else answers.put(question.key(), new AnalysisCheckpointSession.Checkpoint(question, state, detail));
        }
        public void checkActive() { }
        public RelationSearchReport previousRelations() { return previous; }
        public boolean supportsDerivedRelationEvidence() { return true; }
        public boolean hasRelationEvidence(AnalysisCheckpointSession.Question question) { return answers.containsKey(question.key()); }
        public boolean adoptRelationEvidence(AnalysisCheckpointSession.Question parent, AnalysisCheckpointSession.Question child,
                String parentDigest, com.taxonomy.dto.LlmCallDetail detail) {
            var saved = answers.get(parent.key());
            if (saved == null || !"SUCCESS".equals(saved.state())
                    || !parentDigest.equals(AnalysisCheckpointSession.digest(saved.detail().getRawResponse())))
                throw new IllegalStateException("The retained navigation exchange no longer authorizes the wrapper decision");
            var provenance = new com.taxonomy.dto.LlmCallDetail.DerivedRelationEvidence(parent.key(), parentDigest);
            var existing = answers.get(child.key());
            if (existing != null) return existing.detail() != null && Set.of("SUCCESS", "CLARIFICATION").contains(existing.state())
                    && provenance.equals(existing.detail().getDerivedRelationEvidence())
                    && Objects.equals(existing.detail().getRawResponse(), detail.getRawResponse());
            var retained = AnalysisCheckpointSession.copy(detail);
            retained.setDerivedRelationEvidence(provenance);
            answers.put(child.key(), new AnalysisCheckpointSession.Checkpoint(child,
                    retained.getError() == null ? "SUCCESS" : "CLARIFICATION", retained, false));
            return true;
        }
    }

    private List<Node> targetRoots(CandidateSelection selected) {
        if (selected != null && !selected.searchTargets()) return List.of();
        var offered = List.copyOf(catalogue.roots());
        ChildAssessmentContract.validateCandidates(offered.stream().map(Node::id).toList());
        return offered.stream().filter(node -> selected == null || selected.roots().contains(node.root()))
                .sorted(Comparator.comparing(Node::id)).toList();
    }

    private List<Node> candidateNodes(CandidateSelection selected, List<String> warnings) {
        if (selected.codes().isEmpty()) warnings.add("CANDIDATE_DISCOVERY_EMPTY: no direct catalogue candidates were available to assess.");
        return selected.codes().stream().map(code -> {
            checkpoint.run();
            Node node = catalogue.find(code);
            if (node == null || node.container() || !selected.roots().contains(node.root()))
                throw new IllegalArgumentException("Candidate is unavailable within the admitted roots");
            return node;
        }).toList();
    }

    private List<Node> sourceNodes(Map<String, Double> scores, List<String> warnings) {
        List<Map.Entry<String,Double>> positive = scores.entrySet().stream()
                .filter(e -> e.getValue() != null && e.getValue() > 0)
                .sorted(Map.Entry.<String,Double>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                .toList();
        if (positive.isEmpty()) warnings.add("SOURCE_DISCOVERY_REQUIRED: no positively assessed concrete source is available; "
                + "this is not proof that the requirement has no architectural dependencies.");
        List<Node> nodes = new ArrayList<>();
        Set<String> concreteRoots = new HashSet<>();
        Set<String> containerRoots = new TreeSet<>();
        int missing = 0;
        for (var entry : positive) {
            checkpoint.run();
            Node node = catalogue.find(entry.getKey());
            if (node == null) { missing++; continue; }
            if (node.container()) { containerRoots.add(node.root()); continue; }
            concreteRoots.add(node.root()); nodes.add(node);
        }
        if (missing > 0) warnings.add("MISSING_SOURCE: " + missing + " scored IDs are absent from the catalogue.");
        containerRoots.removeAll(concreteRoots);
        for (String root : containerRoots) warnings.add("ROOT_SOURCE_UNRESOLVED " + root
                + ": identify a concrete required contribution below this catalogue container.");
        return List.copyOf(nodes);
    }

    private static String failureReason(Throwable failure) {
        com.taxonomy.analysis.service.AnalysisExecutionFailures.rethrow(failure);
        // Do not copy provider exception messages which can contain credentials or request bodies.
        if (failure instanceof com.taxonomy.analysis.service.AnalysisStoppedException stopped) {
            return stopped.reason().name() + ": completed evidence retained; no further model evaluations.";
        }
        return "RELATION_SEARCH_STOPPED: " + failure.getClass().getSimpleName();
    }
    private static String sha256(String original) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(original.getBytes(StandardCharsets.UTF_8))); }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
}
