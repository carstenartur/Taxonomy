package com.taxonomy.composition.reformulation;

import com.taxonomy.portfolio.reformulation.ProposalSummary;
import com.taxonomy.portfolio.reformulation.ReformulationDtos;
import com.taxonomy.portfolio.reformulation.ReformulationService;
import com.taxonomy.portfolio.service.PortfolioException;
import com.taxonomy.security.access.ApiAccessPolicy;
import com.taxonomy.security.access.ApiPermission;
import com.taxonomy.workspace.service.WorkspaceContext;
import com.taxonomy.workspace.service.WorkspaceResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Additive HTTP contract; the real scoped database and no-baseline read are covered in portfolio tests. */
class ReformulationStatusControllerTest {
    private static final String PATH = "/api/projects/7/requirements/11/reformulations/proposal-a/status";
    private final ReformulationService service = mock(ReformulationService.class);
    private final WorkspaceResolver resolver = mock(WorkspaceResolver.class);
    private final ReformulationExecutionService execution = mock(ReformulationExecutionService.class);
    private final WorkspaceContext context = new WorkspaceContext("owner", "workspace", "draft", "repository");
    private MockMvc mvc;

    @BeforeEach
    void fixture() {
        when(resolver.resolveCurrentUsername()).thenReturn("owner");
        when(resolver.resolveCurrentContext()).thenReturn(context);
        mvc = MockMvcBuilders.standaloneSetup(new ReformulationController(service, resolver, execution))
                .setControllerAdvice(new ReformulationExceptionHandler()).build();
    }

    @Test
    void statusReturnsScopedSummaryRunsWithoutCallingTheFullProposalReaderOrCachingTheChangingEnvelope() throws Exception {
        var summary = new ProposalSummary("proposal-a", 3L, "snapshot-a", "owner", Instant.EPOCH, 2L);
        var run = new ReformulationDtos.Run("run-a", "proposal-a", 1, "RUNNING", "CUSTOM_OPENAI", "model",
                "prompt-v1", "schema-v1", "Frozen prompt", null, null, null, "owner", Instant.EPOCH, Map.of());
        when(service.status(7L, 11L, "proposal-a", "owner", context))
                .thenReturn(new ReformulationDtos.ProposalStatus(summary, List.of(run)));

        mvc.perform(get(PATH)).andExpect(status().isOk()).andExpect(header().doesNotExist("ETag"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.proposal.id").value("proposal-a"))
                .andExpect(jsonPath("$.proposal.sourceVersionId").value(3))
                .andExpect(jsonPath("$.proposal.snapshotId").value("snapshot-a"))
                .andExpect(jsonPath("$.proposal.currentRevision").value(2))
                .andExpect(jsonPath("$.runs[0].id").value("run-a"))
                .andExpect(jsonPath("$.runs[0].status").value("RUNNING"))
                .andExpect(jsonPath("$.baseline").doesNotExist())
                .andExpect(jsonPath("$.proposal.baseline").doesNotExist());
        verify(service).status(7L, 11L, "proposal-a", "owner", context);
        verify(service, never()).get(anyLong(), anyLong(), anyString(), anyString(), any());
        verify(service, never()).runs(anyLong(), anyLong(), anyString(), anyString(), any());
        verifyNoInteractions(execution);
    }

    @Test
    void aRunChangeWithUnchangedProposalRevisionCannotProduceNotModifiedForTheOldRevisionEtag() throws Exception {
        var summary = new ProposalSummary("proposal-a", 3L, "snapshot-a", "owner", Instant.EPOCH, 2L);
        var running = new ReformulationDtos.Run("run-a", "proposal-a", 2, "RUNNING", "CUSTOM_OPENAI", "model",
                "prompt-v1", "schema-v1", "Frozen prompt", null, null, null, "owner", Instant.EPOCH, Map.of());
        var failed = new ReformulationDtos.Run("run-a", "proposal-a", 2, "FAILED", "CUSTOM_OPENAI", "model",
                "prompt-v1", "schema-v1", "Frozen prompt", "INPUT_TOO_LARGE", null, null, "owner", Instant.EPOCH, Map.of());
        when(service.status(7L, 11L, "proposal-a", "owner", context)).thenReturn(
                new ReformulationDtos.ProposalStatus(summary, List.of(running)),
                new ReformulationDtos.ProposalStatus(summary, List.of(failed)));
        mvc.perform(get(PATH)).andExpect(status().isOk()).andExpect(jsonPath("$.runs[0].status").value("RUNNING"));
        mvc.perform(get(PATH).header("If-None-Match", "\"2\""))
                .andExpect(status().isOk()).andExpect(header().doesNotExist("ETag"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.runs[0].status").value("FAILED"));
    }

    @Test
    void statusRequiresTheSameAnalysisReadPermissionAsTheFullProposal() {
        var rule = ApiAccessPolicy.resolve("GET", PATH);
        assertThat(rule.permission()).isEqualTo(ApiPermission.ANALYSIS_READ);
        assertThat(rule.permission()).isEqualTo(ApiAccessPolicy.resolve("GET", PATH.substring(0, PATH.length() - 7)).permission());
        assertThat(ApiAccessPolicy.authorize(null, rule)).isFalse();
    }

    @Test
    void revokedWorkspaceAuthorizationStopsBeforeReadingAnyProposalData() throws Exception {
        when(resolver.resolveCurrentContext()).thenThrow(new ResponseStatusException(HttpStatus.FORBIDDEN, "Workspace access revoked"));
        mvc.perform(get(PATH)).andExpect(status().isForbidden());
        verifyNoInteractions(service, execution);
    }

    @Test
    void aProposalOutsideTheResolvedRequirementIsNotFound() throws Exception {
        when(service.status(7L, 11L, "proposal-a", "owner", context))
                .thenThrow(PortfolioException.notFound("Reformulation proposal not found"));
        mvc.perform(get(PATH)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.type").value("urn:taxonomy:portfolio:not_found"));
        verifyNoInteractions(execution);
    }
}
