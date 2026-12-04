package com.taxonomy.portfolio.service;

import com.taxonomy.analysis.service.LlmProviderConfig;
import com.taxonomy.architecture.decision.DecisionReportBuildMetadataService;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.portfolio.model.ProjectRequirementVersion;
import com.taxonomy.portfolio.reformulation.ReformulationEvidenceCodec;
import com.taxonomy.workspace.service.WorkspaceContext;
import com.taxonomy.workspace.service.WorkspaceManager;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Service;

import java.util.List;

/** Evidence supplementary to the private journal's frozen provider, model, catalogue and prompt authority. */
@Service
class PortfolioDecisionBasis {
    private final ReformulationEvidenceCodec reformulations;
    private final DecisionReportBuildMetadataService builds;
    private final PortfolioApplicationArtifact artifact;
    private final LlmProviderConfig providers;
    private final WorkspaceManager workspaces;
    private final PortfolioJsonCodec json;
    private final EntityManager em;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.taxonomy.analysis.service.PromptTemplateOverrideStore prompts;
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.taxonomy.analysis.service.AnalysisRuntimeSettings settings;

    PortfolioDecisionBasis(ReformulationEvidenceCodec reformulations, DecisionReportBuildMetadataService builds,
            LlmProviderConfig providers, WorkspaceManager workspaces, PortfolioJsonCodec json, EntityManager em,
            java.util.Optional<PortfolioApplicationArtifact> artifact) {
        this.reformulations = reformulations;
        this.builds = builds;
        this.artifact = artifact.orElse(() -> null);
        this.providers = providers;
        this.workspaces = workspaces;
        this.json = json;
        this.em = em;
    }

    @org.springframework.transaction.annotation.Transactional(readOnly = true,
            propagation = org.springframework.transaction.annotation.Propagation.REQUIRES_NEW)
    public String record(ProjectRequirementVersion version, String provider, WorkspaceContext context) {
        return capture(version, provider, context);
    }

    boolean hasStableModel(String provider) {
        return provider != null && providers.verifiedInferenceIdentity(provider) != null;
    }

    String capture(ProjectRequirementVersion version, String provider, WorkspaceContext context) {
        if (context == null || context.workspaceId() == null || provider == null
                || providers.verifiedInferenceIdentity(provider) == null) return null;
        String promptRevision = prompts == null ? null : prompts.historyRevision();
        String settingsRevision = settings == null ? null : settings.historyRevision();
        if (promptRevision == null || settingsRevision == null) return null;
        var build = builds.current();
        String application = artifact.identity();
        if (application == null || !build.commit().matches("[0-9a-f]{40}|[0-9a-f]{64}")) return null;
        var workspace = workspaces.getWorkspaceById(context.workspaceId());
        if (workspace == null || workspace.isArchived() || workspace.isShared()
                || !java.util.Objects.equals(workspace.getCurrentBranch(), context.currentBranch())
                || workspace.getOwnerPrincipalId() == null) return null;
        var requirement = version.getRequirement();
        var ancestry = reformulations.freezeSource(version.getScopeKey(), requirement.getId(), version.getId(),
                requirement.getProject().getProjectKey(), requirement.getRequirementKey(), version.getVersionNumber(), version.getContentHash());
        var elements = em.createQuery("""
                select m.id, m.rowVersion, m.reviewStatus, m.actionStatus, m.actionEvidence, m.decisionBy, m.decisionAt, m.decisionComment
                from RequirementElementMapping m where m.scopeKey = :scope and m.snapshot.requirementId = :requirement
                and m.decisionAt is not null order by m.id
                """, Object[].class).setParameter("scope", version.getScopeKey()).setParameter("requirement", requirement.getId()).getResultList();
        var relations = em.createQuery("""
                select m.id, m.rowVersion, m.reviewStatus, m.decisionBy, m.decisionAt, m.decisionComment
                from RequirementRelationMapping m where m.scopeKey = :scope and m.snapshot.requirementId = :requirement
                and m.decisionAt is not null order by m.id
                """, Object[].class).setParameter("scope", version.getScopeKey()).setParameter("requirement", requirement.getId()).getResultList();
        return StableIdentityHash.sha256(json.write(List.of("portfolio-snapshot-reuse-v1", build, application, workspace.getOwnerPrincipalId(),
                version.getScopeKey(), requirement.getProject().getId(), requirement.getId(), version.getId(),
                promptRevision, settingsRevision, ancestry.roots(), elements, relations)));
    }
}
