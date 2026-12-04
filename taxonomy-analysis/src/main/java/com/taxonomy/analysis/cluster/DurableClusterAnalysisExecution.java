package com.taxonomy.analysis.cluster;

import com.taxonomy.extension.api.llm.ProviderId;

import com.taxonomy.analysis.dag.*;
import com.taxonomy.analysis.service.LlmProvider;
import com.taxonomy.analysis.service.LlmProviderConfig;
import com.taxonomy.analysis.usecase.AdmittedCatalogue;
import com.taxonomy.analysis.usecase.AnalyzeRequirementCommand;
import com.taxonomy.analysis.usecase.UnknownAnalysisProviderException;
import com.taxonomy.catalog.snapshot.CatalogueSnapshotService;
import com.taxonomy.catalog.snapshot.CatalogueSourceIdentity;
import com.taxonomy.catalog.snapshot.FrozenCatalogueEmbeddingService;
import com.taxonomy.catalog.snapshot.RootCatalogueSnapshot;
import com.taxonomy.dto.AnalysisResult;
import com.taxonomy.dto.ViewContext;
import com.taxonomy.workspace.service.RepositoryContext;
import com.taxonomy.workspace.service.WorkspaceContext;
import com.taxonomy.workspace.service.WorkspaceViewContextReadPort;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.ObjectMapper;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Semaphore;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/** Captures immutable input, admits once, and reconciles durable state only on live events/reconnect. */
public final class DurableClusterAnalysisExecution implements ClusterAnalysisExecution {
    private final ClusterAnalysisStore store;
    private final CatalogueSnapshotService catalogue;
    private final ClusterAnalysisSignals signals;
    private final LlmProviderConfig providers;
    private final ObjectMapper mapper;
    private final WorkspaceViewContextReadPort workspaceViews;
    private final FrozenCatalogueEmbeddingService embeddingSnapshots;
    private final java.util.function.Supplier<com.taxonomy.dsl.model.CatalogueDefinition> definitions;

    public DurableClusterAnalysisExecution(ClusterAnalysisStore store, CatalogueSnapshotService catalogue,
            ClusterAnalysisSignals signals, LlmProviderConfig providers, ObjectMapper mapper,
            WorkspaceViewContextReadPort workspaceViews) {
        this(store, catalogue, signals, providers, mapper, workspaceViews, null);
    }

    public DurableClusterAnalysisExecution(ClusterAnalysisStore store, CatalogueSnapshotService catalogue,
            ClusterAnalysisSignals signals, LlmProviderConfig providers, ObjectMapper mapper,
            WorkspaceViewContextReadPort workspaceViews, FrozenCatalogueEmbeddingService embeddingSnapshots) {
        this(store, catalogue, signals, providers, mapper, workspaceViews, embeddingSnapshots,
                com.taxonomy.dsl.model.CatalogueDefinition::standard);
    }

    public DurableClusterAnalysisExecution(ClusterAnalysisStore store, CatalogueSnapshotService catalogue,
            ClusterAnalysisSignals signals, LlmProviderConfig providers, ObjectMapper mapper,
            WorkspaceViewContextReadPort workspaceViews, FrozenCatalogueEmbeddingService embeddingSnapshots,
            java.util.function.Supplier<com.taxonomy.dsl.model.CatalogueDefinition> definitions) {
        this.definitions = Objects.requireNonNull(definitions);
        this.store = Objects.requireNonNull(store); this.catalogue = Objects.requireNonNull(catalogue);
        this.signals = Objects.requireNonNull(signals); this.providers = Objects.requireNonNull(providers);
        this.mapper = Objects.requireNonNull(mapper);
        this.workspaceViews = Objects.requireNonNull(workspaceViews);
        this.embeddingSnapshots = embeddingSnapshots;
    }

    @Override
    public AnalysisResult execute(AnalysisOperationContext context, AnalyzeRequirementCommand command, ViewContext view,
                                  Consumer<ClusterAnalysisStore.Snapshot> progress) {
        requireOutsideTransaction();
        Objects.requireNonNull(progress, "progress");
        requireInput(context, command, view);
        boolean portfolioProvider = command.provenance() != null && command.provenance().portfolioJobId() != null
                && command.provider() != null && !command.provider().isBlank();
        String provider = portfolioProvider ? command.provider() : frozenProvider(command.provider());
        boolean candidateReview = command.candidateCohort() != null;
        boolean localOnnx = !candidateReview && "LOCAL_ONNX".equals(provider);
        if (localOnnx && embeddingSnapshots == null) {
            throw new IllegalArgumentException("LOCAL_ONNX requires frozen embedding admission support");
        }
        var binding = command.providerBinding();
        if (!portfolioProvider && binding == null) binding = providers.captureProviderBinding(provider);
        else try (var ignored = providers.withRequestProvider(provider, binding)) { /* Validate the job's original admission. */ }
        var admitted = new AnalyzeRequirementCommand(command.businessText(), command.includeArchitectureView(),
                command.maxArchitectureNodes(), provider, command.username(), command.workspaceContext(),
                command.provenance(), command.analysisScope(), binding, command.continuationBinding(),
                com.taxonomy.analysis.service.AnalysisReasonContext.effective(command.analysisReasonLength()),
                command.retainedAnalysis(), command.analysisLanguage(), command.modelBinding(), command.candidateCohort());
        var source = source(context);
        var model = command.modelBinding();
        java.util.List<RootCatalogueSnapshot> archive = null;
        com.taxonomy.dsl.model.CatalogueDefinition definition;
        if (model != null) {
            AdmittedCatalogue.requireWorkspace(model, command.workspaceContext());
            archive = catalogue.captureRevision(source, AdmittedCatalogue.revision(model), java.util.Set.of());
            var spec = archive.getFirst().catalogueDefinition();
            definition = spec == null ? com.taxonomy.dsl.model.CatalogueDefinition.standard() : spec.definition();
        } else {
            definition = definitions.get();
        }
        var available = definition.rootCodes();
        command.analysisScope().validateRoots(available);
        Map<TaxonomyShardRoot, String> scoring = new LinkedHashMap<>();
        Map<TaxonomyShardRoot, String> targets = new LinkedHashMap<>();
        boolean needsTargets = command.requiresSourcePreparation() || command.includeArchitectureView();
        boolean allTargets = !candidateReview && needsTargets;
        var required = available.stream().filter(root -> allTargets || command.analysisScope().selects(root))
                .collect(Collectors.toSet());
        // All roots belong to one official catalogue generation, independently of the operation's Git source.
        // ONNX text can name relation endpoints in other roots. Capture them atomically, then retain only required roots.
        var captureRoots = localOnnx ? available : required;
        var frozenRoots = archive == null ? catalogue.captureRoots(source, captureRoots)
                : archive.stream().filter(root -> captureRoots.contains(root.rootCode())).toList();
        if (localOnnx) {
            var repository = source.workspaceId() == null
                    ? RepositoryContext.centralRead(source.repositoryId(), source.branch(), command.username())
                    : RepositoryContext.workspace(source.repositoryId(), source.workspaceId(), source.branch(), command.username());
            frozenRoots = embeddingSnapshots.decorate(repository, source, frozenRoots, required);
        }
        var captured = frozenRoots.stream().collect(Collectors.toMap(
                RootCatalogueSnapshot::rootCode, java.util.function.Function.identity()));
        if (!captured.keySet().equals(required) || captured.values().stream().anyMatch(root -> !source.equals(root.source())
                || !definition.spec().equals(root.catalogueDefinition() == null
                        ? com.taxonomy.dsl.model.CatalogueDefinition.standard().spec() : root.catalogueDefinition()))) {
            throw new IllegalStateException("Captured catalogue does not match the admitted source and roots");
        }
        if (candidateReview) {
            var admittedCodes = captured.values().stream().flatMap(root -> root.nodes().stream())
                    .map(RootCatalogueSnapshot.Node::code).collect(Collectors.toSet());
            if (!admittedCodes.containsAll(command.candidateCohort().codes()))
                throw new IllegalStateException("Candidate cohort contains an identity outside the frozen selection");
        }
        for (var root : available.stream().map(TaxonomyShardRoot::of).toList()) {
            if (!required.contains(root.code())) continue;
            String frozen = mapper.writeValueAsString(captured.get(root.code()));
            if (command.analysisScope().selects(root.code())) scoring.put(root, frozen);
            if (needsTargets) targets.put(root, frozen);
        }
        return awaitResult(context, () -> {
            requireCurrentSource(context, command);
            if (definition.spec().equals(com.taxonomy.dsl.model.CatalogueDefinition.standard().spec()))
                store.admit(context, admitted, view, scoring, targets);
            else store.admit(context, admitted, view, scoring, targets, definition);
        }, progress);
    }

    @Override
    public Optional<AnalysisResult> resumeUnpublished(String operationId, ResumeScope scope, String requirementText) {
        requireOutsideTransaction();
        var requirement = RequirementReference.adHoc(requirementText);
        var workspace = new WorkspaceContext(scope.owner(), scope.workspaceId(), scope.branch(), scope.repositoryId());
        return store.findAuthorized(operationId, scope.owner(), workspace).map(context -> {
            if (!requirement.equals(context.requirement()))
                throw new SecurityException("Analysis operation is unavailable in this scope");
            return awaitResult(context, () -> { }, ignored -> { });
        });
    }

    private AnalysisResult awaitResult(AnalysisOperationContext context, Runnable admission,
                                          Consumer<ClusterAnalysisStore.Snapshot> progress) {
        var wake = new Semaphore(0);
        // Register before admission or the first read so that completion cannot fall into a listener gap.
        try (var subscription = signals.listen(context, ignored -> wake.release())) {
            subscription.onReconnect(wake::release);
            admission.run();
            while (true) {
                // Draining before the read coalesces events without losing a post-read notification.
                wake.drainPermits();
                var snapshot = store.snapshot(context);
                progress.accept(snapshot);
                if (snapshot.state().terminal()) {
                    return Objects.requireNonNull(snapshot.result(), "Terminal operation has no durable result");
                }
                try {
                    wake.acquire();
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new ClusterAnalysisObservationDetachedException();
                }
            }
        }
    }

    private static void requireOutsideTransaction() {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Cluster analysis must execute outside a database transaction");
        }
    }

    private void requireCurrentSource(AnalysisOperationContext context, AnalyzeRequirementCommand command) {
        var workspace = command.workspaceContext();
        // Recheck the request's authorized branch, not another tab's active workspace.
        String branch = workspace.currentBranch();
        var model = command.modelBinding();
        if (model != null) {
            AdmittedCatalogue.requireWorkspace(model, workspace);
            if (!Objects.equals(context.authority().sourceCommit(), model.commit())
                    || !Objects.equals(context.authority().semanticModelSha256(), model.commit() == null ? model.modelSha256() : null))
                throw new IllegalStateException("Durable analysis does not match the admitted model commit");
            return;
        }
        ViewContext current = workspaceViews.getViewContext(workspace.username(), branch, workspace);
        if (!Objects.equals(context.authority().branch(), branch)
                || !Objects.equals(context.authority().sourceCommit(), current == null ? null : current.basedOnCommit())
                || (current != null && !Objects.equals(context.authority().branch(), current.basedOnBranch()))) {
            throw new IllegalStateException("Analysis source changed before durable admission");
        }
    }

    private String frozenProvider(String requested) {
        String explicit = requested == null || requested.isBlank() ? null : requested.toUpperCase(Locale.ROOT);
        if (explicit != null && !"MOCK".equals(explicit)) {
            try { providers.requireRegisteredProvider(explicit); }
            catch (IllegalArgumentException invalid) { throw new UnknownAnalysisProviderException(requested); }
            requireSupportedProvider(explicit);
        }
        // A run-bound scenario replay is never silently replaced by global mock mode.
        String effective = providers.isScenarioReplay(explicit) ? explicit
                : "MOCK".equals(explicit) || providers.isMockMode() ? "MOCK"
                : explicit == null ? providers.getActiveProviderId().value() : explicit;
        requireSupportedProvider(effective);
        return effective;
    }

    static void requireSupportedProvider(String provider) {
        if (provider == null || provider.isBlank()) throw new IllegalArgumentException("Frozen provider is required");
        if (!"MOCK".equalsIgnoreCase(provider)) new ProviderId(provider);
    }

    static CatalogueSourceIdentity source(AnalysisOperationContext context) {
        var source = context.authority();
        return new CatalogueSourceIdentity(source.repositoryId(), source.workspaceId(), source.branch(), source.sourceCommit(), source.semanticModelSha256());
    }

    private static void requireInput(AnalysisOperationContext context, AnalyzeRequirementCommand command, ViewContext view) {
        Objects.requireNonNull(context); Objects.requireNonNull(command);
        var workspace = Objects.requireNonNull(command.workspaceContext());
        var authority = context.authority();
        if (!context.requirement().matches(command.businessText())
                || !Objects.equals(command.username(), workspace.username())
                || !authority.repositoryId().equals(workspace.repositoryId())
                || !Objects.equals(authority.workspaceId(), workspace.workspaceId())
                || !Objects.equals(authority.branch(), workspace.currentBranch())
                || (view != null && (!Objects.equals(authority.sourceCommit(), view.basedOnCommit())
                || (view.basedOnBranch() != null && !Objects.equals(authority.branch(), view.basedOnBranch()))))) {
            throw new IllegalArgumentException("Analysis input does not match exact source authority");
        }
    }
}
