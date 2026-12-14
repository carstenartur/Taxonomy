package com.taxonomy.workspace.preset;

import org.eclipse.jgit.lib.Constants;
import org.eclipse.jgit.lib.FileMode;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.revwalk.RevWalk;
import org.eclipse.jgit.treewalk.TreeWalk;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

/** The registry is a local Git repository. Read only the pinned tree, never its working files. */
record PresetSource(String commit, String sha256, ArchitecturePreset preset) {
    static final int MAX_BYTES = 256 * 1024;
    static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES,
                    DeserializationFeature.FAIL_ON_NULL_CREATOR_PROPERTIES,
                    DeserializationFeature.FAIL_ON_MISSING_CREATOR_PROPERTIES,
                    DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS).build();

    static PresetSource read(Repository registry, String id, String commit) throws IOException {
        ArchitecturePreset.identifier(id);
        if (commit == null || !commit.matches("[0-9a-f]{40}"))
            throw new IllegalArgumentException("Expected a complete lower-case Git commit SHA");
        String path = "presets/" + id + "/architecture-preset.yaml";
        ObjectId object = ObjectId.fromString(commit);
        // RevWalk.parseCommit also peels annotated tags. Require the exact commit object instead.
        registry.open(object, Constants.OBJ_COMMIT);
        try (var walk = new RevWalk(registry);
             var tree = TreeWalk.forPath(registry, path, walk.parseCommit(object).getTree())) {
            if (tree == null || !FileMode.REGULAR_FILE.equals(tree.getFileMode(0)))
                throw new IllegalArgumentException("Missing regular Git file " + path);
            byte[] raw = registry.open(tree.getObjectId(0), Constants.OBJ_BLOB).getBytes(MAX_BYTES);
            var source = yaml(StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(raw)).toString(), ArchitecturePreset.class);
            if (!id.equals(source.id())) throw new IllegalArgumentException("Preset identity does not match registry path");
            return new PresetSource(commit, digest(raw), source);
        }
    }

    static <T> T yaml(String input, Class<T> schema) {
        var limits = new LoaderOptions();
        limits.setAllowDuplicateKeys(false);
        limits.setMaxAliasesForCollections(0);
        limits.setNestingDepthLimit(12);
        limits.setCodePointLimit(MAX_BYTES);
        Object value = new Yaml(new SafeConstructor(limits)).load(input);
        checkYaml(value, "");
        return JSON.convertValue(value, schema);
    }

    // Exclude non-string keys, dates, native tags, nulls and YAML's implicit numeric conversion.
    private static void checkYaml(Object value, String path) {
        if (path.equals("/analysis/architectureFragments")) {
            if (!(value instanceof Boolean)) throw new IllegalArgumentException("Expected a boolean at " + path);
            return;
        }
        if (value instanceof Map<?, ?> map) {
            for (var entry : map.entrySet()) {
                if (!(entry.getKey() instanceof String)) throw new IllegalArgumentException("Expected string keys");
                checkYaml(entry.getValue(), path + "/" + entry.getKey());
            }
        } else if (value instanceof List<?> list) {
            list.forEach(item -> checkYaml(item, path + "[]"));
        } else if (!(value instanceof String)) {
            throw new IllegalArgumentException("Expected text at " + path + ". Quote versions and numeric IDs");
        }
    }

    /** Project settings can replace named text fields, never manufacture a new identity or redirect a relation. */
    ArchitecturePreset apply(Map<String, String> overrides) {
        JsonNode tree = JSON.valueToTree(preset);
        overrides.forEach((path, value) -> {
            int delimiter = path.lastIndexOf('/');
            if (!path.matches("/(objective|lexicon/[^/]+|reviewRules/[^/]+|promptRules/[^/]+|analysis/(provider|language)"
                    + "|blocks/[^/]+/(title|description|elements/[^/]+/(title|description)|relations/[^/]+/rationale))")
                    || !tree.at(path).isString())
                throw new IllegalArgumentException("Missing or unsupported override " + path);
            ((ObjectNode) tree.at(path.substring(0, delimiter))).put(path.substring(delimiter + 1), value);
        });
        return JSON.treeToValue(tree, ArchitecturePreset.class);
    }

    static String digest(byte[] raw) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(raw));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
