package com.taxonomy.dsl.command;

import com.taxonomy.dsl.command.ArchitectureCommand.*;
import com.taxonomy.dsl.ast.BlockAst;
import com.taxonomy.dsl.ast.DocumentAst;
import com.taxonomy.dsl.ast.PropertyAst;
import com.taxonomy.dsl.serializer.TaxDslSerializer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

/** Versioned, explicitly selected architecture graphs and their reviewed installations. */
public final class ArchitectureBuildingBlocks {
    private ArchitectureBuildingBlocks() {}
    static final String KIND = "x-building-block-kind";
    static final String DEFINITION = "definition-v1";
    static final String INSTANCE = "instance-v1";
    static final String ID = "x-block-id";
    static final String VERSION = "x-block-version";
    static final String DIGEST = "x-block-digest";
    static final String GRAPH = "x-block-graph";
    static final String INTERFACES = "x-block-interfaces";
    static final String RELATIONS = "x-block-relations";
    static final String BINDINGS = "x-block-bindings";
    static final String INTERFACE_CONTRACTS = "x-block-interface-contracts";
    static final String ELEMENT_IDS = "x-block-element-ids";
    static final String BASELINE = "x-block-baseline";
    static final String OWNED = "x-block-owned";
    static final String REPOSITORY = "x-block-source-repository";
    static final String BRANCH = "x-block-source-branch";
    static final String COMMIT = "x-block-source-commit";
    static final String INSTANCE_ID = "x-block-instance";
    static final int MAX_ELEMENTS = 256;
    static final int MAX_RELATIONS = 1024;
    static final int MAX_GRAPH_CHARS = 1024 * 1024;

    public record Definition(String blockId, String version, String title, String description,
                             List<String> elementIds, List<RelationKey> relations, Set<String> interfaceElementIds) {
        public Definition {
            identifier(blockId, 80); identifier(version, 64); text(title, 8000, false); text(description, 8000, true);
            elementIds = List.copyOf(elementIds); relations = List.copyOf(relations); interfaceElementIds = Set.copyOf(interfaceElementIds);
            if (elementIds.isEmpty() || elementIds.size() > MAX_ELEMENTS || relations.size() > MAX_RELATIONS)
                throw problem("BLOCK_LIMIT", "Select 1–256 elements and at most 1024 relationships");
            if (new HashSet<>(elementIds).size() != elementIds.size() || new HashSet<>(relations).size() != relations.size())
                throw problem("BLOCK_DUPLICATE_MEMBER", "Select each element and relationship once");
            elementIds.forEach(id -> identifier(id, 128));
            if (!new HashSet<>(elementIds).containsAll(interfaceElementIds))
                throw problem("BLOCK_INTERFACE_BINDINGS", "Interfaces must belong to the selected graph");
        }
    }
    public record Published(String blockId, String version, String title, String description, String graphDsl,
                            Set<String> interfaceElementIds, String digest) {
        public Published {
            identifier(blockId, 80); identifier(version, 64); text(title, 8000, false); text(description, 8000, true);
            interfaceElementIds = Set.copyOf(interfaceElementIds);
            BuildingBlockPublication.graph(graphDsl, interfaceElementIds);
            if (!publicationDigest(blockId, version, title, description, graphDsl, interfaceElementIds).equals(digest))
                throw problem("BLOCK_DIGEST_MISMATCH", "Published graph or metadata differs from its recorded digest");
        }
    }
    public record SourcePin(String repositoryId, String branch, String commit, String blockId, String version, String digest) {
        public SourcePin {
            routing(repositoryId); routing(branch); identifier(blockId, 80); identifier(version, 64);
            if (commit == null || !commit.matches("[0-9a-f]{40}") || digest == null || !digest.matches("[0-9a-f]{64}"))
                throw problem("BLOCK_SOURCE_MISMATCH", "An exact source commit and publication digest are required");
        }
    }
    public record Installation(String instanceId, SourcePin source, Map<String, String> interfaceBindings,
                               Map<String, String> elementIds) {
        public Installation {
            identifier(instanceId, 64); Objects.requireNonNull(source);
            interfaceBindings = Map.copyOf(interfaceBindings); elementIds = Map.copyOf(elementIds);
        }
    }
    public enum Policy { PREFER, REQUIRE, EXCLUDE }
    public record PolicyDecision(String targetOrganizationId, String ruleOrganizationId, String repositoryId,
                                 String blockId, Policy mode) {}
    public record Requirement(PolicyDecision policy, boolean fulfilled, List<String> instanceIds) {
        public Requirement { instanceIds = List.copyOf(instanceIds); }
    }

    public static List<Published> publications(String source) {
        return ArchitectureSemanticPatch.index(source).values().stream().filter(view -> DEFINITION.equals(view.property(KIND)))
                .map(BuildingBlockPublication::read).sorted(Comparator.comparing(Published::blockId).thenComparing(Published::version)).toList();
    }
    public static Published publication(String source, String blockId, String version) {
        var view = ArchitectureSemanticPatch.index(source).get("view:" + definitionViewId(blockId, version));
        if (view == null) throw problem("BUILDING_BLOCK_NOT_FOUND", "The selected published block version is unavailable");
        return BuildingBlockPublication.read(view);
    }
    public static List<Installation> installations(String source) {
        return ArchitectureSemanticPatch.index(source).values().stream().filter(view -> INSTANCE.equals(view.property(KIND)))
                .map(BuildingBlockInstallation::read).sorted(Comparator.comparing(Installation::instanceId)).toList();
    }
    public static List<PolicyDecision> policies(String source) { return BuildingBlockPolicies.resolve(source); }
    public static List<Requirement> obligations(String source) {
        var installed = installations(source);
        var blocks = ArchitectureSemanticPatch.index(source);
        return policies(source).stream().filter(rule -> rule.mode() != Policy.PREFER).map(rule -> {
            var matches = installed.stream().filter(instance -> instance.source().repositoryId().equals(rule.repositoryId())
                    && instance.source().blockId().equals(rule.blockId())).toList();
            boolean fulfilled = rule.mode() == Policy.EXCLUDE ? matches.isEmpty()
                    : matches.stream().anyMatch(instance -> BuildingBlockInstallation.unchanged(blocks,
                            blocks.get("view:" + instanceViewId(instance.instanceId()))));
            return new Requirement(rule, fulfilled, matches.stream().map(Installation::instanceId).toList());
        }).toList();
    }
    public static String instanceViewId(String instanceId) { identifier(instanceId, 64); return "block-instance-" + instanceId; }
    public static String definitionViewId(String blockId, String version) {
        identifier(blockId, 80); identifier(version, 64);
        return "block-definition-" + hash(blockId + "\n" + version).substring(0, 40);
    }
    /** Null denotes an ordinary induced view; an empty string is an explicitly empty relationship selection. */
    public static String recordedRelationMembers(com.taxonomy.dsl.model.ArchitectureView view) {
        if (view == null) return null;
        var properties = view.getExtensions();
        if (!Set.of(DEFINITION, INSTANCE).contains(properties.getOrDefault(KIND, ""))) return null;
        String selection = properties.get(RELATIONS);
        if (selection == null) throw problem("INVALID_BUILDING_BLOCK", "Building block view lacks its relationship selection");
        lines(selection);
        return selection;
    }
    static String publish(ArchitectureDslCommands commands, String source, PublishBuildingBlock command) {
        return BuildingBlockPublication.publish(commands, source, command.definition());
    }
    static String adopt(ArchitectureDslCommands commands, String source, AdoptBuildingBlock command) {
        return BuildingBlockInstallation.adopt(commands, source, command);
    }
    static String policy(ArchitectureDslCommands commands, String source, SetBuildingBlockPolicy command) {
        return BuildingBlockPolicies.store(commands, source, command);
    }

    /** Imported manifests are validated independently of their current member contents. Local edits remain allowed. */
    static void validate(String source) {
        for (var block : ArchitectureSemanticPatch.index(source).values()) {
            if (block.property(KIND) == null) continue;
            if (DEFINITION.equals(block.property(KIND))) BuildingBlockPublication.read(block);
            else if (INSTANCE.equals(block.property(KIND))) BuildingBlockInstallation.read(block);
            else throw problem("INVALID_BUILDING_BLOCK", "Unknown building block manifest format");
        }
        BuildingBlockPolicies.validate(source);
    }

    static boolean ownsView(ArchitectureSemanticPatch.BlockChange change) {
        String text = change.after() == null ? change.before() : change.after();
        var block = ArchitectureSemanticPatch.index(text).get(change.id());
        if (block == null || !"view".equals(block.getKind()) || block.property(KIND) == null) return false;
        if (DEFINITION.equals(block.property(KIND))) BuildingBlockPublication.read(block);
        else if (INSTANCE.equals(block.property(KIND))) BuildingBlockInstallation.read(block);
        else return false;
        return true;
    }

    static Set<String> relationMembers(BlockAst block) {
        if (!INSTANCE.equals(block.property(KIND)) && !DEFINITION.equals(block.property(KIND))) return Set.of();
        return lines(block.property(RELATIONS));
    }

    static String publicationDigest(String id, String version, String title, String description, String graph, Set<String> interfaces) {
        var parts = new ArrayList<>(List.of(id, version, title, description, graph));
        parts.addAll(interfaces.stream().sorted().toList());
        return fingerprint(parts);
    }
    /** Length-delimited fields are also used by the durable editor command fingerprint. */
    public static String fingerprint(List<String> fields) {
        var value = new StringBuilder();
        for (String field : fields) {
            if (field == null) value.append("-1:");
            else value.append(field.length()).append(':').append(field);
        }
        return hash(value.toString());
    }
    static String hash(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch (NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
    static String canonical(BlockAst block) { return new TaxDslSerializer().serialize(new DocumentAst(null, List.of(block))); }
    static Map<String, String> properties(BlockAst block) {
        var result = new TreeMap<String, String>();
        for (var property : block.getProperties()) {
            if ("include".equals(property.key()) && "view".equals(block.getKind())) continue;
            if (result.putIfAbsent(property.key(), property.value()) != null)
                throw problem("INVALID_BUILDING_BLOCK", "Ambiguous properties on a building block member");
        }
        return result;
    }
    static BlockAst view(String id, Collection<String> members, Map<String, String> fields) {
        var values = new ArrayList<PropertyAst>();
        members.stream().sorted().forEach(member -> values.add(new PropertyAst("include", member, null)));
        new TreeMap<>(fields).forEach((key, value) -> values.add(new PropertyAst(key, value, null)));
        return new BlockAst("view", List.of(id), values, List.of(), fields, null);
    }
    static void requireView(BlockAst view, String expectedKind, String expectedId) {
        if (!"view".equals(view.getKind()) || !view.getHeaderTokens().equals(List.of(expectedId))
                || !expectedKind.equals(view.property(KIND)) || !view.getChildren().isEmpty())
            throw problem("INVALID_BUILDING_BLOCK", "Invalid building block manifest identity");
        properties(view);
    }
    static Set<String> lines(String value) {
        if (value == null || value.isEmpty()) return Set.of();
        var list = Arrays.asList(value.split("\n", -1));
        if (list.size() > MAX_ELEMENTS + MAX_RELATIONS || list.stream().anyMatch(String::isEmpty)
                || new HashSet<>(list).size() != list.size()) throw problem("INVALID_BUILDING_BLOCK", "Invalid manifest members");
        return Set.copyOf(list);
    }
    static String lines(Collection<String> values) { return String.join("\n", values.stream().sorted().toList()); }
    static String encodeMap(Map<String, String> values) {
        return String.join("\n", new TreeMap<>(values).entrySet().stream().map(entry -> entry.getKey() + "=" + entry.getValue()).toList());
    }
    static Map<String, String> decodeMap(String value) {
        var result = new TreeMap<String, String>();
        for (String entry : lines(value)) {
            int split = entry.indexOf('=');
            if (split <= 0 || split == entry.length() - 1 || result.putIfAbsent(entry.substring(0, split), entry.substring(split + 1)) != null)
                throw problem("INVALID_BUILDING_BLOCK", "Invalid manifest mapping");
        }
        return result;
    }
    static void identifier(String value, int maxLength) {
        if (value == null || value.length() > maxLength || !value.matches("[A-Za-z0-9][A-Za-z0-9_.-]*"))
            throw problem("INVALID_BLOCK_ID", "Building block identities must be bounded DSL identifiers");
    }
    static void routing(String value) {
        text(value, 255, false);
        if (value.chars().anyMatch(Character::isISOControl)) throw problem("BLOCK_SOURCE_MISMATCH", "Invalid source routing identity");
    }
    static void text(String value, int limit, boolean emptyAllowed) {
        if (value == null || value.length() > limit || !emptyAllowed && value.isBlank())
            throw problem("INVALID_BUILDING_BLOCK", "A bounded building block value is required");
        SnapshotEvidence.requireUtf8(value);
    }
    static ArchitectureDslCommands.CommandProblem problem(String code, String message) {
        return new ArchitectureDslCommands.CommandProblem(code, "buildingBlock", message, List.of());
    }
}
