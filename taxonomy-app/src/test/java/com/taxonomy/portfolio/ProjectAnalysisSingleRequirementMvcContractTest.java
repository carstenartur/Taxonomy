package com.taxonomy.portfolio;

import org.junit.jupiter.api.Tag;

import com.taxonomy.portfolio.dto.PortfolioDtos.AnalysisJobView;
import com.taxonomy.portfolio.model.PortfolioTypes.AnalysisStatus;
import com.taxonomy.portfolio.service.PortfolioAnalysisPersistenceService;
import com.taxonomy.portfolio.service.ProjectRequirementAnalysisService;
import com.taxonomy.testsupport.LocalTestLogin;
import com.taxonomy.workspace.service.RepositoryContext;
import com.taxonomy.workspace.service.WorkspaceContext;
import com.taxonomy.workspace.service.WorkspaceResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Servlet-level contract for the asynchronous single-requirement enqueue endpoint. */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "embedding.enabled=false",
        "gemini.api.key=",
        "openai.api.key=",
        "deepseek.api.key=",
        "qwen.api.key=",
        "llama.api.key=",
        "mistral.api.key="
})
@Tag("ci-app-shard-domain-integration")
class ProjectAnalysisSingleRequirementMvcContractTest {

    private static final WorkspaceContext CONTEXT =
            new WorkspaceContext("architect", "workspace-a", "feature-a");
    private static final RepositoryContext REPOSITORY_CONTEXT =
            RepositoryContext.workspace(
                    "repository-a",
                    CONTEXT.workspaceId(),
                    CONTEXT.currentBranch(),
                    CONTEXT.username());

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ApplicationContext applicationContext;

    @MockitoBean
    private ProjectRequirementAnalysisService analysisService;

    @MockitoBean
    private PortfolioAnalysisPersistenceService persistenceService;

    @MockitoBean
    private WorkspaceResolver workspaceResolver;

    @BeforeEach
    void configureWorkspace() {
        when(workspaceResolver.resolveCurrentUsername()).thenReturn(CONTEXT.username());
        when(workspaceResolver.resolveCurrentRepositoryContext())
                .thenReturn(REPOSITORY_CONTEXT);
        when(workspaceResolver.resolveCurrentContext()).thenReturn(CONTEXT);
    }

    @Test
    void unpinnedCandidateReviewUsesOnlyTheRequirementInThePath() throws Exception {
        var actor = LocalTestLogin.authentication(applicationContext, CONTEXT.username(), "ARCHITECT");
        var expected = new com.taxonomy.portfolio.dto.PortfolioDtos.AnalyzeProjectRequest(
                List.of(7L), false, null, null, "candidate-key", null, null, null, true);
        var job = new AnalysisJobView("candidate-job", 41L, AnalysisStatus.PENDING, "candidate-key", "MOCK", 25,
                CONTEXT.username(), CONTEXT.workspaceId(), Instant.now(), null, null, 1, 0, 0, 0, null,
                List.of(), null, null, null, null, null, true);
        when(analysisService.enqueueProject(41L, expected, CONTEXT.username(), CONTEXT)).thenReturn(job);
        mockMvc.perform(post("/api/projects/41/requirements/7/analyses")
                        .with(authentication(actor)).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"requirementIds":[999], "all":true, "candidateReview":true, "idempotencyKey":"candidate-key"}
                                """))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.candidateReview").value(true));
    }

    @Test
    void returnsAcceptedJobAndCanonicalLocation() throws Exception {
        var actor = LocalTestLogin.authentication(applicationContext, CONTEXT.username(), "ARCHITECT");
        AnalysisJobView job = new AnalysisJobView(
                "job-1",
                41L,
                AnalysisStatus.PENDING,
                "single-key",
                "GEMINI",
                25,
                CONTEXT.username(),
                CONTEXT.workspaceId(),
                Instant.parse("2026-08-05T18:00:00Z"),
                null,
                null,
                1,
                0,
                0,
                0,
                null,
                List.of());
        when(analysisService.enqueueRequirement(
                eq(41L),
                eq(7L),
                eq("GEMINI"),
                eq(25),
                eq("single-key"),
                eq(CONTEXT.username()),
                eq(CONTEXT)))
                .thenReturn(job);

        mockMvc.perform(post("/api/projects/{projectId}/requirements/{requirementId}/analyses", 41L, 7L)
                        .with(authentication(actor))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "provider": "GEMINI",
                                  "maxArchitectureNodes": 25,
                                  "idempotencyKey": "single-key"
                                }
                                """))
                .andExpect(status().isAccepted())
                .andExpect(header().string(
                        "Location",
                        "/api/projects/41/analysis-jobs/job-1"))
                .andExpect(jsonPath("$.id").value("job-1"))
                .andExpect(jsonPath("$.status").value("PENDING"));
    }
}
