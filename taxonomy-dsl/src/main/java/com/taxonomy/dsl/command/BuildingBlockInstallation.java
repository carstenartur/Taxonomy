package com.taxonomy.dsl.command;

import com.taxonomy.dsl.ast.BlockAst;
import com.taxonomy.dsl.command.ArchitectureBuildingBlocks.*;
import com.taxonomy.dsl.command.ArchitectureCommand.*;
import com.taxonomy.dsl.model.CatalogueReference;
import java.util.*;
import static com.taxonomy.dsl.command.ArchitectureBuildingBlocks.*;

/** Pinned graph adoption and conservative updates. No source declaration becomes a requirement claim. */
final class BuildingBlockInstallation {
    private BuildingBlockInstallation() {}
    private record Manifest(Installation installation, Map<String, String> baseline, Set<String> owned, Set<String> relations) {}

    static Installation read(BlockAst view) { return manifest(view).installation(); }

    private static Manifest manifest(BlockAst view) {
        String instance = view.property(INSTANCE_ID);
        requireView(view, INSTANCE, instanceViewId(instance));
        var source = new SourcePin(view.property(REPOSITORY), view.property(BRANCH), view.property(COMMIT),
                view.property(ID), view.property(VERSION), view.property(DIGEST));
        var bindings = decodeMap(view.property(BINDINGS));
        var ids = decodeMap(view.property(ELEMENT_IDS));
        if (ids.isEmpty() || ids.size() > MAX_ELEMENTS || !ids.entrySet().containsAll(bindings.entrySet())
                || new HashSet<>(ids.values()).size() != ids.size())
            throw problem("INVALID_BUILDING_BLOCK", "Invalid installed element and interface identities");
        var expectedOwnedElements = new TreeSet<String>();
        ids.forEach((original, target) -> {
            identifier(original, 128); identifier(target, 128);
            if (!bindings.containsKey(original)) {
                if (!target.equals(elementId(instance, original)))
                    throw problem("INVALID_BUILDING_BLOCK", "Installed element identity is not bound to this instance");
                expectedOwnedElements.add("element:" + target);
            }
        });
        var relations = lines(view.property(RELATIONS));
        for (String id : relations) {
            var relation = relation(id);
            if (!ids.containsValue(relation.sourceId()) || !ids.containsValue(relation.targetId()))
                throw problem("INVALID_BUILDING_BLOCK", "Installed relationship is outside its instance");
        }
        var baseline = decodeMap(view.property(BASELINE));
        var owned = lines(view.property(OWNED));
        var allowed = new HashSet<>(expectedOwnedElements);
        relations.forEach(id -> allowed.add("relation:" + id));
        if (!baseline.keySet().equals(allowed) || !baseline.keySet().containsAll(owned)
                || !owned.containsAll(expectedOwnedElements) || baseline.values().stream().anyMatch(value -> !value.matches("[0-9a-f]{64}"))
                || view.propertyValues("include").size() != ids.size() || !Set.copyOf(view.propertyValues("include")).equals(Set.copyOf(ids.values())))
            throw problem("INVALID_BUILDING_BLOCK", "Installed graph provenance is incomplete");
        return new Manifest(new Installation(instance, source, bindings, ids), Map.copyOf(baseline), owned, relations);
    }

    static String adopt(ArchitectureDslCommands commands, String source, AdoptBuildingBlock command) {
        String viewId = instanceViewId(command.instanceId());
        var pin = command.source();
        var publication = command.publication();
        if (!pin.blockId().equals(publication.blockId()) || !pin.version().equals(publication.version())
                || !pin.digest().equals(publication.digest()))
            throw problem("BLOCK_SOURCE_MISMATCH", "The source pin must identify this exact publication");
        if (policies(source).stream().anyMatch(rule -> rule.repositoryId().equals(pin.repositoryId())
                && rule.blockId().equals(pin.blockId()) && rule.mode() == Policy.EXCLUDE))
            throw problem("BUILDING_BLOCK_EXCLUDED", "The target organisation excludes this building block");
        var target = ArchitectureSemanticPatch.index(source);
        var oldView = target.get("view:" + viewId);
        Manifest previous = oldView == null ? null : manifest(oldView);
        if (previous != null && previous.installation().source().equals(pin)
                && previous.installation().interfaceBindings().equals(command.interfaceBindings())) return source;
        if (previous == null && command.previousSource() != null || previous != null
                && !previous.installation().source().equals(command.previousSource()))
            throw problem("BLOCK_PREVIOUS_VERSION", "Update requires the exact currently installed source pin");
        if (previous != null && (!pin.repositoryId().equals(previous.installation().source().repositoryId())
                || !pin.blockId().equals(previous.installation().source().blockId())))
            throw problem("BLOCK_SOURCE_MISMATCH", "An instance can update only the same repository and building block identity");
        if (previous != null && pin.version().equals(previous.installation().source().version())
                && !pin.digest().equals(previous.installation().source().digest()))
            throw problem("IMMUTABLE_BLOCK_VERSION", "The installed version cannot be redefined at another source commit; select a new version");
        if (previous != null) requireUnedited(target, previous);
        var graph = BuildingBlockPublication.graph(publication.graphDsl(), publication.interfaceElementIds());
        var ids = bind(command.instanceId(), graph, publication.interfaceElementIds(), command.interfaceBindings(), target);
        if (previous != null && command.interfaceBindings().values().stream().anyMatch(id -> previous.owned().contains("element:" + id)))
            throw problem("BLOCK_INTERFACE_BINDINGS", "An instance cannot bind an interface to its own replaceable member");

        var desiredElements = new TreeMap<String, BlockAst>();
        for (var entry : graph.elements().entrySet()) {
            if (publication.interfaceElementIds().contains(entry.getKey())) continue;
            String id = ids.get(entry.getKey());
            String type = entry.getValue().getHeaderTokens().get(2);
            commands.requireType(type);
            var fields = properties(entry.getValue());
            fields.putAll(origin(pin, command.instanceId())); fields.put("x-block-source-element", entry.getKey());
            desiredElements.put("element:" + id, ArchitectureDslCommands.block("element", List.of(id, "type", type), fields, null));
        }
        var desiredRelations = new TreeMap<String, BlockAst>();
        for (var entry : graph.relations().entrySet()) {
            var original = relation(entry.getKey());
            var remapped = new RelationKey(ids.get(original.sourceId()), original.relationType(), ids.get(original.targetId()));
            var fields = properties(entry.getValue());
            fields.putAll(origin(pin, command.instanceId())); fields.put("x-block-source-relation", original.id());
            desiredRelations.put("relation:" + remapped.id(), ArchitectureDslCommands.block("relation",
                    List.of(remapped.sourceId(), remapped.relationType(), remapped.targetId()), fields, null));
        }
        // Remove the old owner view in memory so only genuinely external references prevent a removal.
        String next = oldView == null ? source : ArchitectureSemanticPatch.replace(source, oldView, null);
        if (previous != null) {
            for (String key : previous.owned().stream().filter(key -> key.startsWith("relation:")).sorted().toList())
                if (!desiredRelations.containsKey(key)) next = commands.apply(next, new DeleteArchitectureRelation(relation(key.substring(9)))).dsl();
            for (String key : previous.owned().stream().filter(key -> key.startsWith("element:")).sorted().toList())
                if (!desiredElements.containsKey(key)) next = commands.apply(next, new DeleteArchitectureElement(key.substring(8))).dsl();
        }
        var owned = new TreeSet<String>();
        for (var entry : desiredElements.entrySet()) {
            var current = ArchitectureSemanticPatch.index(next).get(entry.getKey());
            if (current != null && (previous == null || !previous.owned().contains(entry.getKey())))
                throw new ArchitectureDslCommands.CommandProblem("BLOCK_IDENTITY_CONFLICT", "instanceId",
                        "An independently authored element already uses an installed identity", List.of(entry.getKey()));
            next = ArchitectureSemanticPatch.replace(next, current, entry.getValue());
            owned.add(entry.getKey());
        }
        for (var entry : desiredRelations.entrySet()) {
            var blocks = ArchitectureSemanticPatch.index(next);
            var current = blocks.get(entry.getKey());
            var relation = relation(entry.getKey().substring(9));
            if (current == null) {
                next = commands.createRelation(next, blocks, relation, "proposed", properties(entry.getValue()));
                owned.add(entry.getKey());
            } else if (previous != null && previous.owned().contains(entry.getKey())) {
                // Validate against the current destination profile even for a previously installed edge.
                String without = ArchitectureSemanticPatch.replace(next, current, null);
                commands.createRelation(without, ArchitectureSemanticPatch.index(without), relation, "proposed", properties(entry.getValue()));
                next = ArchitectureSemanticPatch.replace(next, current, entry.getValue());
                owned.add(entry.getKey());
            } else {
                // Existing local edges keep their status and evidence. Reuse does not claim ownership of them.
                if ("rejected".equals(current.property("status")))
                    throw problem("BLOCK_REJECTED_TARGET_RELATION", "Review the existing rejected relationship before reusing this block");
                String without = ArchitectureSemanticPatch.replace(next, current, null);
                commands.createRelation(without, ArchitectureSemanticPatch.index(without), relation, "proposed", Map.of());
            }
        }
        var installedBlocks = ArchitectureSemanticPatch.index(next);
        var baseline = new TreeMap<String, String>();
        desiredElements.keySet().forEach(key -> baseline.put(key, hash(canonical(installedBlocks.get(key)))));
        desiredRelations.keySet().forEach(key -> baseline.put(key, hash(canonical(installedBlocks.get(key)))));
        var fields = oldView == null ? new TreeMap<String, String>() : properties(oldView);
        fields.putAll(origin(pin, command.instanceId()));
        fields.put(KIND, INSTANCE); fields.put("title", publication.title()); fields.put("description", publication.description());
        fields.put(BINDINGS, encodeMap(command.interfaceBindings())); fields.put(ELEMENT_IDS, encodeMap(ids));
        fields.put(BASELINE, encodeMap(baseline)); fields.put(OWNED, lines(owned));
        fields.put(RELATIONS, lines(desiredRelations.keySet().stream().map(key -> key.substring(9)).toList()));
        next = ArchitectureSemanticPatch.replace(next, null, view(viewId, ids.values(), fields));
        commands.validateReconciledSource(source, next);
        return next;
    }

    private static Map<String, String> bind(String instance, BuildingBlockPublication.Graph graph, Set<String> interfaces,
            Map<String, String> bindings, Map<String, BlockAst> target) {
        if (!interfaces.equals(bindings.keySet())) throw problem("BLOCK_INTERFACE_BINDINGS", "Bind every declared interface exactly once");
        var ids = new TreeMap<String, String>();
        for (var entry : graph.elements().entrySet()) {
            String sourceId = entry.getKey();
            if (!interfaces.contains(sourceId)) { ids.put(sourceId, elementId(instance, sourceId)); continue; }
            String id = bindings.get(sourceId); identifier(id, 128);
            var existing = target.get("element:" + id);
            if (existing == null || existing.getHeaderTokens().size() != 3
                    || !entry.getValue().getHeaderTokens().get(2).equals(existing.getHeaderTokens().get(2)))
                throw problem("BLOCK_INTERFACE_TYPE", "Bind the published interface to an existing element of its exact type");
            properties(existing);
            String uuid = entry.getValue().property(CatalogueReference.UUID_PROPERTY);
            if (uuid != null && !uuid.equalsIgnoreCase(Objects.toString(existing.property(CatalogueReference.UUID_PROPERTY), "")))
                throw problem("BLOCK_INTERFACE_IDENTITY", "A catalogue interface must retain its exact catalogue identity");
            ids.put(sourceId, id);
        }
        if (new HashSet<>(ids.values()).size() != ids.size()) throw problem("BLOCK_INTERFACE_BINDINGS", "Different graph members need distinct identities");
        return ids;
    }

    private static void requireUnedited(Map<String, BlockAst> target, Manifest previous) {
        var changed = changedMembers(target, previous);
        if (!changed.isEmpty()) throw new ArchitectureDslCommands.CommandProblem("BLOCK_LOCAL_CONFLICT", "buildingBlock",
                "Installed members have local changes; review them before choosing an update", List.copyOf(changed));
    }
    static boolean unchanged(Map<String, BlockAst> target, BlockAst view) {
        var previous = manifest(view);
        return previous.installation().elementIds().values().stream().allMatch(id -> target.containsKey("element:" + id))
                && changedMembers(target, previous).isEmpty();
    }
    private static Set<String> changedMembers(Map<String, BlockAst> target, Manifest previous) {
        var changed = new TreeSet<String>();
        previous.baseline().forEach((key, digest) -> {
            var current = target.get(key);
            if (current == null || !digest.equals(hash(canonical(current)))) changed.add(key);
        });
        return changed;
    }
    static Map<String, String> origin(SourcePin pin, String instance) {
        var fields = new TreeMap<String, String>();
        fields.put(REPOSITORY, pin.repositoryId()); fields.put(BRANCH, pin.branch()); fields.put(COMMIT, pin.commit());
        fields.put(ID, pin.blockId()); fields.put(VERSION, pin.version()); fields.put(DIGEST, pin.digest()); fields.put(INSTANCE_ID, instance);
        return fields;
    }
    private static String elementId(String instance, String sourceId) { return "bb-" + instance + "-" + hash(sourceId).substring(0, 20); }
    private static RelationKey relation(String value) {
        var tokens = value.split(" ", -1);
        if (tokens.length != 3) throw problem("INVALID_BUILDING_BLOCK", "Invalid directed relationship identity");
        for (String token : tokens) identifier(token, 128);
        return new RelationKey(tokens[0], tokens[1], tokens[2]);
    }
}
