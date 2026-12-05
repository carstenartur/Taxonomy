package com.taxonomy.portfolio.service;

import com.taxonomy.analysis.service.*;
import com.taxonomy.analysis.recovery.AnalysisContinuationService;
import com.taxonomy.workspace.service.WorkspaceContext;
import com.taxonomy.analysis.usecase.AnalysisAdmissionModelPort;
import com.taxonomy.architecture.decision.DecisionReportBuildMetadataService;
import com.taxonomy.dto.*;
import com.taxonomy.catalog.service.EmbeddingRuntimeInformation;
import com.taxonomy.catalog.service.LocalEmbeddingService;
import com.taxonomy.portfolio.dto.PortfolioDtos.*;
import com.taxonomy.portfolio.controller.RequirementVersionComparisonController;
import com.taxonomy.portfolio.controller.PortfolioExceptionHandler;
import com.taxonomy.workspace.service.WorkspaceResolver;
import com.taxonomy.workspace.repository.UserWorkspaceRepository;
import com.taxonomy.workspace.repository.WorkspaceProvisioningFenceImpl;
import org.springframework.data.repository.core.support.RepositoryComposition.RepositoryFragments;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import com.taxonomy.portfolio.model.*;
import com.taxonomy.portfolio.reformulation.ReformulationEvidenceCodec;
import com.taxonomy.portfolio.repository.*;
import com.taxonomy.workspace.model.UserWorkspace;
import com.taxonomy.workspace.service.WorkspaceActorAccess;
import com.taxonomy.workspace.service.WorkspaceAccessService;
import com.taxonomy.workspace.service.WorkspaceManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.test.util.ReflectionTestUtils;
import java.nio.file.Path;
import java.time.Instant;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class PortfolioVersionComparisonServiceTest {
    @TempDir Path database;

    @Test
    void incompleteComparisonAndUnownedSelectionStopBeforeReadingOrChangingPortfolioState() {
        var projects = mock(ProjectPortfolioService.class);
        var versions = mock(ProjectRequirementVersionRepository.class);
        var persistence = mock(PortfolioAnalysisPersistenceService.class);
        var items = mock(RequirementAnalysisJobItemRepository.class);
        var continuations = mock(AnalysisContinuationService.class);
        var decisions = mock(PortfolioDecisionBasis.class);
        var selection = mock(CopilotResultPersistenceService.class);
        var workspaces = mock(WorkspaceAccessService.class);
        var service = new PortfolioVersionComparisonService(projects, versions, persistence, items,
                Optional.empty(), continuations, decisions, selection, workspaces);
        var owned = new WorkspaceContext("owner", "workspace", "draft", "repository");
        var complete = new PortfolioVersionComparisonService.Request(1L, "snapshot", 1L, null, false, 0L);
        var missingSource = new PortfolioVersionComparisonService.Request(null, "snapshot", 1L, null, false, 0L);
        var missingTarget = new PortfolioVersionComparisonService.Request(1L, "snapshot", null, null, false, 0L);

        for (var request : Arrays.asList(null, missingSource, missingTarget)) {
            assertThatThrownBy(() -> service.compare(1L, 2L, request, "owner", owned))
                    .isInstanceOfSatisfying(PortfolioException.class, failure ->
                            assertThat(failure.getKind()).isEqualTo(PortfolioException.Kind.VALIDATION))
                    .hasMessage("Explicit source and target version IDs are required");
        }
        for (var scope : Arrays.asList(null, new WorkspaceContext("owner", null, "draft", "repository"),
                new WorkspaceContext("another-actor", "workspace", "draft", "repository"))) {
            assertThatThrownBy(() -> service.select(1L, 2L, complete, "owner", scope))
                    .isInstanceOfSatisfying(PortfolioException.class, failure ->
                            assertThat(failure.getKind()).isEqualTo(PortfolioException.Kind.NOT_FOUND))
                    .hasMessage("Analysis workspace not found");
        }
        verifyNoInteractions(workspaces);
        assertThatThrownBy(() -> service.select(1L, 2L, complete, "owner", owned))
                .isInstanceOfSatisfying(PortfolioException.class, failure ->
                        assertThat(failure.getKind()).isEqualTo(PortfolioException.Kind.NOT_FOUND))
                .hasMessage("Analysis workspace not found");
        verify(workspaces).lockSelectedBranch(owned);
        verifyNoMoreInteractions(workspaces);
        verifyNoInteractions(projects, versions, persistence, items, continuations, decisions, selection);
    }

    @Test void revertingTextAllowsOnlyTheOriginalCompletedSnapshotUnderItsExactCurrentAuthority() throws Exception {
        var scope = new AnalysisScope(Set.of(), AnalysisMode.TAXONOMIES_ONLY);
        var model = new AnalysisModelBinding(AnalysisModelBinding.State.RESOLVED, "repository", "owned-workspace", "draft",
                "a".repeat(40), 2L, "GIT_CHECKPOINT", "b".repeat(64), "catalogue-v1", "1",
                Set.of("BP", "IP"), scope, "brief-1", Map.of(), List.of(), Set.of(), null);
        UUID principal = UUID.randomUUID();
        var actors = new WorkspaceActorAccess() {
            public void requireActive(String username) {}
            public Optional<UUID> currentOwnerPrincipal(String username) { return Optional.of(principal); }
            public Optional<UUID> currentNavigationPrincipal(String username) { return Optional.of(principal); }
            public AnalysisOwner admitAnalysisOwner(String username, UserWorkspace workspace) {
                return AnalysisOwner.forWorkspace(username, workspace.getWorkspaceId(), principal, () -> {});
            }
        };
        try (var f = new ProjectAnalysisBudgetContinuationTest.Fixture(database, model, principal, actors)) {
            var embeddings = mock(LocalEmbeddingService.class);
            var ready = new EmbeddingRuntimeInformation(EmbeddingRuntimeInformation.State.READY, null,
                    new EmbeddingRuntimeInformation.LoadedArtifact(EmbeddingRuntimeInformation.Provenance.CUSTOM_OR_UNKNOWN,
                            null, "a".repeat(64), "b".repeat(64), "serving-v1", "loaded-model-revision"));
            when(embeddings.runtimeInformation()).thenReturn(ready);
            var providers = new LlmProviderConfig(embeddings);
            ReflectionTestUtils.setField(providers, "llmProviderConfig", "LOCAL_ONNX");
            assertThat(providers.verifiedInferenceIdentity("CUSTOM_OPENAI")).isNull();
            when(f.llm.getActiveProviderName()).thenReturn("LOCAL_ONNX");
            when(f.llm.getActiveProviderId()).thenReturn(LlmProvider.LOCAL_ONNX.id());
            f.persistence.providerConfiguration(providers);
            ReflectionTestUtils.setField(f.continuation, "providers", providers);
            var project = (ProjectPortfolioService)ReflectionTestUtils.getField(f.service, "projectService");
            var manager = (WorkspaceManager)ReflectionTestUtils.getField(f.portfolioContinuations, "workspaces");
            var ancestry = mock(ReformulationEvidenceCodec.class);
            var noDecisions = new ReformulationEvidenceCodec.LineageSnapshot(List.of(), List.of(), "[]");
            when(ancestry.freezeSource(any(), any(), any(), any(), any(), anyInt(), any())).thenReturn(noDecisions);
            var artifact = mock(PortfolioApplicationArtifact.class);
            when(artifact.identity()).thenReturn("d".repeat(64));
            var basis = new PortfolioDecisionBasis(ancestry,
                    new DecisionReportBuildMetadataService("test", "c".repeat(40)), providers, manager, f.snapshotCodec, f.shared, Optional.of(artifact));
            var prompts = mock(PromptTemplateOverrideStore.class);
            when(prompts.historyRevision()).thenReturn("initial-prompts");
            var settings = mock(AnalysisRuntimeSettings.class);
            when(settings.historyRevision()).thenReturn("initial-settings");
            ReflectionTestUtils.setField(basis, "prompts", prompts);
            ReflectionTestUtils.setField(basis, "settings", settings);
            ReflectionTestUtils.setField(f.portfolioContinuations, "reuseBasis", f.proxied(basis));
            when(f.llm.analyzeWithBudget(anyString(), eq(scope))).thenAnswer(call -> f.llm.analyzeWithBudget(call.getArgument(0, String.class)));
            var choice = new AnalysisModelSelection(null, null, scope);
            var job = f.service.analyzeProject(f.projectId, new AnalyzeProjectRequest(List.of(f.requirementId), false,
                    "LOCAL_ONNX", 25, "comparison", null, null, choice, false), "owner", f.scope);
            assertThat(job.status()).as(job.errorSummary()).isEqualTo(PortfolioTypes.AnalysisStatus.SUCCESS);
            var snapshot = f.snapshot(job);
            var source = snapshot.summary().requirementVersionId();
            var repositories = new JpaRepositoryFactory(f.shared);
            var items = repositories.getRepository(RequirementAnalysisJobItemRepository.class);
            var selector = new CopilotResultPersistenceService(repositories.getRepository(ProjectRequirementRepository.class),
                    repositories.getRepository(RequirementAnalysisSnapshotRepository.class), items);
            var currentModel = new java.util.concurrent.atomic.AtomicReference<>(model);
            var workspaceRows = repositories.getRepository(UserWorkspaceRepository.class,
                    RepositoryFragments.just(new WorkspaceProvisioningFenceImpl(f.shared)));
            var service = f.proxied(new PortfolioVersionComparisonService(project,
                    repositories.getRepository(ProjectRequirementVersionRepository.class), f.persistence, items,
                    Optional.of((AnalysisAdmissionModelPort)(w,c,r,s) -> currentModel.get()),
                    f.continuation, basis, selector, new WorkspaceAccessService(workspaceRows, actors)));
            int calls = f.classifications.get();
            f.transaction(em -> {
                var requirement = em.find(ProjectRequirement.class, f.requirementId);
                var revised = f.version(requirement, 2);
                em.persist(revised); em.flush();
                requirement.pointToVersion(revised.getId(), Instant.now());
            });
            var current = project.getRequirement(f.projectId, f.requirementId, "owner", f.scope);
            var requested = new PortfolioVersionComparisonService.Request(source, snapshot.summary().id(), current.currentVersionId(),
                    choice, false, 0L);
            var resolver = mock(WorkspaceResolver.class);
            when(resolver.resolveCurrentUsername()).thenReturn("owner");
            when(resolver.resolveUnambiguousContextForRead()).thenReturn(f.scope);
            when(resolver.resolveCurrentContext()).thenReturn(f.scope);
            var mvc = MockMvcBuilders.standaloneSetup(new RequirementVersionComparisonController(resolver, service))
                    .setControllerAdvice(new PortfolioExceptionHandler()).build();
            String route = "/api/projects/" + f.projectId + "/requirements/" + f.requirementId + "/version-comparison";
            String response = mvc.perform(post(route).contentType("application/json").content(f.json.writeValueAsString(requested)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.decision").value("WHOLE_SOURCE_CHANGED"))
                    .andReturn().getResponse().getContentAsString();
            var reviewedChange = new PortfolioVersionComparisonService.Request(source, snapshot.summary().id(),
                    current.currentVersionId(), choice, false, f.json.readTree(response).get("requirementRevision").asLong());
            var semanticInput = service.dutyInput(f.projectId, f.requirementId, reviewedChange, "owner", f.scope);
            assertThat(semanticInput.source()).isEqualTo(ProjectAnalysisBudgetContinuationTest.Fixture.TEXT);
            assertThat(semanticInput.target()).isNotEqualTo(semanticInput.source());
            assertThat(semanticInput.originalEvidence()).isEqualTo(snapshot.analysis().getRequirementEvidence());
            assertThatThrownBy(() -> service.dutyInput(f.projectId, f.requirementId, requested, "owner", f.scope))
                    .isInstanceOf(PortfolioException.class).hasMessage("REQUIREMENT_CHANGED");
            assertThatThrownBy(() -> service.dutyInput(f.projectId, f.requirementId, reviewedChange, "other", f.scope))
                    .isInstanceOf(PortfolioException.class).hasMessage("Analysis workspace not found");
            mvc.perform(post(route + "/export").contentType("application/json").content(f.json.writeValueAsString(reviewedChange)))
                    .andExpect(status().isOk()).andExpect(header().string("Content-Disposition", "attachment; filename=version-comparison.json"))
                    .andExpect(jsonPath("$.decision").value("WHOLE_SOURCE_CHANGED"));
            mvc.perform(post(route + "/select").contentType("application/json").content(f.json.writeValueAsString(reviewedChange)))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.detail").value("WHOLE_SOURCE_CHANGED"));
            f.transaction(em -> {
                var requirement = em.find(ProjectRequirement.class, f.requirementId);
                requirement.pointToVersion(source, Instant.now());
                requirement.pointToAnalysis(null, Instant.now());
            });
            var back = new PortfolioVersionComparisonService.Request(source, snapshot.summary().id(), source, choice, false, null);
            var candidate = new PortfolioVersionComparisonService.Request(source, snapshot.summary().id(), source, choice, true, null);
            assertThat(service.compare(f.projectId, f.requirementId, candidate, "owner", f.scope).decision()).isEqualTo("CANDIDATES_CHANGED");
            currentModel.set(new AnalysisModelBinding(AnalysisModelBinding.State.PROFILE_UNRESOLVED,
                    model.repositoryId(), model.workspaceScopeKey(), model.branch(), model.commit(), model.semanticRevision(),
                    model.modelSource(), model.modelSha256(), model.catalogueRevision(), model.catalogueDefinitionVersion(),
                    model.rootCodes(), model.scope(), model.briefVersion(), model.briefFields(), model.references(),
                    model.excludedRelationTypes(), "Conflicting editions"));
            assertThat(service.compare(f.projectId, f.requirementId, back, "owner", f.scope).decision()).isEqualTo("CONTEXT_UNRECORDED");
            currentModel.set(model);
            var checked = service.compare(f.projectId, f.requirementId, back, "owner", f.scope);
            assertThat(checked.decision()).isEqualTo("REUSABLE");
            var english = new PortfolioVersionComparisonService.Request(source, snapshot.summary().id(), source,
                    choice, false, null, AnalysisLanguage.ENGLISH);
            var german = new PortfolioVersionComparisonService.Request(source, snapshot.summary().id(), source,
                    choice, false, null, AnalysisLanguage.GERMAN);
            mvc.perform(post(route).locale(Locale.GERMAN).contentType("application/json")
                    .content(f.json.writeValueAsString(english)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.decision").value("REUSABLE"));
            mvc.perform(post(route).locale(Locale.ENGLISH).contentType("application/json")
                    .content(f.json.writeValueAsString(german)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.decision").value("ANALYSIS_OPTIONS_CHANGED"));
            var reviewed = new PortfolioVersionComparisonService.Request(source, snapshot.summary().id(), source, choice, false, checked.requirementRevision());
            try (var connection = java.sql.DriverManager.getConnection(f.url, "SA", "");
                 var statement = connection.createStatement()) {
                statement.execute("SET DATABASE TRANSACTION CONTROL MVCC");
            }
            var independent = new org.springframework.transaction.support.TransactionTemplate(f.transactions);
            independent.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            assertThatThrownBy(() -> f.transaction(em -> {
                // Keep a stale entity in the selecting transaction while the archive transaction commits.
                assertThat(manager.getWorkspaceById(f.scope.workspaceId()).isArchived()).isFalse();
                independent.executeWithoutResult(ignored -> f.shared.createQuery(
                        "update UserWorkspace w set w.archived = true where w.workspaceId = :id")
                        .setParameter("id", f.scope.workspaceId()).executeUpdate());
                service.select(f.projectId, f.requirementId, reviewed, "owner", f.scope);
            })).hasMessageContaining("Analysis workspace not found");
            independent.executeWithoutResult(ignored -> f.shared.createQuery(
                    "update UserWorkspace w set w.archived = false where w.workspaceId = :id")
                    .setParameter("id", f.scope.workspaceId()).executeUpdate());
            when(settings.historyRevision()).thenReturn("initial-settings", "changed-between-checks");
            assertThatThrownBy(() -> service.select(f.projectId, f.requirementId, reviewed, "owner", f.scope)).hasMessageContaining("DECISION_BASIS_CHANGED");
            assertThat(project.getRequirement(f.projectId, f.requirementId, "owner", f.scope).currentAnalysisSnapshotId()).isNull();
            when(settings.historyRevision()).thenReturn("initial-settings");
            service.select(f.projectId, f.requirementId, reviewed, "owner", f.scope);
            service.select(f.projectId, f.requirementId, reviewed, "owner", f.scope);
            assertThat(project.getRequirement(f.projectId, f.requirementId, "owner", f.scope).currentAnalysisSnapshotId())
                    .isEqualTo(snapshot.summary().id());
            when(f.llm.recoveryPolicyFingerprint("LOCAL_ONNX")).thenReturn("changed-prompt-policy");
            assertThat(service.compare(f.projectId, f.requirementId, back, "owner", f.scope).decision()).isEqualTo("PROMPT_POLICY_CHANGED");
            assertThatThrownBy(() -> service.select(f.projectId, f.requirementId, reviewed, "owner", f.scope)).hasMessageContaining("PROMPT_POLICY_CHANGED");
            when(ancestry.freezeSource(any(), any(), any(), any(), any(), anyInt(), any())).thenReturn(
                    new ReformulationEvidenceCodec.LineageSnapshot(List.of(), List.of("new-rejection"), "[]"));
            assertThat(service.compare(f.projectId, f.requirementId, back, "owner", f.scope).decision()).isEqualTo("DECISION_BASIS_CHANGED");
            when(embeddings.runtimeInformation()).thenReturn(new EmbeddingRuntimeInformation(
                    EmbeddingRuntimeInformation.State.STOPPED, null, null));
            assertThat(service.compare(f.projectId, f.requirementId, back, "owner", f.scope).decision()).isEqualTo("MODEL_REVISION_UNAVAILABLE");
            f.transaction(em -> em.createQuery("update AnalysisContinuationRun r set r.branchName = 'foreign' where r.id = :id")
                    .setParameter("id", snapshot.analysis().getRecovery().id()).executeUpdate());
            assertThat(service.compare(f.projectId, f.requirementId, back, "owner", f.scope).decision()).isEqualTo("CONTEXT_UNRECORDED");
            verify(embeddings, atLeastOnce()).runtimeInformation();
            verifyNoMoreInteractions(embeddings);
            assertThat(f.classifications.get()).isEqualTo(calls);
            assertThat(f.persistence.listRequirementSnapshots(f.projectId, f.requirementId, "owner", f.scope)).hasSize(1);
        }
    }
}
