package com.taxonomy.architecture.service;

import com.taxonomy.architecture.pipeline.ArchitectureViewContext;
import com.taxonomy.architecture.pipeline.ArchitectureViewPipeline;
import com.taxonomy.catalog.snapshot.RootCatalogueSnapshot;
import com.taxonomy.dto.AnalysisResult;
import com.taxonomy.dto.RelationHypothesisDto;
import com.taxonomy.dto.RequirementArchitectureView;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;

/**
 * Builds a {@link RequirementArchitectureView} from analysis scores and
 * persisted taxonomy relations.
 *
 * <p>This class is the stable public facade for the architecture-view pipeline.
 * All construction logic is delegated to {@link ArchitectureViewPipeline} and
 * the step classes in {@code com.taxonomy.architecture.pipeline}.
 */
@Service
public class RequirementArchitectureViewService {

    private final ArchitectureViewPipeline pipeline;
    private final ArchitectureGuidanceService guidance;

    @Autowired
    public RequirementArchitectureViewService(ArchitectureViewPipeline pipeline, ArchitectureGuidanceService guidance) {
        this.pipeline = pipeline;
        this.guidance = guidance;
    }

    public RequirementArchitectureViewService(ArchitectureViewPipeline pipeline) {
        this(pipeline, null);
    }

    /** Rebind after partial projection, scope checks and business design retention, before persistence. */
    public void captureGuidance(AnalysisResult result, RootCatalogueSnapshot retained) {
        var view = result.getArchitectureView();
        if (view == null) return;
        if (result.hasCandidateReview()) {
            view.setGuidance(null);
            return;
        }
        if (guidance != null) guidance.capture(view, result.getFunctionalDesign(), retained);
    }

    public void finishGuidance(AnalysisResult result, com.taxonomy.dto.FunctionalDesign previous) {
        if (guidance != null && !result.hasCandidateReview()) {
            guidance.finishDesign(result.getArchitectureView(), previous, result.getFunctionalDesign());
        }
    }

    private RequirementArchitectureView assessed(RequirementArchitectureView view) {
        if (guidance != null) guidance.capture(view, null, null);
        return view;
    }

    /** Projects only requirement-scoped evidence; does not read or mutate catalogue relations. */
    public RequirementArchitectureView buildFromEvidence(Map<String,Double> scores, int maxNodes,
                                                         com.taxonomy.dto.RelationSearchReport report,
                                                         String originalRequirement) {
        return buildFromEvidence(scores, Map.of(), maxNodes, report, originalRequirement);
    }

    /** Keeps original assessment provenance separate from comparable effective relevance. */
    public RequirementArchitectureView buildFromEvidence(Map<String,Double> effectiveScores,
            Map<String,com.taxonomy.dto.AnalysisScoreDetail> scoreDetails, int maxNodes,
            com.taxonomy.dto.RelationSearchReport report, String originalRequirement) {
        return assessed(pipeline.projectEvidence(report, effectiveScores, scoreDetails, maxNodes, originalRequirement));
    }

    /** Applies known navigation-only identities from the retained catalogue before selecting concrete evidence. */
    public RequirementArchitectureView buildFromEvidence(Map<String,Double> effectiveScores,
            Map<String,com.taxonomy.dto.AnalysisScoreDetail> scoreDetails, int maxNodes,
            com.taxonomy.dto.RelationSearchReport report, java.util.Set<String> navigationContext,
            String originalRequirement) {
        return assessed(pipeline.projectEvidence(report, effectiveScores, scoreDetails, maxNodes, navigationContext, originalRequirement));
    }

    /**
     * Builds the architecture view from analysis scores (without provisional relations).
     *
     * @param scores               map of nodeCode → integer score (0–100) from the LLM analysis
     * @param businessText         the original business requirement text, retained for working-view handoff
     * @param maxArchitectureNodes maximum number of elements to include (0 = no limit)
     * @return the architecture view, or an empty view with a note if no anchors are found
     */
    @Transactional(readOnly = true)
    public RequirementArchitectureView build(Map<String, Double> scores, String businessText,
                                             int maxArchitectureNodes) {
        return build(scores, businessText, maxArchitectureNodes, null);
    }

    /**
     * Builds the architecture view from analysis scores, optionally using
     * provisional relation hypotheses as virtual edges for relevance propagation
     * when no confirmed relations exist.
     *
     * @param scores               map of nodeCode → integer score (0–100) from the LLM analysis
     * @param businessText         the original business requirement text, retained for working-view handoff
     * @param maxArchitectureNodes maximum number of elements to include (0 = no limit)
     * @param provisionalRelations optional list of AI-suggested relation hypotheses
     * @return the architecture view, or an empty view with a note if no anchors are found
     */
    @Transactional(readOnly = true)
    public RequirementArchitectureView build(Map<String, Double> scores, String businessText,
                                             int maxArchitectureNodes,
                                             List<RelationHypothesisDto> provisionalRelations) {
        if (scores == null || scores.isEmpty()) {
            RequirementArchitectureView view = new RequirementArchitectureView();
            view.setOriginalRequirementText(businessText);
            view.getNotes().add("No scores available; architecture view cannot be built.");
            return view;
        }

        ArchitectureViewContext ctx = new ArchitectureViewContext(
                scores, businessText, maxArchitectureNodes, provisionalRelations);
        RequirementArchitectureView view = pipeline.execute(ctx);
        view.setOriginalRequirementText(businessText);
        return assessed(view);
    }
}
