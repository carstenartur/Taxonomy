package com.taxonomy.dsl.command;

import com.taxonomy.dsl.ast.BlockAst;
import com.taxonomy.dsl.ast.PropertyAst;
import com.taxonomy.dsl.command.ArchitectureBuildingBlocks.*;
import com.taxonomy.dsl.command.ArchitectureCommand.SetBuildingBlockPolicy;
import com.taxonomy.dsl.planning.ArchitectureBrief;
import java.util.*;
import static com.taxonomy.dsl.command.ArchitectureBuildingBlocks.*;

/** Organisation policies are versioned decisions over a source repository and block family. */
final class BuildingBlockPolicies {
    private BuildingBlockPolicies() {}
    private static final String PREFIX = "x-block-policy.";
    private record Rule(String repository, String block, Policy mode) {}

    static String store(ArchitectureDslCommands commands, String source, SetBuildingBlockPolicy command) {
        identifier(command.organizationId(), 128); routing(command.repositoryId()); identifier(command.blockId(), 80);
        var unit = ArchitectureSemanticPatch.index(source).get("organization:" + command.organizationId());
        if (unit == null) throw problem("UNKNOWN_ORGANIZATION", "Select an existing organisation for the block policy");
        String key = key(command.repositoryId(), command.blockId());
        var values = new ArrayList<PropertyAst>();
        unit.getProperties().stream().filter(property -> !key.equals(property.key())).forEach(values::add);
        if (command.mode() != null) values.add(new PropertyAst(key,
                command.repositoryId() + "\t" + command.blockId() + "\t" + command.mode().name(), null));
        var extensions = new TreeMap<>(unit.getExtensions());
        extensions.remove(key);
        values.stream().filter(property -> property.key().startsWith("x-")).forEach(property -> extensions.put(property.key(), property.value()));
        String next = ArchitectureSemanticPatch.replace(source, unit,
                new BlockAst(unit.getKind(), unit.getHeaderTokens(), values, unit.getChildren(), extensions, null));
        commands.validateReconciledSource(source, next);
        return next;
    }

    static void validate(String source) {
        for (var block : ArchitectureSemanticPatch.index(source).values()) {
            var seen = new HashSet<String>();
            for (var property : block.getProperties()) {
                if (!property.key().startsWith(PREFIX)) continue;
                if (!"organization".equals(block.getKind()) || !seen.add(property.key()))
                    throw problem("INVALID_BUILDING_BLOCK_POLICY", "A block policy requires one unambiguous organisation declaration");
                read(property);
            }
        }
    }

    static List<PolicyDecision> resolve(String source) {
        validate(source);
        var commands = new ArchitectureDslCommands();
        var model = commands.model(source);
        var brief = ArchitectureBrief.read(model);
        String target = brief.fields().get(ArchitectureBrief.TARGET_ORGANIZATION);
        if (target == null) return List.of();
        if (brief.problem() != null) throw problem("INVALID_BUILDING_BLOCK_POLICY", "Resolve the architecture brief before using block policies");
        var units = ArchitectureSemanticPatch.index(source);
        var seen = new HashSet<String>();
        var decisions = new TreeMap<String, PolicyDecision>();
        for (String id = target; id != null; ) {
            var unit = units.get("organization:" + id);
            if (unit == null || !seen.add(id)) throw problem("INVALID_BUILDING_BLOCK_POLICY", "Target organisation ancestry is invalid");
            properties(unit);
            for (var property : unit.getProperties()) {
                if (!property.key().startsWith(PREFIX)) continue;
                var rule = read(property);
                decisions.putIfAbsent(property.key(), new PolicyDecision(target, id, rule.repository(), rule.block(), rule.mode()));
            }
            id = unit.property("parentId");
            // Match ArchitectureOrganization: only the exact empty string denotes a root.
            if ("".equals(id)) id = null;
        }
        return decisions.values().stream().sorted(Comparator.comparing(PolicyDecision::repositoryId).thenComparing(PolicyDecision::blockId)).toList();
    }

    private static Rule read(PropertyAst property) {
        var values = property.value().split("\t", -1);
        if (values.length != 3) throw problem("INVALID_BUILDING_BLOCK_POLICY", "Incomplete block policy identity");
        routing(values[0]); identifier(values[1], 80);
        if (!property.key().equals(key(values[0], values[1]))) throw problem("INVALID_BUILDING_BLOCK_POLICY", "Policy key and source identity differ");
        try { return new Rule(values[0], values[1], Policy.valueOf(values[2])); }
        catch (IllegalArgumentException unknown) { throw problem("INVALID_BUILDING_BLOCK_POLICY", "Unknown block policy mode"); }
    }
    private static String key(String repository, String block) { return PREFIX + hash(repository + "\n" + block).substring(0, 40); }
}
