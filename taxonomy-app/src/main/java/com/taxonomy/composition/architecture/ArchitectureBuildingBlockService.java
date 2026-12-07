package com.taxonomy.composition.architecture;

import com.taxonomy.dsl.command.ArchitectureBuildingBlocks;
import com.taxonomy.dsl.command.ArchitectureBuildingBlocks.*;
import com.taxonomy.dsl.command.ArchitectureCommand;
import com.taxonomy.dsl.command.ArchitectureCommand.*;
import com.taxonomy.dsl.command.ArchitectureDslCommands;
import com.taxonomy.dsl.command.ArchitectureDslCommands.CommandProblem;
import com.taxonomy.dsl.model.CatalogueReference;
import com.taxonomy.editor.ArchitectureCommandPort.*;
import com.taxonomy.editor.ArchitectureEditorService;
import com.taxonomy.identity.StableIdentityHash;
import com.taxonomy.workspace.model.*;
import com.taxonomy.workspace.repository.UserWorkspaceRepository;
import com.taxonomy.workspace.service.*;
import org.springframework.stereotype.Service;
import java.io.IOException;
import java.util.*;

/** Publishes and reuses exact architecture graphs through the existing semantic editor. */
@Service
public class ArchitectureBuildingBlockService {
    private final ArchitectureEditorService editor;
    private final UserWorkspaceRepository workspaces;
    private final SystemRepositoryService repositories;
    private final RepositoryMembershipService membership;
    private WorkspaceActorAccess actorAccess = WorkspaceActorAccess.unavailable();

    public ArchitectureBuildingBlockService(ArchitectureEditorService editor, UserWorkspaceRepository workspaces,
            SystemRepositoryService repositories, RepositoryMembershipService membership) {
        this.editor = editor; this.workspaces = workspaces; this.repositories = repositories; this.membership = membership;
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setActorAccess(WorkspaceActorAccess actorAccess) { this.actorAccess = Objects.requireNonNull(actorAccess); }

    public record SourceRepository(String repositoryId, String displayName, String defaultBranch) {}
    public record Element(String id, String type, String title, String catalogueUuid) {}
    public record Block(String blockId, String version, String title, String description, String digest,
                        List<Element> elements, List<RelationKey> relations, Set<String> interfaceElementIds, Policy mode) {}
    public record Catalogue(String repositoryId, String branch, String commit, List<Block> blocks) {}
    public record Inventory(List<Installation> installations, List<PolicyDecision> policies, List<Requirement> obligations) {}
    public record PublicationRequest(Context context, Metadata metadata, Definition definition, String previewFingerprint) {
        public PublicationRequest { required(context, metadata, definition); }
    }
    public record InstallationRequest(Context context, Metadata metadata, SourcePin source, String instanceId,
                                      Map<String,String> interfaceBindings, String previewFingerprint) {
        public InstallationRequest {
            required(context, metadata, source, instanceId, interfaceBindings);
            ArchitectureBuildingBlocks.instanceViewId(instanceId);
            if (interfaceBindings.size() > 256) throw new IllegalArgumentException("At most 256 interface bindings are allowed");
            interfaceBindings = Map.copyOf(interfaceBindings);
        }
    }
    public record PolicyRequest(Context context, Metadata metadata, String organizationId, String sourceRepositoryId,
                                String blockId, Policy mode, String previewFingerprint) {
        public PolicyRequest { required(context, metadata, organizationId, sourceRepositoryId, blockId); }
    }
    public record PreviewResult(SourcePin source, String instanceId, String viewId, String fingerprint,
                                List<String> conflicts, Preview preview) {}
    public record Applied(Accepted accepted, String viewId) {}
    private record Prepared(Command command, String viewId, SourcePin source, String instanceId, String fingerprint) {}

    public List<SourceRepository> sources(RepositoryContext target) {
        readableTarget(target);
        return repositories.listActiveRepositories().stream()
                .filter(repository -> repository.getLifecycleState() == RepositoryLifecycleState.ACTIVE
                        && membership.canRead(repository, target.username()))
                .sorted(Comparator.comparing(SystemRepository::getRepositoryId))
                .map(repository -> new SourceRepository(repository.getRepositoryId(), repository.getDisplayName(),
                        repository.getDefaultBranch())).toList();
    }

    public Catalogue catalogue(RepositoryContext target, String repositoryId, String branch, String commit) throws IOException {
        readableTarget(target);
        readableRepository(repositoryId, target.username());
        route(branch);
        var source = editor.readSource(RepositoryContext.centralRead(repositoryId, branch, target.username()), commit, null);
        Map<String,Policy> modes = new HashMap<>();
        ArchitectureBuildingBlocks.policies(editor.readSource(target, null, null).dsl()).stream()
                .filter(policy -> repositoryId.equals(policy.repositoryId())).forEach(policy -> modes.put(policy.blockId(), policy.mode()));
        return new Catalogue(repositoryId, branch, source.context().commit(),
                ArchitectureBuildingBlocks.publications(source.dsl()).stream().map(publication -> block(publication, modes.get(publication.blockId())))
                        .sorted(Comparator.comparingInt((Block block) -> priority(block.mode()))
                                .thenComparing(Block::blockId).thenComparing(Block::version)).toList());
    }

    public Inventory inventory(RepositoryContext target, String commit, Long revision) throws IOException {
        readableTarget(target);
        String dsl = editor.readSource(target, commit, revision).dsl();
        return new Inventory(ArchitectureBuildingBlocks.installations(dsl), ArchitectureBuildingBlocks.policies(dsl),
                ArchitectureBuildingBlocks.obligations(dsl));
    }

    public PreviewResult previewPublication(RepositoryContext target, PublicationRequest request) throws IOException {
        return preview(target, publication(target, request));
    }
    public Applied publish(RepositoryContext target, PublicationRequest request) throws IOException {
        return apply(target, publication(target, request), request.previewFingerprint());
    }
    public PreviewResult previewInstallation(RepositoryContext target, InstallationRequest request) throws IOException {
        return preview(target, installation(target, request));
    }
    public Applied install(RepositoryContext target, InstallationRequest request) throws IOException {
        return apply(target, installation(target, request), request.previewFingerprint());
    }
    public PreviewResult previewPolicy(RepositoryContext target, PolicyRequest request) throws IOException {
        return preview(target, policy(target, request));
    }
    public Applied setPolicy(RepositoryContext target, PolicyRequest request) throws IOException {
        return apply(target, policy(target, request), request.previewFingerprint());
    }

    private Prepared publication(RepositoryContext target, PublicationRequest request) throws IOException {
        String baseline = baseline(target, request.context());
        var definition = request.definition();
        return prepared(request.context(), request.metadata(), baseline, new PublishBuildingBlock(definition),
                ArchitectureBuildingBlocks.definitionViewId(definition.blockId(), definition.version()), null, null);
    }

    private Prepared installation(RepositoryContext target, InstallationRequest request) throws IOException {
        String baseline = baseline(target, request.context());
        var pin = request.source();
        // Resolve the exact, still-authorized central version on every preview and acceptance.
        // The browser supplies a pin and bindings, never authoritative source graph bytes.
        readableRepository(pin.repositoryId(), target.username());
        var source = editor.readSource(RepositoryContext.centralRead(pin.repositoryId(), pin.branch(), target.username()),
                pin.commit(), null);
        var publication = ArchitectureBuildingBlocks.publication(source.dsl(), pin.blockId(), pin.version());
        if (!publication.digest().equals(pin.digest())) throw problem("SOURCE_CHANGED", "The selected source digest does not match its publication");
        SourcePin previous = ArchitectureBuildingBlocks.installations(baseline).stream()
                .filter(instance -> instance.instanceId().equals(request.instanceId())).map(Installation::source).findFirst().orElse(null);
        var command = new AdoptBuildingBlock(request.instanceId(), pin, publication, request.interfaceBindings(), previous);
        return prepared(request.context(), request.metadata(), baseline, command,
                ArchitectureBuildingBlocks.instanceViewId(request.instanceId()), pin, request.instanceId());
    }

    private Prepared policy(RepositoryContext target, PolicyRequest request) throws IOException {
        String baseline = baseline(target, request.context());
        // Removing a local rule must remain possible if its former source is no longer readable.
        if (request.mode() != null) readableRepository(request.sourceRepositoryId(), target.username());
        return prepared(request.context(), request.metadata(), baseline,
                new SetBuildingBlockPolicy(request.organizationId(), request.sourceRepositoryId(), request.blockId(), request.mode()),
                null, null, null);
    }

    private String baseline(RepositoryContext target, Context context) throws IOException {
        if (!Context.of(target, context.commit(), context.revision()).equals(context))
            throw problem("CONTEXT_CHANGED", "The selected target context changed");
        if (target.scope() != RepositoryScope.WORKSPACE) throw problem("READ_ONLY", "Select an editable working copy");
        readableTarget(target);
        // The original revision makes the command reconstructible for an exact retry after acceptance.
        // The journal still rejects a different command against a stale revision.
        return editor.readSource(target, null, context.revision()).dsl();
    }

    private PreviewResult preview(RepositoryContext target, Prepared prepared) throws IOException {
        try {
            return new PreviewResult(prepared.source(), prepared.instanceId(), prepared.viewId(), prepared.fingerprint(),
                    List.of(), editor.preview(target, prepared.command()));
        } catch (CommandProblem conflict) {
            if (!Set.of("BLOCK_LOCAL_CONFLICT", "BLOCK_IDENTITY_CONFLICT", "BLOCK_PREVIOUS_VERSION",
                    "BLOCK_INTERFACE_TYPE", "BLOCK_INTERFACE_IDENTITY", "BLOCK_INTERFACE_BINDINGS",
                    "BUILDING_BLOCK_EXCLUDED", "IMMUTABLE_BLOCK_VERSION").contains(conflict.code())) throw conflict;
            String detail = conflict.getMessage() + (conflict.dependencies().isEmpty() ? ""
                    : ": " + String.join(", ", conflict.dependencies()));
            return new PreviewResult(prepared.source(), prepared.instanceId(), prepared.viewId(), prepared.fingerprint(),
                    List.of(detail), null);
        }
    }

    private Applied apply(RepositoryContext target, Prepared prepared, String fingerprint) throws IOException {
        if (!prepared.fingerprint().equals(fingerprint)) throw problem("PREVIEW_CHANGED", "Preview this exact source, binding and target revision again");
        return new Applied(editor.execute(target, prepared.command()), prepared.viewId());
    }

    private static Prepared prepared(Context context, Metadata metadata, String baseline, ArchitectureCommand operation,
                                     String viewId, SourcePin source, String instanceId) {
        var fields = new ArrayList<String>(Arrays.asList("building-block-preview-v1",
                context.repositoryId(), context.workspaceScopeKey(), context.branch(), context.commit(), Long.toString(context.revision()),
                context.actor(), context.writeMode(), metadata.commandId(), metadata.correlationId(), metadata.causationId(),
                metadata.rationale(), StableIdentityHash.sha256(baseline)));
        switch (operation) {
            case PublishBuildingBlock publish -> {
                var definition = publish.definition();
                fields.addAll(List.of("publication", definition.blockId(), definition.version(), definition.title(), definition.description()));
                members(fields, definition.elementIds());
                members(fields, definition.relations().stream().map(RelationKey::id).toList());
                members(fields, definition.interfaceElementIds());
            }
            case AdoptBuildingBlock adopt -> {
                fields.addAll(List.of("installation", adopt.instanceId(), adopt.publication().digest()));
                sourceFields(fields, adopt.source());
                sourceFields(fields, adopt.previousSource());
                fields.add(Integer.toString(adopt.interfaceBindings().size()));
                new TreeMap<>(adopt.interfaceBindings()).forEach((key, value) -> { fields.add(key); fields.add(value); });
            }
            case SetBuildingBlockPolicy policy -> fields.addAll(List.of("policy", policy.organizationId(), policy.repositoryId(),
                    policy.blockId(), Objects.toString(policy.mode(), "")));
            default -> throw new IllegalArgumentException("Unsupported building block intent");
        }
        return new Prepared(new Command(context, metadata, new SemanticCommand(operation)), viewId, source, instanceId,
                ArchitectureBuildingBlocks.fingerprint(fields));
    }

    private void readableTarget(RepositoryContext target) {
        if (target.scope() != RepositoryScope.WORKSPACE) {
            readableRepository(target.repositoryId(), target.username());
            return;
        }
        var workspace = workspaces.findByWorkspaceId(target.workspaceId())
                .orElseThrow(() -> problem("NOT_FOUND", "Workspace is not accessible"));
        if (workspace.isShared() || workspace.isArchived() || !target.repositoryId().equals(workspace.getSourceRepositoryId())
                || target.collaborative() != workspace.isCollaborative()
                || !target.branch().equals(workspace.getCurrentBranch())
                || (!actorAccess.owns(target.username(), workspace) && !(workspace.isCollaborative()
                && membership.canCollaborate(repositories.getRepository(target.repositoryId()), target.username()))))
            throw problem("NOT_FOUND", "Workspace is not accessible");
        if (workspace.isCollaborative()) actorAccess.requireActive(target.username());
        if (workspace.getProvisioningStatus() != WorkspaceProvisioningStatus.READY)
            throw problem("READ_ONLY", "Workspace is not ready");
    }

    private SystemRepository readableRepository(String repositoryId, String actor) {
        route(repositoryId);
        SystemRepository repository;
        try { repository = repositories.getRepository(repositoryId); }
        catch (IllegalArgumentException unavailable) { throw problem("NOT_FOUND", "Repository is not accessible"); }
        if (repository == null || repository.getLifecycleState() != RepositoryLifecycleState.ACTIVE
                || !membership.canRead(repository, actor)) throw problem("NOT_FOUND", "Repository is not accessible");
        return repository;
    }

    private static void members(List<String> fields, Collection<String> members) {
        fields.add(Integer.toString(members.size()));
        fields.addAll(members.stream().sorted().toList());
    }
    private static void sourceFields(List<String> fields, SourcePin source) {
        fields.add(Boolean.toString(source != null));
        if (source != null) fields.addAll(List.of(source.repositoryId(), source.branch(), source.commit(), source.blockId(), source.version(), source.digest()));
    }
    private static int priority(Policy mode) {
        return switch (mode) { case REQUIRE -> 0; case PREFER -> 1; case null -> 2; case EXCLUDE -> 3; };
    }
    private static Block block(Published publication, Policy mode) {
        var model = new ArchitectureDslCommands().model(publication.graphDsl());
        return new Block(publication.blockId(), publication.version(), publication.title(), publication.description(), publication.digest(),
                model.getElements().stream().map(element -> new Element(element.getId(), element.getType(), element.getTitle(),
                                element.getExtensions().get(CatalogueReference.UUID_PROPERTY)))
                        .sorted(Comparator.comparing(Element::id)).toList(),
                model.getRelations().stream().map(relation -> new RelationKey(relation.getSourceId(), relation.getRelationType(), relation.getTargetId()))
                        .sorted(Comparator.comparing(RelationKey::id)).toList(), publication.interfaceElementIds(), mode);
    }

    private static void route(String value) {
        if (value == null || value.isBlank() || value.length() > 255 || value.chars().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("An explicit bounded repository and branch are required");
    }
    private static void required(Object... values) {
        for (Object value : values) if (value == null) throw new IllegalArgumentException("Explicit context, metadata and building block intent are required");
    }
    private static CommandProblem problem(String code, String message) {
        return new CommandProblem(code, "buildingBlock", message, List.of());
    }
}
