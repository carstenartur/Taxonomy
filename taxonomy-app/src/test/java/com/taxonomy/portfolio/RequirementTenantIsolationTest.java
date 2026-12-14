package com.taxonomy.portfolio;

import org.junit.jupiter.api.Tag;

import com.taxonomy.portfolio.dto.PortfolioDtos.CreateProjectRequest;
import com.taxonomy.portfolio.dto.PortfolioDtos.CreateRequirementRequest;
import com.taxonomy.portfolio.dto.PortfolioDtos.CreateRequirementVersionRequest;
import com.taxonomy.portfolio.dto.PortfolioDtos.ProjectView;
import com.taxonomy.portfolio.dto.PortfolioDtos.RequirementView;
import com.taxonomy.portfolio.model.PortfolioTypes.Criticality;
import com.taxonomy.portfolio.model.PortfolioTypes.ProjectStatus;
import com.taxonomy.portfolio.model.PortfolioTypes.RequirementStatus;
import com.taxonomy.portfolio.model.PortfolioTypes.RequirementType;
import com.taxonomy.portfolio.model.PortfolioTypes.ReviewStatus;
import com.taxonomy.portfolio.repository.ProjectRequirementRepository;
import com.taxonomy.portfolio.repository.ProjectRequirementVersionRepository;
import com.taxonomy.portfolio.service.PortfolioException;
import com.taxonomy.portfolio.service.PortfolioScope;
import com.taxonomy.portfolio.service.ProjectPortfolioService;
import com.taxonomy.portfolio.service.RequirementIntakeService;
import com.taxonomy.workspace.model.RepositoryVisibility;
import com.taxonomy.workspace.service.SystemRepositoryService;
import com.taxonomy.workspace.service.WorkspaceContext;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** End-to-end evidence that requirement identities and versions cannot cross exact tenants. */
@SpringBootTest
@Transactional
@Tag("ci-app-shard-domain-integration")
class RequirementTenantIsolationTest {

    @Autowired
    private ProjectPortfolioService projectService;

    @Autowired
    private ProjectRequirementRepository requirementRepository;

    @Autowired
    private ProjectRequirementVersionRepository versionRepository;

    @Autowired
    private SystemRepositoryService systemRepositoryService;

    @PersistenceContext
    private EntityManager entityManager;

    @Test
    void identicalRequirementKeysAndContentRemainRepositoryAndBranchLocal() {
        String repositoryA = repository("Requirement tenant A");
        String repositoryB = repository("Requirement tenant B");
        WorkspaceContext aMain = context(repositoryA, null, "main");
        WorkspaceContext aDraft = context(repositoryA, null, "draft");
        WorkspaceContext bMain = context(repositoryB, null, "main");

        ProjectView projectAMain = createProject(aMain);
        ProjectView projectADraft = createProject(aDraft);
        ProjectView projectBMain = createProject(bMain);

        RequirementView requirementAMain = createRequirement(projectAMain.id(), aMain);
        RequirementView requirementADraft = createRequirement(projectADraft.id(), aDraft);
        RequirementView requirementBMain = createRequirement(projectBMain.id(), bMain);

        assertThat(requirementAMain.id())
                .isNotEqualTo(requirementADraft.id())
                .isNotEqualTo(requirementBMain.id());
        assertThat(requirementAMain.currentVersion().id())
                .isNotEqualTo(requirementADraft.currentVersion().id())
                .isNotEqualTo(requirementBMain.currentVersion().id());

        String scopeAMain = PortfolioScope.key("architect", aMain);
        String scopeADraft = PortfolioScope.key("architect", aDraft);
        String scopeBMain = PortfolioScope.key("architect", bMain);

        // Force scoped version resolution through exact SQL before exercising
        // the already-loaded constant-work path used by list projections.
        entityManager.flush();
        entityManager.clear();

        assertThat(requirementRepository.findByIdAndProjectIdAndScopeKey(
                requirementAMain.id(), projectAMain.id(), scopeAMain)).isPresent();
        assertThat(requirementRepository.findByIdAndProjectIdAndScopeKey(
                requirementAMain.id(), projectAMain.id(), scopeADraft)).isEmpty();
        assertThat(requirementRepository.findByIdAndProjectIdAndScopeKey(
                requirementAMain.id(), projectAMain.id(), scopeBMain)).isEmpty();

        assertThat(versionRepository.findByIdAndRequirementIdAndScopeKey(
                requirementAMain.currentVersion().id(), requirementAMain.id(), scopeADraft))
                .isEmpty();
        assertThat(versionRepository.findByIdAndRequirementIdAndScopeKey(
                requirementAMain.currentVersion().id(), requirementADraft.id(), scopeAMain))
                .isEmpty();
        assertThat(versionRepository.findByIdAndRequirementIdAndScopeKey(
                requirementAMain.currentVersion().id(), requirementAMain.id(), scopeAMain))
                .isPresent();
        assertThat(versionRepository.findByIdAndRequirementIdAndScopeKey(
                requirementAMain.currentVersion().id(), requirementAMain.id(), scopeADraft))
                .isEmpty();

        assertThatThrownBy(() -> projectService.getRequirement(
                projectADraft.id(), requirementAMain.id(), "architect", aDraft))
                .isInstanceOf(PortfolioException.class)
                .hasMessageContaining("was not found in project");
        assertThatThrownBy(() -> projectService.addRequirementVersion(
                projectBMain.id(),
                requirementAMain.id(),
                new CreateRequirementVersionRequest(
                        "Foreign update must fail", "guessed identifier", null),
                "architect",
                bMain))
                .isInstanceOf(PortfolioException.class)
                .hasMessageContaining("was not found in project");

        var secondVersion = projectService.addRequirementVersion(
                projectAMain.id(),
                requirementAMain.id(),
                new CreateRequirementVersionRequest(
                        "Shared requirement text, revision two", "tenant-local revision", null),
                "architect",
                aMain);
        assertThat(secondVersion.versionNumber()).isEqualTo(2);
        assertThat(projectService.listRequirementVersions(
                projectAMain.id(), requirementAMain.id(), "architect", aMain))
                .hasSize(2);
        assertThat(projectService.listRequirementVersions(
                projectADraft.id(), requirementADraft.id(), "architect", aDraft))
                .hasSize(1);
    }

    @Test
    void priorityIntakeQueryFindsCurrentDuplicateBeyondFirstPageOnlyInInspectedProjectsAndBranch() {
        String repository = repository("Intake scope");
        var context = context(repository, null, "main");
        var branch = context(repository, null, "draft");
        var project = createProject(context);
        var other = projectService.createProject(new CreateProjectRequest(
                "OTHER", "Other project", null, ProjectStatus.ACTIVE, null, null, null, null), "architect", context);
        var draft = createProject(branch);
        var previous = createRequirement(project.id(), context, "A-OLD", "Shared requirement text");
        projectService.addRequirementVersion(project.id(), previous.id(),
                new CreateRequirementVersionRequest("Changed", "Superseded", null), "architect", context);
        for (int i = 0; i < 32; i++)
            createRequirement(project.id(), context, "B-" + i, "Unrelated " + i);
        var target = createRequirement(project.id(), context);
        createRequirement(other.id(), context);
        createRequirement(draft.id(), branch);
        entityManager.flush();
        entityManager.clear();

        String scope = PortfolioScope.key("architect", context);
        String hash = RequirementIntakeService.inputHash("Shared requirement text");
        var first = requirementRepository.findIntakeRows(scope, project.id(), PageRequest.of(0, 32));
        assertThat(first.hasNext()).isTrue();
        assertThat(first.getContent()).noneMatch(row -> target.id().equals(row.id()));
        // All titles contain "tenant". Exact text must win even with just one slot.
        assertThat(requirementRepository.findPriorityIntakeRows(scope, List.of(project.id(), draft.id()),
                hash, "tenant", PageRequest.of(0, 1))).singleElement().satisfies(row -> assertThat(row.id()).isEqualTo(target.id()));
        assertThat(requirementRepository.findPriorityIntakeRows(scope, List.of(project.id(), draft.id()),
                hash, "", PageRequest.of(0, 32))).singleElement().satisfies(row -> assertThat(row.id()).isEqualTo(target.id()));
    }

    private ProjectView createProject(WorkspaceContext context) {
        return projectService.createProject(
                new CreateProjectRequest(
                        "SAME-PROJECT",
                        "Exact tenant project",
                        "Repository/branch isolation fixture",
                        ProjectStatus.ACTIVE,
                        null,
                        null,
                        null,
                        null),
                "architect",
                context);
    }

    private RequirementView createRequirement(Long projectId, WorkspaceContext context) {
        return createRequirement(projectId, context, "SAME-REQUIREMENT", "Shared requirement text");
    }

    private RequirementView createRequirement(Long projectId, WorkspaceContext context, String key, String text) {
        return projectService.createRequirement(
                projectId,
                new CreateRequirementRequest(
                        key,
                        "Exact tenant requirement",
                        text,
                        RequirementStatus.APPROVED,
                        50,
                        Criticality.HIGH,
                        RequirementType.FUNCTIONAL,
                        ReviewStatus.CONFIRMED,
                        "architect",
                        "initial tenant-local version",
                        null),
                "architect",
                context);
    }

    private String repository(String displayName) {
        String discriminator = UUID.randomUUID().toString();
        return systemRepositoryService.createCentralRepository(
                displayName,
                "requirement-tenant-" + discriminator,
                "Requirement isolation fixture",
                RepositoryVisibility.PRIVATE,
                "architect",
                "main").getRepositoryId();
    }

    private static WorkspaceContext context(
            String repositoryId,
            String workspaceId,
            String branch) {
        return new WorkspaceContext("architect", workspaceId, branch, repositoryId);
    }
}
