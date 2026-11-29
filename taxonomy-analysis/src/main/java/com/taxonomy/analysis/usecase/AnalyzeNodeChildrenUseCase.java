package com.taxonomy.analysis.usecase;

import com.taxonomy.analysis.service.LlmService;
import com.taxonomy.catalog.model.TaxonomyNode;
import com.taxonomy.catalog.service.TaxonomyService;
import com.taxonomy.dto.LlmCallDetail;
import org.springframework.stereotype.Service;

import java.util.List;

/** Application use case for interactive, one-level taxonomy analysis. */
@Service
public class AnalyzeNodeChildrenUseCase {

    private final TaxonomyService taxonomyService;
    private final LlmService llmService;

    public AnalyzeNodeChildrenUseCase(TaxonomyService taxonomyService, LlmService llmService) {
        this.taxonomyService = taxonomyService;
        this.llmService = llmService;
    }

    public AnalyzeNodeChildrenResult analyze(AnalyzeNodeChildrenCommand command) {
        return analyze(command, taxonomyService.getChildrenOf(command.parentCode()));
    }

    public AnalyzeNodeChildrenResult analyze(AnalyzeNodeChildrenCommand command, List<TaxonomyNode> children) {
        var length = com.taxonomy.analysis.service.AnalysisReasonContext.effective(llmService.resolveAnalysisReasonLength(null));
        var language = com.taxonomy.analysis.service.AnalysisLanguageContext.resolveCurrentRequest(null);
        try (var reasons = com.taxonomy.analysis.service.AnalysisReasonContext.open(length);
             var languageScope = com.taxonomy.analysis.service.AnalysisLanguageContext.open(language)) {
        if (children.isEmpty()) {
            return AnalyzeNodeChildrenResult.empty().withAnalysisReasonLength(length).withAnalysisLanguage(language);
        }
        LlmCallDetail detail = llmService.analyzeSingleBatchDetailed(
                command.businessText(), children, command.parentScore());
        return new AnalyzeNodeChildrenResult(
                detail.getScores(),
                detail.getReasons(),
                detail.getPrompt(),
                detail.getRawResponse(),
                detail.getProvider(),
                detail.getDurationMs(),
                detail.getError(), null, null, length, language, detail.getNodeAssessments(), detail.getSiblingAssessmentReviews());
        }
    }
}
