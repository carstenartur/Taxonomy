package com.taxonomy.composition.architecture;

import com.taxonomy.composition.architecture.ArchitectureBuildingBlockService.*;
import com.taxonomy.dsl.command.ArchitectureDslCommands.CommandProblem;
import com.taxonomy.editor.ArchitectureCommandPort.Context;
import com.taxonomy.editor.persistence.EditorJournal.RevisionConflict;
import com.taxonomy.workspace.service.RepositoryContext;
import com.taxonomy.workspace.service.WorkspaceResolver;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import java.io.IOException;
import java.util.*;

/** Source graph bytes are always reconstructed by the service; writes remain ordinary editor intents. */
@RestController
@RequestMapping("/api/architecture/editor/building-blocks")
public class ArchitectureBuildingBlockController {
    private final ArchitectureBuildingBlockService service;
    private final WorkspaceResolver resolver;
    public ArchitectureBuildingBlockController(ArchitectureBuildingBlockService service, WorkspaceResolver resolver) {
        this.service = service; this.resolver = resolver;
    }

    @GetMapping("/sources")
    @Operation(summary = "List readable building block source repositories",
            description = "Lists active repositories readable by the current actor. Optional target context pins must match the selected repository, workspace and branch.")
    public ResponseEntity<List<SourceRepository>> sources(@RequestParam Map<String,String> pins) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.sources(readContext(pins)));
    }

    @GetMapping("/catalogue")
    @Operation(summary = "Read frozen building block publications",
            description = "Reads an authorized central repository branch at the supplied reachable commit. Omitting sourceCommit resolves the current central HEAD once and returns its exact SHA. Private workspace definitions are not published catalogue entries.")
    public ResponseEntity<Catalogue> catalogue(@RequestParam String sourceRepositoryId, @RequestParam String sourceBranch,
            @RequestParam(required = false) String sourceCommit, @RequestParam Map<String,String> pins) throws IOException {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(service.catalogue(readContext(pins), sourceRepositoryId, sourceBranch, sourceCommit));
    }

    @GetMapping("/installations")
    @Operation(summary = "Read installed graph pins and organization obligations",
            description = "Returns exact installed source versions, interface bindings and effective policies for the selected target. Optional commit or revision selects one retained historical state; neither read modifies the workspace.")
    public ResponseEntity<Inventory> inventory(@RequestParam(required = false) String commit,
            @RequestParam(required = false) Long revision, @RequestParam Map<String,String> pins) throws IOException {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(service.inventory(readContext(pins), commit, revision));
    }

    @PostMapping("/publications/preview")
    @Operation(summary = "Preview a frozen graph definition",
            description = "Reviews explicitly selected elements, relationships and interfaces at the exact workspace revision. Requires Context, Metadata and matching If-Match; the preview performs no write.")
    public ResponseEntity<PreviewResult> previewPublication(@RequestBody PublicationRequest request,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch) throws IOException {
        requireRevision(request.context(), ifMatch, ifNoneMatch);
        return response(request.context()).body(service.previewPublication(resolver.resolveCurrentRepositoryContext(), request));
    }

    @PostMapping("/publications")
    @Operation(summary = "Save a reviewed building block definition in the workspace",
            description = "Validates the exact preview fingerprint and records one undoable semantic edit. A Git checkpoint and the existing central repository publication workflow are separate explicit actions.")
    public ResponseEntity<Applied> publish(@RequestBody PublicationRequest request,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch) throws IOException {
        requireRevision(request.context(), ifMatch, ifNoneMatch);
        var result = service.publish(resolver.resolveCurrentRepositoryContext(), request);
        return response(result.accepted().context()).body(result);
    }

    @PostMapping("/installations/preview")
    @Operation(summary = "Preview adoption or update of a published graph",
            description = "Reauthorizes and reads the exact central source pin. Requires an instance identity, all interface bindings, target Context/Metadata and exact revision If-Match. Local member conflicts and organization exclusions remain explicit.")
    public ResponseEntity<PreviewResult> previewInstallation(@RequestBody InstallationRequest request,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch) throws IOException {
        requireRevision(request.context(), ifMatch, ifNoneMatch);
        return response(request.context()).body(service.previewInstallation(resolver.resolveCurrentRepositoryContext(), request));
    }

    @PostMapping("/installations")
    @Operation(summary = "Apply a reviewed published graph version",
            description = "Rebuilds from the still-authorized exact source commit and validates the preview fingerprint. Creates or updates one instance through the semantic editor journal; exact command retries are idempotent and local changes are protected.")
    public ResponseEntity<Applied> install(@RequestBody InstallationRequest request,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch) throws IOException {
        requireRevision(request.context(), ifMatch, ifNoneMatch);
        var result = service.install(resolver.resolveCurrentRepositoryContext(), request);
        return response(result.accepted().context()).body(result);
    }

    @PostMapping("/policies/preview")
    @Operation(summary = "Preview a reusable graph organization policy",
            description = "Reviews PREFER, REQUIRE or EXCLUDE for an existing organization and a repository-scoped block identity. A null mode removes the direct rule. Requires the exact target revision and changes no state.")
    public ResponseEntity<PreviewResult> previewPolicy(@RequestBody PolicyRequest request,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch) throws IOException {
        requireRevision(request.context(), ifMatch, ifNoneMatch);
        return response(request.context()).body(service.previewPolicy(resolver.resolveCurrentRepositoryContext(), request));
    }

    @PostMapping("/policies")
    @Operation(summary = "Save a reviewed organization policy",
            description = "Applies the exact previewed policy as one undoable semantic edit. Effective inheritance follows the selected organization's ancestry. Outstanding required or excluded graph obligations remain visible.")
    public ResponseEntity<Applied> policy(@RequestBody PolicyRequest request,
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch) throws IOException {
        requireRevision(request.context(), ifMatch, ifNoneMatch);
        var result = service.setPolicy(resolver.resolveCurrentRepositoryContext(), request);
        return response(result.accepted().context()).body(result);
    }

    private RepositoryContext readContext(Map<String,String> pins) {
        var target = resolver.resolveCurrentRepositoryContext();
        var context = Context.of(target, null);
        if (mismatch(pins, "repositoryId", context.repositoryId()) || mismatch(pins, "workspaceScopeKey", context.workspaceScopeKey())
                || mismatch(pins, "branch", context.branch()) || mismatch(pins, "workspaceId", Objects.toString(target.workspaceId(), "")))
            throw new CommandProblem("CONTEXT_CHANGED", "context", "The exact selected context changed", List.of());
        return target;
    }

    private static boolean mismatch(Map<String,String> pins, String key, String value) {
        return pins.containsKey(key) && !Objects.equals(pins.get(key), value);
    }
    private static void requireRevision(Context context, String ifMatch, String ifNoneMatch) {
        if (ifMatch == null) throw new MissingRevision();
        if (ifNoneMatch != null || !("\"workspace-revision-" + context.revision() + "\"").equals(ifMatch))
            throw new IllegalArgumentException("HTTP precondition must match the exact workspace revision");
    }
    private static ResponseEntity.BodyBuilder response(Context context) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).eTag("\"workspace-revision-" + context.revision() + "\"")
                .header("X-Taxonomy-Semantic-Revision", Long.toString(context.revision()));
    }
    private static final class MissingRevision extends IllegalArgumentException {}

    @ExceptionHandler(MissingRevision.class)
    public ResponseEntity<Map<String,String>> missing() {
        return ResponseEntity.status(428).cacheControl(CacheControl.noStore()).body(Map.of("code", "PRECONDITION_REQUIRED",
                "detail", "An exact semantic revision If-Match is required"));
    }
    @ExceptionHandler(RevisionConflict.class)
    public ResponseEntity<Map<String,Object>> stale(RevisionConflict error) {
        return ResponseEntity.status(412).cacheControl(CacheControl.noStore()).body(Map.of("code", "REVISION_MOVED",
                "detail", "Refresh the target and preview again", "expectedRevision", error.expected(), "currentRevision", error.actual()));
    }
    @ExceptionHandler(CommandProblem.class)
    public ResponseEntity<Map<String,Object>> problem(CommandProblem error) {
        int status = switch (error.code()) {
            case "NOT_FOUND", "BUILDING_BLOCK_NOT_FOUND" -> 404;
            case "READ_ONLY" -> 403;
            case "CONTEXT_CHANGED", "COMMAND_ID_REUSED", "PREVIEW_CHANGED", "SOURCE_CHANGED", "VERSION_CHANGED",
                    "CHECKPOINT_PENDING", "BLOCK_LOCAL_CONFLICT", "BLOCK_IDENTITY_CONFLICT", "BLOCK_PREVIOUS_VERSION", "IMMUTABLE_BLOCK_VERSION" -> 409;
            default -> 422;
        };
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(Map.of("code", error.code(), "field", error.field(),
                "detail", error.getMessage(), "dependencies", error.dependencies()));
    }
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String,String>> invalid(IllegalArgumentException error) {
        return ResponseEntity.badRequest().cacheControl(CacheControl.noStore())
                .body(Map.of("code", "INVALID_COMMAND", "detail", Objects.toString(error.getMessage(), "Invalid building block intent")));
    }
    @ExceptionHandler(IOException.class)
    public ResponseEntity<Map<String,String>> unavailable() {
        return ResponseEntity.status(503).cacheControl(CacheControl.noStore())
                .body(Map.of("code", "GIT_UNAVAILABLE", "detail", "Storage is unavailable; retry the same command identity"));
    }
}
