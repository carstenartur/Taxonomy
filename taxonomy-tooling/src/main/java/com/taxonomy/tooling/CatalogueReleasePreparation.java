package com.taxonomy.tooling;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;

/** Compiles the workbook and release evidence into a deterministic, offline catalogue report. */
final class CatalogueReleasePreparation {

    private CatalogueReleasePreparation() {}

    static int run(String[] args, Path directory, PrintStream out, PrintStream error) {
        if (args.length != 6 && args.length != 7 || args.length == 7 && !"--check".equals(args[6])) {
            error.println("Usage: prepare-catalogue-release workbook.xlsx prepared-relations.json nisp.xml "
                    + "expected-nisp-sha256 publication-cache-dir output.json [--check]");
            return 2;
        }
        try {
            Path workbook = directory.resolve(args[0]);
            Path pack = directory.resolve(args[1]);
            Path model = directory.resolve(args[2]);
            Path cache = directory.resolve(args[4]);
            Path output = directory.resolve(args[5]).toAbsolutePath().normalize();
            for (Path input : List.of(workbook, pack, model)) {
                if (Files.exists(output) && Files.isSameFile(input, output))
                    throw new IllegalArgumentException("A release input cannot be used as the output");
            }
            String evidence = compile(workbook, pack, model, args[3], cache);
            if (args.length == 7) {
                if (!Files.isRegularFile(output) || !Files.readString(output).equals(evidence))
                    throw new IllegalArgumentException("Release coverage is missing or stale: " + output);
            } else {
                if (output.getFileName().toString().matches("[0-9a-f]{64}\\.pdf") && Files.isDirectory(cache)
                        && Files.isDirectory(output.getParent()) && Files.isSameFile(cache, output.getParent()))
                    throw new IllegalArgumentException("A publication cannot be used as the output");
                CatalogueOverlayProposalGenerator.atomicWrite(output, evidence);
            }
            out.println(output);
            return 0;
        } catch (IOException | IllegalArgumentException failure) {
            error.println(failure.getMessage());
            return 1;
        }
    }

    private static String compile(Path workbook, Path packFile, Path model, String modelDigest, Path cache)
            throws IOException {
        byte[] packBytes = Files.readAllBytes(packFile);
        var pack = FlatJson.parseObject(new String(packBytes, StandardCharsets.UTF_8));
        if (!Long.valueOf(1).equals(pack.get("schemaVersion")))
            throw new IllegalArgumentException("Unsupported relation pack schema");
        var inventory = CatalogueSourceInventory.inventory(workbook, null, true);
        String workbookDigest = (String) inventory.get("workbookSha256");
        if (!list(pack, "workbookSha256").contains(workbookDigest))
            throw new IllegalArgumentException("Workbook digest is not in the relationship pack");

        var nodes = new TreeMap<String, Map<?, ?>>();
        var codesByUuid = new HashMap<String, String>();
        for (Object value : list(inventory, "entries")) {
            Map<?, ?> node = object(value);
            String code = text(node, "Page");
            String uuid = uuid(text(node, "UUID"));
            if (nodes.put(code, node) != null || codesByUuid.put(uuid, code) != null)
                throw new IllegalArgumentException("Duplicate workbook code or UUID: " + code);
        }
        Set<String> publicationIds = verifyPublications(pack, cache);
        var citedProcesses = new TreeMap<String, Set<String>>();
        var relations = list(pack, "entries");
        Set<List<String>> directedRelations = new HashSet<>();
        int citedRelations = 0;
        for (Object relation : relations) {
            Map<?, ?> entry = object(relation);
            String source = endpoint(entry, "source", codesByUuid);
            String target = endpoint(entry, "target", codesByUuid);
            if (!directedRelations.add(List.of(source, text(entry, "relationType"), target)))
                throw new IllegalArgumentException("Duplicate prepared relation: " + source + " / " + target);
            List<?> citations = optionalList(entry, "publicationEvidence");
            if (!citations.isEmpty()) citedRelations++;
            for (Object item : citations) {
                var citation = object(item);
                String publication = text(citation, "publicationId");
                if (!publicationIds.contains(publication))
                    throw new IllegalArgumentException("Unknown publication ID: " + publication);
                text(citation, "locator");
                for (String code : List.of(source, target)) {
                    if (code.startsWith("BP-")) {
                        citedProcesses.computeIfAbsent(code, ignored -> new TreeSet<>()).add(publication);
                    }
                }
            }
        }

        int nodesWithReferences = 0;
        int processesWithReferences = 0;
        int processesWithDescriptions = 0;
        var processes = new TreeMap<String, Object>();
        var outstandingByLabel = new TreeMap<String, Set<String>>();
        var outstandingWithoutLabel = new TreeSet<String>();
        for (var entry : nodes.entrySet()) {
            var node = entry.getValue();
            String source = (String) node.get("Source");
            String reference = (String) node.get("Reference");
            boolean hasReference = present(reference) || present(source);
            if (hasReference) nodesWithReferences++;
            String code = entry.getKey();
            if (!code.startsWith("BP-")) continue;
            var process = new LinkedHashMap<String, Object>();
            process.put("row", node.get("row"));
            String description = (String) node.get("Description");
            if (present(description)) {
                processesWithDescriptions++;
                process.put("descriptionSha256", CatalogueOverlayProposalGenerator.sha256(
                        description.getBytes(StandardCharsets.UTF_8)));
            }
            if (hasReference) processesWithReferences++;
            if (present(source)) process.put("source", source);
            if (present(reference)) process.put("reference", reference);
            if (citedProcesses.containsKey(code)) {
                process.put("publications", citedProcesses.get(code));
            } else if (hasReference) {
                String label = present(reference) ? reference.strip() : source.strip();
                outstandingByLabel.computeIfAbsent(label, ignored -> new TreeSet<>()).add(code);
            } else {
                outstandingWithoutLabel.add(code);
            }
            processes.put(code, process);
        }
        var result = new LinkedHashMap<String, Object>();
        result.put("schemaVersion", 1);
        result.put("workbookSha256", workbookDigest);
        result.put("relationsPackSha256", CatalogueOverlayProposalGenerator.sha256(packBytes));
        result.put("catalogueNodes", nodes.size());
        result.put("nodesWithSourceReference", nodesWithReferences);
        result.put("businessProcesses", processes.size());
        result.put("processesWithDescription", processesWithDescriptions);
        result.put("processesWithSourceReference", processesWithReferences);
        result.put("processesWithPublicationEvidence", citedProcesses.size());
        result.put("publishedRelations", relations.size());
        result.put("relationsWithPublicationEvidence", citedRelations);
        result.put("crosswalk", NispCatalogueCrosswalk.read(model, modelDigest, codesByUuid, nodes));
        result.put("processInventory", processes);
        result.put("processesWithoutPublicationEvidenceByWorkbookLabel", outstandingByLabel);
        result.put("processesWithoutPublicationEvidenceOrSourceReference", outstandingWithoutLabel);
        return FlatJson.pretty(result) + "\n";
    }

    private static Set<String> verifyPublications(Map<?, ?> pack, Path cache) throws IOException {
        var ids = new HashSet<String>();
        var checked = new HashSet<String>();
        for (Object item : optionalList(pack, "publications")) {
            Map<?, ?> document = object(item);
            String id = text(document, "id");
            String sha = text(document, "sha256");
            if (!ids.add(id) || !sha.matches("[0-9a-f]{64}"))
                throw new IllegalArgumentException("Invalid or duplicate publication: " + id);
            if (checked.add(sha)) {
                Path file = cache.resolve(sha + ".pdf");
                if (!Files.isRegularFile(file) || !CatalogueOverlayProposalGenerator.sha256(file).equals(sha))
                    throw new IllegalArgumentException("Missing or changed publication: " + id + " (" + sha + ")");
            }
        }
        return ids;
    }

    private static String endpoint(Map<?, ?> entry, String side, Map<String, String> codesByUuid) {
        String code = text(entry, side + "Code");
        if (!code.equals(codesByUuid.get(uuid(text(entry, side + "Uuid")))))
            throw new IllegalArgumentException("Unknown or mismatched " + side + " endpoint: " + code);
        return code;
    }

    static String uuid(String value) {
        // The published workbook also uses the compact 32-digit representation.
        if (value.matches("[0-9a-fA-F]{32}")) {
            value = value.substring(0, 8) + "-" + value.substring(8, 12) + "-" + value.substring(12, 16)
                    + "-" + value.substring(16, 20) + "-" + value.substring(20);
        }
        String canonical = UUID.fromString(value).toString();
        if (!canonical.equalsIgnoreCase(value))
            throw new IllegalArgumentException("Invalid UUID: " + value);
        return canonical;
    }

    private static boolean present(String value) {
        return value != null && !value.isBlank();
    }

    private static List<?> optionalList(Map<?, ?> object, String key) {
        return object.containsKey(key) ? list(object, key) : List.of();
    }

    private static List<?> list(Map<?, ?> object, String key) {
        if (object.get(key) instanceof List<?> values) return values;
        throw new IllegalArgumentException(key + " must be an array");
    }

    private static Map<?, ?> object(Object value) {
        if (value instanceof Map<?, ?> map) return map;
        throw new IllegalArgumentException("Expected a JSON object");
    }

    private static String text(Map<?, ?> object, String key) {
        if (object.get(key) instanceof String value && present(value)) return value;
        throw new IllegalArgumentException("Missing " + key);
    }
}
