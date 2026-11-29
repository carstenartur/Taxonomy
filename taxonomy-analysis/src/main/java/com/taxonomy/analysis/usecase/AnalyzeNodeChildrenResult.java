package com.taxonomy.analysis.usecase;

import java.util.List;
import java.util.Map;
import com.taxonomy.dto.RequirementNodeAssessment;
import com.taxonomy.dto.AnalysisReasonLength;
import com.taxonomy.dto.SiblingAssessmentReview;

/** Stable response contract for one interactive child-node evaluation. */
public record AnalyzeNodeChildrenResult(
        Map<String, Double> scores,
        Map<String, String> reasons,
        String prompt,
        String rawResponse,
        String provider,
        long durationMs,
        String error,
        String analysisOperationId,
        String analysisProviderId,
        AnalysisReasonLength analysisReasonLength,
        com.taxonomy.dto.AnalysisLanguage analysisLanguage,
        Map<String, List<RequirementNodeAssessment>> nodeAssessments,
        List<SiblingAssessmentReview> siblingAssessmentReviews) {

    public AnalyzeNodeChildrenResult {
        scores = scores == null ? Map.of() : Map.copyOf(scores);
        reasons = reasons == null ? Map.of() : Map.copyOf(reasons);
        nodeAssessments = RequirementNodeAssessment.immutableMap(nodeAssessments);
        siblingAssessmentReviews = siblingAssessmentReviews == null ? List.of() : siblingAssessmentReviews.stream().distinct().toList();
        prompt = prompt == null ? "" : prompt;
        rawResponse = rawResponse == null ? "" : rawResponse;
        provider = provider == null ? "" : provider;
    }

    public AnalyzeNodeChildrenResult(Map<String, Double> scores, Map<String, String> reasons, String prompt,
                                     String rawResponse, String provider, long durationMs, String error,
                                     String analysisOperationId, String analysisProviderId, AnalysisReasonLength length,
                                     com.taxonomy.dto.AnalysisLanguage language,
                                     Map<String, List<RequirementNodeAssessment>> nodeAssessments) {
        this(scores, reasons, prompt, rawResponse, provider, durationMs, error, analysisOperationId, analysisProviderId,
                length, language, nodeAssessments, List.of());
    }

    public AnalyzeNodeChildrenResult(Map<String, Double> scores, Map<String, String> reasons, String prompt,
                                     String rawResponse, String provider, long durationMs, String error,
                                     String analysisOperationId, String analysisProviderId, AnalysisReasonLength length,
                                     com.taxonomy.dto.AnalysisLanguage language) {
        this(scores, reasons, prompt, rawResponse, provider, durationMs, error,
                analysisOperationId, analysisProviderId, length, language, Map.of());
    }

    public AnalyzeNodeChildrenResult(Map<String, Double> scores, Map<String, String> reasons, String prompt,
                                     String rawResponse, String provider, long durationMs, String error,
                                     String analysisOperationId, String analysisProviderId) {
        this(scores, reasons, prompt, rawResponse, provider, durationMs, error,
                analysisOperationId, analysisProviderId, null);
    }

    public AnalyzeNodeChildrenResult(Map<String, Double> scores, Map<String, String> reasons, String prompt,
                                     String rawResponse, String provider, long durationMs, String error,
                                     String analysisOperationId, String analysisProviderId, AnalysisReasonLength length) {
        this(scores, reasons, prompt, rawResponse, provider, durationMs, error,
                analysisOperationId, analysisProviderId, length, null);
    }

    public AnalyzeNodeChildrenResult withAnalysisLanguage(com.taxonomy.dto.AnalysisLanguage language) {
        return new AnalyzeNodeChildrenResult(scores, reasons, prompt, rawResponse, provider, durationMs, error,
                analysisOperationId, analysisProviderId, analysisReasonLength, language, nodeAssessments, siblingAssessmentReviews);
    }

    public AnalyzeNodeChildrenResult withAnalysisReasonLength(AnalysisReasonLength length) {
        return new AnalyzeNodeChildrenResult(scores, reasons, prompt, rawResponse, provider, durationMs, error,
                analysisOperationId, analysisProviderId, length, analysisLanguage, nodeAssessments, siblingAssessmentReviews);
    }

    public AnalyzeNodeChildrenResult(Map<String, Double> scores, Map<String, String> reasons, String prompt,
                                     String rawResponse, String provider, long durationMs, String error) {
        this(scores, reasons, prompt, rawResponse, provider, durationMs, error, null, null);
    }

    public AnalyzeNodeChildrenResult withFollowUpContext(String operationId, String providerId) {
        return new AnalyzeNodeChildrenResult(scores, reasons, prompt, rawResponse, provider, durationMs, error,
                operationId, providerId, analysisReasonLength, analysisLanguage, nodeAssessments, siblingAssessmentReviews);
    }

    public static AnalyzeNodeChildrenResult empty() {
        return new AnalyzeNodeChildrenResult(
                Map.of(), Map.of(), "", "", "", 0L, null);
    }
}
