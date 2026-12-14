package com.taxonomy.workspace.preset;

import com.taxonomy.dsl.command.ArchitectureBuildingBlocks;
import com.taxonomy.dsl.command.ArchitectureCommand;
import com.taxonomy.dsl.command.ArchitectureDslCommands;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Project a pinned preset into an ordinary architecture brief and reusable, frozen DSL publications. */
final class PresetArchitecture {
    private static final Pattern TOKEN = Pattern.compile("\\{\\{([^{}]*)}}|\\{\\{|}}");
    private final Map<String, String> lexicon;

    private PresetArchitecture(Map<String, String> lexicon) {
        this.lexicon = lexicon;
        if (lexicon.values().stream().anyMatch(value -> TOKEN.matcher(value).find()))
            throw new IllegalArgumentException("Preset lexicon entries must be literal text");
    }

    static String render(ArchitecturePreset preset, String commit, String sha256) {
        if (!commit.matches("[0-9a-f]{40}") || !sha256.matches("[0-9a-f]{64}"))
            throw new IllegalArgumentException("An exact preset commit and SHA-256 digest are required");
        var renderer = new PresetArchitecture(preset.lexicon());
        var commands = new ArrayList<ArchitectureCommand>();
        var fields = new TreeMap<String, String>();
        fields.put("objective", renderer.expand(preset.objective()));
        var policy = preset.analysis();
        fields.put("referenceArchitecture", preset.id() + "@" + preset.version() + " git:" + commit + " sha256:" + sha256
                + " provider:" + policy.provider() + " model:" + policy.modelId() + "@" + policy.modelRevision());
        var advice = new ArrayList<String>();
        if (!preset.lexicon().isEmpty()) advice.add(renderer.guidance("Lexicon", preset.lexicon()));
        if (!preset.promptRules().isEmpty()) advice.add(renderer.guidance("Prompt", preset.promptRules()));
        if (!advice.isEmpty()) fields.put("decision", String.join(" ", advice));
        if (!preset.reviewRules().isEmpty()) fields.put("deliverables", renderer.guidance("Review", preset.reviewRules()));
        commands.add(new ArchitectureCommand.SetArchitectureBrief(fields));
        // The DTO sorts every map by stable identifier, including the block and member selections.
        preset.blocks().forEach((id, block) -> renderer.publish(commands, id, preset.version(), block));
        return new ArchitectureDslCommands().applyAll("", commands).dsl();
    }

    private void publish(List<ArchitectureCommand> commands, String id, String version, ArchitecturePreset.Block block) {
        block.elements().forEach((key, element) -> commands.add(new ArchitectureCommand.CreateArchitectureElement(
                key, element.type(), Map.of("title", expand(element.title()), "description", expand(element.description())))));
        var relations = new ArrayList<ArchitectureCommand.RelationKey>();
        for (var edge : block.relations().values()) {
            var relation = new ArchitectureCommand.RelationKey(edge.source(), edge.type(), edge.target());
            commands.add(new ArchitectureCommand.CreateArchitectureRelation(relation, "proposed",
                    Map.of("provenance", expand(edge.rationale()))));
            relations.add(relation);
        }
        commands.add(new ArchitectureCommand.PublishBuildingBlock(new ArchitectureBuildingBlocks.Definition(
                id, version, expand(block.title()), expand(block.description()),
                List.copyOf(block.elements().keySet()), relations, Set.of())));
    }

    private String guidance(String label, Map<String, String> rules) {
        var result = new StringBuilder(label);
        for (var rule : rules.entrySet()) {
            result.append(" [").append(rule.getKey()).append("] ").append(expand(rule.getValue()));
            if (result.length() > 4096) throw new IllegalArgumentException(label + " rules exceed 4096 characters");
        }
        return result.toString();
    }

    /** Expand text once, before DSL quoting. IDs, relation types and source pins cannot be templated. */
    private String expand(String text) {
        var matcher = TOKEN.matcher(text);
        var result = new StringBuilder();
        while (matcher.find()) {
            String key = matcher.group(1);
            if (key == null || !lexicon.containsKey(key))
                throw new IllegalArgumentException("Unknown or malformed preset lexicon token " + matcher.group());
            matcher.appendReplacement(result, Matcher.quoteReplacement(lexicon.get(key)));
            if (result.length() > 8000) throw new IllegalArgumentException("Expanded preset text exceeds 8000 characters");
        }
        return matcher.appendTail(result).toString();
    }
}
