package com.taxonomy.analysis.usecase;

import com.taxonomy.analysis.service.AnalysisFollowUpProviders;
import com.taxonomy.analysis.service.AnalysisLanguageContext;
import com.taxonomy.analysis.service.AnalysisReasonContext;
import com.taxonomy.analysis.service.AnalysisRuntimeSettings;
import com.taxonomy.dto.AnalysisLanguage;
import com.taxonomy.dto.CatalogueAnalysisPreview;
import org.springframework.stereotype.Service;

import java.util.Map;

/** One explicit LLM explanation for a live preview node, without starting or replacing a full analysis. */
@Service
@org.springframework.context.annotation.Lazy
public class JustifyPreviewNodeUseCase {
    public record Request(CatalogueAnalysisPreview.Request preview, String nodeCode, String expectedCatalogueRevision,
                          String provider, AnalysisLanguage analysisLanguage) { }

    private final PreviewRequirementUseCase previews;
    private final JustifyLeafUseCase explanations;
    private final AnalysisFollowUpProviders providers;
    private final AnalysisRuntimeSettings settings;

    public JustifyPreviewNodeUseCase(PreviewRequirementUseCase previews, JustifyLeafUseCase explanations,
                                    AnalysisFollowUpProviders providers, AnalysisRuntimeSettings settings) {
        this.previews = previews;
        this.explanations = explanations;
        this.providers = providers;
        this.settings = settings;
    }

    public JustifyLeafResult justify(Request request) {
        if (request == null) throw new org.springframework.web.server.ResponseStatusException(
                org.springframework.http.HttpStatus.BAD_REQUEST, "A preview explanation request is required");
        var source = previews.explanationSource(request.preview(), request.expectedCatalogueRevision(), request.nodeCode());
        var workspace = source.workspace();
        var provider = providers.bind(null, request.provider(), request.preview().businessText(), workspace.username(), workspace,
                AnalysisReasonContext.resolve(null, settings), AnalysisLanguageContext.resolveCurrentRequest(request.analysisLanguage()));
        // Retrieval ranking is not assessed relevance. Let the model assess suitability from the real path and requirement.
        var command = new JustifyLeafCommand(request.nodeCode(), request.preview().businessText(), Map.of(), Map.of());
        var result = providers.execute(provider, () -> explanations.require(command, source.path()));
        // A result from a changed model must not be presented as an explanation of the new preview.
        var current = previews.explanationSource(request.preview(), request.expectedCatalogueRevision(), request.nodeCode());
        if (!source.binding().modelSha256().equals(current.binding().modelSha256()))
            throw new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.CONFLICT,
                    "The preview model has changed");
        return result;
    }
}
