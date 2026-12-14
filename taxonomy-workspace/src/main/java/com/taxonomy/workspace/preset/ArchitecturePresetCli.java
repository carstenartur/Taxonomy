package com.taxonomy.workspace.preset;

import com.taxonomy.dsl.command.ArchitectureDslCommands;
import com.taxonomy.dsl.command.ArchitectureSemanticPatch;
import com.taxonomy.dsl.merge.TaxDslMergeConflict;
import com.taxonomy.dsl.merge.TaxDslSemanticMerger;
import com.taxonomy.dsl.validation.DslValidator;
import org.eclipse.jgit.api.Git;
import tools.jackson.databind.JsonNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.TreeSet;

import static com.taxonomy.workspace.preset.PresetSource.JSON;
import static java.nio.charset.StandardCharsets.UTF_8;
import static java.nio.file.LinkOption.NOFOLLOW_LINKS;
import static java.nio.file.StandardOpenOption.CREATE_NEW;

/** Offline review and materialisation. Never writes to either the Git registry or the input project. */
public final class ArchitecturePresetCli {
    static final String PROJECT = "architecture-project.yaml";
    static final String LOCK = "architecture-preset.lock.json";
    static final String MODEL = "architecture.taxdsl";
    static final String ANALYSIS = "analysis.json";

    private ArchitecturePresetCli() {}

    public static void main(String[] args) throws IOException {
        System.out.println(json(run(args)));
    }

    static Preview run(String... args) throws IOException {
        boolean apply = args.length == 6 && "apply".equals(args[0]);
        if (!apply && !(args.length == 4 && "preview".equals(args[0])))
            throw new IllegalArgumentException("preview REGISTRY COMMIT PROJECT | apply REGISTRY COMMIT PROJECT TOKEN NEW_DIRECTORY");
        Plan plan = prepare(Path.of(args[1]), args[2], Path.of(args[3]));
        if (apply) plan.write(args[4], Path.of(args[5]));
        return plan.preview();
    }

    record Project(String project, String presetId, String businessText, Map<String, String> overrides) {
        Project {
            ArchitecturePreset.identifier(project);
            ArchitecturePreset.identifier(presetId);
            if (businessText.isBlank()) throw new IllegalArgumentException("Empty requirement");
            overrides = Map.copyOf(overrides);
        }
    }

    record Lock(String project, String presetId, String version, String commit, String sha256,
                Map<String, String> overrides, String baselineSha256) {}
    record Change(String path, JsonNode oldDefault, JsonNode newDefault, JsonNode oldEffective,
                  JsonNode newEffective, boolean overridden) {}
    record Preview(Lock previous, Lock next, List<Change> settings, List<ArchitectureSemanticPatch.BlockChange> model,
                   List<TaxDslMergeConflict> conflicts, String token) {}
    record Plan(Preview preview, String project, String model, String analysis) {
        private void write(String token, Path destination) throws IOException {
            if (preview.token == null || !preview.token.equals(token))
                throw new IllegalArgumentException("Unresolved conflicts or stale preview. Review the current preview first");
            Files.createDirectory(destination);
            Files.writeString(destination.resolve(PROJECT), project, CREATE_NEW);
            Files.writeString(destination.resolve(MODEL), model, CREATE_NEW);
            Files.writeString(destination.resolve(ANALYSIS), analysis, CREATE_NEW);
            Files.writeString(destination.resolve(LOCK), json(preview.next), CREATE_NEW);
        }
    }

    static Plan prepare(Path registry, String commit, Path directory) throws IOException {
        String input = read(directory.resolve(PROJECT), PresetSource.MAX_BYTES);
        Project project = PresetSource.yaml(input, Project.class);
        Path lockFile = directory.resolve(LOCK);
        boolean initializing = Files.notExists(lockFile, NOFOLLOW_LINKS);
        String previous = initializing ? "" : read(lockFile, 2 * PresetSource.MAX_BYTES);
        Lock lock = initializing ? null : Objects.requireNonNull(JSON.readValue(previous, Lock.class), "Invalid lock");
        Path modelFile = directory.resolve(MODEL);
        String local = initializing && Files.notExists(modelFile, NOFOLLOW_LINKS) ? "" : read(modelFile, 8 * 1024 * 1024);
        if (!initializing && local.isBlank()) throw new IllegalArgumentException("Expected the existing project model");
        String base = "";
        ArchitecturePreset defaults = null, effective = null;
        PresetSource source;
        try (Git git = Git.open(registry.toFile())) {
            source = PresetSource.read(git.getRepository(), project.presetId, commit);
            if (lock != null) {
                if (!project.project.equals(lock.project) || !project.presetId.equals(lock.presetId))
                    throw new IllegalArgumentException("Lock belongs to a different project or preset");
                var old = PresetSource.read(git.getRepository(), lock.presetId, lock.commit);
                defaults = old.preset();
                effective = old.apply(lock.overrides);
                base = PresetArchitecture.render(effective, lock.commit, old.sha256());
                if (!old.sha256().equals(lock.sha256) || !defaults.version().equals(lock.version)
                        || !baseline(effective, base).equals(lock.baselineSha256))
                    throw new IllegalArgumentException("Locked source or generated baseline cannot be reproduced");
                if (defaults.version().equals(source.preset().version()) && !defaults.equals(source.preset()))
                    throw new IllegalArgumentException("Changed organisation defaults require a new preset version");
            }
        }
        var target = source.apply(project.overrides);
        String incoming = PresetArchitecture.render(target, commit, source.sha256());
        var next = new Lock(project.project, project.presetId, target.version(), commit, source.sha256(),
                project.overrides, baseline(target, incoming));
        var settings = compare(defaults, source.preset(), effective, target, project.overrides);
        var merge = new TaxDslSemanticMerger().merge(base, local, incoming);
        if (!merge.isSuccessful())
            return new Plan(new Preview(lock, next, settings, List.of(), merge.conflicts(), null), input, null, null);
        String merged = local.isEmpty() ? incoming : ArchitectureSemanticPatch.applyProjection(local, merge.mergedText());
        var commands = new ArchitectureDslCommands();
        commands.validateReconciledSource(local, merged);
        var validation = new DslValidator().validate(commands.model(merged));
        if (!validation.isValid()) throw new IllegalArgumentException("Invalid project DSL: " + validation.getErrors());
        String analysis = json(target.analysis().request(project.businessText));
        String token = hash(json(List.of(input, previous, local, next, merged, analysis)));
        var preview = new Preview(lock, next, settings, ArchitectureSemanticPatch.between(local, merged), List.of(), token);
        return new Plan(preview, input, merged, analysis);
    }

    /** Compare both layers so a changed organisation default stays visible behind a local choice. */
    private static List<Change> compare(ArchitecturePreset oldDefaults, ArchitecturePreset newDefaults,
                                        ArchitecturePreset oldEffective, ArchitecturePreset newEffective,
                                        Map<String, String> overrides) {
        Map<String, JsonNode> before = leaves(oldDefaults), after = leaves(newDefaults);
        Map<String, JsonNode> from = leaves(oldEffective), to = leaves(newEffective);
        var paths = new TreeSet<>(before.keySet());
        paths.addAll(after.keySet());
        var changes = new ArrayList<Change>();
        for (String path : paths) {
            if (!Objects.equals(before.get(path), after.get(path)) || !Objects.equals(from.get(path), to.get(path)))
                changes.add(new Change(path, before.get(path), after.get(path), from.get(path), to.get(path),
                        overrides.containsKey(path)));
        }
        return List.copyOf(changes);
    }

    private static Map<String, JsonNode> leaves(ArchitecturePreset preset) {
        var result = new TreeMap<String, JsonNode>();
        if (preset != null) collect(JSON.valueToTree(preset), "", result);
        return result;
    }

    private static void collect(JsonNode node, String path, Map<String, JsonNode> result) {
        if (node.isObject()) node.properties().forEach(e -> collect(e.getValue(), path + "/" + e.getKey(), result));
        else result.put(path, node);
    }

    private static String read(Path path, int limit) throws IOException {
        if (!Files.isRegularFile(path, NOFOLLOW_LINKS) || Files.size(path) > limit)
            throw new IllegalArgumentException("Expected a regular file up to " + limit + " bytes at " + path);
        return Files.readString(path);
    }

    private static String json(Object value) {
        return JSON.writerWithDefaultPrettyPrinter().writeValueAsString(value) + "\n";
    }

    private static String hash(String value) { return PresetSource.digest(value.getBytes(UTF_8)); }

    private static String baseline(ArchitecturePreset effective, String model) {
        return hash(JSON.writeValueAsString(List.of(effective, model)));
    }
}
