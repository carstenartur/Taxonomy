package com.taxonomy.workspace.controller;

import com.taxonomy.workspace.service.ExternalDocumentProblem;
import com.taxonomy.workspace.service.ExternalGitDocumentService;
import com.taxonomy.workspace.service.WorkspaceResolver;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ExternalGitDocumentControllerTest {
    private final ExternalGitDocumentService documents = mock(ExternalGitDocumentService.class);
    private final WorkspaceResolver workspaces = mock(WorkspaceResolver.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new ExternalGitDocumentController(documents, workspaces)).build();
    private static final String REQUEST = """
            {"repositoryId":"local-fixture","remoteUrl":"https://github.com/example/architecture-fixture",
             "ref":"main","path":"architecture/architecture.taxdsl"}
            """;

    @Test
    void successfulPrivatePreviewIsNotCachedAndUsesTheAuthenticatedActor() throws Exception {
        when(workspaces.resolveCurrentUsername()).thenReturn("alice");
        when(documents.preview(any(), eq("alice"))).thenReturn(new ExternalGitDocumentService.Preview(
                "meta {\n namespace: \"fixture\";\n}\n", "https://github.com/example/architecture-fixture",
                "main", "architecture/architecture.taxdsl", "c".repeat(40), "d".repeat(64), true, 32));
        mvc.perform(post("/api/workspace/external/document/preview").contentType("application/json").content(REQUEST))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.resolvedCommit").value("c".repeat(40)))
                .andExpect(jsonPath("$.credentialConfigured").value(true)).andExpect(jsonPath("$.token").doesNotExist());
        verify(documents).preview(new ExternalGitDocumentService.Selection("local-fixture",
                "https://github.com/example/architecture-fixture", "main", "architecture/architecture.taxdsl"), "alice");
    }

    @Test
    void safeDiagnosticsRetainTheirStatusAndUnexpectedExceptionsNeverEscape() throws Exception {
        when(workspaces.resolveCurrentUsername()).thenReturn("alice");
        when(documents.preview(any(), eq("alice"))).thenThrow(new ExternalDocumentProblem(429, "REMOTE_RATE_LIMITED", "Try again later."));
        mvc.perform(post("/api/workspace/external/document/preview").contentType("application/json").content(REQUEST))
                .andExpect(status().isTooManyRequests()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.error").value("REMOTE_RATE_LIMITED"));
        when(documents.preview(any(), eq("alice"))).thenThrow(new IllegalArgumentException("Authorization: fixture-token private/path"));
        mvc.perform(post("/api/workspace/external/document/preview").contentType("application/json").content(REQUEST))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.error").value("DOCUMENT_PREVIEW_FAILED"))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("fixture-token"))))
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("private/path"))));
    }
}
