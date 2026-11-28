package com.taxonomy.relations.service;

import com.taxonomy.catalog.api.TaxonomyNodeLookup;
import com.taxonomy.catalog.model.TaxonomyNode;
import com.taxonomy.catalog.snapshot.FrozenCatalogueContext;
import com.taxonomy.dsl.admbw.AdmbwFffmlvProfile;
import com.taxonomy.dsl.model.CatalogueDefinition;
import com.taxonomy.dsl.planning.ArchitectureBrief;
import com.taxonomy.dto.AnalysisModelBinding;
import com.taxonomy.model.RelationType;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** Additional restrictions from the accepted architecture brief, scoped to one execution thread. */
public final class AdmittedRelationRules implements AutoCloseable {
    private static final ThreadLocal<AdmittedRelationRules> CURRENT = new ThreadLocal<>();
    private final Set<String> excluded;
    private final boolean admbw;
    private CatalogueDefinition sourceCatalogue;
    private CatalogueDefinition permittedCatalogue;
    private final AdmittedRelationRules previous;
    private boolean closed;

    private AdmittedRelationRules(AnalysisModelBinding binding) {
        excluded = binding == null ? Set.of() : binding.excludedRelationTypes();
        admbw = requiresAdmbwRelationDirections(binding);
        previous = CURRENT.get();
        CURRENT.set(this);
    }

    public static AdmittedRelationRules open(AnalysisModelBinding binding) {
        return new AdmittedRelationRules(binding);
    }

    static boolean excludes(RelationType type) {
        var policy = CURRENT.get();
        return policy != null && type != null && policy.excluded.contains(type.name());
    }

    public static boolean requiresAdmbwRelationDirections(AnalysisModelBinding binding) {
        return binding != null && binding.references().stream()
                .anyMatch(reference -> ArchitectureBrief.requiresAdmbwRelationDirections(reference.values()));
    }

    /** Keep the archived catalogue identity intact; cache its constrained domains only for this execution. */
    static CatalogueDefinition permittedDirections(CatalogueDefinition catalogue) {
        var policy = CURRENT.get();
        if (policy == null || !policy.admbw) return catalogue;
        if (policy.sourceCatalogue != catalogue) {
            policy.permittedCatalogue = AdmbwFffmlvProfile.restrictCatalogueRelations(catalogue);
            policy.sourceCatalogue = catalogue;
        }
        return policy.permittedCatalogue;
    }

    public static boolean restrictsArchitecture() {
        var policy = CURRENT.get();
        return policy != null && (policy.admbw || !policy.excluded.isEmpty());
    }

    /** Resolve candidate identities from the same authority that supplies the binding direction rules. */
    public static Optional<TaxonomyNode> catalogueNode(String id, TaxonomyNodeLookup live) {
        var policy = CURRENT.get();
        if (policy == null || !policy.admbw) return live.findByCode(id);
        var frozen = FrozenCatalogueContext.current();
        return frozen == null || frozen.rootOf(id) == null
                ? Optional.empty() : Optional.of(frozen.requireNode(id).detached());
    }

    /** Called during assembly, including replay of evidence created before the current brief. */
    public static boolean allowsArchitectureRelation(String sourceRoot, String relationType, String targetRoot) {
        var policy = CURRENT.get();
        if (policy == null || (!policy.admbw && policy.excluded.isEmpty())) return true;
        if (relationType == null || policy.excluded.contains(relationType)) return false;
        if (!policy.admbw) return true;
        // Bound analyses perform scoring and projection against their exact retained catalogue.
        return FrozenCatalogueContext.definition()
                .map(definition -> permittedDirections(definition).allows(sourceRoot, relationType, targetRoot))
                .orElse(false);
    }

    /** Match directed evidence and extension-provided endpoints against the exact catalogue used for this build. */
    public static boolean allowsArchitectureRelation(String sourceId, String sourceRoot, String relationType,
                                                     String targetId, String targetRoot) {
        var policy = CURRENT.get();
        if (policy != null && policy.admbw) {
            var catalogue = FrozenCatalogueContext.current();
            if (catalogue == null || !Objects.equals(sourceRoot, catalogue.rootOf(sourceId))
                    || !Objects.equals(targetRoot, catalogue.rootOf(targetId))) return false;
        }
        return allowsArchitectureRelation(sourceRoot, relationType, targetRoot);
    }

    @Override public void close() {
        if (closed) return;
        if (CURRENT.get() != this) throw new IllegalStateException("Analysis profile scopes must close in order on their owner thread");
        if (previous == null) CURRENT.remove();
        else CURRENT.set(previous);
        closed = true;
    }
}
