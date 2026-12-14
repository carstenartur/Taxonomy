package com.taxonomy.dto;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Bundles all architecture analysis results into a single exportable report.
 * This DTO aggregates data from existing services:
 * {@link RequirementArchitectureView}, {@link GapAnalysisView},
 * {@link PatternDetectionView}, {@link ArchitectureRecommendation},
 * and provisional {@link RelationProposalDto}s.
 */
public class ArchitectureReport {
    private FunctionalDesign functionalDesign;
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    public FunctionalDesign getFunctionalDesign() { return functionalDesign; }
    public void setFunctionalDesign(FunctionalDesign value) { functionalDesign = value; }

    private RequirementEvidenceRegister requirementEvidence;
    public RequirementEvidenceRegister getRequirementEvidence() { return requirementEvidence; }
    public void setRequirementEvidence(RequirementEvidenceRegister value) { requirementEvidence = value; }


    /** Model, catalogue, scope and profile recorded by the retained analysis. */
    private AnalysisModelBinding modelBinding;
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    public AnalysisModelBinding getModelBinding() { return modelBinding; }
    public void setModelBinding(AnalysisModelBinding value) { modelBinding = value; }

    private Long requirementVersionId;
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    public Long getRequirementVersionId() { return requirementVersionId; }
    public void setRequirementVersionId(Long value) { requirementVersionId = value; }

    private AnalysisScope analysisScope;
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    public AnalysisScope getAnalysisScope() { return analysisScope; }
    public void setAnalysisScope(AnalysisScope value) { analysisScope = value; }

    private String businessText;
    private Instant generatedAt;
    private Map<String, Double> scores;
    private Map<String, String> nodeReasons;
    private String languageTag;
    private List<String> analysisNotes = List.of();

    /** Qualifications and open questions supplied with a retained partial report. */
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_EMPTY)
    public List<String> getAnalysisNotes() { return analysisNotes; }
    public void setAnalysisNotes(List<String> value) { analysisNotes = value == null ? List.of() : List.copyOf(value); }
    private Map<String, List<RequirementNodeAssessment>> nodeAssessments = Map.of();

    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_EMPTY)
    public Map<String, List<RequirementNodeAssessment>> getNodeAssessments() { return nodeAssessments; }

    public void setNodeAssessments(Map<String, List<RequirementNodeAssessment>> values) {
        nodeAssessments = RequirementNodeAssessment.immutableMap(values);
    }

    private List<SiblingAssessmentReview> siblingAssessmentReviews = List.of();
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_EMPTY)
    public List<SiblingAssessmentReview> getSiblingAssessmentReviews() { return siblingAssessmentReviews; }
    public void setSiblingAssessmentReviews(List<SiblingAssessmentReview> reviews) {
        siblingAssessmentReviews = reviews == null ? List.of() : reviews.stream().distinct().toList();
    }

    private AnalysisCoverage analysisCoverage;
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    public AnalysisCoverage getAnalysisCoverage() {
        return analysisCoverage != null || architectureView == null ? analysisCoverage : architectureView.getAnalysisCoverage();
    }
    public void setAnalysisCoverage(AnalysisCoverage value) { analysisCoverage = value; }

    private RequirementArchitectureView architectureView;
    private GapAnalysisView gapAnalysis;
    private PatternDetectionView patternDetection;
    private ArchitectureRecommendation recommendation;
    /** Retained completion/partial/skipped semantics, absent for a legacy recomputed report. */
    private AnalysisCopilotResult copilot;
    private List<RelationProposalDto> pendingProposals = new ArrayList<>();
    private String mermaidDiagram;

    /** Git commit provenance and projection/index freshness metadata. */
    private ViewContext viewContext;

    public ArchitectureReport() {
        this.generatedAt = Instant.now();
    }

    // ── Getters / Setters ─────────────────────────────────────────────────────

    public String getBusinessText() { return businessText; }
    public void setBusinessText(String businessText) { this.businessText = businessText; }

    public Instant getGeneratedAt() { return generatedAt; }
    public void setGeneratedAt(Instant generatedAt) { this.generatedAt = generatedAt; }

    public Map<String, Double> getScores() { return scores; }
    public void setScores(Map<String, Double> scores) { this.scores = scores; }

    /** Recorded explanations, keyed by original node code. */
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_EMPTY)
    public Map<String, String> getNodeReasons() { return nodeReasons; }
    public void setNodeReasons(Map<String, String> value) {
        nodeReasons = value == null ? null : Collections.unmodifiableMap(new LinkedHashMap<>(value));
    }

    /** Recorded analysis content language. Missing historical language stays absent. */
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    public String getLanguageTag() { return languageTag; }
    public void setLanguageTag(String value) { languageTag = value; }

    private boolean candidateReview;

    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_DEFAULT)
    public boolean isCandidateReview() { return candidateReview; }
    public void setCandidateReview(boolean candidateReview) { this.candidateReview = candidateReview; }

    public RequirementArchitectureView getArchitectureView() { return architectureView; }
    public void setArchitectureView(RequirementArchitectureView architectureView) { this.architectureView = architectureView; }

    public GapAnalysisView getGapAnalysis() { return gapAnalysis; }
    public void setGapAnalysis(GapAnalysisView gapAnalysis) { this.gapAnalysis = gapAnalysis; }

    public PatternDetectionView getPatternDetection() { return patternDetection; }
    public void setPatternDetection(PatternDetectionView patternDetection) { this.patternDetection = patternDetection; }

    public ArchitectureRecommendation getRecommendation() { return recommendation; }
    public void setRecommendation(ArchitectureRecommendation recommendation) { this.recommendation = recommendation; }

    public AnalysisCopilotResult getCopilot() { return copilot; }
    public void setCopilot(AnalysisCopilotResult copilot) { this.copilot = copilot; }

    public List<RelationProposalDto> getPendingProposals() { return pendingProposals; }
    public void setPendingProposals(List<RelationProposalDto> pendingProposals) { this.pendingProposals = pendingProposals; }

    public String getMermaidDiagram() { return mermaidDiagram; }
    public void setMermaidDiagram(String mermaidDiagram) { this.mermaidDiagram = mermaidDiagram; }

    public ViewContext getViewContext() { return viewContext; }
    public void setViewContext(ViewContext viewContext) { this.viewContext = viewContext; }
}
