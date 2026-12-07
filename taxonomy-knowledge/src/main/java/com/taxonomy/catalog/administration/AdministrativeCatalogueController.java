package com.taxonomy.catalog.administration;

import com.taxonomy.dto.AdministrativeSourceMatch;
import com.taxonomy.dto.AdministrativeEditionArchive;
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
    private final AdministrativeEditionArchive.Access workspaces;

    public AdministrativeCatalogueController(AdministrativeCatalogueStore store, AdministrativeCatalogueService catalogue,
            AdministrativeEditionArchive.Access workspaces) {
        this.store = store;
        this.catalogue = catalogue;
        this.workspaces = workspaces;
    }

    public record Selection(String bundledRevision, String importedHead,List<String> recentImports) {}
    @GetMapping("/api/analysis/administrative-catalogues")
    @Operation(summary = "Read the available administrative source revisions in the selected workspace",
            description = "Returns the bundled edition ID and up to 50 import commits for the selected workspace branch, "
                    + "newest first. The import head is 40 zeroes when the selected scope has no import history.")
    public ResponseEntity<Selection> revisions() throws IOException {
        var context = workspaces.currentReadScope();
        var history = context.workspaceId() == null ? List.<String>of() : store.recent(context);
        String head = history.isEmpty() ? org.eclipse.jgit.lib.ObjectId.zeroId().name() : history.getFirst();
        return response(new Selection(AdministrativeSourceMatch.BUNDLED_REVISION, head,history));
    }

    @GetMapping("/api/analysis/administrative-catalogues/{revision}")
    @Operation(summary = "Inspect the external source IDs, versions, authorities and responsibilities at one revision",
            description = "Use the bundled edition ID or an exact import commit reachable from the selected workspace branch. "
                    + "An imported edition combines its saved external records with its pinned bundled edition. "
                    + "Each record identifies its source scheme, external ID, publisher, jurisdiction and source URI.")
    public ResponseEntity<List<AdministrativeSourceMatch.Source>> sources(@PathVariable String revision) {
        return response(catalogue.sources(revision, workspaces.currentReadScope()));
    }

    @PostMapping(value = "/api/integrations/fim/administrative-catalogues", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Import FIM services, processes or reusable fields into a private workspace",
            description = "Send a FIM Portal v1 service or Baukasten field, a v0 process, or an items page (1–200 records, up to 2 MiB). "
                    + "Requires integration:import, CSRF for browser sessions, and ownership of the selected writable workspace branch.",
            requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
                    content = @io.swagger.v3.oas.annotations.media.Content(mediaType = MediaType.APPLICATION_JSON_VALUE,
                            schema = @io.swagger.v3.oas.annotations.media.Schema(type = "object",
                                    description = "Official FIM Portal FullLeistungSteckbriefOut, FullProzessOut, FullDatenfeldOut or corresponding search result page"))),
            responses = {
                @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Imported revision or successful replay",useReturnTypeSchema = true),
                @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Invalid or outdated source record"),
                @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Private workspace ownership or import permission required"),
                @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Workspace state or expected import head changed"),
                @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "413", description = "The file exceeds 2 MiB")})
    @Transactional
    public ResponseEntity<Selection> upload(@io.swagger.v3.oas.annotations.Parameter(description =
            "Exact previous import commit. Use 40 zeroes for the first import.",required = true) @RequestParam String expectedHead, InputStream input) throws IOException {
        var context = workspaces.acquireImportScope();
        var bytes = input.readNBytes(FimServiceImporter.MAX_BYTES + 1);
        if (bytes.length > FimServiceImporter.MAX_BYTES) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE);
        return response(new Selection(AdministrativeSourceMatch.BUNDLED_REVISION,store.importFim(expectedHead, bytes, context),List.of()));
    }

    @PostMapping(value = "/api/integrations/eira/administrative-catalogues", consumes = MediaType.APPLICATION_XML_VALUE)
    @Operation(summary = "Import EIRA 7.0.0 reference model views into a private workspace",
            description = "Accepts the original ArchiMate Open Exchange XML with the pinned EIRA 7.0.0 digest. "
                    + "The selected excerpts remain external model evidence. "
                    + "Requires integration:import and a writable private workspace; expectedHead enables atomic updates.",
            requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(required = true,
                    content = @io.swagger.v3.oas.annotations.media.Content(mediaType = MediaType.APPLICATION_XML_VALUE,
                            schema = @io.swagger.v3.oas.annotations.media.Schema(type = "string", format = "binary"))))
    @Transactional
    public ResponseEntity<Selection> uploadEira(@RequestParam String expectedHead, InputStream input) throws IOException {
        var context = workspaces.acquireImportScope();
        var bytes = input.readNBytes(PublicReferenceModelCatalogue.EIRA_BYTES + 1);
        if (bytes.length > PublicReferenceModelCatalogue.EIRA_BYTES)
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE);
        return response(new Selection(AdministrativeSourceMatch.BUNDLED_REVISION,
                store.importEira(expectedHead, bytes, context), List.of()));
    }

    private static <T> ResponseEntity<T> response(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<Void> invalid() { return ResponseEntity.badRequest().cacheControl(CacheControl.noStore()).build(); }
}
