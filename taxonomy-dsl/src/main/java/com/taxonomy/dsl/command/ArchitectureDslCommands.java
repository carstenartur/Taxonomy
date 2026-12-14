package com.taxonomy.dsl.command;

import com.taxonomy.dsl.planning.ArchitectureBrief;

import com.taxonomy.dsl.admbw.AdmbwFffmlvProfile;
import com.taxonomy.dsl.ast.BlockAst;
import com.taxonomy.dsl.ast.PropertyAst;
import com.taxonomy.dsl.command.ArchitectureCommand.*;
import com.taxonomy.dsl.mapper.AstToModelMapper;
import com.taxonomy.dsl.model.ArchitectureOrganization;
import com.taxonomy.dsl.model.OrganizationFragmentPreferences;
import com.taxonomy.dsl.model.CanonicalArchitectureModel;
import com.taxonomy.dsl.model.CatalogueDefinition;
import com.taxonomy.dsl.model.CatalogueDefinitionResolver.AssignmentTarget;
import com.taxonomy.dsl.model.CatalogueResponsibility;
import com.taxonomy.dsl.parser.TaxDslParser;
import com.taxonomy.dsl.validation.DslValidator;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

/** Strict commands layered over the tolerant import parser. No persistence or renderer dependencies. */
public final class ArchitectureDslCommands {
    private final com.taxonomy.dsl.planning.PlanningInformation planning;
    private final CatalogueDefinition catalogue;
    private final Function<String, AssignmentTarget> catalogueNodes;
    public ArchitectureDslCommands() { this(new com.taxonomy.dsl.planning.PlanningInformation()); }
    public ArchitectureDslCommands(com.taxonomy.dsl.planning.PlanningInformation planning) {
        this(planning, CatalogueDefinition.standard());
    }
    public ArchitectureDslCommands(CatalogueDefinition catalogue) {
        this(new com.taxonomy.dsl.planning.PlanningInformation(), catalogue);
    }
    public ArchitectureDslCommands(com.taxonomy.dsl.planning.PlanningInformation planning, CatalogueDefinition catalogue) {
        this(planning, catalogue, code -> new AssignmentTarget(catalogue.rootCodes().contains(catalogue.rootFromId(code)), null));
    }
    public ArchitectureDslCommands(CatalogueDefinition catalogue, Function<String, AssignmentTarget> catalogueNodes) {
        this(new com.taxonomy.dsl.planning.PlanningInformation(), catalogue, catalogueNodes);
    }
    private ArchitectureDslCommands(com.taxonomy.dsl.planning.PlanningInformation planning, CatalogueDefinition catalogue,
                                    Function<String, AssignmentTarget> catalogueNodes) {
        this.planning = Objects.requireNonNull(planning);
        this.catalogue = Objects.requireNonNull(catalogue);
        this.catalogueNodes = Objects.requireNonNull(catalogueNodes);
    }

    public static final Set<String> ELEMENT_PROPERTIES = Set.of("title", "description",
            "x-editor-status", "x-owner", "x-responsible-organization", ArchitectureOrganization.RESPONSIBLE_ID, "x-product-reference", "x-system-reference",
            AdmbwFffmlvProfile.TYPE, AdmbwFffmlvProfile.CATALOGUE_GUID, AdmbwFffmlvProfile.CATALOGUE_REFERENCE);

    public record Change(String dsl, List<ArchitectureSemanticPatch.BlockChange> changes) {
        public Change { changes = List.copyOf(changes); }
        public List<String> changedIds() { return changes.stream().map(ArchitectureSemanticPatch.BlockChange::id).toList(); }
        public List<String> getChangedIds() { return changedIds(); }
    }

    public static final class CommandProblem extends IllegalArgumentException {
        private final String code;
        private final String field;
        private final List<String> dependencies;
        public CommandProblem(String code, String field, String message, List<String> dependencies) {
            super(message);
            this.code = code;
            this.field = field;
            this.dependencies = List.copyOf(dependencies);
        }
        public String code() { return code; }
        public String field() { return field; }
        public List<String> dependencies() { return dependencies; }
    }

    public CanonicalArchitectureModel model(String source) {
        return new AstToModelMapper().map(new TaxDslParser().parse(source));
    }

    /** Validate a reconciled final state with the strict semantic command invariants. */
    public void validateReconciledSource(String source) {
        validateReconciledSource(null, source);
    }

    /** With a destination baseline, enforce the active profile on new or semantically changed relations. */
    public void validateReconciledSource(String previous, String source) {
        // The import parser is tolerant; source ranges enforce complete, unambiguous edited blocks.
        ArchitectureSemanticPatch.between("", source);
        Map<String, BlockAst> blocks = ArchitectureSemanticPatch.index(source);
        var brief = previous == null ? null : relationBrief(source, blocks);
        var baseline = brief == null ? null : ArchitectureSemanticPatch.index(previous);
        for (BlockAst block : blocks.values()) {
            if ("relation".equals(block.getKind())) {
                var relation = relationKey(block);
                validateRelation(blocks, relation, baseline != null && relationSemanticsChanged(baseline, blocks, relation)
                        && requiresAdmbwDirections(brief));
                requireStatus(block.property("status"));
            } else if ("mapping".equals(block.getKind())) validateMappingReferences(blocks, block);
            else if ("view".equals(block.getKind())) {
                for (String member : block.propertyValues("include")) require(blocks, "element:" + member);
            }
            // These are the same retained references that prevent unsafe relation deletion and undo.
            if (block.property("for-relation") != null) require(blocks, "relation:" + block.property("for-relation"));
            if ("evidence".equals(block.getKind()) && block.property(SnapshotEvidence.VIEW) != null)
                require(blocks, "view:" + block.property(SnapshotEvidence.VIEW));
            for (String member : AnalysisSnapshotAdoption.relationMembers(block)) require(blocks, "relation:" + member);
            for (String member : ArchitectureBuildingBlocks.relationMembers(block)) require(blocks, "relation:" + member);
        }
        validateContainment(blocks);
        validatePackages(source);
        validateOrganizations(source);
        ArchitectureBuildingBlocks.validate(source);
        try { com.taxonomy.dsl.planning.PlanningInformation.validateReferences(source); }
        catch (IllegalArgumentException invalid) { throw problem("INVALID_REFERENCE", "source", invalid.getMessage()); }
    }

    public Change apply(String source, ArchitectureCommand command) {
        String next = transformDsl(source, command);
        return new Change(next, ArchitectureSemanticPatch.between(source, next));
    }

    /** Applies commands in order with their normal validation and one complete before/after patch. */
    public Change applyAll(String source, List<? extends ArchitectureCommand> commands) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(commands, "commands");
        if (commands.isEmpty()) return new Change(source, List.of());
        String next = transformAll(source, commands);
        return new Change(next, ArchitectureSemanticPatch.between(source, next));
    }

    private String transformAll(String source, List<? extends ArchitectureCommand> commands) {
        String next = source;
        for (ArchitectureCommand command : commands) next = transformDsl(next, command);
        return next;
    }

    private String transformDsl(String source, ArchitectureCommand command) {
        Objects.requireNonNull(source, "source");
        Map<String, BlockAst> blocks = ArchitectureSemanticPatch.index(source);
        return switch (command) {
            case PublishBuildingBlock publication -> ArchitectureBuildingBlocks.publish(this, source, publication);
            case AdoptBuildingBlock installation -> ArchitectureBuildingBlocks.adopt(this, source, installation);
            case SetBuildingBlockPolicy policy -> ArchitectureBuildingBlocks.policy(this, source, policy);
            case ReviewRequirementRealization review -> com.taxonomy.dsl.requirements.RequirementRealization.record(
                    source, review.requirementId(), review.review());
            case AdoptAnalysisSnapshot adoption -> AnalysisSnapshotAdoption.apply(this, source, adoption);
            case SetArchitectureBrief brief -> ArchitectureBrief.store(source, brief.fields());
            case SetArchitectureReference reference -> ArchitectureBrief.putReference(source, reference.id(), reference.values());
            case DeleteArchitectureReference reference -> ArchitectureBrief.removeReference(source, reference.id());
            case SetRequirementPlanning p -> planning.upsert(source, p.requirementId(), p.entry(), false);
            case ImportRequirementPlanning p -> planning.upsert(source, p.requirementId(), p.entry(), true);
            case DeleteRequirementPlanning p -> planning.remove(source, p.requirementId(), p.entryId());
            case CreateArchitecturePackage create -> createPackage(source, blocks, create);
            case UpdateArchitecturePackage update -> updatePackage(source, blocks, update);
            case SetArchitecturePackagePlacements placements -> placePackages(source, blocks, placements);
            case UpsertOrganization organization -> upsertOrganization(source, blocks, organization);
            case DeleteOrganization organization -> deleteOrganization(source, blocks, organization.id());
            case SetFragmentPreference preference -> setFragmentPreference(source, blocks, preference);
            case ImportCatalogueResponsibilities batch -> importCatalogueResponsibilities(source, blocks, batch);
            case SetCatalogueResponsibility assignment -> setCatalogueResponsibility(source, blocks, assignment);
            case DeleteArchitecturePackage delete -> deletePackage(source, blocks, delete.id());
            case UpsertRequirementMapping mapping -> upsertMapping(source, blocks, mapping);
            case DeleteRequirementMapping mapping -> deleteMapping(source, blocks, mapping);
            case CreateArchitectureElement create -> createElement(source, blocks, create);
            case UpdateArchitectureElement update -> updateElement(source, blocks, update);
            case RetainCatalogueIdentity identity -> retainCatalogueIdentity(source, blocks, identity);
            case DeleteArchitectureElement delete -> deleteElement(source, blocks, delete.id());
            case CreateArchitectureRelation create -> createRelation(source, blocks, create.relation(), create.status(), create.properties());
            case CreateArchitectureRelations create -> transformAll(source, create.relations());
            case UpdateArchitectureRelation update -> updateRelation(source, blocks, update.relation(), update.status());
            case DeleteArchitectureRelation delete -> deleteRelation(source, blocks, delete.relation());
            case MoveOrGroupElement move -> move(source, blocks, move);
            case SetExchangeProperties exchange -> exchangeProperties(source, blocks, exchange);
            case ClearArchitectureElementProperties clear -> clearElementProperties(source, blocks, clear);
            case UpsertArchitectureView view -> exchangeView(source, blocks, view);
            case DeleteArchitectureView view -> {
                var existing = require(blocks, "view:" + view.id());
                requireOrdinaryView(existing);
                requireNoDependencies(view.id(), dependencies(blocks, existing));
                yield ArchitectureSemanticPatch.replace(source, existing, null);
            }
            case StoreExchangeEvidence evidence -> exchangeEvidence(source, blocks, evidence);
        };
    }

    /** Rechecks inverse preconditions and the resulting model, never restores a whole document. */
    public Change inverse(String current, String before, String after) {
        List<ArchitectureSemanticPatch.BlockChange> original = ArchitectureSemanticPatch.between(before, after);
        if (original.isEmpty()) throw problem("NOT_UNDOABLE", "targetOperationId", "Target has no semantic changes");
        Set<String> ownedEvidence = AnalysisSnapshotAdoption.ownedEvidence(original);
        if (original.stream().anyMatch(change -> !change.id().startsWith("element:")
                && !change.id().startsWith("relation:") && !change.id().startsWith("package:")
                && !change.id().startsWith("organization:")
                && !change.id().startsWith(CatalogueResponsibility.KIND + ":")
                && !change.id().startsWith("mapping:")
                && !ArchitectureBrief.ownsChange(before, after, change.id())
                && !ownedEvidence.contains(change.id())
                && !AnalysisSnapshotAdoption.isAdoptionView(change)
                && !ArchitectureBuildingBlocks.ownsView(change)
                && !com.taxonomy.dsl.requirements.RequirementRealization.reviewOnlyChange(before, after, change.id())
                && !com.taxonomy.dsl.planning.PlanningInformation.planningOnlyChange(before, after, change.id()))) {
            throw problem("NOT_UNDOABLE", "targetOperationId", "Target contains unsupported semantic objects");
        }
        String next = ArchitectureSemanticPatch.inverse(current, before, original);
        Map<String, BlockAst> blocks = ArchitectureSemanticPatch.index(next);
        // Deletion inverses must not silently strand mappings, views or evidence added later.
        Map<String, BlockAst> currentBlocks = ArchitectureSemanticPatch.index(current);
        var inverseChanges = ArchitectureSemanticPatch.between(current, next);
        for (var change : inverseChanges) {
            if (change.after() == null) {
                BlockAst removed = currentBlocks.get(change.id());
                List<String> dependencies = dependencies(blocks, removed);
                requireNoDependencies(change.id(), dependencies);
            }
        }
        Set<String> changed = new LinkedHashSet<>();
        original.forEach(change -> changed.add(change.id()));
        var brief = relationBrief(next, blocks);
        for (BlockAst block : blocks.values()) {
            if (ownedEvidence.contains(ArchitectureSemanticPatch.key(block))) {
                require(blocks, "relation:" + block.property("for-relation"));
                require(blocks, "view:" + block.property(SnapshotEvidence.VIEW));
            }
            if (changed.contains(ArchitectureSemanticPatch.key(block)) && "view".equals(block.getKind())) {
                for (String member : block.propertyValues("include")) require(blocks, "element:" + member);
                for (String member : AnalysisSnapshotAdoption.relationMembers(block)) require(blocks, "relation:" + member);
                for (String member : ArchitectureBuildingBlocks.relationMembers(block)) require(blocks, "relation:" + member);
            }
            if (!"relation".equals(block.getKind())) continue;
            RelationKey key = relationKey(block);
            if (changed.contains(ArchitectureSemanticPatch.key(block)) || changed.contains("element:" + key.sourceId())
                    || changed.contains("element:" + key.targetId())) {
                validateRelation(blocks, key, brief != null && relationSemanticsChanged(currentBlocks, blocks, key)
                        && requiresAdmbwDirections(brief));
            }
        }
        for (BlockAst mapping : blocks.values()) if ("mapping".equals(mapping.getKind()) && changed.contains(ArchitectureSemanticPatch.key(mapping))) {
            validateMappingReferences(blocks, mapping);
        }
        validateContainment(blocks);
        validatePackages(next);
        validateOrganizations(next);
        ArchitectureBuildingBlocks.validate(next);
        if (ArchitectureBrief.presentIn(blocks)
                && original.stream().anyMatch(change -> change.id().startsWith("source:")
                        || change.id().startsWith("sourceVersion:") || change.id().startsWith("sourceFragment:"))
                && "INVALID_ARCHITECTURE_BRIEF".equals(ArchitectureBrief.read(model(next)).problem()))
            throw problem("INVALID_ARCHITECTURE_BRIEF", ArchitectureBrief.ID, "Undo would strand a cited source");
        if (original.stream().anyMatch(c -> com.taxonomy.dsl.planning.PlanningInformation.planningOnlyChange(before, after, c.id())))
            com.taxonomy.dsl.planning.PlanningInformation.validateReferences(next);
        return new Change(next, inverseChanges);
    }

    private static void validateMappingReferences(Map<String, BlockAst> blocks, BlockAst mapping) {
        List<String> header = mapping.getHeaderTokens();
        if (header.size() != 3 || !"->".equals(header.get(1))) throw problem("INVALID_HEADER", "mapping", "Malformed requirement mapping");
        require(blocks, "requirement:" + header.get(0)); require(blocks, "element:" + header.get(2));
    }

    private void validatePackages(String dsl) {
        com.taxonomy.dsl.model.ArchitecturePackageHierarchy.validate(model(dsl),
                (code, message) -> { throw problem(code, "placements", message); });
    }

    private CanonicalArchitectureModel validateOrganizations(String source) {
        var ast = new TaxDslParser().parse(source);
        for (BlockAst block : ast.getBlocks()) {
            if ("organization".equals(block.getKind())) {
                for (String property : block.getExtensions().keySet())
                    if (property.startsWith(OrganizationFragmentPreferences.PREFIX)) requireSingleProperty(block, property);
                requireSingleProperty(block, "parentId");
                requireSingleProperty(block, "title");
            } else if ("element".equals(block.getKind())) {
                requireSingleProperty(block, ArchitectureOrganization.RESPONSIBLE_ID);
            } else if (CatalogueResponsibility.KIND.equals(block.getKind())) {
                requireSingleProperty(block, CatalogueResponsibility.ORGANIZATION);
                requireSingleProperty(block, CatalogueResponsibility.REVISION);
            }
        }
        var model = new AstToModelMapper().map(ast);
        for (BlockAst block : ast.getBlocks()) {
            if (!"source".equals(block.getKind()) || block.property(ArchitectureBrief.TARGET_ORGANIZATION_PROPERTY) == null) continue;
            requireSingleProperty(block, ArchitectureBrief.TARGET_ORGANIZATION_PROPERTY);
            String target = block.property(ArchitectureBrief.TARGET_ORGANIZATION_PROPERTY);
            if (ArchitectureBrief.isTargetOrganizationReference(block, target)
                    && model.getOrganizations().stream().noneMatch(unit -> target.equals(unit.id())))
                throw problem("UNKNOWN_ORGANIZATION", ArchitectureBrief.TARGET_ORGANIZATION, "Unknown target organization");
        }
        ArchitectureOrganization.validate(model, (code, message) -> { throw problem(code, "organization", message); });
        return model;
    }

    private static void requireSingleProperty(BlockAst block, String key) {
        if (block.propertyValues(key).size() > 1)
            throw problem("DUPLICATE_PROPERTY", key, "Ambiguous " + key + " on " + ArchitectureSemanticPatch.key(block));
    }

    private String setFragmentPreference(String source, Map<String, BlockAst> blocks, SetFragmentPreference command) {
        var unit = require(blocks, "organization:" + command.organizationId());
        if (!OrganizationFragmentPreferences.knownFamily(command.fragmentId()))
            throw problem("UNKNOWN_FRAGMENT_FAMILY", "fragmentId", "Unknown reusable fragment family");
        if (command.elementId() == null)
            throw problem("INVALID_ELEMENT_ID", "elementId", "Specify a model element or an empty value to remove the preference");
        if (!command.elementId().isEmpty()) require(blocks, "element:" + command.elementId());
        String key = OrganizationFragmentPreferences.PREFIX + command.fragmentId();
        if (command.elementId().equals(Objects.toString(unit.property(key), ""))) return source;
        var replacement = block("organization", unit.getHeaderTokens(), Map.of(key, command.elementId()), unit);
        String next = ArchitectureSemanticPatch.replace(source, unit, replacement);
        validateOrganizations(next);
        return next;
    }

    private String upsertOrganization(String source, Map<String, BlockAst> blocks, UpsertOrganization command) {
        token(command.id(), "id");
        if (!Set.of("title", "parentId").containsAll(command.properties().keySet()))
            throw problem("READ_ONLY_PROPERTY", "properties", "Only the organization title and parent can be edited");
        BlockAst existing = blocks.get("organization:" + command.id());
        if (existing != null && existing.getHeaderTokens().size() != 1)
            throw problem("INVALID_HEADER", "id", "An organization has exactly one identifier");
        var replacement = block("organization", List.of(command.id()), command.properties(), existing);
        String next = ArchitectureSemanticPatch.replace(source, existing, replacement);
        validateOrganizations(next);
        return next;
    }

    private static String deleteOrganization(String source, Map<String, BlockAst> blocks, String id) {
        token(id, "id");
        BlockAst existing = require(blocks, "organization:" + id);
        requireNoDependencies(id, dependencies(blocks, existing));
        return ArchitectureSemanticPatch.replace(source, existing, null);
    }

    private String setCatalogueResponsibility(String source, Map<String, BlockAst> blocks, SetCatalogueResponsibility command) {
        token(command.code(), "code");
        var existing = blocks.get(CatalogueResponsibility.KIND + ":" + command.code());
        String organization = command.organizationId();
        if (organization == null || organization.isEmpty())
            return existing == null ? source : ArchitectureSemanticPatch.replace(source, existing, null);
        requireOrganization(blocks, organization);
        var replacement = catalogueAssignment(command, existing, requireCatalogueNode(command.code()));
        String next = ArchitectureSemanticPatch.replace(source, existing, replacement);
        validateOrganizations(next);
        return next;
    }

    private AssignmentTarget requireCatalogueNode(String code) {
        var target = catalogueNodes.apply(code);
        if (!target.known()) throw problem("UNKNOWN_CATALOGUE_NODE", "code", "Unknown catalogue element: " + code);
        return target;
    }

    private static BlockAst catalogueAssignment(SetCatalogueResponsibility command, BlockAst existing, AssignmentTarget target) {
        var properties = new LinkedHashMap<>(Map.of(CatalogueResponsibility.ORGANIZATION, command.organizationId()));
        if (target.catalogueRevision() != null) properties.put(CatalogueResponsibility.REVISION, target.catalogueRevision());
        return block(CatalogueResponsibility.KIND, List.of(command.code()), properties, existing);
    }

    private String importCatalogueResponsibilities(String source, Map<String, BlockAst> blocks, ImportCatalogueResponsibilities batch) {
        Map<String, BlockAst> edits = new LinkedHashMap<>();
        for (var unit : batch.newOrganizations()) {
            token(unit.id(), "id");
            String key = "organization:" + unit.id();
            if (blocks.containsKey(key) || edits.containsKey(key))
                throw problem("DUPLICATE_ORGANIZATION", "id", "An organization already exists with ID " + unit.id());
            if (!ArchitectureOrganization.validTitle(unit.title()))
                throw problem("INVALID_ORGANIZATION_TITLE", "title", "Organization " + unit.id() + " needs a valid title");
            Map<String, String> properties = new LinkedHashMap<>();
            properties.put("title", unit.title());
            if (unit.parentId() != null) properties.put("parentId", unit.parentId());
            edits.put(key, block("organization", List.of(unit.id()), properties, null));
        }
        for (var assignment : batch.assignments()) {
            token(assignment.code(), "code");
            String key = CatalogueResponsibility.KIND + ":" + assignment.code();
            if (edits.containsKey(key)) throw problem("DUPLICATE_CATALOGUE_RESPONSIBILITY", "code",
                    "Choose one organization for catalogue element " + assignment.code());
            var target = requireCatalogueNode(assignment.code());
            boolean clear = assignment.organizationId() == null || assignment.organizationId().isEmpty();
            edits.put(key, clear ? null : catalogueAssignment(assignment, blocks.get(key), target));
        }
        String next = ArchitectureSemanticPatch.replaceAll(source, blocks, edits);
        var model = validateOrganizations(next);
        if (batch.expectedCatalogueRevision() != null
                && !batch.expectedCatalogueRevision().equals(model.responsibilityCatalogueRevision()))
            throw problem("CATALOGUE_REVISION_CHANGED", "expectedCatalogueRevision",
                    "The catalogue has changed. Review the import again.");
        return next;
    }

    private static void requireOrganization(Map<String, BlockAst> blocks, String id) {
        if (id != null && !id.isEmpty() && !blocks.containsKey("organization:" + id))
            throw problem("UNKNOWN_ORGANIZATION", ArchitectureOrganization.RESPONSIBLE_ID, "Unknown organization: " + id);
    }

    String retainSnapshotResponsibility(String source, BlockAst element, SnapshotResponsibility responsibility) {
        if (present(element.property(ArchitectureOrganization.RESPONSIBLE_ID))
                || present(element.property("x-responsible-organization"))
                || present(element.property(ArchitectureOrganization.CAPTURED_NAME))) return source;
        var properties = Map.of(ArchitectureOrganization.CAPTURED_UNIT, responsibility.unitId(),
                ArchitectureOrganization.CAPTURED_NAME, responsibility.name(),
                ArchitectureOrganization.CAPTURED_SOURCE, responsibility.sourceId());
        return ArchitectureSemanticPatch.replace(source, element, block("element", element.getHeaderTokens(), properties, element));
    }

    private static boolean present(String value) { return value != null && !value.isBlank(); }

    private String createPackage(String source, Map<String, BlockAst> blocks, CreateArchitecturePackage command) {
        token(command.id(), "id");
        if (blocks.containsKey("package:" + command.id())) throw problem("DUPLICATE_ID", "id", "Package already exists");
        packageProperties(command.properties(), true);
        int position = (int) blocks.values().stream().filter(b -> "package".equals(b.getKind()) && "".equals(b.property("parent"))
                || "element".equals(b.getKind()) && "".equals(b.property("package"))).count();
        Map<String, String> values = new LinkedHashMap<>(command.properties());
        values.put("parent", ""); values.put("position", Integer.toString(position));
        String next = ArchitectureSemanticPatch.replace(source, null, block("package", List.of(command.id()), values, null));
        validatePackages(next);
        return next;
    }

    private String updatePackage(String source, Map<String, BlockAst> blocks, UpdateArchitecturePackage command) {
        packageProperties(command.properties(), false);
        BlockAst existing = require(blocks, "package:" + command.id());
        return ArchitectureSemanticPatch.replace(source, existing, block("package", existing.getHeaderTokens(), command.properties(), existing));
    }

    private static void packageProperties(Map<String, String> values, boolean creating) {
        if (!Set.of("title", "description").containsAll(values.keySet())) throw problem("READ_ONLY_PROPERTY", "properties", "Package placement requires the atomic placement command");
        requireProperties(values, creating);
    }

    private String deletePackage(String source, Map<String, BlockAst> blocks, String id) {
        BlockAst existing = require(blocks, "package:" + id);
        requireNoDependencies(id, dependencies(blocks, existing));
        String parent = existing.property("parent");
        int position = Integer.parseInt(existing.property("position"));
        String next = ArchitectureSemanticPatch.replace(source, existing, null);
        for (BlockAst sibling : ArchitectureSemanticPatch.index(next).values()) {
            String property = "package".equals(sibling.getKind()) ? "parent" : "element".equals(sibling.getKind()) ? "package" : null;
            if (property != null && Objects.equals(parent, sibling.property(property)) && Integer.parseInt(sibling.property("position")) > position)
                next = ArchitectureSemanticPatch.replace(next, require(ArchitectureSemanticPatch.index(next), ArchitectureSemanticPatch.key(sibling)),
                        block(sibling.getKind(), sibling.getHeaderTokens(), Map.of("position", Integer.toString(Integer.parseInt(sibling.property("position")) - 1)), sibling));
        }
        validatePackages(next);
        return next;
    }

    private String placePackages(String source, Map<String, BlockAst> blocks, SetArchitecturePackagePlacements command) {
        Map<String, PackagePlacement> requested = new LinkedHashMap<>();
        for (String scope : command.completeParentScopes()) if (!scope.isEmpty()) require(blocks, "package:" + scope);
        for (PackagePlacement placement : command.placements()) {
            if (placement.kind() == null) throw problem("INVALID_VALUE", "kind", "Package member kind is required");
            token(placement.memberId(), "memberId");
            String key = placement.kind() == PackageMemberKind.PACKAGE ? "package:" : "element:";
            BlockAst existing = require(blocks, key + placement.memberId());
            if (requested.putIfAbsent(key + placement.memberId(), placement) != null) throw problem("DUPLICATE_ID", "memberId", "Member placed more than once");
            String oldParent = existing.property(placement.kind() == PackageMemberKind.PACKAGE ? "parent" : "package");
            String newParent = placement.parentPackageId();
            if (newParent == null && (placement.kind() != PackageMemberKind.ELEMENT || placement.position() != -1)
                    || newParent != null && placement.position() < 0) throw problem("PACKAGE_POSITION", "position", "Only an element may detach using null parent and position -1");
            if (oldParent != null && !command.completeParentScopes().contains(oldParent)
                    || newParent != null && !command.completeParentScopes().contains(newParent))
                throw problem("INCOMPLETE_PACKAGE_SCOPE", "completeParentScopes", "Both old and new parent scopes must be complete");
        }
        for (var entry : blocks.entrySet()) {
            BlockAst b = entry.getValue();
            String parent = "package".equals(b.getKind()) ? b.property("parent") : "element".equals(b.getKind()) ? b.property("package") : null;
            if (parent != null && command.completeParentScopes().contains(parent) && !requested.containsKey(entry.getKey()))
                throw problem("INCOMPLETE_PACKAGE_SCOPE", "placements", "Retain every sibling or detach it explicitly");
        }
        String next = source;
        for (var entry : requested.entrySet()) {
            PackagePlacement placement = entry.getValue();
            BlockAst existing = require(ArchitectureSemanticPatch.index(next), entry.getKey());
            String parentProperty = placement.kind() == PackageMemberKind.PACKAGE ? "parent" : "package";
            List<PropertyAst> values = new ArrayList<>(existing.getProperties().stream()
                    .filter(p -> !p.key().equals(parentProperty) && !p.key().equals("position")).toList());
            if (placement.parentPackageId() != null) {
                values.add(new PropertyAst(parentProperty, placement.parentPackageId(), null));
                values.add(new PropertyAst("position", Integer.toString(placement.position()), null));
            }
            next = ArchitectureSemanticPatch.replace(next, existing, new BlockAst(existing.getKind(), existing.getHeaderTokens(), values, existing.getChildren(), existing.getExtensions(), null));
        }
        validatePackages(next);
        return next;
    }

    private static void mappingOwnership(BlockAst existing) {
        if (existing != null && (existing.property("x-project-key") != null || existing.property("x-exchange-id") == null))
            throw problem("REQUIREMENT_MAPPING_OWNERSHIP_CONFLICT", "mapping", "An exchange mapping cannot overwrite an analysis-owned mapping");
    }
    /** Pure forward-plan validation; this never supplies a synthetic requirement to application. */
    public void validatePlannedRequirementMapping(String source, UpsertRequirementMapping command, Set<String> plannedRequirements) {
        validateMapping(ArchitectureSemanticPatch.index(source), command, plannedRequirements);
    }
    private static void validateMapping(Map<String, BlockAst> blocks, UpsertRequirementMapping command, Set<String> plannedRequirements) {
        token(command.requirementIdentity(), "requirementIdentity"); token(command.elementId(), "elementId");
        if (!plannedRequirements.contains(command.requirementIdentity())) require(blocks, "requirement:" + command.requirementIdentity());
        require(blocks, "element:" + command.elementId());
        requireExchangeProperties(command.exchangeProperties());
        if (command.rationale() == null || command.rationale().length() > 8000) throw problem("INVALID_VALUE", "rationale", "A bounded rationale is required");
        mappingOwnership(blocks.get("mapping:" + command.requirementIdentity() + " -> " + command.elementId()));
    }
    private static String upsertMapping(String source, Map<String, BlockAst> blocks, UpsertRequirementMapping command) {
        validateMapping(blocks, command, Set.of());
        BlockAst existing = blocks.get("mapping:" + command.requirementIdentity() + " -> " + command.elementId());
        Map<String, String> properties = new LinkedHashMap<>(command.exchangeProperties());
        properties.put("source", "exchange"); properties.put("x-exchange-rationale", command.rationale());
        if (!properties.containsKey("x-exchange-id")) properties.put("x-exchange-id", command.requirementIdentity() + " -> " + command.elementId());
        return ArchitectureSemanticPatch.replace(source, existing, block("mapping", List.of(command.requirementIdentity(), "->", command.elementId()), properties, existing));
    }
    private static String deleteMapping(String source, Map<String, BlockAst> blocks, DeleteRequirementMapping command) {
        BlockAst existing = require(blocks, "mapping:" + command.requirementIdentity() + " -> " + command.elementId());
        mappingOwnership(existing);
        return ArchitectureSemanticPatch.replace(source, existing, null);
    }

    private String createElement(String source, Map<String, BlockAst> blocks, CreateArchitectureElement command) {
        token(command.id(), "id");
        requireType(command.type());
        if (blocks.containsKey("element:" + command.id())) throw problem("DUPLICATE_ID", "id", "Element already exists");
        requireProperties(command.properties(), true);
        requireOrganization(blocks, command.properties().get(ArchitectureOrganization.RESPONSIBLE_ID));
        return ArchitectureSemanticPatch.replace(source, null,
                block("element", List.of(command.id(), "type", command.type()), command.properties(), null));
    }

    private static String exchangeProperties(String source, Map<String, BlockAst> blocks, SetExchangeProperties command) {
        if (!Set.of("element", "relation", "view", "package", "mapping").contains(command.objectKind()))
            throw problem("INVALID_EXCHANGE_TARGET", "objectKind", "Exchange metadata requires a semantic target");
        requireExchangeProperties(command.properties());
        BlockAst existing = require(blocks, command.objectKind() + ":" + command.id());
        BlockAst replacement = "view".equals(existing.getKind())
                ? viewWithExchangeProperties(existing, command.properties())
                : block(existing.getKind(), existing.getHeaderTokens(), command.properties(), existing);
        return ArchitectureSemanticPatch.replace(source, existing, replacement);
    }

    private static BlockAst viewWithExchangeProperties(BlockAst existing, Map<String, String> changes) {
        requireUnambiguousViewProperties(existing);
        List<PropertyAst> values = new ArrayList<>();
        for (PropertyAst property : existing.getProperties()) {
            if (!changes.containsKey(property.key())) values.add(property);
        }
        changes.entrySet().stream().sorted(Map.Entry.comparingByKey())
                .forEach(entry -> values.add(new PropertyAst(entry.getKey(), entry.getValue(), null)));
        Map<String, String> extensions = new LinkedHashMap<>(existing.getExtensions());
        extensions.putAll(changes);
        return new BlockAst(existing.getKind(), existing.getHeaderTokens(), values,
                existing.getChildren(), extensions, null);
    }

    private static void requireUnambiguousViewProperties(BlockAst view) {
        Set<String> seen = new LinkedHashSet<>();
        for (PropertyAst property : view.getProperties()) {
            if (!"include".equals(property.key()) && !seen.add(property.key())) {
                throw problem("DUPLICATE_PROPERTY", property.key(), "Ambiguous property on edited object");
            }
        }
    }

    private static String exchangeView(String source, Map<String, BlockAst> blocks, UpsertArchitectureView command) {
        token(command.id(), "viewId");
        if (command.title() == null || command.title().isBlank() || command.title().length() > 8000)
            throw problem("INVALID_VALUE", "title", "View title must be bounded and nonempty");
        requireExchangeProperties(command.properties());
        if (command.description() == null || command.description().length() > 8000)
            throw problem("INVALID_VALUE", "description", "View description must be bounded");
        if (command.members().size() > 10000) throw problem("ITEM_LIMIT", "members", "View has too many members");
        command.members().forEach(id -> require(blocks, "element:" + id));
        BlockAst existing = blocks.get("view:" + command.id());
        if (existing != null) requireOrdinaryView(existing);
        List<PropertyAst> values = new ArrayList<>();
        if (existing != null) {
            requireUnambiguousViewProperties(existing);
            existing.getProperties().stream()
                    .filter(p -> !Set.of("title", "description", "include").contains(p.key())
                            && !command.properties().containsKey(p.key()))
                    .forEach(values::add);
        }
        values.add(new PropertyAst("title", command.title(), null));
        values.add(new PropertyAst("description", command.description(), null));
        command.members().stream().distinct().forEach(id -> values.add(new PropertyAst("include", id, null)));
        command.properties().entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(e -> values.add(new PropertyAst(e.getKey(), e.getValue(), null)));
        return ArchitectureSemanticPatch.replace(source, existing, new BlockAst("view", List.of(command.id()), values, List.of(), command.properties(), null));
    }

    private static void requireOrdinaryView(BlockAst view) {
        if (view.property(ArchitectureBuildingBlocks.KIND) != null)
            throw problem("READ_ONLY_PROPERTY", "view", "A building block manifest requires its publication or installation command");
    }

    private static String clearElementProperties(String source, Map<String, BlockAst> blocks, ClearArchitectureElementProperties command) {
        BlockAst existing = require(blocks, "element:" + command.id());
        if (command.properties().contains("title") || !ELEMENT_PROPERTIES.containsAll(command.properties()))
            throw problem("READ_ONLY_PROPERTY", "properties", "Only optional editable properties can be cleared");
        List<PropertyAst> values = existing.getProperties().stream().filter(p -> !command.properties().contains(p.key())).toList();
        Map<String, String> extensions = new LinkedHashMap<>(existing.getExtensions()); command.properties().forEach(extensions::remove);
        return ArchitectureSemanticPatch.replace(source, existing, new BlockAst(existing.getKind(), existing.getHeaderTokens(), values, existing.getChildren(), extensions, null));
    }

    private static String exchangeEvidence(String source, Map<String, BlockAst> blocks, StoreExchangeEvidence command) {
        token(command.id(), "exchangeId"); token(command.profile(), "profile"); token(command.profileVersion(), "profileVersion");
        if (command.source() == null || command.source().length() > 16 * 1024 * 1024 || command.fingerprint() == null || !command.fingerprint().matches("[a-f0-9]{64}"))
            throw problem("INVALID_EXCHANGE_EVIDENCE", "source", "Exchange evidence must be bounded and fingerprinted");
        BlockAst existing = blocks.get("exchange:" + command.id());
        return ArchitectureSemanticPatch.replace(source, existing, block("exchange", List.of(command.id()),
                Map.of("profile", command.profile(), "profileVersion", command.profileVersion(), "fingerprint", command.fingerprint(), "source", command.source()), existing));
    }

    private static void requireExchangeProperties(Map<String, String> properties) {
        if (properties.size() > 128) throw problem("ITEM_LIMIT", "properties", "Too many exchange properties");
        properties.forEach((key, value) -> {
            if (!key.matches("x-exchange-[A-Za-z0-9_.-]{1,100}") || value.length() > 500000)
                throw problem("INVALID_EXCHANGE_PROPERTY", "properties", "Only bounded exchange extension properties are permitted");
        });
    }

    private static String retainCatalogueIdentity(String source, Map<String, BlockAst> blocks, RetainCatalogueIdentity identity) {
        BlockAst element = require(blocks, "element:" + identity.elementId());
        String key = com.taxonomy.dsl.model.CatalogueReference.UUID_PROPERTY;
        var previous = com.taxonomy.dsl.model.CatalogueReference.from(element.property(key), null, null);
        if (element.propertyValues(key).size() > 1 || element.property(key) != null
                && (previous == null || !identity.catalogueUuid().equals(previous.uuid())))
            throw problem("CATALOGUE_IDENTITY_CONFLICT", "elementId", "Imported catalogue UUID conflicts with the exact existing element");
        return ArchitectureSemanticPatch.replace(source, element,
                block("element", element.getHeaderTokens(), Map.of(key, identity.catalogueUuid()), element));
    }

    private String updateElement(String source, Map<String, BlockAst> blocks, UpdateArchitectureElement command) {
        BlockAst existing = require(blocks, "element:" + command.id());
        String type = command.type() == null ? elementType(existing) : command.type();
        requireType(type);
        requireProperties(command.properties(), false);
        BlockAst replacement = block("element", List.of(command.id(), "type", type), command.properties(), existing);
        requireOrganization(blocks, replacement.property(ArchitectureOrganization.RESPONSIBLE_ID));
        Map<String, BlockAst> changed = new LinkedHashMap<>(blocks);
        changed.put("element:" + command.id(), replacement);
        var brief = type.equals(elementType(existing)) ? null : relationBrief(source, blocks);
        for (BlockAst candidate : changed.values()) {
            if ("relation".equals(candidate.getKind())) {
                RelationKey relation = relationKey(candidate);
                if (relation.sourceId().equals(command.id()) || relation.targetId().equals(command.id())) {
                    validateRelation(changed, relation, !"rejected".equals(candidate.property("status")) && requiresAdmbwDirections(brief));
                }
            }
        }
        return ArchitectureSemanticPatch.replace(source, existing, replacement);
    }

    private String deleteElement(String source, Map<String, BlockAst> blocks, String id) {
        BlockAst existing = require(blocks, "element:" + id);
        if (existing.property("package") != null) throw new CommandProblem("DEPENDENCIES_EXIST", id,
                "Detach the element from its package before deletion", List.of("package:" + existing.property("package")));
        requireNoDependencies(id, dependencies(blocks, existing));
        return ArchitectureSemanticPatch.replace(source, existing, null);
    }

    String createRelation(String source, Map<String, BlockAst> blocks, RelationKey relation, String status,
                                  Map<String, String> properties) {
        String key = "relation:" + relation.id();
        if (blocks.containsKey(key)) throw problem("DUPLICATE_RELATION", "relation", "Relation already exists");
        validateNewRelation(source, blocks, relation);
        requireStatus(status);
        Map<String, String> values = new LinkedHashMap<>(properties);
        values.put("status", status == null ? "proposed" : status);
        BlockAst created = block("relation", List.of(relation.sourceId(), relation.relationType(), relation.targetId()), values, null);
        Map<String, BlockAst> changed = new LinkedHashMap<>(blocks);
        changed.put(key, created);
        validateContainment(changed);
        return ArchitectureSemanticPatch.replace(source, null, created);
    }

    private String updateRelation(String source, Map<String, BlockAst> blocks, RelationKey relation, String status) {
        BlockAst existing = require(blocks, "relation:" + relation.id());
        boolean requireAdmbw = status != null && !"rejected".equals(status)
                && !status.equals(existing.property("status")) && requiresAdmbwDirections(relationBrief(source, blocks));
        validateRelation(blocks, relation, requireAdmbw);
        requireStatus(status);
        return ArchitectureSemanticPatch.replace(source, existing,
                block("relation", existing.getHeaderTokens(), status == null ? Map.of() : Map.of("status", status), existing));
    }

    private String deleteRelation(String source, Map<String, BlockAst> blocks, RelationKey relation) {
        BlockAst existing = require(blocks, "relation:" + relation.id());
        requireNoDependencies(relation.id(), dependencies(blocks, existing));
        return ArchitectureSemanticPatch.replace(source, existing, null);
    }

    private String move(String source, Map<String, BlockAst> blocks, MoveOrGroupElement command) {
        require(blocks, "element:" + command.id());
        long existingParents = blocks.values().stream().filter(block -> "relation".equals(block.getKind()))
                .map(ArchitectureDslCommands::relationKey)
                .filter(key -> "CONTAINS".equals(key.relationType()) && key.targetId().equals(command.id())).count();
        if (existingParents > 1) throw problem("MULTIPLE_PARENTS", command.id(),
                "Resolve multiple existing containment parents before moving this element");
        String next = source;
        for (BlockAst candidate : blocks.values()) {
            if ("relation".equals(candidate.getKind())) {
                RelationKey key = relationKey(candidate);
                if ("CONTAINS".equals(key.relationType()) && key.targetId().equals(command.id())) {
                    if (key.sourceId().equals(command.parentId())) return source;
                    next = deleteRelation(next, ArchitectureSemanticPatch.index(next), key);
                }
            }
        }
        return command.parentId() == null ? next : createRelation(next, ArchitectureSemanticPatch.index(next),
                new RelationKey(command.parentId(), "CONTAINS", command.id()), "proposed", Map.of());
    }

    private ArchitectureBrief.Snapshot relationBrief(String source, Map<String, BlockAst> blocks) {
        return ArchitectureBrief.presentIn(blocks) ? ArchitectureBrief.read(model(source)) : null;
    }

    private static boolean requiresAdmbwDirections(ArchitectureBrief.Snapshot brief) {
        if (brief == null) return false;
        if (brief.problem() != null)
            throw problem(brief.problem(), ArchitectureBrief.ID, "Resolve the architecture brief before changing a relation");
        return brief.requiresAdmbwRelationDirections();
    }

    private static boolean relationSemanticsChanged(Map<String, BlockAst> before, Map<String, BlockAst> after, RelationKey key) {
        String id = "relation:" + key.id();
        var prior = before.get(id);
        if (prior == null) return true;
        String status = after.get(id).property("status");
        if ("rejected".equals(status)) return false;
        if (!Objects.equals(prior.property("status"), status)) return true;
        for (String endpoint : List.of("element:" + key.sourceId(), "element:" + key.targetId())) {
            if (before.get(endpoint) == null || after.get(endpoint) == null
                    || !elementType(before.get(endpoint)).equals(elementType(after.get(endpoint)))) return true;
        }
        return false;
    }

    private void validateNewRelation(String source, Map<String, BlockAst> blocks, RelationKey relation) {
        var brief = relationBrief(source, blocks);
        boolean requireAdmbw = requiresAdmbwDirections(brief);
        if (brief != null && brief.excludedRelationTypes().contains(relation.relationType()))
            throw problem("ARCHITECTURE_BRIEF_RULE", "relationType", "The selected architecture brief excludes this relation type");
        validateRelation(blocks, relation, requireAdmbw);
    }

    void validateRelation(Map<String, BlockAst> blocks, RelationKey relation) {
        validateRelation(blocks, relation, false);
    }

    private void validateRelation(Map<String, BlockAst> blocks, RelationKey relation, boolean requireAdmbw) {
        token(relation.sourceId(), "sourceId");
        token(relation.targetId(), "targetId");
        if (relation.sourceId().equals(relation.targetId())) throw problem("SELF_RELATION", "targetId", "Self-relations are not permitted");
        if (!DslValidator.relationTypes().contains(relation.relationType())) throw problem("UNKNOWN_RELATION_TYPE", "relationType", "Unknown relation type");
        String sourceType = elementType(require(blocks, "element:" + relation.sourceId()));
        String targetType = elementType(require(blocks, "element:" + relation.targetId()));
        String sourceRoot = catalogue.rootFor(sourceType);
        String targetRoot = catalogue.rootFor(targetType);
        if (!catalogue.allows(sourceRoot, relation.relationType(), targetRoot)) {
            throw problem("INCOMPATIBLE_RELATION", "relationType", "Relation direction or endpoint types are incompatible");
        }
        if (requireAdmbw && !AdmbwFffmlvProfile.allowsCatalogueRelation(catalogue, sourceRoot, relation.relationType(), targetRoot))
            throw problem("ARCHITECTURE_BRIEF_RULE", "relationType",
                    "The binding ADMBw profile has no directed mapping for " + relation.id());
    }

    private static void validateContainment(Map<String, BlockAst> blocks) {
        Map<String, String> parents = new LinkedHashMap<>();
        for (BlockAst block : blocks.values()) {
            if (!"relation".equals(block.getKind())) continue;
            RelationKey key = relationKey(block);
            if ("CONTAINS".equals(key.relationType()) && parents.putIfAbsent(key.targetId(), key.sourceId()) != null) {
                throw problem("MULTIPLE_PARENTS", key.targetId(), "An element can have at most one containment parent");
            }
        }
        for (String id : parents.keySet()) {
            Set<String> visited = new LinkedHashSet<>();
            for (String cursor = id; cursor != null; cursor = parents.get(cursor)) {
                if (!visited.add(cursor)) throw problem("CONTAINMENT_CYCLE", id, "Containment must be acyclic");
            }
        }
    }

    private static List<String> dependencies(Map<String, BlockAst> blocks, BlockAst removed) {
        // No architecture or directory object references a catalogue responsibility block.
        if (CatalogueResponsibility.KIND.equals(removed.getKind())) return List.of();
        List<String> dependencies = new ArrayList<>();
        String id = removed.getHeaderTokens().getFirst();
        for (BlockAst candidate : blocks.values()) {
            if (ArchitectureSemanticPatch.key(candidate).equals(ArchitectureSemanticPatch.key(removed))) continue;
            boolean references = false;
            if ("element".equals(removed.getKind())) {
                references = switch (candidate.getKind()) {
                    case "relation" -> {
                        RelationKey key = relationKey(candidate);
                        yield key.sourceId().equals(id) || key.targetId().equals(id);
                    }
                    case "mapping" -> candidate.getHeaderTokens().contains(id);
                    case "organization" -> candidate.getProperties().stream().anyMatch(property ->
                            property.key().startsWith(OrganizationFragmentPreferences.PREFIX) && id.equals(property.value()));
                    case "view" -> candidate.propertyValues("include").contains(id);
                    case "element" -> id.equals(candidate.property("x-system-reference")) || id.equals(candidate.property("x-product-reference"));
                    case "evidence" -> referencesElement(candidate.property("for-relation"), id);
                    default -> false;
                };
            } else if ("organization".equals(removed.getKind())) {
                references = ArchitectureBrief.isTargetOrganizationReference(candidate, id)
                        || "organization".equals(candidate.getKind()) && candidate.propertyValues("parentId").contains(id)
                        || "element".equals(candidate.getKind()) && candidate.propertyValues(ArchitectureOrganization.RESPONSIBLE_ID).contains(id)
                        || CatalogueResponsibility.KIND.equals(candidate.getKind())
                            && candidate.propertyValues(CatalogueResponsibility.ORGANIZATION).contains(id);
            } else if ("package".equals(removed.getKind())) {
                references = "package".equals(candidate.getKind()) && id.equals(candidate.property("parent"))
                        || "element".equals(candidate.getKind()) && id.equals(candidate.property("package"));
            } else if ("view".equals(removed.getKind())) {
                references = "evidence".equals(candidate.getKind()) && id.equals(candidate.property(SnapshotEvidence.VIEW));
            } else if ("relation".equals(removed.getKind())) {
                references = relationKey(removed).id().equals(candidate.property("for-relation"))
                        || AnalysisSnapshotAdoption.relationMembers(candidate).contains(relationKey(removed).id())
                        || ArchitectureBuildingBlocks.relationMembers(candidate).contains(relationKey(removed).id());
            }
            if (references) dependencies.add(ArchitectureSemanticPatch.key(candidate));
        }
        return List.copyOf(dependencies);
    }

    private static boolean referencesElement(String relation, String id) {
        return relation != null && List.of(relation.split("\\s+")).contains(id);
    }

    private static void requireNoDependencies(String id, List<String> dependencies) {
        if (!dependencies.isEmpty()) throw new CommandProblem("DEPENDENCIES_EXIST", id,
                "Remove or reassign dependent objects before deletion", dependencies);
    }

    static BlockAst block(String kind, List<String> header, Map<String, String> changes, BlockAst existing) {
        Map<String, String> properties = new LinkedHashMap<>();
        if (existing != null) {
            for (PropertyAst property : existing.getProperties()) {
                if (properties.putIfAbsent(property.key(), property.value()) != null) {
                    throw problem("DUPLICATE_PROPERTY", property.key(), "Ambiguous property on edited object");
                }
            }
        }
        properties.putAll(changes);
        // The form sends an empty selection to detach. Keep the canonical absence of a reference.
        if ("element".equals(kind) && "".equals(changes.get(ArchitectureOrganization.RESPONSIBLE_ID)))
            properties.remove(ArchitectureOrganization.RESPONSIBLE_ID);
        if ("organization".equals(kind)) properties.entrySet().removeIf(entry ->
                entry.getKey().startsWith(OrganizationFragmentPreferences.PREFIX) && "".equals(changes.get(entry.getKey())));
        if ("organization".equals(kind) && "".equals(changes.get("parentId")))
            properties.remove("parentId");
        List<PropertyAst> values = properties.entrySet().stream().map(e -> new PropertyAst(e.getKey(), e.getValue(), null)).toList();
        Map<String, String> extensions = new LinkedHashMap<>();
        properties.forEach((key, value) -> { if (key.startsWith("x-")) extensions.put(key, value); });
        return new BlockAst(kind, header, values, List.of(), extensions, null);
    }

    private static BlockAst require(Map<String, BlockAst> blocks, String id) {
        BlockAst block = blocks.get(id);
        if (block == null) throw problem("NOT_FOUND", id, "Object is not present in this context and commit");
        return block;
    }

    private static String elementType(BlockAst block) {
        List<String> header = block.getHeaderTokens();
        if (header.size() != 3 || !"type".equals(header.get(1))) throw problem("INVALID_HEADER", "type", "Malformed element header");
        return header.get(2);
    }

    private static RelationKey relationKey(BlockAst block) {
        List<String> header = block.getHeaderTokens();
        if (header.size() != 3) throw problem("INVALID_HEADER", "relation", "Malformed relation header");
        return new RelationKey(header.get(0), header.get(1), header.get(2));
    }

    void requireType(String type) {
        if (type == null || !catalogue.typeRoots().containsKey(type)) throw problem("UNKNOWN_ELEMENT_TYPE", "type", "Choose a metamodel element type");
    }

    private static void requireStatus(String status) {
        if (status != null && !DslValidator.relationStatuses().contains(status)) throw problem("INVALID_STATUS", "status", "Choose a permitted relation status");
    }

    private static void requireProperties(Map<String, String> properties, boolean creating) {
        for (var entry : properties.entrySet()) {
            if (entry.getValue() == null) throw problem("INVALID_VALUE", entry.getKey(), "Property value must be a non-null string");
            if (!ELEMENT_PROPERTIES.contains(entry.getKey())) throw problem("READ_ONLY_PROPERTY", entry.getKey(), "Property is not editable");
            if (entry.getValue().length() > 8000) throw problem("VALUE_TOO_LONG", entry.getKey(), "Property exceeds 8000 characters");
            if (entry.getValue().chars().anyMatch(value -> (value < 32 && value != '\n' && value != '\r' && value != '\t')
                    || value == 0xfffe || value == 0xffff)) throw problem("INVALID_VALUE", entry.getKey(), "Property contains unsupported control characters");
        }
        if ((creating || properties.containsKey("title")) && (properties.get("title") == null || properties.get("title").isBlank())) {
            throw problem("REQUIRED_PROPERTY", "title", "Title is required");
        }
        String stereotype = properties.get(AdmbwFffmlvProfile.TYPE);
        if (stereotype != null && !stereotype.isEmpty() && !AdmbwFffmlvProfile.ELEMENT_STEREOTYPES.contains(stereotype)) {
            throw problem("INVALID_VALUE", AdmbwFffmlvProfile.TYPE, "Choose a supported ADMBw stereotype");
        }
        String status = properties.get("x-editor-status");
        if (status != null && !Set.of("draft", "active", "retired").contains(status)) throw problem("INVALID_STATUS", "x-editor-status", "Choose draft, active or retired");
    }

    private static void token(String value, String field) {
        if (value == null || !value.matches("[A-Za-z0-9][A-Za-z0-9_.-]{0,127}")) throw problem("INVALID_ID", field, "Identity must be a bounded DSL identifier");
    }

    private static CommandProblem problem(String code, String field, String message) {
        return new CommandProblem(code, field, message, List.of());
    }
}
