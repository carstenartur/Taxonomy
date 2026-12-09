package com.taxonomy.analysis.catalogue;

import com.taxonomy.analysis.dto.AiTargetDtos.AiTargetDescriptor;
import com.taxonomy.analysis.dto.AiTargetDtos.AiTargetMode;
import com.taxonomy.analysis.operation.AnalysisAdapterStore;
import com.taxonomy.analysis.service.AiPromptBudgetPolicy;
import com.taxonomy.analysis.service.AiTargetCatalogService;
import com.taxonomy.analysis.service.LlmProviderConfig;
import com.taxonomy.analysis.service.LlmService;
import com.taxonomy.analysis.service.PromptBudgetExceededException;
import com.taxonomy.analysis.service.ProviderPluginUnavailableException;
import com.taxonomy.catalog.relations.CatalogueRelationCandidates.Pair;
import com.taxonomy.catalog.relations.CatalogueRelationPreparationStore;
import com.taxonomy.catalog.relations.CatalogueReleaseCoverage;
import com.taxonomy.catalog.relations.CatalogueRelationPreparationStore.ClaimLostException;
import com.taxonomy.catalog.relations.CatalogueRelationPreparationStore.Decision;
import com.taxonomy.catalog.relations.CatalogueRelationPreparationStore.Preparation;
import com.taxonomy.catalog.snapshot.CatalogueSnapshotService;
import com.taxonomy.catalog.snapshot.RootCatalogueSnapshot;
import com.taxonomy.catalog.snapshot.RootCatalogueSnapshot.Node;
import com.taxonomy.extension.api.llm.ProviderId;
import com.taxonomy.extension.api.plugin.PluginInvocation;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Executes model work only in an explicit administrator advance, outside the store transactions. */
@Service
class PrepareCatalogueRelationsUseCase {
    private static final int MAX_PAIRS_PER_REQUEST = 4;
    private static final int DEFAULT_PAIRS_PER_SOURCE = 4;

    private final CatalogueSnapshotService snapshots;
    private final CatalogueRelationPreparationStore store;
    private final CatalogueRelationProtocol protocol;
    private final LlmService llm;
    private final LlmProviderConfig providers;
    private final AiTargetCatalogService targets;
    private final AiPromptBudgetPolicy promptBudget;

    PrepareCatalogueRelationsUseCase(CatalogueSnapshotService snapshots, CatalogueRelationPreparationStore store,
                                     CatalogueRelationProtocol protocol, LlmService llm, LlmProviderConfig providers,
                                     AiTargetCatalogService targets, AiPromptBudgetPolicy promptBudget) {
        this.snapshots = snapshots;
        this.store = store;
        this.protocol = protocol;
        this.llm = llm;
        this.providers = providers;
        this.targets = targets;
        this.promptBudget = promptBudget;
    }

    Preparation start(Set<String> roots, Integer perSource, String requestedProvider, boolean skipPublished, boolean skipInsufficient) {
        if (roots != null && roots.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("Catalogue root codes must be present");
        }
        var provider = captureProvider(requestedProvider);
        return store.create(captureCatalogue(), roots == null ? Set.of() : roots,
                perSource == null ? DEFAULT_PAIRS_PER_SOURCE : perSource,
                provider.target().provider(), provider.fingerprint(), protocol.fingerprint(), skipPublished, skipInsufficient);
    }

    Optional<CatalogueReleaseCoverage> releaseCoverage() {
        return CatalogueReleaseCoverage.forCatalogue(captureCatalogue());
    }

    Optional<Preparation> latest() {
        return store.latest();
    }

    Preparation read(String id) {
        return store.read(id);
    }

    List<Decision> outcomes(String id, String outcome, int offset, int limit) {
        if (!Set.of("SUPPORTED", "UNSUPPORTED", "INSUFFICIENT_EVIDENCE", "SOURCE_CONFLICT").contains(outcome)) {
            throw new IllegalArgumentException("Invalid preparation outcome");
        }
        store.read(id);
        return store.outcomes(id, outcome, offset, limit);
    }

    Preparation advance(String id) {
        var preparation = store.read(id);
        if (preparation.status().equals("COMPLETE")) return preparation;
        var captured = captureCatalogue();
        if (captured.isEmpty() || !preparation.catalogueRevision().equals(captured.getFirst().catalogueProvenance().id())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "CATALOGUE_REVISION_CHANGED");
        }
        Provider provider;
        try {
            provider = captureProvider(preparation.providerId());
        } catch (ResponseStatusException unavailable) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "PROVIDER_CONFIGURATION_CHANGED");
        }
        if (!preparation.modelFingerprint().equals(provider.fingerprint())
                || !preparation.policyFingerprint().equals(protocol.fingerprint())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "PROVIDER_OR_POLICY_CHANGED");
        }
        Map<String, Node> nodes = CatalogueRelationProtocol.nodes(captured);
        int limit = Math.clamp(provider.outputLimit() / CatalogueRelationProtocol.OUTPUT_TOKENS_PER_PAIR, 1, MAX_PAIRS_PER_REQUEST);
        try (var binding = llm.withProviderBinding(provider.target().provider(), provider.binding())) {
            if (!llm.interactiveDispatchAvailable(false)) {
                throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, "GENERATION_PROVIDER_REQUIRED");
            }
            var claim = store.claim(id, captured, limit, pending -> fitPrefix(pending, nodes, provider));
            if (claim.isEmpty()) return store.read(id);
            var batch = claim.get();
            String raw;
            try {
                raw = llm.callLlmRaw(protocol.prompt(nodes, batch.pairs()),
                        protocol.options(batch.pairs().size(), provider.outputLimit()));
            } catch (RuntimeException providerFailure) {
                return store.fail(id, batch.token(), "PROVIDER_REQUEST_FAILED");
            }
            if (raw == null) return store.fail(id, batch.token(), "PROVIDER_UNAVAILABLE");
            boolean providerMatches;
            try {
                providerMatches = provider.fingerprint().equals(captureProvider(provider.target().provider()).fingerprint());
            } catch (ResponseStatusException unavailable) {
                providerMatches = false;
            }
            if (!providerMatches) return store.fail(id, batch.token(), "PROVIDER_CONFIGURATION_CHANGED");
            List<Decision> decisions;
            try {
                decisions = protocol.parse(raw, nodes, batch.pairs());
            } catch (IllegalArgumentException invalid) {
                return store.fail(id, batch.token(), "INVALID_PROVIDER_RESPONSE");
            }
            return store.checkpoint(id, batch.token(), captured, decisions);
        } catch (ProviderPluginUnavailableException unavailable) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "PROVIDER_CONFIGURATION_CHANGED");
        } catch (ClaimLostException lost) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "PREPARATION_CLAIM_LOST");
        }
    }

    private List<RootCatalogueSnapshot> captureCatalogue() {
        try {
            return snapshots.captureCatalogueOnly();
        } catch (IllegalStateException unavailable) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "CATALOGUE_SOURCE_UNAVAILABLE");
        }
    }

    private int fitPrefix(List<Pair> pending, Map<String, Node> nodes, Provider provider) {
        for (int size = pending.size(); size > 0; size--) {
            var options = protocol.options(size, provider.outputLimit());
            try {
                promptBudget.requireWithinBudget(options.budgetText(protocol.prompt(nodes, pending.subList(0, size))), provider.target());
                return size;
            } catch (PromptBudgetExceededException tooLarge) {
                // Try the next smaller prefix using the complete original fields.
            }
        }
        throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, "CATALOGUE_PAIR_PROMPT_TOO_LARGE");
    }

    private Provider captureProvider(String requested) {
        try {
            var target = targets.describeProvider(requested);
            if (!target.available() || target.mode() != AiTargetMode.REMOTE) {
                throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, "GENERATION_PROVIDER_REQUIRED");
            }
            var id = new ProviderId(target.provider());
            llm.requireProviderAdmissible(id.value(), false);
            var binding = llm.captureInteractiveProvider(id.value());
            var plugin = binding == null ? null : binding.plugin();
            int outputLimit = providers.getMaxOutputTokens(id);
            if (outputLimit < 1) throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, "INVALID_PROVIDER_OUTPUT_BUDGET");
            String fingerprint = AnalysisAdapterStore.digest(target.configurationFingerprint(), Integer.toString(outputLimit),
                    providers.tokenContractRevision(id),
                    plugin == null ? null : plugin.id(), plugin == null ? null : plugin.version(),
                    plugin == null ? null : plugin.artifactSha256(), binding == null ? null : binding.configurationRevision());
            return new Provider(target, binding, fingerprint, outputLimit);
        } catch (ProviderPluginUnavailableException unavailable) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_CONTENT, "GENERATION_PROVIDER_REQUIRED");
        } catch (IllegalArgumentException invalid) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "UNKNOWN_CATALOGUE_RELATION_PROVIDER");
        }
    }

    private record Provider(AiTargetDescriptor target, PluginInvocation binding, String fingerprint, int outputLimit) {}
}
