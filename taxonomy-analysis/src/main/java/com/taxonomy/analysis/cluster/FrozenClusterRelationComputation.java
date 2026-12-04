package com.taxonomy.analysis.cluster;

import com.taxonomy.analysis.dag.*;
import com.taxonomy.analysis.relations.*;
import com.taxonomy.analysis.service.*;
import com.taxonomy.catalog.model.TaxonomyNode;
import com.taxonomy.catalog.service.TaxonomyService;
import com.taxonomy.catalog.snapshot.*;
import com.taxonomy.relations.service.RelationCompatibilityMatrix;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.ObjectMapper;

import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import static com.taxonomy.dto.RelationSearchModel.Node;

/** Production relation computation against persisted exact-source snapshots, never the current catalogue. */
public final class FrozenClusterRelationComputation implements ClusterRelationComputation {
    private final ClusterRelationService.Store store;
    private final CatalogueSnapshotService snapshots;
    private final TaxonomyService taxonomy;
    private final RequirementRelationSearchService relations;
    private final LlmProviderConfig providers;
    private final ObjectMapper mapper;
    private final Supplier<AnalysisMemoryGuard> guards;

    public FrozenClusterRelationComputation(ClusterRelationService.Store store, CatalogueSnapshotService snapshots,
            TaxonomyService taxonomy, RequirementRelationSearchService relations, LlmProviderConfig providers,
            ObjectMapper mapper, Supplier<AnalysisMemoryGuard> guards) {
        this.store = Objects.requireNonNull(store); this.snapshots = Objects.requireNonNull(snapshots);
        this.taxonomy = Objects.requireNonNull(taxonomy); this.relations = Objects.requireNonNull(relations);
        this.providers = Objects.requireNonNull(providers); this.mapper = Objects.requireNonNull(mapper);
        this.guards = Objects.requireNonNull(guards);
    }

    @Override public Result compute(ClusterAnalysisStore.Input input, RelationAnalysisTask task, BooleanSupplier cancelled) {
        if (TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Relation provider computation cannot run inside a database transaction");
        Objects.requireNonNull(input); Objects.requireNonNull(task); Objects.requireNonNull(cancelled);
        var context = input.context();
        if (!input.executable() || !context.equals(ClusterAnalysisStore.context(task.envelope()))
                || !context.requirement().matches(input.command().businessText()))
            throw new IllegalArgumentException("Relation input does not match its immutable task authority");
        var identity = DurableClusterAnalysisExecution.source(context);
        var cohort = input.command().candidateCohort();
        var ordinal = task.taskId().relationWorkOrdinal();
        var work = ordinal.isPresent() ? mapper.readValue(Objects.requireNonNull(input.taskInput()), RelationSearchDistribution.Work.class) : null;
        var plan = work == null ? null : Objects.requireNonNull(store.relationPlan(context), "persisted relation preparation");
        if (work != null && (work.ordinal() >= plan.items().size() || work.ordinal() != ordinal.getAsInt()
                || !task.targetRoots().equals(List.of(work.targetRoot()))
                || !work.preparationId().equals(context.operationId() + ":relations")
                || !work.preparationId().equals(plan.preparationId())))
            throw new IllegalArgumentException("Relation work does not match its persisted grant identity");
        Set<String> required = task.targetRoots().stream().map(TaxonomyShardRoot::code).collect(Collectors.toUnmodifiableSet());
        if (cohort != null && (required.stream().anyMatch(root -> !input.command().analysisScope().selects(root))
                || work != null && !input.command().analysisScope().includesRelations()))
            throw new IllegalArgumentException("Candidate worker contains an unselected target root");
        if (work != null) RelationSearchDistribution.validateCandidatePlan(plan, cohort, input.command().analysisScope());
        var diagnostics = store.diagnostics(task, input.deliveryAttempt());
        // A target grant uses its persisted preparation, even after the editor changes.
        var templates = plan == null ? preparationTemplates(input.command()) : plan.options().templates();
        try (var provider = providers.withRequestProvider(input.command().provider(), input.command().providerBinding());
             var reasons = AnalysisReasonContext.open(input.command().analysisReasonLength());
             var language = com.taxonomy.analysis.service.AnalysisLanguageContext.open(input.command().analysisLanguage());
             var checkpoint = input.command().continuationBinding() == null ? null : store.checkpointSession(input, task,
                     relations.scoringPolicyFingerprint(input.command().provider()),
                     com.taxonomy.analysis.recovery.AnalysisCheckpointSession.digest(relations.recoveryPolicyFingerprint(templates)));
             var control = AnalysisRunControl.worker(diagnostics, cancelled, Objects.requireNonNull(guards.get()));
             var transport = LlmTransportMeter.openJournal(diagnostics)) {
            AnalysisRunControl.checkpoint();
            List<RootCatalogueSnapshot> roots = new ArrayList<>();
            for (TaxonomyShardRoot root : task.targetRoots()) {
                AnalysisRunControl.checkpoint();
                roots.add(mapper.readValue(store.shard(context, root), RootCatalogueSnapshot.class));
            }
            try (var profile = com.taxonomy.relations.service.AdmittedRelationRules.open(input.command().modelBinding());
                 var frozen = snapshots.bind(identity, required, roots)) {
                String grantedPeer = work == null ? null : plan.items().get(work.ordinal()).directPeer();
                var catalogue = catalogue(work == null || cohort != null, grantedPeer);
                if (work != null) {
                    if (cohort == null && !relations.isEnabled()) throw new IllegalStateException("Hierarchical relation search is disabled");
                    return new Evaluation(relations.evaluate(input.command().businessText(), plan, work, catalogue));
                }
                var sources = Objects.requireNonNull(store.rootResults(context), "persisted source results");
                if (cohort == null && !relations.isEnabled()) {
                    // Use the local score-only algorithm with a lookup that can only resolve admitted bytes.
                    var generator = new AnalysisRelationGenerator(new RelationCompatibilityMatrix(), code -> {
                        AnalysisRunControl.checkpoint(); requireFrozen();
                        return Optional.ofNullable(taxonomy.getNodeByCode(code));
                    });
                    var hypotheses = generator.generate(sources.getScores());
                    AnalysisRunControl.checkpoint();
                    return new ScoreOnly(hypotheses);
                }
                var sourceResultIds = task.prerequisiteTasks().stream().map(AnalysisTaskId::value).toList();
                var prepared = cohort == null
                        ? relations.prepare(context.operationId() + ":relations", input.command().businessText(),
                                sources.getScores(), sourceResultIds, catalogue, true, templates)
                        : relations.prepareCandidates(context.operationId() + ":relations", input.command().businessText(),
                                cohort, required, sourceResultIds, catalogue, input.command().analysisScope().includesRelations(), templates);
                if (!"SUCCESS".equals(sources.getStatus()) || !sources.getWarnings().isEmpty()) {
                    var warnings = new ArrayList<>(prepared.warnings());
                    warnings.add("SOURCE_RESULTS_PARTIAL: one or more source shards remain unassessed; no negative finding.");
                    var inline = prepared.inlineReport();
                    if (inline != null) inline = new com.taxonomy.dto.RelationSearchReport(inline.schemaVersion(),
                            inline.originalSha256(), inline.policy(), inline.sources(), inline.result(), inline.totalCalls(),
                            inline.maxCalls(), inline.durationMillis(), warnings, inline.stopReason(), inline.progress(),
                            inline.tasks(), inline.budget());
                    prepared = new RelationSearchDistribution.Plan(prepared.schemaVersion(), prepared.preparationId(),
                            prepared.originalSha256(), prepared.sourceResultIds(), prepared.options(), prepared.sourceNodes(),
                            prepared.targetRoots(), prepared.sources(), prepared.items(), prepared.sourceCalls(),
                            prepared.durationMillis(), warnings, prepared.stopReason(), prepared.included(), inline, prepared.catalogueDefinition());
                }
                return new Preparation(prepared);
            }
        }
    }

    private RelationSearchProtocol.Templates preparationTemplates(com.taxonomy.analysis.usecase.AnalyzeRequirementCommand command) {
        var binding = command.continuationBinding();
        if (binding == null) return relations.captureRelationTemplates();
        try (var language = com.taxonomy.analysis.service.AnalysisLanguageContext.open(command.analysisLanguage())) {
            return relations.captureRelationTemplates(binding.relationPolicyHash());
        }
    }

    private RequirementRelationSearch.InputCatalogue catalogue(boolean preparation, String grantedPeer) {
        return new RequirementRelationSearch.InputCatalogue() {
            private final Map<String, List<Node>> children = new HashMap<>();
            private final Set<String> parents = new HashSet<>();
            public Node find(String id) {
                if (!preparation && !id.equals(grantedPeer))
                    throw new IllegalStateException("Target workers cannot reload source catalogue nodes");
                requireFrozen();
                return RequirementRelationSearchService.catalogueNode(taxonomy, id, parents);
            }
            public Set<String> knownParents() { return Set.copyOf(parents); }
            public List<Node> roots() { requireFrozen(); return scalars(taxonomy.getRootNodes()); }
            public List<Node> children(Node node) {
                requireFrozen(); return children.computeIfAbsent(node.id(), id -> scalars(taxonomy.getChildrenOf(id)));
            }
        };
    }
    private static void requireFrozen() {
        if (FrozenCatalogueContext.current() == null) throw new IllegalStateException("Relation catalogue requires a frozen source binding");
    }
    private List<Node> scalars(List<TaxonomyNode> nodes) {
        return RequirementRelationSearchService.catalogueNodes(taxonomy, nodes);
    }
}
