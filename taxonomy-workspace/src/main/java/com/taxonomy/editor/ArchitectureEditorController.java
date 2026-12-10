package com.taxonomy.editor;

import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Schema;

import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;

import com.taxonomy.dsl.command.ArchitectureCommand.*;
import com.taxonomy.dsl.command.ArchitectureDslCommands;
import com.taxonomy.dsl.command.ArchitectureDslCommands.CommandProblem;
import com.taxonomy.dsl.model.ArchitectureOrganization;
import com.taxonomy.dsl.model.CatalogueDefinitionResolver;
import com.taxonomy.dsl.model.CatalogueResponsibility;
import com.taxonomy.editor.persistence.EditorJournal.RevisionConflict;
import com.taxonomy.exchange.CatalogueResponsibilityWorkbook;
import org.springframework.http.MediaType;
import org.springframework.web.multipart.MultipartFile;
import com.taxonomy.editor.ArchitectureCommandPort.*;
import com.taxonomy.workspace.service.RepositoryContext;
import com.taxonomy.workspace.service.WorkspaceResolver;
import org.eclipse.jgit.lib.ObjectId;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Controller
@Tag(name = "Architecture editor")
public class ArchitectureEditorController {
    private final ArchitectureEditorService service;
    private final ArchitectureEditorProjection projection;
    private final WorkspaceResolver resolver;
    private final Optional<ArchitectureEditPermission> editPermission;
    private WorkspaceCollaborationService collaboration;

    @org.springframework.beans.factory.annotation.Autowired
    public void setCollaboration(WorkspaceCollaborationService collaboration) {
        this.collaboration = collaboration;
    }

    public ArchitectureEditorController(ArchitectureEditorService service, ArchitectureEditorProjection projection,
                                        WorkspaceResolver resolver) {
        this(service, projection, resolver, Optional.empty());
    }

    @Autowired
    public ArchitectureEditorController(ArchitectureEditorService service, ArchitectureEditorProjection projection,
                                        WorkspaceResolver resolver, Optional<ArchitectureEditPermission> editPermission) {
        this.service = service;
        this.projection = projection;
        this.resolver = resolver;
        this.editPermission = editPermission;
    }

    @GetMapping("/architecture/editor")
    public String page(@RequestParam org.springframework.util.MultiValueMap<String,String> coordinates) {
        return ArchitectureWorkspaceRedirect.working(coordinates);
    }

    public String page() { return page(new org.springframework.util.LinkedMultiValueMap<>()); }

    @GetMapping("/api/architecture/editor")
    @ResponseBody
    @io.swagger.v3.oas.annotations.Operation(summary = "Read the scoped architecture editor state",
            description = "Reads the authorized repository, workspace and branch at the selected retained semantic revision or Git checkpoint. Supplied scope pins must match the selected context. Returns source and ETag headers; this read does not execute an edit.")
    @ApiResponse(responseCode = "200", description = "Read the scoped architecture editor state response")
    public ResponseEntity<ArchitectureEditorProjection.View> read(
            @Parameter(description = "Optional repository pin; must match the authenticated selected context")
            @RequestParam(required = false) String repositoryId,
            @Parameter(description = "Optional workspace scope pin; must match the authenticated selected context")
            @RequestParam(required = false) String workspaceScopeKey,
            @Parameter(description = "Optional branch pin; must match the authenticated selected context")
            @RequestParam(required = false) String branch,
            @Parameter(description = "Exact retained Git checkpoint SHA; omit to read semantic workspace state")
            @RequestParam(required = false) String commit,
            @Parameter(description = "Retained semantic revision to read; distinct from a Git checkpoint SHA")
            @RequestParam(required = false) Long revision,
            @Parameter(description = "Server layout: stable (default) or reduce-crossings")
            @RequestParam(required = false) String layout,
            @Parameter(description = "Optional retained workspace revision supplying the explicit optimized ordering")
            @RequestParam(required = false) Long layoutRevision,
            @Parameter(description = "Optional canonical view identity in the selected retained revision or checkpoint; omit to read the full model")
            @RequestParam(required = false) String viewId) throws IOException {
        var strategy = com.taxonomy.diagram.DiagramLayout.Strategy.fromId(layout);
        RepositoryContext context = readContext(repositoryId, workspaceScopeKey, branch);
        var document = service.read(context, commit, revision);
        ArchitectureEditorProjection.requireLayoutRevision(document, strategy, layoutRevision);
        var reference = layoutRevision == null ? null : service.read(context, null, layoutRevision);
        var result = projection.project(document, mayEdit(), strategy, reference, viewId);
        if (collaboration != null) result = result.withCollaboration(collaboration.status(context));
        return documentResponse(document).body(result);
    }

    public record SharingRequest(Context context, Boolean enabled) {
        public SharingRequest {
            if (context == null || enabled == null) throw new IllegalArgumentException("Context and an explicit sharing choice are required");
        }
    }

    @PostMapping("/api/architecture/editor/collaboration")
    @ResponseBody
    @io.swagger.v3.oas.annotations.Operation(summary = "Enable or disable shared editing of this working copy",
            description = "Only the working-copy owner may opt in. Active explicit source-repository contributors can then join the exact workspace link. Private workspaces remain the default; disabling sharing retains all accepted operations.")
    public ResponseEntity<WorkspaceCollaborationService.Status> share(
            @RequestBody SharingRequest request,
            @Parameter(description = "Required ETag of the exact semantic revision, in the form \"workspace-revision-N\"", required = true, schema = @Schema(type = "string", pattern = "\"workspace-revision-[0-9]+\""))
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch) throws IOException {
        requireRevision(request.context(), ifMatch, null);
        return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(collaboration.setEnabled(resolver.resolveCurrentRepositoryContext(), request.context(), request.enabled()));
    }

    public ResponseEntity<ArchitectureEditorProjection.View> read(String repositoryId, String workspaceScopeKey,
            String branch, String commit, Long revision, String layout, Long layoutRevision) throws IOException {
        return read(repositoryId, workspaceScopeKey, branch, commit, revision, layout, layoutRevision, null);
    }

    public ResponseEntity<ArchitectureEditorProjection.View> read(String repositoryId, String workspaceScopeKey,
            String branch, String commit, Long revision) throws IOException {
        return read(repositoryId, workspaceScopeKey, branch, commit, revision, null, null);
    }

    public record CatalogueDirectory(Context context, boolean editable, List<ArchitectureOrganization> organizations,
                                     List<CatalogueResponsibility> assignments, List<CatalogueDefinitionResolver.Node> catalogue) {
        public CatalogueDirectory {
            organizations = List.copyOf(organizations);
            assignments = List.copyOf(assignments);
            catalogue = List.copyOf(catalogue);
        }
    }

    @GetMapping("/api/architecture/editor/catalogue-responsibilities")
    @ResponseBody
    @io.swagger.v3.oas.annotations.Operation(summary = "Read organizational assignments on catalogue elements",
            description = "Returns catalogue elements, organizations and their assignments for the authorized workspace state, retained semantic revision or Git checkpoint.")
    public ResponseEntity<CatalogueDirectory> catalogueDirectory(
            @Parameter(description = "Optional repository pin that must match the authenticated context.")
            @RequestParam(required = false) String repositoryId,
            @Parameter(description = "Optional workspace scope pin that must match the authenticated context.")
            @RequestParam(required = false) String workspaceScopeKey,
            @Parameter(description = "Optional branch pin that must match the authenticated context.")
            @RequestParam(required = false) String branch,
            @Parameter(description = "Exact retained Git checkpoint SHA. Omit to read semantic workspace state.")
            @RequestParam(required = false) String commit,
            @Parameter(description = "Retained semantic workspace revision number.")
            @RequestParam(required = false) Long revision) throws IOException {
        var context = readContext(repositoryId, workspaceScopeKey, branch);
        var document = service.read(context, commit, revision);
        return documentResponse(document).body(directory(document, commit == null && revision == null && mayEdit()));
    }

    private CatalogueDirectory directory(ArchitectureEditorService.Document document, boolean mayEdit) {
        var model = new ArchitectureDslCommands().model(document.dsl());
        return new CatalogueDirectory(document.context(), ArchitectureEditorProjection.editable(document, mayEdit),
                model.getOrganizations(), model.getCatalogueResponsibilities(), service.catalogueNodes(model));
    }

    @GetMapping(value = "/api/architecture/editor/catalogue-responsibilities.xlsx",
            produces = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
    @io.swagger.v3.oas.annotations.Operation(summary = "Download direct catalogue responsibilities as an Excel workbook",
            description = "Exports one row per explicit catalogue assignment at the selected workspace revision or Git checkpoint. Inherited assignments remain implicit.")
    public ResponseEntity<byte[]> exportCatalogueWorkbook(
            @Parameter(description = "Repository selected for the workbook export.")
            @RequestParam String repositoryId,
            @Parameter(description = "Workspace owning the catalogue assignments.")
            @RequestParam String workspaceScopeKey,
            @Parameter(description = "Selected architecture branch.")
            @RequestParam String branch,
            @Parameter(description = "Optional retained Git checkpoint SHA to export.")
            @RequestParam(required = false) String commit,
            @Parameter(description = "Optional semantic revision to export from the selected workspace.")
            @RequestParam(required = false) Long revision, java.util.Locale locale) throws IOException {
        var document = service.read(readContext(repositoryId, workspaceScopeKey, branch), commit, revision);
        var model = new ArchitectureDslCommands().model(document.dsl());
        var assignments = CatalogueResponsibilityMapping.export(model.getOrganizations(), model.getCatalogueResponsibilities());
        var context = document.context();
        var stand = "WORKSPACE_REVISION".equals(document.source())
                ? new CatalogueResponsibilityWorkbook.ExportStand(context.branch(), context.revision(), null)
                : new CatalogueResponsibilityWorkbook.ExportStand(context.branch(), null, context.commit());
        return documentResponse(document).header(HttpHeaders.CONTENT_DISPOSITION,
                "attachment; filename=\"catalogue-responsibilities.xlsx\"")
                .body(CatalogueResponsibilityWorkbook.write(assignments, locale, stand));
    }

    @PostMapping(value = "/api/architecture/editor/catalogue-responsibilities/workbook/inspect",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @io.swagger.v3.oas.annotations.Operation(summary = "Inspect the first Excel worksheet to choose assignment columns",
            description = "Returns original worksheet row numbers and a bounded sample for the selected editable workspace. Does not modify the catalogue or its organizations.")
    public ResponseEntity<CatalogueResponsibilityWorkbook.Sample> inspectCatalogueWorkbook(
            @RequestPart Context context, @RequestPart MultipartFile file,
            @Parameter(description = "Required ETag for the exact semantic revision displayed in the editor.", required = true)
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Parameter(description = "Unsupported for workbook imports. Supplying this header rejects the request.")
            @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch) throws IOException {
        var repository = workbookContext(context, ifMatch, ifNoneMatch);
        var document = editableWorkbookDocument(repository, context);
        try (var stream = file.getInputStream()) {
            return documentResponse(document).body(CatalogueResponsibilityWorkbook.read(stream).sample());
        }
    }

    @PostMapping(value = "/api/architecture/editor/catalogue-responsibilities/workbook/preview",
            consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @io.swagger.v3.oas.annotations.Operation(summary = "Preview catalogue assignments from selected Excel columns",
            description = "Reads the selected zero-based columns and optional header, resolves catalogue codes and organization paths, and reports row-level conflicts. A valid change yields one undoable command for explicit acceptance at the reviewed revision.")
    public ResponseEntity<CatalogueWorkbookReview> previewCatalogueWorkbook(
            @RequestPart Context context, @RequestPart MultipartFile file,
            @Parameter(description = "Zero-based column index containing the catalogue element ID.")
            @RequestParam int idColumn,
            @Parameter(description = "Zero-based column index containing the organization name or hierarchy path.")
            @RequestParam int organizationColumn,
            @Parameter(description = "Whether to treat the first nonempty worksheet row as a header.")
            @RequestParam boolean header,
            @Parameter(description = "Explicitly omit rows whose taxonomy ID is absent from the selected catalogue. Skipped rows are reported; ambiguous IDs, organizations and conflicting assignments remain blocking.")
            @RequestParam(defaultValue = "false") boolean skipUnknownTaxonomyIds,
            @Parameter(description = "Required ETag for the exact semantic revision displayed in the editor.", required = true)
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Parameter(description = "Unsupported for workbook imports. Supplying this header rejects the request.")
            @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch) throws IOException {
        var repository = workbookContext(context, ifMatch, ifNoneMatch);
        var document = editableWorkbookDocument(repository, context);
        try (var stream = file.getInputStream()) {
            var rows = CatalogueResponsibilityWorkbook.read(stream).select(idColumn, organizationColumn, header);
            var mapping = CatalogueResponsibilityMapping.plan(directory(document, true), rows, skipUnknownTaxonomyIds);
            return documentResponse(document).body(CatalogueWorkbookReview.prepare(service, repository, context, mapping));
        }
    }

    private RepositoryContext workbookContext(Context context, String ifMatch, String ifNoneMatch) {
        requireRevision(context, ifMatch, ifNoneMatch);
        var repository = resolver.resolveCurrentRepositoryContext();
        ArchitectureEditorService.requireContext(repository, context);
        return repository;
    }

    private ArchitectureEditorService.Document editableWorkbookDocument(RepositoryContext repository, Context expected)
            throws IOException {
        var document = service.read(repository, null, null);
        if (expected.revision() != document.context().revision()) {
            throw new RevisionConflict(expected.revision(), document.context().revision());
        }
        if (!Objects.equals(expected.commit(), document.context().commit())) {
            throw new CommandProblem("CONTEXT_CHANGED", "commit", "Reload the current catalogue before importing", List.of());
        }
        if (!ArchitectureEditorProjection.editable(document, mayEdit())) {
            throw new CommandProblem("READ_ONLY", "context", "Select an editable workspace to import assignments", List.of());
        }
        return document;
    }

    @PostMapping("/api/architecture/editor/preview")
    @ResponseBody
    @io.swagger.v3.oas.annotations.Operation(summary = "Preview a semantic editor command",
            description = "Validates and previews the bounded typed command in the selected repository without applying the edit. Requires the exact semantic revision If-Match; If-None-Match is not a substitute.")
    @ApiResponse(responseCode = "200", description = "Preview a semantic editor command response")
    @ApiResponse(responseCode = "400", description = "Invalid command or mismatched HTTP revision format")
    @ApiResponse(responseCode = "412", description = "Semantic revision moved")
    @ApiResponse(responseCode = "428", description = "Required semantic revision If-Match is missing")
    @ApiResponse(responseCode = "409", description = "Command, checkpoint or dependencies conflict")
    @ApiResponse(responseCode = "422", description = "Semantic command validation failed")
    @ApiResponse(responseCode = "503", description = "Git storage unavailable")
    public ResponseEntity<Preview> preview(@RequestBody WireCommand body,
            @Parameter(description = "Required ETag of the exact semantic revision, in the form \"workspace-revision-N\"", required = true, schema = @Schema(type = "string", pattern = "\"workspace-revision-[0-9]+\""))
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Parameter(description = "Not supported for semantic editor commands; supplying this header is rejected")
            @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch) throws IOException {
        Command command = command(body, ifMatch, ifNoneMatch);
        Preview result = service.preview(resolver.resolveCurrentRepositoryContext(), command);
        return response(HttpStatus.OK, result.context()).body(result);
    }

    @PostMapping("/api/architecture/editor/commands")
    @ResponseBody
    @io.swagger.v3.oas.annotations.Operation(summary = "Execute an idempotent semantic editor command",
            description = "Executes the bounded command using its command metadata and exact workspace revision. Returns 200 when the projection is ready or 202 when the command is accepted but projection work remains. Undo/redo use an explicit target operation, not a Git reset.")
    @ApiResponse(responseCode = "200", description = "Execute an idempotent semantic editor command response")
    @ApiResponse(responseCode = "400", description = "Invalid command or mismatched HTTP revision format")
    @ApiResponse(responseCode = "412", description = "Semantic revision moved")
    @ApiResponse(responseCode = "428", description = "Required semantic revision If-Match is missing")
    @ApiResponse(responseCode = "409", description = "Command, checkpoint or dependencies conflict")
    @ApiResponse(responseCode = "422", description = "Semantic command validation failed")
    @ApiResponse(responseCode = "503", description = "Git storage unavailable")
    @ApiResponse(responseCode = "202", description = "Durable command accepted; projection is not yet ready")
    public ResponseEntity<Accepted> execute(@RequestBody WireCommand body,
            @Parameter(description = "Required ETag of the exact semantic revision, in the form \"workspace-revision-N\"", required = true, schema = @Schema(type = "string", pattern = "\"workspace-revision-[0-9]+\""))
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Parameter(description = "Not supported for semantic editor commands; supplying this header is rejected")
            @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch) throws IOException {
        Accepted result = service.execute(resolver.resolveCurrentRepositoryContext(), command(body, ifMatch, ifNoneMatch));
        return response("READY".equals(result.projectionState()) ? HttpStatus.OK : HttpStatus.ACCEPTED,
                result.context()).body(result);
    }

    @PostMapping("/api/architecture/editor/change-sets/preview")
    @ResponseBody
    @io.swagger.v3.oas.annotations.Operation(summary = "Review a Git-bound architecture change set",
            description = "Validates an element, a relationship and a requirement allocation against the exact Git checkpoint and semantic revision. Returns the before and after of each changed block without editing the workspace.")
    public ResponseEntity<ArchitectureChangeSet.Preview> previewChangeSet(@RequestBody ArchitectureChangeSet.Request request,
            @Parameter(description = "Required exact semantic revision ETag", required = true)
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Parameter(description = "Not supported for architecture change sets; supplying this header is rejected")
            @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch) throws IOException {
        requireRevision(request.context(), ifMatch, ifNoneMatch);
        var result = service.previewChangeSet(resolver.resolveCurrentRepositoryContextForRead(), request);
        return response(HttpStatus.OK, result.context()).body(result);
    }

    @PostMapping("/api/architecture/editor/change-sets/accept")
    @ResponseBody
    @io.swagger.v3.oas.annotations.Operation(summary = "Accept the reviewed architecture change set as one checkpoint",
            description = "Requires the exact reviewed payload, preview fingerprint, semantic revision and target Git HEAD. Publishes a single audit checkpoint, or returns a conflict when the target branch has moved.")
    public ResponseEntity<CheckpointAccepted> acceptChangeSet(@RequestBody ArchitectureChangeSet.Request request,
            @Parameter(description = "Required exact semantic revision ETag", required = true)
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Parameter(description = "Not supported for architecture change sets; supplying this header is rejected")
            @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch) throws IOException {
        requireRevision(request.context(), ifMatch, ifNoneMatch);
        var result = service.acceptChangeSet(resolver.resolveCurrentRepositoryContext(), request);
        return response(HttpStatus.OK, result.context()).body(result);
    }

    @PostMapping("/api/architecture/editor/rebuild")
    @ResponseBody
    @io.swagger.v3.oas.annotations.Operation(summary = "Rebuild the editor projection",
            description = "Rebuilds the projection of the exact authorized semantic workspace revision. If-Match must equal the supplied context's workspace-revision ETag; this does not create a semantic edit.")
    @ApiResponse(responseCode = "200", description = "Rebuild the editor projection response")
    @ApiResponse(responseCode = "400", description = "Invalid command or mismatched HTTP revision format")
    @ApiResponse(responseCode = "412", description = "Semantic revision moved")
    @ApiResponse(responseCode = "428", description = "Required semantic revision If-Match is missing")
    @ApiResponse(responseCode = "409", description = "Command, checkpoint or dependencies conflict")
    @ApiResponse(responseCode = "422", description = "Semantic command validation failed")
    @ApiResponse(responseCode = "503", description = "Git storage unavailable")
    public ResponseEntity<Map<String, String>> rebuild(@RequestBody Context context,
            @Parameter(description = "Required ETag of the exact semantic revision, in the form \"workspace-revision-N\"", required = true, schema = @Schema(type = "string", pattern = "\"workspace-revision-[0-9]+\""))
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch) throws IOException {
        requireRevision(context, ifMatch, null);
        return response(HttpStatus.OK, context).body(Map.of("projectionState",
                service.rebuild(resolver.resolveCurrentRepositoryContext(), context)));
    }

    /** A bounded wire union is converted immediately to typed application/domain commands. No full graph payload exists. */
    public record WireCommand(Context context, Metadata metadata, String kind, String id, String type,
                              Map<String, String> properties, String sourceId, String relationType, String targetId,
                              String status, String parentId, String targetOperationId,
                              List<PackagePlacement> placements, java.util.Set<String> completeParentScopes,
                              PlanningEdit planning, List<RelationCreation> relations, ImportCatalogueResponsibilities catalogueImport) {
        public WireCommand(Context context, Metadata metadata, String kind, String id, String type,
                           Map<String, String> properties, String sourceId, String relationType, String targetId,
                           String status, String parentId, String targetOperationId,
                           List<PackagePlacement> placements, java.util.Set<String> completeParentScopes,
                           PlanningEdit planning, List<RelationCreation> relations) {
            this(context, metadata, kind, id, type, properties, sourceId, relationType, targetId,
                    status, parentId, targetOperationId, placements, completeParentScopes, planning, relations, null);
        }
        public WireCommand(Context context, Metadata metadata, String kind, String id, String type,
                           Map<String, String> properties, String sourceId, String relationType, String targetId,
                           String status, String parentId, String targetOperationId,
                           List<PackagePlacement> placements, java.util.Set<String> completeParentScopes,
                           PlanningEdit planning) {
            this(context, metadata, kind, id, type, properties, sourceId, relationType, targetId,
                    status, parentId, targetOperationId, placements, completeParentScopes, planning, List.of());
        }
        public WireCommand(Context context, Metadata metadata, String kind, String id, String type,
                           Map<String, String> properties, String sourceId, String relationType, String targetId,
                           String status, String parentId, String targetOperationId,
                           List<PackagePlacement> placements, java.util.Set<String> completeParentScopes) {
            this(context, metadata, kind, id, type, properties, sourceId, relationType, targetId,
                    status, parentId, targetOperationId, placements, completeParentScopes, null);
        }
        public WireCommand(Context context, Metadata metadata, String kind, String id, String type,
                           Map<String, String> properties, String sourceId, String relationType, String targetId,
                           String status, String parentId, String targetOperationId) {
            this(context, metadata, kind, id, type, properties, sourceId, relationType, targetId,
                    status, parentId, targetOperationId, List.of(), java.util.Set.of());
        }
        public WireCommand {
            if (context == null || metadata == null || kind == null) throw new IllegalArgumentException("Context, metadata and kind are required");
            if (properties != null && properties.values().stream().anyMatch(Objects::isNull)) {
                throw new IllegalArgumentException("Property values must be strings");
            }
            properties = properties == null ? Map.of() : Map.copyOf(properties);
            placements = placements == null ? List.of() : List.copyOf(placements);
            completeParentScopes = completeParentScopes == null ? java.util.Set.of() : java.util.Set.copyOf(completeParentScopes);
            if (relations != null && (relations.size() > 32 || relations.stream().anyMatch(Objects::isNull))) {
                throw new IllegalArgumentException("Relationships must contain up to 32 entries");
            }
            relations = relations == null ? List.of() : List.copyOf(relations);
        }
    }

    public record PlanningEdit(String entryId, String profile, String version, Map<String, String> values) {}
    public record RelationCreation(String sourceId, String relationType, String targetId, Map<String, String> properties) {}

    private static PlanningEdit planning(WireCommand body) {
        if (body.planning() == null) throw new IllegalArgumentException("Planning edit is required");
        return body.planning();
    }

    private static Command command(WireCommand body, String ifMatch, String ifNoneMatch) {
        requireRevision(body.context(), ifMatch, ifNoneMatch);
        Operation operation = switch (body.kind()) {
            case "SET_ARCHITECTURE_BRIEF" -> new SemanticCommand(new SetArchitectureBrief(body.properties()));
            case "SET_ARCHITECTURE_REFERENCE" -> new SemanticCommand(new SetArchitectureReference(body.id(), body.properties()));
            case "DELETE_ARCHITECTURE_REFERENCE" -> new SemanticCommand(new DeleteArchitectureReference(body.id()));
            case "SET_PLANNING" -> {
                PlanningEdit p = planning(body);
                yield new SemanticCommand(new SetRequirementPlanning(body.id(),
                        new com.taxonomy.dsl.planning.PlanningEntry(p.entryId(), p.profile(), p.version(), "MANUAL", p.values())));
            }
            case "DELETE_PLANNING" -> new SemanticCommand(new DeleteRequirementPlanning(body.id(), planning(body).entryId()));
            case "CREATE_PACKAGE" -> new SemanticCommand(new CreateArchitecturePackage("pkg-" + body.metadata().commandId(), body.properties()));
            case "UPDATE_PACKAGE" -> new SemanticCommand(new UpdateArchitecturePackage(body.id(), body.properties()));
            case "UPSERT_ORGANIZATION" -> new SemanticCommand(new UpsertOrganization(body.id(), body.properties()));
            case "DELETE_ORGANIZATION" -> new SemanticCommand(new DeleteOrganization(body.id()));
            case "SET_FRAGMENT_PREFERENCE" -> new SemanticCommand(new SetFragmentPreference(body.id(),
                    body.properties().get("fragmentId"), body.properties().get("elementId")));
            case "SET_CATALOGUE_RESPONSIBILITY" -> new SemanticCommand(
                    new SetCatalogueResponsibility(body.id(), body.properties().get(CatalogueResponsibility.ORGANIZATION)));
            case "IMPORT_CATALOGUE_RESPONSIBILITIES" -> {
                if (body.catalogueImport() == null) throw new IllegalArgumentException("A catalogue import is required");
                yield new SemanticCommand(body.catalogueImport());
            }
            case "DELETE_PACKAGE" -> new SemanticCommand(new DeleteArchitecturePackage(body.id()));
            case "SET_PACKAGE_PLACEMENTS" -> new SemanticCommand(new SetArchitecturePackagePlacements(body.placements(), body.completeParentScopes()));
            case "UPSERT_REQUIREMENT_MAPPING" -> new SemanticCommand(new UpsertRequirementMapping(body.sourceId(), body.targetId(), body.metadata().rationale(), body.properties()));
            case "DELETE_REQUIREMENT_MAPPING" -> new SemanticCommand(new DeleteRequirementMapping(body.sourceId(), body.targetId()));
            case "CREATE_ELEMENT" -> new SemanticCommand(new CreateArchitectureElement("arch-" + body.metadata().commandId(), body.type(), body.properties()));
            case "UPDATE_ELEMENT" -> new SemanticCommand(new UpdateArchitectureElement(body.id(), body.type(), body.properties()));
            case "DELETE_ELEMENT" -> new SemanticCommand(new DeleteArchitectureElement(body.id()));
            case "CREATE_RELATION" -> new SemanticCommand(new CreateArchitectureRelation(relation(body), body.status(), body.properties()));
            case "CREATE_RELATIONS" -> new SemanticCommand(new CreateArchitectureRelations(body.relations().stream()
                    .map(relation -> new CreateArchitectureRelation(
                            relation(relation.sourceId(), relation.relationType(), relation.targetId()), "accepted",
                            relation.properties() == null ? Map.of() : relation.properties())).toList()));
            case "UPDATE_RELATION" -> new SemanticCommand(new UpdateArchitectureRelation(relation(body), body.status()));
            case "DELETE_RELATION" -> new SemanticCommand(new DeleteArchitectureRelation(relation(body)));
            case "MOVE_ELEMENT" -> new SemanticCommand(new MoveOrGroupElement(body.id(), body.parentId()));
            case "UNDO" -> new UndoArchitectureCommand(requireTarget(body.targetOperationId()));
            case "REDO" -> new RedoArchitectureCommand(requireTarget(body.targetOperationId()));
            default -> throw new IllegalArgumentException("Unsupported semantic command");
        };
        return new Command(body.context(), body.metadata(), operation);
    }

    private static RelationKey relation(WireCommand body) {
        return relation(body.sourceId(), body.relationType(), body.targetId());
    }

    private static RelationKey relation(String sourceId, String relationType, String targetId) {
        if (sourceId == null || relationType == null || targetId == null) throw new IllegalArgumentException("Relation identity is required");
        return new RelationKey(sourceId, relationType, targetId);
    }

    private static UUID requireTarget(String target) {
        if (target == null) throw new IllegalArgumentException("Target operation ID is required");
        return UUID.fromString(target);
    }

    private RepositoryContext readContext(String repositoryId, String workspaceScopeKey, String branch) {
        RepositoryContext context = resolver.resolveCurrentRepositoryContext();
        Context current = Context.of(context, null);
        if ((repositoryId != null && !repositoryId.equals(current.repositoryId()))
                || (workspaceScopeKey != null && !workspaceScopeKey.equals(current.workspaceScopeKey()))
                || (branch != null && !branch.equals(current.branch()))) {
            throw new CommandProblem("NOT_FOUND", "context", "This exact context is not selected or accessible", List.of());
        }
        return context;
    }

    private boolean mayEdit() {
        return ArchitectureEditPermission.allowed(SecurityContextHolder.getContext().getAuthentication(), editPermission);
    }

    private static ResponseEntity.BodyBuilder documentResponse(ArchitectureEditorService.Document document) {
        if ("GIT_CHECKPOINT".equals(document.source())) {
            return ResponseEntity.ok().header(HttpHeaders.CACHE_CONTROL, "no-store")
                    .eTag(commitEtag(document.context().commit()))
                    .header("X-Taxonomy-Source", document.source());
        }
        return response(HttpStatus.OK, document.context()).header("X-Taxonomy-Source", document.source());
    }

    @PostMapping("/api/architecture/editor/versions/recover")
    @ResponseBody
    @io.swagger.v3.oas.annotations.Operation(summary = "Reconcile editor version state",
            description = "Explicitly reconciles the editor's version state with its retained journal/checkpoint in the authorized repository. Returns 204 without executing an arbitrary new semantic command.")
    @ApiResponse(responseCode = "204", description = "Reconcile editor version state response")
    public ResponseEntity<Void> recoverVersion() throws IOException {
        service.reconcileVersion(resolver.resolveCurrentRepositoryContext());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/api/architecture/editor/versions/reconciliation/preview")
    @ResponseBody
    @io.swagger.v3.oas.annotations.Operation(summary = "Preview explicit reconciliation of local edits and a moved Git version",
            description = "Reads both original sources at the exact workspace revision. Shared block or document annotation changes require LOCAL/INCOMING choices and a fresh preview of those choices. Does not write the journal or Git.")
    public ResponseEntity<ArchitectureReconciliationProjection.Preview> previewReconciliation(
            @RequestBody ArchitectureEditorService.ReconciliationRequest request,
            @Parameter(description = "Required ETag of the request context's exact semantic revision, in the form \"workspace-revision-N\"; a missing header returns 428", required = true, schema = @Schema(type = "string", pattern = "\"workspace-revision-[0-9]+\""))
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Parameter(description = "Not supported for reconciliation; supplying this header is rejected and cannot replace If-Match")
            @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch) throws IOException {
        requireRevision(request.context(), ifMatch, ifNoneMatch);
        var result = service.previewReconciliation(resolver.resolveCurrentRepositoryContext(), request);
        return response(HttpStatus.OK, result.context()).body(projection.compare(result));
    }

    @PostMapping("/api/architecture/editor/versions/reconciliation/accept")
    @ResponseBody
    @io.swagger.v3.oas.annotations.Operation(summary = "Accept the exact previewed reconciliation and checkpoint it",
            description = "Binds the source choices to the repository, workspace, revision, Git HEAD and preview fingerprint. Appends one durable reconciliation and checkpoints through the existing retryable publication boundary. No client-supplied replacement document is accepted.")
    public ResponseEntity<CheckpointAccepted> acceptReconciliation(
            @RequestBody ArchitectureEditorService.ReconciliationRequest request,
            @Parameter(description = "Required ETag of the request context's exact semantic revision, in the form \"workspace-revision-N\"; a missing header returns 428", required = true, schema = @Schema(type = "string", pattern = "\"workspace-revision-[0-9]+\""))
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch,
            @Parameter(description = "Not supported for reconciliation; supplying this header is rejected and cannot replace If-Match")
            @RequestHeader(value = HttpHeaders.IF_NONE_MATCH, required = false) String ifNoneMatch) throws IOException {
        requireRevision(request.context(), ifMatch, ifNoneMatch);
        var result = service.acceptReconciliation(resolver.resolveCurrentRepositoryContext(), request);
        return response(HttpStatus.OK, result.context()).body(result);
    }

    private static String etag(Context context) { return "\"workspace-revision-" + context.revision() + "\""; }

    private static String commitEtag(String commitId) {
        return '"' + ObjectId.fromString(commitId).name() + '"';
    }

    private static void requireRevision(Context context, String ifMatch, String ifNoneMatch) {
        if (ifMatch == null) {
            throw new PreconditionRequiredException("An exact semantic revision If-Match header is required");
        }
        if (ifNoneMatch != null || !etag(context).equals(ifMatch)) {
            throw new IllegalArgumentException("HTTP precondition must match the semantic workspace revision");
        }
    }

    static final class PreconditionRequiredException extends IllegalArgumentException {
        PreconditionRequiredException(String message) {
            super(message);
        }
    }

    private static ResponseEntity.BodyBuilder response(HttpStatus status, Context context) {
        return ResponseEntity.status(status).header(HttpHeaders.CACHE_CONTROL, "no-store")
                .header(HttpHeaders.ETAG, etag(context))
                .header("X-Taxonomy-Semantic-Revision", Long.toString(context.revision()));
    }

    @PostMapping("/api/architecture/editor/checkpoints")
    @ResponseBody
    @io.swagger.v3.oas.annotations.Operation(summary = "Create an editor Git checkpoint",
            description = "Creates a Git checkpoint for the explicit semantic revision after checking its If-Match ETag. Semantic operation history remains separate from Git checkpoints; returns the checkpoint receipt.")
    @ApiResponse(responseCode = "200", description = "Create an editor Git checkpoint response")
    @ApiResponse(responseCode = "400", description = "Invalid command or mismatched HTTP revision format")
    @ApiResponse(responseCode = "412", description = "Semantic revision moved")
    @ApiResponse(responseCode = "428", description = "Required semantic revision If-Match is missing")
    @ApiResponse(responseCode = "409", description = "Command, checkpoint or dependencies conflict")
    @ApiResponse(responseCode = "422", description = "Semantic command validation failed")
    @ApiResponse(responseCode = "503", description = "Git storage unavailable")
    public ResponseEntity<CheckpointAccepted> checkpoint(@RequestBody CreateCheckpointCommand command,
            @Parameter(description = "Required ETag of the exact semantic revision, in the form \"workspace-revision-N\"", required = true, schema = @Schema(type = "string", pattern = "\"workspace-revision-[0-9]+\""))
            @RequestHeader(value = HttpHeaders.IF_MATCH, required = false) String ifMatch) throws IOException {
        requireRevision(command.context(), ifMatch, null);
        var result = service.checkpoint(resolver.resolveCurrentRepositoryContext(), command);
        return response(HttpStatus.OK, result.context()).body(result);
    }

    @PostMapping("/api/architecture/editor/checkpoints/resume")
    @ResponseBody
    @io.swagger.v3.oas.annotations.Operation(summary = "Resume an interrupted editor checkpoint",
            description = "Resumes the retained checkpoint operation in the authorized repository rather than creating a new semantic command. Returns the checkpoint receipt and the current semantic revision headers.")
    @ApiResponse(responseCode = "200", description = "Resume an interrupted editor checkpoint response")
    public ResponseEntity<CheckpointAccepted> resumeCheckpoint() throws IOException {
        var result = service.resumeCheckpoint(resolver.resolveCurrentRepositoryContext());
        return response(HttpStatus.OK, result.context()).body(result);
    }

    @ExceptionHandler(RevisionConflict.class)
    @ResponseBody
    public ResponseEntity<Map<String, Object>> conflict(RevisionConflict error) {
        return ResponseEntity.status(HttpStatus.PRECONDITION_FAILED).body(Map.of(
                "code", "REVISION_MOVED", "detail", "The workspace changed. Refresh, compare and preview again.",
                "expectedRevision", error.expected(), "currentRevision", error.actual()));
    }

    @ExceptionHandler(PreconditionRequiredException.class)
    @ResponseBody
    public ResponseEntity<Map<String, String>> missingPrecondition(Exception error) {
        return ResponseEntity.status(428).body(Map.of("code", "PRECONDITION_REQUIRED", "detail", error.getMessage()));
    }

    @ExceptionHandler(CommandProblem.class)
    @ResponseBody
    public ResponseEntity<Map<String, Object>> problem(CommandProblem error) {
        int status = switch (error.code()) {
            case "NOT_FOUND" -> 404;
            case "READ_ONLY" -> 403;
            case "PORTFOLIO_UNAVAILABLE" -> 503;
            case "CONTEXT_CHANGED", "CATALOGUE_REVISION_CHANGED", "UNDO_CONFLICT", "ALREADY_INVERTED", "COMMAND_ID_REUSED", "DEPENDENCIES_EXIST", "CHECKPOINT_PENDING", "CHECKPOINT_CONFLICT", "CHECKPOINT_REQUIRED", "VERSION_CHANGED", "RECONCILIATION_CONFLICT", "PREVIEW_CHANGED", "NO_RECONCILIATION", "PORTFOLIO_RECONCILIATION_REQUIRED" -> 409;
            default -> 422;
        };
        return ResponseEntity.status(status).body(Map.of("code", error.code(), "field", error.field(),
                "detail", error.getMessage(), "dependencies", error.dependencies()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseBody
    public ResponseEntity<Map<String, String>> invalid(IllegalArgumentException error) {
        return ResponseEntity.badRequest().body(Map.of("code", "INVALID_COMMAND", "detail", error.getMessage() == null ? "Invalid command" : error.getMessage()));
    }

    @ExceptionHandler(IOException.class)
    @ResponseBody
    public ResponseEntity<Map<String, String>> unavailable() {
        return ResponseEntity.status(503).body(Map.of("code", "GIT_UNAVAILABLE", "detail", "Git storage is unavailable; refresh before retrying the same command identity"));
    }
}
