package com.taxonomy.architecture.service;

import com.taxonomy.architecture.service.GuidanceEvaluator.Constraint;
import com.taxonomy.architecture.service.GuidanceEvaluator.Rule;
import com.taxonomy.dto.ArchitectureGuidance.Publication;
import com.taxonomy.dto.ArchitectureGuidance.Reference;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Only the trusted, prepared classpath resource supplies rules. No client rule loading or PDF access. */
record GuidanceProfile(String id, String edition, String digest, String workbook, String definition,
        List<Publication> publications, List<Rule> rules, List<Reference> references,
        Map<String,String> types, Map<String,String> sheets, Map<String,String> relations,
        Map<String,String> sequence, List<Fragment> fragments, Map<String,ProcessIdentity> processes) {

    record ProcessIdentity(String uuid, String source, String reference) {
        boolean matches(com.taxonomy.dto.RequirementElementView node) {
            var origin = node.getCatalogueOrigin();
            return (node.getCatalogueUuid() == null || uuid.equals(node.getCatalogueUuid()))
                    && (origin == null || (origin.source() == null || source.equals(origin.source()))
                    && (origin.reference() == null || reference.equals(origin.reference())));
        }
    }

    record Fragment(String id, String view, List<String> slots) {}

    static GuidanceProfile load(String resource) {
        try (var input = Objects.requireNonNull(GuidanceProfile.class.getResourceAsStream(resource), resource)) {
            byte[] data = input.readAllBytes();
            var root = JsonMapper.builder().build().readTree(data);
            var publications = new ArrayList<Publication>();
            for (var entry : root.path("publications")) {
                publications.add(new Publication(value(entry, "id"), value(entry, "title"), value(entry, "edition"),
                        value(entry, "url"), entry.hasNonNull("sha256") ? value(entry, "sha256") : null));
            }
            // Keep the source of the viewpoint page numbers first.
            String framework = value(root, "framework");
            publications.sort(java.util.Comparator.comparing(p -> !p.id().equals(framework)));
            if (!publications.getFirst().id().equals(framework)) throw new IllegalArgumentException("Unknown framework");
            var rules = new ArrayList<Rule>();
            for (var item : root.path("views")) {
                var constraints = new ArrayList<Constraint>();
                for (var test : item.path("every")) {
                    constraints.add(new Constraint(value(test, "type"), strings(test.path("paths")),
                            test.hasNonNull("position") ? value(test, "position") : null));
                }
                rules.add(new Rule(value(item, "id"), value(item, "title"), item.path("page").asInt(),
                        value(item, "section"), strings(item.path("required")), strings(item.path("relations")),
                        strings(item.path("optional")), item.has("manual") && item.path("manual").asBoolean(),
                        constraints, strings(item.path("acyclic"))));
            }
            var references = new ArrayList<Reference>();
            var processes = new LinkedHashMap<String,ProcessIdentity>();
            for (var process : root.path("processes")) {
                var original = process.path("original");
                processes.put(value(process, "code"), new ProcessIdentity(value(process, "uuid"),
                        value(original, "source"), value(original, "reference")));
                for (var ref : process.path("citations")) {
                    references.add(new Reference(value(process, "code"), value(ref, "publication"),
                            value(ref, "chapter") + "/" + value(ref, "section"), value(ref, "pages"),
                            value(process, "status"), ""));
                }
            }
            for (var ref : root.path("mappings")) {
                references.add(new Reference(value(ref, "view"), value(ref, "publication"), value(ref, "section"),
                        value(ref, "pages"), value(ref, "level"), value(ref, "hint")));
            }
            var fragments = new ArrayList<Fragment>();
            for (var item : root.path("fragments")) {
                fragments.add(new Fragment(value(item, "id"), value(item, "view"), List.copyOf(fields(item.path("slots")).values())));
            }
            var catalogue = root.path("catalogue");
            return new GuidanceProfile(value(root, "id"), value(root, "edition"), sha256(data),
                    root.hasNonNull("workbookSha256") ? value(root, "workbookSha256") : null,
                    root.hasNonNull("definitionFingerprint") ? value(root, "definitionFingerprint") : null,
                    List.copyOf(publications), List.copyOf(rules), List.copyOf(references),
                    fields(catalogue.path("types")), fields(catalogue.path("sheets")),
                    fields(catalogue.path("relations")), fields(root.path("sequence")), List.copyOf(fragments), Map.copyOf(processes));
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    static String sha256(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static String value(JsonNode node, String key) {
        String result = node.path(key).asString();
        if (result == null || result.isBlank()) throw new IllegalArgumentException("Missing " + key);
        return result;
    }

    private static Map<String,String> fields(JsonNode node) {
        var result = new LinkedHashMap<String,String>();
        if (node.isObject()) for (var key : node.propertyNames()) result.put(key, value(node, key));
        return java.util.Collections.unmodifiableMap(result);
    }

    private static List<String> strings(JsonNode array) {
        var result = new ArrayList<String>();
        for (var item : array) result.add(item.asString());
        return List.copyOf(result);
    }
}
