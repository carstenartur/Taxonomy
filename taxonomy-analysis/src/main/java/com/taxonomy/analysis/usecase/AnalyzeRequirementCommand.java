package com.taxonomy.analysis.usecase;

import com.taxonomy.dto.AdministrativeSourceMatch;
import java.util.List;
import com.taxonomy.dto.AnalysisProvenance;
import com.taxonomy.dto.AnalysisScope;
import com.taxonomy.dto.AnalysisReasonLength;
import com.taxonomy.dto.AnalysisLanguage;
import com.taxonomy.dto.CandidateCohort;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.taxonomy.workspace.service.WorkspaceContext;

public record AnalyzeRequirementCommand(
        String businessText,
        boolean includeArchitectureView,
        int maxArchitectureNodes,
        String provider,
        String username,
        WorkspaceContext workspaceContext,
        AnalysisProvenance provenance,
        AnalysisScope analysisScope,
        com.taxonomy.extension.api.plugin.PluginInvocation providerBinding,
        com.taxonomy.analysis.recovery.AnalysisContinuationBinding continuationBinding,
        AnalysisReasonLength analysisReasonLength,
        com.taxonomy.dto.AnalysisResult retainedAnalysis,
        AnalysisLanguage analysisLanguage,
        com.taxonomy.dto.AnalysisModelBinding modelBinding,
        @JsonInclude(JsonInclude.Include.NON_NULL) CandidateCohort candidateCohort,
        @JsonInclude(JsonInclude.Include.NON_NULL) List<AdministrativeSourceMatch> administrativeSources) {
    public AnalyzeRequirementCommand(String businessText, boolean includeArchitectureView, int maxArchitectureNodes,
            String provider, String username, WorkspaceContext workspaceContext, AnalysisProvenance provenance,
            AnalysisScope analysisScope, com.taxonomy.extension.api.plugin.PluginInvocation providerBinding,
            com.taxonomy.analysis.recovery.AnalysisContinuationBinding continuationBinding, AnalysisReasonLength reasonLength,
            com.taxonomy.dto.AnalysisResult retainedAnalysis, AnalysisLanguage analysisLanguage,
            com.taxonomy.dto.AnalysisModelBinding modelBinding, CandidateCohort candidateCohort) {
        this(businessText, includeArchitectureView, maxArchitectureNodes, provider, username, workspaceContext,
                provenance, analysisScope, providerBinding, continuationBinding, reasonLength, retainedAnalysis,
                analysisLanguage, modelBinding, candidateCohort, null);
    }

    public AnalyzeRequirementCommand withAdministrativeSources(List<AdministrativeSourceMatch> sources) {
        return new AnalyzeRequirementCommand(businessText, includeArchitectureView, maxArchitectureNodes, provider,
                username, workspaceContext, provenance, analysisScope, providerBinding, continuationBinding,
                analysisReasonLength, retainedAnalysis, analysisLanguage, modelBinding, candidateCohort, sources);
    }


    public AnalyzeRequirementCommand(String businessText, boolean includeArchitectureView, int maxArchitectureNodes,
            String provider, String username, WorkspaceContext workspaceContext, AnalysisProvenance provenance,
            AnalysisScope analysisScope, com.taxonomy.extension.api.plugin.PluginInvocation providerBinding,
            com.taxonomy.analysis.recovery.AnalysisContinuationBinding continuationBinding, AnalysisReasonLength reasonLength,
            com.taxonomy.dto.AnalysisResult retainedAnalysis, AnalysisLanguage analysisLanguage,
            com.taxonomy.dto.AnalysisModelBinding modelBinding) {
        this(businessText, includeArchitectureView, maxArchitectureNodes, provider, username, workspaceContext,
                provenance, analysisScope, providerBinding, continuationBinding, reasonLength, retainedAnalysis,
                analysisLanguage, modelBinding, null);
    }

    public AnalyzeRequirementCommand withCandidateCohort(CandidateCohort cohort) {
        return new AnalyzeRequirementCommand(businessText, includeArchitectureView, maxArchitectureNodes, provider,
                username, workspaceContext, provenance, analysisScope, providerBinding, continuationBinding,
                analysisReasonLength, retainedAnalysis, analysisLanguage, modelBinding, cohort, administrativeSources);
    }

    /** Candidate review still prepares source contributions when relationships are disabled. */
    public boolean requiresSourcePreparation() {
        return analysisScope.includesRelations() || candidateCohort != null;
    }

    public AnalyzeRequirementCommand(String businessText, boolean includeArchitectureView, int maxArchitectureNodes,
            String provider, String username, WorkspaceContext workspaceContext, AnalysisProvenance provenance,
            AnalysisScope analysisScope, com.taxonomy.extension.api.plugin.PluginInvocation providerBinding,
            com.taxonomy.analysis.recovery.AnalysisContinuationBinding continuationBinding, AnalysisReasonLength reasonLength,
            com.taxonomy.dto.AnalysisResult retainedAnalysis, AnalysisLanguage analysisLanguage) {
        this(businessText, includeArchitectureView, maxArchitectureNodes, provider, username, workspaceContext,
                provenance, analysisScope, providerBinding, continuationBinding, reasonLength, retainedAnalysis, analysisLanguage, null);
    }

    public AnalyzeRequirementCommand withModelBinding(com.taxonomy.dto.AnalysisModelBinding binding) {
        return new AnalyzeRequirementCommand(businessText, includeArchitectureView, maxArchitectureNodes, provider,
                username, workspaceContext, provenance, analysisScope, providerBinding,
                continuationBinding, analysisReasonLength, retainedAnalysis, analysisLanguage, binding, candidateCohort, administrativeSources);
    }

    public AnalyzeRequirementCommand {
        if (administrativeSources != null) administrativeSources = List.copyOf(administrativeSources);
        analysisScope = AnalysisScope.orDefault(analysisScope);
        if (candidateCohort != null && (modelBinding == null
                || !candidateCohort.catalogueRevision().equals(modelBinding.analysisCatalogueRevision())
                || !analysisScope.taxonomyRoots().equals(modelBinding.scope().taxonomyRoots()))) {
            throw new IllegalArgumentException("Candidate cohort differs from the admitted catalogue or scope");
        }
        if (candidateCohort != null) {
            candidateCohort.requireSource(businessText);
            var plan = candidateCohort.retrievalPlan();
            if (plan != null && !plan.organizationBlocks().isEmpty()) {
                if (!analysisScope.includesRelations() || !CandidateAnalysisAdmission.usesFragments(analysisScope, modelBinding))
                    throw new IllegalArgumentException("Organization block suggestions are disabled for this scope");
                for (var block : plan.organizationBlocks()) block.requireModel(modelBinding);
            }
        }
    }

    public AnalyzeRequirementCommand withAnalysisLanguage(AnalysisLanguage value) {
        return new AnalyzeRequirementCommand(businessText, includeArchitectureView, maxArchitectureNodes, provider,
                username, workspaceContext, provenance, analysisScope, providerBinding, continuationBinding,
                analysisReasonLength, retainedAnalysis, value, modelBinding, candidateCohort, administrativeSources);
    }

    public AnalyzeRequirementCommand(String businessText, boolean includeArchitectureView, int maxArchitectureNodes,
            String provider, String username, WorkspaceContext workspaceContext, AnalysisProvenance provenance,
            AnalysisScope analysisScope, com.taxonomy.extension.api.plugin.PluginInvocation providerBinding,
            com.taxonomy.analysis.recovery.AnalysisContinuationBinding continuationBinding, AnalysisReasonLength reasonLength,
            com.taxonomy.dto.AnalysisResult retainedAnalysis) {
        this(businessText, includeArchitectureView, maxArchitectureNodes, provider, username, workspaceContext,
                provenance, analysisScope, providerBinding, continuationBinding, reasonLength, retainedAnalysis, null);
    }

    /** Admission fills a missing mode; older persisted commands retain their absent provenance. */
    public AnalyzeRequirementCommand withAnalysisReasonLength(AnalysisReasonLength value) {
        return new AnalyzeRequirementCommand(businessText, includeArchitectureView, maxArchitectureNodes, provider,
                username, workspaceContext, provenance, analysisScope, providerBinding, continuationBinding, value, retainedAnalysis, analysisLanguage, modelBinding, candidateCohort, administrativeSources);
    }

    public AnalyzeRequirementCommand withRetainedAnalysis(com.taxonomy.dto.AnalysisResult retained) {
        return new AnalyzeRequirementCommand(businessText, includeArchitectureView, maxArchitectureNodes, provider,
                username, workspaceContext, provenance, analysisScope, providerBinding, continuationBinding, analysisReasonLength, retained, analysisLanguage, modelBinding, candidateCohort, administrativeSources);
    }

    public AnalyzeRequirementCommand(String businessText, boolean includeArchitectureView, int maxArchitectureNodes,
            String provider, String username, WorkspaceContext workspaceContext, AnalysisProvenance provenance,
            AnalysisScope analysisScope, com.taxonomy.extension.api.plugin.PluginInvocation providerBinding,
            com.taxonomy.analysis.recovery.AnalysisContinuationBinding continuationBinding, AnalysisReasonLength reasonLength) {
        this(businessText, includeArchitectureView, maxArchitectureNodes, provider, username, workspaceContext,
                provenance, analysisScope, providerBinding, continuationBinding, reasonLength, null);
    }

    public AnalyzeRequirementCommand(String businessText, boolean includeArchitectureView, int maxArchitectureNodes,
            String provider, String username, WorkspaceContext workspaceContext, AnalysisProvenance provenance,
            AnalysisScope analysisScope, com.taxonomy.extension.api.plugin.PluginInvocation providerBinding,
            com.taxonomy.analysis.recovery.AnalysisContinuationBinding continuationBinding) {
        this(businessText, includeArchitectureView, maxArchitectureNodes, provider, username, workspaceContext,
                provenance, analysisScope, providerBinding, continuationBinding, null);
    }

    public AnalyzeRequirementCommand(String businessText, boolean includeArchitectureView, int maxArchitectureNodes,
            String provider, String username, WorkspaceContext workspaceContext, AnalysisProvenance provenance,
            AnalysisScope analysisScope, com.taxonomy.extension.api.plugin.PluginInvocation providerBinding) {
        this(businessText, includeArchitectureView, maxArchitectureNodes, provider, username, workspaceContext,
                provenance, analysisScope, providerBinding, null);
    }

    public AnalyzeRequirementCommand withContinuationBinding(com.taxonomy.analysis.recovery.AnalysisContinuationBinding binding) {
        return new AnalyzeRequirementCommand(businessText, includeArchitectureView, maxArchitectureNodes, provider,
                username, workspaceContext, provenance, analysisScope, providerBinding, binding, analysisReasonLength, retainedAnalysis, analysisLanguage, modelBinding, candidateCohort, administrativeSources);
    }

    /** Old persisted commands have no plugin binding and remain readable for built-in providers only. */
    public AnalyzeRequirementCommand(String businessText, boolean includeArchitectureView,
            int maxArchitectureNodes, String provider, String username, WorkspaceContext workspaceContext,
            AnalysisProvenance provenance, AnalysisScope analysisScope) {
        this(businessText, includeArchitectureView, maxArchitectureNodes, provider, username,
                workspaceContext, provenance, analysisScope, null);
    }

    public AnalyzeRequirementCommand(String businessText, boolean includeArchitectureView,
            int maxArchitectureNodes, String provider, String username,
            WorkspaceContext workspaceContext, AnalysisProvenance provenance) {
        this(businessText, includeArchitectureView, maxArchitectureNodes, provider, username,
                workspaceContext, provenance, AnalysisScope.full());
    }

    /** Backward-compatible constructor for ad-hoc analyses. */
    public AnalyzeRequirementCommand(String businessText,
                                     boolean includeArchitectureView,
                                     int maxArchitectureNodes,
                                     String provider,
                                     String username,
                                     WorkspaceContext workspaceContext) {
        this(businessText, includeArchitectureView, maxArchitectureNodes,
                provider, username, workspaceContext, null, AnalysisScope.full());
    }
}
