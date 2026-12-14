package com.taxonomy.analysis.service;

import com.taxonomy.dto.SiblingAssessmentReview;
import com.taxonomy.dto.AnalysisResult;
import com.taxonomy.dto.LlmCallDetail;
import com.taxonomy.dto.RequirementNodeAssessment;
import com.taxonomy.dto.TaxonomyDiscrepancy;
import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;

/** Cooperative stop at a call boundary, never recovery from OutOfMemoryError. */
public final class AnalysisStoppedException extends RuntimeException {
    public enum Reason {
        CANCELLED, MEMORY_PRESSURE, TIME_LIMIT, CALL_BUDGET, AWAITING_DECISION;

        public boolean matches(String diagnostic) {
            return name().equals(diagnostic) || diagnostic != null && diagnostic.startsWith(name() + ":");
        }
    }

    /** Distributed work can record a bare stop code, local work also records its explanation. */
    public static String primaryRelationDiagnostic(String stopReason, String searchSummary) {
        // A bare CALL_BUDGET also names the existing relation allocation boundary. Keep
        // its progress summary; a null summary still normalizes old saved attempt diagnostics.
        if (Reason.CALL_BUDGET.name().equals(stopReason) && searchSummary != null) return searchSummary;
        for (Reason reason : Reason.values()) {
            if (reason.matches(stopReason)) {
                return reason.name().equals(stopReason) ? stopMessage(reason) : stopReason;
            }
        }
        return searchSummary;
    }

    private final Reason reason;
    private AnalysisResult partialResult;
    private LlmCallDetail completedCallEvidence;
    public AnalysisResult partialResult() { return partialResult; }
    public AnalysisStoppedException withPartialResult(AnalysisResult result) {
        partialResult = result;
        return this;
    }
    public LlmCallDetail completedCallEvidence() { return completedCallEvidence; }
    public AnalysisStoppedException withCompletedCall(LlmCallDetail detail) {
        completedCallEvidence = detail;
        return detail.getError() == null || detail.getError().isBlank()
                || RootAssessmentEvidence.isClarification(detail) ? withPartial(detail) : this;
    }
    private final List<SiblingAssessmentReview> partialSiblingReviews = new ArrayList<>();
    public List<SiblingAssessmentReview> partialSiblingReviews() { return List.copyOf(partialSiblingReviews); }
    private final Map<String, Double> partialScores = new LinkedHashMap<>();
    private final Map<String, List<RequirementNodeAssessment>> partialNodeAssessments = new LinkedHashMap<>();
    private final Map<String, String> partialReasons = new LinkedHashMap<>();
    private final List<TaxonomyDiscrepancy> partialDiscrepancies = new ArrayList<>();

    public AnalysisStoppedException(Reason reason) {
        super(stopMessage(reason));
        this.reason = reason;
    }

    private static String stopMessage(Reason reason) {
        return reason + ": analysis stopped before starting further work; completed results are retained.";
    }

    public Reason reason() { return reason; }
    public Map<String, Double> partialScores() { return partialScores; }
    public Map<String, String> partialReasons() { return partialReasons; }
    public Map<String, List<RequirementNodeAssessment>> partialNodeAssessments() {
        return RequirementNodeAssessment.immutableMap(partialNodeAssessments);
    }
    public List<TaxonomyDiscrepancy> partialDiscrepancies() { return List.copyOf(partialDiscrepancies); }

    public AnalysisStoppedException withPartial(LlmCallDetail detail) {
        if (detail.getScores() != null) detail.getScores().forEach(partialScores::putIfAbsent);
        detail.getNodeAssessments().forEach(partialNodeAssessments::putIfAbsent);
        partialSiblingReviews.addAll(detail.getSiblingAssessmentReviews());
        if (detail.getReasons() != null) detail.getReasons().forEach(partialReasons::putIfAbsent);
        if (detail.getDiscrepancy() != null && !partialDiscrepancies.contains(detail.getDiscrepancy())) {
            partialDiscrepancies.add(detail.getDiscrepancy());
        }
        return this;
    }
}
