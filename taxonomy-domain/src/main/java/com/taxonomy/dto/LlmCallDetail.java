package com.taxonomy.dto;

import java.util.List;
import java.util.Map;

/**
 * Captures details of a single LLM API call: the prompt sent, the raw text response,
 * parsed scores, reasons per node, provider name, call duration, and any discrepancy.
 */
public class LlmCallDetail {

    private Map<String, Double> scores;
    private Map<String, List<RequirementNodeAssessment>> nodeAssessments = Map.of();
    private Map<String, String> reasons;
    private Map<String, Double> assessedProductScores = Map.of();
    private String prompt;
    private String rawResponse;
    private String provider;
    private long durationMs;
    private String error;
    private TaxonomyDiscrepancy discrepancy;
    private Map<String, RootAssessment> rootAssessments = Map.of();
    private DerivedRelationEvidence derivedRelationEvidence;

    /** Identifies the original retained exchange behind a separately adopted logical decision. */
    public record DerivedRelationEvidence(String parentQuestionKey, String parentResponseDigest) {
        public DerivedRelationEvidence {
            if (parentQuestionKey == null || !parentQuestionKey.matches("R[a-f0-9]{63}")
                    || parentResponseDigest == null || !parentResponseDigest.matches("[a-f0-9]{64}"))
                throw new IllegalArgumentException("Derived relation evidence requires exact parent identities");
        }
    }

    public LlmCallDetail() {}

    public Map<String, Double> getScores() { return scores; }
    public void setScores(Map<String, ? extends Number> scores) { this.scores = scores == null ? null : new java.util.LinkedHashMap<>(AnalysisScoreSemantics.normalizeScores(scores)); }

    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_EMPTY)
    public Map<String, Double> getAssessedProductScores() { return assessedProductScores; }

    public void setAssessedProductScores(Map<String, Double> scores) {
        assessedProductScores = Map.copyOf(AnalysisScoreSemantics.normalizeScores(scores));
    }

    private List<SiblingAssessmentReview> siblingAssessmentReviews = List.of();

    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_EMPTY)
    public List<SiblingAssessmentReview> getSiblingAssessmentReviews() { return siblingAssessmentReviews; }
    public void setSiblingAssessmentReviews(List<SiblingAssessmentReview> reviews) {
        siblingAssessmentReviews = reviews == null ? List.of() : reviews.stream().distinct().toList();
    }

    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_EMPTY)
    public Map<String, List<RequirementNodeAssessment>> getNodeAssessments() { return nodeAssessments; }

    public void setNodeAssessments(Map<String, List<RequirementNodeAssessment>> values) {
        nodeAssessments = RequirementNodeAssessment.immutableMap(values);
    }

    public Map<String, String> getReasons() { return reasons; }
    public void setReasons(Map<String, String> reasons) { this.reasons = reasons; }

    public String getPrompt() { return prompt; }
    public void setPrompt(String prompt) { this.prompt = prompt; }

    public String getRawResponse() { return rawResponse; }
    public void setRawResponse(String rawResponse) { this.rawResponse = rawResponse; }

    public String getProvider() { return provider; }
    public void setProvider(String provider) { this.provider = provider; }

    public long getDurationMs() { return durationMs; }
    public void setDurationMs(long durationMs) { this.durationMs = durationMs; }

    public String getError() { return error; }
    public void setError(String error) { this.error = error; }

    public TaxonomyDiscrepancy getDiscrepancy() { return discrepancy; }
    public void setDiscrepancy(TaxonomyDiscrepancy discrepancy) { this.discrepancy = discrepancy; }

    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    public DerivedRelationEvidence getDerivedRelationEvidence() { return derivedRelationEvidence; }
    public void setDerivedRelationEvidence(DerivedRelationEvidence evidence) { derivedRelationEvidence = evidence; }

    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_EMPTY)
    public Map<String, RootAssessment> getRootAssessments() { return rootAssessments; }

    public void setRootAssessments(Map<String, RootAssessment> values) {
        if (values == null || values.isEmpty()) { rootAssessments = Map.of(); return; }
        if (values.entrySet().stream().anyMatch(entry -> entry.getKey() == null || entry.getKey().isBlank()
                || entry.getKey().length() > 256 || entry.getValue() == null))
            throw new IllegalArgumentException("Root assessment evidence requires bounded identities and valid decisions");
        rootAssessments = java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(values));
    }
}
