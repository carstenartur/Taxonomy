package com.taxonomy.workspace.controller;

import com.taxonomy.workspace.service.ExternalDocumentProblem;
import com.taxonomy.workspace.service.ExternalGitDocumentService;
import com.taxonomy.workspace.service.WorkspaceResolver;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** Explicit, nonpersistent preview; existing editor commands own all subsequent local writes. */
@RestController
@RequestMapping("/api/workspace/external/document")
public class ExternalGitDocumentController {
    private final ExternalGitDocumentService documents;
    private final WorkspaceResolver workspaces;

    public ExternalGitDocumentController(ExternalGitDocumentService documents, WorkspaceResolver workspaces) {
        this.documents = documents;
        this.workspaces = workspaces;
    }

    @PostMapping("/preview")
    @Operation(summary = "Preview one architecture DSL file from GitHub",
            description = "Resolves an explicit branch, tag, or full SHA and a relative .taxdsl path. "
                    + "Requires OWNER or MAINTAINER access to the selected local repository. "
                    + "Repository-scoped deployment credentials require a matching GitHub URL binding. "
                    + "Reads at most 4 MiB, never changes Git refs, workspace content, or synchronization settings.")
    public ResponseEntity<?> preview(@RequestBody ExternalGitDocumentService.Selection selection) {
        try {
            return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                    .body(documents.preview(selection, workspaces.resolveCurrentUsername()));
        } catch (ExternalDocumentProblem problem) {
            return ResponseEntity.status(problem.status()).cacheControl(CacheControl.noStore())
                    .body(Map.of("error", problem.code(), "message", problem.getMessage()));
        } catch (RuntimeException failure) {
            // Network/parser/configuration exceptions may contain a private path, response body,
            // or Authorization header. Do not retain them in logs or in HTTP diagnostics.
            return ResponseEntity.internalServerError().cacheControl(CacheControl.noStore()).body(Map.of(
                    "error", "DOCUMENT_PREVIEW_FAILED", "message", "The GitHub document preview could not be completed."));
        }
    }
}
