package com.taxonomy.architecture.service;

import com.taxonomy.catalog.definition.RetainedCatalogueDefinitions;
import com.taxonomy.catalog.provenance.CatalogueSourceJournal;
import com.taxonomy.catalog.relations.CatalogueDefinitionFingerprint;
import com.taxonomy.catalog.snapshot.ArchitectureGuidanceProfiles;
import com.taxonomy.catalog.snapshot.FrozenCatalogueContext;
import com.taxonomy.catalog.snapshot.RootCatalogueSnapshot;
import com.taxonomy.dsl.model.CatalogueDefinition;
import com.taxonomy.dto.AnalysisResult;
import com.taxonomy.dto.FunctionalDesign;
import com.taxonomy.dto.RequirementArchitectureView;
import java.nio.charset.StandardCharsets;
import org.springframework.stereotype.Service;

/** Binds the advisory profile to the same edition as the graph. Retained work never consults live inputs. */
@Service
public class ArchitectureGuidanceService {
    private final CatalogueSourceJournal sources;
    private final RetainedCatalogueDefinitions definitions;
    private final GuidanceProfile profile = GuidanceProfile.load(ArchitectureGuidanceProfiles.DEFAULT_RESOURCE);

    public ArchitectureGuidanceService(CatalogueSourceJournal sources, RetainedCatalogueDefinitions definitions) {
        this.sources = sources;
        this.definitions = definitions;
    }

    /** Rebind after partial projection, scope checks and business design retention, before persistence. */
    public void captureGuidance(AnalysisResult result, RootCatalogueSnapshot retained) {
        var view = result.getArchitectureView();
        if (view == null) return;
        String detail = result.getErrorMessage();
        if (result.hasCandidateReview() || "CANCELLED".equals(result.getStatus())
                || detail != null && (detail.startsWith("MEMORY_PRESSURE:") || detail.startsWith("CANCELLED:"))) {
            view.setGuidance(null);
            return;
        }
        capture(view, result.getFunctionalDesign(), retained);
    }

    public void finishGuidance(AnalysisResult result, FunctionalDesign previous) {
        if (!result.hasCandidateReview()) {
            finishDesign(result.getArchitectureView(), previous, result.getFunctionalDesign());
        }
    }

    /** Project enrichment may finish a proposal after the frozen catalogue scope was closed. */
    void finishDesign(RequirementArchitectureView view, FunctionalDesign previous, FunctionalDesign current) {
        if (view == null || view.getGuidance() == null || java.util.Objects.equals(previous, current)) return;
        var saved = com.taxonomy.dto.ArchitectureGuidance.validated(view, previous);
        if (saved == null || !profile.digest().equals(saved.profileSha256())
                || !GuidanceProjection.VERSION.equals(saved.evaluatorVersion())) {
            view.setGuidance(null);
            return;
        }
        view.setGuidance(GuidanceProjection.evaluate(profile, saved.catalogueFingerprint(), view, current));
    }

    public void capture(RequirementArchitectureView view, FunctionalDesign design, RootCatalogueSnapshot retained) {
        if (view == null) return;
        view.setGuidance(null);
        if (!GuidanceProjection.eligible(view)) return;
        var frozen = FrozenCatalogueContext.current();
        var generation = retained != null ? retained.catalogueProvenance()
                : frozen == null ? sources.current() : frozen.catalogueProvenance();
        if (!CatalogueDefinitionFingerprint.supportsStandardEdition(
                profile.workbook(), generation, CatalogueDefinition.standard())) return;
        CatalogueDefinition definition;
        if (retained != null) {
            definition = retained.catalogueDefinition() == null
                    ? CatalogueDefinition.standard() : retained.catalogueDefinition().definition();
        } else {
            definition = frozen == null ? definitions.forGeneration(generation) : frozen.definition();
        }
        String fingerprint = CatalogueDefinitionFingerprint.of(definition);
        if (!fingerprint.equals(profile.definition())
                || !CatalogueDefinitionFingerprint.supportsStandardEdition(profile.workbook(), generation, definition)) return;
        String catalogue = GuidanceProfile.sha256((generation.id() + "|" + generation.workbook() + "|"
                + generation.overlay() + "|" + generation.relations() + "|" + fingerprint).getBytes(StandardCharsets.UTF_8));
        var result = GuidanceProjection.evaluate(profile, catalogue, view, design);
        if (retained != null || frozen != null || sources.isCurrent(generation.id())) view.setGuidance(result);
    }
}
