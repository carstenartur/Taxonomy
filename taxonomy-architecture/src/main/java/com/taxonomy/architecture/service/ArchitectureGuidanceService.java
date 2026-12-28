package com.taxonomy.architecture.service;

import com.taxonomy.catalog.snapshot.ArchitectureGuidanceProfiles;
import com.taxonomy.catalog.snapshot.RootCatalogueSnapshot;
import com.taxonomy.dto.AnalysisResult;
import com.taxonomy.dto.FunctionalDesign;
import com.taxonomy.dto.RequirementArchitectureView;
import org.springframework.stereotype.Service;

/** Binds the advisory profile to the same edition as the graph. Retained work never consults live inputs. */
@Service
public class ArchitectureGuidanceService {
    private final ArchitectureGuidanceProfiles profiles;
    private final GuidanceProfile profile = GuidanceProfile.load(ArchitectureGuidanceProfiles.DEFAULT_RESOURCE);

    public ArchitectureGuidanceService(ArchitectureGuidanceProfiles profiles) {
        this.profiles = profiles;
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
        view.setGuidance(profiles.evaluate(profile.workbook(), profile.definition(), retained,
                fingerprint -> GuidanceProjection.evaluate(profile, fingerprint, view, design)));
    }
}
