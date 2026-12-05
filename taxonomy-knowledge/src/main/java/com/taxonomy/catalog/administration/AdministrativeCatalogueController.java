package com.taxonomy.catalog.administration;

import com.taxonomy.dto.AdministrativeSourceMatch;
import com.taxonomy.workspace.service.*;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.http.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.io.*;
import java.util.List;

@RestController
public class AdministrativeCatalogueController {
    private final AdministrativeCatalogueStore store;
    private final AdministrativeCatalogueService catalogue;
    private final WorkspaceResolver workspaces;
    private final WorkspaceAccessService access;
    private final RepositoryStateGuard guard;

    public AdministrativeCatalogueController(AdministrativeCatalogueStore store, AdministrativeCatalogueService catalogue,
            WorkspaceResolver workspaces, WorkspaceAccessService access, RepositoryStateGuard guard) {
        this.store = store;
        this.catalogue = catalogue;
        this.workspaces = workspaces;
        this.access = access;
        this.guard = guard;
    }

    public record Selection(String bundledRevision, String importedHead) {}
    @GetMapping("/api/analysis/administrative-catalogues")
    @Operation(summary = "Read the available administrative source revisions in the selected workspace")
    public ResponseEntity<Selection> revisions() throws IOException {
        var context = workspaces.resolveUnambiguousContextForRead();
        String head = context.workspaceId() == null ? org.eclipse.jgit.lib.ObjectId.zeroId().name() : store.head(context);
        return response(new Selection(AdministrativeSourceMatch.BUNDLED_REVISION, head));
    }

    @GetMapping("/api/analysis/administrative-catalogues/{revision}")
    @Operation(summary = "Inspect the external source IDs, versions, authorities and responsibilities at one revision")
    public ResponseEntity<List<AdministrativeSourceMatch.Source>> sources(@PathVariable String revision) {
        return response(catalogue.sources(revision, workspaces.resolveUnambiguousContextForRead()));
    }

    @PostMapping(value = "/api/integrations/fim/administrative-catalogues", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Import FIM services, processes or reusable fields into a private workspace",
            description = "Send the original JSON bytes with the expected catalogue head. The all-zero head designates the first import.")
    @Transactional
    public ResponseEntity<Selection> upload(@RequestParam String expectedHead, InputStream input) throws IOException {
        var selected = workspaces.resolveUnambiguousRepositoryForRead();
        var context = WorkspaceResolver.workspaceContext(selected);
        if (!access.canUsePrivateWorkspace(selected) || !access.lockSelectedBranch(context)
                || !access.canUsePrivateWorkspace(selected)) throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                "A writable private workspace is required for FIM import");
        if (!guard.checkWriteOperation(context, "FIM import").allowed())
            throw new ResponseStatusException(HttpStatus.CONFLICT, "This workspace branch is not currently writable");
        var bytes = input.readNBytes(FimServiceImporter.MAX_BYTES + 1);
        if (bytes.length > FimServiceImporter.MAX_BYTES) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE);
        return response(new Selection(AdministrativeSourceMatch.BUNDLED_REVISION,store.importFim(expectedHead, bytes, context)));
    }

    private static <T> ResponseEntity<T> response(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<Void> invalid() { return ResponseEntity.badRequest().cacheControl(CacheControl.noStore()).build(); }
}
