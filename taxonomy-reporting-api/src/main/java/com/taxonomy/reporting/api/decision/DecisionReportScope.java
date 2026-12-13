package com.taxonomy.reporting.api.decision;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.taxonomy.reporting.api.document.DecisionTreeOverview;
import com.taxonomy.dto.AnalysisCoverage;
import com.taxonomy.dto.AnalysisScope;
import com.taxonomy.dto.AnalysisModelBinding;
import com.taxonomy.dto.AnalysisReasonLength;
import java.util.*;

/** Recorded source scope and an independent, reproducible report selection. */
public record DecisionReportScope(AnalysisScope analysisScope, AnalysisCoverage analysisCoverage,
        List<Root> availableRoots, Set<String> reportRoots,
        @JsonIgnore Set<String> selectedNodeCodes, DecisionTreeOverview decisionTree,
        DecisionReportOptions options, boolean analysisComplete, boolean selectionComplete,
        @JsonIgnore String scoreSemanticsFingerprint, Map<String, String> recordedReasons,
        AnalysisReasonLength analysisReasonLength,
        @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
        AnalysisModelBinding modelBinding) {
    public record Root(String code, String title, boolean inAnalysisScope) {}

    public DecisionReportScope {
        availableRoots = List.copyOf(availableRoots);
        reportRoots = Collections.unmodifiableSet(new LinkedHashSet<>(reportRoots));
        Objects.requireNonNull(decisionTree);
        // The internal source index is deliberately absent from exported JSON. Rebuild
        // its evidence subset on reload; an empty fallback would disable score filtering.
        selectedNodeCodes = selectedNodeCodes == null
                ? Set.copyOf(decisionTree.rows().stream().map(DecisionTreeOverview.DecisionTreeRow::code).toList())
                : Set.copyOf(selectedNodeCodes);
        recordedReasons = recordedReasons == null ? Map.of() : Collections.unmodifiableMap(new TreeMap<>(recordedReasons));
        options = options == null ? DecisionReportOptions.full() : options;
    }

    public DecisionReportScope(AnalysisScope analysisScope, AnalysisCoverage analysisCoverage,
            List<Root> availableRoots, Set<String> reportRoots, Set<String> selectedNodeCodes,
            DecisionTreeOverview decisionTree, DecisionReportOptions options, boolean analysisComplete,
            boolean selectionComplete, String fingerprint, Map<String,String> reasons, AnalysisReasonLength length) {
        this(analysisScope, analysisCoverage, availableRoots, reportRoots, selectedNodeCodes, decisionTree,
                options, analysisComplete, selectionComplete, fingerprint, reasons, length, null);
    }

    public DecisionReportScope withModelBinding(AnalysisModelBinding binding) {
        return new DecisionReportScope(analysisScope, analysisCoverage, availableRoots, reportRoots, selectedNodeCodes,
                decisionTree, options, analysisComplete, selectionComplete, scoreSemanticsFingerprint,
                recordedReasons, analysisReasonLength, binding);
    }

    public DecisionReportScope(AnalysisScope analysisScope, AnalysisCoverage analysisCoverage,
            List<Root> availableRoots, Set<String> reportRoots, Set<String> selectedNodeCodes,
            DecisionTreeOverview decisionTree, DecisionReportOptions options,
            boolean analysisComplete, boolean selectionComplete, String scoreSemanticsFingerprint,
            Map<String, String> recordedReasons) {
        this(analysisScope, analysisCoverage, availableRoots, reportRoots, selectedNodeCodes, decisionTree,
                options, analysisComplete, selectionComplete, scoreSemanticsFingerprint, recordedReasons, null);
    }

    public DecisionReportScope(AnalysisScope analysisScope, AnalysisCoverage analysisCoverage,
            List<Root> availableRoots, Set<String> reportRoots, Set<String> selectedNodeCodes,
            DecisionTreeOverview decisionTree, DecisionReportOptions options,
            boolean analysisComplete, boolean selectionComplete) {
        this(analysisScope, analysisCoverage, availableRoots, reportRoots, selectedNodeCodes, decisionTree,
                options, analysisComplete, selectionComplete, null, Map.of());
    }

    public DecisionReportScope withScoreSemanticsFingerprint(String fingerprint) {
        return new DecisionReportScope(analysisScope, analysisCoverage, availableRoots, reportRoots,
                selectedNodeCodes, decisionTree, options, analysisComplete, selectionComplete, fingerprint, recordedReasons, analysisReasonLength, modelBinding);
    }

    public DecisionReportScope withRecordedReasons(Map<String, String> reasons) {
        return new DecisionReportScope(analysisScope, analysisCoverage, availableRoots, reportRoots,
                selectedNodeCodes, decisionTree, options, analysisComplete, selectionComplete, scoreSemanticsFingerprint, reasons, analysisReasonLength, modelBinding);
    }

    public DecisionReportScope withOptions(DecisionReportOptions presentation) {
        return new DecisionReportScope(analysisScope, analysisCoverage, availableRoots, reportRoots,
                selectedNodeCodes, decisionTree, presentation, analysisComplete, selectionComplete,
                scoreSemanticsFingerprint, recordedReasons, analysisReasonLength, modelBinding);
    }

    public DecisionReportScope withAnalysisReasonLength(AnalysisReasonLength length) {
        return new DecisionReportScope(analysisScope, analysisCoverage, availableRoots, reportRoots,
                selectedNodeCodes, decisionTree, options, analysisComplete, selectionComplete,
                scoreSemanticsFingerprint, recordedReasons, length, modelBinding);
    }

    public static DecisionReportScope legacy(List<DecisionRationaleReport.DecisionChapter> chapters) {
        var tree = LegacyDecisionTree.from(chapters);
        return new DecisionReportScope(null, null, List.of(), Set.of(), Set.of(), tree,
                DecisionReportOptions.full(), false, false);
    }

    public DecisionReportScope withCoverage(AnalysisCoverage coverage) {
        return new DecisionReportScope(analysisScope, coverage, availableRoots, reportRoots, selectedNodeCodes,
                decisionTree, options, analysisComplete && (decisionTree.candidateReview() != null || coverage == null || !coverage.hasOpenEvaluations()),
                selectionComplete, scoreSemanticsFingerprint, recordedReasons, analysisReasonLength, modelBinding);
    }
}
